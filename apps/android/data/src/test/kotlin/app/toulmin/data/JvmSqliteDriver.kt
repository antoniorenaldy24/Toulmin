package app.toulmin.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure JVM SQLite driver bridging `androidx.sqlite.SQLiteDriver` to `org.xerial:sqlite-jdbc`
 * so unit tests execute real Room DDL, triggers, `@Fts4` virtual tables, and DAO queries.
 */
class JvmSqliteDriver : SQLiteDriver {
    private val dbId = NEXT_ID.incrementAndGet()
    private val jdbcUrl = "jdbc:sqlite:file:toulmin_room_test_${dbId}?mode=memory&cache=shared"
    private val anchorConnection: Connection = DriverManager.getConnection(jdbcUrl)

    override fun open(fileName: String): SQLiteConnection {
        val url = if (fileName == ":memory:" || fileName.isBlank()) {
            jdbcUrl
        } else {
            "jdbc:sqlite:$fileName"
        }
        return JvmSqliteConnection(DriverManager.getConnection(url))
    }

    fun closeAnchor() {
        runCatching { anchorConnection.close() }
    }

    private companion object {
        val NEXT_ID = AtomicInteger(0)
    }
}

private class JvmSqliteConnection(
    private val conn: Connection,
) : SQLiteConnection {
    private var txDepth = 0

    override fun inTransaction(): Boolean = txDepth > 0

    override fun prepare(sql: String): SQLiteStatement {
        val trimmed = sql.trimStart().uppercase()
        val txDelta = when {
            trimmed.startsWith("BEGIN") || trimmed.startsWith("SAVEPOINT") -> 1
            trimmed.startsWith("COMMIT") || trimmed.startsWith("END") || trimmed.startsWith("ROLLBACK") || trimmed.startsWith("RELEASE") -> -1
            else -> 0
        }
        return JvmSqliteStatement(conn.prepareStatement(sql)) {
            txDepth = (txDepth + txDelta).coerceAtLeast(0)
        }
    }

    override fun close() {
        conn.close()
    }
}

private class JvmSqliteStatement(
    private val stmt: PreparedStatement,
    private val onExecuted: () -> Unit,
) : SQLiteStatement {
    private var executed = false
    private var hasRow = false
    private var resultSet: ResultSet? = null
    private var cachedColumns: List<String>? = null

    private fun resolveColumns(): List<String> {
        cachedColumns?.let { return it }
        val meta = (if (hasRow) resultSet?.metaData else null) ?: stmt.metaData ?: return emptyList()
        val cols = (1..meta.columnCount).map { idx -> meta.getColumnName(idx) }
        cachedColumns = cols
        return cols
    }

    override fun bindBlob(index: Int, value: ByteArray) {
        stmt.setBytes(index, value)
    }

    override fun bindDouble(index: Int, value: Double) {
        stmt.setDouble(index, value)
    }

    override fun bindLong(index: Int, value: Long) {
        stmt.setLong(index, value)
    }

    override fun bindText(index: Int, value: String) {
        stmt.setString(index, value)
    }

    override fun bindNull(index: Int) {
        stmt.setNull(index, Types.NULL)
    }

    private fun ensureResult(): ResultSet? {
        if (!executed) {
            val hasRs = stmt.execute()
            onExecuted()
            executed = true
            resultSet = if (hasRs) stmt.resultSet else null
        }
        return resultSet
    }

    override fun step(): Boolean {
        val rs = ensureResult()
        if (rs == null) {
            hasRow = false
            return false
        }
        hasRow = rs.next()
        if (hasRow && cachedColumns == null) {
            resolveColumns()
        }
        return hasRow
    }

    override fun reset() {
        resultSet?.close()
        resultSet = null
        executed = false
        hasRow = false
    }

    override fun clearBindings() {
        stmt.clearParameters()
    }

    override fun getBlob(index: Int): ByteArray = if (hasRow) resultSet?.getBytes(index + 1) ?: ByteArray(0) else ByteArray(0)

    override fun getDouble(index: Int): Double = if (hasRow) resultSet?.getDouble(index + 1) ?: 0.0 else 0.0

    override fun getLong(index: Int): Long = if (hasRow) resultSet?.getLong(index + 1) ?: 0L else 0L

    override fun getText(index: Int): String = if (hasRow) resultSet?.getString(index + 1) ?: "" else ""

    override fun isNull(index: Int): Boolean {
        if (!hasRow) return true
        val rs = resultSet ?: return true
        val v = rs.getObject(index + 1)
        return v == null || rs.wasNull()
    }

    override fun getColumnCount(): Int = resolveColumns().size

    override fun getColumnName(index: Int): String = resolveColumns()[index]

    override fun getColumnType(index: Int): Int {
        if (isNull(index)) return 5 // SQLITE_DATA_NULL
        val colType = resultSet?.metaData?.getColumnType(index + 1) ?: Types.VARCHAR
        return when (colType) {
            Types.INTEGER, Types.BIGINT, Types.SMALLINT, Types.TINYINT, Types.BOOLEAN -> 1 // INTEGER
            Types.FLOAT, Types.DOUBLE, Types.REAL, Types.NUMERIC, Types.DECIMAL -> 2 // FLOAT
            Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> 4 // BLOB
            else -> 3 // TEXT
        }
    }

    override fun close() {
        resultSet?.close()
        resultSet = null
        hasRow = false
        stmt.close()
    }
}
