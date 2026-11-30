package app.toulmin.l1

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.type.JsonSchema
import com.google.firebase.ai.type.PublicPreviewAPI
import app.toulmin.l1.schema.AltSourcesV1
import app.toulmin.l1.schema.B5CheckV1
import app.toulmin.l1.schema.O2PhysicalExtractFlatV1
import app.toulmin.l1.schema.O2PhysicalExtractV1
import app.toulmin.l1.schema.TriageFlatV1
import app.toulmin.l1.schema.TriageV1
import app.toulmin.l1.schema.VerdictFlatV1
import app.toulmin.l1.schema.VerdictV1
import app.toulmin.l1.schema.VerdictV1_cap20
import app.toulmin.l1.schema.VerdictV1_cap30
import app.toulmin.l1.schema.firebaseAISchema
import app.toulmin.spikes.BaseModelProbeResult
import app.toulmin.spikes.L1SpikeCallOutcome
import app.toulmin.spikes.L1SpikeDriver
import app.toulmin.spikes.L1StreamTimingOutcome
import app.toulmin.spikes.L1Tier
import app.toulmin.spikes.LinkedClassAudit
import app.toulmin.spikes.OnDeviceAvailability
import app.toulmin.spikes.PromptAndSchemaSot
import app.toulmin.spikes.SpikeStats
import app.toulmin.spikes.TierCascadeProbeResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

internal object SchemaJsonDecoder {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun decodeAndCanonicalize(schemaId: String, rawText: String): Result<String> = runCatching {
        val extracted = SpikeStats.extractJsonObject(rawText)
            ?: throw IllegalArgumentException("No balanced JSON object in generateContent output")
        when (schemaId) {
            "TriageV1" -> json.encodeToString(json.decodeFromString<TriageV1>(extracted))
            "TriageFlatV1" -> json.encodeToString(json.decodeFromString<TriageFlatV1>(extracted))
            "VerdictV1" -> json.encodeToString(json.decodeFromString<VerdictV1>(extracted))
            "VerdictV1_cap30" -> json.encodeToString(json.decodeFromString<VerdictV1_cap30>(extracted))
            "VerdictV1_cap20" -> json.encodeToString(json.decodeFromString<VerdictV1_cap20>(extracted))
            "VerdictFlatV1" -> json.encodeToString(json.decodeFromString<VerdictFlatV1>(extracted))
            "B5CheckV1" -> json.encodeToString(json.decodeFromString<B5CheckV1>(extracted))
            "O2PhysicalExtractV1" -> json.encodeToString(json.decodeFromString<O2PhysicalExtractV1>(extracted))
            "O2PhysicalExtractFlatV1" -> json.encodeToString(json.decodeFromString<O2PhysicalExtractFlatV1>(extracted))
            "AltSourcesV1" -> json.encodeToString(json.decodeFromString<AltSourcesV1>(extracted))
            else -> throw IllegalArgumentException("Unknown schemaId: $schemaId")
        }
    }
}

@OptIn(PublicPreviewAPI::class)
class AndroidL1Bridge(private val context: Context) : L1SpikeDriver {
    private val json = Json { encodeDefaults = true }

    private fun hasFirebaseApp(): Boolean =
        runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    private fun logL1Failure(
        schemaId: String,
        tier: L1Tier,
        mode: String,
        errorClass: String?,
        errorCode: String?,
        errorMessage: String?,
        rootCause: String?,
    ) {
        Log.w(
            "ToulminL1",
            "L1 failure schema=$schemaId tier=${tier.name} mode=$mode " +
                "errorClass=${errorClass ?: "none"} code=${errorCode ?: "none"} " +
                "message=${errorMessage ?: "none"} cause=${rootCause ?: "none"}",
        )
    }

    override fun isFirebaseInitialized(): Boolean = hasFirebaseApp()

    override suspend fun checkStatus(tier: L1Tier): OnDeviceAvailability {
        if (!hasFirebaseApp() || tier == L1Tier.NONE) return OnDeviceAvailability.UNAVAILABLE
        return OnDeviceModels.checkStatus(tier)
    }

    override suspend fun resolveTierCascade(): TierCascadeProbeResult {
        if (!hasFirebaseApp()) {
            return TierCascadeProbeResult(
                resolvedTier = L1Tier.NONE,
                attempts = emptyList(),
                onDeviceConfigClass = "com.google.firebase.ai.OnDeviceConfig",
                onDeviceModelOptionNames = listOf("PREVIEW", "PREVIEW_FAST", "STABLE"),
            )
        }
        return OnDeviceModels.resolveTier()
    }

    override suspend fun runSchemaCall(
        schemaId: String,
        prompt: String,
        tier: L1Tier,
        useFlatFallback: Boolean,
        retryOnBusy: Boolean,
    ): L1SpikeCallOutcome {
        val targetSchemaId = if (useFlatFallback) {
            PromptAndSchemaSot.FLAT_FALLBACK_SCHEMAS[schemaId] ?: schemaId
        } else {
            schemaId
        }
        if (!hasFirebaseApp()) {
            val msg = "FirebaseApp is not initialized"
            logL1Failure(targetSchemaId, tier, "generateObject", "IllegalStateException", null, msg, null)
            return L1SpikeCallOutcome(
                success = false,
                schemaId = targetSchemaId,
                tier = tier,
                inferenceSource = "NONE",
                rawText = null,
                decodedSummary = null,
                outputChars = 0,
                latencyMs = 0L,
                errorClass = "IllegalStateException",
                errorCode = null,
                errorMessage = msg,
                rootCause = null,
            )
        }
        if (tier == L1Tier.NONE) {
            val msg = "No on-device tier resolved (L1Tier.NONE)"
            logL1Failure(targetSchemaId, tier, "generateObject", "IllegalStateException", null, msg, null)
            return L1SpikeCallOutcome(
                success = false,
                schemaId = targetSchemaId,
                tier = tier,
                inferenceSource = "NONE",
                rawText = null,
                decodedSummary = null,
                outputChars = 0,
                latencyMs = 0L,
                errorClass = "IllegalStateException",
                errorCode = null,
                errorMessage = msg,
                rootCause = null,
            )
        }

        val callOutcome = CallL1.execute<String>(
            deadlineMs = BundledRuntimeConfig.L1_DEADLINE_MS,
            settleCeilingMs = BundledRuntimeConfig.L1_SETTLE_CEILING_MS,
            retryOnBusy = retryOnBusy,
            jitterFn = { Random.nextDouble(-0.2, 0.2) },
            onBusyRetry = { attempt, waitMs ->
                Log.w("ToulminL1", "L1 BUSY retry=$attempt waitMs=$waitMs schema=$targetSchemaId tier=${tier.name} mode=generateObject")
            },
        ) {
            val model = OnDeviceModels.model(targetSchemaId, tier)
            when (targetSchemaId) {
                "TriageV1" -> runTyped(model, TriageV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "TriageFlatV1" -> runTyped(model, TriageFlatV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "VerdictV1" -> runTyped(model, VerdictV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "VerdictV1_cap30" -> runTyped(model, VerdictV1_cap30.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "VerdictV1_cap20" -> runTyped(model, VerdictV1_cap20.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "VerdictFlatV1" -> runTyped(model, VerdictFlatV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "B5CheckV1" -> runTyped(model, B5CheckV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "O2PhysicalExtractV1" -> runTyped(model, O2PhysicalExtractV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "O2PhysicalExtractFlatV1" -> runTyped(model, O2PhysicalExtractFlatV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                "AltSourcesV1" -> runTyped(model, AltSourcesV1.firebaseAISchema(), prompt) { json.encodeToString(it) }
                else -> error("Unknown schemaId: $targetSchemaId")
            }
        }

        val success = callOutcome.data != null && callOutcome.error == null
        if (!success) {
            logL1Failure(
                schemaId = targetSchemaId,
                tier = tier,
                mode = "generateObject",
                errorClass = callOutcome.errorClass,
                errorCode = callOutcome.errorCode,
                errorMessage = callOutcome.errorMessage ?: callOutcome.error,
                rootCause = callOutcome.rootCause,
            )
        }

        // OnDeviceGenerativeModelProvider.generateObject() returns a synthetic response with candidate text == "".
        // Fall back to the serialized decoded object whenever rawText is null or blank so outputChars is accurate.
        val outChars = effectiveOutputChars(callOutcome.rawText, callOutcome.data)
        return L1SpikeCallOutcome(
            success = success,
            schemaId = targetSchemaId,
            tier = tier,
            inferenceSource = callOutcome.inferenceSource,
            rawText = callOutcome.rawText,
            decodedSummary = callOutcome.data,
            outputChars = outChars,
            latencyMs = callOutcome.ms,
            errorClass = callOutcome.errorClass,
            errorCode = callOutcome.errorCode,
            errorMessage = callOutcome.errorMessage ?: callOutcome.error,
            rootCause = callOutcome.rootCause,
            busyRetries = callOutcome.busyRetries,
            busyWaitMs = callOutcome.busyWaitMs,
        )
    }

    override suspend fun runTextJsonFallbackCall(
        schemaId: String,
        prompt: String,
        tier: L1Tier,
        retryOnBusy: Boolean,
    ): L1SpikeCallOutcome {
        if (!hasFirebaseApp() || tier == L1Tier.NONE) {
            val msg = if (!hasFirebaseApp()) "FirebaseApp is not initialized" else "No on-device tier resolved (L1Tier.NONE)"
            logL1Failure(schemaId, tier, "generateContent_json", "IllegalStateException", null, msg, null)
            return L1SpikeCallOutcome(
                success = false,
                schemaId = schemaId,
                tier = tier,
                inferenceSource = "NONE",
                rawText = null,
                decodedSummary = null,
                outputChars = 0,
                latencyMs = 0L,
                errorClass = "IllegalStateException",
                errorCode = null,
                errorMessage = msg,
                rootCause = null,
            )
        }

        val callOutcome = CallL1.execute<String>(
            deadlineMs = BundledRuntimeConfig.L1_DEADLINE_MS,
            settleCeilingMs = BundledRuntimeConfig.L1_SETTLE_CEILING_MS,
            retryOnBusy = retryOnBusy,
            jitterFn = { Random.nextDouble(-0.2, 0.2) },
            onBusyRetry = { attempt, waitMs ->
                Log.w("ToulminL1", "L1 BUSY retry=$attempt waitMs=$waitMs schema=$schemaId tier=${tier.name} mode=generateContent_json")
            },
        ) {
            val model = OnDeviceModels.model(schemaId, tier)
            val resp = model.generateContent(prompt)
            val raw = resp.text.orEmpty()
            val src = mapInferenceSource(resp.inferenceSource)
            Triple(raw, src, raw)
        }

        if (callOutcome.error != null || callOutcome.rawText == null) {
            logL1Failure(
                schemaId = schemaId,
                tier = tier,
                mode = "generateContent_json",
                errorClass = callOutcome.errorClass,
                errorCode = callOutcome.errorCode,
                errorMessage = callOutcome.errorMessage ?: callOutcome.error,
                rootCause = callOutcome.rootCause,
            )
            return L1SpikeCallOutcome(
                success = false,
                schemaId = schemaId,
                tier = tier,
                inferenceSource = callOutcome.inferenceSource,
                rawText = callOutcome.rawText,
                decodedSummary = null,
                outputChars = callOutcome.rawText?.length ?: 0,
                latencyMs = callOutcome.ms,
                errorClass = callOutcome.errorClass,
                errorCode = callOutcome.errorCode,
                errorMessage = callOutcome.errorMessage ?: callOutcome.error,
                rootCause = callOutcome.rootCause,
                busyRetries = callOutcome.busyRetries,
                busyWaitMs = callOutcome.busyWaitMs,
            )
        }

        val rawText = callOutcome.rawText
        val decoded = SchemaJsonDecoder.decodeAndCanonicalize(schemaId, rawText)
        if (decoded.isFailure) {
            val err = decoded.exceptionOrNull()
            val root = generateSequence(err?.cause) { it.cause }.lastOrNull()
            val rootStr = root?.let { "${it.javaClass.name}: ${it.message}" }
            logL1Failure(
                schemaId = schemaId,
                tier = tier,
                mode = "generateContent_json",
                errorClass = err?.javaClass?.name,
                errorCode = null,
                errorMessage = err?.message,
                rootCause = rootStr,
            )
            return L1SpikeCallOutcome(
                success = false,
                schemaId = schemaId,
                tier = tier,
                inferenceSource = callOutcome.inferenceSource,
                rawText = rawText,
                decodedSummary = null,
                outputChars = rawText.length,
                latencyMs = callOutcome.ms,
                errorClass = err?.javaClass?.name,
                errorCode = null,
                errorMessage = err?.message,
                rootCause = rootStr,
                busyRetries = callOutcome.busyRetries,
                busyWaitMs = callOutcome.busyWaitMs,
            )
        }

        return L1SpikeCallOutcome(
            success = true,
            schemaId = schemaId,
            tier = tier,
            inferenceSource = callOutcome.inferenceSource,
            rawText = rawText,
            decodedSummary = decoded.getOrThrow(),
            outputChars = rawText.length,
            latencyMs = callOutcome.ms,
            errorClass = null,
            errorCode = null,
            errorMessage = null,
            rootCause = null,
            busyRetries = callOutcome.busyRetries,
            busyWaitMs = callOutcome.busyWaitMs,
        )
    }

    private suspend fun <T : Any> runTyped(
        model: com.google.firebase.ai.GenerativeModel,
        schema: JsonSchema<T>,
        prompt: String,
        encode: (T) -> String,
    ): Triple<String, String, String?> {
        val resp = model.generateObject(schema, prompt)
        val obj = resp.getObject() ?: error("generateObject returned null object")
        val src = mapInferenceSource(resp.response.inferenceSource)
        val raw = resp.response.text?.takeIf { it.isNotBlank() }
        return Triple(encode(obj), src, raw)
    }

    private data class StreamAttemptMetrics(
        val timeToFirstTokenMs: Long,
        val totalMs: Long,
        val outputChars: Int,
    )

    override suspend fun measureStreamingFirstToken(
        schemaId: String,
        prompt: String,
        tier: L1Tier,
    ): L1StreamTimingOutcome? {
        if (!hasFirebaseApp() || tier == L1Tier.NONE) return null
        val callOutcome = CallL1.execute<StreamAttemptMetrics>(
            deadlineMs = BundledRuntimeConfig.L1_DEADLINE_MS,
            settleCeilingMs = BundledRuntimeConfig.L1_SETTLE_CEILING_MS,
            retryOnBusy = true,
            jitterFn = { Random.nextDouble(-0.2, 0.2) },
            onBusyRetry = { attempt, waitMs ->
                Log.w("ToulminL1", "L1 BUSY retry=$attempt waitMs=$waitMs schema=$schemaId tier=${tier.name} mode=generateContentStream")
            },
        ) {
            val attemptT0 = System.nanoTime() / 1_000_000L
            var firstTokenMs = -1L
            val sb = StringBuilder()
            var lastSource = "NONE"
            val model = OnDeviceModels.model(schemaId, tier)
            model.generateContentStream(prompt).collect { chunk ->
                val chunkText = chunk.text
                if (firstTokenMs < 0L && !chunkText.isNullOrEmpty()) {
                    firstTokenMs = maxOf(0L, (System.nanoTime() / 1_000_000L) - attemptT0)
                }
                if (chunkText != null) sb.append(chunkText)
                val mapped = mapInferenceSource(chunk.inferenceSource)
                if (mapped != "NONE") lastSource = mapped
            }
            val attemptTotalMs = maxOf(0L, (System.nanoTime() / 1_000_000L) - attemptT0)
            val effectiveFirstTokenMs = if (firstTokenMs >= 0L) firstTokenMs else if (sb.isNotEmpty()) attemptTotalMs else -1L
            Triple(
                StreamAttemptMetrics(
                    timeToFirstTokenMs = effectiveFirstTokenMs,
                    totalMs = attemptTotalMs,
                    outputChars = sb.length,
                ),
                lastSource,
                sb.toString(),
            )
        }

        val metrics = callOutcome.data
        if (callOutcome.error == null && metrics != null && metrics.outputChars > 0) {
            return L1StreamTimingOutcome(
                success = true,
                timeToFirstTokenMs = metrics.timeToFirstTokenMs,
                totalMs = metrics.totalMs,
                outputChars = metrics.outputChars,
                inferenceSource = callOutcome.inferenceSource,
                errorMessage = null,
                errorClass = null,
                errorCode = null,
                busyRetries = callOutcome.busyRetries,
                busyWaitMs = callOutcome.busyWaitMs,
            )
        }

        val diagnosticMsg = when {
            callOutcome.errorMessage != null -> buildString {
                append(callOutcome.errorMessage)
                if (!callOutcome.rootCause.isNullOrBlank() && !callOutcome.errorMessage.contains(callOutcome.rootCause)) {
                    append(" (cause: ").append(callOutcome.rootCause).append(')')
                }
            }
            callOutcome.error != null -> callOutcome.error
            else -> "Stream completed with 0 output characters"
        }
        logL1Failure(
            schemaId = schemaId,
            tier = tier,
            mode = "generateContentStream",
            errorClass = callOutcome.errorClass,
            errorCode = callOutcome.errorCode,
            errorMessage = diagnosticMsg,
            rootCause = callOutcome.rootCause,
        )
        return L1StreamTimingOutcome(
            success = false,
            timeToFirstTokenMs = -1L,
            totalMs = metrics?.totalMs ?: callOutcome.ms,
            outputChars = metrics?.outputChars ?: 0,
            inferenceSource = callOutcome.inferenceSource,
            errorMessage = diagnosticMsg,
            errorClass = callOutcome.errorClass,
            errorCode = callOutcome.errorCode,
            busyRetries = callOutcome.busyRetries,
            busyWaitMs = callOutcome.busyWaitMs,
        )
    }

    override suspend fun getBaseModelName(): BaseModelProbeResult =
        AiCoreTelemetry.readBaseModelName()

    override fun inspectLinkedFirebaseClasses(): LinkedClassAudit =
        LinkedFirebaseAudit.inspect(AndroidL1Bridge::class.java.classLoader)

    companion object {
        internal fun effectiveOutputChars(rawText: String?, decodedData: String?): Int {
            val effective = rawText?.takeIf { it.isNotBlank() } ?: decodedData?.takeIf { it.isNotBlank() }
            return effective?.length ?: 0
        }
    }
}
