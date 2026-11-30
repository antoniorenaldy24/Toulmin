@file:UseSerializers(
    MetricClassSerializer::class,
    PComparatorSerializer::class,
    TupleSourceSerializer::class,
    TextRangeSerializer::class,
    QuantTupleSerializer::class,
)

package app.toulmin.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// ───────────────────────── Normative Constants (`03` §4.4–§4.5) ─────────────────────────

const val B5_JACCARD_SCALE: Int = 1_000_000_000
val B5_JACCARD_MIN_FIXED: Int = floor(0.35 * B5_JACCARD_SCALE + 0.5).toInt()
val B5_BASELINE_INCONSISTENT_JACCARD_FIXED: Int = floor(0.5 * B5_JACCARD_SCALE + 0.5).toInt()
const val B5_MAX_PARTNERS: Int = 3
const val B5_WINDOW_RADIUS_WORDS: Int = 20

val ATTRITION_SINGLE_CUES: Set<String> = hashSetOf(
    "completed",
    "analysed",
    "analyzed",
    "follow-up",
    "excluded",
    "withdrew",
    "withdrawn",
    "discontinued",
    "per-protocol",
    "evaluable",
    "remaining",
)

val ATTRITION_MULTI_WORD_CUES: List<List<String>> = listOf(
    listOf("followed", "up"),
    listOf("lost", "to", "follow-up"),
)

val ATTRITION_CUES: Set<String> = buildSet {
    addAll(ATTRITION_SINGLE_CUES)
    for (p in ATTRITION_MULTI_WORD_CUES) {
        add(p.joinToString(" "))
    }
}

// ───────────────────────── Public Models ─────────────────────────

@Serializable
enum class B5Verdict {
    INCONSISTENT,
    CONSISTENT_DIFFERENT_SUBSET,
    DIFFERENT_QUANTITY,
}

@Serializable
enum class B5CheckVerdict {
    DETERMINISTIC_CONSISTENT,
    INCONSISTENT,
    CONSISTENT_DIFFERENT_SUBSET,
    DIFFERENT_QUANTITY,
    ;

    fun toB5VerdictOrNull(): B5Verdict? = when (this) {
        DETERMINISTIC_CONSISTENT -> null
        INCONSISTENT -> B5Verdict.INCONSISTENT
        CONSISTENT_DIFFERENT_SUBSET -> B5Verdict.CONSISTENT_DIFFERENT_SUBSET
        DIFFERENT_QUANTITY -> B5Verdict.DIFFERENT_QUANTITY
    }
}

fun B5Verdict.toCheckVerdict(): B5CheckVerdict = when (this) {
    B5Verdict.INCONSISTENT -> B5CheckVerdict.INCONSISTENT
    B5Verdict.CONSISTENT_DIFFERENT_SUBSET -> B5CheckVerdict.CONSISTENT_DIFFERENT_SUBSET
    B5Verdict.DIFFERENT_QUANTITY -> B5CheckVerdict.DIFFERENT_QUANTITY
}

@Serializable
enum class B5CheckProvenance { DETERMINISTIC, ON_DEVICE }

@Serializable
data class B5Tuple(
    val tupleId: String,
    val docId: String,
    val claimId: String?,
    val sentenceHash: String,
    val occurrence: Int,
    val valueRaw: String,
    val unitRaw: String,
    val metricClass: MetricClass,
    val pComparator: PComparator?,
    val valueNorm: Double?,
    val valueLo: Double? = null,
    val valueHi: Double? = null,
    val sigDigits: Int = 0,
    val unitCanon: String,
    val keyLemmas: List<String>,
    val section: String,
    val source: TupleSource,
    val span: TextRange = TextRange(0, 0),
    val windowText: String,
) {
    fun toQuantTuple(): QuantTuple = QuantTuple(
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

    companion object {
        fun fromQuantTuple(
            t: QuantTuple,
            docId: String,
            claimId: String?,
            sentenceHash: String,
            occurrence: Int,
            windowText: String,
        ): B5Tuple = B5Tuple(
            tupleId = t.tupleId,
            docId = docId,
            claimId = claimId,
            sentenceHash = sentenceHash,
            occurrence = occurrence,
            valueRaw = t.valueRaw,
            unitRaw = t.unitRaw,
            metricClass = t.metricClass,
            pComparator = t.pComparator,
            valueNorm = t.valueNorm,
            valueLo = t.valueLo,
            valueHi = t.valueHi,
            sigDigits = t.sigDigits,
            unitCanon = t.unitCanon,
            keyLemmas = t.keyLemmas,
            section = t.section,
            source = t.source,
            span = t.span,
            windowText = windowText,
        )
    }
}

@Serializable
data class B5CheckRecord(
    val pairKey: String,
    val tupleA: String,
    val tupleB: String,
    val verdict: B5CheckVerdict,
    val provenance: B5CheckProvenance,
    val checkedAt: Long? = null,
)

@Serializable
data class B5CandidatePair(
    val pairKey: String,
    val tupleA: String,
    val tupleB: String,
    val jaccardFixed: Int,
    val sectionDistance: Int,
)

data class B5Index(
    val tuples: Map<String, B5Tuple> = emptyMap(),
    val lemmaIndex: Map<String, Set<String>> = emptyMap(),
    val keptByTuple: Map<String, List<B5CandidatePair>> = emptyMap(),
    val checks: Map<String, B5CheckRecord> = emptyMap(),
)

data class B5MutationBatch(
    val upsert: List<B5Tuple>? = null,
    val remove: List<String>? = null,
)

data class B5PairingJob(
    val docId: String,
    val metricClass: MetricClass,
    val affectedTupleIds: List<String>,
)

data class B5IncrementalResult(
    val index: B5Index,
    val jobs: List<B5PairingJob>,
    val keptPairs: List<B5CandidatePair>,
    val enqueuePairs: List<B5CandidatePair>,
    val deletedOrphanPairKeys: List<String>,
    val changedClaimIds: List<String>,
    val changedPairKeys: List<String>,
)

@Serializable
enum class B5BadgeKind { MANUSCRIPT_MISMATCH, LAB_NOTE_MISMATCH, NONE }

@Serializable
enum class B5DetailKind { DIFFERENT_SUBSET, ADVISORY_ASSESSMENT, NONE }

data class B5EffectiveOutcome(
    val verdict: B5CheckVerdict?,
    val baselineClass: B5Verdict?,
    val showBadge: Boolean,
    val badgeKind: B5BadgeKind,
    val detailKind: B5DetailKind,
)

data class B5CheckV1(
    val s1_what: String = "",
    val s2_same_population: Boolean,
    val s3_verdict: B5Verdict,
)

// ───────────────────────── Identity, Rounding & Similarity Helpers ─────────────────────────

private fun dedupeAndSortStrings(values: Iterable<String>): List<String> {
    val set = HashSet<String>()
    for (v in values) set.add(v)
    return set.sortedWith(::compareCodeUnits)
}

data class CanonicalPairKey(
    val pairKey: String,
    val tupleA: String,
    val tupleB: String,
)

fun pairKeyOf(tupleIdA: String, tupleIdB: String): CanonicalPairKey {
    val (tupleA, tupleB) = if (compareCodeUnits(tupleIdA, tupleIdB) <= 0) {
        tupleIdA to tupleIdB
    } else {
        tupleIdB to tupleIdA
    }
    return CanonicalPairKey(
        pairKey = sha256hex("$tupleA|$tupleB"),
        tupleA = tupleA,
        tupleB = tupleB,
    )
}

private fun splitRangeParts(lower: String): List<String> {
    val toIdx = lower.indexOf(" to ")
    if (toIdx != -1) {
        return listOf(
            trimSpace(lower.substring(0, toIdx)),
            trimSpace(lower.substring(toIdx + 4)),
        )
    }
    val parts = ArrayList<String>()
    var start = 0
    for (i in lower.indices) {
        val ch = lower[i]
        if (ch == '\u2013' || ch == '\u2014') {
            val left = trimSpace(lower.substring(start, i))
            if (left.isNotEmpty()) parts.add(left)
            start = i + 1
        } else if (ch == '-' && i > start) {
            val prev = lower[i - 1]
            if (prev != 'e' && prev != '^' && prev != '-') {
                val left = trimSpace(lower.substring(start, i))
                if (left.isNotEmpty()) parts.add(left)
                start = i + 1
            }
        }
    }
    val tail = trimSpace(lower.substring(start))
    if (tail.isNotEmpty()) parts.add(tail)
    return if (parts.isNotEmpty()) parts else listOf(lower)
}

private data class SeparatorStats(
    val dotCount: Int,
    val commaCount: Int,
    val lastDot: Int,
    val lastComma: Int,
    val digitsOnly: String,
)

private fun countDigitsAndStripSeparators(part: String): SeparatorStats {
    var dotCount = 0
    var commaCount = 0
    var lastDot = -1
    var lastComma = -1
    val digitsOnly = StringBuilder()
    for (i in part.indices) {
        val cu = part[i].code
        if (cu in 48..57) {
            digitsOnly.append(part[i])
        } else if (cu == 46) {
            dotCount += 1
            lastDot = i
        } else if (cu == 44) {
            commaCount += 1
            lastComma = i
        }
    }
    return SeparatorStats(dotCount, commaCount, lastDot, lastComma, digitsOnly.toString())
}

private fun countDigitsAfterIndex(text: String, idx: Int): Int {
    var count = 0
    for (i in (idx + 1) until text.length) {
        val cu = text[i].code
        if (cu in 48..57) count += 1
    }
    return count
}

private fun parseSignedIntStrict(text: String): Int? {
    val s = trimSpace(text)
    if (s.isEmpty()) return null
    var idx = 0
    if (s[0].code == 43 || s[0].code == 45) idx = 1
    if (idx >= s.length) return null
    for (i in idx until s.length) {
        val cu = s[i].code
        if (cu < 48 || cu > 57) return null
    }
    return s.toIntOrNull()
}

private fun isValidSingleThousandsPrefix(s: String, sepIdx: Int): Boolean {
    var digitCount = 0
    var firstDigit = 0
    for (i in 0 until sepIdx) {
        val cu = s[i].code
        if (cu in 48..57) {
            if (digitCount == 0) firstDigit = cu
            digitCount += 1
        } else if (digitCount > 0 || (cu != 32 && cu != 43 && cu != 45 && cu != 8722)) {
            return false
        }
    }
    return digitCount in 1..3 && firstDigit != 48
}

private fun decimalsOfSingleLiteral(s: String, unscaledValueNorm: Double? = null): Int {
    var mantissaPart = s
    var expShift = 0

    val powIdx = s.indexOf("10^")
    if (powIdx > 0) {
        var opPos = powIdx - 1
        while (opPos >= 0 && s[opPos].code == 32) opPos -= 1
        val opCh = if (opPos >= 0) s[opPos] else '\u0000'
        if (
            opPos > 0 &&
            (opCh == '\u00d7' || opCh == 'x' || opCh == '*' || opCh == '\u00b7' || opCh == '.')
        ) {
            val parsedExp = parseSignedIntStrict(s.substring(powIdx + 3))
            if (parsedExp != null) {
                mantissaPart = trimSpace(s.substring(0, opPos))
                expShift = parsedExp
            }
        }
    } else {
        val eIdx = s.lastIndexOf('e')
        if (eIdx > 0 && eIdx + 1 < s.length) {
            val parsedExp = parseSignedIntStrict(s.substring(eIdx + 1))
            if (parsedExp != null) {
                mantissaPart = trimSpace(s.substring(0, eIdx))
                expShift = parsedExp
            }
        }
    }

    val stats = countDigitsAndStripSeparators(mantissaPart)
    var decCount = 0

    if (stats.dotCount > 0 && stats.commaCount > 0) {
        val decSep = max(stats.lastDot, stats.lastComma)
        decCount = countDigitsAfterIndex(mantissaPart, decSep)
    } else if (stats.dotCount > 0) {
        if (stats.dotCount >= 2) {
            decCount = 0
        } else {
            val digitsAfter = countDigitsAfterIndex(mantissaPart, stats.lastDot)
            val parsedDigits = stats.digitsOnly.toDoubleOrNull()
            if (
                digitsAfter == 3 &&
                expShift == 0 &&
                isValidSingleThousandsPrefix(mantissaPart, stats.lastDot) &&
                unscaledValueNorm != null &&
                abs(unscaledValueNorm) >= 1000.0 &&
                parsedDigits != null &&
                abs(abs(unscaledValueNorm) - parsedDigits) <= 1e-6
            ) {
                decCount = 0
            } else {
                decCount = digitsAfter
            }
        }
    } else if (stats.commaCount > 0) {
        if (stats.commaCount >= 2) {
            decCount = 0
        } else {
            val digitsAfter = countDigitsAfterIndex(mantissaPart, stats.lastComma)
            if (
                digitsAfter == 3 &&
                expShift == 0 &&
                isValidSingleThousandsPrefix(mantissaPart, stats.lastComma)
            ) {
                if (unscaledValueNorm != null) {
                    val parsedDigits = stats.digitsOnly.toDoubleOrNull()
                    decCount = if (
                        abs(unscaledValueNorm) >= 1000.0 &&
                        parsedDigits != null &&
                        abs(abs(unscaledValueNorm) - parsedDigits) <= 1e-6
                    ) {
                        0
                    } else {
                        3
                    }
                } else {
                    decCount = 0
                }
            } else {
                decCount = digitsAfter
            }
        }
    }

    val effective = decCount - expShift
    return if (effective > 0) effective else 0
}

fun decimalsOf(valueRaw: String, unscaledValueNorm: Double? = null): Int {
    val lower = normLower(trimSpace(valueRaw))
    if (lower.isEmpty()) return 0
    val parts = splitRangeParts(lower)
    if (parts.size == 1) {
        return decimalsOfSingleLiteral(parts[0], unscaledValueNorm)
    }
    var maxDec = 0
    for (p in parts) {
        val d = decimalsOfSingleLiteral(p, null)
        if (d > maxDec) maxDec = d
    }
    return maxDec
}

fun unitFactorOf(unitRaw: String, unitCanon: String): Double {
    val rawLower = normLower(trimSpace(unitRaw))
    return when (unitCanon) {
        "mg" -> when (rawLower) {
            "kg" -> 1e6
            "g" -> 1000.0
            "\u03BCg", "ug", "mcg" -> 0.001
            "ng" -> 1e-6
            else -> 1.0
        }
        "s" -> when (rawLower) {
            "weeks", "week", "wk" -> 604800.0
            "days", "day", "d" -> 86400.0
            "hours", "hour", "hrs", "hr", "h" -> 3600.0
            "minutes", "minute", "min" -> 60.0
            "ms" -> 0.001
            else -> 1.0
        }
        "month" -> when (rawLower) {
            "years", "year", "yrs", "yr", "y" -> 12.0
            else -> 1.0
        }
        "mg/L" -> when (rawLower) {
            "g/dl" -> 10000.0
            "mg/ml", "g/l" -> 1000.0
            "mg/dl" -> 10.0
            "\u03BCg/l", "ug/l", "ng/ml" -> 0.001
            else -> 1.0
        }
        "mmol/L" -> when (rawLower) {
            "mol/l" -> 1000.0
            "\u03BCmol/l", "umol/l" -> 0.001
            "nmol/l" -> 1e-6
            else -> 1.0
        }
        "mg/kg" -> when (rawLower) {
            "g/kg" -> 1000.0
            "\u03BCg/kg", "ug/kg" -> 0.001
            else -> 1.0
        }
        else -> 1.0
    }
}

fun canonicalizeB5Section(section: String): String {
    val trimmedLower = normLower(trimSpace(section))
    if (trimmedLower.startsWith("lab:")) {
        return trimmedLower
    }
    return when (trimmedLower) {
        "abstract",
        "introduction",
        "methods",
        "results",
        "discussion",
        "limitations",
        "conclusion",
        "supplementary",
        "references",
        "unlabeled",
        -> trimmedLower
        else -> matchCanonicalSectionLabel(section, isFirstHeading = false)?.wireName ?: "unlabeled"
    }
}

fun sectionDistance(sectionA: String, sectionB: String): Int {
    val a = canonicalizeB5Section(sectionA)
    val b = canonicalizeB5Section(sectionB)
    if (a == b) return 0
    if (
        (a == "abstract" && (b == "results" || b == "conclusion")) ||
        (b == "abstract" && (a == "results" || a == "conclusion"))
    ) {
        return 1
    }
    return 2
}

fun jaccardScore(lemmasA: List<String>, lemmasB: List<String>): Double {
    if (lemmasA.isEmpty() && lemmasB.isEmpty()) return 0.0
    val setA = HashSet(lemmasA)
    val setB = HashSet(lemmasB)
    if (setA.isEmpty() && setB.isEmpty()) return 0.0
    var intersection = 0
    for (item in setA) {
        if (item in setB) intersection += 1
    }
    val union = setA.size + setB.size - intersection
    return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
}

fun jaccardFixed(lemmasA: List<String>, lemmasB: List<String>): Int =
    floor(jaccardScore(lemmasA, lemmasB) * B5_JACCARD_SCALE + 0.5).toInt()

private data class PInterval(
    val lo: Double,
    val hi: Double,
    val loClosed: Boolean,
    val hiClosed: Boolean,
)

private fun halfUlpDecimal(decimals: Int): Double =
    "5e${-decimals - 1}".toDouble()

private fun buildPInterval(t: B5Tuple): PInterval? {
    val v = t.valueNorm ?: return null
    return when (t.pComparator ?: PComparator.EQ) {
        PComparator.LT -> PInterval(0.0, v, loClosed = true, hiClosed = false)
        PComparator.LE -> PInterval(0.0, v, loClosed = true, hiClosed = true)
        PComparator.GT -> PInterval(v, 1.0, loClosed = false, hiClosed = true)
        PComparator.GE -> PInterval(v, 1.0, loClosed = true, hiClosed = true)
        PComparator.EQ -> {
            val tol = halfUlpDecimal(decimalsOf(t.valueRaw, v))
            PInterval(v - tol, v + tol, loClosed = true, hiClosed = true)
        }
    }
}

fun pCompatible(a: B5Tuple, b: B5Tuple): Boolean {
    val ia = buildPInterval(a) ?: return false
    val ib = buildPInterval(b) ?: return false

    val eps = 1e-12 * max(
        1.0,
        max(max(abs(ia.hi), abs(ib.hi)), max(abs(ia.lo), abs(ib.lo))),
    )

    var lo = ia.lo
    var loClosed = ia.loClosed
    if (abs(ib.lo - ia.lo) <= eps) {
        loClosed = ia.loClosed && ib.loClosed
    } else if (ib.lo > ia.lo) {
        lo = ib.lo
        loClosed = ib.loClosed
    }

    var hi = ia.hi
    var hiClosed = ia.hiClosed
    if (abs(ib.hi - ia.hi) <= eps) {
        hiClosed = ia.hiClosed && ib.hiClosed
    } else if (ib.hi < ia.hi) {
        hi = ib.hi
        hiClosed = ib.hiClosed
    }

    if (abs(lo - hi) <= eps) {
        return loClosed && hiClosed
    }
    return lo < hi
}

fun consistentValues(a: B5Tuple, b: B5Tuple): Boolean {
    val valA = a.valueNorm ?: return false
    val valB = b.valueNorm ?: return false
    if (a.metricClass == MetricClass.P_VALUE && b.metricClass == MetricClass.P_VALUE) {
        return pCompatible(a, b)
    }
    val facA = unitFactorOf(a.unitRaw, a.unitCanon)
    val facB = unitFactorOf(b.unitRaw, b.unitCanon)
    val tolA = halfUlpDecimal(decimalsOf(a.valueRaw, valA / facA)) * facA
    val tolB = halfUlpDecimal(decimalsOf(b.valueRaw, valB / facB)) * facB
    val tol = max(tolA, tolB)
    val diff = abs(valA - valB)
    val ulp = 1e-12 * max(max(1.0, abs(valA)), max(abs(valB), tol))
    return diff <= tol + ulp
}

fun isCandidatePairEligible(a: B5Tuple, b: B5Tuple): Boolean {
    if (a.docId != b.docId) return false
    if (a.tupleId == b.tupleId) return false
    if (a.metricClass != b.metricClass || a.metricClass == MetricClass.OTHER) return false
    if (!sameFamily(a.unitCanon, b.unitCanon)) return false
    if (a.sentenceHash == b.sentenceHash && a.occurrence == b.occurrence && a.source == b.source) {
        return false
    }
    if (a.valueNorm == null || b.valueNorm == null) return false
    return jaccardFixed(a.keyLemmas, b.keyLemmas) >= B5_JACCARD_MIN_FIXED
}

// ───────────────────────── Indexed Incremental Pairing (`03` §4.4) ─────────────────────────

private fun lemmaPostingKey(docId: String, metricClass: MetricClass, lemma: String): String =
    "$docId|${metricClass.wireName}|$lemma"

fun createB5Index(): B5Index = B5Index()

fun queryLemmaCandidates(index: B5Index, tuple: B5Tuple): List<String> {
    if (tuple.metricClass == MetricClass.OTHER || tuple.keyLemmas.isEmpty()) {
        return emptyList()
    }
    val matched = HashSet<String>()
    for (lemma in tuple.keyLemmas) {
        val posting = index.lemmaIndex[lemmaPostingKey(tuple.docId, tuple.metricClass, lemma)] ?: continue
        for (candidateId in posting) {
            if (candidateId != tuple.tupleId) {
                matched.add(candidateId)
            }
        }
    }
    return matched.sortedWith(::compareCodeUnits)
}

fun splitB5JobsByMetricClass(tuples: List<B5Tuple>): List<B5PairingJob> {
    data class Bucket(val docId: String, val metricClass: MetricClass, val ids: HashSet<String>)

    val buckets = HashMap<String, Bucket>()
    for (t in tuples) {
        if (t.metricClass == MetricClass.OTHER) continue
        val key = "${t.docId}|${t.metricClass.wireName}"
        val bucket = buckets.getOrPut(key) { Bucket(t.docId, t.metricClass, HashSet()) }
        bucket.ids.add(t.tupleId)
    }
    val keys = buckets.keys.sortedWith(::compareCodeUnits)
    return keys.map { k ->
        val b = buckets.getValue(k)
        B5PairingJob(
            docId = b.docId,
            metricClass = b.metricClass,
            affectedTupleIds = b.ids.sortedWith(::compareCodeUnits),
        )
    }
}

fun splitB5JobInHalf(job: B5PairingJob): Pair<B5PairingJob, B5PairingJob>? {
    if (job.affectedTupleIds.size <= 1) return null
    val mid = ceil(job.affectedTupleIds.size / 2.0).toInt()
    return B5PairingJob(
        docId = job.docId,
        metricClass = job.metricClass,
        affectedTupleIds = job.affectedTupleIds.subList(0, mid).toList(),
    ) to B5PairingJob(
        docId = job.docId,
        metricClass = job.metricClass,
        affectedTupleIds = job.affectedTupleIds.subList(mid, job.affectedTupleIds.size).toList(),
    )
}

private fun comparePairsCanonical(a: B5CandidatePair, b: B5CandidatePair): Int {
    val cmpA = compareCodeUnits(a.tupleA, b.tupleA)
    if (cmpA != 0) return cmpA
    return compareCodeUnits(a.tupleB, b.tupleB)
}

private fun addTupleToLemmaIndex(lemmaIndex: MutableMap<String, MutableSet<String>>, tuple: B5Tuple) {
    if (tuple.metricClass == MetricClass.OTHER) return
    for (lemma in tuple.keyLemmas) {
        val key = lemmaPostingKey(tuple.docId, tuple.metricClass, lemma)
        lemmaIndex.getOrPut(key) { HashSet() }.add(tuple.tupleId)
    }
}

private fun removeTupleFromLemmaIndex(lemmaIndex: MutableMap<String, MutableSet<String>>, tuple: B5Tuple) {
    if (tuple.metricClass == MetricClass.OTHER) return
    for (lemma in tuple.keyLemmas) {
        val key = lemmaPostingKey(tuple.docId, tuple.metricClass, lemma)
        val set = lemmaIndex[key] ?: continue
        set.remove(tuple.tupleId)
        if (set.isEmpty()) {
            lemmaIndex.remove(key)
        }
    }
}

private fun collectAllKeptPairsMap(keptByTuple: Map<String, List<B5CandidatePair>>): Map<String, B5CandidatePair> {
    val map = LinkedHashMap<String, B5CandidatePair>()
    for (list in keptByTuple.values) {
        for (pair in list) {
            if (pair.pairKey !in map) {
                map[pair.pairKey] = pair
            }
        }
    }
    return map
}

fun applyB5IncrementalUpdate(
    prevIndex: B5Index,
    batch: B5MutationBatch,
): B5IncrementalResult {
    val upserts = batch.upsert ?: emptyList()
    val removals = batch.remove ?: emptyList()

    val nextTuples = HashMap(prevIndex.tuples)
    val nextLemmaIndex = HashMap<String, MutableSet<String>>()
    for ((k, set) in prevIndex.lemmaIndex) {
        nextLemmaIndex[k] = HashSet(set)
    }
    val nextKeptByTuple = HashMap(prevIndex.keptByTuple)
    val nextChecks = HashMap(prevIndex.checks)

    val affectedIds = HashSet<String>()

    fun seedPreMutationPartners(tid: String) {
        val existing = prevIndex.tuples[tid]
        if (existing != null) {
            for (cid in queryLemmaCandidates(prevIndex, existing)) {
                affectedIds.add(cid)
            }
        }
        val prevKept = prevIndex.keptByTuple[tid]
        if (prevKept != null) {
            for (p in prevKept) {
                affectedIds.add(if (p.tupleA == tid) p.tupleB else p.tupleA)
            }
        }
    }

    for (rid in removals) {
        affectedIds.add(rid)
        seedPreMutationPartners(rid)
    }
    for (u in upserts) {
        affectedIds.add(u.tupleId)
        seedPreMutationPartners(u.tupleId)
    }

    for (rid in removals) {
        val old = nextTuples[rid]
        if (old != null) {
            removeTupleFromLemmaIndex(nextLemmaIndex, old)
            nextTuples.remove(rid)
        }
        nextKeptByTuple.remove(rid)
    }

    for (u in upserts) {
        val old = nextTuples[u.tupleId]
        if (old != null) {
            removeTupleFromLemmaIndex(nextLemmaIndex, old)
        }
        nextTuples[u.tupleId] = u
        addTupleToLemmaIndex(nextLemmaIndex, u)
    }

    val reusedIds = HashSet<String>()
    for (u in upserts) {
        if (u.tupleId in prevIndex.tuples) {
            reusedIds.add(u.tupleId)
        }
    }

    val deletedOrphanPairKeys = ArrayList<String>()
    for ((pk, chk) in nextChecks.entries.toList()) {
        if (chk.tupleA !in nextTuples || chk.tupleB !in nextTuples) {
            nextChecks.remove(pk)
            deletedOrphanPairKeys.add(pk)
        } else if (
            chk.provenance == B5CheckProvenance.DETERMINISTIC &&
            (chk.tupleA in reusedIds || chk.tupleB in reusedIds)
        ) {
            nextChecks.remove(pk)
        }
    }
    deletedOrphanPairKeys.sortWith(::compareCodeUnits)

    val postIndexView = B5Index(
        tuples = nextTuples,
        lemmaIndex = nextLemmaIndex,
        keptByTuple = nextKeptByTuple,
        checks = nextChecks,
    )
    for (u in upserts) {
        for (cid in queryLemmaCandidates(postIndexView, u)) {
            affectedIds.add(cid)
        }
    }

    val activeAffectedTuples = ArrayList<B5Tuple>()
    for (tid in affectedIds) {
        val t = nextTuples[tid]
        if (t != null) activeAffectedTuples.add(t)
    }

    val jobs = splitB5JobsByMetricClass(activeAffectedTuples)

    val lemmaSetCache = HashMap<String, Set<String>>()
    val canonSectionCache = HashMap<String, String>()
    val tolCache = HashMap<String, Double>()

    fun getLemmaSet(t: B5Tuple): Set<String> =
        lemmaSetCache.getOrPut(t.tupleId) { HashSet(t.keyLemmas) }

    fun getCanonSection(t: B5Tuple): String =
        canonSectionCache.getOrPut(t.tupleId) { canonicalizeB5Section(t.section) }

    fun getTol(t: B5Tuple): Double =
        tolCache.getOrPut(t.tupleId) {
            val fac = unitFactorOf(t.unitRaw, t.unitCanon)
            val valNorm = t.valueNorm!!
            halfUlpDecimal(decimalsOf(t.valueRaw, valNorm / fac)) * fac
        }

    data class DivergentRaw(
        val tupleA: String,
        val tupleB: String,
        val jaccardFixed: Int,
        val sectionDistance: Int,
    )

    for (job in jobs) {
        for (tid in job.affectedTupleIds) {
            val tupleT = nextTuples[tid]
            val valT = tupleT?.valueNorm
            if (tupleT == null || tupleT.metricClass == MetricClass.OTHER || valT == null) {
                nextKeptByTuple[tid] = emptyList()
                continue
            }

            val setT = getLemmaSet(tupleT)
            val secT = getCanonSection(tupleT)
            val tolT = if (tupleT.metricClass == MetricClass.P_VALUE) 0.0 else getTol(tupleT)
            val tReused = tid in reusedIds

            val candidateIds = queryLemmaCandidates(postIndexView, tupleT)
            val divergentRaw = ArrayList<DivergentRaw>()

            for (cid in candidateIds) {
                val tupleX = nextTuples[cid] ?: continue
                val valX = tupleX.valueNorm ?: continue
                if (tupleT.docId != tupleX.docId || tupleT.metricClass != tupleX.metricClass) continue
                if (!sameFamily(tupleT.unitCanon, tupleX.unitCanon)) continue
                if (
                    tupleT.sentenceHash == tupleX.sentenceHash &&
                    tupleT.occurrence == tupleX.occurrence &&
                    tupleT.source == tupleX.source
                ) {
                    continue
                }

                val setX = getLemmaSet(tupleX)
                var inter = 0
                for (item in setT) {
                    if (item in setX) inter += 1
                }
                val union = setT.size + setX.size - inter
                val jFixed = if (union == 0) 0 else floor((inter.toDouble() / union.toDouble()) * B5_JACCARD_SCALE + 0.5).toInt()
                if (jFixed < B5_JACCARD_MIN_FIXED) continue

                val isConsistent = if (tupleT.metricClass == MetricClass.P_VALUE) {
                    pCompatible(tupleT, tupleX)
                } else {
                    val tol = max(tolT, getTol(tupleX))
                    val diff = abs(valT - valX)
                    val ulp = 1e-12 * max(max(1.0, abs(valT)), max(abs(valX), tol))
                    diff <= tol + ulp
                }

                val (tupleA, tupleB) = if (compareCodeUnits(tupleT.tupleId, tupleX.tupleId) <= 0) {
                    tupleT.tupleId to tupleX.tupleId
                } else {
                    tupleX.tupleId to tupleT.tupleId
                }

                if (isConsistent) {
                    val pairKey = sha256hex("$tupleA|$tupleB")
                    nextChecks[pairKey] = B5CheckRecord(
                        pairKey = pairKey,
                        tupleA = tupleA,
                        tupleB = tupleB,
                        verdict = B5CheckVerdict.DETERMINISTIC_CONSISTENT,
                        provenance = B5CheckProvenance.DETERMINISTIC,
                    )
                    continue
                }

                if (nextChecks.isNotEmpty() && (tReused || cid in reusedIds)) {
                    val staleKey = sha256hex("$tupleA|$tupleB")
                    val existingChk = nextChecks[staleKey]
                    if (existingChk != null && existingChk.provenance == B5CheckProvenance.DETERMINISTIC) {
                        nextChecks.remove(staleKey)
                    }
                }

                val secX = getCanonSection(tupleX)
                val sDist = when {
                    secT == secX -> 0
                    (secT == "abstract" && (secX == "results" || secX == "conclusion")) ||
                        (secX == "abstract" && (secT == "results" || secT == "conclusion")) -> 1
                    else -> 2
                }

                divergentRaw.add(DivergentRaw(tupleA, tupleB, jFixed, sDist))
            }

            divergentRaw.sortWith { a, b ->
                if (a.jaccardFixed != b.jaccardFixed) b.jaccardFixed.compareTo(a.jaccardFixed)
                else if (a.sectionDistance != b.sectionDistance) a.sectionDistance.compareTo(b.sectionDistance)
                else {
                    val cmpA = compareCodeUnits(a.tupleA, b.tupleA)
                    if (cmpA != 0) cmpA else compareCodeUnits(a.tupleB, b.tupleB)
                }
            }

            val top3 = divergentRaw.take(B5_MAX_PARTNERS).map { raw ->
                B5CandidatePair(
                    pairKey = sha256hex("${raw.tupleA}|${raw.tupleB}"),
                    tupleA = raw.tupleA,
                    tupleB = raw.tupleB,
                    jaccardFixed = raw.jaccardFixed,
                    sectionDistance = raw.sectionDistance,
                )
            }
            nextKeptByTuple[tid] = top3
        }
    }

    val finalIndex = B5Index(
        tuples = nextTuples,
        lemmaIndex = nextLemmaIndex,
        keptByTuple = nextKeptByTuple,
        checks = nextChecks,
    )

    val prevKeptMap = collectAllKeptPairsMap(prevIndex.keptByTuple)
    val nextKeptMap = collectAllKeptPairsMap(finalIndex.keptByTuple)

    val keptPairs = nextKeptMap.values.sortedWith(::comparePairsCanonical)
    val enqueuePairs = keptPairs.filter { it.pairKey !in finalIndex.checks }

    val allPairKeys = HashSet<String>().apply {
        addAll(prevKeptMap.keys)
        addAll(nextKeptMap.keys)
        addAll(prevIndex.checks.keys)
        addAll(finalIndex.checks.keys)
    }

    val changedPairKeys = ArrayList<String>()
    val changedClaimSet = HashSet<String>()

    for (pk in allPairKeys) {
        val wasKept = pk in prevKeptMap
        val isKept = pk in nextKeptMap
        val prevChk = prevIndex.checks[pk]
        val nextChk = finalIndex.checks[pk]

        var pairChanged = wasKept != isKept ||
            prevChk?.verdict != nextChk?.verdict ||
            prevChk?.provenance != nextChk?.provenance

        if (!pairChanged && wasKept && isKept) {
            val prevPair = prevKeptMap.getValue(pk)
            val nextPair = nextKeptMap.getValue(pk)
            if (prevPair.tupleA in reusedIds || prevPair.tupleB in reusedIds) {
                if (prevPair.sectionDistance != nextPair.sectionDistance) {
                    pairChanged = true
                } else {
                    val prevA = prevIndex.tuples[prevPair.tupleA]
                    val prevB = prevIndex.tuples[prevPair.tupleB]
                    val nextA = finalIndex.tuples[nextPair.tupleA]
                    val nextB = finalIndex.tuples[nextPair.tupleB]
                    if (
                        prevA != null &&
                        prevB != null &&
                        nextA != null &&
                        nextB != null &&
                        classifyB5Baseline(prevA, prevB) != classifyB5Baseline(nextA, nextB)
                    ) {
                        pairChanged = true
                    }
                }
            }
        }

        if (pairChanged) {
            changedPairKeys.add(pk)
            val pairRef = nextKeptMap[pk] ?: prevKeptMap[pk]
            val chkRef = nextChk ?: prevChk
            val tidA = pairRef?.tupleA ?: chkRef?.tupleA
            val tidB = pairRef?.tupleB ?: chkRef?.tupleB
            if (tidA != null && tidB != null) {
                val tA = finalIndex.tuples[tidA] ?: prevIndex.tuples[tidA]
                val tB = finalIndex.tuples[tidB] ?: prevIndex.tuples[tidB]
                if (tA?.claimId != null) changedClaimSet.add(tA.claimId)
                if (tB?.claimId != null) changedClaimSet.add(tB.claimId)
            }
        }
    }

    changedPairKeys.sortWith(::compareCodeUnits)
    val changedClaimIds = dedupeAndSortStrings(changedClaimSet)

    return B5IncrementalResult(
        index = finalIndex,
        jobs = jobs,
        keptPairs = keptPairs,
        enqueuePairs = enqueuePairs,
        deletedOrphanPairKeys = deletedOrphanPairKeys,
        changedClaimIds = changedClaimIds,
        changedPairKeys = changedPairKeys,
    )
}

fun recomputeB5Full(
    tuples: List<B5Tuple>,
    preservedOnDeviceChecks: List<B5CheckRecord>? = null,
): B5IncrementalResult {
    val ordered = tuples.sortedWith { a, b -> compareCodeUnits(a.tupleId, b.tupleId) }
    var base = createB5Index()
    if (!preservedOnDeviceChecks.isNullOrEmpty()) {
        val checks = HashMap<String, B5CheckRecord>()
        for (c in preservedOnDeviceChecks) {
            if (c.provenance == B5CheckProvenance.ON_DEVICE) {
                checks[c.pairKey] = c
            }
        }
        base = base.copy(checks = checks)
    }
    return applyB5IncrementalUpdate(base, B5MutationBatch(upsert = ordered))
}

data class RecordB5L1CheckResult(
    val index: B5Index,
    val record: B5CheckRecord,
    val changedClaimIds: List<String>,
)

fun recordB5L1Check(
    index: B5Index,
    tupleIdA: String,
    tupleIdB: String,
    decoded: B5CheckV1,
    checkedAt: Long? = null,
): RecordB5L1CheckResult {
    val (pairKey, tupleA, tupleB) = pairKeyOf(tupleIdA, tupleIdB)
    val checkedVerdict = checkL1B5Output(decoded).toCheckVerdict()
    val record = B5CheckRecord(
        pairKey = pairKey,
        tupleA = tupleA,
        tupleB = tupleB,
        verdict = checkedVerdict,
        provenance = B5CheckProvenance.ON_DEVICE,
        checkedAt = checkedAt,
    )

    val prev = index.checks[pairKey]
    val checks = HashMap(index.checks)
    checks[pairKey] = record

    val changedClaimSet = HashSet<String>()
    if (prev?.verdict != record.verdict || prev.provenance != record.provenance) {
        val tA = index.tuples[tupleA]
        val tB = index.tuples[tupleB]
        if (tA?.claimId != null) changedClaimSet.add(tA.claimId)
        if (tB?.claimId != null) changedClaimSet.add(tB.claimId)
    }

    return RecordB5L1CheckResult(
        index = index.copy(checks = checks),
        record = record,
        changedClaimIds = dedupeAndSortStrings(changedClaimSet),
    )
}

// ───────────────────────── 3-Class Baseline & L1 Outcome (`03` §4.5–§4.6) ─────────────────────────

private fun isCueWordChar(
    cp: Int,
    prevIsLetter: Boolean,
    curCharCode: Int,
    nextCharCode: Int?,
): Boolean {
    if (curCharCode == 45) {
        if (nextCharCode == null) return false
        val nextIsAlpha =
            (nextCharCode in 97..122) ||
                isLetter(nextCharCode, false) ||
                isDigit(nextCharCode)
        return prevIsLetter && nextIsAlpha
    }
    return isLetter(cp, prevIsLetter) || isDigit(cp)
}

private fun tokenizeAttritionWords(windowText: String): List<String> {
    val prep = prepareInput(windowText, PrepareInputOptions(applyLatex = true))
    val text = prep.normLowerText
    val n = text.length
    val words = ArrayList<String>()

    var i = 0
    while (i < n) {
        val u = codePointAtSafe(text, i)
        val startsLetter = isLetter(u.cp, false)
        if (!startsLetter && !isDigit(u.cp)) {
            i += u.len
            continue
        }
        val start = i
        i += u.len
        var prevIsLetter = startsLetter
        while (i < n) {
            val cu = text[i].code
            val nextCu = if (i + 1 < n) text[i + 1].code else null
            if (cu == 45) {
                if (isCueWordChar(45, prevIsLetter, 45, nextCu)) {
                    i += 1
                    prevIsLetter = true
                    continue
                }
                break
            }
            val curU = codePointAtSafe(text, i)
            val curIsLetter = isLetter(curU.cp, prevIsLetter)
            if (curIsLetter || isDigit(curU.cp)) {
                i += curU.len
                prevIsLetter = curIsLetter
            } else {
                break
            }
        }
        words.add(text.substring(start, i))
    }
    return words
}

fun containsAttritionCue(windowText: String): Boolean {
    val words = tokenizeAttritionWords(windowText)
    for (i in words.indices) {
        if (words[i] in ATTRITION_SINGLE_CUES) {
            return true
        }
        for (phrase in ATTRITION_MULTI_WORD_CUES) {
            if (i + phrase.size <= words.size) {
                var matched = true
                for (j in phrase.indices) {
                    if (words[i + j] != phrase[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return true
            }
        }
    }
    return false
}

fun classifyB5Baseline(a: B5Tuple, b: B5Tuple): B5Verdict {
    if (consistentValues(a, b)) {
        return B5Verdict.DIFFERENT_QUANTITY
    }

    val valA = a.valueNorm
    val valB = b.valueNorm
    if (
        a.metricClass == b.metricClass &&
        (a.metricClass == MetricClass.SAMPLE_SIZE || a.metricClass == MetricClass.COUNT) &&
        valA != null &&
        valB != null &&
        valA != valB
    ) {
        val smaller = if (valA < valB) a else b
        if (containsAttritionCue(smaller.windowText)) {
            return B5Verdict.CONSISTENT_DIFFERENT_SUBSET
        }
    }

    if (
        jaccardFixed(a.keyLemmas, b.keyLemmas) >= B5_BASELINE_INCONSISTENT_JACCARD_FIXED &&
        sectionDistance(a.section, b.section) <= 1
    ) {
        return B5Verdict.INCONSISTENT
    }

    return B5Verdict.DIFFERENT_QUANTITY
}

fun checkL1B5Output(decoded: B5CheckV1): B5Verdict {
    if (decoded.s3_verdict == B5Verdict.INCONSISTENT && !decoded.s2_same_population) {
        return B5Verdict.DIFFERENT_QUANTITY
    }
    return decoded.s3_verdict
}

fun resolveEffectiveB5Outcome(
    a: B5Tuple,
    b: B5Tuple,
    checkRecord: B5CheckRecord?,
    authority: Authority,
): B5EffectiveOutcome {
    val isLabNote = a.source == TupleSource.LAB_NOTE || b.source == TupleSource.LAB_NOTE
    val badgeKind = if (isLabNote) B5BadgeKind.LAB_NOTE_MISMATCH else B5BadgeKind.MANUSCRIPT_MISMATCH

    if (checkRecord != null && checkRecord.verdict == B5CheckVerdict.DETERMINISTIC_CONSISTENT) {
        return B5EffectiveOutcome(
            verdict = B5CheckVerdict.DETERMINISTIC_CONSISTENT,
            baselineClass = null,
            showBadge = false,
            badgeKind = B5BadgeKind.NONE,
            detailKind = B5DetailKind.NONE,
        )
    }

    if (authority == Authority.AUTHORITATIVE) {
        val verdict = checkRecord?.verdict
        if (verdict == B5CheckVerdict.INCONSISTENT) {
            return B5EffectiveOutcome(
                verdict = verdict,
                baselineClass = null,
                showBadge = true,
                badgeKind = badgeKind,
                detailKind = B5DetailKind.NONE,
            )
        }
        if (verdict == B5CheckVerdict.CONSISTENT_DIFFERENT_SUBSET) {
            return B5EffectiveOutcome(
                verdict = verdict,
                baselineClass = null,
                showBadge = false,
                badgeKind = B5BadgeKind.NONE,
                detailKind = B5DetailKind.DIFFERENT_SUBSET,
            )
        }
        return B5EffectiveOutcome(
            verdict = verdict,
            baselineClass = null,
            showBadge = false,
            badgeKind = B5BadgeKind.NONE,
            detailKind = B5DetailKind.NONE,
        )
    }

    val baselineClass = classifyB5Baseline(a, b)
    val showBadge = baselineClass == B5Verdict.INCONSISTENT
    return B5EffectiveOutcome(
        verdict = checkRecord?.verdict,
        baselineClass = baselineClass,
        showBadge = showBadge,
        badgeKind = if (showBadge) badgeKind else B5BadgeKind.NONE,
        detailKind = if (checkRecord != null) B5DetailKind.ADVISORY_ASSESSMENT else B5DetailKind.NONE,
    )
}

fun computeB5InconsistentWith(
    index: B5Index,
    claimId: String,
    authority: Authority,
): List<String> {
    val partners = HashSet<String>()
    val keptMap = collectAllKeptPairsMap(index.keptByTuple)

    for (pair in keptMap.values) {
        val tA = index.tuples[pair.tupleA] ?: continue
        val tB = index.tuples[pair.tupleB] ?: continue
        if (tA.claimId != claimId && tB.claimId != claimId) continue
        val otherClaimId = if (tA.claimId == claimId) tB.claimId else tA.claimId
        if (otherClaimId == null || otherClaimId == claimId) continue

        val outcome = resolveEffectiveB5Outcome(tA, tB, index.checks[pair.pairKey], authority)
        if (outcome.showBadge) {
            partners.add(otherClaimId)
        }
    }
    return dedupeAndSortStrings(partners)
}

fun createB5PartnerResolver(index: B5Index, authority: Authority): (String) -> List<String> =
    { claimId -> computeB5InconsistentWith(index, claimId, authority) }

// ───────────────────────── Prose, Table & Lab-Note Extraction (`03` §4.1–§4.2) ─────────────────────────

private fun normalizePromptTextForB5(text: String, format: SourceFormat?): String {
    var out = text
    if ("$" in out || (format == SourceFormat.LATEX && ("\\(" in out || "\\[" in out))) {
        val masked = preMask(out, format ?: SourceFormat.MD)
        if (masked.mathRegions.isNotEmpty()) {
            val sorted = masked.mathRegions.sortedBy { it.start }
            val rebuilt = StringBuilder(out.length)
            var cursor = 0
            for (mr in sorted) {
                if (mr.start < cursor) continue
                rebuilt.append(out, cursor, mr.start)
                rebuilt.append(mr.text)
                cursor = mr.end
            }
            rebuilt.append(out, cursor, out.length)
            out = rebuilt.toString()
        }
    }
    if ("\\" in out) {
        out = applyLatexSubstitutions(out).text
    }
    return out
}

private fun extractWindowTextFromWordSpans(
    text: String,
    wordSpans: List<WordSpan>,
    span: TextRange,
    radiusWords: Int,
): String {
    if (wordSpans.isEmpty()) {
        val sliced = trimSpace(text.substring(span.start, span.end))
        return if (sliced.isNotEmpty()) sliced else trimSpace(text)
    }

    var lo = 0
    var hi = wordSpans.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (wordSpans[mid].end <= span.start) {
            lo = mid + 1
        } else {
            hi = mid
        }
    }

    val firstOverlap: Int
    var lastOverlap: Int
    if (lo < wordSpans.size && wordSpans[lo].start < span.end) {
        firstOverlap = lo
        lastOverlap = lo
        while (lastOverlap + 1 < wordSpans.size && wordSpans[lastOverlap + 1].start < span.end) {
            lastOverlap += 1
        }
    } else {
        firstOverlap = max(0, lo - 1)
        lastOverlap = firstOverlap
    }

    val startWord = max(0, firstOverlap - radiusWords)
    val endWord = min(wordSpans.size - 1, lastOverlap + radiusWords)
    val sliceStart = min(wordSpans[startWord].start, span.start)
    val sliceEnd = max(wordSpans[endWord].end, span.end)
    return trimSpace(text.substring(sliceStart, sliceEnd))
}

fun extractWindowText(
    text: String,
    span: TextRange,
    radiusWords: Int = B5_WINDOW_RADIUS_WORDS,
): String = extractWindowTextFromWordSpans(text, extractWordSpans(text), span, radiusWords)

data class ExtractProseB5Input(
    val docId: String,
    val claimId: String?,
    val text: String,
    val section: String,
    val sentenceHash: String? = null,
    val occurrence: Int? = null,
    val source: TupleSource? = null,
    val lang: String? = null,
    val format: SourceFormat? = null,
    val citationSpans: List<TextRange>? = null,
)

fun extractProseB5Tuples(input: ExtractProseB5Input): List<B5Tuple> {
    val promptText = normalizePromptTextForB5(input.text, input.format)
    val useRawCitationSpans = promptText == input.text

    val sentenceHash = input.sentenceHash ?: sha256hex(
        prepareInput(
            promptText,
            PrepareInputOptions(lang = input.lang, format = input.format, applyLatex = false),
        ).normLowerText,
    )
    val occurrence = input.occurrence ?: 0

    val citationSpans = when {
        useRawCitationSpans && input.citationSpans != null -> input.citationSpans
        "[" in promptText || "(" in promptText || "\\" in promptText ->
            scanCitations(promptText).map { m -> TextRange(m.start, m.end) }
        else -> emptyList()
    }

    val tuples = extractQuantities(
        promptText,
        ExtractQuantitiesOptions(
            docId = input.docId,
            sentenceHash = sentenceHash,
            occurrenceIndex = occurrence,
            section = input.section,
            source = input.source ?: TupleSource.MANUSCRIPT,
            lang = input.lang,
            format = input.format,
            citationSpans = citationSpans,
            applyLatex = false,
        ),
    )

    if (tuples.isEmpty()) return emptyList()
    val wordSpans = extractWordSpans(promptText)
    return tuples.map { t ->
        B5Tuple.fromQuantTuple(
            t = t,
            docId = input.docId,
            claimId = input.claimId,
            sentenceHash = sentenceHash,
            occurrence = occurrence,
            windowText = extractWindowTextFromWordSpans(promptText, wordSpans, t.span, B5_WINDOW_RADIUS_WORDS),
        )
    }
}

data class ExtractTableB5Input(
    val docId: String,
    val table: ExtractedTable,
    val tableIndex: Int? = null,
    val lang: String? = null,
    val source: TupleSource? = null,
)

private val NUMBER_WORD_TRIGGERS: Set<String> = hashSetOf(
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen",
    "twenty",
    "thirty",
    "forty",
    "fifty",
    "sixty",
    "seventy",
    "eighty",
    "ninety",
    "hundred",
    "thousand",
    "million",
    "billion",
)

private fun cellMayContainQuantity(cellText: String): Boolean {
    val n = cellText.length
    for (i in 0 until n) {
        val cu = cellText[i].code
        if (cu in 48..57 || cu == 92 || cu >= 0x80) {
            return true
        }
    }
    val word = StringBuilder()
    for (i in 0 until n) {
        val cu = cellText[i].code
        val isLowerAscii = cu in 97..122
        val isUpperAscii = cu in 65..90
        if (isLowerAscii || isUpperAscii) {
            word.append(if (isUpperAscii) (cu + 32).toChar() else cellText[i])
        } else if (word.isNotEmpty()) {
            if (word.toString() in NUMBER_WORD_TRIGGERS) return true
            word.setLength(0)
        }
    }
    return word.isNotEmpty() && word.toString() in NUMBER_WORD_TRIGGERS
}

private fun countSpacesAndHyphens(text: String): Int {
    var count = 0
    for (i in text.indices) {
        val cu = text[i].code
        if (cu == 32 || cu == 45) count += 1
    }
    return count
}

fun extractTableB5Tuples(input: ExtractTableB5Input): List<B5Tuple> {
    val docId = input.docId
    val table = input.table
    val tableIdx = input.tableIndex ?: 0
    val section = table.section.label.wireName
    val source = input.source ?: TupleSource.MANUSCRIPT
    val tableFormat = if (table.sourceKind == "latex_tabular") SourceFormat.LATEX else SourceFormat.MD
    val headersNorm = table.headers.map { normalizePromptTextForB5(it, tableFormat) }
    val headersTrimmed = headersNorm.map { trimSpace(it) }
    val headerLowers = headersNorm.map { normLower(it) }
    val out = ArrayList<B5Tuple>()

    for (r in table.rows.indices) {
        val row = table.rows[r]
        val rawRowLabel = row.getOrElse(0) { "" }
        val rowLabel = normalizePromptTextForB5(rawRowLabel, tableFormat)
        val rowLabelTrimmed = trimSpace(rowLabel)
        val rowLabelLower = normLower(rowLabel)
        for (c in row.indices) {
            val rawCellText = row[c]
            if (trimSpace(rawCellText).isEmpty() || !cellMayContainQuantity(rawCellText)) continue
            val cellText = normalizePromptTextForB5(rawCellText, tableFormat)
            val cellTrimmed = trimSpace(cellText)
            if (cellTrimmed.isEmpty()) continue

            val tableHeader = headersNorm.getOrElse(c) { "" }
            val tableHeaderTrimmed = headersTrimmed.getOrElse(c) { "" }
            val tableHeaderLower = headerLowers.getOrElse(c) { "" }
            val cellRowLabel = if (c > 0) rowLabel else ""
            val cellRowLabelTrimmed = if (c > 0) rowLabelTrimmed else ""
            val cellRowLabelLower = if (c > 0) rowLabelLower else ""
            val cellSentenceHash = sha256hex(
                "table:$tableIdx|r:$r|c:$c|$tableHeaderLower|$cellRowLabelLower|${normLower(cellText)}",
            )
            val cellOccurrence = r * max(1, max(table.headers.size, row.size)) + c

            val cellTuples = extractQuantities(
                cellText,
                ExtractQuantitiesOptions(
                    docId = docId,
                    sentenceHash = cellSentenceHash,
                    occurrenceIndex = cellOccurrence,
                    section = section,
                    source = source,
                    lang = input.lang,
                    tableHeader = tableHeader,
                    rowLabel = cellRowLabel,
                    citationSpans = emptyList(),
                    applyLatex = false,
                ),
            )
            if (cellTuples.isEmpty()) continue

            var fullCellWindow = cellTrimmed
            if (tableHeaderTrimmed.isNotEmpty()) {
                fullCellWindow = "$tableHeaderTrimmed \u2014 $fullCellWindow"
            }
            if (cellRowLabelTrimmed.isNotEmpty()) {
                fullCellWindow = "$cellRowLabelTrimmed \u2014 $fullCellWindow"
            }
            val fastWindow = if (countSpacesAndHyphens(fullCellWindow) <= B5_WINDOW_RADIUS_WORDS) {
                fullCellWindow
            } else {
                null
            }
            val cellWordSpans = if (fastWindow == null) extractWordSpans(fullCellWindow) else null

            for (t in cellTuples) {
                out.add(
                    B5Tuple.fromQuantTuple(
                        t = t,
                        docId = docId,
                        claimId = null,
                        sentenceHash = cellSentenceHash,
                        occurrence = cellOccurrence,
                        windowText = fastWindow ?: extractWindowTextFromWordSpans(
                            fullCellWindow,
                            cellWordSpans!!,
                            TextRange(0, fullCellWindow.length),
                            B5_WINDOW_RADIUS_WORDS,
                        ),
                    ),
                )
            }
        }
    }
    return out
}

fun extractDocumentTablesB5Tuples(
    sourceText: String,
    format: SourceFormat,
    docId: String,
    lang: String? = null,
): List<B5Tuple> {
    val masked = preMask(sourceText, format)
    val out = ArrayList<B5Tuple>()
    for (i in masked.tables.indices) {
        val tbl = masked.tables[i]
        out.addAll(
            extractTableB5Tuples(
                ExtractTableB5Input(
                    docId = docId,
                    table = tbl,
                    tableIndex = i,
                    lang = lang,
                ),
            ),
        )
    }
    return out
}

data class ExtractLabNoteB5Input(
    val docId: String,
    val ocrText: String,
    val photoSha256: String,
    val occurrence: Int? = null,
    val lang: String? = null,
)

fun extractLabNoteB5Tuples(input: ExtractLabNoteB5Input): List<B5Tuple> {
    val section = "lab:${input.photoSha256.take(12)}"
    return extractProseB5Tuples(
        ExtractProseB5Input(
            docId = input.docId,
            claimId = null,
            text = input.ocrText,
            section = section,
            occurrence = input.occurrence,
            source = TupleSource.LAB_NOTE,
            lang = input.lang,
        ),
    )
}
