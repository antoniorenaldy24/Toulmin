package app.toulmin.core

import app.toulmin.core.ingest.ArchiveEntryInput
import app.toulmin.core.ingest.ArchiveMode
import app.toulmin.core.ingest.ExpandLatexProjectInput
import app.toulmin.core.ingest.IngestArchiveOptions
import app.toulmin.core.ingest.IngestDocxXmlInput
import app.toulmin.core.ingest.IngestLatexProjectInput
import app.toulmin.core.ingest.IngestMarkdownInput
import app.toulmin.core.ingest.expandLatexProject
import app.toulmin.core.ingest.fileLineToGlobal
import app.toulmin.core.ingest.globalToFileLine
import app.toulmin.core.ingest.ingestArchiveEntries
import app.toulmin.core.ingest.ingestDocxXml
import app.toulmin.core.ingest.ingestLatexProject
import app.toulmin.core.ingest.ingestMarkdownDocument
import app.toulmin.core.ingest.normalizeDoiVerbatim
import app.toulmin.core.ingest.parseBibItems
import app.toulmin.core.ingest.parseBibTex
import app.toulmin.core.ingest.parseCslJson
import app.toulmin.core.ingest.parseRis
import app.toulmin.core.ingest.scanPage1Doi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

class ConformanceIngestTest {
    @Test
    fun `conformance ingest fixture has 19 vectors`() {
        val cases = ConformanceTestHelper.loadGoldenArray("ingest.json")
        assertEquals(19, cases.size)
    }

    @TestFactory
    fun `conformance-l0-ingest vectors match Kotlin ingest parity`(): List<DynamicTest> {
        val cases = ConformanceTestHelper.loadGoldenArray("ingest.json")
        return cases.map { elem ->
            val tc = elem.jsonObject
            val id = tc.getValue("id").jsonPrimitive.content
            val op = tc.getValue("op").jsonPrimitive.content
            val input = tc.getValue("input")
            val expected = tc.getValue("expected")

            DynamicTest.dynamicTest("$id ($op)") {
                when (op) {
                    "normalizeDoiVerbatim" -> {
                        val actual = normalizeDoiVerbatim(input.jsonPrimitive.content)
                        val expStr = if (expected is JsonNull) null else expected.jsonPrimitive.content
                        assertEquals(expStr, actual)
                    }
                    "parseBibTex" -> {
                        val res = parseBibTex(input.jsonPrimitive.content)
                        assertBibResultMatches(expected.jsonObject, res)
                    }
                    "parseRis" -> {
                        val res = parseRis(input.jsonPrimitive.content)
                        assertBibResultMatches(expected.jsonObject, res)
                    }
                    "parseCslJson" -> {
                        val res = parseCslJson(input.jsonPrimitive.content)
                        assertBibResultMatches(expected.jsonObject, res)
                    }
                    "parseBibItems" -> {
                        val res = parseBibItems(input.jsonPrimitive.content)
                        assertBibResultMatches(expected.jsonObject, res)
                    }
                    "ingestArchiveEntries" -> {
                        val inp = input.jsonObject
                        val exp = expected.jsonObject
                        val archiveBytes = inp.getValue("archiveBytes").jsonPrimitive.long
                        val synthCount = inp["syntheticEntryCount"]?.jsonPrimitive?.int
                        val decompressedPaths = ArrayList<String>()
                        val entries: List<ArchiveEntryInput> = if (synthCount != null) {
                            (0 until synthCount).map { idx ->
                                val path = "f_$idx.tex"
                                ArchiveEntryInput(
                                    path = path,
                                    compressedSize = 10L,
                                    uncompressedSize = 10L,
                                    readText = {
                                        decompressedPaths.add(path)
                                        "text"
                                    },
                                )
                            }
                        } else {
                            inp["entries"]!!.jsonArray.map { eEl ->
                                val e = eEl.jsonObject
                                val path = e.getValue("path").jsonPrimitive.content
                                val comp = e.getValue("compressedSize").jsonPrimitive.long
                                val uncomp = e.getValue("uncompressedSize").jsonPrimitive.long
                                val txt = e.getValue("text").jsonPrimitive.content
                                ArchiveEntryInput(
                                    path = path,
                                    compressedSize = comp,
                                    uncompressedSize = uncomp,
                                    readText = {
                                        decompressedPaths.add(path)
                                        if (txt.length == 1 && uncomp > 1024L) {
                                            txt.repeat(uncomp.toInt())
                                        } else {
                                            txt
                                        }
                                    },
                                )
                            }
                        }
                        val res = ingestArchiveEntries(
                            IngestArchiveOptions(
                                archiveBytes = archiveBytes,
                                entries = entries,
                                mode = ArchiveMode.LATEX_ARCHIVE,
                            ),
                        )
                        assertEquals(exp.getValue("ok").jsonPrimitive.boolean, res.ok)
                        exp["errorCode"]?.let {
                            assertEquals(it.jsonPrimitive.content, res.errorCode?.wireName)
                        }
                        exp["orderedPaths"]?.let {
                            assertEquals(it.jsonArray.map { x -> x.jsonPrimitive.content }, res.orderedPaths)
                        }
                        exp["decompressedPaths"]?.let {
                            assertEquals(it.jsonArray.map { x -> x.jsonPrimitive.content }, decompressedPaths)
                        }
                        exp["violationReasons"]?.let {
                            assertEquals(
                                it.jsonArray.map { x -> x.jsonPrimitive.content },
                                res.violations.map { v -> v.reason.wireName },
                            )
                        }
                        exp["filesSkipped"]?.let {
                            assertEquals(it.jsonPrimitive.int, res.report.filesSkipped)
                        }
                    }
                    "ingestLatexProject" -> {
                        val inp = input.jsonObject
                        val exp = expected.jsonObject
                        val isArchive = inp["isArchive"]?.jsonPrimitive?.boolean
                        val files = inp.getValue("files").jsonObject.mapValues { (_, v) -> v.jsonPrimitive.content }
                        val probeText = inp.getValue("probeText").jsonPrimitive.content
                        val res = ingestLatexProject(IngestLatexProjectInput(files = files, isArchive = isArchive))
                        assertEquals(exp.getValue("ok").jsonPrimitive.boolean, res.ok)
                        val expansion = res.expansion!!
                        assertEquals(exp.getValue("mainFile").jsonPrimitive.content, expansion.mainFile)
                        assertEquals(exp.getValue("documentKind").jsonPrimitive.content, expansion.documentKind)
                        assertEquals(exp.getValue("editable").jsonPrimitive.boolean, expansion.editable)
                        assertEquals(
                            exp.getValue("includedFiles").jsonArray.map { it.jsonPrimitive.content },
                            expansion.includedFiles,
                        )
                        assertEquals(
                            exp.getValue("bibFilesUsed").jsonArray.map { it.jsonPrimitive.content },
                            res.bibFilesUsed,
                        )
                        assertEquals(
                            exp.getValue("resolvedKeys").jsonArray.map { it.jsonPrimitive.content },
                            res.bibRecords.map { it.key },
                        )
                        val globalIdx = expansion.expandedText.indexOf(probeText)
                        assertTrue(globalIdx >= 0)
                        val mapped = globalToFileLine(expansion.offsetMap, globalIdx)!!
                        val expProbe = exp.getValue("probeFileLine").jsonObject
                        assertEquals(expProbe.getValue("file").jsonPrimitive.content, mapped.file)
                        assertEquals(expProbe.getValue("line").jsonPrimitive.int, mapped.line)
                        assertEquals(expProbe.getValue("column").jsonPrimitive.int, mapped.column)
                        val back = fileLineToGlobal(expansion.offsetMap, mapped.file, mapped.line, mapped.column)
                        assertEquals(
                            exp.getValue("roundTripBackMatches").jsonPrimitive.boolean,
                            back.contains(globalIdx),
                        )
                    }
                    "expandLatexProjectLimits" -> {
                        val inp = input.jsonObject
                        val exp = expected.jsonObject
                        val depthLen = inp.getValue("depthChainLength").jsonPrimitive.int
                        val files = LinkedHashMap<String, String>(depthLen)
                        for (d in 0 until depthLen) {
                            val name = if (d == 0) "main.tex" else "f$d.tex"
                            val next = if (d + 1 < depthLen) "\\input{f${d + 1}}" else "Leaf"
                            files[name] = if (d == 0) "\\documentclass{article}\\begin{document}$next\\end{document}" else next
                        }
                        val depthRes = expandLatexProject(
                            ExpandLatexProjectInput(mainFile = "main.tex", files = files, isArchive = true),
                        )
                        assertEquals(exp.getValue("maxIncludedDepth").jsonPrimitive.int, depthRes.includedFiles.size)
                        assertEquals(exp.getValue("depthLimitCode").jsonPrimitive.content, depthRes.limitReached?.wireName)

                        val payload = "a".repeat(300_000)
                        val bigFiles = mapOf(
                            "main.tex" to "\\documentclass{article}\\begin{document}" +
                                "\\input{big}\\input{big}\\input{big}\\input{big}\\input{big}\\input{big}\\input{big}" +
                                "\\end{document}",
                            "big.tex" to payload,
                        )
                        val sizeRes = expandLatexProject(
                            ExpandLatexProjectInput(mainFile = "main.tex", files = bigFiles, isArchive = true),
                        )
                        assertEquals(
                            exp.getValue("expansionLimitCode").jsonPrimitive.content,
                            sizeRes.limitReached?.wireName,
                        )
                        assertTrue(sizeRes.expandedBytes <= 2L * 1024L * 1024L)
                        assertEquals(listOf("big.tex"), sizeRes.includedFiles)
                        assertTrue(sizeRes.unexpandedFiles.contains("big.tex"))
                        assertTrue(sizeRes.report.unresolvedInputs.contains("big.tex"))
                    }
                    "ingestMarkdownDocument" -> {
                        val inp = input.jsonObject
                        val exp = expected.jsonObject
                        val siblings = inp["siblingFiles"]?.jsonObject?.mapValues { (_, v) -> v.jsonPrimitive.content }
                        val res = ingestMarkdownDocument(
                            IngestMarkdownInput(
                                text = inp.getValue("text").jsonPrimitive.content,
                                siblingFiles = siblings,
                            ),
                        )
                        assertEquals(exp.getValue("documentKind").jsonPrimitive.content, res.documentKind)
                        assertEquals(exp.getValue("editable").jsonPrimitive.boolean, res.editable)
                        val expFm = exp.getValue("frontMatter").jsonObject
                        expFm["bibliography"]?.let {
                            assertEquals(it.jsonArray.map { x -> x.jsonPrimitive.content }, res.frontMatter.bibliography)
                        }
                        expFm["lang"]?.let {
                            assertEquals(it.jsonPrimitive.content, res.frontMatter.lang)
                        }
                        expFm["math"]?.let {
                            assertEquals(it.jsonPrimitive.boolean, res.frontMatter.math)
                        }
                        assertEquals(
                            exp.getValue("bibFilesUsed").jsonArray.map { it.jsonPrimitive.content },
                            res.bibFilesUsed,
                        )
                        assertEquals(
                            exp.getValue("bibRecordKeys").jsonArray.map { it.jsonPrimitive.content },
                            res.bibRecords.map { it.key },
                        )
                    }
                    "ingestDocxXml" -> {
                        val inp = input.jsonObject
                        val exp = expected.jsonObject
                        val res = ingestDocxXml(
                            IngestDocxXmlInput(
                                documentXml = inp.getValue("documentXml").jsonPrimitive.content,
                                footnotesXml = inp["footnotesXml"]?.jsonPrimitive?.contentOrNull,
                            ),
                        )
                        assertEquals(exp.getValue("documentKind").jsonPrimitive.content, res.documentKind)
                        assertEquals(exp.getValue("editable").jsonPrimitive.boolean, res.editable)
                        assertEquals(exp.getValue("markerCount").jsonPrimitive.int, res.docxMarkers.size)
                        assertEquals(
                            exp.getValue("markerSubstrings").jsonArray.map { it.jsonPrimitive.content },
                            res.docxMarkers.map { m -> res.markdownText.substring(m.start, m.end) },
                        )
                        assertEquals(
                            exp.getValue("bibRefIds").jsonArray.map { it.jsonPrimitive.content },
                            res.bibRecords.map { it.refId },
                        )
                        for (sub in exp.getValue("containsText").jsonArray.map { it.jsonPrimitive.content }) {
                            assertTrue(res.markdownText.contains(sub), "Missing '$sub' in '${res.markdownText}'")
                        }
                        for (sub in exp.getValue("excludesText").jsonArray.map { it.jsonPrimitive.content }) {
                            assertTrue(!res.markdownText.contains(sub), "Unexpected '$sub' in '${res.markdownText}'")
                        }
                        assertEquals(
                            exp.getValue("rawReferences").jsonArray.map { it.jsonPrimitive.content },
                            res.rawReferences,
                        )
                        assertEquals(
                            exp.getValue("footnoteParagraphs").jsonArray.map { it.jsonPrimitive.content },
                            res.footnoteStreams.firstOrNull()?.paragraphs,
                        )
                        assertEquals(exp.getValue("tablesParsed").jsonPrimitive.int, res.report.tablesParsed)
                    }
                    "scanPage1Doi" -> {
                        val actual = scanPage1Doi(input.jsonPrimitive.content)
                        val expStr = if (expected is JsonNull) null else expected.jsonPrimitive.content
                        assertEquals(expStr, actual)
                    }
                    else -> error("Unsupported ingest conformance op: $op")
                }
            }
        }
    }

    private fun assertBibResultMatches(
        expObj: JsonObject,
        actual: app.toulmin.core.ingest.BibParseResult,
    ) {
        expObj["skippedEntries"]?.let {
            assertEquals(it.jsonPrimitive.int, actual.skippedEntries)
        }
        val expRecs = expObj.getValue("records").jsonArray
        assertEquals(expRecs.size, actual.records.size)
        for (i in expRecs.indices) {
            val expectedRec = expRecs[i].jsonObject
            val rec = actual.records[i]
            expectedRec["key"]?.let { assertEquals(it.jsonPrimitive.content, rec.key) }
            expectedRec["refId"]?.let { assertEquals(it.jsonPrimitive.content, rec.refId) }
            expectedRec["doi"]?.let {
                if (it is JsonNull) assertNull(rec.doi) else assertEquals(it.jsonPrimitive.content, rec.doi)
            }
            expectedRec["title"]?.let { assertEquals(it.jsonPrimitive.content, rec.title) }
            expectedRec["venue"]?.let { assertEquals(it.jsonPrimitive.content, rec.venue) }
            expectedRec["firstAuthorFamily"]?.let { assertEquals(it.jsonPrimitive.content, rec.firstAuthorFamily) }
            expectedRec["corporateAuthor"]?.let { assertEquals(it.jsonPrimitive.content, rec.corporateAuthor) }
            expectedRec["shortauthor"]?.let { assertEquals(it.jsonPrimitive.content, rec.shortauthor) }
            expectedRec["year"]?.let { assertEquals(it.jsonPrimitive.content, rec.year) }
            expectedRec["orderIndex"]?.let { assertEquals(it.jsonPrimitive.int, rec.orderIndex) }
        }
    }
}
