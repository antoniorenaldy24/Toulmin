package app.toulmin.core.ingest

import app.toulmin.core.ChunkPdfOptions
import app.toulmin.core.ChunkPdfResult
import app.toulmin.core.EvidenceSourceKind
import app.toulmin.core.PdfPageInput
import app.toulmin.core.chunkPdfPages
import app.toulmin.core.computeEvidenceVersion
import app.toulmin.core.normLower

data class PdfBibliographyRef(
    val refId: String,
    val doi: String?,
)

data class IngestUserPdfInput(
    val refId: String? = null,
    val pages: List<PdfPageInput>,
    val bibliography: List<PdfBibliographyRef>? = null,
    val yDirection: String = "bottom-up",
    val spikeSW5Primary: Boolean = false,
    val applyNeighbourExtension: Boolean = true,
)

data class IngestUserPdfResult(
    val pdf: ChunkPdfResult,
    val page1Doi: String?,
    val page1ArxivId: String?,
    val matchedRefId: String?,
    val evidenceVersion: String,
)

private fun isDisallowedPage1DoiChar(cu: Int): Boolean =
    cu <= 32 || cu == 34 || cu == 60 || cu == 62 || cu == 127 || cu == 160

fun scanPage1Doi(page1Text: String): String? {
    val n = page1Text.length
    var pos = 0
    while (pos < n) {
        val idx = page1Text.indexOf("10.", pos)
        if (idx == -1) return null
        if (idx > 0 && isAsciiDigitCp(page1Text[idx - 1].code)) {
            pos = idx + 3
            continue
        }
        var slashPos = idx + 3
        var regDigits = 0
        while (slashPos < n && isAsciiDigitCp(page1Text[slashPos].code) && regDigits <= 9) {
            regDigits += 1
            slashPos += 1
        }
        if (regDigits !in 4..9 || slashPos >= n || page1Text[slashPos].code != 47) {
            pos = idx + 3
            continue
        }

        val sufStart = slashPos + 1
        var sufEnd = sufStart
        while (sufEnd < n && sufEnd - sufStart < 300) {
            if (isDisallowedPage1DoiChar(page1Text[sufEnd].code)) break
            sufEnd += 1
        }
        var cand = page1Text.substring(idx, sufEnd)
        while (cand.length > sufStart - idx) {
            val tail = cand[cand.length - 1]
            if (tail == '.' || tail == ',' || tail == ';' || tail == ')') {
                cand = cand.substring(0, cand.length - 1)
            } else {
                break
            }
        }
        if (isValidDoi(cand)) return cand
        pos = idx + 3
    }
    return null
}

fun scanPage1ArxivId(page1Text: String): String? {
    val lower = asciiLowerIngest(page1Text)
    var pos = 0
    while (pos < lower.length) {
        val idx = lower.indexOf("arxiv:", pos)
        if (idx == -1) return null
        var start = idx + 6
        while (start < page1Text.length && page1Text[start].code == 32) start += 1
        var end = start
        while (end < page1Text.length) {
            val cu = page1Text[end].code
            if (isDisallowedPage1DoiChar(cu) || cu == 41 || cu == 93 || cu == 44 || cu == 59) break
            end += 1
        }
        var cand = page1Text.substring(start, end)
        if (cand.endsWith(".")) cand = cand.substring(0, cand.length - 1)
        if (isValidArxivId(cand)) return cand
        pos = idx + 6
    }
    return null
}

fun matchPdfToReference(page1Doi: String?, bibliography: List<PdfBibliographyRef>): String? {
    if (page1Doi == null) return null
    val target = normLower(page1Doi)
    for (entry in bibliography) {
        if (entry.doi != null && normLower(entry.doi) == target) {
            return entry.refId
        }
    }
    return null
}

fun ingestUserPdf(input: IngestUserPdfInput): IngestUserPdfResult {
    val initialRefId = input.refId ?: "user_pdf"
    val opts = ChunkPdfOptions(
        sourceKind = EvidenceSourceKind.USER_PDF,
        yDirection = input.yDirection,
        spikeSW5Primary = input.spikeSW5Primary,
        applyNeighbourExtension = input.applyNeighbourExtension,
    )
    var pdf = chunkPdfPages(initialRefId, input.pages, opts)
    val page1Text = pdf.pageTexts.firstOrNull() ?: ""
    val page1Doi = scanPage1Doi(page1Text)
    val page1ArxivId = scanPage1ArxivId(page1Text)
    val matchedRefId = if (input.bibliography != null) {
        matchPdfToReference(page1Doi, input.bibliography)
    } else {
        null
    }
    if (input.refId == null && matchedRefId != null && matchedRefId != initialRefId) {
        pdf = chunkPdfPages(matchedRefId, input.pages, opts)
    }
    val evidenceVersion = computeEvidenceVersion(pdf.units.map { it.chunkId })
    return IngestUserPdfResult(
        pdf = pdf,
        page1Doi = page1Doi,
        page1ArxivId = page1ArxivId,
        matchedRefId = matchedRefId,
        evidenceVersion = evidenceVersion,
    )
}
