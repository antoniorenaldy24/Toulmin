@file:UseSerializers(
    TextRangeSerializer::class,
    QuantTupleSerializer::class,
    MetricClassSerializer::class,
    PComparatorSerializer::class,
    TupleSourceSerializer::class,
    BibStatusSerializer::class,
    MarkerKindSerializer::class,
    EvidenceSourceKindSerializer::class,
)

package app.toulmin.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.longOrNull
import kotlin.math.floor

// ───────────────────────── External Tier A Type Serializers ─────────────────────────

object BibStatusSerializer : KSerializer<BibStatus> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.toulmin.core.BibStatus", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BibStatus) = encoder.encodeString(value.wireName)
    override fun deserialize(decoder: Decoder): BibStatus {
        val raw = decoder.decodeString()
        return BibStatus.entries.firstOrNull { it.wireName == raw }
            ?: error("Unknown BibStatus: $raw")
    }
}

object MarkerKindSerializer : KSerializer<MarkerKind> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.toulmin.core.MarkerKind", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: MarkerKind) = encoder.encodeString(value.wireName)
    override fun deserialize(decoder: Decoder): MarkerKind {
        val raw = decoder.decodeString()
        return MarkerKind.entries.firstOrNull { it.wireName == raw }
            ?: error("Unknown MarkerKind: $raw")
    }
}

object EvidenceSourceKindSerializer : KSerializer<EvidenceSourceKind> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.toulmin.core.EvidenceSourceKind", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: EvidenceSourceKind) = encoder.encodeString(value.wireName)
    override fun deserialize(decoder: Decoder): EvidenceSourceKind =
        EvidenceSourceKind.fromWireName(decoder.decodeString())
}

object MetricClassSerializer : KSerializer<MetricClass> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.toulmin.core.MetricClass", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: MetricClass) = encoder.encodeString(value.wireName)
    override fun deserialize(decoder: Decoder): MetricClass =
        MetricClass.fromWireName(decoder.decodeString())
}

object PComparatorSerializer : KSerializer<PComparator> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.toulmin.core.PComparator", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: PComparator) = encoder.encodeString(value.wireName)
    override fun deserialize(decoder: Decoder): PComparator =
        PComparator.fromWireName(decoder.decodeString())
}

object TupleSourceSerializer : KSerializer<TupleSource> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.toulmin.core.TupleSource", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: TupleSource) = encoder.encodeString(value.wireName)
    override fun deserialize(decoder: Decoder): TupleSource =
        TupleSource.fromWireName(decoder.decodeString())
}

object TextRangeSerializer : KSerializer<TextRange> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("app.toulmin.core.TextRange") {
        element("start", Int.serializer().descriptor)
        element("end", Int.serializer().descriptor)
    }

    override fun serialize(encoder: Encoder, value: TextRange) {
        val composite = encoder.beginStructure(descriptor)
        composite.encodeIntElement(descriptor, 0, value.start)
        composite.encodeIntElement(descriptor, 1, value.end)
        composite.endStructure(descriptor)
    }

    override fun deserialize(decoder: Decoder): TextRange {
        val dec = decoder.beginStructure(descriptor)
        var start = 0
        var end = 0
        while (true) {
            when (val idx = dec.decodeElementIndex(descriptor)) {
                0 -> start = dec.decodeIntElement(descriptor, 0)
                1 -> end = dec.decodeIntElement(descriptor, 1)
                CompositeDecoder.DECODE_DONE -> break
                else -> error("Unexpected TextRange field index $idx")
            }
        }
        dec.endStructure(descriptor)
        return TextRange(start = start, end = end)
    }
}

object QuantTupleSerializer : KSerializer<QuantTuple> {
    private val stringListSerializer = ListSerializer(String.serializer())
    private val doubleNullSerializer = Double.serializer().nullable
    private val pCompNullSerializer = PComparatorSerializer.nullable

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("app.toulmin.core.QuantTuple") {
        element("tupleId", String.serializer().descriptor)
        element("valueRaw", String.serializer().descriptor)
        element("unitRaw", String.serializer().descriptor)
        element("metricClass", MetricClassSerializer.descriptor)
        element("pComparator", pCompNullSerializer.descriptor)
        element("valueNorm", doubleNullSerializer.descriptor)
        element("valueLo", doubleNullSerializer.descriptor)
        element("valueHi", doubleNullSerializer.descriptor)
        element("sigDigits", Int.serializer().descriptor)
        element("unitCanon", String.serializer().descriptor)
        element("keyLemmas", stringListSerializer.descriptor)
        element("section", String.serializer().descriptor)
        element("source", TupleSourceSerializer.descriptor)
        element("span", TextRangeSerializer.descriptor)
    }

    override fun serialize(encoder: Encoder, value: QuantTuple) {
        val c = encoder.beginStructure(descriptor)
        c.encodeStringElement(descriptor, 0, value.tupleId)
        c.encodeStringElement(descriptor, 1, value.valueRaw)
        c.encodeStringElement(descriptor, 2, value.unitRaw)
        c.encodeSerializableElement(descriptor, 3, MetricClassSerializer, value.metricClass)
        c.encodeSerializableElement(descriptor, 4, pCompNullSerializer, value.pComparator)
        c.encodeSerializableElement(descriptor, 5, doubleNullSerializer, value.valueNorm)
        c.encodeSerializableElement(descriptor, 6, doubleNullSerializer, value.valueLo)
        c.encodeSerializableElement(descriptor, 7, doubleNullSerializer, value.valueHi)
        c.encodeIntElement(descriptor, 8, value.sigDigits)
        c.encodeStringElement(descriptor, 9, value.unitCanon)
        c.encodeSerializableElement(descriptor, 10, stringListSerializer, value.keyLemmas)
        c.encodeStringElement(descriptor, 11, value.section)
        c.encodeSerializableElement(descriptor, 12, TupleSourceSerializer, value.source)
        c.encodeSerializableElement(descriptor, 13, TextRangeSerializer, value.span)
        c.endStructure(descriptor)
    }

    override fun deserialize(decoder: Decoder): QuantTuple {
        val d = decoder.beginStructure(descriptor)
        var tupleId = ""
        var valueRaw = ""
        var unitRaw = ""
        var metricClass = MetricClass.OTHER
        var pComparator: PComparator? = null
        var valueNorm: Double? = null
        var valueLo: Double? = null
        var valueHi: Double? = null
        var sigDigits = 0
        var unitCanon = ""
        var keyLemmas: List<String> = emptyList()
        var section = ""
        var source = TupleSource.MANUSCRIPT
        var span = TextRange(0, 0)
        while (true) {
            when (val idx = d.decodeElementIndex(descriptor)) {
                0 -> tupleId = d.decodeStringElement(descriptor, 0)
                1 -> valueRaw = d.decodeStringElement(descriptor, 1)
                2 -> unitRaw = d.decodeStringElement(descriptor, 2)
                3 -> metricClass = d.decodeSerializableElement(descriptor, 3, MetricClassSerializer)
                4 -> pComparator = d.decodeSerializableElement(descriptor, 4, pCompNullSerializer)
                5 -> valueNorm = d.decodeSerializableElement(descriptor, 5, doubleNullSerializer)
                6 -> valueLo = d.decodeSerializableElement(descriptor, 6, doubleNullSerializer)
                7 -> valueHi = d.decodeSerializableElement(descriptor, 7, doubleNullSerializer)
                8 -> sigDigits = d.decodeIntElement(descriptor, 8)
                9 -> unitCanon = d.decodeStringElement(descriptor, 9)
                10 -> keyLemmas = d.decodeSerializableElement(descriptor, 10, stringListSerializer)
                11 -> section = d.decodeStringElement(descriptor, 11)
                12 -> source = d.decodeSerializableElement(descriptor, 12, TupleSourceSerializer)
                13 -> span = d.decodeSerializableElement(descriptor, 13, TextRangeSerializer)
                CompositeDecoder.DECODE_DONE -> break
                else -> error("Unexpected QuantTuple index $idx")
            }
        }
        d.endStructure(descriptor)
        return QuantTuple(
            tupleId = tupleId,
            valueRaw = valueRaw,
            unitRaw = unitRaw,
            metricClass = metricClass,
            pComparator = pComparator,
            valueNorm = valueNorm,
            valueLo = valueLo,
            valueHi = valueHi,
            sigDigits = sigDigits,
            unitCanon = unitCanon,
            keyLemmas = keyLemmas,
            section = section,
            source = source,
            span = span,
        )
    }
}

// ───────────────────────── Enumerations (`01` §2.2) ─────────────────────────

@Serializable enum class LocalVerdict { SUPPORTED, CONTRADICTS, NEI_SILENT_ESCALATE }
@Serializable enum class CloudVerdict { SUPPORTED, PARTIAL, CONTRADICTED, NEI }
@Serializable enum class PhysicalVerdict { SUPPORTED, CONTRADICTS, NEI }
@Serializable enum class ClaimType { QUANTITATIVE, CAUSAL, COMPARATIVE, EXISTENCE, METHODOLOGICAL, NON_EMPIRICAL }
@Serializable enum class Worth { HIGH, LOW, UNKNOWN }
@Serializable enum class PhysicalKind { PHYSICAL_TABLE, PHYSICAL_TEXT, LAB_NOTE }
@Serializable enum class InferenceSourceTag { ON_DEVICE, IN_CLOUD, NONE }
@Serializable enum class AnchorFailReason {
    IDX_OUT_OF_BOUNDS, EMPTY_SPAN, FRAGMENT_TOO_SHORT, CONTAINMENT_BELOW_THRESHOLD,
    WINDOW_TOO_WIDE, FRAGMENT_ORDER_VIOLATION, NUMERIC_PARITY, NEGATION_PARITY, DIRECTION_PARITY, CLAIM_SPAN_MISMATCH,
    LOW_CLAIM_OVERLAP, REASONING_VERDICT_CONFLICT, UNCALIBRATED_VARIANT, NO_DIFFERENCE_SIGNAL,
}
@Serializable enum class RefState {
    REF_PROBLEM, CONTRADICTED_CONFIRMED, PARTIAL_CONFIRMED, SUPPORTED_CONFIRMED, HINT,
    SUPPORTED_LOCAL, EVIDENCE_FOUND_LOCAL, ALIGNED_ESCALATING, SOURCE_FLAGGED, WAITING, UNVERIFIABLE, CHECKING, UNCHECKED,
}
@Serializable enum class ClauseState {
    REFERENCE_PROBLEM, CONTRADICTED, HINT, PARTLY_SUPPORTED, MIXED_SUPPORT,
    UNCITED_EMPIRICAL, CHECK_METADATA, WAITING, SOURCE_FLAGGED, UNVERIFIABLE, LOCAL_EVIDENCE, SUPPORTED_LOCAL, SUPPORTED,
    REVIEWED_BY_AUTHOR, CHECKING, UNCHECKED, NOT_CHECKABLE,
}
@Serializable enum class MeterCategory {
    @SerialName("supported") SUPPORTED,
    @SerialName("reviewed") REVIEWED,
    @SerialName("local") LOCAL,
    @SerialName("problems") PROBLEMS,
    @SerialName("to_review") TO_REVIEW,
    @SerialName("waiting") WAITING,
    @SerialName("unverifiable") UNVERIFIABLE,
    @SerialName("unchecked") UNCHECKED,
}
@Serializable enum class TransientReason { DEADLINE, TRUNCATED, BUSY, NETWORK, SLOT_LOST, OTHER }
@Serializable enum class OverrideBasis { REVIEW, PRINTED_SOURCE }
@Serializable enum class L0Error { PARSE_TIMEOUT }
@Serializable enum class Provenance { DETERMINISTIC, ON_DEVICE, CLOUD, PHYSICAL_SOURCE, AUTHOR, NONE }
@Serializable enum class Task { B1, B2, B3, B5, O2 }
@Serializable enum class Authority { @SerialName("authoritative") AUTHORITATIVE, @SerialName("advisory") ADVISORY }
@Serializable enum class Path { A, B }
@Serializable enum class PrivacyMode { CONFIDENTIAL, STANDARD }
@Serializable enum class Adjudicator { l2Adjudicate, l2AdjudicateProvided }

// ───────────────────────── Results & Facts (`01` §2.2) ─────────────────────────

@Serializable data class EvidenceAnchor(
    val refId: String,
    val sourceKind: EvidenceSourceKind,
    val chunkId: String,
    val evidenceIdx: Int,
    val snapped: TextRange,
    val snippet: String,
)

@Serializable data class LocalResult(
    val resultKey: String,
    val verdict: LocalVerdict,
    val rawVerdict: LocalVerdict,
    val anchor: EvidenceAnchor?,
    val anchorFailReason: AnchorFailReason?,
    val microReasoning: String,
    val inferenceSource: InferenceSourceTag,
    val modelProfile: String,
    val schemaId: String,
    val reasoningCap: Int,
    val promptVersion: String,
    val decidedAt: Long,
)

@Serializable data class Atom(val start: Int, val end: Int, val claimType: ClaimType)

@Serializable data class Stage1Result(
    val resultKey: String,
    val atoms: List<Atom>,
    val worth: Worth,
    val claimType: ClaimType,
    val uncited: Boolean,
    val modelProfile: String,
    val schemaId: String,
    val promptVersion: String,
    val decidedAt: Long,
)

@Serializable data class BaselineTriage(
    val atoms: List<Atom>,
    val worth: Worth,
    val claimType: ClaimType,
    val uncited: Boolean,
)

@Serializable data class CloudResult(
    val resultKey: String,
    val normalizedClaimHash: String,
    val refId: String,
    val verdict: CloudVerdict,
    val quote: String?,
    val quoteAnchor: EvidenceAnchor?,
    val approvedTextSha256: String,
    val alternativesDois: List<String>,
    val noDifferenceNote: Boolean,
    val adjudicator: Adjudicator,
    val inferenceSource: InferenceSourceTag,
    val promptVersion: String,
    val decidedAt: Long,
)

@Serializable data class PhysicalSource(
    val captureId: String,
    val photoSha256: String,
    val kind: PhysicalKind,
    val linkedRefId: String?,
    val pageLabel: String,
    val rowCropSha256: String?,
    val confirmedByAuthorAt: Long?,
    val entailmentConfirmedByAuthorAt: Long?,
)

@Serializable data class PhysicalResult(
    val resultKey: String,
    val normalizedClaimHash: String,
    val refId: String?,
    val verdict: PhysicalVerdict,
    val capture: PhysicalSource,
    val inferenceSource: InferenceSourceTag,
    val decidedAt: Long,
)

@Serializable data class RefFacts(
    val refId: String,
    val bibStatus: BibStatus,
    val retracted: Boolean,
    val checkMetadata: Boolean,
    val evidenceVersion: String,
    val hasEvidence: Boolean,
    val updatedSeq: Long,
)

@Serializable data class Selection(
    val evidenceVersion: String,
    val candidates: Int,
    val suspicious: Boolean,
    val seq: Long,
)

@Serializable data class ClauseRef(
    val refId: String,
    val selection: Selection?,
    val local: LocalResult?,
    val cloud: CloudResult?,
    val physical: PhysicalResult?,
)

@Serializable data class Versioned<T>(val value: T, val seq: Long)

@Serializable data class AuthorOverride(
    val dismissedState: ClauseState,
    val basis: OverrideBasis,
    val captureId: String?,
    val normalizedClaimHash: String,
    val refIdsKey: String,
    val note: String,
    val createdAt: Long,
)

@Serializable data class HeldNei(val since: Long)
@Serializable data class LabNoteFlag(val pageLabel: String, val confirmedByAuthorAt: Long)
@Serializable data class LabNoteMismatchItem(val captureId: String, val flag: Versioned<LabNoteFlag?>)
@Serializable data class B5Flags(val inconsistentWith: List<String> = emptyList())

@Serializable data class ClaimLedgerEntry(
    val claimId: String,
    val docId: String,
    val sentenceHash: String,
    val occurrenceIndex: Int,
    val clauseIndex: Int,
    val section: String,
    val subsection: String?,
    val span: TextRange,
    val claimText: String,
    val normalizedClaimHash: String,
    val baseline: BaselineTriage,
    val stage1: Stage1Result?,
    val citationKeys: List<String>,
    val possibleCitations: List<TextRange>,
    val refs: List<ClauseRef>,
    val heldNei: Versioned<HeldNei?>,
    val job: Versioned<Boolean>,
    val l0Error: L0Error?,
    val b5: B5Flags,
    val labNoteMismatch: List<LabNoteMismatchItem>,
    val suggestedRefIds: List<String>,
    val override: Versioned<AuthorOverride?>,
    val archived: Boolean,
    val updatedAt: Long,
)

// ───────────────────────── Policy and Context (`01` §2.2) ─────────────────────────

@Serializable data class CalibratedVariant(val schemaId: String, val reasoningCap: Int)

@Serializable data class ProfilePolicy(
    val path: Path,
    val authority: Map<Task, Authority>,
    val supportVerdicts: Authority,
    val calibratedVariant: CalibratedVariant,
)

@Serializable data class PolicySnapshot(
    val deviceProfile: String,
    val profiles: Map<String, ProfilePolicy>,
    val b4CountsAsReview: Boolean,
)

@Serializable data class PrivacyContext(
    val mode: PrivacyMode,
    val cloudAvailable: Boolean,
    val quotaExhausted: Boolean,
    val quotaResetAt: Long?,
)

@Serializable data class TransientEntry(val reason: TransientReason, val attempts: Int)

/** In-memory only; never serialized to Room. */
data class SessionFacts(val localUnavailable: Boolean, val transient: Map<String, TransientEntry>)

@Serializable data class EffectiveTriage(
    val atoms: List<Atom>,
    val worth: Worth,
    val claimType: ClaimType,
    val uncited: Boolean,
)

@Serializable data class RefStateEntry(val refId: String, val state: RefState)

@Serializable data class DerivedClause(
    val claimId: String,
    val triage: EffectiveTriage,
    val refStates: List<RefStateEntry>,
    val state: ClauseState,
    val category: MeterCategory?,
    val provenance: Provenance,
)

@Serializable data class CoverageMeter(
    val total: Int,
    val supported: Int,
    val reviewed: Int,
    val local: Int,
    val problems: Int,
    @SerialName("to_review") val toReview: Int,
    val waiting: Int,
    val unverifiable: Int,
    val unchecked: Int,
    val notYetChecked: Int,
    val notCheckable: Int,
    val numberMismatches: Int,
    val quotaExhausted: Boolean,
    val quotaResetAt: Long?,
    val byProvenance: Map<Provenance, Int>,
)

interface LedgerReducer {
    fun derive(
        entry: ClaimLedgerEntry,
        refFacts: Map<String, RefFacts>,
        policy: PolicySnapshot,
        mode: PrivacyContext,
        session: SessionFacts,
    ): DerivedClause

    fun category(state: ClauseState, policy: PolicySnapshot, mode: PrivacyContext): MeterCategory?

    fun meter(
        entries: List<ClaimLedgerEntry>,
        refFacts: Map<String, RefFacts>,
        policy: PolicySnapshot,
        mode: PrivacyContext,
        session: SessionFacts,
    ): CoverageMeter
}

// ───────────────────────── Events E1–E16 (`01` §4.4) ─────────────────────────

sealed interface LedgerEvent {
    data class ClauseCreated(val entry: ClaimLedgerEntry) : LedgerEvent
    data class BibResolved(
        val refId: String,
        val bibStatus: BibStatus,
        val retracted: Boolean,
        val checkMetadata: Boolean,
        val seq: Long,
    ) : LedgerEvent
    data class RetractionSnapshot(val refIds: List<String>) : LedgerEvent
    data class Stage1ResultArrived(val result: Stage1Result) : LedgerEvent
    data class LocalResultArrived(val claimId: String, val refId: String, val result: LocalResult) : LedgerEvent
    data class EvidenceChanged(
        val refId: String,
        val evidenceVersion: String,
        val hasEvidence: Boolean,
        val seq: Long,
    ) : LedgerEvent
    data class SelectionComputed(val claimId: String, val refId: String, val selection: Selection) : LedgerEvent
    data class CloudResultArrived(val claimId: String, val refId: String, val result: CloudResult) : LedgerEvent
    data class PhysicalResultArrived(val claimId: String, val result: PhysicalResult) : LedgerEvent
    data class ClauseEdited(val oldClaimIds: List<String>, val newSegmentation: List<ClaimLedgerEntry>) : LedgerEvent
    data class JobState(val claimId: String, val inFlight: Boolean, val seq: Long) : LedgerEvent
    data class HeldNeiChanged(val claimId: String, val value: HeldNei?, val seq: Long) : LedgerEvent
    data class OverrideChanged(val claimId: String, val value: AuthorOverride?, val seq: Long) : LedgerEvent
    data class B5Changed(val claimIds: List<String>) : LedgerEvent
    data class L0Timeout(val claimId: String) : LedgerEvent
    data class PolicyChanged(val snapshot: PolicySnapshot) : LedgerEvent
    data class LabNoteMismatchChanged(
        val claimId: String,
        val captureId: String,
        val value: LabNoteFlag?,
        val seq: Long,
    ) : LedgerEvent
}

// ───────────────────────── Constants, Identity Keys & RFC 8785 JCS ─────────────────────────

const val DEFAULT_PROMPT_VERSION = "p2.1"
val EMPTY_EVIDENCE_VERSION: String = sha256hex("")

val CONSERVATIVE_PROFILE: ProfilePolicy = ProfilePolicy(
    path = Path.B,
    authority = mapOf(
        Task.B1 to Authority.ADVISORY,
        Task.B2 to Authority.ADVISORY,
        Task.B3 to Authority.ADVISORY,
        Task.B5 to Authority.ADVISORY,
        Task.O2 to Authority.ADVISORY,
    ),
    supportVerdicts = Authority.ADVISORY,
    calibratedVariant = CalibratedVariant(schemaId = "", reasoningCap = 0),
)

val BUNDLED_SAMPLE_PRIVACY_CONTEXT: PrivacyContext = PrivacyContext(
    mode = PrivacyMode.CONFIDENTIAL,
    cloudAvailable = false,
    quotaExhausted = false,
    quotaResetAt = null,
)

val LEDGER_JSON = Json {
    encodeDefaults = true
    explicitNulls = true
    ignoreUnknownKeys = true
}

fun localResultKey(
    normalizedClaimHash: String,
    refId: String,
    evidenceVersion: String,
    promptVersion: String,
    modelProfile: String,
    schemaId: String,
    reasoningCap: Int,
): String = sha256hex(
    "L|$normalizedClaimHash|$refId|$evidenceVersion|$promptVersion|$modelProfile|$schemaId|$reasoningCap",
)

fun cloudResultKey(
    normalizedClaimHash: String,
    approvedTextSha256: String,
    refId: String,
    promptVersion: String,
    adjudicator: Adjudicator,
): String = sha256hex(
    "C|$normalizedClaimHash|$approvedTextSha256|$refId|$promptVersion|${adjudicator.name}",
)

fun physicalResultKey(
    normalizedClaimHash: String,
    refId: String?,
    photoSha256: String,
): String = sha256hex("P|$normalizedClaimHash|${refId ?: "LAB"}|$photoSha256")

fun stage1ResultKey(
    sentenceHash: String,
    promptVersion: String,
    modelProfile: String,
    schemaId: String,
): String = sha256hex("S1|$sentenceHash|$promptVersion|$modelProfile|$schemaId")

fun policyOf(policy: PolicySnapshot, profileName: String): ProfilePolicy {
    val found = policy.profiles[profileName] ?: return CONSERVATIVE_PROFILE
    val normalizedAuth = LinkedHashMap<Task, Authority>(5)
    for (task in Task.entries) {
        normalizedAuth[task] = found.authority[task] ?: Authority.ADVISORY
    }
    return ProfilePolicy(
        path = found.path,
        authority = normalizedAuth,
        supportVerdicts = found.supportVerdicts,
        calibratedVariant = CalibratedVariant(
            schemaId = found.calibratedVariant.schemaId,
            reasoningCap = found.calibratedVariant.reasoningCap,
        ),
    )
}

fun expectedStage1Key(
    sentenceHash: String,
    deviceProfile: String,
    promptVersion: String = DEFAULT_PROMPT_VERSION,
): String = stage1ResultKey(sentenceHash, promptVersion, deviceProfile, "TriageV1")

fun expectedLocalKeys(
    normalizedClaimHash: String,
    refId: String,
    evidenceVersion: String,
    policy: PolicySnapshot,
    promptVersion: String = DEFAULT_PROMPT_VERSION,
): Set<String> {
    val p = policy.deviceProfile
    val pp = policyOf(policy, p)
    val keys = LinkedHashSet<String>(3)
    if (pp.calibratedVariant.schemaId.isNotEmpty() && pp.calibratedVariant.reasoningCap > 0) {
        keys.add(
            localResultKey(
                normalizedClaimHash,
                refId,
                evidenceVersion,
                promptVersion,
                p,
                pp.calibratedVariant.schemaId,
                pp.calibratedVariant.reasoningCap,
            ),
        )
    }
    keys.add(
        localResultKey(
            normalizedClaimHash,
            refId,
            evidenceVersion,
            promptVersion,
            p,
            "VerdictV1_cap20",
            20,
        ),
    )
    if (pp.calibratedVariant.reasoningCap > 0) {
        keys.add(
            localResultKey(
                normalizedClaimHash,
                refId,
                evidenceVersion,
                promptVersion,
                p,
                "VerdictFlatV1",
                pp.calibratedVariant.reasoningCap,
            ),
        )
    }
    return keys
}

fun refIdsKeyOf(refs: List<ClauseRef>): String =
    refs.map { it.refId }.toSet().sortedWith(::compareCodeUnits).joinToString("|")

fun overrideKeyOf(
    docId: String,
    normalizedClaimHash: String,
    refIdsKey: String,
): String = "$docId|$normalizedClaimHash|$refIdsKey"

private fun escapeJcsString(s: String): String {
    val sb = StringBuilder(s.length + 2)
    sb.append('"')
    for (i in s.indices) {
        val c = s[i]
        when (c.code) {
            0x22 -> sb.append("\\\"")
            0x5C -> sb.append("\\\\")
            0x08 -> sb.append("\\b")
            0x0C -> sb.append("\\f")
            0x0A -> sb.append("\\n")
            0x0D -> sb.append("\\r")
            0x09 -> sb.append("\\t")
            in 0x00..0x1F -> {
                val hex = c.code.toString(16)
                sb.append("\\u00")
                if (hex.length == 1) sb.append('0')
                sb.append(hex)
            }
            else -> sb.append(c)
        }
    }
    sb.append('"')
    return sb.toString()
}

private fun formatJcsNumber(p: JsonPrimitive): String {
    val longVal = p.longOrNull
    if (longVal != null) {
        return if (longVal == 0L) "0" else longVal.toString()
    }
    val d = p.doubleOrNull ?: error("Unsupported JCS number primitive: ${p.content}")
    if (!d.isFinite()) {
        error("JCS cannot serialize non-finite number: ${p.content}")
    }
    if (d == 0.0) return "0"
    if (d >= -9_007_199_254_740_991.0 && d <= 9_007_199_254_740_991.0 && floor(d) == d) {
        return d.toLong().toString()
    }
    val s = d.toString()
    return if (s.endsWith(".0")) s.substring(0, s.length - 2) else s
}

/**
 * Canonical JSON serialization following RFC 8785:
 * object keys sorted ascending by UTF-16 code units, zero whitespace, ECMAScript-compatible numbers.
 */
fun jcsSerializeElement(el: JsonElement): String = when (el) {
    is JsonNull -> "null"
    is JsonPrimitive -> when {
        el.isString -> escapeJcsString(el.content)
        el.booleanOrNull != null -> if (el.booleanOrNull == true) "true" else "false"
        else -> formatJcsNumber(el)
    }
    is JsonArray -> {
        val sb = StringBuilder()
        sb.append('[')
        for (i in el.indices) {
            if (i > 0) sb.append(',')
            sb.append(jcsSerializeElement(el[i]))
        }
        sb.append(']')
        sb.toString()
    }
    is JsonObject -> {
        val sortedKeys = el.keys.sortedWith(::compareCodeUnits)
        val sb = StringBuilder()
        sb.append('{')
        var first = true
        for (k in sortedKeys) {
            val v = el[k] ?: continue
            if (!first) sb.append(',')
            first = false
            sb.append(escapeJcsString(k))
            sb.append(':')
            sb.append(jcsSerializeElement(v))
        }
        sb.append('}')
        sb.toString()
    }
}

inline fun <reified T> jcsSerialize(value: T): String =
    jcsSerializeElement(LEDGER_JSON.encodeToJsonElement(value))

inline fun <reified T> jcsHash(value: T): String =
    sha256hex(jcsSerialize(value))
