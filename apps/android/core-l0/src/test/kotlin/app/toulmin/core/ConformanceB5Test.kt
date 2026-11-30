package app.toulmin.core

import app.toulmin.core.ConformanceTestHelper.asStringList
import app.toulmin.core.ConformanceTestHelper.bool
import app.toulmin.core.ConformanceTestHelper.doubleOrNull
import app.toulmin.core.ConformanceTestHelper.intVal
import app.toulmin.core.ConformanceTestHelper.str
import app.toulmin.core.ConformanceTestHelper.strOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

class ConformanceB5Test {
    private fun parseTuple(obj: JsonObject): B5Tuple {
        val spanObj = obj["span"]?.takeIf { it !is JsonNull }?.jsonObject
        return B5Tuple(
            tupleId = obj.strOrNull("tupleId") ?: "t-anon",
            docId = obj.strOrNull("docId") ?: "doc-anon",
            claimId = obj.strOrNull("claimId"),
            sentenceHash = obj.strOrNull("sentenceHash") ?: "sh-anon",
            occurrence = obj["occurrence"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toInt() ?: 0,
            valueRaw = obj.str("valueRaw"),
            unitRaw = obj.strOrNull("unitRaw") ?: "",
            metricClass = obj.strOrNull("metricClass")?.let { MetricClass.fromWireName(it) } ?: MetricClass.OTHER,
            pComparator = obj.strOrNull("pComparator")?.let { PComparator.fromWireName(it) },
            valueNorm = obj.doubleOrNull("valueNorm"),
            valueLo = obj.doubleOrNull("valueLo"),
            valueHi = obj.doubleOrNull("valueHi"),
            sigDigits = obj["sigDigits"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toInt() ?: 0,
            unitCanon = obj.strOrNull("unitCanon") ?: "",
            keyLemmas = obj["keyLemmas"]?.takeIf { it !is JsonNull }?.asStringList() ?: emptyList(),
            section = obj.strOrNull("section") ?: "unlabeled",
            source = obj.strOrNull("source")?.let { TupleSource.fromWireName(it) } ?: TupleSource.MANUSCRIPT,
            span = if (spanObj != null) TextRange(spanObj.intVal("start"), spanObj.intVal("end")) else TextRange(0, 0),
            windowText = obj.strOrNull("windowText") ?: "",
        )
    }

    private fun parseBatch(obj: JsonObject): B5MutationBatch = B5MutationBatch(
        upsert = obj["upsert"]?.takeIf { it !is JsonNull }?.jsonArray?.map { parseTuple(it.jsonObject) },
        remove = obj["remove"]?.takeIf { it !is JsonNull }?.asStringList(),
    )

    private fun snapshotKeptTuples(index: B5Index): List<List<String>> {
        val deduped = LinkedHashMap<String, List<String>>()
        for (list in index.keptByTuple.values) {
            for (p in list) {
                if (p.pairKey !in deduped) {
                    deduped[p.pairKey] = listOf(p.tupleA, p.tupleB)
                }
            }
        }
        return deduped.values.sortedWith { a, b ->
            val cmp = compareCodeUnits(a[0], b[0])
            if (cmp != 0) cmp else compareCodeUnits(a[1], b[1])
        }
    }

    @TestFactory
    fun `conformance l0 b5pairing json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("b5pairing.json")
        val tests = mutableListOf<DynamicTest>()

        for (el in vectors["consistentCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("consistent symmetric: $id") {
                    val a = parseTuple(tc["a"]!!.jsonObject)
                    val b = parseTuple(tc["b"]!!.jsonObject)
                    val expected = tc.bool("expectedConsistent")
                    assertEquals(expected, consistentValues(a, b), id)
                    assertEquals(expected, consistentValues(b, a), "$id reversed")
                },
            )
        }

        for (el in vectors["eligibilityCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("eligibility symmetric: $id") {
                    val a = parseTuple(tc["a"]!!.jsonObject)
                    val b = parseTuple(tc["b"]!!.jsonObject)
                    val expected = tc.bool("expectedEligible")
                    assertEquals(expected, isCandidatePairEligible(a, b), id)
                    assertEquals(expected, isCandidatePairEligible(b, a), "$id reversed")
                },
            )
        }

        for (el in vectors["indexPipelineCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("index pipeline: $id") {
                    val tuples = tc["tuples"]!!.jsonArray.map { parseTuple(it.jsonObject) }
                    val res = applyB5IncrementalUpdate(createB5Index(), B5MutationBatch(upsert = tuples))
                    val mainKept = res.index.keptByTuple["t-main"] ?: emptyList()
                    val partners = mainKept.map { p -> if (p.tupleA == "t-main") p.tupleB else p.tupleA }
                    assertEquals(tc["expectedTop3PartnersForMain"]!!.asStringList(), partners, id)
                    assertTrue(partners.size <= 3, id)
                },
            )
        }

        return tests
    }

    @Test
    fun `queries candidates strictly from key-lemma index splits jobs by metric class and deletes orphan b5_checks`() {
        val t1 = B5Tuple(
            tupleId = "t-orphan-a",
            docId = "doc-ops",
            claimId = "c1",
            sentenceHash = "s1",
            occurrence = 0,
            section = "methods",
            metricClass = MetricClass.SAMPLE_SIZE,
            keyLemmas = listOf("adult", "cohort"),
            valueRaw = "48",
            valueNorm = 48.0,
            valueLo = null,
            valueHi = null,
            sigDigits = 2,
            pComparator = null,
            unitRaw = "",
            unitCanon = "count",
            source = TupleSource.MANUSCRIPT,
            span = TextRange(0, 2),
            windowText = "48 adults.",
        )
        val t2 = t1.copy(
            tupleId = "t-orphan-b",
            claimId = "c2",
            sentenceHash = "s2",
            valueRaw = "48.0",
            windowText = "48.0 adults.",
        )
        val tPct = t1.copy(
            tupleId = "t-pct-other",
            claimId = "c3",
            sentenceHash = "s3",
            metricClass = MetricClass.PERCENTAGE,
            valueRaw = "25",
            valueNorm = 25.0,
            unitRaw = "%",
            unitCanon = "%",
        )

        val step1 = applyB5IncrementalUpdate(createB5Index(), B5MutationBatch(upsert = listOf(t1, t2, tPct)))
        assertEquals(listOf(MetricClass.PERCENTAGE, MetricClass.SAMPLE_SIZE), step1.jobs.map { it.metricClass })
        val pk = pairKeyOf(t1.tupleId, t2.tupleId).pairKey
        assertEquals(B5CheckVerdict.DETERMINISTIC_CONSISTENT, step1.index.checks[pk]?.verdict)
        assertEquals(listOf("t-orphan-b"), queryLemmaCandidates(step1.index, t1))

        val rogueTuple = t1.copy(tupleId = "t-unindexed", sentenceHash = "s4", valueRaw = "99", valueNorm = 99.0)
        val modifiedTuples = step1.index.tuples.toMutableMap().apply { put(rogueTuple.tupleId, rogueTuple) }
        assertFalse("t-unindexed" in queryLemmaCandidates(step1.index.copy(tuples = modifiedTuples), t1))

        val step2 = applyB5IncrementalUpdate(step1.index, B5MutationBatch(remove = listOf(t2.tupleId)))
        assertEquals(listOf(pk), step2.deletedOrphanPairKeys)
        assertFalse(pk in step2.index.checks)
    }

    @TestFactory
    fun `conformance l0 b5_baseline json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("b5_baseline.json")
        val tests = mutableListOf<DynamicTest>()

        for (el in vectors["baselineCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("baseline: $id") {
                    val a = parseTuple(tc["a"]!!.jsonObject)
                    val b = parseTuple(tc["b"]!!.jsonObject)
                    val expected = B5Verdict.valueOf(tc.str("expected"))
                    assertEquals(expected, classifyB5Baseline(a, b), id)
                    assertEquals(expected, classifyB5Baseline(b, a), "$id reversed")
                },
            )
        }

        for (el in vectors["l1CheckCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("L1 check: $id") {
                    val decObj = tc["decoded"]!!.jsonObject
                    val decoded = B5CheckV1(
                        s1_what = decObj.strOrNull("s1_what") ?: decObj.strOrNull("s1_quantity_label") ?: "",
                        s2_same_population = decObj.bool("s2_same_population"),
                        s3_verdict = B5Verdict.valueOf(decObj.str("s3_verdict")),
                    )
                    assertEquals(B5Verdict.valueOf(tc.str("expectedVerdict")), checkL1B5Output(decoded), id)
                },
            )
        }

        return tests
    }

    @TestFactory
    fun `conformance l0 b5_incremental json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("b5_incremental.json")
        val tests = mutableListOf<DynamicTest>()

        for (el in vectors["sequences"]!!.jsonArray) {
            val seq = el.jsonObject
            val id = seq.str("id")
            tests.add(
                DynamicTest.dynamicTest("incremental equivalence: $id") {
                    var stateFwd = createB5Index()
                    for (batchEl in seq["stepsFwd"]!!.jsonArray) {
                        val res = applyB5IncrementalUpdate(stateFwd, parseBatch(batchEl.jsonObject))
                        stateFwd = res.index
                        val full = recomputeB5Full(stateFwd.tuples.values.toList())
                        assertEquals(
                            full.keptPairs.map { listOf(it.tupleA, it.tupleB) },
                            res.keptPairs.map { listOf(it.tupleA, it.tupleB) },
                            id,
                        )
                    }

                    var stateAlt = createB5Index()
                    for (batchEl in seq["stepsAlt"]!!.jsonArray) {
                        val res = applyB5IncrementalUpdate(stateAlt, parseBatch(batchEl.jsonObject))
                        stateAlt = res.index
                        val fullAlt = recomputeB5Full(stateAlt.tuples.values.toList())
                        assertEquals(
                            fullAlt.keptPairs.map { listOf(it.tupleA, it.tupleB) },
                            res.keptPairs.map { listOf(it.tupleA, it.tupleB) },
                            id,
                        )
                    }

                    val expectedFinal = seq["expectedFinalKeptPairTuples"]!!.jsonArray.map { it.asStringList() }
                    assertEquals(expectedFinal, snapshotKeptTuples(stateFwd), id)
                    assertEquals(expectedFinal, snapshotKeptTuples(stateAlt), id)
                    assertEquals(
                        stateFwd.checks.entries.sortedWith { a, b -> compareCodeUnits(a.key, b.key) }.map { it.key to it.value },
                        stateAlt.checks.entries.sortedWith { a, b -> compareCodeUnits(a.key, b.key) }.map { it.key to it.value },
                        id,
                    )
                },
            )
        }

        tests.add(
            DynamicTest.dynamicTest("evicts an older pair from its partner top-3 on insert and restores it on delete") {
                val ev = vectors["evictionCase"]!!.jsonObject
                val init = applyB5IncrementalUpdate(
                    createB5Index(),
                    B5MutationBatch(upsert = ev["initialTuples"]!!.jsonArray.map { parseTuple(it.jsonObject) }),
                )
                val evictedPair = ev["evictedPairTuples"]!!.asStringList()
                val initPairs = init.keptPairs.map { listOf(it.tupleA, it.tupleB) }
                assertTrue(evictedPair in initPairs)

                val evictingTuple = parseTuple(ev["evictingTuple"]!!.jsonObject)
                val afterInsert = applyB5IncrementalUpdate(init.index, B5MutationBatch(upsert = listOf(evictingTuple)))
                val insertPairs = afterInsert.keptPairs.map { listOf(it.tupleA, it.tupleB) }
                assertFalse(evictedPair in insertPairs)
                val fullAfterInsert = recomputeB5Full(afterInsert.index.tuples.values.toList())
                assertEquals(fullAfterInsert.keptPairs.map { listOf(it.tupleA, it.tupleB) }, insertPairs)

                val afterDelete = applyB5IncrementalUpdate(
                    afterInsert.index,
                    B5MutationBatch(remove = listOf(evictingTuple.tupleId)),
                )
                val deletePairs = afterDelete.keptPairs.map { listOf(it.tupleA, it.tupleB) }
                assertTrue(evictedPair in deletePairs)
                val fullAfterDelete = recomputeB5Full(afterDelete.index.tuples.values.toList())
                assertEquals(fullAfterDelete.keptPairs.map { listOf(it.tupleA, it.tupleB) }, deletePairs)
            },
        )

        return tests
    }
}
