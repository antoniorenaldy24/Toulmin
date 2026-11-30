package app.toulmin.core

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

// ───────────────────────── Normative Constants (`03` §2.3) ─────────────────────────

const val CONTAINMENT_MIN: Double = 0.75
const val NEG_MARGIN: Int = 4
const val SCOPE_LOOKBACK: Int = 12
const val MIN_FRAGMENT_CONTENT: Int = 3
const val MIN_SPAN_CONTENT: Int = 3
const val MIN_CLAIM_OVERLAP: Int = 2
const val MEASURE_REACH: Int = 3

val NEGATION_CUES: Set<String> = hashSetOf(
    "no",
    "not",
    "without",
    "neither",
    "nor",
    "never",
    "none",
    "cannot",
    "lack",
    "lacks",
    "lacked",
    "lacking",
    "absence",
    "absent",
    "fail",
    "fails",
    "failed",
    "failure",
    "unable",
    "insignificant",
    "nonsignificant",
    "unchanged",
)

val SOFT_NEG: Set<String> = hashSetOf("similar", "comparable")

val NEGATION_PREFIX_LIST: List<String> = listOf("non", "un", "in")

val NEGATION_PREFIX_STEMS: Set<String> = hashSetOf(
    "significant",
    "significantly",
    "effective",
    "inferior",
    "superior",
    "different",
    "changed",
)

val NON_NEGATING_IDIOMS: List<List<String>> = listOf(
    listOf("none", "the", "less"),
    listOf("no", "longer", "than"),
    listOf("no", "less", "than"),
    listOf("not", "only"),
    listOf("no", "doubt"),
    listOf("not", "until"),
    listOf("not", "least"),
    listOf("not", "inconsistent"),
    listOf("nonetheless"),
)

private val NEG_EXCL_BEFORE_FAILURE: Set<String> = hashSetOf(
    "heart",
    "cardiac",
    "renal",
    "kidney",
    "liver",
    "hepatic",
    "respiratory",
    "organ",
    "multiorgan",
    "treatment",
    "graft",
    "ovarian",
    "engine",
    "system",
)

private val NEG_EXCL_AFTER_FAILURE: Set<String> = hashSetOf(
    "rate",
    "rates",
    "time",
    "mode",
    "modes",
)

private val NEG_EXCL_AFTER_SOFT: Set<String> = hashSetOf(
    "method",
    "methods",
    "approach",
    "design",
    "protocol",
    "procedure",
    "to",
)

val STRONG_NEG: Set<String> = hashSetOf(
    "no",
    "not",
    "without",
    "never",
    "neither",
    "nor",
    "none",
    "cannot",
    "lack",
    "lacks",
    "lacked",
    "lacking",
    "absence",
)

val COMPLEMENTIZERS: Set<String> = hashSetOf("that", "whether", "of", "for", "on")

val CLAUSE_STOP_PUNCT: Set<String> = hashSetOf(",", ";", ":", "(", ")")

val CLAUSE_STOP_CONJ: Set<String> = hashSetOf(
    "and",
    "but",
    "whereas",
    "while",
    "although",
    "though",
    "however",
    "yet",
)

val CONCESSIVE: Set<String> = hashSetOf(
    "although",
    "though",
    "but",
    "however",
    "yet",
)

val QTY_UP: Set<String> = hashSetOf(
    "increase",
    "increased",
    "increases",
    "increasing",
    "rise",
    "rose",
    "risen",
    "rising",
    "higher",
    "greater",
    "more",
    "elevated",
    "raised",
    "gain",
    "gained",
    "enhanced",
    "larger",
    "longer",
)

val QTY_DOWN: Set<String> = hashSetOf(
    "decrease",
    "decreased",
    "decreases",
    "decreasing",
    "reduce",
    "reduced",
    "reduces",
    "reduction",
    "decline",
    "declined",
    "fell",
    "fall",
    "falls",
    "lower",
    "lowered",
    "less",
    "fewer",
    "drop",
    "dropped",
    "diminished",
    "smaller",
    "shorter",
)

val VAL_POS: Set<String> = hashSetOf(
    "improve",
    "improved",
    "improves",
    "improvement",
    "better",
    "benefit",
    "benefits",
    "beneficial",
    "alleviated",
    "relieved",
    "protective",
)

val VAL_NEG: Set<String> = hashSetOf(
    "worsen",
    "worsened",
    "worse",
    "worsening",
    "impaired",
    "deteriorated",
    "deterioration",
    "harm",
    "harmful",
    "aggravated",
    "exacerbated",
)

val ADVERSE_MEASURES: Set<String> = hashSetOf(
    "mortal",
    "death",
    "pain",
    "bleed",
    "advers",
    "complic",
    "risk",
    "relaps",
)

val GOOD_MEASURES: Set<String> = hashSetOf("surviv", "respons", "remiss")

// ───────────────────────── Public Models ─────────────────────────

enum class AnchorLayer { L1, L2 }

enum class L2SourceIdentified { CITED_DOI_MATCHED, CITED_TITLE_MATCHED, IDENTIFIED, NOT_IDENTIFIED }

enum class L2QuoteOrigin { PROVIDED_EVIDENCE, PROVIDED, ABSTRACT, WEB_SOURCE, NONE }

data class AnchorEvidenceUnit(
    val text: String,
    val rawText: String? = null,
    val map: IntArray? = null,
    val refId: String? = null,
    val sourceKind: EvidenceSourceKind? = null,
    val chunkId: String? = null,
) {
    companion object {
        fun fromString(text: String, idx: Int): AnchorEvidenceUnit = AnchorEvidenceUnit(
            text = text,
            rawText = text,
            refId = "",
            sourceKind = EvidenceSourceKind.ABSTRACT,
            chunkId = "evidence-$idx",
        )
    }
}

enum class Stage2RawVerdict {
    SUPPORTED,
    CONTRADICTS,
    NEI_SILENT_ESCALATE,
    NEI,
    ;

    fun toLocalOrNull(): LocalVerdict? = when (this) {
        SUPPORTED -> LocalVerdict.SUPPORTED
        CONTRADICTS -> LocalVerdict.CONTRADICTS
        NEI_SILENT_ESCALATE -> LocalVerdict.NEI_SILENT_ESCALATE
        NEI -> null
    }
}

data class Stage2ValidatorInput(
    val s01_evidence_span: String,
    val s02_evidence_idx: Int,
    val s03_micro_reasoning: String,
    val s04_verdict: Stage2RawVerdict,
)

data class L2VerdictInput(
    val s1_source_identified: L2SourceIdentified,
    val s2_quote: String,
    val s3_quote_origin: L2QuoteOrigin,
    val s4_reasoning: String,
    val s5_verdict: CloudVerdict,
)

open class ValidateAnchorOptions(
    val minSpanContent: Int? = null,
    val lang: String? = null,
)

data class ReasoningCapVariant(
    val schemaId: String,
    val reasoningCap: Int,
)

class ValidateLocalOptions(
    minSpanContent: Int? = null,
    lang: String? = null,
    val calibratedVariant: ReasoningCapVariant? = null,
    val actualVariant: ReasoningCapVariant? = null,
) : ValidateAnchorOptions(minSpanContent, lang)

data class AnchorTrace(
    val spanContentCount: Int,
    val windowStart: Int,
    val windowEnd: Int,
    val containment: Double?,
    val negSpan: Int,
    val negWin: Int,
    val scopeNeg: Int,
    val qualified: Boolean,
    val sharedStemsCount: Int,
    val needStems: Int,
    val kindMismatch: Boolean,
    val valueDiff: Boolean,
    val negDiff: Boolean,
    val dirDiff: Boolean,
    val sameOrder: Boolean,
    val identical: Boolean,
)

data class AnchorValidationResult(
    val verdict: Stage2RawVerdict,
    val anchor: EvidenceAnchor?,
    val failReason: AnchorFailReason?,
    val noDifferenceNote: Boolean,
    val trace: AnchorTrace? = null,
)

data class L2AnchorValidationResult(
    val verdict: CloudVerdict,
    val quote: String?,
    val quoteAnchor: EvidenceAnchor?,
    val failReason: AnchorFailReason?,
    val noDifferenceNote: Boolean,
)

data class VToken(
    val text: String,
    val isNumeric: Boolean,
    val value: Double?,
    val canonicalValue: String?,
    val unitCanon: String,
    val unitFamily: UnitFamily,
    val isPercent: Boolean,
    val metricClass: MetricClass?,
    val metricFromUnit: Boolean,
    val pComparator: PComparator?,
    val origStart: Int,
    val origEnd: Int,
)

data class VTokenization(
    val rawText: String,
    val tokens: List<VToken>,
    val gapComparators: List<PComparator?>,
)

data class BestWindowResult(
    val start: Int,
    val end: Int,
    val matchedIdx: List<Int>,
    val containment: Double,
    val matchedContentCount: Int,
    val totalContentCount: Int,
)

data class DirectionSummary(
    val qty: Pair<Boolean, Boolean>,
    val valDir: Pair<Boolean, Boolean>,
    val comp: Pair<Boolean, Boolean>,
)

// ───────────────────────── Validation Tokenizer `vTok` (`03` §2.2) ─────────────────────────

private fun isClauseStopPunctChar(cu: Int): Boolean =
    cu == 44 || // ','
        cu == 59 || // ';'
        cu == 58 || // ':'
        cu == 40 || // '('
        cu == 41 // ')'

private fun isSemicolonOrPeriod(cu: Int): Boolean =
    cu == 59 || // ';'
        cu == 46 // '.'

private fun scanComparatorAtGap(text: String, start: Int, end: Int): PComparator? {
    var found: PComparator? = null
    var i = start
    while (i < end) {
        val cu = text[i].code
        if (cu == 60) { // '<'
            if (i + 1 < end && text[i + 1].code == 61) {
                found = PComparator.LE
                i += 2
                continue
            } else if (
                i + 1 < end &&
                text[i + 1].code == 45 && // '-'
                !(i + 2 < end && isDigit(text[i + 2].code))
            ) {
                i += 2
                continue
            } else {
                found = PComparator.LT
            }
        } else if (cu == 0x2264) {
            found = PComparator.LE
        } else if (cu == 62) { // '>'
            if (i > start && text[i - 1].code == 45) {
                i += 1
                continue
            }
            if (i + 1 < end && text[i + 1].code == 61) {
                found = PComparator.GE
                i += 2
                continue
            } else {
                found = PComparator.GT
            }
        } else if (cu == 0x2265) {
            found = PComparator.GE
        } else if (cu == 61) {
            found = PComparator.EQ
        }
        i += 1
    }
    return found
}

private fun scanIntraClauseBoundaryComparator(
    rawText: String,
    start: Int,
    end: Int,
    fromLeft: Boolean,
): PComparator? {
    if (end <= start) return null
    if (fromLeft) {
        var effStart = start
        var i = end - 1
        while (i >= start) {
            if (isClauseStopPunctChar(rawText[i].code)) {
                effStart = i + 1
                break
            }
            i -= 1
        }
        return scanComparatorAtGap(rawText, effStart, end)
    }
    var effEnd = end
    var i = start
    while (i < end) {
        if (isClauseStopPunctChar(rawText[i].code)) {
            effEnd = i
            break
        }
        i += 1
    }
    return scanComparatorAtGap(rawText, start, effEnd)
}

private fun normalizeHyphenNegationPrefix(word: String): String {
    for (p in NEGATION_PREFIX_LIST) {
        val prefixDash = "$p-"
        if (word.startsWith(prefixDash) && word.length > p.length + 1) {
            return p + word.substring(p.length + 1)
        }
    }
    return word
}

private fun expandContractionOrEmit(
    wordLower: String,
    origStart: Int,
    origEnd: Int,
    out: MutableList<VToken>,
) {
    if (wordLower.length >= 4 && wordLower.endsWith("n't")) {
        val base = when (wordLower) {
            "can't" -> "ca"
            "won't" -> "wo"
            else -> wordLower.substring(0, wordLower.length - 3)
        }
        out.add(makeWordToken(base, origStart, origEnd))
        out.add(makeWordToken("not", origStart, origEnd))
        return
    }
    val normalizedWord = normalizeHyphenNegationPrefix(wordLower)
    out.add(makeWordToken(normalizedWord, origStart, origEnd))
}

private fun makeWordToken(text: String, origStart: Int, origEnd: Int): VToken = VToken(
    text = text,
    isNumeric = false,
    value = null,
    canonicalValue = null,
    unitCanon = "",
    unitFamily = UnitFamily.NONE,
    isPercent = false,
    metricClass = null,
    metricFromUnit = false,
    pComparator = null,
    origStart = origStart,
    origEnd = origEnd,
)

private fun makeNumericToken(
    tuple: QuantTuple,
    metricFromUnit: Boolean,
    isPercentOverride: Boolean,
    origStart: Int,
    origEnd: Int,
): VToken {
    val valNorm = tuple.valueNorm ?: 0.0
    val canonicalValue = formatCanonicalDecimal(valNorm)
    val unitCanon = if (isPercentOverride) "%" else tuple.unitCanon
    val unitFamily = if (isPercentOverride) UnitFamily.PERCENT else unitFamilyOf(unitCanon)
    val isPercent = unitCanon == "%"
    val keyText = "#$canonicalValue|$unitCanon|${if (isPercent) "%" else ""}"
    return VToken(
        text = keyText,
        isNumeric = true,
        value = valNorm,
        canonicalValue = canonicalValue,
        unitCanon = unitCanon,
        unitFamily = unitFamily,
        isPercent = isPercent,
        metricClass = tuple.metricClass,
        metricFromUnit = metricFromUnit,
        pComparator = tuple.pComparator,
        origStart = origStart,
        origEnd = origEnd,
    )
}

private fun isJoinChar(cu: Int): Boolean = cu == 39 || cu == 45

private fun rawOffsetAtNorm(prep: PreparedInput, normIdx: Int): Int {
    if (prep.isCleanIdentityMap) return normIdx
    val subIdx = if (normIdx in prep.normMap.indices) prep.normMap[normIdx] else prep.subText.length
    val lMap = prep.latexMap ?: return subIdx
    return if (subIdx in lMap.indices) lMap[subIdx] else prep.rawText.length
}

private fun findNormRangeForRawSpan(
    prep: PreparedInput,
    rawStart: Int,
    rawEnd: Int,
    minNorm: Int,
): Pair<Int, Int> {
    val n = prep.normLowerText.length
    var normStart = max(0, min(minNorm, n))
    while (normStart < n && rawOffsetAtNorm(prep, normStart) < rawStart) {
        normStart += 1
    }
    var normEnd = normStart
    while (normEnd < n && rawOffsetAtNorm(prep, normEnd) < rawEnd) {
        normEnd += 1
    }
    return normStart to normEnd
}

private fun expandLeftOverLatexCommandOpener(
    rawText: String,
    minBound: Int,
    start: Int,
): Int {
    if (start <= minBound || rawText[start - 1].code != 123) {
        return start
    }
    var pos = start - 1
    while (pos > minBound && rawText[pos - 1].code == 32) {
        pos -= 1
    }
    if (pos > minBound && rawText[pos - 1].code == 93) {
        var opt = pos - 2
        while (opt >= minBound && rawText[opt].code != 91) {
            opt -= 1
        }
        if (opt < minBound || rawText[opt].code != 91) {
            return start
        }
        pos = opt
    }
    val lettersEnd = pos
    while (pos > minBound && isAsciiLetter(rawText[pos - 1].code)) {
        pos -= 1
    }
    if (pos < lettersEnd && pos > minBound && rawText[pos - 1].code == 92) {
        return pos - 1
    }
    return start
}

private fun scanPlainWordsInNormRange(
    prep: PreparedInput,
    startNorm: Int,
    endNorm: Int,
    out: MutableList<VToken>,
) {
    val normText = prep.normLowerText
    val limit = min(endNorm, normText.length)
    var i = startNorm
    while (i < limit) {
        val u = codePointAtSafe(normText, i)
        val startsAsLetter = isLetter(u.cp, false)
        if (!startsAsLetter && !isDigit(u.cp)) {
            i += u.len
            continue
        }
        val tokStartNorm = i
        i += u.len
        var prevIsLetter = startsAsLetter
        while (i < limit) {
            val cu = normText[i].code
            if (isJoinChar(cu)) {
                if (i + 1 < limit) {
                    val nextU = codePointAtSafe(normText, i + 1)
                    val nextStartsAsLetter = isLetter(nextU.cp, false)
                    if (nextStartsAsLetter || isDigit(nextU.cp)) {
                        i += 1 + nextU.len
                        prevIsLetter = nextStartsAsLetter
                        continue
                    }
                }
                break
            }
            val curU = codePointAtSafe(normText, i)
            val curIsLetter = isLetter(curU.cp, prevIsLetter)
            if (curIsLetter || isDigit(curU.cp)) {
                i += curU.len
                prevIsLetter = curIsLetter
            } else {
                break
            }
        }
        val wordLower = normText.substring(tokStartNorm, i)
        val rawSpan = toRawSpan(prep, tokStartNorm, i)
        val prevOrigEnd = if (out.isNotEmpty()) out[out.size - 1].origEnd else 0
        val adjStart = if (prep.latexMap != null) {
            expandLeftOverLatexCommandOpener(prep.rawText, prevOrigEnd, rawSpan.start)
        } else {
            rawSpan.start
        }
        expandContractionOrEmit(wordLower, adjStart, max(adjStart, rawSpan.end), out)
    }
}

private fun matchFollowingPercentPhraseEnd(normLowerText: String, fromIdx: Int): Int {
    val n = normLowerText.length
    var k = fromIdx
    while (k < n && normLowerText[k].code == 32) k += 1
    if (k == fromIdx && k < n && normLowerText[k].code != 112) {
        return -1
    }
    if (normLowerText.startsWith("percent", k)) {
        val after = k + 7
        if (
            after >= n ||
            (!isLetter(codePointAtSafe(normLowerText, after).cp, false) &&
                !isDigit(codePointAtSafe(normLowerText, after).cp))
        ) {
            return after
        }
    }
    if (normLowerText.startsWith("per cent", k)) {
        val after = k + 8
        if (
            after >= n ||
            (!isLetter(codePointAtSafe(normLowerText, after).cp, false) &&
                !isDigit(codePointAtSafe(normLowerText, after).cp))
        ) {
            return after
        }
    }
    return -1
}

fun vTok(x: String, lang: String? = null): VTokenization {
    val prep = prepareInput(x, PrepareInputOptions(lang = lang, applyLatex = true))
    val meta = extractQuantitiesWithMeta(
        x,
        ExtractQuantitiesOptions(
            lang = lang,
            citationSpans = emptyList(),
            applyLatex = true,
        ),
    )

    val tokens = mutableListOf<VToken>()
    var normCursor = 0
    var rawCursor = 0

    for (idx in meta.tuples.indices) {
        val tuple = meta.tuples[idx]
        val metricFromUnit = meta.metricFromUnitByTupleIndex.getOrElse(idx) { false }
        if (tuple.span.start < rawCursor) continue

        val (normSpanStart, baseNormSpanEnd) = findNormRangeForRawSpan(
            prep,
            tuple.span.start,
            tuple.span.end,
            normCursor,
        )

        if (normSpanStart > normCursor) {
            scanPlainWordsInNormRange(prep, normCursor, normSpanStart, tokens)
        }

        var normValStart = normSpanStart
        val valLower = normLower(tuple.valueRaw)
        if (valLower.isNotEmpty() && baseNormSpanEnd > normSpanStart) {
            val rel = prep.normLowerText.substring(normSpanStart, baseNormSpanEnd).indexOf(valLower)
            if (rel != -1) {
                normValStart = normSpanStart + rel
            }
        }

        val tokensBeforePrefix = tokens.size
        if (normValStart > normSpanStart) {
            scanPlainWordsInNormRange(prep, normSpanStart, normValStart, tokens)
        }
        val hasPrefixWords = tokens.size > tokensBeforePrefix
        val prevOrigEnd = if (tokens.isNotEmpty()) tokens[tokens.size - 1].origEnd else 0
        val rawNumStartBase = if (hasPrefixWords) {
            toRawSpan(prep, normValStart, max(normValStart, baseNormSpanEnd)).start
        } else {
            tuple.span.start
        }
        val numOrigStart = if (hasPrefixWords) {
            rawNumStartBase
        } else {
            expandLeftOverLatexCommandOpener(x, prevOrigEnd, rawNumStartBase)
        }

        var normSpanEnd = baseNormSpanEnd
        var numOrigEnd = max(numOrigStart, tuple.span.end)
        var isPercentOverride = false
        if (tuple.unitCanon != "%") {
            val pctEndNorm = matchFollowingPercentPhraseEnd(prep.normLowerText, baseNormSpanEnd)
            if (pctEndNorm != -1) {
                normSpanEnd = pctEndNorm
                numOrigEnd = max(numOrigStart, toRawSpan(prep, normValStart, pctEndNorm).end)
                isPercentOverride = true
            }
        }

        if (tuple.valueNorm != null) {
            tokens.add(makeNumericToken(tuple, metricFromUnit, isPercentOverride, numOrigStart, numOrigEnd))
        } else {
            scanPlainWordsInNormRange(prep, normValStart, normSpanEnd, tokens)
        }
        normCursor = max(normCursor, normSpanEnd)
        rawCursor = numOrigEnd
    }

    if (normCursor < prep.normLowerText.length) {
        scanPlainWordsInNormRange(prep, normCursor, prep.normLowerText.length, tokens)
    }

    val gapComparators = MutableList<PComparator?>(tokens.size + 1) { null }
    var prevEnd = 0
    for (i in tokens.indices) {
        val t = tokens[i]
        if (t.origStart > prevEnd) {
            gapComparators[i] = scanComparatorAtGap(x, prevEnd, t.origStart)
        }
        prevEnd = max(prevEnd, t.origEnd)
    }
    if (prevEnd < x.length) {
        gapComparators[tokens.size] = scanComparatorAtGap(x, prevEnd, x.length)
    }

    return VTokenization(rawText = x, tokens = tokens, gapComparators = gapComparators)
}

fun contentTokens(tokens: List<VToken>): List<VToken> =
    tokens.filter { it.isNumeric || it.text !in BM25_STOPWORDS }

private fun isNegationPrefixedWord(word: String): Boolean {
    for (p in NEGATION_PREFIX_LIST) {
        if (word.startsWith(p) && word.substring(p.length) in NEGATION_PREFIX_STEMS) {
            return true
        }
    }
    return false
}

private fun isDirectionWord(word: String): Boolean =
    word in QTY_UP || word in QTY_DOWN || word in VAL_POS || word in VAL_NEG

private fun isNegationVocabularyWord(word: String): Boolean =
    word in NEGATION_CUES || word in STRONG_NEG || word in SOFT_NEG || isNegationPrefixedWord(word)

fun contentStems(tokens: List<VToken>): Set<String> {
    val out = LinkedHashSet<String>()
    for (t in tokens) {
        if (t.isNumeric) continue
        if (t.text in BM25_STOPWORDS) continue
        if (isNegationVocabularyWord(t.text)) continue
        if (isDirectionWord(t.text)) continue
        out.add(porterStem(t.text))
    }
    return out
}

// ───────────────────────── Negation, Direction, Measure Valence & Kind (`03` §2.3) ─────────────────────────

private fun sliceHasClauseStopPunct(text: String, start: Int, end: Int): Boolean {
    var i = start
    while (i < end) {
        if (isClauseStopPunctChar(text[i].code)) return true
        i += 1
    }
    return false
}

private fun sliceHasSemicolonOrPeriod(text: String, start: Int, end: Int): Boolean {
    var i = start
    while (i < end) {
        if (isSemicolonOrPeriod(text[i].code)) return true
        i += 1
    }
    return false
}

fun clauseStopBefore(rawText: String, toks: List<VToken>, i: Int): Boolean {
    if (i <= 0 || i >= toks.size) return true
    val prev = toks[i - 1]
    val curr = toks[i]
    if (prev.text in CLAUSE_STOP_CONJ) return true
    return sliceHasClauseStopPunct(rawText, prev.origEnd, curr.origStart)
}

fun clauseStopAfter(rawText: String, toks: List<VToken>, i: Int): Boolean {
    if (i < 0 || i >= toks.size - 1) return true
    val curr = toks[i]
    val next = toks[i + 1]
    if (next.text in CLAUSE_STOP_CONJ) return true
    return sliceHasClauseStopPunct(rawText, curr.origEnd, next.origStart)
}

private fun isExcludedBigram(prevText: String?, curText: String, nextText: String?): Boolean {
    if (curText == "failure") {
        if (prevText != null && prevText in NEG_EXCL_BEFORE_FAILURE) return true
        if (nextText != null && nextText in NEG_EXCL_AFTER_FAILURE) return true
    }
    if (curText in SOFT_NEG && nextText != null && nextText in NEG_EXCL_AFTER_SOFT) {
        return true
    }
    return false
}

fun isNeg(toks: List<VToken>, i: Int): Boolean {
    if (i < 0 || i >= toks.size) return false
    val cur = toks[i]
    if (cur.isNumeric) return false
    val prevText = if (i > 0 && !toks[i - 1].isNumeric) toks[i - 1].text else null
    val nextText = if (i + 1 < toks.size && !toks[i + 1].isNumeric) toks[i + 1].text else null
    if (isExcludedBigram(prevText, cur.text, nextText)) return false
    if (cur.text in NEGATION_CUES) return true
    return isNegationPrefixedWord(cur.text)
}

private fun stripNonNegatingIdioms(toks: List<VToken>): List<VToken> {
    val out = ArrayList<VToken>(toks.size)
    var i = 0
    while (i < toks.size) {
        var matchedLen = 0
        for (idiom in NON_NEGATING_IDIOMS) {
            if (i + idiom.size <= toks.size) {
                var ok = true
                for (j in idiom.indices) {
                    if (toks[i + j].isNumeric || toks[i + j].text != idiom[j]) {
                        ok = false
                        break
                    }
                }
                if (ok) {
                    matchedLen = idiom.size
                    break
                }
            }
        }
        if (matchedLen > 0) {
            i += matchedLen
        } else {
            out.add(toks[i])
            i += 1
        }
    }
    return out
}

fun countNeg(toks: List<VToken>, softActive: Boolean): Int {
    val cleaned = stripNonNegatingIdioms(toks)
    var count = 0
    for (i in cleaned.indices) {
        if (isNeg(cleaned, i)) {
            count += 1
        } else if (softActive && !cleaned[i].isNumeric && cleaned[i].text in SOFT_NEG) {
            val prevText = if (i > 0 && !cleaned[i - 1].isNumeric) cleaned[i - 1].text else null
            val nextText = if (i + 1 < cleaned.size && !cleaned[i + 1].isNumeric) cleaned[i + 1].text else null
            if (!isExcludedBigram(prevText, cleaned[i].text, nextText)) {
                count += 1
            }
        }
    }
    return count
}

fun softFor(other: List<VToken>): Boolean {
    for (i in other.indices) {
        val t = other[i]
        if (t.isNumeric) continue
        if (t.text in STRONG_NEG) return true
        if (i + 1 < other.size && !other[i + 1].isNumeric) {
            val next = other[i + 1].text
            if ((t.text == "no" && next == "difference") || (t.text == "not" && next == "differ")) {
                return true
            }
        }
    }
    return false
}

enum class MeasureValence { ADVERSE, GOOD, NONE }

fun measureOf(rawText: String, toks: List<VToken>, i: Int): MeasureValence {
    val near = HashSet<String>()

    var k = 0
    var j = i - 1
    while (j >= 0 && k < MEASURE_REACH && !clauseStopBefore(rawText, toks, j + 1)) {
        val tok = toks[j]
        if (tok.isNumeric || tok.text !in BM25_STOPWORDS) {
            if (!tok.isNumeric) near.add(porterStem(tok.text))
            k += 1
        }
        j -= 1
    }

    k = 0
    j = i + 1
    while (j < toks.size && k < MEASURE_REACH && !clauseStopAfter(rawText, toks, j - 1)) {
        val tok = toks[j]
        if (tok.isNumeric || tok.text !in BM25_STOPWORDS) {
            if (!tok.isNumeric) near.add(porterStem(tok.text))
            k += 1
        }
        j += 1
    }

    var hasAdverse = false
    var hasGood = false
    for (s in near) {
        if (s in ADVERSE_MEASURES) hasAdverse = true
        if (s in GOOD_MEASURES) hasGood = true
    }
    if (hasAdverse && !hasGood) return MeasureValence.ADVERSE
    if (hasGood && !hasAdverse) return MeasureValence.GOOD
    return MeasureValence.NONE
}

fun direction(
    rawText: String,
    toks: List<VToken>,
    gapComparators: List<PComparator?>? = null,
    sliceOffset: Int = 0,
    allToks: List<VToken>? = null,
): DirectionSummary {
    var up = false
    var down = false
    var pos = false
    var neg = false
    var gt = false
    var lt = false

    for (i in toks.indices) {
        val t = toks[i]
        if (t.isNumeric) {
            if (t.pComparator == PComparator.GT || t.pComparator == PComparator.GE) gt = true
            if (t.pComparator == PComparator.LT || t.pComparator == PComparator.LE) lt = true
        } else {
            if (t.text in QTY_UP) up = true
            if (t.text in QTY_DOWN) down = true
            if (t.text in VAL_POS) pos = true
            if (t.text in VAL_NEG) neg = true

            if (t.text in QTY_UP || t.text in QTY_DOWN) {
                val m = measureOf(rawText, toks, i)
                val isUp = t.text in QTY_UP
                if (m == MeasureValence.ADVERSE) {
                    if (isUp) neg = true else pos = true
                } else if (m == MeasureValence.GOOD) {
                    if (isUp) pos = true else neg = true
                }
            }
        }
    }

    fun recordComp(comp: PComparator?) {
        if (comp == PComparator.GT || comp == PComparator.GE) gt = true
        if (comp == PComparator.LT || comp == PComparator.LE) lt = true
    }

    if (gapComparators != null) {
        if (toks.isEmpty()) {
            val endGap = min(gapComparators.size - 1, sliceOffset)
            if (endGap >= 0) recordComp(gapComparators[endGap])
        } else {
            val firstOrigStart = toks[0].origStart
            val leadStart = if (sliceOffset > 0 && allToks != null) allToks[sliceOffset - 1].origEnd else 0
            if (allToks != null || sliceOffset == 0) {
                recordComp(scanIntraClauseBoundaryComparator(rawText, leadStart, firstOrigStart, fromLeft = true))
            } else {
                var effStart = firstOrigStart
                while (effStart > 0) {
                    val prev = codePointAtSafe(rawText, effStart - 1)
                    if (
                        isClauseStopPunctChar(rawText[effStart - 1].code) ||
                        isLetter(prev.cp, false) ||
                        isDigit(prev.cp)
                    ) {
                        break
                    }
                    effStart -= 1
                }
                recordComp(scanComparatorAtGap(rawText, effStart, firstOrigStart))
            }

            val lastInternalGap = min(gapComparators.size - 1, sliceOffset + toks.size - 1)
            for (g in (sliceOffset + 1)..lastInternalGap) {
                recordComp(gapComparators[g])
            }

            val trailGapIdx = sliceOffset + toks.size
            val lastOrigEnd = toks[toks.size - 1].origEnd
            if (allToks != null) {
                val trailEnd = if (trailGapIdx < allToks.size) allToks[trailGapIdx].origStart else rawText.length
                recordComp(scanIntraClauseBoundaryComparator(rawText, lastOrigEnd, trailEnd, fromLeft = false))
            } else if (trailGapIdx < gapComparators.size) {
                var effEnd = lastOrigEnd
                while (effEnd < rawText.length) {
                    val cur = codePointAtSafe(rawText, effEnd)
                    if (
                        isClauseStopPunctChar(rawText[effEnd].code) ||
                        isLetter(cur.cp, false) ||
                        isDigit(cur.cp)
                    ) {
                        break
                    }
                    effEnd += cur.len
                }
                recordComp(scanComparatorAtGap(rawText, lastOrigEnd, effEnd))
            }
        }
    }

    return DirectionSummary(
        qty = up to down,
        valDir = pos to neg,
        comp = gt to lt,
    )
}

fun opposite(d1: DirectionSummary, d2: DirectionSummary): Boolean {
    val pairs = listOf(
        d1.qty to d2.qty,
        d1.valDir to d2.valDir,
        d1.comp to d2.comp,
    )
    for ((a, b) in pairs) {
        val (u1, n1) = a
        val (u2, n2) = b
        if ((u1 && !n1 && n2 && !u2) || (n1 && !u1 && u2 && !n2)) {
            return true
        }
    }
    return false
}

fun equalValue(x: VToken, y: VToken): Boolean =
    x.isNumeric && y.isNumeric && x.canonicalValue == y.canonicalValue && x.isPercent == y.isPercent

fun sameKind(x: VToken, y: VToken): Boolean {
    if (!x.isNumeric || !y.isNumeric) return false
    return x.unitFamily == y.unitFamily &&
        x.isPercent == y.isPercent &&
        (!(x.metricFromUnit && y.metricFromUnit) || x.metricClass == y.metricClass)
}

private fun tokenIdentityKey(t: VToken): String =
    if (t.isNumeric) "#${t.canonicalValue}|${t.unitCanon}|${t.isPercent}" else porterStem(t.text)

fun sharedSeq(a: List<VToken>, b: List<VToken>): List<String> {
    val bKeys = HashSet<String>()
    for (t in contentTokens(b)) {
        bKeys.add(tokenIdentityKey(t))
    }
    val seen = HashSet<String>()
    val out = ArrayList<String>()
    for (t in contentTokens(a)) {
        if (!t.isNumeric && (isNegationVocabularyWord(t.text) || isDirectionWord(t.text))) {
            continue
        }
        val k = tokenIdentityKey(t)
        if (k in bKeys && seen.add(k)) {
            out.add(k)
        }
    }
    return out
}

// ───────────────────────── Matching & `bestWindow` (`03` §2.3–§2.4) ─────────────────────────

fun verbatimTokenWindow(evTok: List<VToken>, spTok: List<VToken>): Pair<Int, Int>? {
    if (spTok.isEmpty() || spTok.size > evTok.size) return null
    val limit = evTok.size - spTok.size
    for (s in 0..limit) {
        var ok = true
        for (j in spTok.indices) {
            if (evTok[s + j].text != spTok[j].text) {
                ok = false
                break
            }
        }
        if (ok) {
            return s to (s + spTok.size - 1)
        }
    }
    return null
}

fun splitFragments(span: String): List<String> {
    val out = ArrayList<String>()
    var cursor = 0
    var i = 0
    val n = span.length
    while (i < n) {
        var delimLen = 0
        if (span.startsWith("[...]", i)) {
            delimLen = 5
        } else if (span.startsWith("...", i)) {
            delimLen = 3
        } else if (span[i].code == 0x2026) {
            delimLen = 1
        }
        if (delimLen > 0) {
            val part = trimSpace(span.substring(cursor, i))
            if (part.isNotEmpty()) out.add(part)
            i += delimLen
            cursor = i
        } else {
            i += 1
        }
    }
    val tail = trimSpace(span.substring(cursor))
    if (tail.isNotEmpty()) out.add(tail)
    return out
}

fun bestWindow(evTok: List<VToken>, fTok: List<VToken>, from: Int): BestWindowResult {
    val totalContentCount = contentTokens(fTok).size
    if (fTok.isEmpty() || from >= evTok.size) {
        return BestWindowResult(
            start = from,
            end = from,
            matchedIdx = emptyList(),
            containment = 0.0,
            matchedContentCount = 0,
            totalContentCount = totalContentCount,
        )
    }

    val m = fTok.size
    val maxW = ceil(1.5 * m).toInt() + 2
    val fWeights = IntArray(m)
    val fIsContent = BooleanArray(m)
    val fSet = HashSet<String>(m * 2)
    for (i in 0 until m) {
        val t = fTok[i]
        val isContent = t.isNumeric || t.text !in BM25_STOPWORDS
        fIsContent[i] = isContent
        fWeights[i] = if (isContent) 100 else 1
        fSet.add(t.text)
    }

    var bestScore = 0
    var bestWidth = Int.MAX_VALUE
    var bestS = from
    var bestT = from

    var prevCol = IntArray(m + 1)
    var curCol = IntArray(m + 1)

    for (s in from until evTok.size) {
        if (evTok[s].text !in fSet) continue
        val availW = min(maxW, evTok.size - s)
        prevCol.fill(0)

        for (k in 1..availW) {
            val evStr = evTok[s + k - 1].text
            curCol[0] = 0
            for (i in 1..m) {
                val up = curCol[i - 1]
                val left = prevCol[i]
                var best = if (up >= left) up else left
                if (fTok[i - 1].text == evStr) {
                    val diag = prevCol[i - 1] + fWeights[i - 1]
                    if (diag > best) best = diag
                }
                curCol[i] = best
            }
            val score = curCol[m]
            if (
                score > bestScore ||
                (score > 0 && score == bestScore && (k < bestWidth || (k == bestWidth && s < bestS)))
            ) {
                bestScore = score
                bestWidth = k
                bestS = s
                bestT = s + k - 1
            }
            val tmp = prevCol
            prevCol = curCol
            curCol = tmp
        }
    }

    if (bestScore == 0) {
        return BestWindowResult(
            start = from,
            end = from,
            matchedIdx = emptyList(),
            containment = 0.0,
            matchedContentCount = 0,
            totalContentCount = totalContentCount,
        )
    }

    val wLen = bestT - bestS + 1
    val cols = wLen + 1
    val dp = IntArray((m + 1) * cols)

    for (i in 1..m) {
        val fStr = fTok[i - 1].text
        val fW = fWeights[i - 1]
        val rowOff = i * cols
        val prevRowOff = (i - 1) * cols
        for (j in 1..wLen) {
            val up = dp[prevRowOff + j]
            val left = dp[rowOff + j - 1]
            var best = if (up >= left) up else left
            if (fStr == evTok[bestS + j - 1].text) {
                val diag = dp[prevRowOff + j - 1] + fW
                if (diag > best) best = diag
            }
            dp[rowOff + j] = best
        }
    }

    val matchedIdxRev = ArrayList<Int>(m)
    var matchedContentCount = 0
    var bi = m
    var bj = wLen
    while (bi > 0 && bj > 0) {
        val curVal = dp[bi * cols + bj]
        if (fTok[bi - 1].text == evTok[bestS + bj - 1].text) {
            val diag = dp[(bi - 1) * cols + (bj - 1)] + fWeights[bi - 1]
            if (diag == curVal) {
                matchedIdxRev.add(bestS + bj - 1)
                if (fIsContent[bi - 1]) {
                    matchedContentCount += 1
                }
                bi -= 1
                bj -= 1
                continue
            }
        }
        val leftVal = dp[bi * cols + (bj - 1)]
        if (leftVal == curVal) {
            bj -= 1
        } else {
            bi -= 1
        }
    }

    val matchedIdx = matchedIdxRev.asReversed().toList()
    val containment = if (totalContentCount > 0) matchedContentCount.toDouble() / totalContentCount.toDouble() else 0.0
    val end = if (matchedIdx.isNotEmpty()) matchedIdx[matchedIdx.size - 1] else bestS

    return BestWindowResult(
        start = bestS,
        end = end,
        matchedIdx = matchedIdx,
        containment = containment,
        matchedContentCount = matchedContentCount,
        totalContentCount = totalContentCount,
    )
}

// ───────────────────────── Reasoning<->Verdict Check (`03` §2.5) ─────────────────────────

private val REASONING_DELETE_IDIOMS: List<List<String>> = listOf(
    listOf("does", "not", "contradict"),
    listOf("do", "not", "contradict"),
    listOf("not", "contradicted"),
    listOf("not", "inconsistent"),
    listOf("not", "contradict"),
)

private val REASONING_SUPPORT_CONFLICT_PHRASES: List<List<String>> = listOf(
    listOf("does", "not", "support"),
    listOf("do", "not", "support"),
    listOf("not", "supported"),
    listOf("contradict"),
    listOf("contradicts"),
    listOf("contradicted"),
    listOf("opposite"),
    listOf("conflicts"),
    listOf("inconsistent"),
    listOf("refutes"),
)

private val REASONING_CONTRADICT_CONFLICT_PHRASES: List<List<String>> = listOf(
    listOf("consistent", "with"),
    listOf("supports"),
    listOf("confirms"),
    listOf("matches"),
)

private val REASONING_NEI_CONFLICT_PHRASES: List<List<String>> = listOf(
    listOf("not", "enough"),
    listOf("cannot", "determine"),
    listOf("no", "information"),
    listOf("does", "not", "mention"),
    listOf("not", "mentioned"),
    listOf("insufficient"),
    listOf("unclear"),
)

private fun stripReasoningIdioms(toks: List<VToken>): List<VToken> {
    val out = ArrayList<VToken>(toks.size)
    var i = 0
    while (i < toks.size) {
        var matchedLen = 0
        for (idiom in REASONING_DELETE_IDIOMS) {
            if (i + idiom.size <= toks.size) {
                var ok = true
                for (j in idiom.indices) {
                    if (toks[i + j].isNumeric || toks[i + j].text != idiom[j]) {
                        ok = false
                        break
                    }
                }
                if (ok) {
                    matchedLen = idiom.size
                    break
                }
            }
        }
        if (matchedLen > 0) {
            i += matchedLen
        } else {
            out.add(toks[i])
            i += 1
        }
    }
    return out
}

private fun matchPhraseAt(toks: List<VToken>, idx: Int, phrase: List<String>): Boolean {
    if (idx + phrase.size > toks.size) return false
    for (j in phrase.indices) {
        val t = toks[idx + j]
        if (t.isNumeric || t.text != phrase[j]) return false
    }
    return true
}

private fun containsAnyPhrase(toks: List<VToken>, phrases: List<List<String>>): Boolean {
    for (i in toks.indices) {
        for (p in phrases) {
            if (matchPhraseAt(toks, i, p)) return true
        }
    }
    return false
}

fun reasoningConflict(reasoning: String, verdict: Stage2RawVerdict): Boolean {
    if (verdict == Stage2RawVerdict.NEI || verdict == Stage2RawVerdict.NEI_SILENT_ESCALATE) {
        return false
    }
    val rawToks = vTok(reasoning).tokens
    val toks = stripReasoningIdioms(rawToks)

    if (containsAnyPhrase(toks, REASONING_NEI_CONFLICT_PHRASES)) {
        return true
    }

    if (verdict == Stage2RawVerdict.SUPPORTED) {
        return containsAnyPhrase(toks, REASONING_SUPPORT_CONFLICT_PHRASES)
    }

    for (i in toks.indices) {
        for (p in REASONING_CONTRADICT_CONFLICT_PHRASES) {
            if (matchPhraseAt(toks, i, p)) {
                var negated = false
                val startCheck = max(0, i - 3)
                for (k in startCheck until i) {
                    if (isNeg(toks, k)) {
                        negated = true
                        break
                    }
                }
                if (!negated) return true
            }
        }
    }
    return false
}

fun reasoningConflictCloud(reasoning: String, verdict: CloudVerdict): Boolean {
    val rawVerdict = when (verdict) {
        CloudVerdict.NEI -> Stage2RawVerdict.NEI
        CloudVerdict.CONTRADICTED -> Stage2RawVerdict.CONTRADICTS
        CloudVerdict.SUPPORTED, CloudVerdict.PARTIAL -> Stage2RawVerdict.SUPPORTED
    }
    return reasoningConflict(reasoning, rawVerdict)
}

// ───────────────────────── Main Validator (`03` §2.3) ─────────────────────────

private fun failResult(
    reason: AnchorFailReason,
    anchor: EvidenceAnchor? = null,
    trace: AnchorTrace? = null,
): AnchorValidationResult = AnchorValidationResult(
    verdict = Stage2RawVerdict.NEI_SILENT_ESCALATE,
    anchor = anchor,
    failReason = reason,
    noDifferenceNote = false,
    trace = trace,
)

private fun snapAnchor(unit: AnchorEvidenceUnit, idx: Int, startSan: Int, endSan: Int): EvidenceAnchor {
    val rawText = unit.rawText ?: unit.text
    val map = unit.map
    val rawStart = if (map != null) (if (startSan in map.indices) map[startSan] else startSan) else startSan
    val rawEnd = if (map != null) (if (endSan in map.indices) map[endSan] else endSan) else endSan
    val safeStart = max(0, min(rawStart, rawText.length))
    val safeEnd = max(safeStart, min(rawEnd, rawText.length))
    val snippetFull = rawText.substring(safeStart, safeEnd)
    val snippet = if (snippetFull.length > 400) snippetFull.substring(0, 400) else snippetFull
    return EvidenceAnchor(
        refId = unit.refId ?: "",
        sourceKind = unit.sourceKind ?: EvidenceSourceKind.ABSTRACT,
        chunkId = unit.chunkId ?: "evidence-$idx",
        evidenceIdx = idx,
        snapped = TextRange(start = safeStart, end = safeEnd),
        snippet = snippet,
    )
}

private fun isVerdictNei(v: Stage2RawVerdict): Boolean =
    v == Stage2RawVerdict.NEI || v == Stage2RawVerdict.NEI_SILENT_ESCALATE

fun validateAnchor(
    out: Stage2ValidatorInput,
    evidence: List<AnchorEvidenceUnit>,
    claim: String,
    layer: AnchorLayer,
    options: ValidateAnchorOptions? = null,
): AnchorValidationResult {
    val minSpanContent = options?.minSpanContent ?: MIN_SPAN_CONTENT
    val lang = options?.lang
    val v = out.s04_verdict
    val vIsNei = isVerdictNei(v)
    val idx = out.s02_evidence_idx
    val spanTrimmed = trimSpace(out.s01_evidence_span)

    if (vIsNei && idx == -1 && spanTrimmed.isEmpty()) {
        return AnchorValidationResult(Stage2RawVerdict.NEI_SILENT_ESCALATE, null, null, false)
    }
    if (idx < 0 || idx >= evidence.size) {
        return failResult(AnchorFailReason.IDX_OUT_OF_BOUNDS)
    }
    if (spanTrimmed.isEmpty()) {
        return if (vIsNei) {
            AnchorValidationResult(Stage2RawVerdict.NEI_SILENT_ESCALATE, null, null, false)
        } else {
            failResult(AnchorFailReason.EMPTY_SPAN)
        }
    }

    val unit = evidence[idx]
    val evText = unit.text
    val evTokRes = vTok(evText, lang)
    val evTok = evTokRes.tokens
    val spTokRes = vTok(out.s01_evidence_span, lang)
    val spTok = spTokRes.tokens
    val spanContentCount = contentTokens(spTok).size

    if (spanContentCount < minSpanContent && !vIsNei) {
        return failResult(AnchorFailReason.FRAGMENT_TOO_SHORT)
    }

    val verbatim = verbatimTokenWindow(evTok, spTok)
    val windowStart: Int
    val windowEnd: Int
    var containment: Double? = null

    if (verbatim != null) {
        windowStart = verbatim.first
        windowEnd = verbatim.second
    } else {
        val fragments = splitFragments(out.s01_evidence_span)
        if (fragments.isEmpty()) {
            return failResult(AnchorFailReason.FRAGMENT_TOO_SHORT)
        }
        var cursor = 0
        val matchedAll = ArrayList<Int>()
        var minContainment = 1.0
        val minFragContent = min(MIN_FRAGMENT_CONTENT, minSpanContent)

        for (frag in fragments) {
            val fragTok = vTok(frag, lang).tokens
            if (contentTokens(fragTok).size < minFragContent) {
                return failResult(AnchorFailReason.FRAGMENT_TOO_SHORT)
            }
            val after = bestWindow(evTok, fragTok, cursor)
            if (after.containment < minContainment) {
                minContainment = after.containment
            }
            if (after.containment < CONTAINMENT_MIN) {
                val whole = bestWindow(evTok, fragTok, 0)
                return failResult(
                    if (whole.containment >= CONTAINMENT_MIN) {
                        AnchorFailReason.FRAGMENT_ORDER_VIOLATION
                    } else {
                        AnchorFailReason.CONTAINMENT_BELOW_THRESHOLD
                    },
                )
            }
            matchedAll.addAll(after.matchedIdx)
            cursor = after.end + 1
        }

        containment = minContainment
        var minM = matchedAll[0]
        var maxM = matchedAll[0]
        for (mIdx in matchedAll) {
            if (mIdx < minM) minM = mIdx
            if (mIdx > maxM) maxM = mIdx
        }
        windowStart = minM
        windowEnd = maxM
        if (windowEnd - windowStart + 1 > ceil(1.5 * spTok.size).toInt() + 2) {
            return failResult(AnchorFailReason.WINDOW_TOO_WIDE)
        }
    }

    val spanVals = spTok.filter { it.isNumeric }
    val winSlice = evTok.subList(windowStart, windowEnd + 1)
    val winVals = winSlice.filter { it.isNumeric }
    for (x in spanVals) {
        if (!winVals.any { y -> equalValue(x, y) }) {
            return failResult(AnchorFailReason.NUMERIC_PARITY)
        }
    }

    var lIdx = windowStart
    var k = 0
    while (k < NEG_MARGIN && lIdx - 1 >= 0 && !clauseStopBefore(evText, evTok, lIdx)) {
        lIdx -= 1
        k += 1
    }
    var rIdx = windowEnd
    k = 0
    while (k < NEG_MARGIN && rIdx + 1 < evTok.size && !clauseStopAfter(evText, evTok, rIdx)) {
        rIdx += 1
        k += 1
    }

    val margin = evTok.subList(lIdx, rIdx + 1)
    var scopeNeg = 0
    var j = windowStart - 1
    var seenComp = false
    var steps = 0
    while (j >= 0 && steps < SCOPE_LOOKBACK && !clauseStopBefore(evText, evTok, j + 1)) {
        val tj = evTok[j]
        if (!tj.isNumeric && tj.text in COMPLEMENTIZERS) {
            seenComp = true
        }
        if (!tj.isNumeric && tj.text in STRONG_NEG && seenComp && j < lIdx) {
            scopeNeg = 1
            break
        }
        j -= 1
        steps += 1
    }

    val negSpan = countNeg(spTok, softFor(margin))
    val negWin = countNeg(margin, softFor(spTok)) + scopeNeg
    if (negSpan % 2 != negWin % 2) {
        return failResult(AnchorFailReason.NEGATION_PARITY)
    }

    var qualified = false
    val qMax = min(evTok.size - 1, windowEnd + 3)
    for (q in (windowEnd + 1)..qMax) {
        val tq = evTok[q]
        if (
            !tq.isNumeric &&
            tq.text in CONCESSIVE &&
            (isNeg(evTok, q + 1) || isNeg(evTok, q + 2)) &&
            !sliceHasSemicolonOrPeriod(evText, evTok[windowEnd].origEnd, tq.origStart)
        ) {
            qualified = true
            break
        }
    }

    val dirSpan = direction(out.s01_evidence_span, spTok, spTokRes.gapComparators, 0, spTok)
    val dirMargin = direction(evText, margin, evTokRes.gapComparators, lIdx, evTok)
    if (opposite(dirSpan, dirMargin)) {
        return failResult(AnchorFailReason.DIRECTION_PARITY)
    }

    val anchor = snapAnchor(unit, idx, evTok[windowStart].origStart, evTok[windowEnd].origEnd)

    var clIdx = windowStart
    while (clIdx - 1 >= 0 && !clauseStopBefore(evText, evTok, clIdx)) {
        clIdx -= 1
    }
    var crIdx = windowEnd
    while (crIdx + 1 < evTok.size && !clauseStopAfter(evText, evTok, crIdx)) {
        crIdx += 1
    }
    val evClause = evTok.subList(clIdx, crIdx + 1)
    val clTokRes = vTok(claim, lang)
    val clTok = clTokRes.tokens

    val clStems = contentStems(clTok)
    val evStems = contentStems(evClause)
    var sharedStemsCount = 0
    for (s in clStems) {
        if (s in evStems) sharedStemsCount += 1
    }
    val needStems = min(MIN_CLAIM_OVERLAP, clStems.size)
    val lowOverlap = sharedStemsCount < needStems

    val claimVals = clTok.filter { it.isNumeric }
    val evVals = evClause.filter { it.isNumeric }
    val kindMismatch = claimVals.isNotEmpty() &&
        evVals.isNotEmpty() &&
        claimVals.any { x -> !evVals.any { y -> sameKind(x, y) } }

    val negWinCl = countNeg(margin, softFor(clTok)) + scopeNeg
    val negClaim = countNeg(clTok, softFor(margin))
    val valueDiff = claimVals.isNotEmpty() && claimVals.any { x -> !evVals.any { y -> equalValue(x, y) } }
    val negDiff = negClaim % 2 != negWinCl % 2
    val dirClaim = direction(claim, clTok, clTokRes.gapComparators, 0, clTok)
    val dirDiff = opposite(dirClaim, dirMargin)
    val anyDiff = valueDiff || negDiff || dirDiff

    val seqA = sharedSeq(clTok, evClause)
    val seqB = sharedSeq(evClause, clTok)
    var sameOrder = seqA.size == seqB.size
    if (sameOrder) {
        for (sIdx in seqA.indices) {
            if (seqA[sIdx] != seqB[sIdx]) {
                sameOrder = false
                break
            }
        }
    }
    val evClauseText = if (evClause.isNotEmpty()) {
        evText.substring(evClause[0].origStart, evClause[evClause.size - 1].origEnd)
    } else {
        ""
    }
    val normOpts = if (lang != null) ClaimNormOptions(lang = lang) else null
    val identical = normalizedClaim(claim, normOpts) == normalizedClaim(evClauseText, normOpts)

    val trace = AnchorTrace(
        spanContentCount = spanContentCount,
        windowStart = windowStart,
        windowEnd = windowEnd,
        containment = containment,
        negSpan = negSpan,
        negWin = negWin,
        scopeNeg = scopeNeg,
        qualified = qualified,
        sharedStemsCount = sharedStemsCount,
        needStems = needStems,
        kindMismatch = kindMismatch,
        valueDiff = valueDiff,
        negDiff = negDiff,
        dirDiff = dirDiff,
        sameOrder = sameOrder,
        identical = identical,
    )

    val conflict = reasoningConflict(out.s03_micro_reasoning, v)

    if (conflict) {
        return failResult(AnchorFailReason.REASONING_VERDICT_CONFLICT, anchor, trace)
    }
    if (!vIsNei && lowOverlap) {
        return failResult(AnchorFailReason.LOW_CLAIM_OVERLAP, anchor, trace)
    }
    if (!vIsNei && kindMismatch) {
        return failResult(AnchorFailReason.CLAIM_SPAN_MISMATCH, anchor, trace)
    }
    if (v == Stage2RawVerdict.SUPPORTED && anyDiff) {
        return failResult(AnchorFailReason.CLAIM_SPAN_MISMATCH, anchor, trace)
    }
    if (v == Stage2RawVerdict.SUPPORTED && qualified) {
        return failResult(AnchorFailReason.NEGATION_PARITY, anchor, trace)
    }
    if (v == Stage2RawVerdict.CONTRADICTS && !anyDiff) {
        if (layer == AnchorLayer.L1) {
            return failResult(AnchorFailReason.NO_DIFFERENCE_SIGNAL, anchor, trace)
        }
        if (identical) {
            return failResult(AnchorFailReason.NO_DIFFERENCE_SIGNAL, anchor, trace)
        }
        if (claimVals.isNotEmpty() && !kindMismatch && sameOrder) {
            return failResult(AnchorFailReason.NO_DIFFERENCE_SIGNAL, anchor, trace)
        }
        return AnchorValidationResult(
            verdict = v,
            anchor = anchor,
            failReason = null,
            noDifferenceNote = true,
            trace = trace,
        )
    }

    return AnchorValidationResult(
        verdict = if (vIsNei) Stage2RawVerdict.NEI_SILENT_ESCALATE else v,
        anchor = anchor,
        failReason = null,
        noDifferenceNote = false,
        trace = trace,
    )
}

fun validateLocalVerdict(
    out: Stage2ValidatorInput,
    evidence: List<AnchorEvidenceUnit>,
    claim: String,
    options: ValidateLocalOptions? = null,
): AnchorValidationResult {
    val res = validateAnchor(out, evidence, claim, AnchorLayer.L1, options)
    val cal = options?.calibratedVariant
    val act = options?.actualVariant
    if (
        res.verdict == Stage2RawVerdict.CONTRADICTS &&
        cal != null &&
        act != null &&
        (cal.schemaId != act.schemaId || cal.reasoningCap != act.reasoningCap)
    ) {
        return AnchorValidationResult(
            verdict = Stage2RawVerdict.NEI_SILENT_ESCALATE,
            anchor = res.anchor,
            failReason = AnchorFailReason.UNCALIBRATED_VARIANT,
            noDifferenceNote = false,
            trace = res.trace,
        )
    }
    return res
}

private fun findBestL2EvidenceIdx(
    quote: String,
    evidence: List<AnchorEvidenceUnit>,
    lang: String?,
): Int {
    if (trimSpace(quote).isEmpty()) return -1
    val spTok = vTok(quote, lang).tokens
    val fragments = splitFragments(quote)

    for (i in evidence.indices) {
        val unit = evidence[i]
        val evTok = vTok(unit.text, lang).tokens
        if (verbatimTokenWindow(evTok, spTok) != null) {
            return i
        }
        if (fragments.isNotEmpty()) {
            var cursor = 0
            var allMatched = true
            val matchedAll = ArrayList<Int>()
            for (frag in fragments) {
                val fragTok = vTok(frag, lang).tokens
                if (contentTokens(fragTok).size < MIN_FRAGMENT_CONTENT) {
                    allMatched = false
                    break
                }
                val after = bestWindow(evTok, fragTok, cursor)
                if (after.containment < CONTAINMENT_MIN) {
                    allMatched = false
                    break
                }
                matchedAll.addAll(after.matchedIdx)
                cursor = after.end + 1
            }
            if (allMatched && matchedAll.isNotEmpty()) {
                val minM = matchedAll[0]
                val maxM = matchedAll[matchedAll.size - 1]
                if (maxM - minM + 1 <= ceil(1.5 * spTok.size).toInt() + 2) {
                    return i
                }
            }
        }
    }
    return 0
}

fun validateL2Verdict(
    l2Out: L2VerdictInput,
    evidence: List<AnchorEvidenceUnit>,
    claim: String,
    options: ValidateAnchorOptions? = null,
): L2AnchorValidationResult {
    if (
        l2Out.s1_source_identified == L2SourceIdentified.NOT_IDENTIFIED ||
        l2Out.s3_quote_origin == L2QuoteOrigin.WEB_SOURCE ||
        l2Out.s3_quote_origin == L2QuoteOrigin.NONE ||
        l2Out.s5_verdict == CloudVerdict.NEI
    ) {
        return L2AnchorValidationResult(
            verdict = CloudVerdict.NEI,
            quote = null,
            quoteAnchor = null,
            failReason = null,
            noDifferenceNote = false,
        )
    }

    val adaptedVerdict = if (l2Out.s5_verdict == CloudVerdict.CONTRADICTED) {
        Stage2RawVerdict.CONTRADICTS
    } else {
        Stage2RawVerdict.SUPPORTED
    }
    val matchedIdx = findBestL2EvidenceIdx(l2Out.s2_quote, evidence, options?.lang)

    val adaptedInput = Stage2ValidatorInput(
        s01_evidence_span = l2Out.s2_quote,
        s02_evidence_idx = matchedIdx,
        s03_micro_reasoning = l2Out.s4_reasoning,
        s04_verdict = adaptedVerdict,
    )

    val res = validateAnchor(adaptedInput, evidence, claim, AnchorLayer.L2, options)
    if (res.failReason != null || isVerdictNei(res.verdict) || res.anchor == null) {
        return L2AnchorValidationResult(
            verdict = CloudVerdict.NEI,
            quote = null,
            quoteAnchor = null,
            failReason = res.failReason,
            noDifferenceNote = false,
        )
    }

    val finalVerdict = when {
        l2Out.s5_verdict == CloudVerdict.PARTIAL -> CloudVerdict.PARTIAL
        res.verdict == Stage2RawVerdict.CONTRADICTS -> CloudVerdict.CONTRADICTED
        else -> CloudVerdict.SUPPORTED
    }

    return L2AnchorValidationResult(
        verdict = finalVerdict,
        quote = res.anchor.snippet,
        quoteAnchor = res.anchor,
        failReason = null,
        noDifferenceNote = res.noDifferenceNote,
    )
}
