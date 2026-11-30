package app.toulmin.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface QuantTupleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<QuantTupleEntity>)

    @Query("SELECT * FROM quant_tuples WHERE doc_id = :docId ORDER BY tuple_id")
    suspend fun getForDoc(docId: String): List<QuantTupleEntity>

    @Query("SELECT * FROM quant_tuples WHERE doc_id = :docId AND metric_class = :metricClass ORDER BY tuple_id")
    suspend fun getForDocAndClass(docId: String, metricClass: String): List<QuantTupleEntity>

    @Query(
        """
        SELECT q.* FROM quant_tuples q
        JOIN quant_tuples_fts f ON q.rowid = f.rowid
        WHERE f.key_lemmas MATCH :ftsQuery
          AND q.doc_id = :docId
          AND q.metric_class = :metricClass
        ORDER BY q.tuple_id
        """,
    )
    suspend fun searchLemmaCandidates(
        docId: String,
        metricClass: String,
        ftsQuery: String,
    ): List<QuantTupleEntity>

    @Query("DELETE FROM quant_tuples WHERE doc_id = :docId")
    suspend fun deleteForDoc(docId: String)

    @Query("DELETE FROM quant_tuples WHERE tuple_id IN (:tupleIds)")
    suspend fun deleteByIds(tupleIds: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecks(items: List<B5CheckEntity>)

    @Query("SELECT * FROM b5_checks ORDER BY pair_key")
    suspend fun getAllChecks(): List<B5CheckEntity>

    @Query(
        """
        DELETE FROM b5_checks
        WHERE tuple_a NOT IN (SELECT tuple_id FROM quant_tuples)
           OR tuple_b NOT IN (SELECT tuple_id FROM quant_tuples)
        """,
    )
    suspend fun deleteOrphanChecks(): Int

    @Query("DELETE FROM quant_tuples")
    suspend fun deleteAllTuples()

    @Query("DELETE FROM b5_checks")
    suspend fun deleteAllChecks()
}

@Dao
interface ResultDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ResultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ResultEntity>)

    @Query("SELECT * FROM results WHERE result_key = :resultKey LIMIT 1")
    suspend fun getByKey(resultKey: String): ResultEntity?

    @Query(
        """
        SELECT * FROM results
        WHERE kind = :kind
          AND normalized_claim_hash = :normalizedClaimHash
        ORDER BY decided_at DESC
        """,
    )
    suspend fun findForClaim(kind: String, normalizedClaimHash: String): List<ResultEntity>

    @Query("SELECT * FROM results ORDER BY decided_at DESC")
    suspend fun getAll(): List<ResultEntity>

    @Query("DELETE FROM results")
    suspend fun deleteAll()
}

@Dao
interface EvidenceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<EvidenceUnitEntity>)

    @Query("SELECT * FROM evidence_units WHERE ref_id = :refId ORDER BY ordinal")
    suspend fun getForRef(refId: String): List<EvidenceUnitEntity>

    @Query(
        """
        SELECT e.* FROM evidence_units e
        JOIN evidence_fts f ON e.rowid = f.rowid
        WHERE e.ref_id = :refId
          AND f.evidence_fts MATCH :ftsQuery
        ORDER BY e.ordinal
        """,
    )
    suspend fun searchForRef(refId: String, ftsQuery: String): List<EvidenceUnitEntity>

    @Query(
        """
        SELECT e.* FROM evidence_units e
        JOIN evidence_fts f ON e.rowid = f.rowid
        WHERE f.evidence_fts MATCH :ftsQuery
        ORDER BY e.ref_id, e.ordinal
        """,
    )
    suspend fun searchAll(ftsQuery: String): List<EvidenceUnitEntity>

    @Query("SELECT COALESCE(SUM(byte_size), 0) FROM evidence_units WHERE is_bundled = 0")
    suspend fun getNonBundledByteSize(): Long

    @Query(
        """
        SELECT ref_id FROM evidence_units
        WHERE is_bundled = 0
        GROUP BY ref_id
        ORDER BY MAX(last_used_at) ASC
        """,
    )
    suspend fun getEvictableRefIdsOldestFirst(): List<String>

    @Query("DELETE FROM evidence_units WHERE ref_id = :refId AND is_bundled = 0")
    suspend fun deleteNonBundledForRef(refId: String): Int

    @Query("UPDATE evidence_units SET last_used_at = :usedAt WHERE ref_id = :refId")
    suspend fun touchRef(refId: String, usedAt: Long)

    @Query("DELETE FROM evidence_units")
    suspend fun deleteAll()
}

@Dao
interface RefFactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<RefFactEntity>)

    @Query("SELECT * FROM ref_facts WHERE doc_id = :docId ORDER BY ref_id")
    suspend fun getForDoc(docId: String): List<RefFactEntity>

    @Query("SELECT * FROM ref_facts WHERE ref_id = :refId LIMIT 1")
    suspend fun getById(refId: String): RefFactEntity?

    @Query("DELETE FROM ref_facts WHERE doc_id = :docId")
    suspend fun deleteForDoc(docId: String)

    @Query("DELETE FROM ref_facts")
    suspend fun deleteAll()
}

@Dao
interface LedgerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(doc: LedgerDocumentEntity)

    @Query("SELECT * FROM ledger_documents ORDER BY updated_at DESC")
    suspend fun getAllDocuments(): List<LedgerDocumentEntity>

    @Query("SELECT * FROM ledger_documents WHERE doc_id = :docId LIMIT 1")
    suspend fun getDocument(docId: String): LedgerDocumentEntity?

    @Query("SELECT COUNT(*) FROM ledger_documents")
    suspend fun countDocuments(): Int

    @Query("DELETE FROM ledger_documents WHERE doc_id = :docId")
    suspend fun deleteDocument(docId: String)

    @Query("DELETE FROM ledger_documents")
    suspend fun deleteAllDocuments()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(items: List<LedgerEntryEntity>)

    @Query("SELECT * FROM ledger_entries WHERE doc_id = :docId ORDER BY occurrence_index, clause_index, claim_id")
    suspend fun getEntriesForDoc(docId: String): List<LedgerEntryEntity>

    @Query("DELETE FROM ledger_entries WHERE doc_id = :docId")
    suspend fun deleteEntriesForDoc(docId: String)

    @Query("DELETE FROM ledger_entries")
    suspend fun deleteAllEntries()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(ov: AuthorOverrideEntity)

    @Query("SELECT * FROM author_overrides ORDER BY created_at DESC")
    suspend fun getAllOverrides(): List<AuthorOverrideEntity>

    @Query("DELETE FROM author_overrides")
    suspend fun deleteAllOverrides()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCapture(capture: PhysicalCaptureEntity)

    @Query("SELECT * FROM physical_captures WHERE doc_id = :docId ORDER BY created_at ASC")
    suspend fun getCapturesForDocOldestFirst(docId: String): List<PhysicalCaptureEntity>

    @Query("SELECT * FROM physical_captures ORDER BY created_at ASC")
    suspend fun getAllCapturesOldestFirst(): List<PhysicalCaptureEntity>

    @Query("SELECT COALESCE(SUM(byte_size), 0) FROM physical_captures")
    suspend fun getTotalCaptureBytes(): Long

    @Query("DELETE FROM physical_captures WHERE capture_id = :captureId")
    suspend fun deleteCapture(captureId: String)

    @Query("DELETE FROM physical_captures")
    suspend fun deleteAllCaptures()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProbeRun(run: ProbeRunEntity)

    @Query("SELECT * FROM probe_runs ORDER BY ran_at DESC")
    suspend fun getProbeRuns(): List<ProbeRunEntity>

    @Query("DELETE FROM probe_runs")
    suspend fun deleteAllProbeRuns()
}
