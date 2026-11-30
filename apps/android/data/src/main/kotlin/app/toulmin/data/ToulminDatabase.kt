package app.toulmin.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

@Database(
    entities = [
        QuantTupleEntity::class,
        QuantTupleFts::class,
        B5CheckEntity::class,
        ResultEntity::class,
        EvidenceUnitEntity::class,
        EvidenceUnitFts::class,
        RefFactEntity::class,
        LedgerDocumentEntity::class,
        LedgerEntryEntity::class,
        AuthorOverrideEntity::class,
        PhysicalCaptureEntity::class,
        ProbeRunEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ToulminDatabase : RoomDatabase() {
    abstract fun quantTupleDao(): QuantTupleDao
    abstract fun resultDao(): ResultDao
    abstract fun evidenceDao(): EvidenceDao
    abstract fun refFactDao(): RefFactDao
    abstract fun ledgerDao(): LedgerDao

    suspend fun <R> withWriteTransaction(block: suspend () -> R): R =
        useWriterConnection { transactor ->
            transactor.immediateTransaction {
                block()
            }
        }

    suspend fun clearAllLocalTables() {
        withWriteTransaction {
            quantTupleDao().deleteAllChecks()
            quantTupleDao().deleteAllTuples()
            resultDao().deleteAll()
            evidenceDao().deleteAll()
            refFactDao().deleteAll()
            ledgerDao().deleteAllOverrides()
            ledgerDao().deleteAllCaptures()
            ledgerDao().deleteAllEntries()
            ledgerDao().deleteAllDocuments()
            ledgerDao().deleteAllProbeRuns()
        }
    }

    companion object {
        const val DB_NAME = "toulmin_pocket_ledger.db"

        /**
         * Stores the local Room database inside `noBackupFilesDir` per D-10 (`allowBackup=false`).
         */
        fun createNoBackup(context: Context): ToulminDatabase {
            val noBackupFile = File(context.noBackupFilesDir, DB_NAME)
            return Room.databaseBuilder<ToulminDatabase>(
                context = context.applicationContext,
                name = noBackupFile.absolutePath,
            )
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
        }

        fun createInMemory(context: Context): ToulminDatabase =
            Room.inMemoryDatabaseBuilder<ToulminDatabase>(context = context.applicationContext)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .allowMainThreadQueries()
                .build()
    }
}
