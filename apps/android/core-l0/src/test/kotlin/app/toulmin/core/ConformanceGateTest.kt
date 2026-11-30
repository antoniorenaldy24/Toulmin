package app.toulmin.core

import app.toulmin.core.ConformanceTestHelper.boolOrNull
import app.toulmin.core.ConformanceTestHelper.doubleOrNull
import app.toulmin.core.ConformanceTestHelper.doubleVal
import app.toulmin.core.ConformanceTestHelper.intVal
import app.toulmin.core.ConformanceTestHelper.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.math.abs
import kotlin.math.round

internal fun loadTierBGoldenObject(fileName: String): JsonObject {
    val propDir = System.getProperty("toulmin.conformanceDir")
    val candidates = buildList {
        if (!propDir.isNullOrBlank()) add(Paths.get(propDir, fileName))
        var cur: java.nio.file.Path? = Paths.get("").toAbsolutePath().normalize()
        while (cur != null) {
            add(cur.resolve("conformance").resolve("l0").resolve(fileName))
            cur = cur.parent
        }
    }
    val found = candidates.firstOrNull { Files.isRegularFile(it) }
    if (found != null) {
        return Json.parseToJsonElement(Files.readString(found, Charsets.UTF_8)).jsonObject
    }
    val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("conformance/$fileName")
        ?: error("Unable to locate conformance/$fileName in $candidates")
    return stream.use { Json.parseToJsonElement(it.readBytes().decodeToString()).jsonObject }
}

class ConformanceGateTest {
    private fun makeValidTable(tierAHash: String): RoutingTable = RoutingTable(
        version = "r1",
        gate = BUNDLED_ROUTING_TABLE.gate.copy(),
        freeze = RoutingFreeze(
            tier_a_hash = tierAHash,
            tier_b_hash = "b".repeat(64),
            cf1_baseline_hash = "c".repeat(64),
            replay_report = "H4_DECISION.md",
        ),
        kappa_ok = true,
        profiles = linkedMapOf(
            "web_chrome_nano" to RoutingProfileEntry(
                path = Path.A,
                contradicts = RoutingSurfaceBox(RoutingSurface.HINT_THEN_CLOUD),
                supported = RoutingSurfaceBox(RoutingSurface.INFO_ONLY),
                nei = RoutingSurfaceBox(RoutingSurface.QUIET_ESCALATE),
                authority = linkedMapOf(
                    Task.B1 to Authority.AUTHORITATIVE,
                    Task.B2 to Authority.ADVISORY,
                    Task.B3 to Authority.AUTHORITATIVE,
                    Task.B5 to Authority.ADVISORY,
                    Task.O2 to Authority.ADVISORY,
                ),
                supportVerdicts = Authority.AUTHORITATIVE,
                calibratedVariant = CalibratedVariant(schemaId = "VerdictV1", reasoningCap = 40),
                calibration = RoutingCalibration(
                    p_hat = 0.8,
                    wilson_ci95 = listOf(0.584, 0.9193),
                    wilson_lb = 0.584,
                    stability = 0.8,
                    stability_ci95 = listOf(0.72, 0.88),
                    pp_pairs = 20,
                    tp_pairs = 16,
                    recall = 0.32,
                    fcr_s = 0.04,
                    fcr_n = 0.04,
                    prevalence_adjusted = RoutingPrevalenceMap(p08 = 0.4, p12 = 0.5, p18 = 0.6),
                    prevalence_adjusted_lb = RoutingPrevalenceMap(p08 = 0.25, p12 = 0.35, p18 = 0.45),
                    support = RoutingSupportMetrics(
                        p_hat_s = 0.92,
                        wilson_lb_s = 0.8116,
                        ps_pairs = 50,
                        ts_pairs = 46,
                        fsr_c = 0.02,
                        fsr_n = 0.02,
                    ),
                    per_call = RoutingPerCallMetrics(p_hat_call_c = 0.78, p_hat_call_s = 0.9),
                    n_pairs = 150,
                    runs_per_pair = 3,
                    samplingMode = "browser_default",
                    bm25_min_cov = 0.25,
                    measured_on = "PC Ryzen 7 7700X",
                    measured_at = "2026-11-27T00:00:00Z",
                    prompt_version = "p2.1",
                    reasoning_word_cap = 40,
                ),
                cf1 = linkedMapOf(
                    Task.B1 to RoutingCf1Entry(delta = 0.18, p = 0.01, p_holm = 0.04, power = 0.8),
                    Task.B2 to RoutingCf1Entry(delta = 0.05, p = 0.2, p_holm = 0.2, power = 0.3),
                    Task.B3 to RoutingCf1Entry(delta = 0.16, p = 0.02, p_holm = 0.06, power = 0.75),
                    Task.B5 to RoutingCf1Entry(
                        delta = 0.04,
                        p = 0.3,
                        p_holm = 0.3,
                        power = 0.2,
                        inconsistent_precision_l1 = 0.6,
                        inconsistent_precision_baseline = 0.7,
                    ),
                ),
                probe_expected = listOf(
                    ProbeLetter.S, ProbeLetter.S, ProbeLetter.S, ProbeLetter.S,
                    ProbeLetter.C, ProbeLetter.C, ProbeLetter.C,
                    ProbeLetter.N, ProbeLetter.N, ProbeLetter.N,
                ),
            ),
        ),
    )

    @Test
    fun `passes all Wilson interval and Path A gate golden cases in conformance l0 gate json`() {
        val vectors = loadTierBGoldenObject("gate.json")
        for (el in vectors["wilsonCases"]!!.jsonArray) {
            val c = el.jsonObject
            val id = c.str("id")
            val ci = wilson(c.intVal("k"), c.intVal("n"))
            if (c.boolOrNull("expectedNull") == true) {
                assertNull(ci, id)
            } else {
                assertNotNull(ci, id)
                val lbRounded = round(ci!!.first * 10_000.0) / 10_000.0
                val ubRounded = round(ci.second * 10_000.0) / 10_000.0
                assertEquals(c.doubleVal("expectedLb4"), lbRounded, 5e-5, "$id lb")
                assertEquals(c.doubleVal("expectedUb4"), ubRounded, 5e-5, "$id ub")
            }
        }

        for (el in vectors["pathAGateCases"]!!.jsonArray) {
            val g = el.jsonObject
            val id = g.str("id")
            val inp = g["input"]!!.jsonObject
            val exp = g["expected"]!!.jsonObject
            val res = evaluateGate(
                PathAGateInput(
                    p_hat = inp.doubleVal("p_hat"),
                    wilson_lb = inp.doubleVal("wilson_lb"),
                    stability = inp.doubleVal("stability"),
                    pp_pairs = inp.intVal("pp_pairs"),
                    tp_pairs = inp["tp_pairs"]?.let { if (it.toString() == "null") null else inp.intVal("tp_pairs") },
                ),
            )
            assertEquals(exp["pathA"]!!.jsonPrimitive.content.toBoolean(), res.pathA, "$id pathA")
            val expectedFailed = exp["failed"]!!.jsonArray.map { GateFailureCode.valueOf(it.jsonPrimitive.content) }
            assertEquals(expectedFailed, res.failed, "$id failed")
        }
    }

    @Test
    fun `passes all Support Gate golden cases in conformance l0 support_gate json`() {
        val vectors = loadTierBGoldenObject("support_gate.json")
        for (el in vectors["supportGateCases"]!!.jsonArray) {
            val c = el.jsonObject
            val id = c.str("id")
            val inp = c["input"]!!.jsonObject
            val exp = c["expected"]!!.jsonObject
            val res = evaluateSupportGate(
                SupportGateInput(
                    ps_pairs = inp.intVal("ps_pairs"),
                    ts_pairs = inp["ts_pairs"]?.let { if (it.toString() == "null") null else inp.intVal("ts_pairs") },
                    wilson_lb_s = inp.doubleOrNull("wilson_lb_s"),
                ),
            )
            assertEquals(exp["authoritative"]!!.jsonPrimitive.content.toBoolean(), res.authoritative, "$id authoritative")
            val expectedFailed = exp["failed"]!!.jsonArray.map { SupportGateFailureCode.valueOf(it.jsonPrimitive.content) }
            assertEquals(expectedFailed, res.failed, "$id failed")
        }
    }

    @Test
    fun `passes all Holm-Bonferroni and task authority golden cases in conformance l0 holm json`() {
        val vectors = loadTierBGoldenObject("holm.json")
        for (el in vectors["holmCases"]!!.jsonArray) {
            val h = el.jsonObject
            val id = h.str("id")
            val entries = h["entries"]!!.jsonArray.map { row ->
                val obj = row.jsonObject
                HolmInputEntry(task = Task.valueOf(obj.str("task")), p = obj.doubleVal("p"))
            }
            val expected = h["expected"]!!.jsonArray.map { it.jsonObject }
            val out = computeHolmAdjusted(entries)
            assertEquals(expected.map { Task.valueOf(it.str("task")) }, out.map { it.task }, id)
            for (i in out.indices) {
                assertEquals(expected[i].intVal("rank"), out[i].rank, "$id[$i].rank")
                assertTrue(abs(expected[i].doubleVal("p_holm") - out[i].p_holm) < 1e-6, "$id[$i].p_holm")
            }
        }

        for (el in vectors["authorityCases"]!!.jsonArray) {
            val a = el.jsonObject
            val id = a.str("id")
            val cfMapObj = a["cf1"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonObject
            val cf1 = cfMapObj?.entries?.associate { (k, v) ->
                val eObj = v.jsonObject
                Task.valueOf(k) to RoutingCf1Entry(
                    delta = eObj.doubleVal("delta"),
                    p = eObj.doubleVal("p"),
                    p_holm = eObj.doubleVal("p_holm"),
                    power = eObj.doubleVal("power"),
                    inconsistent_precision_l1 = eObj.doubleOrNull("inconsistent_precision_l1"),
                    inconsistent_precision_baseline = eObj.doubleOrNull("inconsistent_precision_baseline"),
                )
            }
            val task = Task.valueOf(a.str("task"))
            val expected = when (a.str("expected")) {
                "authoritative" -> Authority.AUTHORITATIVE
                else -> Authority.ADVISORY
            }
            assertEquals(expected, checkAuthority(cf1, task), id)
        }
    }

    @Test
    fun `enforces AC-L3-01 AC-L3-02 AC-L3-09 and AC-L3-10 client policy projection rules`() {
        val tierAHash = "a".repeat(64)

        val bundledRes = resolvePolicyFromRoutingTable(
            BUNDLED_ROUTING_TABLE,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertTrue(bundledRes.accepted)
        assertEquals(Path.B, bundledRes.policy.profiles["web_chrome_nano"]!!.path)
        assertEquals(Authority.ADVISORY, bundledRes.policy.profiles["web_chrome_nano"]!!.supportVerdicts)

        val okTable = makeValidTable(tierAHash)
        val okRes = resolvePolicyFromRoutingTable(
            okTable,
            ResolvePolicyOptions(
                deviceProfile = "web_chrome_nano",
                embeddedTierAHash = tierAHash,
                expectedReasoningWordCap = 40,
            ),
        )
        assertTrue(okRes.accepted)
        assertTrue(okRes.issues.isEmpty())
        assertEquals(Path.A, okRes.policy.profiles["web_chrome_nano"]!!.path)
        assertEquals(Authority.AUTHORITATIVE, okRes.policy.profiles["web_chrome_nano"]!!.authority[Task.B3])
        assertEquals(Authority.AUTHORITATIVE, okRes.policy.profiles["web_chrome_nano"]!!.supportVerdicts)

        // JSON string entry point parity + bundled fallback check
        val jsonOkRes = resolvePolicyFromRoutingTableJson(
            LEDGER_JSON.encodeToString(okTable),
            ResolvePolicyOptions(
                deviceProfile = "web_chrome_nano",
                embeddedTierAHash = tierAHash,
                expectedReasoningWordCap = 40,
            ),
        )
        assertTrue(jsonOkRes.accepted)
        assertEquals(Path.A, jsonOkRes.policy.profiles["web_chrome_nano"]!!.path)

        val badJsonRes = resolvePolicyFromRoutingTableJson(
            "{not-valid-json",
            ResolvePolicyOptions(deviceProfile = "android_aicore_preview", embeddedTierAHash = tierAHash),
        )
        assertFalse(badJsonRes.accepted)
        assertEquals("bundled", badJsonRes.effectiveTable.version)
        assertEquals(Path.B, badJsonRes.policy.profiles["android_aicore_preview"]!!.path)

        val badStab = okTable.copy(
            profiles = okTable.profiles.toMutableMap().apply {
                val p = getValue("web_chrome_nano")
                put("web_chrome_nano", p.copy(calibration = p.calibration!!.copy(stability = 0.55)))
            },
        )
        val badStabRes = resolvePolicyFromRoutingTable(
            badStab,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertEquals(Path.B, badStabRes.policy.profiles["web_chrome_nano"]!!.path)
        assertTrue(badStabRes.issues.any { it.code == PolicyValidationIssueCode.ROUTING_GATE_MISMATCH })

        val badFreeze = okTable.copy(freeze = okTable.freeze!!.copy(tier_a_hash = "f".repeat(64)))
        val badFreezeRes = resolvePolicyFromRoutingTable(
            badFreeze,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertFalse(badFreezeRes.accepted)
        assertEquals("bundled", badFreezeRes.effectiveTable.version)
        assertTrue(badFreezeRes.issues.any { it.code == PolicyValidationIssueCode.FREEZE_MISMATCH })
        assertEquals(Path.B, badFreezeRes.policy.profiles["web_chrome_nano"]!!.path)
        assertNull(badFreezeRes.policy.profiles["unknown_profile"])
        assertEquals(Path.B, CONSERVATIVE_PROFILE.path)

        val badAuth = okTable.copy(
            profiles = okTable.profiles.toMutableMap().apply {
                val p = getValue("web_chrome_nano")
                val cf1 = p.cf1!!.toMutableMap().apply {
                    put(Task.B3, RoutingCf1Entry(delta = 0.12, p = 0.04, p_holm = 0.20, power = 0.7))
                }
                put("web_chrome_nano", p.copy(cf1 = cf1))
            },
        )
        val badAuthRes = resolvePolicyFromRoutingTable(
            badAuth,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertEquals(Authority.ADVISORY, badAuthRes.policy.profiles["web_chrome_nano"]!!.authority[Task.B3])
        assertTrue(badAuthRes.issues.any { it.code == PolicyValidationIssueCode.AUTHORITY_MISMATCH && it.task == Task.B3 })

        val capMismatchRes = resolvePolicyFromRoutingTable(
            okTable,
            ResolvePolicyOptions(
                deviceProfile = "web_chrome_nano",
                embeddedTierAHash = tierAHash,
                expectedReasoningWordCap = 30,
            ),
        )
        assertEquals(Path.B, capMismatchRes.policy.profiles["web_chrome_nano"]!!.path)
        assertEquals(Authority.ADVISORY, capMismatchRes.policy.profiles["web_chrome_nano"]!!.authority[Task.B3])
        assertEquals(Authority.ADVISORY, capMismatchRes.policy.profiles["web_chrome_nano"]!!.supportVerdicts)
        assertTrue(capMismatchRes.issues.any { it.code == PolicyValidationIssueCode.UNCALIBRATED_VARIANT })

        assertEquals(
            RoutingSurface.CLOUD_ONLY_WITH_CONSENT,
            okRes.effectiveTable.profiles["no_local_model"]?.contradicts?.surface,
        )
        assertEquals(Path.B, okRes.policy.profiles["no_local_model"]?.path)

        val tamperedGate = okTable.copy(
            gate = RoutingGateConfig(
                precision_min = 0.4,
                wilson_lb_min = 0.2,
                stability_min = 0.3,
                pp_pairs_min = 5,
                support_wilson_lb_min = 0.4,
                ps_pairs_min = 5,
            ),
            profiles = okTable.profiles.toMutableMap().apply {
                val p = getValue("web_chrome_nano")
                put(
                    "web_chrome_nano",
                    p.copy(
                        calibration = p.calibration!!.copy(
                            p_hat = 0.5,
                            pp_pairs = 10,
                            tp_pairs = 5,
                            stability = 0.5,
                            support = p.calibration.support.copy(
                                p_hat_s = 0.9,
                                wilson_lb_s = 0.5958,
                                ps_pairs = 10,
                                ts_pairs = 9,
                            ),
                        ),
                    ),
                )
            },
        )
        val tamperedGateRes = resolvePolicyFromRoutingTable(
            tamperedGate,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertEquals(Path.B, tamperedGateRes.policy.profiles["web_chrome_nano"]!!.path)
        assertEquals(Authority.ADVISORY, tamperedGateRes.policy.profiles["web_chrome_nano"]!!.supportVerdicts)
        assertTrue(tamperedGateRes.issues.any { it.code == PolicyValidationIssueCode.ROUTING_GATE_MISMATCH })

        val spoofedBundled = okTable.copy(version = "bundled", freeze = null)
        val spoofedBundledRes = resolvePolicyFromRoutingTable(
            spoofedBundled,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertFalse(spoofedBundledRes.accepted)
        assertTrue(spoofedBundledRes.issues.any { it.code == PolicyValidationIssueCode.FREEZE_MISMATCH })
        assertEquals(Path.B, spoofedBundledRes.policy.profiles["web_chrome_nano"]!!.path)

        val flatVariantTable = okTable.copy(
            profiles = okTable.profiles.toMutableMap().apply {
                val p = getValue("web_chrome_nano")
                put(
                    "web_chrome_nano",
                    p.copy(calibratedVariant = CalibratedVariant(schemaId = "VerdictFlatV1", reasoningCap = 40)),
                )
            },
        )
        val flatVariantRes = resolvePolicyFromRoutingTable(
            flatVariantTable,
            ResolvePolicyOptions(deviceProfile = "web_chrome_nano", embeddedTierAHash = tierAHash),
        )
        assertEquals(Path.B, flatVariantRes.policy.profiles["web_chrome_nano"]!!.path)
        assertEquals(Authority.ADVISORY, flatVariantRes.policy.profiles["web_chrome_nano"]!!.supportVerdicts)
        assertTrue(flatVariantRes.issues.any { it.code == PolicyValidationIssueCode.UNCALIBRATED_VARIANT })
    }
}
