package app.toulmin.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val WILSON_Z_95 = 1.959964
const val GATE_GRID_SCALE = 1_000_000_000.0
const val CF1_DELTA_MIN = 0.10
const val CF1_HOLM_ALPHA = 0.10

val TASK_TIE_ORDER: List<Task> = listOf(Task.B1, Task.B2, Task.B3, Task.B5, Task.O2)
val PATH_A_ALLOWED_PROFILES: Set<String> = hashSetOf("web_chrome_nano", "android_aicore_stable")

val PROFILE_CF1_FAMILIES: Map<String, List<Task>> = mapOf(
    "web_chrome_nano" to listOf(Task.B1, Task.B2, Task.B3, Task.B5),
    "android_aicore_stable" to listOf(Task.B1, Task.B2, Task.B3, Task.B5, Task.O2),
)

enum class RoutingSurface { HINT_THEN_CLOUD, QUIET_ESCALATE, INFO_ONLY, CLOUD_ONLY_WITH_CONSENT }
enum class ProbeLetter { S, C, N }
enum class GateFailureCode { P_HAT, WILSON_LB, STABILITY, PP_PAIRS }
enum class SupportGateFailureCode { WILSON_LB_S, PS_PAIRS }
enum class PolicyValidationIssueCode {
    INVALID_ROUTING_TABLE,
    FREEZE_MISMATCH,
    ROUTING_GATE_MISMATCH,
    AUTHORITY_MISMATCH,
    UNCALIBRATED_VARIANT,
}

@Serializable data class RoutingGateConfig(
    val precision_min: Double = 0.70,
    val wilson_lb_min: Double = 0.50,
    val stability_min: Double = 0.60,
    val pp_pairs_min: Int = 15,
    val support_wilson_lb_min: Double = 0.80,
    val ps_pairs_min: Int = 16,
)

@Serializable data class RoutingFreeze(
    val tier_a_hash: String,
    val tier_b_hash: String,
    val cf1_baseline_hash: String,
    val replay_report: String,
)

@Serializable data class RoutingSupportMetrics(
    val p_hat_s: Double,
    val wilson_lb_s: Double,
    val ps_pairs: Int,
    val ts_pairs: Int,
    val fsr_c: Double,
    val fsr_n: Double,
)

@Serializable data class RoutingPerCallMetrics(
    val p_hat_call_c: Double,
    val p_hat_call_s: Double,
)

@Serializable data class RoutingPrevalenceMap(
    @SerialName("0.08") val p08: Double,
    @SerialName("0.12") val p12: Double,
    @SerialName("0.18") val p18: Double,
)

@Serializable data class RoutingCalibration(
    val p_hat: Double,
    val wilson_ci95: List<Double>,
    val wilson_lb: Double,
    val stability: Double,
    val stability_ci95: List<Double>,
    val pp_pairs: Int,
    val tp_pairs: Int,
    val recall: Double,
    val fcr_s: Double,
    val fcr_n: Double,
    val prevalence_adjusted: RoutingPrevalenceMap,
    val prevalence_adjusted_lb: RoutingPrevalenceMap,
    val support: RoutingSupportMetrics,
    val per_call: RoutingPerCallMetrics,
    val n_pairs: Int,
    val runs_per_pair: Int,
    val samplingMode: String,
    val bm25_min_cov: Double,
    val measured_on: String,
    val measured_at: String,
    val prompt_version: String,
    val reasoning_word_cap: Int,
)

@Serializable data class RoutingCf1Entry(
    val delta: Double,
    val p: Double,
    val p_holm: Double,
    val power: Double,
    val inconsistent_precision_l1: Double? = null,
    val inconsistent_precision_baseline: Double? = null,
)

@Serializable data class RoutingSurfaceBox(val surface: RoutingSurface)

@Serializable data class RoutingProfileEntry(
    val path: Path,
    val contradicts: RoutingSurfaceBox,
    val supported: RoutingSurfaceBox,
    val nei: RoutingSurfaceBox,
    val authority: Map<Task, Authority>,
    val supportVerdicts: Authority,
    val calibratedVariant: CalibratedVariant?,
    val calibration: RoutingCalibration?,
    val cf1: Map<Task, RoutingCf1Entry>?,
    val probe_expected: List<ProbeLetter>?,
)

@Serializable data class RoutingTable(
    val version: String,
    val gate: RoutingGateConfig,
    val freeze: RoutingFreeze?,
    val kappa_ok: Boolean? = null,
    val profiles: Map<String, RoutingProfileEntry>,
)

data class GateEvaluationResult(val pathA: Boolean, val failed: List<GateFailureCode>)
data class SupportGateEvaluationResult(val authoritative: Boolean, val failed: List<SupportGateFailureCode>)
data class PathAGateInput(
    val p_hat: Double,
    val wilson_lb: Double,
    val stability: Double,
    val pp_pairs: Int,
    val tp_pairs: Int? = null,
)
data class SupportGateInput(
    val ps_pairs: Int,
    val ts_pairs: Int? = null,
    val wilson_lb_s: Double? = null,
)
data class HolmInputEntry(val task: Task, val p: Double)
data class HolmAdjustedEntry(val task: Task, val p: Double, val p_holm: Double, val rank: Int)
data class PolicyValidationIssue(
    val code: PolicyValidationIssueCode,
    val profileId: String? = null,
    val task: Task? = null,
)
data class ResolvePolicyOptions(
    val deviceProfile: String,
    val embeddedTierAHash: String?,
    val expectedReasoningWordCap: Int = 40,
    val expectedSchemaId: String? = null,
    val b4CountsAsReview: Boolean = true,
)
data class ResolvedRoutingPolicy(
    val accepted: Boolean,
    val effectiveTable: RoutingTable,
    val policy: PolicySnapshot,
    val issues: List<PolicyValidationIssue>,
)

val DEFAULT_GATE_THRESHOLDS: RoutingGateConfig = RoutingGateConfig()

private fun makeBundledProfile(contradictsSurface: RoutingSurface): RoutingProfileEntry = RoutingProfileEntry(
    path = Path.B,
    contradicts = RoutingSurfaceBox(contradictsSurface),
    supported = RoutingSurfaceBox(RoutingSurface.INFO_ONLY),
    nei = RoutingSurfaceBox(RoutingSurface.QUIET_ESCALATE),
    authority = mapOf(
        Task.B1 to Authority.ADVISORY,
        Task.B2 to Authority.ADVISORY,
        Task.B3 to Authority.ADVISORY,
        Task.B5 to Authority.ADVISORY,
        Task.O2 to Authority.ADVISORY,
    ),
    supportVerdicts = Authority.ADVISORY,
    calibratedVariant = null,
    calibration = null,
    cf1 = null,
    probe_expected = null,
)

val BUNDLED_ROUTING_TABLE: RoutingTable = RoutingTable(
    version = "bundled",
    gate = DEFAULT_GATE_THRESHOLDS,
    freeze = null,
    profiles = mapOf(
        "web_chrome_nano" to makeBundledProfile(RoutingSurface.QUIET_ESCALATE),
        "android_aicore_stable" to makeBundledProfile(RoutingSurface.QUIET_ESCALATE),
        "android_aicore_preview" to makeBundledProfile(RoutingSurface.QUIET_ESCALATE),
        "apple_slm" to makeBundledProfile(RoutingSurface.QUIET_ESCALATE),
        "no_local_model" to makeBundledProfile(RoutingSurface.CLOUD_ONLY_WITH_CONSENT),
    ),
)

fun gateGridKey(x: Double): Long = floor(x * GATE_GRID_SCALE + 0.5).toLong()

private fun gteGrid(lhs: Double, rhs: Double): Boolean {
    if (!lhs.isFinite() || !rhs.isFinite()) return false
    return gateGridKey(lhs) >= gateGridKey(rhs)
}

private fun lteGrid(lhs: Double, rhs: Double): Boolean {
    if (!lhs.isFinite() || !rhs.isFinite()) return false
    return gateGridKey(lhs) <= gateGridKey(rhs)
}

fun wilson(k: Int, n: Int, z: Double = WILSON_Z_95): Pair<Double, Double>? {
    if (!z.isFinite() || n <= 0 || k < 0 || k > n || z < 0.0) return null
    val pHat = k.toDouble() / n.toDouble()
    val z2 = z * z
    val denom = 1.0 + z2 / n.toDouble()
    val center = (pHat + z2 / (2.0 * n.toDouble())) / denom
    val radical = sqrt((pHat * (1.0 - pHat)) / n.toDouble() + z2 / (4.0 * n.toDouble() * n.toDouble()))
    val half = (z * radical) / denom
    return max(0.0, center - half) to min(1.0, center + half)
}

fun evaluateGate(
    calibration: PathAGateInput,
    thresholds: RoutingGateConfig = DEFAULT_GATE_THRESHOLDS,
): GateEvaluationResult {
    val failed = ArrayList<GateFailureCode>()
    val validPp = calibration.pp_pairs >= 0
    var pHatPass = validPp && calibration.pp_pairs > 0 && gteGrid(calibration.p_hat, thresholds.precision_min)
    var wilsonLbPass = validPp && calibration.pp_pairs > 0 && gteGrid(calibration.wilson_lb, thresholds.wilson_lb_min)

    val tp = calibration.tp_pairs
    if (tp != null) {
        val validTp = validPp && calibration.pp_pairs > 0 && tp in 0..calibration.pp_pairs
        if (!validTp) {
            pHatPass = false
            wilsonLbPass = false
        } else {
            val calcPHat = tp.toDouble() / calibration.pp_pairs.toDouble()
            val calcCi = wilson(tp, calibration.pp_pairs)
            if (!gteGrid(calcPHat, thresholds.precision_min)) pHatPass = false
            if (calcCi == null || !gteGrid(calcCi.first, thresholds.wilson_lb_min)) wilsonLbPass = false
        }
    }

    if (!pHatPass) failed.add(GateFailureCode.P_HAT)
    if (!wilsonLbPass) failed.add(GateFailureCode.WILSON_LB)
    if (!gteGrid(calibration.stability, thresholds.stability_min)) failed.add(GateFailureCode.STABILITY)
    if (!validPp || calibration.pp_pairs < thresholds.pp_pairs_min) failed.add(GateFailureCode.PP_PAIRS)

    return GateEvaluationResult(pathA = failed.isEmpty(), failed = failed)
}

fun evaluateSupportGate(
    input: SupportGateInput,
    thresholds: RoutingGateConfig = DEFAULT_GATE_THRESHOLDS,
): SupportGateEvaluationResult {
    val failed = ArrayList<SupportGateFailureCode>()
    val validPs = input.ps_pairs >= 0

    var computedPresent = false
    var computedLb: Double? = null
    val ts = input.ts_pairs
    if (ts != null) {
        computedPresent = true
        computedLb = if (validPs && input.ps_pairs > 0 && ts in 0..input.ps_pairs) {
            wilson(ts, input.ps_pairs)?.first
        } else {
            null
        }
    }

    val providedLb = input.wilson_lb_s?.takeIf { it.isFinite() }
    val effectiveLb: Double? = when {
        computedPresent && computedLb == null -> null
        computedPresent && providedLb != null -> min(computedLb!!, providedLb)
        computedPresent -> computedLb
        else -> providedLb
    }

    if (!validPs || input.ps_pairs <= 0 || effectiveLb == null || !gteGrid(effectiveLb, thresholds.support_wilson_lb_min)) {
        failed.add(SupportGateFailureCode.WILSON_LB_S)
    }
    if (!validPs || input.ps_pairs < thresholds.ps_pairs_min) {
        failed.add(SupportGateFailureCode.PS_PAIRS)
    }

    return SupportGateEvaluationResult(authoritative = failed.isEmpty(), failed = failed)
}

private fun taskOrderIndex(task: Task): Int {
    val idx = TASK_TIE_ORDER.indexOf(task)
    return if (idx == -1) TASK_TIE_ORDER.size else idx
}

fun computeHolmAdjusted(entries: List<HolmInputEntry>): List<HolmAdjustedEntry> {
    if (entries.isEmpty()) return emptyList()
    val sorted = entries.sortedWith { a, b ->
        val ka = gateGridKey(a.p)
        val kb = gateGridKey(b.p)
        if (ka != kb) {
            a.p.compareTo(b.p)
        } else {
            taskOrderIndex(a.task) - taskOrderIndex(b.task)
        }
    }
    val m = sorted.size
    val out = ArrayList<HolmAdjustedEntry>(m)
    var runningMax = 0.0
    for (idx in sorted.indices) {
        val item = sorted[idx]
        val pClamped = if (item.p.isFinite()) max(0.0, min(1.0, item.p)) else 1.0
        val rawAdj = min(1.0, (m - idx).toDouble() * pClamped)
        runningMax = max(runningMax, rawAdj)
        out.add(
            HolmAdjustedEntry(
                task = item.task,
                p = item.p,
                p_holm = min(1.0, runningMax),
                rank = idx + 1,
            ),
        )
    }
    return out
}

fun checkAuthority(cf1: Map<Task, RoutingCf1Entry>?, task: Task): Authority {
    if (cf1 == null) return Authority.ADVISORY
    val entry = cf1[task] ?: return Authority.ADVISORY
    if (!gteGrid(entry.delta, CF1_DELTA_MIN)) return Authority.ADVISORY

    val present = ArrayList<HolmInputEntry>()
    for (t in TASK_TIE_ORDER) {
        val e = cf1[t]
        if (e != null && e.p.isFinite()) {
            present.add(HolmInputEntry(t, e.p))
        }
    }
    val holmMap = HashMap<Task, Double>()
    for (adj in computeHolmAdjusted(present)) {
        holmMap[adj.task] = adj.p_holm
    }
    val recomputed = holmMap[task]
    val effectivePHolm = if (recomputed != null) max(entry.p_holm, recomputed) else entry.p_holm
    if (!lteGrid(effectivePHolm, CF1_HOLM_ALPHA)) return Authority.ADVISORY

    if (task == Task.B5) {
        val l1Prec = entry.inconsistent_precision_l1 ?: return Authority.ADVISORY
        val basePrec = entry.inconsistent_precision_baseline ?: return Authority.ADVISORY
        if (!l1Prec.isFinite() || !basePrec.isFinite()) return Authority.ADVISORY
        if (gateGridKey(l1Prec) <= 0L || !gteGrid(l1Prec, basePrec)) return Authority.ADVISORY
    }
    return Authority.AUTHORITATIVE
}

fun gateConfigMatchesDefault(gate: RoutingGateConfig): Boolean =
    gateGridKey(gate.precision_min) == gateGridKey(DEFAULT_GATE_THRESHOLDS.precision_min) &&
        gateGridKey(gate.wilson_lb_min) == gateGridKey(DEFAULT_GATE_THRESHOLDS.wilson_lb_min) &&
        gateGridKey(gate.stability_min) == gateGridKey(DEFAULT_GATE_THRESHOLDS.stability_min) &&
        gate.pp_pairs_min == DEFAULT_GATE_THRESHOLDS.pp_pairs_min &&
        gateGridKey(gate.support_wilson_lb_min) == gateGridKey(DEFAULT_GATE_THRESHOLDS.support_wilson_lb_min) &&
        gate.ps_pairs_min == DEFAULT_GATE_THRESHOLDS.ps_pairs_min

fun expectedSchemaIdForCap(reasoningWordCap: Int): String? = when (reasoningWordCap) {
    40 -> "VerdictV1"
    30 -> "VerdictV1_cap30"
    else -> null
}

fun isValidCalibratedVariant(variant: CalibratedVariant?): Boolean {
    if (variant == null) return false
    return (variant.schemaId == "VerdictV1" && variant.reasoningCap == 40) ||
        (variant.schemaId == "VerdictV1_cap30" && variant.reasoningCap == 30)
}

private fun isBareSha256Hex(v: String): Boolean {
    if (v.length != 64) return false
    for (c in v) {
        val ok = (c in '0'..'9') || (c in 'a'..'f')
        if (!ok) return false
    }
    return true
}

private fun checkAllowedKeys(
    obj: JsonObject,
    required: Set<String>,
    optional: Set<String>,
    path: String,
    errors: MutableList<String>,
) {
    for (r in required) {
        if (!obj.containsKey(r)) errors.add("$path.$r: missing required property")
    }
    for (k in obj.keys) {
        if (!required.contains(k) && !optional.contains(k)) {
            errors.add("$path.$k: unknown property")
        }
    }
}

private fun validateStrictRoutingJsonObject(root: JsonElement): List<String> {
    val errors = ArrayList<String>()
    val obj = root as? JsonObject ?: return listOf("$: expected RoutingTable object")
    checkAllowedKeys(obj, setOf("version", "gate", "freeze", "profiles"), setOf("kappa_ok"), "$", errors)

    val version = (obj["version"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (version.isNullOrEmpty()) errors.add("$.version: expected non-empty string")
    val kappaEl = obj["kappa_ok"]
    if (kappaEl != null && (kappaEl !is JsonPrimitive || kappaEl.booleanOrNull == null)) {
        errors.add("$.kappa_ok: expected boolean")
    }

    val gateObj = obj["gate"] as? JsonObject
    if (gateObj == null) {
        errors.add("$.gate: expected object")
    } else {
        checkAllowedKeys(
            gateObj,
            setOf("precision_min", "wilson_lb_min", "stability_min", "pp_pairs_min", "support_wilson_lb_min", "ps_pairs_min"),
            emptySet(),
            "$.gate",
            errors,
        )
    }

    val freezeEl = obj["freeze"]
    if (freezeEl != null && freezeEl !is JsonNull) {
        val freezeObj = freezeEl as? JsonObject
        if (freezeObj == null) {
            errors.add("$.freeze: expected object or null")
        } else {
            checkAllowedKeys(freezeObj, setOf("tier_a_hash", "tier_b_hash", "cf1_baseline_hash", "replay_report"), emptySet(), "$.freeze", errors)
            for (h in listOf("tier_a_hash", "tier_b_hash", "cf1_baseline_hash")) {
                val hv = (freezeObj[h] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
                if (!isBareSha256Hex(hv)) errors.add("$.freeze.$h: expected 64-char lowercase hex")
            }
            val rr = (freezeObj["replay_report"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
            if (rr.isEmpty()) errors.add("$.freeze.replay_report: expected non-empty string")
        }
    }

    val profilesObj = obj["profiles"] as? JsonObject
    if (profilesObj == null) {
        errors.add("$.profiles: expected object")
    } else {
        val validSurfaces = setOf("HINT_THEN_CLOUD", "QUIET_ESCALATE", "INFO_ONLY", "CLOUD_ONLY_WITH_CONSENT")
        val validAuthorities = setOf("authoritative", "advisory")
        val validTasks = setOf("B1", "B2", "B3", "B5", "O2")
        for ((pid, pel) in profilesObj) {
            val pObj = pel as? JsonObject
            if (pObj == null) {
                errors.add("$.profiles.$pid: expected object")
                continue
            }
            checkAllowedKeys(
                pObj,
                setOf("path", "contradicts", "supported", "nei", "authority", "supportVerdicts", "calibratedVariant", "calibration", "cf1", "probe_expected"),
                emptySet(),
                "$.profiles.$pid",
                errors,
            )
            val pathStr = (pObj["path"] as? JsonPrimitive)?.content
            if (pathStr != "A" && pathStr != "B") errors.add("$.profiles.$pid.path: expected A or B")
            for (sKey in listOf("contradicts", "supported", "nei")) {
                val box = pObj[sKey] as? JsonObject
                val sVal = (box?.get("surface") as? JsonPrimitive)?.content
                if (box == null || !validSurfaces.contains(sVal)) {
                    errors.add("$.profiles.$pid.$sKey.surface: invalid surface")
                }
            }
            val authObj = pObj["authority"] as? JsonObject
            if (authObj == null) {
                errors.add("$.profiles.$pid.authority: expected object")
            } else {
                checkAllowedKeys(authObj, validTasks, emptySet(), "$.profiles.$pid.authority", errors)
                for (t in validTasks) {
                    val av = (authObj[t] as? JsonPrimitive)?.content
                    if (!validAuthorities.contains(av)) errors.add("$.profiles.$pid.authority.$t: invalid Authority")
                }
            }
            val sv = (pObj["supportVerdicts"] as? JsonPrimitive)?.content
            if (!validAuthorities.contains(sv)) errors.add("$.profiles.$pid.supportVerdicts: invalid Authority")
            val pe = pObj["probe_expected"]
            if (pe != null && pe !is JsonNull) {
                val arr = pe as? JsonArray
                if (arr == null || arr.size != 10) errors.add("$.profiles.$pid.probe_expected: expected length 10 array")
            }
        }
    }
    return errors
}

private fun isStrictlyConservativeBundledTable(table: RoutingTable): Boolean {
    if (table.freeze != null || !gateConfigMatchesDefault(table.gate)) return false
    for (entry in table.profiles.values) {
        if (entry.path != Path.B ||
            entry.contradicts.surface == RoutingSurface.HINT_THEN_CLOUD ||
            entry.supportVerdicts != Authority.ADVISORY ||
            entry.calibratedVariant != null ||
            entry.calibration != null
        ) {
            return false
        }
        for (task in Task.entries) {
            if (entry.authority[task] != Authority.ADVISORY) return false
        }
    }
    return true
}

private fun withMissingBundledProfiles(table: RoutingTable): RoutingTable {
    val merged = LinkedHashMap<String, RoutingProfileEntry>(BUNDLED_ROUTING_TABLE.profiles)
    for ((k, v) in table.profiles) {
        merged[k] = v
    }
    return table.copy(profiles = merged)
}

private fun buildPolicyProfilesFromTable(
    table: RoutingTable,
    options: ResolvePolicyOptions,
    issues: MutableList<PolicyValidationIssue>,
): Map<String, ProfilePolicy> {
    val out = LinkedHashMap<String, ProfilePolicy>()
    val expectedCap = options.expectedReasoningWordCap
    val expectedSchema = options.expectedSchemaId ?: expectedSchemaIdForCap(expectedCap)
    val kappaOk = table.kappa_ok == true
    val gateThresholdsOk = gateConfigMatchesDefault(table.gate)

    for ((profileId, entry) in table.profiles) {
        val cv = entry.calibratedVariant
        val variantMatches = expectedSchema != null &&
            cv != null &&
            isValidCalibratedVariant(cv) &&
            cv.reasoningCap == expectedCap &&
            cv.schemaId == expectedSchema

        if (!variantMatches) {
            if (entry.path == Path.A ||
                entry.supportVerdicts == Authority.AUTHORITATIVE ||
                Task.entries.any { entry.authority[it] == Authority.AUTHORITATIVE }
            ) {
                issues.add(PolicyValidationIssue(PolicyValidationIssueCode.UNCALIBRATED_VARIANT, profileId))
            }
            out[profileId] = CONSERVATIVE_PROFILE
            continue
        }

        var resolvedPath = entry.path
        if (entry.path == Path.A) {
            val cal = entry.calibration
            val gateOk = gateThresholdsOk &&
                PATH_A_ALLOWED_PROFILES.contains(profileId) &&
                kappaOk &&
                cal != null &&
                evaluateGate(
                    PathAGateInput(
                        p_hat = cal.p_hat,
                        wilson_lb = cal.wilson_lb,
                        stability = cal.stability,
                        pp_pairs = cal.pp_pairs,
                        tp_pairs = cal.tp_pairs,
                    ),
                    DEFAULT_GATE_THRESHOLDS,
                ).pathA
            if (!gateOk) {
                resolvedPath = Path.B
                issues.add(PolicyValidationIssue(PolicyValidationIssueCode.ROUTING_GATE_MISMATCH, profileId))
            }
        }

        val resolvedAuth = LinkedHashMap<Task, Authority>(5)
        for (t in Task.entries) resolvedAuth[t] = Authority.ADVISORY

        val allowedTasks = PROFILE_CF1_FAMILIES[profileId]
        val cf1Map = entry.cf1
        val hasCompleteFamily = allowedTasks != null &&
            cf1Map != null &&
            allowedTasks.all { reqTask ->
                val item = cf1Map[reqTask]
                item != null && item.p.isFinite()
            }

        for (task in Task.entries) {
            if (entry.authority[task] == Authority.AUTHORITATIVE) {
                val allowed = allowedTasks != null && allowedTasks.contains(task) && hasCompleteFamily
                val checked = if (allowed) checkAuthority(cf1Map, task) else Authority.ADVISORY
                if (checked == Authority.AUTHORITATIVE) {
                    resolvedAuth[task] = Authority.AUTHORITATIVE
                } else {
                    issues.add(PolicyValidationIssue(PolicyValidationIssueCode.AUTHORITY_MISMATCH, profileId, task))
                }
            }
        }

        var resolvedSupport = Authority.ADVISORY
        if (entry.supportVerdicts == Authority.AUTHORITATIVE) {
            val sup = entry.calibration?.support
            val supportOk = gateThresholdsOk &&
                kappaOk &&
                sup != null &&
                evaluateSupportGate(
                    SupportGateInput(ps_pairs = sup.ps_pairs, ts_pairs = sup.ts_pairs, wilson_lb_s = sup.wilson_lb_s),
                    DEFAULT_GATE_THRESHOLDS,
                ).authoritative
            if (supportOk) {
                resolvedSupport = Authority.AUTHORITATIVE
            } else {
                issues.add(PolicyValidationIssue(PolicyValidationIssueCode.AUTHORITY_MISMATCH, profileId))
            }
        }

        out[profileId] = ProfilePolicy(
            path = resolvedPath,
            authority = resolvedAuth,
            supportVerdicts = resolvedSupport,
            calibratedVariant = CalibratedVariant(schemaId = cv!!.schemaId, reasoningCap = cv.reasoningCap),
        )
    }
    return out
}

private val STRICT_ROUTING_JSON = Json {
    ignoreUnknownKeys = false
    explicitNulls = true
}

fun resolvePolicyFromRoutingTableJson(
    rawJson: String,
    options: ResolvePolicyOptions,
): ResolvedRoutingPolicy {
    val parsedTree = runCatching { STRICT_ROUTING_JSON.parseToJsonElement(rawJson) }.getOrNull()
    val strictErrors = if (parsedTree != null) validateStrictRoutingJsonObject(parsedTree) else listOf("Malformed JSON")
    val decoded = if (strictErrors.isEmpty()) {
        runCatching { STRICT_ROUTING_JSON.decodeFromString<RoutingTable>(rawJson) }.getOrNull()
    } else {
        null
    }
    val issues = ArrayList<PolicyValidationIssue>()
    if (decoded == null || strictErrors.isNotEmpty()) {
        issues.add(PolicyValidationIssue(PolicyValidationIssueCode.INVALID_ROUTING_TABLE))
        val bundled = BUNDLED_ROUTING_TABLE
        return ResolvedRoutingPolicy(
            accepted = false,
            effectiveTable = bundled,
            policy = PolicySnapshot(
                deviceProfile = options.deviceProfile,
                profiles = buildPolicyProfilesFromTable(bundled, options, issues),
                b4CountsAsReview = options.b4CountsAsReview,
            ),
            issues = issues,
        )
    }
    return resolvePolicyFromRoutingTable(decoded, options)
}

fun resolvePolicyFromRoutingTable(
    table: RoutingTable,
    options: ResolvePolicyOptions,
): ResolvedRoutingPolicy {
    val issues = ArrayList<PolicyValidationIssue>()
    val conservativeBundled = table.version == "bundled" && isStrictlyConservativeBundledTable(table)
    if (!conservativeBundled) {
        val freezeMatches = table.freeze != null &&
            options.embeddedTierAHash != null &&
            table.freeze.tier_a_hash == options.embeddedTierAHash
        if (!freezeMatches) {
            issues.add(PolicyValidationIssue(PolicyValidationIssueCode.FREEZE_MISMATCH))
            val bundled = BUNDLED_ROUTING_TABLE
            return ResolvedRoutingPolicy(
                accepted = false,
                effectiveTable = bundled,
                policy = PolicySnapshot(
                    deviceProfile = options.deviceProfile,
                    profiles = buildPolicyProfilesFromTable(bundled, options, issues),
                    b4CountsAsReview = options.b4CountsAsReview,
                ),
                issues = issues,
            )
        }
    }

    val effectiveTable = withMissingBundledProfiles(table)
    val profiles = buildPolicyProfilesFromTable(effectiveTable, options, issues)
    return ResolvedRoutingPolicy(
        accepted = true,
        effectiveTable = effectiveTable,
        policy = PolicySnapshot(
            deviceProfile = options.deviceProfile,
            profiles = profiles,
            b4CountsAsReview = options.b4CountsAsReview,
        ),
        issues = issues,
    )
}
