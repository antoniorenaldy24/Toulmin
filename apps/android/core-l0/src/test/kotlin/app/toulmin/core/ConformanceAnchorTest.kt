package app.toulmin.core

import app.toulmin.core.ConformanceTestHelper.bool
import app.toulmin.core.ConformanceTestHelper.intVal
import app.toulmin.core.ConformanceTestHelper.str
import app.toulmin.core.ConformanceTestHelper.strOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

class ConformanceAnchorTest {
    private fun parseEvidence(arr: JsonArray): List<AnchorEvidenceUnit> =
        arr.mapIndexed { idx, el ->
            when (el) {
                is JsonPrimitive -> AnchorEvidenceUnit.fromString(el.content, idx)
                is JsonObject -> {
                    val mapArr = el["map"]?.takeIf { it !is JsonNull }?.jsonArray
                    val mapInts = mapArr?.let { m -> IntArray(m.size) { m[it].jsonPrimitive.int } }
                    AnchorEvidenceUnit(
                        text = el.str("text"),
                        rawText = el.strOrNull("rawText"),
                        map = mapInts,
                        refId = el.strOrNull("refId"),
                        sourceKind = el.strOrNull("sourceKind")?.let { EvidenceSourceKind.fromWireName(it) },
                        chunkId = el.strOrNull("chunkId"),
                    )
                }
                else -> error("Unexpected evidence element: $el")
            }
        }

    private fun parseVariant(obj: JsonObject?): ReasoningCapVariant? {
        if (obj == null) return null
        return ReasoningCapVariant(
            schemaId = obj.str("schemaId"),
            reasoningCap = obj.intVal("reasoningCap"),
        )
    }

    @TestFactory
    fun `conformance l0 anchor json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("anchor.json")
        val tests = mutableListOf<DynamicTest>()

        for (el in vectors["localCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("local: $id") {
                    val outObj = tc["out"]!!.jsonObject
                    val out = Stage2ValidatorInput(
                        s01_evidence_span = outObj.str("s01_evidence_span"),
                        s02_evidence_idx = outObj.intVal("s02_evidence_idx"),
                        s03_micro_reasoning = outObj.str("s03_micro_reasoning"),
                        s04_verdict = Stage2RawVerdict.valueOf(outObj.str("s04_verdict")),
                    )
                    val evidence = parseEvidence(tc["evidence"]!!.jsonArray)
                    val calVar = parseVariant(tc["calibratedVariant"]?.takeIf { it !is JsonNull }?.jsonObject)
                    val actVar = parseVariant(tc["actualVariant"]?.takeIf { it !is JsonNull }?.jsonObject)

                    val actual = validateLocalVerdict(
                        out = out,
                        evidence = evidence,
                        claim = tc.str("claim"),
                        options = ValidateLocalOptions(
                            calibratedVariant = calVar,
                            actualVariant = actVar,
                        ),
                    )
                    val exp = tc["expected"]!!.jsonObject
                    assertEquals(Stage2RawVerdict.valueOf(exp.str("verdict")), actual.verdict, id)
                    assertEquals(exp.strOrNull("failReason")?.let { AnchorFailReason.valueOf(it) }, actual.failReason, id)
                    assertEquals(exp.bool("noDifferenceNote"), actual.noDifferenceNote, id)
                    assertEquals(exp.bool("hasAnchor"), actual.anchor != null, id)

                    exp["snappedRange"]?.takeIf { it !is JsonNull }?.jsonObject?.let { sr ->
                        assertEquals(TextRange(sr.intVal("start"), sr.intVal("end")), actual.anchor?.snapped, id)
                    }
                    exp.strOrNull("snappedSnippet")?.let { snip ->
                        assertEquals(snip, actual.anchor?.snippet, id)
                    }
                },
            )
        }

        for (el in vectors["l2Cases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("l2: $id") {
                    val l2Obj = tc["l2Out"]!!.jsonObject
                    val l2Out = L2VerdictInput(
                        s1_source_identified = L2SourceIdentified.valueOf(l2Obj.str("s1_source_identified")),
                        s2_quote = l2Obj.str("s2_quote"),
                        s3_quote_origin = L2QuoteOrigin.valueOf(l2Obj.str("s3_quote_origin")),
                        s4_reasoning = l2Obj.str("s4_reasoning"),
                        s5_verdict = CloudVerdict.valueOf(l2Obj.str("s5_verdict")),
                    )
                    val evidence = parseEvidence(tc["evidence"]!!.jsonArray)
                    val actual = validateL2Verdict(l2Out, evidence, tc.str("claim"))
                    val exp = tc["expected"]!!.jsonObject

                    assertEquals(CloudVerdict.valueOf(exp.str("verdict")), actual.verdict, id)
                    assertEquals(exp.strOrNull("failReason")?.let { AnchorFailReason.valueOf(it) }, actual.failReason, id)
                    assertEquals(exp.bool("noDifferenceNote"), actual.noDifferenceNote, id)
                    val hasQuote = exp.bool("hasQuote")
                    assertEquals(hasQuote, actual.quote != null, id)
                    assertEquals(hasQuote, actual.quoteAnchor != null, id)
                    if (hasQuote) {
                        assertEquals(actual.quoteAnchor?.snippet, actual.quote, id)
                    }
                    exp["evidenceIdx"]?.takeIf { it !is JsonNull }?.let { idxEl ->
                        assertEquals(idxEl.jsonPrimitive.int, actual.quoteAnchor?.evidenceIdx, id)
                    }
                    exp.strOrNull("quote")?.let { expectedQuote ->
                        assertEquals(expectedQuote, actual.quote, id)
                    }
                },
            )
        }

        return tests
    }
}
