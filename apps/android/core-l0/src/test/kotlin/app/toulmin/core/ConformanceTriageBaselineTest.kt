package app.toulmin.core

import app.toulmin.core.ConformanceTestHelper.bool
import app.toulmin.core.ConformanceTestHelper.intVal
import app.toulmin.core.ConformanceTestHelper.str
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

class ConformanceTriageBaselineTest {
    @TestFactory
    fun `conformance l0 triage_baseline json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("triage_baseline.json")
        return vectors["cases"]!!.jsonArray.map { el ->
            val tc = el.jsonObject
            val id = tc.str("id")
            DynamicTest.dynamicTest("triage: $id") {
                val inp = tc["input"]!!.jsonObject
                val exp = tc["expected"]!!.jsonObject
                val citSpans = inp["citationSpans"]?.takeIf { it !is JsonNull }?.jsonArray?.map { r ->
                    val ro = r.jsonObject
                    TextRange(ro.intVal("start"), ro.intVal("end"))
                }
                val clauseWordRange = inp["clauseWordRange"]?.takeIf { it !is JsonNull }?.jsonObject?.let { ro ->
                    TextRange(ro.intVal("start"), ro.intVal("end"))
                }
                val actual = baselineTriage(
                    BaselineTriageInput(
                        clauseText = inp.str("clauseText"),
                        section = inp.str("section"),
                        hasResolvedCitation = inp.bool("hasResolvedCitation"),
                        citationSpans = citSpans,
                        clauseWordRange = clauseWordRange,
                    ),
                )
                assertEquals(ClaimType.valueOf(exp.str("claimType")), actual.claimType, id)
                assertEquals(Worth.valueOf(exp.str("worth")), actual.worth, id)
                assertEquals(exp.bool("uncited"), actual.uncited, id)
                assertEquals(1, actual.atoms.size, id)
                assertEquals(ClaimType.valueOf(exp.str("claimType")), actual.atoms[0].claimType, id)
            }
        }
    }
}
