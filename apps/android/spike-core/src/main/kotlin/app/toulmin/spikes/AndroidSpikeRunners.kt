package app.toulmin.spikes

import app.toulmin.core.SanitizeTier
import app.toulmin.core.norm
import app.toulmin.core.sanitizeText
import app.toulmin.core.tokBM25
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs

class AndroidSpikeRunner(
    private val envProvider: DeviceEnvProvider,
    private val l1Driver: L1SpikeDriver,
    private val ocrDriver: OcrSpikeDriver,
    private val ftsDriver: FtsSpikeDriver,
    private val clock: ClockProvider = SystemClockProvider,
    private val benchmarkDelayFn: suspend (Long) -> Unit = { delay(it) },
) {
    private companion object {
        val SEQUENTIAL_THROTTLE_COOLDOWNS_MS = longArrayOf(5_000L, 10_000L, 15_000L)
        const val INTER_SCHEMA_COOLDOWN_MS = 1_000L
    }
    suspend fun runAll(options: SpikeRunOptions = SpikeRunOptions()): List<SpikeRunRecord> {
        val env = envProvider.inspectEnvironment()
        val preResolved = if (env.firebaseAppInitialized) resolveTierContext() else null
        val sn4 = runSN4(options)
        val sa1 = runSA1(options, preResolved)
        val sa2 = runSA2(options, preResolved)
        if (env.firebaseAppInitialized) {
            // Brief inter-spike cooldown so AICore starts S-A3 latency measurements on a fresh budget window.
            delay(1_500L)
        }
        val sa3 = runSA3(options, preResolved)
        val sa4 = runSA4(options)
        val sa5 = runSA5(options, preResolved)
        val srp = runSRPAndroidBoundary(options)
        return listOf(sn4, sa1, sa2, sa3, sa4, sa5, srp)
    }

    suspend fun runById(id: AndroidSpikeId, options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord =
        when (id) {
            AndroidSpikeId.S_N4 -> runSN4(options)
            AndroidSpikeId.S_A1 -> runSA1(options, preResolved = null)
            AndroidSpikeId.S_A2 -> runSA2(options, preResolved = null)
            AndroidSpikeId.S_A3 -> runSA3(options, preResolved = null)
            AndroidSpikeId.S_A4 -> runSA4(options)
            AndroidSpikeId.S_A5 -> runSA5(options, preResolved = null)
            AndroidSpikeId.S_RP -> runSRPAndroidBoundary(options)
        }

    private suspend fun resolveTierContext(): ResolvedTierContext {
        val previewStatus = l1Driver.checkStatus(L1Tier.PREVIEW)
        val stableStatus = l1Driver.checkStatus(L1Tier.STABLE)
        val cascade = l1Driver.resolveTierCascade()
        return ResolvedTierContext(
            cascade = cascade,
            previewStatus = previewStatus,
            stableStatus = stableStatus,
        )
    }

    private fun isSchemaArgumentFailure(outcome: L1SpikeCallOutcome): Boolean {
        if (outcome.success) return false
        val code = outcome.errorCode.orEmpty()
        val msg = outcome.errorMessage.orEmpty()
        val cls = outcome.errorClass.orEmpty()
        return code == "-110" ||
            code == "110" ||
            msg.contains("-110") ||
            msg.contains("IllegalArgumentException", ignoreCase = true) ||
            msg.contains("Invalid arguments", ignoreCase = true) ||
            cls.contains("InvalidRequest", ignoreCase = true)
    }

    private fun isTransientBusyFailure(
        success: Boolean,
        errorCode: String?,
        errorClass: String?,
        errorMessage: String?,
        rootCause: String? = null,
    ): Boolean {
        if (success) return false
        val code = errorCode.orEmpty()
        if (code == "608" || code == "609") return false
        val msg = errorMessage.orEmpty()
        val cls = errorClass.orEmpty()
        val root = rootCause.orEmpty()
        return code == "9" ||
            code == "601" ||
            cls.contains("Busy", ignoreCase = true) ||
            msg.contains("BUSY", ignoreCase = true) ||
            msg.contains("IN_PROGRESS", ignoreCase = true) ||
            msg.contains("try again later", ignoreCase = true) ||
            root.contains("9-BUSY", ignoreCase = true)
    }

    private fun isTransientBusyOutcome(outcome: L1SpikeCallOutcome): Boolean {
        if (isSchemaArgumentFailure(outcome)) return false
        return isTransientBusyFailure(
            success = outcome.success,
            errorCode = outcome.errorCode,
            errorClass = outcome.errorClass,
            errorMessage = outcome.errorMessage,
            rootCause = outcome.rootCause,
        )
    }

    private fun isTransientBusyStream(outcome: L1StreamTimingOutcome): Boolean =
        isTransientBusyFailure(
            success = outcome.success,
            errorCode = outcome.errorCode,
            errorClass = outcome.errorClass,
            errorMessage = outcome.errorMessage,
        )

    private fun effectiveOutputChars(outcome: L1SpikeCallOutcome): Int {
        if (outcome.outputChars > 0) return outcome.outputChars
        val fallback = outcome.rawText?.takeIf { it.isNotBlank() } ?: outcome.decodedSummary?.takeIf { it.isNotBlank() }
        return fallback?.length ?: 0
    }

    private data class SequentialCallAttempt(
        val outcome: L1SpikeCallOutcome,
        val throttleRetries: Int,
        val throttleWaitMs: Long,
        val totalBusyRetries: Int,
        val totalBusyWaitMs: Long,
    )

    private suspend fun runSequentialWithThrottleCooldown(
        schemaLabel: String,
        measurementMode: String,
        callIndex: Int,
        tier: L1Tier,
        samples: MutableList<JsonObject>,
        invoke: suspend () -> L1SpikeCallOutcome,
    ): SequentialCallAttempt {
        var totalBusyRetries = 0
        var totalBusyWaitMs = 0L
        var throttleRetries = 0
        var throttleWaitMs = 0L
        for (cooldownIdx in 0..SEQUENTIAL_THROTTLE_COOLDOWNS_MS.size) {
            val out = invoke()
            totalBusyRetries += out.busyRetries
            totalBusyWaitMs += out.busyWaitMs
            if (out.success || !isTransientBusyOutcome(out) || cooldownIdx >= SEQUENTIAL_THROTTLE_COOLDOWNS_MS.size) {
                return SequentialCallAttempt(
                    outcome = out,
                    throttleRetries = throttleRetries,
                    throttleWaitMs = throttleWaitMs,
                    totalBusyRetries = totalBusyRetries,
                    totalBusyWaitMs = totalBusyWaitMs,
                )
            }
            val waitMs = SEQUENTIAL_THROTTLE_COOLDOWNS_MS[cooldownIdx]
            throttleRetries++
            throttleWaitMs += waitMs
            samples.add(
                buildJsonObject {
                    put("phase", "sequential_throttle_retry")
                    put("schemaId", schemaLabel)
                    put("measurementMode", measurementMode)
                    put("tier", tier.name)
                    put("callIndex", callIndex)
                    put("cooldownAttempt", throttleRetries)
                    put("cooldownWaitMs", waitMs)
                    put("errorClass", out.errorClass ?: "none")
                    put("errorCode", out.errorCode ?: "none")
                    put("errorMessage", out.errorMessage?.take(120) ?: "none")
                },
            )
            benchmarkDelayFn(waitMs)
        }
        error("Unreachable")
    }

    suspend fun runSN4(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val missing = ArrayList<String>()
        if (!env.aicorePackageInstalled && options.executionMode == ExecutionMode.LIVE_ANDROID_DEVICE) {
            missing.add("com.google.android.aicore package is not installed on device")
        }

        val probe = l1Driver.getBaseModelName()
        val status = when {
            !env.aicorePackageInstalled && options.executionMode == ExecutionMode.LIVE_ANDROID_DEVICE ->
                SpikeStatus.UNAVAILABLE
            probe.available && !probe.baseModelName.isNullOrBlank() -> SpikeStatus.PASS
            env.aicoreVersionCode != null -> SpikeStatus.PASS
            else -> SpikeStatus.UNAVAILABLE
        }
        val primary = status == SpikeStatus.PASS && probe.available && !probe.baseModelName.isNullOrBlank()
        val metrics = linkedMapOf(
            "aicoreInstalled" to JsonPrimitive(env.aicorePackageInstalled),
            "aicoreVersionCode" to JsonPrimitive(env.aicoreVersionCode ?: -1L),
            "aicoreVersionName" to JsonPrimitive(env.aicoreVersionName ?: "none"),
            "baseModelName" to JsonPrimitive(probe.baseModelName ?: "unavailable"),
            "baseModelReadable" to JsonPrimitive(primary),
            "socModel" to JsonPrimitive(env.socModel),
            "deviceModel" to JsonPrimitive("${env.deviceManufacturer} ${env.deviceModel}"),
        )
        val rawSamples = listOf(
            buildJsonObject {
                put("baseModelName", probe.baseModelName ?: "null")
                put("aicoreVersionCode", env.aicoreVersionCode ?: -1L)
                put("errorClass", probe.errorClass ?: "none")
                put("errorMessage", probe.errorMessage ?: "none")
            },
        )
        val summary = if (primary) {
            "getBaseModelName() returned '${probe.baseModelName}' with AICore versionCode=${env.aicoreVersionCode}."
        } else if (status == SpikeStatus.PASS) {
            "getBaseModelName() unavailable (${probe.errorClass ?: "empty"}); fallback AICore versionCode=${env.aicoreVersionCode} recorded."
        } else {
            "AICore / base model telemetry unavailable on this device (${probe.errorMessage ?: "missing AICore"})."
        }

        return SpikeRunRecord(
            spikeId = "S-N4",
            title = "Android AICore Model Generation & getBaseModelName()",
            category = "android-l1",
            targetDoc = "/docs/spikes/S-N4.md",
            flagName = "spike_s_n4_primary",
            primaryRecommended = primary,
            executionMode = options.executionMode,
            status = status,
            summary = summary,
            passCriterion = "baseModelName and AICore versionCode recorded on target device (07 §1.3).",
            fallbackAction = "Record AICore version from system settings and state 'model generation per Google's device table'.",
            markerLocations = listOf("00 §6.1", "04 §5.2.1", "06 §3.4", "07 §1.3"),
            missingPrerequisites = missing,
            environment = env.copy(baseModelName = probe.baseModelName ?: env.baseModelName),
            metrics = metrics,
            rawSamples = rawSamples,
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "sn4-screenshot",
                    description = "Capture Proof/Settings screenshot showing baseModelName and AICore versionCode on Xiaomi 15T Pro.",
                    completed = false,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    suspend fun runSA1(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord =
        runSA1(options, preResolved = null)

    private suspend fun runSA1(
        options: SpikeRunOptions,
        preResolved: ResolvedTierContext?,
    ): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val missing = ArrayList<String>()
        if (!env.firebaseAppInitialized) {
            missing.add("FirebaseApp not initialized (add local apps/android/app/google-services.json for live Firebase AI calls)")
        }
        if (!env.aicorePackageInstalled && options.executionMode == ExecutionMode.LIVE_ANDROID_DEVICE) {
            missing.add("com.google.android.aicore package not installed")
        }

        if (missing.isNotEmpty()) {
            return SpikeRunRecord(
                spikeId = "S-A1",
                title = "Android PREVIEW -> STABLE Tier Cascade & Airplane Mode",
                category = "android-l1",
                targetDoc = "/docs/spikes/S-A1.md",
                flagName = "spike_s_a1_primary",
                primaryRecommended = false,
                executionMode = options.executionMode,
                status = SpikeStatus.UNAVAILABLE,
                summary = "Missing runtime prerequisites: ${missing.joinToString("; ")}.",
                passCriterion = "Resolved tier recorded; Airplane Mode STABLE 10/10 with inferenceSource = ON_DEVICE (07 §1.4).",
                fallbackAction = "Disable O1/Stage 2 on Android; keep OCR, deterministic Select-row matching, and L0 only.",
                markerLocations = listOf("04 §5.2.1", "07 §1.4"),
                missingPrerequisites = missing,
                environment = env,
                metrics = mapOf("firebaseAppInitialized" to JsonPrimitive(env.firebaseAppInitialized)),
                rawSamples = emptyList(),
                manualChecklist = emptyList(),
                startedAtMs = started,
                finishedAtMs = clock.nowElapsedMs(),
            )
        }

        val tierCtx = preResolved ?: resolveTierContext()
        val cascade = tierCtx.cascade
        val resolvedTier = cascade.resolvedTier
        val template = envProvider.loadPromptTemplate("stage1.txt")
        val targetCalls = if (options.smokeMode) 3 else options.sa1Calls
        val samples = ArrayList<JsonObject>(targetCalls + cascade.attempts.size + 1)
        for (att in cascade.attempts) {
            samples.add(
                buildJsonObject {
                    put("phase", "tier_cascade")
                    put("tier", att.tier.name)
                    put("success", att.success)
                    put("inferenceSource", att.inferenceSource)
                    put("errorClass", att.errorClass ?: "none")
                    put("errorMessage", att.errorMessage ?: "none")
                    put("latencyMs", att.latencyMs)
                },
            )
        }

        var onDeviceSuccesses = 0
        var schemaUsed = "TriageV1"
        var triageV1Supported = false
        var triageV1ProbeOutcome: L1SpikeCallOutcome? = null

        if (resolvedTier != L1Tier.NONE) {
            val probePrompt = SpikeFixtures.stage1PromptSample(0, template)
            val probeOut = l1Driver.runSchemaCall("TriageV1", probePrompt, resolvedTier, useFlatFallback = false)
            triageV1ProbeOutcome = probeOut
            samples.add(
                buildJsonObject {
                    put("phase", "primary_schema_probe")
                    put("schemaId", "TriageV1")
                    put("tier", resolvedTier.name)
                    put("success", probeOut.success)
                    put("inferenceSource", probeOut.inferenceSource)
                    put("latencyMs", probeOut.latencyMs)
                    put("errorClass", probeOut.errorClass ?: "none")
                    put("errorCode", probeOut.errorCode ?: "none")
                    put("errorMessage", probeOut.errorMessage ?: "none")
                    put("rootCause", probeOut.rootCause ?: "none")
                },
            )

            if (probeOut.success && probeOut.inferenceSource == "ON_DEVICE") {
                triageV1Supported = true
                schemaUsed = "TriageV1"
                onDeviceSuccesses++
                samples.add(
                    buildJsonObject {
                        put("phase", "offline_triage")
                        put("schemaUsed", schemaUsed)
                        put("tier", resolvedTier.name)
                        put("callIndex", 0)
                        put("success", probeOut.success)
                        put("inferenceSource", probeOut.inferenceSource)
                        put("latencyMs", probeOut.latencyMs)
                        put("errorClass", probeOut.errorClass ?: "none")
                        put("errorCode", probeOut.errorCode ?: "none")
                        put("errorMessage", probeOut.errorMessage ?: "none")
                    },
                )
                for (i in 1 until targetCalls) {
                    val prompt = SpikeFixtures.stage1PromptSample(i, template)
                    val out = l1Driver.runSchemaCall("TriageV1", prompt, resolvedTier, useFlatFallback = false)
                    if (out.success && out.inferenceSource == "ON_DEVICE") {
                        onDeviceSuccesses++
                    }
                    samples.add(
                        buildJsonObject {
                            put("phase", "offline_triage")
                            put("schemaUsed", schemaUsed)
                            put("tier", resolvedTier.name)
                            put("callIndex", i)
                            put("success", out.success)
                            put("inferenceSource", out.inferenceSource)
                            put("latencyMs", out.latencyMs)
                            put("errorClass", out.errorClass ?: "none")
                            put("errorCode", out.errorCode ?: "none")
                            put("errorMessage", out.errorMessage ?: "none")
                        },
                    )
                }
            } else if (isSchemaArgumentFailure(probeOut)) {
                triageV1Supported = false
                schemaUsed = "TriageFlatV1"
                for (i in 0 until targetCalls) {
                    val prompt = SpikeFixtures.stage1PromptSample(i, template)
                    val out = l1Driver.runSchemaCall("TriageFlatV1", prompt, resolvedTier, useFlatFallback = false)
                    if (out.success && out.inferenceSource == "ON_DEVICE") {
                        onDeviceSuccesses++
                    }
                    samples.add(
                        buildJsonObject {
                            put("phase", "offline_triage")
                            put("schemaUsed", schemaUsed)
                            put("tier", resolvedTier.name)
                            put("callIndex", i)
                            put("success", out.success)
                            put("inferenceSource", out.inferenceSource)
                            put("latencyMs", out.latencyMs)
                            put("errorClass", out.errorClass ?: "none")
                            put("errorCode", out.errorCode ?: "none")
                            put("errorMessage", out.errorMessage ?: "none")
                        },
                    )
                }
            } else {
                triageV1Supported = false
                schemaUsed = "TriageV1"
                samples.add(
                    buildJsonObject {
                        put("phase", "offline_triage")
                        put("schemaUsed", schemaUsed)
                        put("tier", resolvedTier.name)
                        put("callIndex", 0)
                        put("success", probeOut.success)
                        put("inferenceSource", probeOut.inferenceSource)
                        put("latencyMs", probeOut.latencyMs)
                        put("errorClass", probeOut.errorClass ?: "none")
                        put("errorCode", probeOut.errorCode ?: "none")
                        put("errorMessage", probeOut.errorMessage ?: "none")
                    },
                )
                for (i in 1 until targetCalls) {
                    val prompt = SpikeFixtures.stage1PromptSample(i, template)
                    val out = l1Driver.runSchemaCall("TriageV1", prompt, resolvedTier, useFlatFallback = false)
                    if (out.success && out.inferenceSource == "ON_DEVICE") {
                        onDeviceSuccesses++
                    }
                    samples.add(
                        buildJsonObject {
                            put("phase", "offline_triage")
                            put("schemaUsed", schemaUsed)
                            put("tier", resolvedTier.name)
                            put("callIndex", i)
                            put("success", out.success)
                            put("inferenceSource", out.inferenceSource)
                            put("latencyMs", out.latencyMs)
                            put("errorClass", out.errorClass ?: "none")
                            put("errorCode", out.errorCode ?: "none")
                            put("errorMessage", out.errorMessage ?: "none")
                        },
                    )
                }
            }
        }

        val fullCountMet = !options.smokeMode && targetCalls >= 10
        val callsPassed = resolvedTier != L1Tier.NONE && onDeviceSuccesses == targetCalls
        val status = when {
            resolvedTier == L1Tier.NONE -> SpikeStatus.FAIL
            callsPassed && !options.smokeMode && env.airplaneModeOn -> SpikeStatus.PASS
            callsPassed -> SpikeStatus.MANUAL_REQUIRED
            else -> SpikeStatus.FAIL
        }
        val primary = status == SpikeStatus.PASS && triageV1Supported

        val metrics = linkedMapOf(
            "resolvedTier" to JsonPrimitive(resolvedTier.name),
            "previewStatus" to JsonPrimitive(tierCtx.previewStatus.name),
            "stableStatus" to JsonPrimitive(tierCtx.stableStatus.name),
            "schemaUsed" to JsonPrimitive(schemaUsed),
            "triageV1Supported" to JsonPrimitive(triageV1Supported),
            "onDeviceSuccesses" to JsonPrimitive(onDeviceSuccesses),
            "totalCalls" to JsonPrimitive(targetCalls),
            "fullCountMet" to JsonPrimitive(fullCountMet),
            "airplaneModeOn" to JsonPrimitive(env.airplaneModeOn),
            "onDeviceConfigClass" to JsonPrimitive(cascade.onDeviceConfigClass),
            "onDeviceModelOptions" to JsonPrimitive(cascade.onDeviceModelOptionNames.joinToString(",")),
        )
        if (!triageV1Supported && triageV1ProbeOutcome != null) {
            metrics["triageV1ProbeErrorClass"] = JsonPrimitive(triageV1ProbeOutcome.errorClass ?: "none")
            metrics["triageV1ProbeErrorCode"] = JsonPrimitive(triageV1ProbeOutcome.errorCode ?: "none")
            metrics["triageV1ProbeErrorMessage"] = JsonPrimitive(triageV1ProbeOutcome.errorMessage ?: "none")
        }

        return SpikeRunRecord(
            spikeId = "S-A1",
            title = "Android PREVIEW -> STABLE Tier Cascade & Airplane Mode",
            category = "android-l1",
            targetDoc = "/docs/spikes/S-A1.md",
            flagName = "spike_s_a1_primary",
            primaryRecommended = primary,
            executionMode = options.executionMode,
            status = status,
            summary = "Resolved tier=${resolvedTier.name} (preview=${tierCtx.previewStatus.name}, stable=${tierCtx.stableStatus.name}); schemaUsed=$schemaUsed ($onDeviceSuccesses/$targetCalls ON_DEVICE, airplaneModeOn=${env.airplaneModeOn}, smokeMode=${options.smokeMode}).",
            passCriterion = "Resolved tier recorded; Airplane Mode STABLE 10/10 with inferenceSource = ON_DEVICE (07 §1.4).",
            fallbackAction = "Disable O1/Stage 2 on Android; keep OCR, deterministic Select-row matching, and L0 only.",
            markerLocations = listOf("04 §5.2.1", "07 §1.4"),
            missingPrerequisites = emptyList(),
            environment = env,
            metrics = metrics,
            rawSamples = samples,
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "sa1-airplane",
                    description = "Confirm S-A1 was executed in Airplane Mode on Xiaomi 15T Pro with 10/10 ON_DEVICE responses.",
                    completed = env.airplaneModeOn && callsPassed && fullCountMet,
                    notes = if (!env.airplaneModeOn) "Device Airplane Mode was OFF during this run." else null,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    suspend fun runSA2(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord =
        runSA2(options, preResolved = null)

    private suspend fun runSA2(
        options: SpikeRunOptions,
        preResolved: ResolvedTierContext?,
    ): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val missing = ArrayList<String>()
        if (!env.firebaseAppInitialized) {
            missing.add("FirebaseApp not initialized (missing local google-services.json)")
        }
        if (missing.isNotEmpty()) {
            return SpikeRunRecord(
                spikeId = "S-A2",
                title = "Android @Generable + KSP + generateObject (Pre-decode)",
                category = "android-l1",
                targetDoc = "/docs/spikes/S-A2.md",
                flagName = "spike_s_a2_primary",
                primaryRecommended = false,
                executionMode = options.executionMode,
                status = SpikeStatus.UNAVAILABLE,
                summary = "Missing runtime prerequisites: ${missing.joinToString("; ")}.",
                passCriterion = "20/20 decode per schema (TriageV1, VerdictV1, VerdictV1_cap30, B5CheckV1, O2PhysicalExtractV1), nested lists/enums accepted, inferenceSource readable.",
                fallbackAction = "Use flat schemas (TriageFlatV1, VerdictFlatV1, O2PhysicalExtractFlatV1) with L0 string validation and generateContent fallback.",
                markerLocations = listOf("00 §6.2", "04 §2.1", "04 §2.2", "04 §5.2.1", "07 §1.4"),
                missingPrerequisites = missing,
                environment = env,
                metrics = emptyMap(),
                rawSamples = emptyList(),
                manualChecklist = emptyList(),
                startedAtMs = started,
                finishedAtMs = clock.nowElapsedMs(),
            )
        }

        val tierCtx = preResolved ?: resolveTierContext()
        val resolvedTier = tierCtx.cascade.resolvedTier
        val callsPerSchema = if (options.smokeMode) 3 else options.sa2CallsPerSchema
        val stage1Tpl = envProvider.loadPromptTemplate("stage1.txt")
        val stage2Tpl = envProvider.loadPromptTemplate("stage2.txt")
        val b5Tpl = envProvider.loadPromptTemplate("b5.txt")
        val o2Tpl = envProvider.loadPromptTemplate("o2.txt")

        val samples = ArrayList<JsonObject>()
        val metrics = linkedMapOf<String, JsonPrimitive>(
            "resolvedTier" to JsonPrimitive(resolvedTier.name),
            "previewStatus" to JsonPrimitive(tierCtx.previewStatus.name),
            "stableStatus" to JsonPrimitive(tierCtx.stableStatus.name),
            "callsPerSchema" to JsonPrimitive(callsPerSchema),
            "smokeMode" to JsonPrimitive(options.smokeMode),
        )
        var allSchemasPassed = resolvedTier != L1Tier.NONE
        var rawJsonExposedCount = 0
        var keyOrderOkCount = 0
        var totalPrimaryCalls = 0
        var flatFallbackTested = 0
        var flatFallbackPassed = 0
        var flatFallbackPassCalls = 0
        var flatFallbackTotalCalls = 0
        var textJsonFallbackTested = 0
        var textJsonFallbackPassed = 0
        var textJsonFallbackPassCalls = 0
        var textJsonFallbackTotalCalls = 0

        if (resolvedTier != L1Tier.NONE) {
            for (schemaId in PromptAndSchemaSot.PRIMARY_ON_DEVICE_SCHEMAS) {
                var decodedOk = 0
                var onDeviceOk = 0
                for (i in 0 until callsPerSchema) {
                    val prompt = buildPromptForSchema(schemaId, i, stage1Tpl, stage2Tpl, b5Tpl, o2Tpl)
                    val out = l1Driver.runSchemaCall(schemaId, prompt, resolvedTier, useFlatFallback = false)
                    totalPrimaryCalls++
                    if (out.success) decodedOk++
                    if (out.inferenceSource == "ON_DEVICE") onDeviceOk++
                    val expectedKeys = PromptAndSchemaSot.SCHEMA_KEYS[schemaId].orEmpty()
                    val rawText = out.rawText
                    val keyOrderOk = if (rawText != null) {
                        rawJsonExposedCount++
                        SpikeStats.hasExpectedKeyOrder(rawText, expectedKeys)
                    } else {
                        false
                    }
                    if (keyOrderOk) keyOrderOkCount++

                    samples.add(
                        buildJsonObject {
                            put("phase", "primary_generateObject")
                            put("schemaId", schemaId)
                            put("tier", resolvedTier.name)
                            put("callIndex", i)
                            put("success", out.success)
                            put("inferenceSource", out.inferenceSource)
                            put("rawJsonExposed", rawText != null)
                            put("keyOrderOk", keyOrderOk)
                            put("latencyMs", out.latencyMs)
                            put("errorClass", out.errorClass ?: "none")
                            put("errorCode", out.errorCode ?: "none")
                            put("errorMessage", out.errorMessage ?: "none")
                            put("rootCause", out.rootCause ?: "none")
                        },
                    )
                }
                metrics["${schemaId}_decoded"] = JsonPrimitive(decodedOk)
                metrics["${schemaId}_onDevice"] = JsonPrimitive(onDeviceOk)

                if (decodedOk < callsPerSchema || onDeviceOk < callsPerSchema) {
                    allSchemasPassed = false

                    val flatId = PromptAndSchemaSot.FLAT_FALLBACK_SCHEMAS[schemaId]
                    if (flatId != null) {
                        flatFallbackTested++
                        var flatOk = 0
                        var flatOnDevice = 0
                        for (i in 0 until callsPerSchema) {
                            val prompt = buildPromptForSchema(schemaId, i, stage1Tpl, stage2Tpl, b5Tpl, o2Tpl)
                            val flatOut = l1Driver.runSchemaCall(schemaId, prompt, resolvedTier, useFlatFallback = true)
                            flatFallbackTotalCalls++
                            if (flatOut.success) flatOk++
                            if (flatOut.success && flatOut.inferenceSource == "ON_DEVICE") {
                                flatOnDevice++
                                flatFallbackPassCalls++
                            }
                            val flatRaw = flatOut.rawText
                            val flatKeyOrderOk = if (flatRaw != null) {
                                SpikeStats.hasExpectedKeyOrder(flatRaw, PromptAndSchemaSot.SCHEMA_KEYS[flatId].orEmpty())
                            } else {
                                false
                            }
                            samples.add(
                                buildJsonObject {
                                    put("phase", "flat_fallback")
                                    put("sourcePrimarySchema", schemaId)
                                    put("schemaId", flatId)
                                    put("tier", resolvedTier.name)
                                    put("callIndex", i)
                                    put("success", flatOut.success)
                                    put("inferenceSource", flatOut.inferenceSource)
                                    put("rawJsonExposed", flatRaw != null)
                                    put("keyOrderOk", flatKeyOrderOk)
                                    put("latencyMs", flatOut.latencyMs)
                                    put("errorClass", flatOut.errorClass ?: "none")
                                    put("errorCode", flatOut.errorCode ?: "none")
                                    put("errorMessage", flatOut.errorMessage ?: "none")
                                    put("rootCause", flatOut.rootCause ?: "none")
                                },
                            )
                        }
                        val flatAllPassed = flatOk == callsPerSchema && flatOnDevice == callsPerSchema
                        if (flatAllPassed) flatFallbackPassed++
                        metrics["${flatId}_fallback_ok"] = JsonPrimitive(flatAllPassed)
                        metrics["${schemaId}_flat_fallback_passed"] = JsonPrimitive(flatOk)
                        metrics["${schemaId}_flat_fallback_onDevice"] = JsonPrimitive(flatOnDevice)
                        metrics["${schemaId}_flat_fallback_total"] = JsonPrimitive(callsPerSchema)
                    }

                    textJsonFallbackTested++
                    var textJsonOk = 0
                    var textJsonOnDevice = 0
                    for (i in 0 until callsPerSchema) {
                        val prompt = buildPromptForSchema(schemaId, i, stage1Tpl, stage2Tpl, b5Tpl, o2Tpl)
                        val jsonOut = l1Driver.runTextJsonFallbackCall(schemaId, prompt, resolvedTier)
                        textJsonFallbackTotalCalls++
                        if (jsonOut.success) textJsonOk++
                        if (jsonOut.success && jsonOut.inferenceSource == "ON_DEVICE") {
                            textJsonOnDevice++
                            textJsonFallbackPassCalls++
                        }
                        val jsonRaw = jsonOut.rawText?.let { SpikeStats.extractJsonObject(it) }
                        val jsonKeyOrderOk = if (jsonRaw != null) {
                            SpikeStats.hasExpectedKeyOrder(jsonRaw, PromptAndSchemaSot.SCHEMA_KEYS[schemaId].orEmpty())
                        } else {
                            false
                        }
                        samples.add(
                            buildJsonObject {
                                put("phase", "generate_content_json")
                                put("sourcePrimarySchema", schemaId)
                                put("schemaId", schemaId)
                                put("tier", resolvedTier.name)
                                put("callIndex", i)
                                put("success", jsonOut.success)
                                put("inferenceSource", jsonOut.inferenceSource)
                                put("rawJsonExposed", jsonOut.rawText != null)
                                put("keyOrderOk", jsonKeyOrderOk)
                                put("latencyMs", jsonOut.latencyMs)
                                put("errorClass", jsonOut.errorClass ?: "none")
                                put("errorCode", jsonOut.errorCode ?: "none")
                                put("errorMessage", jsonOut.errorMessage ?: "none")
                                put("rootCause", jsonOut.rootCause ?: "none")
                            },
                        )
                    }
                    if (textJsonOk == callsPerSchema && textJsonOnDevice == callsPerSchema) {
                        textJsonFallbackPassed++
                    }
                    metrics["${schemaId}_text_json_passed"] = JsonPrimitive(textJsonOk)
                    metrics["${schemaId}_text_json_onDevice"] = JsonPrimitive(textJsonOnDevice)
                    metrics["${schemaId}_text_json_total"] = JsonPrimitive(callsPerSchema)
                }
            }
        }

        metrics["rawJsonExposedCalls"] = JsonPrimitive(rawJsonExposedCount)
        metrics["keyOrderOkCalls"] = JsonPrimitive(keyOrderOkCount)
        metrics["totalPrimaryCalls"] = JsonPrimitive(totalPrimaryCalls)
        metrics["flatFallbackTested"] = JsonPrimitive(flatFallbackTested)
        metrics["flatFallbackPassed"] = JsonPrimitive(flatFallbackPassed)
        metrics["flatFallbackPassCalls"] = JsonPrimitive(flatFallbackPassCalls)
        metrics["flatFallbackTotalCalls"] = JsonPrimitive(flatFallbackTotalCalls)
        metrics["textJsonFallbackTested"] = JsonPrimitive(textJsonFallbackTested)
        metrics["textJsonFallbackPassed"] = JsonPrimitive(textJsonFallbackPassed)
        metrics["textJsonFallbackPassCalls"] = JsonPrimitive(textJsonFallbackPassCalls)
        metrics["textJsonFallbackTotalCalls"] = JsonPrimitive(textJsonFallbackTotalCalls)
        for ((k, v) in env.pinnedVersions) {
            metrics["pinned_$k"] = JsonPrimitive(v)
        }

        val status = when {
            resolvedTier == L1Tier.NONE -> SpikeStatus.FAIL
            !allSchemasPassed -> SpikeStatus.FAIL
            options.smokeMode -> SpikeStatus.MANUAL_REQUIRED
            else -> SpikeStatus.PASS
        }
        val primary = status == SpikeStatus.PASS

        return SpikeRunRecord(
            spikeId = "S-A2",
            title = "Android @Generable + KSP + generateObject (Pre-decode)",
            category = "android-l1",
            targetDoc = "/docs/spikes/S-A2.md",
            flagName = "spike_s_a2_primary",
            primaryRecommended = primary,
            executionMode = options.executionMode,
            status = status,
            summary = "Resolved tier=${resolvedTier.name}; tested ${PromptAndSchemaSot.PRIMARY_ON_DEVICE_SCHEMAS.size} @Generable schemas x $callsPerSchema calls; allSchemasPassed=$allSchemasPassed, flatFallback=$flatFallbackPassCalls/$flatFallbackTotalCalls, textJsonFallback=${textJsonPassLabel(textJsonFallbackPassCalls, textJsonFallbackTotalCalls)}.",
            passCriterion = "20/20 decode per schema, nested lists & enums accepted, inferenceSource readable, versions pinned in libs.versions.toml.",
            fallbackAction = "Use flat schemas (TriageFlatV1, VerdictFlatV1, O2PhysicalExtractFlatV1) with L0 string validation and generateContent fallback.",
            markerLocations = listOf("00 §6.2", "04 §2.1", "04 §2.2", "04 §5.2.1", "07 §1.4"),
            missingPrerequisites = emptyList(),
            environment = env,
            metrics = metrics,
            rawSamples = samples,
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "sa2-full20",
                    description = "Run full 20 calls per schema (non-smoke) on Xiaomi 15T Pro before l0-freeze-a.",
                    completed = !options.smokeMode && allSchemasPassed,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    private fun textJsonPassLabel(passed: Int, total: Int): String = "$passed/$total"

    suspend fun runSA3(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord =
        runSA3(options, preResolved = null)

    private suspend fun runSA3(
        options: SpikeRunOptions,
        preResolved: ResolvedTierContext?,
    ): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val missing = ArrayList<String>()
        if (!env.firebaseAppInitialized) {
            missing.add("FirebaseApp not initialized (missing local google-services.json)")
        }
        if (missing.isNotEmpty()) {
            return SpikeRunRecord(
                spikeId = "S-A3",
                title = "Android Latency Split, Token Budgets & Quota Codes",
                category = "android-l1",
                targetDoc = "/docs/spikes/S-A3.md",
                flagName = "spike_s_a3_primary",
                primaryRecommended = false,
                executionMode = options.executionMode,
                status = SpikeStatus.UNAVAILABLE,
                summary = "Missing runtime prerequisites: ${missing.joinToString("; ")}.",
                passCriterion = "Stage 2 p95 <= 10 s; output caps computed; l1_deadline_ms = max(30000, 2*p99) per schema; quota codes recorded.",
                fallbackAction = "If Stage 2 p95 > 10 s, set reasoning_word_cap = 30 before R1-E or run Stage 2 on demand only; treat unknown non-BUSY quota errors as long-term.",
                markerLocations = listOf("04 §1.3", "04 §1.4", "04 §1.5", "07 §1.4"),
                missingPrerequisites = missing,
                environment = env,
                metrics = emptyMap(),
                rawSamples = emptyList(),
                manualChecklist = emptyList(),
                startedAtMs = started,
                finishedAtMs = clock.nowElapsedMs(),
            )
        }

        val tierCtx = preResolved ?: resolveTierContext()
        val resolvedTier = tierCtx.cascade.resolvedTier
        val callsPerSchema = if (options.smokeMode) 3 else options.sa3CallsPerSchema
        val stage1Tpl = envProvider.loadPromptTemplate("stage1.txt")
        val stage2Tpl = envProvider.loadPromptTemplate("stage2.txt")
        val b5Tpl = envProvider.loadPromptTemplate("b5.txt")
        val o2Tpl = envProvider.loadPromptTemplate("o2.txt")

        val metrics = linkedMapOf<String, JsonPrimitive>(
            "resolvedTier" to JsonPrimitive(resolvedTier.name),
            "previewStatus" to JsonPrimitive(tierCtx.previewStatus.name),
            "stableStatus" to JsonPrimitive(tierCtx.stableStatus.name),
            "callsPerSchema" to JsonPrimitive(callsPerSchema),
            "smokeMode" to JsonPrimitive(options.smokeMode),
        )
        val samples = ArrayList<JsonObject>()
        var stage2Cap40P95Ms = -1.0
        var stage2Cap30P95Ms = -1.0
        var allCallsSucceeded = resolvedTier != L1Tier.NONE
        var hasZeroSuccessSchema = resolvedTier == L1Tier.NONE
        var usedSchemaFallback = false
        var streamSchemaId = "VerdictV1"
        var burstSchemaId = "TriageV1"
        var burstUsesTextJson = false
        var totalSequentialBusyRetries = 0
        var totalSequentialBusyWaitMs = 0L
        var totalSequentialThrottleEvents = 0
        var totalSequentialThrottleCooldownWaitMs = 0L

        if (resolvedTier == L1Tier.NONE) {
            for (primarySchemaId in PromptAndSchemaSot.PRIMARY_ON_DEVICE_SCHEMAS) {
                metrics["${primarySchemaId}_measured_schema_id"] = JsonPrimitive(primarySchemaId)
                metrics["${primarySchemaId}_measurement_mode"] = JsonPrimitive("none")
                metrics["${primarySchemaId}_success_count"] = JsonPrimitive(0)
                metrics["${primarySchemaId}_total_calls"] = JsonPrimitive(callsPerSchema)
                metrics["${primarySchemaId}_p50_ms"] = JsonPrimitive(-1.0)
                metrics["${primarySchemaId}_p95_ms"] = JsonPrimitive(-1.0)
                metrics["${primarySchemaId}_p99_ms"] = JsonPrimitive(-1.0)
                metrics["${primarySchemaId}_t_session_est_ms"] = JsonPrimitive(-1.0)
                metrics["${primarySchemaId}_max_in_est_tokens"] = JsonPrimitive(0)
                metrics["${primarySchemaId}_recommended_max_output_tokens"] = JsonPrimitive(-1)
                metrics["${primarySchemaId}_recommended_l1_deadline_ms"] = JsonPrimitive(-1L)
            }
        } else {
            val primarySchemas = PromptAndSchemaSot.PRIMARY_ON_DEVICE_SCHEMAS
            for ((schemaIdx, primarySchemaId) in primarySchemas.withIndex()) {
                val latencies = ArrayList<Double>(callsPerSchema)
                val inputTokens = ArrayList<Double>(callsPerSchema)
                val outputTokens = ArrayList<Double>(callsPerSchema)

                val prompt0 = buildPromptForSchema(primarySchemaId, 0, stage1Tpl, stage2Tpl, b5Tpl, o2Tpl)
                val primaryProbeAttempt = runSequentialWithThrottleCooldown(
                    schemaLabel = primarySchemaId,
                    measurementMode = "generateObject",
                    callIndex = 0,
                    tier = resolvedTier,
                    samples = samples,
                ) {
                    l1Driver.runSchemaCall(primarySchemaId, prompt0, resolvedTier, useFlatFallback = false, retryOnBusy = true)
                }
                val firstOut = primaryProbeAttempt.outcome

                var measuredSchemaId = primarySchemaId
                var measurementMode = "generateObject"
                var call0Attempt = primaryProbeAttempt

                if (!firstOut.success && isSchemaArgumentFailure(firstOut)) {
                    usedSchemaFallback = true
                    totalSequentialBusyRetries += primaryProbeAttempt.totalBusyRetries
                    totalSequentialBusyWaitMs += primaryProbeAttempt.totalBusyWaitMs
                    if (primaryProbeAttempt.throttleRetries > 0) {
                        totalSequentialThrottleEvents++
                        totalSequentialThrottleCooldownWaitMs += primaryProbeAttempt.throttleWaitMs
                    }
                    samples.add(
                        buildJsonObject {
                            put("phase", "primary_probe_failed")
                            put("schemaId", primarySchemaId)
                            put("measuredSchemaId", primarySchemaId)
                            put("measurementMode", "generateObject")
                            put("tier", resolvedTier.name)
                            put("callIndex", 0)
                            put("success", false)
                            put("latencyMs", firstOut.latencyMs)
                            put("inputEstTokens", SpikeStats.estimateAndroidTokens(prompt0.length))
                            put("outputChars", effectiveOutputChars(firstOut))
                            put("outputEstTokens", SpikeStats.estimateAndroidTokens(effectiveOutputChars(firstOut)))
                            put("busyRetries", primaryProbeAttempt.totalBusyRetries)
                            put("busyWaitMs", primaryProbeAttempt.totalBusyWaitMs)
                            put("errorClass", firstOut.errorClass ?: "none")
                            put("errorCode", firstOut.errorCode ?: "none")
                            put("errorMessage", firstOut.errorMessage?.take(120) ?: "none")
                        },
                    )
                    val flatId = PromptAndSchemaSot.FLAT_FALLBACK_SCHEMAS[primarySchemaId]
                    if (flatId != null) {
                        val flatProbeAttempt = runSequentialWithThrottleCooldown(
                            schemaLabel = flatId,
                            measurementMode = "generateObject_flat_fallback",
                            callIndex = 0,
                            tier = resolvedTier,
                            samples = samples,
                        ) {
                            l1Driver.runSchemaCall(flatId, prompt0, resolvedTier, useFlatFallback = false, retryOnBusy = true)
                        }
                        val flatOut0 = flatProbeAttempt.outcome
                        if (flatOut0.success || !isSchemaArgumentFailure(flatOut0)) {
                            measuredSchemaId = flatId
                            measurementMode = "generateObject_flat_fallback"
                            call0Attempt = flatProbeAttempt
                        } else {
                            totalSequentialBusyRetries += flatProbeAttempt.totalBusyRetries
                            totalSequentialBusyWaitMs += flatProbeAttempt.totalBusyWaitMs
                            if (flatProbeAttempt.throttleRetries > 0) {
                                totalSequentialThrottleEvents++
                                totalSequentialThrottleCooldownWaitMs += flatProbeAttempt.throttleWaitMs
                            }
                            samples.add(
                                buildJsonObject {
                                    put("phase", "flat_probe_failed")
                                    put("schemaId", primarySchemaId)
                                    put("measuredSchemaId", flatId)
                                    put("measurementMode", "generateObject_flat_fallback")
                                    put("tier", resolvedTier.name)
                                    put("callIndex", 0)
                                    put("success", false)
                                    put("latencyMs", flatOut0.latencyMs)
                                    put("inputEstTokens", SpikeStats.estimateAndroidTokens(prompt0.length))
                                    put("outputChars", effectiveOutputChars(flatOut0))
                                    put("outputEstTokens", SpikeStats.estimateAndroidTokens(effectiveOutputChars(flatOut0)))
                                    put("busyRetries", flatProbeAttempt.totalBusyRetries)
                                    put("busyWaitMs", flatProbeAttempt.totalBusyWaitMs)
                                    put("errorClass", flatOut0.errorClass ?: "none")
                                    put("errorCode", flatOut0.errorCode ?: "none")
                                    put("errorMessage", flatOut0.errorMessage?.take(120) ?: "none")
                                },
                            )
                            measuredSchemaId = "${primarySchemaId}_text_json"
                            measurementMode = "generateContent_json"
                            call0Attempt = runSequentialWithThrottleCooldown(
                                schemaLabel = measuredSchemaId,
                                measurementMode = measurementMode,
                                callIndex = 0,
                                tier = resolvedTier,
                                samples = samples,
                            ) {
                                l1Driver.runTextJsonFallbackCall(primarySchemaId, prompt0, resolvedTier, retryOnBusy = true)
                            }
                        }
                    } else {
                        measuredSchemaId = "${primarySchemaId}_text_json"
                        measurementMode = "generateContent_json"
                        call0Attempt = runSequentialWithThrottleCooldown(
                            schemaLabel = measuredSchemaId,
                            measurementMode = measurementMode,
                            callIndex = 0,
                            tier = resolvedTier,
                            samples = samples,
                        ) {
                            l1Driver.runTextJsonFallbackCall(primarySchemaId, prompt0, resolvedTier, retryOnBusy = true)
                        }
                    }
                }

                if (primarySchemaId == "VerdictV1" && measurementMode == "generateObject_flat_fallback") {
                    streamSchemaId = measuredSchemaId
                }
                if (primarySchemaId == "TriageV1") {
                    if (measurementMode == "generateObject_flat_fallback") {
                        burstSchemaId = measuredSchemaId
                    } else if (measurementMode == "generateContent_json") {
                        burstSchemaId = "TriageV1"
                        burstUsesTextJson = true
                    }
                }

                for (i in 0 until callsPerSchema) {
                    val prompt = if (i == 0) prompt0 else buildPromptForSchema(primarySchemaId, i, stage1Tpl, stage2Tpl, b5Tpl, o2Tpl)
                    val attempt = if (i == 0) {
                        call0Attempt
                    } else if (measurementMode == "generateContent_json") {
                        runSequentialWithThrottleCooldown(
                            schemaLabel = measuredSchemaId,
                            measurementMode = measurementMode,
                            callIndex = i,
                            tier = resolvedTier,
                            samples = samples,
                        ) {
                            l1Driver.runTextJsonFallbackCall(primarySchemaId, prompt, resolvedTier, retryOnBusy = true)
                        }
                    } else {
                        runSequentialWithThrottleCooldown(
                            schemaLabel = measuredSchemaId,
                            measurementMode = measurementMode,
                            callIndex = i,
                            tier = resolvedTier,
                            samples = samples,
                        ) {
                            l1Driver.runSchemaCall(measuredSchemaId, prompt, resolvedTier, useFlatFallback = false, retryOnBusy = true)
                        }
                    }

                    val out = attempt.outcome
                    totalSequentialBusyRetries += attempt.totalBusyRetries
                    totalSequentialBusyWaitMs += attempt.totalBusyWaitMs
                    if (attempt.throttleRetries > 0) {
                        totalSequentialThrottleEvents++
                        totalSequentialThrottleCooldownWaitMs += attempt.throttleWaitMs
                    }
                    val outChars = effectiveOutputChars(out)
                    val outEstTokens = SpikeStats.estimateAndroidTokens(outChars)

                    if (out.success) {
                        latencies.add(out.latencyMs.toDouble())
                        inputTokens.add(SpikeStats.estimateAndroidTokens(prompt.length).toDouble())
                        outputTokens.add(outEstTokens.toDouble())
                    } else {
                        allCallsSucceeded = false
                    }

                    samples.add(
                        buildJsonObject {
                            put("phase", "sequential")
                            put("schemaId", primarySchemaId)
                            put("measuredSchemaId", measuredSchemaId)
                            put("measurementMode", measurementMode)
                            put("tier", resolvedTier.name)
                            put("callIndex", i)
                            put("success", out.success)
                            put("latencyMs", out.latencyMs)
                            put("inputEstTokens", SpikeStats.estimateAndroidTokens(prompt.length))
                            put("outputChars", outChars)
                            put("outputEstTokens", outEstTokens)
                            put("busyRetries", attempt.totalBusyRetries)
                            put("busyWaitMs", attempt.totalBusyWaitMs)
                            put("throttleCooldownRetries", attempt.throttleRetries)
                            put("throttleCooldownWaitMs", attempt.throttleWaitMs)
                            put("errorClass", out.errorClass ?: "none")
                            put("errorCode", out.errorCode ?: "none")
                            put("errorMessage", out.errorMessage?.take(120) ?: "none")
                        },
                    )
                }

                val successCount = latencies.size
                if (successCount == 0) {
                    hasZeroSuccessSchema = true
                }
                val p50 = if (successCount == 0) -1.0 else SpikeStats.round2(SpikeStats.percentile(latencies, 0.50))
                val p95 = if (successCount == 0) -1.0 else SpikeStats.round2(SpikeStats.percentile(latencies, 0.95))
                val p99 = if (successCount == 0) -1.0 else SpikeStats.round2(SpikeStats.percentile(latencies, 0.99))
                val tailMedian = if (latencies.size > 1) SpikeStats.median(latencies.drop(1)) else latencies.firstOrNull() ?: 0.0
                val tSessionEst = if (successCount == 0) -1.0 else SpikeStats.round2(maxOf(0.0, latencies.first() - tailMedian))
                val p95OutTok = if (successCount == 0) 0.0 else SpikeStats.percentile(outputTokens, 0.95)
                val maxInTok = if (successCount == 0) 0 else (inputTokens.maxOrNull() ?: 0.0).toInt()
                val recommendedOutCap = if (successCount == 0) -1 else SpikeStats.computeAndroidOutputCap(p95OutTok)
                val recommendedDeadlineMs = if (successCount == 0) -1L else SpikeStats.computeAndroidDeadlineMs(SpikeStats.percentile(latencies, 0.99))

                metrics["${primarySchemaId}_measured_schema_id"] = JsonPrimitive(measuredSchemaId)
                metrics["${primarySchemaId}_measurement_mode"] = JsonPrimitive(measurementMode)
                metrics["${primarySchemaId}_success_count"] = JsonPrimitive(successCount)
                metrics["${primarySchemaId}_total_calls"] = JsonPrimitive(callsPerSchema)
                metrics["${primarySchemaId}_p50_ms"] = JsonPrimitive(p50)
                metrics["${primarySchemaId}_p95_ms"] = JsonPrimitive(p95)
                metrics["${primarySchemaId}_p99_ms"] = JsonPrimitive(p99)
                metrics["${primarySchemaId}_t_session_est_ms"] = JsonPrimitive(tSessionEst)
                metrics["${primarySchemaId}_max_in_est_tokens"] = JsonPrimitive(maxInTok)
                metrics["${primarySchemaId}_recommended_max_output_tokens"] = JsonPrimitive(recommendedOutCap)
                metrics["${primarySchemaId}_recommended_l1_deadline_ms"] = JsonPrimitive(recommendedDeadlineMs)

                if (primarySchemaId == "VerdictV1") stage2Cap40P95Ms = p95
                if (primarySchemaId == "VerdictV1_cap30") stage2Cap30P95Ms = p95

                if (schemaIdx < primarySchemas.lastIndex) {
                    benchmarkDelayFn(INTER_SCHEMA_COOLDOWN_MS)
                }
            }

            metrics["sequential_busy_retries"] = JsonPrimitive(totalSequentialBusyRetries)
            metrics["sequential_busy_wait_ms"] = JsonPrimitive(totalSequentialBusyWaitMs)
            metrics["sequential_throttle_events"] = JsonPrimitive(totalSequentialThrottleEvents)
            metrics["sequential_throttle_cooldown_wait_ms"] = JsonPrimitive(totalSequentialThrottleCooldownWaitMs)

            // Optional streaming prefill probe for t_prefill / t_decode split on resolvedTier
            benchmarkDelayFn(INTER_SCHEMA_COOLDOWN_MS)
            val streamPrompt = buildPromptForSchema("VerdictV1", 0, stage1Tpl, stage2Tpl, b5Tpl, o2Tpl)
            var streamSample = l1Driver.measureStreamingFirstToken(streamSchemaId, streamPrompt, resolvedTier)
            var streamCooldownRetries = 0
            var streamCooldownWaitMs = 0L
            for (cooldownIdx in SEQUENTIAL_THROTTLE_COOLDOWNS_MS.indices) {
                val cur = streamSample ?: break
                if (cur.success || !isTransientBusyStream(cur)) break
                val waitMs = SEQUENTIAL_THROTTLE_COOLDOWNS_MS[cooldownIdx]
                streamCooldownRetries++
                streamCooldownWaitMs += waitMs
                benchmarkDelayFn(waitMs)
                streamSample = l1Driver.measureStreamingFirstToken(streamSchemaId, streamPrompt, resolvedTier)
            }
            if (streamSample != null) {
                val decodeMs = if (!streamSample.success || streamSample.timeToFirstTokenMs < 0L) {
                    -1L
                } else {
                    maxOf(0L, streamSample.totalMs - streamSample.timeToFirstTokenMs)
                }
                metrics["stream_schema_id"] = JsonPrimitive(streamSchemaId)
                metrics["stream_success"] = JsonPrimitive(streamSample.success)
                metrics["stream_t_prefill_ms"] = JsonPrimitive(streamSample.timeToFirstTokenMs)
                metrics["stream_total_ms"] = JsonPrimitive(streamSample.totalMs)
                metrics["stream_decode_ms"] = JsonPrimitive(decodeMs)
                metrics["stream_output_chars"] = JsonPrimitive(streamSample.outputChars)
                metrics["stream_inference_source"] = JsonPrimitive(streamSample.inferenceSource)
                metrics["stream_busy_retries"] = JsonPrimitive(streamSample.busyRetries)
                metrics["stream_throttle_cooldown_retries"] = JsonPrimitive(streamCooldownRetries)
                metrics["stream_error_class"] = JsonPrimitive(streamSample.errorClass ?: "none")
                metrics["stream_error_code"] = JsonPrimitive(streamSample.errorCode ?: "none")
                metrics["stream_error_message"] = JsonPrimitive(streamSample.errorMessage?.take(200) ?: "none")
                samples.add(
                    buildJsonObject {
                        put("phase", "streaming_probe")
                        put("schemaId", streamSchemaId)
                        put("tier", resolvedTier.name)
                        put("success", streamSample.success)
                        put("timeToFirstTokenMs", streamSample.timeToFirstTokenMs)
                        put("totalMs", streamSample.totalMs)
                        put("decodeMs", decodeMs)
                        put("outputChars", streamSample.outputChars)
                        put("inferenceSource", streamSample.inferenceSource)
                        put("busyRetries", streamSample.busyRetries)
                        put("busyWaitMs", streamSample.busyWaitMs)
                        put("throttleCooldownRetries", streamCooldownRetries)
                        put("throttleCooldownWaitMs", streamCooldownWaitMs)
                        put("errorClass", streamSample.errorClass ?: "none")
                        put("errorCode", streamSample.errorCode ?: "none")
                        put("errorMessage", streamSample.errorMessage?.take(200) ?: "none")
                    },
                )
            }

            // Optional 200-call quota burst on resolvedTier (no retry/backoff so raw BUSY/quota codes are captured)
            val observedQuotaCodes = LinkedHashSet<String>()
            var burstSuccessCount = 0
            var burstFailureCount = 0
            if (options.includeQuotaBurst) {
                val burstPrompt = SpikeFixtures.stage1PromptSample(10, stage1Tpl)
                for (b in 0 until options.sa3BurstCalls) {
                    val out = if (burstUsesTextJson) {
                        l1Driver.runTextJsonFallbackCall(burstSchemaId, burstPrompt, resolvedTier, retryOnBusy = false)
                    } else {
                        l1Driver.runSchemaCall(burstSchemaId, burstPrompt, resolvedTier, useFlatFallback = false, retryOnBusy = false)
                    }
                    if (out.success) {
                        burstSuccessCount++
                    } else {
                        burstFailureCount++
                        observedQuotaCodes.add("${out.errorClass ?: "Err"}:${out.errorCode ?: out.errorMessage ?: "unknown"}")
                    }
                }
                metrics["quotaBurstCalls"] = JsonPrimitive(options.sa3BurstCalls)
                metrics["quotaBurstSchemaId"] = JsonPrimitive(burstSchemaId)
                metrics["quotaBurstSuccessCount"] = JsonPrimitive(burstSuccessCount)
                metrics["quotaBurstFailureCount"] = JsonPrimitive(burstFailureCount)
                metrics["observedQuotaCodes"] = JsonPrimitive(observedQuotaCodes.joinToString("; ").ifEmpty { "none_triggered" })
            }
        }

        val reasoningCapRecommended = when {
            stage2Cap40P95Ms < 0.0 -> -1
            stage2Cap40P95Ms > 10_000.0 -> 30
            else -> 40
        }
        metrics["recommended_reasoning_word_cap"] = JsonPrimitive(reasoningCapRecommended)
        metrics["usedSchemaFallback"] = JsonPrimitive(usedSchemaFallback)

        val status = when {
            resolvedTier == L1Tier.NONE || hasZeroSuccessSchema || !allCallsSucceeded || stage2Cap40P95Ms < 0.0 -> SpikeStatus.FAIL
            stage2Cap40P95Ms > 10_000.0 -> SpikeStatus.FAIL
            options.smokeMode || !options.includeQuotaBurst -> SpikeStatus.MANUAL_REQUIRED
            else -> SpikeStatus.PASS
        }
        // Spec 04 §1.5 & 07 §1.4: spike_s_a3_primary reflects S-A3's Stage 2 latency / reasoning_word_cap=40 decision,
        // independent of S-A2's schema fallback flag (usedSchemaFallback).
        val primary = status == SpikeStatus.PASS && reasoningCapRecommended == 40

        return SpikeRunRecord(
            spikeId = "S-A3",
            title = "Android Latency Split, Token Budgets & Quota Codes",
            category = "android-l1",
            targetDoc = "/docs/spikes/S-A3.md",
            flagName = "spike_s_a3_primary",
            primaryRecommended = primary,
            executionMode = options.executionMode,
            status = status,
            summary = "Resolved tier=${resolvedTier.name}; VerdictV1 p95=$stage2Cap40P95Ms ms (cap30 p95=$stage2Cap30P95Ms ms); recommended reasoning_word_cap=$reasoningCapRecommended; usedSchemaFallback=$usedSchemaFallback.",
            passCriterion = "Stage 2 p95 <= 10 s; output caps computed; l1_deadline_ms = max(30000, 2*p99); quota codes recorded.",
            fallbackAction = "If p95 > 10 s, switch to reasoning_word_cap = 30 before R1-E or on-demand Stage 2; treat non-BUSY quota errors as long-term.",
            markerLocations = listOf("04 §1.3", "04 §1.4", "04 §1.5", "07 §1.4"),
            missingPrerequisites = emptyList(),
            environment = env,
            metrics = metrics,
            rawSamples = samples,
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "sa3-quota-burst",
                    description = "Run 200 back-to-back calls on Xiaomi 15T Pro to capture BUSY and daily/battery quota error codes.",
                    completed = options.includeQuotaBurst,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    suspend fun runSA4(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val cases = SpikeFixtures.o2TestCases()
        val samples = ArrayList<JsonObject>(cases.size + 1)

        var anglePopulatedCount = 0
        var cornerPointsPopulatedCount = 0
        var cleanAccepted = 0
        var cleanRejected = 0
        var cleanCorrect = 0
        var tiltedRejected = 0
        var shortAccepted = 0
        var shortIqrSkipped = 0
        var ocrFailures = 0

        for (tc in cases) {
            val ocr = ocrDriver.recognizeTableCase(tc)
            if (!ocr.success) {
                ocrFailures++
                samples.add(
                    buildJsonObject {
                        put("caseId", tc.id)
                        put("category", tc.category.name)
                        put("success", false)
                        put("error", ocr.errorMessage ?: "ocr_failed")
                    },
                )
                continue
            }
            if (ocr.angleFieldPopulated) anglePopulatedCount++
            if (ocr.cornerPointsPopulated) cornerPointsPopulatedCount++

            val res = O2Geometry.runSelectRowPipeline(ocr, tc.hasTwoRowHeader, tc.targetRowIndex)
            when (tc.category) {
                O2PhotoCategory.CLEAN_TABLE -> {
                    if (res.gate.accepted) {
                        cleanAccepted++
                        if (norm(res.evidenceString).text == norm(tc.expectedEvidenceString).text) {
                            cleanCorrect++
                        }
                    } else {
                        cleanRejected++
                    }
                }
                O2PhotoCategory.CAPTURE_GATE_TILTED -> {
                    if (!res.gate.accepted) tiltedRejected++
                }
                O2PhotoCategory.SHORT_TABLE -> {
                    if (res.gate.accepted) shortAccepted++
                    if (res.gate.iqrSkipped) shortIqrSkipped++
                }
            }
            samples.add(
                buildJsonObject {
                    put("caseId", tc.id)
                    put("category", tc.category.name)
                    put("accepted", res.gate.accepted)
                    put("iqrSkipped", res.gate.iqrSkipped)
                    put("qualifyingLines", res.gate.qualifyingLineCount)
                    put("iqrDeg", res.gate.iqrDeg ?: -1.0)
                    put("medianAngleDeg", res.gate.medianAngleDeg)
                    put("evidenceString", res.evidenceString)
                    put("expected", tc.expectedEvidenceString)
                },
            )
        }

        val pdfProbe = ocrDriver.probePdfRendererTextApi()
        samples.add(
            buildJsonObject {
                put("caseId", "pdf-renderer-probe")
                put("sdkInt", pdfProbe.sdkInt)
                put("pdfOpened", pdfProbe.pdfOpened)
                put("textApiMethodFound", pdfProbe.textApiMethodFound)
                put("extractedTextNonEmpty", pdfProbe.extractedTextNonEmpty)
                put("notes", pdfProbe.notes)
            },
        )

        val selectRowAccuracy = cleanCorrect.toDouble() / 10.0
        val passed = ocrFailures == 0 &&
            selectRowAccuracy >= 0.90 &&
            tiltedRejected >= 5 &&
            cleanRejected <= 1 &&
            shortAccepted == 4 &&
            shortIqrSkipped == 4 &&
            (anglePopulatedCount > 0 || cornerPointsPopulatedCount > 0)

        val primary = passed && anglePopulatedCount == cases.size && pdfProbe.textApiMethodFound

        return SpikeRunRecord(
            spikeId = "S-A4",
            title = "Android Bundled ML Kit OCR, Capture Gate, Select-Row & PdfRenderer (Pre-decode)",
            category = "android-ocr",
            targetDoc = "/docs/spikes/S-A4.md",
            flagName = "spike_s_a4_primary",
            primaryRecommended = primary,
            executionMode = options.executionMode,
            status = if (passed) SpikeStatus.PASS else SpikeStatus.FAIL,
            summary = "Select-row accuracy=${SpikeStats.round2(selectRowAccuracy)} ($cleanCorrect/10), tiltedRejected=$tiltedRejected/6, cleanRejected=$cleanRejected/10, shortAccepted=$shortAccepted/4, anglePopulated=$anglePopulatedCount/${cases.size}, pdfTextApi=${pdfProbe.textApiMethodFound}.",
            passCriterion = "OCR offline; Select-row accuracy >= 0.90 on 10 tables (>= 3 two-row headers); 3-deg IQR rejects >= 5/6 tilted & <= 1/10 clean; 4/4 short tables skip IQR and pass; angle or cornerPoints populated; PdfRenderer text recorded.",
            fallbackAction = "Raise IQR threshold in 0.5-deg steps up to 4.5 deg if clean rejected > 1; deskew from cornerPoints if angle missing; render PDF pages to Bitmap + ML Kit OCR if PdfRenderer text API absent.",
            markerLocations = listOf("06 §3.1", "06 §3.8", "07 §1.4"),
            missingPrerequisites = emptyList(),
            environment = env,
            metrics = linkedMapOf(
                "selectRowAccuracy" to JsonPrimitive(SpikeStats.round2(selectRowAccuracy)),
                "cleanCorrect" to JsonPrimitive(cleanCorrect),
                "cleanAccepted" to JsonPrimitive(cleanAccepted),
                "cleanRejected" to JsonPrimitive(cleanRejected),
                "tiltedRejected" to JsonPrimitive(tiltedRejected),
                "shortAccepted" to JsonPrimitive(shortAccepted),
                "shortIqrSkipped" to JsonPrimitive(shortIqrSkipped),
                "anglePopulatedCount" to JsonPrimitive(anglePopulatedCount),
                "cornerPointsPopulatedCount" to JsonPrimitive(cornerPointsPopulatedCount),
                "pdfTextApiFound" to JsonPrimitive(pdfProbe.textApiMethodFound),
                "pdfExtractedNonEmpty" to JsonPrimitive(pdfProbe.extractedTextNonEmpty),
            ),
            rawSamples = samples,
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "sa4-real-photos",
                    description = "Run MS-O2 30 printed photos + 6 capture-gate + 4 short-table photos on physical Xiaomi 15T Pro camera before Phase 1 O2 evaluation.",
                    completed = false,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    suspend fun runSA5(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord =
        runSA5(options, preResolved = null)

    private suspend fun runSA5(
        options: SpikeRunOptions,
        preResolved: ResolvedTierContext?,
    ): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val classAudit = l1Driver.inspectLinkedFirebaseClasses()
        val coreL0Smoke = verifyCoreL0SsotAndPrompts()

        val (seeds, queries) = SpikeFixtures.ftsSeedsAndQueries()
        val ftsOutcome = ftsDriver.runRoomFts4Probe(seeds, queries)

        val netBefore = envProvider.readUidNetworkBytes()
        val aiReady = env.firebaseAppInitialized
        var tierCtx: ResolvedTierContext? = null
        var l1CallOutcome: L1SpikeCallOutcome? = null
        if (aiReady) {
            tierCtx = preResolved ?: resolveTierContext()
            val resolvedTier = tierCtx.cascade.resolvedTier
            if (resolvedTier != L1Tier.NONE) {
                val stage1Tpl = envProvider.loadPromptTemplate("stage1.txt")
                val prompt = SpikeFixtures.stage1PromptSample(10, stage1Tpl)
                l1CallOutcome = l1Driver.runSchemaCall("TriageFlatV1", prompt, resolvedTier, useFlatFallback = false)
            }
        }
        val netAfter = envProvider.readUidNetworkBytes()
        val txDelta = if (netBefore != null && netAfter != null) netAfter.uidTxBytes - netBefore.uidTxBytes else -1L
        val rxDelta = if (netBefore != null && netAfter != null) netAfter.uidRxBytes - netBefore.uidRxBytes else -1L
        val zeroTrafficDuringRun = (txDelta == 0L && rxDelta == 0L) || (netBefore == null && options.executionMode == ExecutionMode.MOCKED_CONTRACT_TEST)

        val resolvedTier = tierCtx?.cascade?.resolvedTier ?: L1Tier.NONE
        val noForbiddenClasses = classAudit.forbiddenNetworkClassesFound.isEmpty() && classAudit.debugClassesFound.isEmpty()
        val ftsOk = ftsOutcome.success && ftsOutcome.queriesMatched == queries.size
        val l1Ok = resolvedTier != L1Tier.NONE && l1CallOutcome?.let { it.success && it.inferenceSource == "ON_DEVICE" } == true

        val status = when {
            !noForbiddenClasses || !ftsOk || !coreL0Smoke.ok -> SpikeStatus.FAIL
            !aiReady -> SpikeStatus.UNAVAILABLE
            l1Ok && zeroTrafficDuringRun -> SpikeStatus.PASS
            else -> SpikeStatus.FAIL
        }

        val missing = ArrayList<String>()
        if (!aiReady) missing.add("FirebaseApp not initialized (missing local google-services.json for ONLY_ON_DEVICE call)")

        val l1ErrorSummary = when {
            !aiReady -> "none"
            resolvedTier == L1Tier.NONE -> "No on-device tier resolved (PREVIEW and STABLE unavailable)"
            else -> l1CallOutcome?.errorMessage ?: "none"
        }

        return SpikeRunRecord(
            spikeId = "S-A5",
            title = "Android bundledSample Zero-Network Contract & Room @Fts4",
            category = "android-platform",
            targetDoc = "/docs/spikes/S-A5.md",
            flagName = "spike_s_a5_primary",
            primaryRecommended = status == SpikeStatus.PASS,
            executionMode = options.executionMode,
            status = status,
            summary = "resolvedTier=${resolvedTier.name}, coreL0=${coreL0Smoke.ok}, forbiddenClasses=${classAudit.forbiddenNetworkClassesFound.size}, debugClasses=${classAudit.debugClassesFound.size}, fts4=${ftsOutcome.queriesMatched}/${queries.size}, l1OnDevice=$l1Ok, netDeltaTx=$txDelta, netDeltaRx=$rxDelta.",
            passCriterion = "ONLY_ON_DEVICE call succeeds offline without App Check/Auth; zero outbound network bytes/classes; Room @Fts4 returns 20/20 query matches.",
            fallbackAction = "Any outbound connection is a blocking defect; FTS4 failure falls back to BM25 over plain Room table in memory.",
            markerLocations = listOf("00 §5 D-18", "04 §5.2.3", "06 §3.1", "06 §3.2", "07 §1.4"),
            missingPrerequisites = missing,
            environment = env,
            metrics = linkedMapOf(
                "resolvedTier" to JsonPrimitive(resolvedTier.name),
                "previewStatus" to JsonPrimitive((tierCtx?.previewStatus ?: OnDeviceAvailability.UNAVAILABLE).name),
                "stableStatus" to JsonPrimitive((tierCtx?.stableStatus ?: OnDeviceAvailability.UNAVAILABLE).name),
                "coreL0SsotOk" to JsonPrimitive(coreL0Smoke.ok),
                "promptCountVerified" to JsonPrimitive(coreL0Smoke.promptCount),
                "forbiddenNetworkClassCount" to JsonPrimitive(classAudit.forbiddenNetworkClassesFound.size),
                "debugClassCount" to JsonPrimitive(classAudit.debugClassesFound.size),
                "fts4Driver" to JsonPrimitive(ftsOutcome.driverName),
                "fts4Matched" to JsonPrimitive(ftsOutcome.queriesMatched),
                "fts4Total" to JsonPrimitive(queries.size),
                "l1OnDeviceSuccess" to JsonPrimitive(l1Ok),
                "uidTxDeltaBytes" to JsonPrimitive(txDelta),
                "uidRxDeltaBytes" to JsonPrimitive(rxDelta),
            ),
            rawSamples = listOf(
                buildJsonObject {
                    put("resolvedTier", resolvedTier.name)
                    put("forbiddenNetworkClasses", classAudit.forbiddenNetworkClassesFound.joinToString(","))
                    put("debugClasses", classAudit.debugClassesFound.joinToString(","))
                    put("ftsError", ftsOutcome.errorMessage ?: "none")
                    put("l1Error", l1ErrorSummary)
                    put("coreL0Detail", coreL0Smoke.detail)
                },
            ),
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "sa5-pcapdroid-airplane",
                    description = "Capture full session with PCAPdroid + adb shell dumpsys netstats in Airplane Mode and with Wi-Fi ON (zero DNS/TCP/QUIC).",
                    completed = false,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    suspend fun runSRPAndroidBoundary(options: SpikeRunOptions = SpikeRunOptions()): SpikeRunRecord {
        val started = clock.nowElapsedMs()
        val env = envProvider.inspectEnvironment()
        val classAudit = l1Driver.inspectLinkedFirebaseClasses()
        val bomOk = compareSemverAtLeast(env.pinnedVersions["firebaseBom"] ?: "0.0.0", "34.14.0")
        val noAppCheckInBundledSample = !classAudit.appCheckCorePresent && classAudit.debugClassesFound.isEmpty()

        val status = if (bomOk && noAppCheckInBundledSample) {
            SpikeStatus.PASS
        } else {
            SpikeStatus.FAIL
        }

        return SpikeRunRecord(
            spikeId = "S-RP",
            title = "Android bundledSample Replay-Protection Boundary Verification",
            category = "android-platform",
            targetDoc = "/docs/spikes/S-RP.md",
            flagName = "spike_s_rp_primary",
            primaryRecommended = status == SpikeStatus.PASS,
            executionMode = options.executionMode,
            status = status,
            summary = "Firebase BoM=${env.pinnedVersions["firebaseBom"]} (>= 34.14.0: $bomOk); bundledSample omits App Check & Play Integrity ($noAppCheckInBundledSample) per 04 §5.2.3 & 05 §4.3.1.",
            passCriterion = "Firebase BoM >= 34.14.0 pinned; bundledSample excludes App Check / debug providers and makes zero cloud AI Logic calls.",
            fallbackAction = "Cloud App Check replay protection on Android applies only if a networked flavor is ever introduced.",
            markerLocations = listOf("00 §6.2", "04 §5.2.3", "05 §4.3.1", "07 §1.3", "07 §1.7"),
            missingPrerequisites = emptyList(),
            environment = env,
            metrics = linkedMapOf(
                "firebaseBomPinned" to JsonPrimitive(env.pinnedVersions["firebaseBom"] ?: "unknown"),
                "bomMeetsMinimum34_14_0" to JsonPrimitive(bomOk),
                "appCheckCorePresent" to JsonPrimitive(classAudit.appCheckCorePresent),
                "debugClassesCount" to JsonPrimitive(classAudit.debugClassesFound.size),
            ),
            rawSamples = emptyList(),
            manualChecklist = listOf(
                SpikeManualStepItem(
                    id = "srp-web-ios",
                    description = "Cloud limited-use App Check token tests for S-RP execute on Web and iOS clients; Android bundledSample is offline-only.",
                    completed = true,
                ),
            ),
            startedAtMs = started,
            finishedAtMs = clock.nowElapsedMs(),
        )
    }

    private fun verifyCoreL0SsotAndPrompts(): CoreL0SmokeOutcome {
        return try {
            val normalized = norm("TNF\u03B1 reduced by 12% in trial [1].").text
            val sanitized = sanitizeText("Mean mortality was 23% across cohorts.")
            val tokens = tokBM25("Mean mortality was 23% across cohorts.")
            val manifest = envProvider.verifyPromptManifest()
            val ok = normalized.contains("TNF") &&
                sanitized.tier == SanitizeTier.CLEAN &&
                tokens.isNotEmpty() &&
                manifest.size == PromptAndSchemaSot.PROMPT_FILES.size
            CoreL0SmokeOutcome(
                ok = ok,
                promptCount = manifest.size,
                detail = "normLen=${normalized.length}, tokens=${tokens.size}, prompts=${manifest.size}",
            )
        } catch (e: Throwable) {
            CoreL0SmokeOutcome(ok = false, promptCount = 0, detail = "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun buildPromptForSchema(
        schemaId: String,
        index: Int,
        stage1Tpl: String,
        stage2Tpl: String,
        b5Tpl: String,
        o2Tpl: String,
    ): String = when (schemaId) {
        "TriageV1", "TriageFlatV1" -> SpikeFixtures.stage1PromptSample(index, stage1Tpl)
        "VerdictV1", "VerdictFlatV1" -> SpikeFixtures.stage2PromptSample(index, stage2Tpl, wordCap = 40)
        "VerdictV1_cap30" -> SpikeFixtures.stage2PromptSample(index, stage2Tpl, wordCap = 30)
        "VerdictV1_cap20" -> SpikeFixtures.stage2PromptSample(index, stage2Tpl, wordCap = 20)
        "B5CheckV1" -> SpikeFixtures.b5PromptSample(index, b5Tpl)
        "O2PhysicalExtractV1", "O2PhysicalExtractFlatV1" -> SpikeFixtures.o2PromptSample(index, o2Tpl)
        else -> SpikeFixtures.stage1PromptSample(index, stage1Tpl)
    }

    private fun compareSemverAtLeast(actual: String, minimum: String): Boolean {
        val a = actual.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val m = minimum.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, m.size)) {
            val av = a.getOrElse(i) { 0 }
            val mv = m.getOrElse(i) { 0 }
            if (av > mv) return true
            if (av < mv) return false
        }
        return true
    }

    private data class ResolvedTierContext(
        val cascade: TierCascadeProbeResult,
        val previewStatus: OnDeviceAvailability,
        val stableStatus: OnDeviceAvailability,
    )

    private data class CoreL0SmokeOutcome(
        val ok: Boolean,
        val promptCount: Int,
        val detail: String,
    )
}
