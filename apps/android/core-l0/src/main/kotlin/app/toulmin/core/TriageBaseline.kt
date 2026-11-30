package app.toulmin.core

import kotlin.math.max

val CAUSAL_SINGLE_WORDS: Set<String> = hashSetOf(
    "cause", "causes", "caused", "causing",
    "induce", "induces", "induced",
    "mediate", "mediates", "mediated",
)

val CAUSAL_MULTI_WORD_PHRASES: List<List<String>> = listOf(
    listOf("leads", "to"),
    listOf("led", "to"),
    listOf("lead", "to"),
    listOf("resulted", "in"),
    listOf("results", "in"),
    listOf("result", "in"),
    listOf("because", "of"),
    listOf("due", "to"),
    listOf("attributable", "to"),
)

val COMPARATIVE_CUES: Set<String> = hashSetOf(
    "increase", "increased", "increases",
    "decrease", "decreased", "decreases",
    "reduce", "reduced", "reduces", "reduction",
    "improve", "improved", "improves",
    "higher", "lower", "greater", "fewer",
    "compared", "versus", "vs",
    "outperform", "outperformed", "superior", "inferior",
    "associated", "association", "correlated", "correlation",
    "predict", "predicted", "predicts",
)

val COMPARATIVE_WITH_NUMBER: Set<String> = hashSetOf(
    "more", "less", "than", "risk", "odds",
)

val EXISTENCE_CUES: Set<String> = hashSetOf(
    "exist", "exists", "present", "presence",
    "identified", "detected", "observed", "found", "reported", "occurs", "occur",
)

val UNCITED_SECTIONS: Set<CanonicalSectionLabel> = hashSetOf(
    CanonicalSectionLabel.INTRODUCTION,
    CanonicalSectionLabel.DISCUSSION,
    CanonicalSectionLabel.UNLABELED,
)

val METHOD_OPENERS: List<List<String>> = listOf(
    listOf("we", "used"),
    listOf("we", "performed"),
    listOf("we", "conducted"),
    listOf("we", "collected"),
    listOf("we", "recruited"),
    listOf("we", "analyzed"),
    listOf("we", "analysed"),
    listOf("we", "measured"),
    listOf("we", "applied"),
    listOf("we", "followed"),
    listOf("data", "were"),
    listOf("samples", "were"),
    listOf("participants", "were"),
)

data class BaselineTriageInput(
    val clauseText: String,
    val section: String,
    val hasResolvedCitation: Boolean,
    val citationSpans: List<TextRange>? = null,
    val clauseWordRange: TextRange? = null,
    val lang: String? = null,
    val format: SourceFormat? = null,
)

private fun canonicalizeTriageSection(section: String): CanonicalSectionLabel {
    val lowered = normLower(trimSpace(section))
    return CanonicalSectionLabel.entries.firstOrNull { it.wireName == lowered }
        ?: matchCanonicalSectionLabel(section, false)
        ?: CanonicalSectionLabel.UNLABELED
}

private fun overlapsAnyRange(start: Int, end: Int, ranges: List<TextRange>): Boolean {
    for (r in ranges) {
        if (start < r.end && end > r.start) return true
    }
    return false
}

private fun extractClauseWordsLower(
    clauseText: String,
    citationSpans: List<TextRange>,
    lang: String?,
    format: SourceFormat?,
): List<String> {
    val prep = prepareInput(clauseText, PrepareInputOptions(lang = lang, format = format, applyLatex = true))
    val spans = extractWordSpans(prep.normLowerText)
    val words = ArrayList<String>(spans.size)
    for (ws in spans) {
        val rawSpan = toRawSpan(prep, ws.start, ws.end)
        if (overlapsAnyRange(rawSpan.start, rawSpan.end, citationSpans)) continue
        words.add(ws.text)
    }
    return words
}

private fun matchesPhraseAt(words: List<String>, startIdx: Int, phrase: List<String>): Boolean {
    if (startIdx + phrase.size > words.size) return false
    for (i in phrase.indices) {
        if (words[startIdx + i] != phrase[i]) return false
    }
    return true
}

private fun containsCausalCue(words: List<String>): Boolean {
    for (i in words.indices) {
        if (CAUSAL_SINGLE_WORDS.contains(words[i])) return true
        for (phrase in CAUSAL_MULTI_WORD_PHRASES) {
            if (matchesPhraseAt(words, i, phrase)) return true
        }
    }
    return false
}

private fun startsWithMethodOpener(words: List<String>): Boolean {
    for (opener in METHOD_OPENERS) {
        if (matchesPhraseAt(words, 0, opener)) return true
    }
    return false
}

private fun clampWordIndex(idx: Int): Int = when {
    idx < 0 -> 0
    idx > 79 -> 79
    else -> idx
}

fun baselineTriage(input: BaselineTriageInput): BaselineTriage {
    val citationSpans = input.citationSpans
        ?: scanCitations(input.clauseText).map { TextRange(it.start, it.end) }

    val nums = extractQuantities(
        input.clauseText,
        ExtractQuantitiesOptions(
            lang = input.lang,
            format = input.format,
            citationSpans = citationSpans,
        ),
    )

    val words = extractClauseWordsLower(input.clauseText, citationSpans, input.lang, input.format)
    val sec = canonicalizeTriageSection(input.section)

    val claimType = when {
        nums.isNotEmpty() -> ClaimType.QUANTITATIVE
        containsCausalCue(words) -> ClaimType.CAUSAL
        words.any { COMPARATIVE_CUES.contains(it) } ||
            (nums.isNotEmpty() && words.any { COMPARATIVE_WITH_NUMBER.contains(it) }) -> ClaimType.COMPARATIVE
        words.any { EXISTENCE_CUES.contains(it) } -> ClaimType.EXISTENCE
        sec == CanonicalSectionLabel.METHODS || startsWithMethodOpener(words) -> ClaimType.METHODOLOGICAL
        else -> ClaimType.NON_EMPIRICAL
    }

    val worth = if (
        claimType == ClaimType.QUANTITATIVE ||
        claimType == ClaimType.CAUSAL ||
        claimType == ClaimType.COMPARATIVE ||
        (claimType == ClaimType.EXISTENCE && input.hasResolvedCitation)
    ) {
        Worth.HIGH
    } else {
        Worth.LOW
    }

    val uncited = !input.hasResolvedCitation &&
        worth == Worth.HIGH &&
        claimType != ClaimType.METHODOLOGICAL &&
        UNCITED_SECTIONS.contains(sec)

    val rawStart = input.clauseWordRange?.start ?: 0
    val rawEnd = input.clauseWordRange?.end ?: max(0, words.size - 1)
    val atomStart = clampWordIndex(rawStart)
    val atomEnd = max(atomStart, clampWordIndex(rawEnd))

    return BaselineTriage(
        atoms = listOf(Atom(atomStart, atomEnd, claimType)),
        worth = worth,
        claimType = claimType,
        uncited = uncited,
    )
}

fun mapAtomsToClauses(
    atoms: List<Atom>,
    clauseWordRanges: List<TextRange>,
): List<List<Atom>> {
    val perClause = ArrayList<MutableList<Atom>>(clauseWordRanges.size)
    for (i in clauseWordRanges.indices) perClause.add(ArrayList())

    for (atom in atoms) {
        if (atom.end < atom.start) continue
        var bestClauseIdx = -1
        var bestOverlap = 0
        for (cIdx in clauseWordRanges.indices) {
            val cr = clauseWordRanges[cIdx]
            val ovStart = maxOf(atom.start, cr.start)
            val ovEnd = minOf(atom.end, cr.end)
            val overlap = if (ovEnd >= ovStart) ovEnd - ovStart + 1 else 0
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                bestClauseIdx = cIdx
            }
        }
        if (bestClauseIdx != -1 && bestOverlap > 0) {
            perClause[bestClauseIdx].add(Atom(atom.start, atom.end, atom.claimType))
        }
    }
    return perClause
}
