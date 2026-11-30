package app.toulmin.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "quant_tuples",
    indices = [
        Index(name = "ix_qt_doc_class", value = ["doc_id", "metric_class"]),
        Index(name = "ix_qt_sentence", value = ["doc_id", "sentence_hash", "occurrence"]),
    ],
)
data class QuantTupleEntity(
    @PrimaryKey
    @ColumnInfo(name = "tuple_id")
    val tupleId: String,
    @ColumnInfo(name = "doc_id")
    val docId: String,
    @ColumnInfo(name = "claim_id")
    val claimId: String?,
    @ColumnInfo(name = "sentence_hash")
    val sentenceHash: String,
    @ColumnInfo(name = "occurrence")
    val occurrence: Int,
    @ColumnInfo(name = "section")
    val section: String,
    @ColumnInfo(name = "metric_class")
    val metricClass: String,
    @ColumnInfo(name = "key_lemmas")
    val keyLemmas: String,
    @ColumnInfo(name = "value_raw")
    val valueRaw: String,
    @ColumnInfo(name = "unit_raw")
    val unitRaw: String,
    @ColumnInfo(name = "value_norm")
    val valueNorm: Double?,
    @ColumnInfo(name = "value_lo")
    val valueLo: Double?,
    @ColumnInfo(name = "value_hi")
    val valueHi: Double?,
    @ColumnInfo(name = "sig_digits")
    val sigDigits: Int,
    @ColumnInfo(name = "p_comparator")
    val pComparator: String?,
    @ColumnInfo(name = "unit_canon")
    val unitCanon: String,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "span_start")
    val spanStart: Int,
    @ColumnInfo(name = "span_end")
    val spanEnd: Int,
    @ColumnInfo(name = "window_text")
    val windowText: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Fts4(contentEntity = QuantTupleEntity::class)
@Entity(tableName = "quant_tuples_fts")
data class QuantTupleFts(
    @ColumnInfo(name = "key_lemmas")
    val keyLemmas: String,
)

@Entity(
    tableName = "b5_checks",
    indices = [
        Index(name = "ix_b5_a", value = ["tuple_a"]),
        Index(name = "ix_b5_b", value = ["tuple_b"]),
    ],
)
data class B5CheckEntity(
    @PrimaryKey
    @ColumnInfo(name = "pair_key")
    val pairKey: String,
    @ColumnInfo(name = "tuple_a")
    val tupleA: String,
    @ColumnInfo(name = "tuple_b")
    val tupleB: String,
    @ColumnInfo(name = "verdict")
    val verdict: String,
    @ColumnInfo(name = "provenance")
    val provenance: String,
    @ColumnInfo(name = "checked_at")
    val checkedAt: Long,
)

@Entity(
    tableName = "results",
    indices = [
        Index(name = "ix_results_lookup", value = ["kind", "normalized_claim_hash", "ref_id"]),
    ],
)
data class ResultEntity(
    @PrimaryKey
    @ColumnInfo(name = "result_key")
    val resultKey: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "normalized_claim_hash")
    val normalizedClaimHash: String?,
    @ColumnInfo(name = "ref_id")
    val refId: String?,
    @ColumnInfo(name = "decided_at")
    val decidedAt: Long,
    @ColumnInfo(name = "json")
    val json: String,
)

@Entity(
    tableName = "evidence_units",
    indices = [
        Index(name = "ix_evidence_ref", value = ["ref_id"]),
        Index(name = "ix_evidence_bundled_lru", value = ["is_bundled", "last_used_at"]),
    ],
)
data class EvidenceUnitEntity(
    @PrimaryKey
    @ColumnInfo(name = "chunk_id")
    val chunkId: String,
    @ColumnInfo(name = "ref_id")
    val refId: String,
    @ColumnInfo(name = "source_kind")
    val sourceKind: String,
    @ColumnInfo(name = "section")
    val section: String,
    @ColumnInfo(name = "ordinal")
    val ordinal: Int,
    @ColumnInfo(name = "raw_text")
    val rawText: String,
    @ColumnInfo(name = "sanitized_text")
    val sanitizedText: String,
    @ColumnInfo(name = "flagged_injection")
    val flaggedInjection: Boolean,
    @ColumnInfo(name = "pattern_ids")
    val patternIds: String,
    @ColumnInfo(name = "evidence_version")
    val evidenceVersion: String,
    @ColumnInfo(name = "byte_size")
    val byteSize: Long,
    @ColumnInfo(name = "is_bundled")
    val isBundled: Boolean,
    @ColumnInfo(name = "last_used_at")
    val lastUsedAt: Long,
)

@Fts4(contentEntity = EvidenceUnitEntity::class)
@Entity(tableName = "evidence_fts")
data class EvidenceUnitFts(
    @ColumnInfo(name = "sanitized_text")
    val sanitizedText: String,
    @ColumnInfo(name = "section")
    val section: String,
    @ColumnInfo(name = "ref_id")
    val refId: String,
)

@Entity(tableName = "ref_facts")
data class RefFactEntity(
    @PrimaryKey
    @ColumnInfo(name = "ref_id")
    val refId: String,
    @ColumnInfo(name = "doc_id")
    val docId: String,
    @ColumnInfo(name = "citation_key")
    val citationKey: String,
    @ColumnInfo(name = "doi")
    val doi: String?,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "authors_json")
    val authorsJson: String,
    @ColumnInfo(name = "year")
    val year: Int?,
    @ColumnInfo(name = "bib_status")
    val bibStatus: String,
    @ColumnInfo(name = "retracted")
    val retracted: Boolean,
    @ColumnInfo(name = "check_metadata")
    val checkMetadata: Boolean,
    @ColumnInfo(name = "evidence_version")
    val evidenceVersion: String,
    @ColumnInfo(name = "has_evidence")
    val hasEvidence: Boolean,
    @ColumnInfo(name = "licence")
    val licence: String?,
    @ColumnInfo(name = "updated_seq")
    val updatedSeq: Long,
    @ColumnInfo(name = "last_used_at")
    val lastUsedAt: Long,
)

@Entity(tableName = "ledger_documents")
data class LedgerDocumentEntity(
    @PrimaryKey
    @ColumnInfo(name = "doc_id")
    val docId: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "source_format")
    val sourceFormat: String,
    @ColumnInfo(name = "document_kind")
    val documentKind: String,
    @ColumnInfo(name = "is_bundled_sample")
    val isBundledSample: Boolean,
    @ColumnInfo(name = "source_text")
    val sourceText: String,
    @ColumnInfo(name = "bib_text")
    val bibText: String,
    @ColumnInfo(name = "routing_table_version")
    val routingTableVersion: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "ledger_entries",
    indices = [
        Index(name = "ix_entries_doc_order", value = ["doc_id", "occurrence_index", "clause_index"]),
    ],
)
data class LedgerEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "claim_id")
    val claimId: String,
    @ColumnInfo(name = "doc_id")
    val docId: String,
    @ColumnInfo(name = "occurrence_index")
    val occurrenceIndex: Int,
    @ColumnInfo(name = "clause_index")
    val clauseIndex: Int,
    @ColumnInfo(name = "normalized_claim_hash")
    val normalizedClaimHash: String,
    @ColumnInfo(name = "entry_json")
    val entryJson: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "author_overrides",
    indices = [
        Index(name = "ix_overrides_target", value = ["normalized_claim_hash", "ref_ids_key"]),
    ],
)
data class AuthorOverrideEntity(
    @PrimaryKey
    @ColumnInfo(name = "claim_id")
    val claimId: String,
    @ColumnInfo(name = "normalized_claim_hash")
    val normalizedClaimHash: String,
    @ColumnInfo(name = "ref_ids_key")
    val refIdsKey: String,
    @ColumnInfo(name = "dismissed_state")
    val dismissedState: String?,
    @ColumnInfo(name = "basis")
    val basis: String?,
    @ColumnInfo(name = "capture_id")
    val captureId: String?,
    @ColumnInfo(name = "note")
    val note: String?,
    @ColumnInfo(name = "seq")
    val seq: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Entity(
    tableName = "physical_captures",
    indices = [
        Index(name = "ix_captures_doc_created", value = ["doc_id", "created_at"]),
    ],
)
data class PhysicalCaptureEntity(
    @PrimaryKey
    @ColumnInfo(name = "capture_id")
    val captureId: String,
    @ColumnInfo(name = "doc_id")
    val docId: String,
    @ColumnInfo(name = "linked_ref_id")
    val linkedRefId: String?,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "photo_sha256")
    val photoSha256: String,
    @ColumnInfo(name = "page_label")
    val pageLabel: String,
    @ColumnInfo(name = "row_crop_sha256")
    val rowCropSha256: String?,
    @ColumnInfo(name = "ocr_text")
    val ocrText: String,
    @ColumnInfo(name = "tilt_degrees")
    val tiltDegrees: Float,
    @ColumnInfo(name = "byte_size")
    val byteSize: Long,
    @ColumnInfo(name = "confirmed_by_author_at")
    val confirmedByAuthorAt: Long?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Entity(tableName = "probe_runs")
data class ProbeRunEntity(
    @PrimaryKey
    @ColumnInfo(name = "probe_id")
    val probeId: String,
    @ColumnInfo(name = "device_profile")
    val deviceProfile: String,
    @ColumnInfo(name = "probe_letter")
    val probeLetter: String,
    @ColumnInfo(name = "expected_letter")
    val expectedLetter: String,
    @ColumnInfo(name = "raw_verdict")
    val rawVerdict: String,
    @ColumnInfo(name = "ran_at")
    val ranAt: Long,
)
