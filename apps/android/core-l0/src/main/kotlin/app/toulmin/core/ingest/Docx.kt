package app.toulmin.core.ingest

import app.toulmin.core.AuthoritativeDocxMarker
import app.toulmin.core.BibliographyEntry
import app.toulmin.core.CanonicalSectionLabel
import app.toulmin.core.CitationRuleKind
import app.toulmin.core.ImportQualityReport
import app.toulmin.core.OrderedXmlNode
import app.toulmin.core.matchCanonicalSectionLabel
import app.toulmin.core.norm
import app.toulmin.core.normLower
import app.toulmin.core.parseXmlOrdered
import app.toulmin.core.trimSpace
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

val DOCX_UNIT_TOKENS: Set<String> = setOf(
    "m", "cm", "mm", "km", "g", "kg", "s", "L", "mL", "mol", "dm",
    "\u03bcm", "\u00b5m", "nm", "m2", "cm2", "10",
)

const val DOCX_READONLY_BANNER: String =
    "This is a read-only audit copy of your Word file. Fix the original, then choose Re-import."

data class DocxFootnoteStream(
    val id: String,
    val paragraphs: List<String>,
    val anchorOffset: Int,
)

data class IngestDocxXmlInput(
    val documentXml: String,
    val footnotesXml: String? = null,
    val report: ImportQualityReport? = null,
)

data class IngestDocxResult(
    val markdownText: String,
    val footnoteStreams: List<DocxFootnoteStream>,
    val docxMarkers: List<AuthoritativeDocxMarker>,
    val bibRecords: List<IngestedBibRecord>,
    val bibliographyEntries: List<BibliographyEntry>,
    val rawReferences: List<String>,
    val docxNumberedRefs: List<String>,
    val documentKind: String,
    val editable: Boolean,
    val bannerCopy: String,
    val report: ImportQualityReport,
)

private fun getAttr(node: OrderedXmlNode, name: String): String? {
    val el = node as? OrderedXmlNode.Element ?: return null
    val attrs = el.attrs ?: return null
    val direct = attrs[name]
    if (direct != null) return direct
    val colonIdx = name.indexOf(':')
    if (colonIdx != -1) {
        val localOnly = name.substring(colonIdx + 1)
        for ((k, v) in attrs) {
            if (k == localOnly || k.endsWith(":$localOnly")) return v
        }
    }
    return null
}

private fun findFirstChild(children: List<OrderedXmlNode>, tag: String): OrderedXmlNode.Element? {
    for (ch in children) {
        if (ch is OrderedXmlNode.Element && ch.rawTag == tag) return ch
    }
    return null
}

private fun collectNodeText(nodes: List<OrderedXmlNode>, tagFilter: String? = null): String {
    val parts = ArrayList<String>()
    fun walk(list: List<OrderedXmlNode>, insideTarget: Boolean) {
        for (node in list) {
            when (node) {
                is OrderedXmlNode.Text -> if (insideTarget) parts.add(node.text)
                is OrderedXmlNode.Element -> {
                    val nextInside = if (tagFilter == null) true else insideTarget || node.rawTag == tagFilter
                    walk(node.children, nextInside)
                }
            }
        }
    }
    walk(nodes, tagFilter == null)
    return parts.joinToString("")
}

private fun base64CharValue(cu: Int): Int = when (cu) {
    in 65..90 -> cu - 65
    in 97..122 -> cu - 71
    in 48..57 -> cu + 4
    43 -> 62
    47 -> 63
    else -> -1
}

fun decodeBase64Utf8(b64: String): String {
    val vals = ArrayList<Int>()
    var padCount = 0
    for (i in 0 until b64.length) {
        val cu = b64[i].code
        if (cu == 61) {
            padCount += 1
            continue
        }
        val v = base64CharValue(cu)
        if (v >= 0) vals.add(v)
    }
    val bytes = ArrayList<Byte>()
    var i = 0
    while (i + 3 < vals.size) {
        val n = (vals[i] shl 18) or (vals[i + 1] shl 12) or (vals[i + 2] shl 6) or vals[i + 3]
        bytes.add(((n ushr 16) and 0xFF).toByte())
        bytes.add(((n ushr 8) and 0xFF).toByte())
        bytes.add((n and 0xFF).toByte())
        i += 4
    }
    val rem = vals.size % 4
    val baseIdx = vals.size - rem
    if (rem == 2) {
        val n = (vals[baseIdx] shl 18) or (vals[baseIdx + 1] shl 12)
        bytes.add(((n ushr 16) and 0xFF).toByte())
    } else if (rem == 3) {
        val n = (vals[baseIdx] shl 18) or (vals[baseIdx + 1] shl 12) or (vals[baseIdx + 2] shl 6)
        bytes.add(((n ushr 16) and 0xFF).toByte())
        bytes.add(((n ushr 8) and 0xFF).toByte())
    } else if (padCount > 0 && bytes.size >= padCount) {
        val drop = minOf(padCount, 2)
        repeat(drop) { bytes.removeAt(bytes.size - 1) }
    }
    return utf8Decode(bytes.toByteArray())
}

private fun headingHashesForStyle(styleVal: String?): Int {
    if (styleVal == null) return 0
    val lower = normLower(trimBibSpace(styleVal))
    if (lower == "title") return 1
    if (lower.startsWith("heading")) {
        val tail = trimBibSpace(lower.substring(7))
        val num = tail.toIntOrNull()
        if (num != null && num in 1..9) return num
    }
    return 0
}

private fun stripLeadingMarkdownHashes(line: String): String {
    var i = 0
    while (i < line.length && line[i].code == 35) i += 1
    return trimBibSpace(line.substring(i))
}

private fun isSuperscriptOnlyDigitsAndPunct(text: String): Boolean {
    var hasDigit = false
    for (i in 0 until text.length) {
        val cu = text[i].code
        if (isAsciiDigitCp(cu)) {
            hasDigit = true
        } else if (cu != 44 && cu != 45 && cu != 8211 && cu != 32) {
            return false
        }
    }
    return hasDigit
}

private fun readTrailingTokenBeforeOffset(text: String): Pair<Char?, String> {
    if (text.isEmpty()) return null to ""
    val prevChar = text[text.length - 1]
    var start = text.length
    while (start > 0) {
        val cu = text[start - 1].code
        if (cu == 32 || cu == 9 || cu == 10 || cu == 13 || cu == 40 || cu == 91) break
        start -= 1
    }
    return prevChar to text.substring(start)
}

private fun isExponentSuperscript(precedingText: String): Boolean {
    val (prevChar, token) = readTrailingTokenBeforeOffset(precedingText)
    if (prevChar != null && isAsciiDigitCp(prevChar.code)) return true
    return DOCX_UNIT_TOKENS.contains(token)
}

private data class ParsedFieldOutput(
    val records: List<IngestedBibRecord>,
    val markerRefIds: List<String>,
    val markerKeys: List<String>,
    val isBibliographyField: Boolean,
)

private fun emptyFieldOutput(isBib: Boolean = false): ParsedFieldOutput =
    ParsedFieldOutput(emptyList(), emptyList(), emptyList(), isBib)

private fun extractCslItemsFromJson(jsonText: String): ParsedFieldOutput {
    val parsed = try {
        Json.parseToJsonElement(jsonText) as? JsonObject
    } catch (_: Exception) {
        null
    } ?: return emptyFieldOutput()
    val citationItems = parsed["citationItems"] as? JsonArray ?: return emptyFieldOutput()

    val records = ArrayList<IngestedBibRecord>()
    val markerRefIds = ArrayList<String>()
    val markerKeys = ArrayList<String>()

    for (i in citationItems.indices) {
        val ciObj = citationItems[i] as? JsonObject ?: continue
        val itemData = ciObj["itemData"] as? JsonObject ?: continue
        val rawDoi = asNonEmptyJsonString(itemData["DOI"]) ?: asNonEmptyJsonString(itemData["doi"]) ?: ""
        val doi = normalizeDoiVerbatim(rawDoi)
        val pmcid = normalizePmcid(asNonEmptyJsonString(itemData["PMCID"]) ?: "")
        val arxivId = normalizeArxivId(asNonEmptyJsonString(itemData["arXiv"]) ?: "")
        val titleEl = itemData["title"] as? JsonPrimitive
        val title = if (titleEl != null && titleEl.isString) norm(trimBibSpace(titleEl.content)).text else ""
        val idEl = itemData["id"] as? JsonPrimitive
        val rawKey = if (idEl != null) idEl.content else doi ?: "docx_csl_${i + 1}"

        var year: String? = null
        val issuedObj = itemData["issued"] as? JsonObject
        val dp = issuedObj?.get("date-parts") as? JsonArray
        val row0 = dp?.firstOrNull() as? JsonArray
        val yPrim = row0?.firstOrNull() as? JsonPrimitive
        if (yPrim != null) year = yPrim.content

        val authors = ArrayList<ParsedAuthor>()
        val authorArr = itemData["author"] as? JsonArray
        if (authorArr != null) {
            for (el in authorArr) {
                val ao = el as? JsonObject ?: continue
                val litRaw = asNonEmptyJsonString(ao["literal"])
                if (litRaw != null) {
                    val lit = norm(litRaw).text
                    authors.add(ParsedAuthor(family = lit, literal = lit, isCorporate = true))
                } else {
                    val famRaw = asNonEmptyJsonString(ao["family"])
                    if (famRaw != null) {
                        val fam = norm(famRaw).text
                        val givRaw = asNonEmptyJsonString(ao["given"])
                        val giv = if (givRaw != null) norm(givRaw).text else null
                        authors.add(if (!giv.isNullOrEmpty()) ParsedAuthor(fam, giv) else ParsedAuthor(fam))
                    }
                }
            }
        }

        val refId = assignDeterministicRefId(doi = doi, pmcid = pmcid, arxivId = arxivId, key = rawKey, title = title)
        val first = authors.firstOrNull()
        records.add(
            IngestedBibRecord(
                refId = refId,
                key = rawKey,
                aliases = listOf(rawKey),
                sourceFormat = BibSourceFormat.DOCX_FIELD,
                entryType = asNonEmptyJsonString(itemData["type"]) ?: "article",
                doi = doi,
                pmcid = pmcid,
                arxivId = arxivId,
                title = title,
                authors = authors,
                firstAuthorFamily = if (first != null && !first.isCorporate) first.family else null,
                corporateAuthor = if (first != null && first.isCorporate) first.family else null,
                year = year,
            ),
        )
        if (!markerRefIds.contains(refId)) markerRefIds.add(refId)
        if (!markerKeys.contains(rawKey)) markerKeys.add(rawKey)
    }

    return ParsedFieldOutput(records, markerRefIds, markerKeys, false)
}

private fun collectNodesByTag(nodes: List<OrderedXmlNode>, tagName: String): List<OrderedXmlNode.Element> {
    val out = ArrayList<OrderedXmlNode.Element>()
    val targetLower = asciiLowerIngest(tagName)
    fun walk(list: List<OrderedXmlNode>) {
        for (node in list) {
            if (node is OrderedXmlNode.Element) {
                if (asciiLowerIngest(node.rawTag) == targetLower) out.add(node)
                walk(node.children)
            }
        }
    }
    walk(nodes)
    return out
}

private fun extractEndNoteRecords(xmlPayload: String): ParsedFieldOutput {
    val nodes = parseXmlOrdered(xmlPayload)
    val recordNodes = collectNodesByTag(nodes, "record")
    val records = ArrayList<IngestedBibRecord>()
    val markerRefIds = ArrayList<String>()
    val markerKeys = ArrayList<String>()

    for (i in recordNodes.indices) {
        val recChildren = recordNodes[i].children
        val recNum = trimBibSpace(collectNodesByTag(recChildren, "rec-number").joinToString("") { collectNodeText(listOf(it)) })
        val doiRaw = (collectNodesByTag(recChildren, "electronic-resource-num") + collectNodesByTag(recChildren, "doi"))
            .map { collectNodeText(listOf(it)) }
            .firstOrNull { trimBibSpace(it).isNotEmpty() }
        val doi = if (doiRaw != null) normalizeDoiVerbatim(doiRaw) else null
        val title = norm(trimBibSpace(collectNodesByTag(recChildren, "title").joinToString(" ") { collectNodeText(listOf(it)) })).text
        val year = trimBibSpace(collectNodesByTag(recChildren, "year").joinToString("") { collectNodeText(listOf(it)) })
        val authors = collectNodesByTag(recChildren, "author")
            .map { norm(trimBibSpace(collectNodeText(listOf(it)))).text }
            .filter { it.isNotEmpty() }
            .map { s ->
                val comma = s.indexOf(',')
                if (comma != -1) {
                    ParsedAuthor(trimBibSpace(s.substring(0, comma)), trimBibSpace(s.substring(comma + 1)))
                } else {
                    val parts = s.split(' ').filter { it.isNotEmpty() }
                    if (parts.size > 1) {
                        ParsedAuthor(parts[parts.size - 1], parts.subList(0, parts.size - 1).joinToString(" "))
                    } else {
                        ParsedAuthor(s)
                    }
                }
            }
        val key = if (recNum.isNotEmpty()) "en_$recNum" else doi ?: "en_${i + 1}"
        val refId = assignDeterministicRefId(doi = doi, key = key, title = title)
        val first = authors.firstOrNull()
        records.add(
            IngestedBibRecord(
                refId = refId,
                key = key,
                aliases = listOf(key),
                sourceFormat = BibSourceFormat.DOCX_FIELD,
                entryType = "article",
                doi = doi,
                pmcid = null,
                arxivId = null,
                title = title,
                authors = authors,
                firstAuthorFamily = first?.family,
                year = if (year.isNotEmpty()) year else null,
            ),
        )
        if (!markerRefIds.contains(refId)) markerRefIds.add(refId)
        if (!markerKeys.contains(key)) markerKeys.add(key)
    }

    return ParsedFieldOutput(records, markerRefIds, markerKeys, false)
}

private fun parseDocxFieldInstruction(rawInstr: String): ParsedFieldOutput {
    val instr = trimBibSpace(rawInstr)
    val zoteroPrefix = "ADDIN ZOTERO_ITEM CSL_CITATION "
    val mendeleyPrefix = "ADDIN CSL_CITATION "
    if (
        instr.startsWith("ADDIN ZOTERO_BIBL") ||
        instr.startsWith("ADDIN EN.REFLIST") ||
        instr.startsWith("ADDIN Mendeley Bibliography CSL_BIBLIOGRAPHY")
    ) {
        return emptyFieldOutput(isBib = true)
    }
    if (instr.startsWith(zoteroPrefix)) {
        return extractCslItemsFromJson(trimBibSpace(instr.substring(zoteroPrefix.length)))
    }
    if (instr.startsWith(mendeleyPrefix)) {
        return extractCslItemsFromJson(trimBibSpace(instr.substring(mendeleyPrefix.length)))
    }
    if (instr.startsWith("ADDIN EN.CITE.DATA ")) {
        val b64 = trimBibSpace(instr.substring("ADDIN EN.CITE.DATA ".length))
        return extractEndNoteRecords(decodeBase64Utf8(b64))
    }
    if (instr.startsWith("ADDIN EN.CITE")) {
        val payload = trimBibSpace(instr.substring("ADDIN EN.CITE".length))
        if (payload.startsWith("<")) return extractEndNoteRecords(payload)
        val decodedXml = decodeBase64Utf8(payload)
        if (decodedXml.contains('<')) return extractEndNoteRecords(decodedXml)
    }
    return emptyFieldOutput()
}

private fun buildFootnotesMap(footnotesXml: String?): Map<String, List<String>> {
    val map = LinkedHashMap<String, List<String>>()
    if (footnotesXml == null) return map
    val nodes = parseXmlOrdered(footnotesXml)
    for (fn in collectNodesByTag(nodes, "w:footnote")) {
        val id = getAttr(fn, "w:id")
        if (id == null || id == "-1" || id == "0") continue
        val paras = ArrayList<String>()
        for (ch in fn.children) {
            if (ch is OrderedXmlNode.Element && ch.rawTag == "w:p") {
                val txt = trimBibSpace(collectNodeText(ch.children, "w:t"))
                if (txt.isNotEmpty()) paras.add(txt)
            }
        }
        if (paras.isNotEmpty()) map[id] = paras
    }
    return map
}

private data class FieldFrame(
    var phase: String,
    var instr: String = "",
    var resultText: String = "",
    var startOffsetInPara: Int = 0,
)

private data class RunRenderResult(
    val text: String,
    val isSuperscript: Boolean,
    val footnoteRefs: List<String>,
    val instrText: String,
    val fldCharType: String?,
)

private fun renderRunText(runNode: OrderedXmlNode.Element): RunRenderResult {
    var isSuperscript = false
    val textSb = StringBuilder()
    val instrSb = StringBuilder()
    var fldCharType: String? = null
    val footnoteRefs = ArrayList<String>()

    for (ch in runNode.children) {
        val el = ch as? OrderedXmlNode.Element ?: continue
        when (el.rawTag) {
            "w:rPr" -> {
                val va = findFirstChild(el.children, "w:vertAlign")
                if (va != null && getAttr(va, "w:val") == "superscript") isSuperscript = true
            }
            "w:t" -> textSb.append(collectNodeText(el.children))
            "w:tab" -> textSb.append('\t')
            "w:br" -> textSb.append('\n')
            "w:instrText" -> instrSb.append(collectNodeText(el.children))
            "w:fldChar" -> fldCharType = getAttr(el, "w:fldCharType")
            "w:footnoteReference" -> {
                val id = getAttr(el, "w:id")
                if (id != null) footnoteRefs.add(id)
            }
        }
    }
    return RunRenderResult(textSb.toString(), isSuperscript, footnoteRefs, instrSb.toString(), fldCharType)
}

private data class RenderedParagraph(
    val text: String,
    val headingLevel: Int,
    val footnoteIds: List<String>,
    val paraMarkers: List<AuthoritativeDocxMarker>,
    val isBibliographyPara: Boolean,
)

fun ingestDocxXml(input: IngestDocxXmlInput): IngestDocxResult {
    val report = cloneReport(input.report)
    val docNodes = parseXmlOrdered(input.documentXml)
    val footnotesMap = buildFootnotesMap(input.footnotesXml)

    val documentNode = findFirstChild(docNodes, "w:document")
    val docChildren = documentNode?.children ?: docNodes
    val bodyNode = findFirstChild(docChildren, "w:body")
    val bodyChildren = bodyNode?.children ?: docChildren

    val docChunks = ArrayList<String>()
    var docLength = 0
    val footnoteStreams = ArrayList<DocxFootnoteStream>()
    val docxMarkers = ArrayList<AuthoritativeDocxMarker>()
    val rawBibRecords = ArrayList<IngestedBibRecord>()
    val rawReferences = ArrayList<String>()
    var inReferencesSection = false
    var seenFirstHeading = false
    var activeBibField = false

    fun appendBlockText(blockText: String): Int {
        val startOffset = if (docLength > 0) docLength + 2 else 0
        if (docLength > 0) {
            docChunks.add("\n\n")
            docLength += 2
        }
        docChunks.add(blockText)
        docLength += blockText.length
        return startOffset
    }

    val fieldStack = ArrayList<FieldFrame>()

    fun renderParagraph(pChildren: List<OrderedXmlNode>, allowMarkdownHeading: Boolean): RenderedParagraph {
        var headingLevel = 0
        if (allowMarkdownHeading) {
            val pPr = findFirstChild(pChildren, "w:pPr")
            if (pPr != null) {
                val pStyle = findFirstChild(pPr.children, "w:pStyle")
                if (pStyle != null) headingLevel = headingHashesForStyle(getAttr(pStyle, "w:val"))
            }
        }
        val paraBody = StringBuilder()
        val footnoteIds = ArrayList<String>()
        val paraMarkers = ArrayList<AuthoritativeDocxMarker>()
        var isBibliographyPara = false

        fun processRun(rNode: OrderedXmlNode.Element) {
            val r = renderRunText(rNode)
            for (fnId in r.footnoteRefs) {
                if (!footnoteIds.contains(fnId)) footnoteIds.add(fnId)
            }
            if (r.fldCharType == "begin") {
                fieldStack.add(FieldFrame("instr", startOffsetInPara = paraBody.length))
                return
            }
            if (r.fldCharType == "separate") {
                val top = fieldStack.lastOrNull()
                if (top != null) {
                    top.phase = "result"
                    top.startOffsetInPara = paraBody.length
                }
                return
            }
            if (r.fldCharType == "end") {
                val top = if (fieldStack.isNotEmpty()) fieldStack.removeAt(fieldStack.size - 1) else null
                if (top != null) {
                    val parsedField = parseDocxFieldInstruction(top.instr)
                    if (parsedField.isBibliographyField) {
                        isBibliographyPara = true
                        activeBibField = false
                    } else if (parsedField.records.isNotEmpty() && top.resultText.isNotEmpty()) {
                        rawBibRecords.addAll(parsedField.records)
                        paraMarkers.add(
                            AuthoritativeDocxMarker(
                                start = top.startOffsetInPara,
                                end = top.startOffsetInPara + top.resultText.length,
                                kind = CitationRuleKind.DOCX_FIELD,
                                keys = parsedField.markerKeys,
                                refIds = parsedField.markerRefIds,
                            ),
                        )
                    }
                }
                return
            }

            val topField = fieldStack.lastOrNull()
            if (topField != null && topField.phase == "instr") {
                if (r.instrText.isNotEmpty()) {
                    topField.instr += r.instrText
                    val instrTrim = trimBibSpace(topField.instr)
                    if (
                        instrTrim.startsWith("ADDIN ZOTERO_BIBL") ||
                        instrTrim.startsWith("ADDIN EN.REFLIST") ||
                        instrTrim.startsWith("ADDIN Mendeley Bibliography CSL_BIBLIOGRAPHY")
                    ) {
                        isBibliographyPara = true
                        activeBibField = true
                    }
                }
                return
            }
            if (topField != null && topField.phase == "result") {
                topField.resultText += r.text
                paraBody.append(r.text)
                return
            }
            if (r.text.isNotEmpty()) {
                if (r.isSuperscript && isSuperscriptOnlyDigitsAndPunct(r.text)) {
                    val trimmedSup = trimBibSpace(r.text)
                    if (isExponentSuperscript(paraBody.toString())) {
                        paraBody.append('^').append(trimmedSup)
                    } else {
                        paraBody.append('[').append(trimmedSup).append(']')
                    }
                } else {
                    paraBody.append(r.text)
                }
            }
        }

        fun walkParaChildren(nodes: List<OrderedXmlNode>) {
            for (ch in nodes) {
                val el = ch as? OrderedXmlNode.Element ?: continue
                when (el.rawTag) {
                    "w:r" -> processRun(el)
                    "w:fldSimple" -> {
                        val instr = getAttr(el, "w:instr") ?: ""
                        val parsedField = parseDocxFieldInstruction(instr)
                        val resultText = collectNodeText(el.children, "w:t")
                        if (parsedField.isBibliographyField) {
                            isBibliographyPara = true
                        } else {
                            val startInPara = paraBody.length
                            paraBody.append(resultText)
                            if (parsedField.records.isNotEmpty() && resultText.isNotEmpty()) {
                                rawBibRecords.addAll(parsedField.records)
                                paraMarkers.add(
                                    AuthoritativeDocxMarker(
                                        start = startInPara,
                                        end = startInPara + resultText.length,
                                        kind = CitationRuleKind.DOCX_FIELD,
                                        keys = parsedField.markerKeys,
                                        refIds = parsedField.markerRefIds,
                                    ),
                                )
                            }
                        }
                    }
                    "m:oMathPara" -> {
                        val mathInner = collectNodeText(el.children, "m:t")
                        paraBody.append('$').append(mathInner).append('$')
                        report.mathRegions.display += 1
                    }
                    "m:oMath" -> {
                        val mathInner = collectNodeText(el.children, "m:t")
                        paraBody.append('$').append(mathInner).append('$')
                        report.mathRegions.inline += 1
                    }
                    "w:hyperlink", "w:sdt", "w:sdtContent" -> walkParaChildren(el.children)
                }
            }
        }

        walkParaChildren(pChildren)
        val bodyStr = paraBody.toString()
        if (headingLevel > 0) {
            val prefix = "#".repeat(headingLevel) + " "
            val shifted = paraMarkers.map { m -> m.copy(start = m.start + prefix.length, end = m.end + prefix.length) }
            return RenderedParagraph(
                text = prefix + trimSpace(bodyStr),
                headingLevel = headingLevel,
                footnoteIds = footnoteIds,
                paraMarkers = shifted,
                isBibliographyPara = isBibliographyPara,
            )
        }
        return RenderedParagraph(bodyStr, 0, footnoteIds, paraMarkers, isBibliographyPara)
    }

    for (child in bodyChildren) {
        val el = child as? OrderedXmlNode.Element ?: continue
        if (el.rawTag == "w:p") {
            val rendered = renderParagraph(el.children, true)
            if (rendered.headingLevel > 0) {
                val headingLabel = matchCanonicalSectionLabel(
                    stripLeadingMarkdownHashes(rendered.text),
                    !seenFirstHeading,
                )
                seenFirstHeading = true
                inReferencesSection = headingLabel == CanonicalSectionLabel.REFERENCES
            }
            if (rendered.isBibliographyPara || activeBibField) {
                val refLine = trimSpace(rendered.text)
                if (refLine.isNotEmpty()) rawReferences.add(refLine)
                continue
            }
            if (inReferencesSection && rendered.headingLevel == 0) {
                val refLine = trimSpace(rendered.text)
                if (refLine.isNotEmpty()) rawReferences.add(refLine)
                continue
            }
            val trimmedCheck = trimSpace(rendered.text)
            if (trimmedCheck.isEmpty() && rendered.paraMarkers.isEmpty()) continue

            val blockStart = appendBlockText(rendered.text)
            for (pm in rendered.paraMarkers) {
                docxMarkers.add(pm.copy(start = blockStart + pm.start, end = blockStart + pm.end))
            }
            for (fnId in rendered.footnoteIds) {
                val fnParas = footnotesMap[fnId]
                if (fnParas != null) {
                    report.footnotes += 1
                    footnoteStreams.add(DocxFootnoteStream(fnId, fnParas, blockStart + rendered.text.length))
                }
            }
        } else if (el.rawTag == "w:tbl") {
            val rows = ArrayList<List<String>>()
            for (tr in el.children) {
                if (tr !is OrderedXmlNode.Element || tr.rawTag != "w:tr") continue
                val cells = ArrayList<String>()
                for (tc in tr.children) {
                    if (tc !is OrderedXmlNode.Element || tc.rawTag != "w:tc") continue
                    val cellParts = ArrayList<String>()
                    for (cp in tc.children) {
                        if (cp is OrderedXmlNode.Element && cp.rawTag == "w:p") {
                            val pr = renderParagraph(cp.children, false)
                            val t = trimSpace(pr.text)
                            if (t.isNotEmpty()) cellParts.add(t)
                        }
                    }
                    cells.add(cellParts.joinToString(" "))
                }
                if (cells.isNotEmpty()) rows.add(cells)
            }
            if (rows.isNotEmpty()) {
                report.tablesParsed += 1
                val header = rows[0]
                val sep = header.map { "---" }
                val lines = ArrayList<String>(rows.size + 1)
                lines.add("| ${header.joinToString(" | ")} |")
                lines.add("| ${sep.joinToString(" | ")} |")
                for (r in 1 until rows.size) {
                    lines.add("| ${rows[r].joinToString(" | ")} |")
                }
                appendBlockText(lines.joinToString("\n"))
            }
        }
    }

    val deduped = deduplicateBibRecords(rawBibRecords)
    val finalRecords = if (deduped.records.isNotEmpty()) {
        deduped.records
    } else {
        rawReferences.mapIndexed { idx, rawRef ->
            val key = (idx + 1).toString()
            IngestedBibRecord(
                refId = assignDeterministicRefId(raw = rawRef, key = key),
                key = key,
                aliases = listOf(key),
                sourceFormat = BibSourceFormat.RAW_TEXT,
                entryType = "raw",
                orderIndex = idx + 1,
                doi = null,
                pmcid = null,
                arxivId = null,
                title = rawRef,
                authors = emptyList(),
                raw = rawRef,
            )
        }
    }

    return IngestDocxResult(
        markdownText = docChunks.joinToString(""),
        footnoteStreams = footnoteStreams,
        docxMarkers = docxMarkers,
        bibRecords = finalRecords,
        bibliographyEntries = toBibliographyEntries(finalRecords),
        rawReferences = rawReferences,
        docxNumberedRefs = if (rawReferences.isNotEmpty()) finalRecords.map { it.refId } else emptyList(),
        documentKind = "multi_file",
        editable = false,
        bannerCopy = DOCX_READONLY_BANNER,
        report = report,
    )
}
