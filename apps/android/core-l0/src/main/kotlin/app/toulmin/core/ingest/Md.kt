package app.toulmin.core.ingest

import app.toulmin.core.BibliographyEntry
import app.toulmin.core.ImportQualityReport
import app.toulmin.core.MarkdownNumberedRef
import app.toulmin.core.PreMaskOptions
import app.toulmin.core.PreMaskResult
import app.toulmin.core.SourceFormat
import app.toulmin.core.compareCodeUnits
import app.toulmin.core.extractMarkdownNumberedReferences
import app.toulmin.core.normLower
import app.toulmin.core.preMask

data class PandocFrontMatter(
    val bibliography: List<String>,
    val lang: String? = null,
    val math: Boolean? = null,
    val csl: String? = null,
)

data class IngestMarkdownInput(
    val fileName: String? = null,
    val text: String,
    val siblingFiles: Map<String, String>? = null,
    val report: ImportQualityReport? = null,
)

data class IngestMarkdownResult(
    val text: String,
    val documentKind: String,
    val editable: Boolean,
    val frontMatter: PandocFrontMatter,
    val preMaskResult: PreMaskResult,
    val bibFilesUsed: List<String>,
    val bibRecords: List<IngestedBibRecord>,
    val bibliographyEntries: List<BibliographyEntry>,
    val markdownNumberedRefs: List<MarkdownNumberedRef>,
    val report: ImportQualityReport,
)

private fun stripYamlQuotes(raw: String): String {
    val s = trimTexSpace(raw)
    if (s.length >= 2) {
        val c0 = s[0].code
        val c1 = s[s.length - 1].code
        if ((c0 == 34 && c1 == 34) || (c0 == 39 && c1 == 39)) {
            return trimTexSpace(s.substring(1, s.length - 1))
        }
    }
    return s
}

private fun stripYamlInlineComment(raw: String): String {
    var inSingle = false
    var inDouble = false
    var i = 0
    while (i < raw.length) {
        val cu = raw[i].code
        if (inDouble && cu == 92) {
            i += 2
            continue
        }
        if (cu == 39 && !inDouble) {
            inSingle = !inSingle
            i += 1
            continue
        }
        if (cu == 34 && !inSingle) {
            inDouble = !inDouble
            i += 1
            continue
        }
        if (cu == 35 && !inSingle && !inDouble) {
            if (i == 0) return ""
            val prev = raw[i - 1].code
            if (prev == 32 || prev == 9) return trimTexSpace(raw.substring(0, i))
        }
        i += 1
    }
    return trimTexSpace(raw)
}

fun parsePandocFrontMatter(markdownText: String): PandocFrontMatter {
    val lines = splitLinesCrlf(markdownText)
    if (lines.isEmpty() || trimTexSpace(lines[0]) != "---") {
        return PandocFrontMatter(emptyList())
    }

    val bibliography = ArrayList<String>()
    var lang: String? = null
    var math: Boolean? = null
    var csl: String? = null
    var inBibList = false

    for (idx in 1 until lines.size) {
        val rawLine = lines[idx]
        val trimmed = trimTexSpace(rawLine)
        if (trimmed == "---" || trimmed == "...") break
        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

        if (inBibList) {
            if (trimmed.startsWith("-")) {
                val item = stripYamlQuotes(stripYamlInlineComment(trimmed.substring(1)))
                if (item.isNotEmpty() && !bibliography.contains(item)) bibliography.add(item)
                continue
            }
            if (!rawLine.startsWith(" ") && !rawLine.startsWith("\t")) {
                inBibList = false
            } else {
                continue
            }
        }

        val colon = trimmed.indexOf(':')
        if (colon == -1) continue
        val key = asciiLowerIngest(trimTexSpace(trimmed.substring(0, colon)))
        val valRaw = stripYamlInlineComment(trimmed.substring(colon + 1))

        when (key) {
            "bibliography" -> {
                if (valRaw.isEmpty()) {
                    inBibList = true
                } else if (valRaw.startsWith("[") && valRaw.endsWith("]")) {
                    val inner = valRaw.substring(1, valRaw.length - 1)
                    for (p in inner.split(',')) {
                        val item = stripYamlQuotes(stripYamlInlineComment(p))
                        if (item.isNotEmpty() && !bibliography.contains(item)) bibliography.add(item)
                    }
                } else {
                    val item = stripYamlQuotes(valRaw)
                    if (item.isNotEmpty() && !bibliography.contains(item)) bibliography.add(item)
                }
            }
            "lang" -> {
                val v = stripYamlQuotes(valRaw)
                if (v.isNotEmpty()) lang = v
            }
            "math" -> {
                when (asciiLowerIngest(stripYamlQuotes(valRaw))) {
                    "true" -> math = true
                    "false" -> math = false
                }
            }
            "csl" -> {
                val v = stripYamlQuotes(valRaw)
                if (v.isNotEmpty()) csl = v
            }
        }
    }

    return PandocFrontMatter(bibliography, lang, math, csl)
}

private fun parseBibByExtension(path: String, content: String): List<IngestedBibRecord> {
    val lower = asciiLowerIngest(path)
    if (lower.endsWith(".ris")) return parseRis(content).records
    if (lower.endsWith(".json") || lower.endsWith(".csljson")) return parseCslJson(content).records
    return parseBibTex(content).records
}

fun ingestMarkdownDocument(input: IngestMarkdownInput): IngestMarkdownResult {
    val report = cloneReport(input.report)
    val siblings = if (input.siblingFiles != null) toNormalizedFileMap(input.siblingFiles) else emptyMap()
    if (report.filesRead == 0) report.filesRead = 1 + siblings.size

    val frontMatter = parsePandocFrontMatter(input.text)
    val preMaskResult = preMask(
        input.text,
        SourceFormat.MD,
        PreMaskOptions(frontMatterMath = frontMatter.math, report = report),
    )
    val markdownNumberedRefs = extractMarkdownNumberedReferences(input.text, preMaskResult)

    val siblingKeys = siblings.keys.sortedWith(::compareCodeUnits)
    val bibFilesUsed = ArrayList<String>()
    val rawRecords = ArrayList<IngestedBibRecord>()

    if (frontMatter.bibliography.isNotEmpty()) {
        for (rawDecl in frontMatter.bibliography) {
            val normRes = normalizeArchivePath(rawDecl)
            val decl = if (normRes is NormalizePathResult.Ok) normRes.path else trimTexSpace(rawDecl)
            val candidates = ArrayList<String>(2)
            candidates.add(decl)
            val declLowerPre = asciiLowerIngest(decl)
            if (!declLowerPre.endsWith(".bib") && !declLowerPre.endsWith(".ris") && !declLowerPre.endsWith(".json")) {
                candidates.add("$decl.bib")
            }
            var hit: String? = null
            for (cand in candidates) {
                val candLower = normLower(cand)
                hit = siblingKeys.firstOrNull { k ->
                    k == cand || normLower(k) == candLower || normLower(k).endsWith("/$candLower")
                }
                if (hit != null) break
            }
            if (hit != null && !bibFilesUsed.contains(hit)) {
                bibFilesUsed.add(hit)
            }
        }
    } else {
        for (k in siblingKeys) {
            val l = asciiLowerIngest(k)
            if (l.endsWith(".bib") || l.endsWith(".ris") || l.endsWith(".json")) {
                bibFilesUsed.add(k)
            }
        }
    }

    for (bibPath in bibFilesUsed) {
        val content = siblings[bibPath] ?: continue
        rawRecords.addAll(parseBibByExtension(bibPath, content))
    }

    if (rawRecords.isEmpty() && markdownNumberedRefs.isNotEmpty()) {
        for (nr in markdownNumberedRefs) {
            val key = nr.index.toString()
            rawRecords.add(
                IngestedBibRecord(
                    refId = assignDeterministicRefId(raw = nr.text, key = key),
                    key = key,
                    aliases = listOf(key),
                    sourceFormat = BibSourceFormat.RAW_TEXT,
                    entryType = "raw",
                    orderIndex = nr.index,
                    doi = null,
                    pmcid = null,
                    arxivId = null,
                    title = nr.text,
                    authors = emptyList(),
                    raw = nr.text,
                ),
            )
        }
    }

    val deduped = deduplicateBibRecords(rawRecords)
    return IngestMarkdownResult(
        text = input.text,
        documentKind = "single_file",
        editable = true,
        frontMatter = frontMatter,
        preMaskResult = preMaskResult,
        bibFilesUsed = bibFilesUsed,
        bibRecords = deduped.records,
        bibliographyEntries = toBibliographyEntries(deduped.records),
        markdownNumberedRefs = markdownNumberedRefs,
        report = preMaskResult.report,
    )
}
