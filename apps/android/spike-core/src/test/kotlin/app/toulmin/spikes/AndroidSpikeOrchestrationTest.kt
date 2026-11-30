package app.toulmin.spikes

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AndroidSpikeOrchestrationTest {
    private class FakeClock : ClockProvider {
        private var elapsed = 1_000L
        override fun nowEpochMs(): Long = 1_700_000_000_000L
        override fun nowElapsedMs(): Long {
            elapsed += 25L
            return elapsed
        }
    }

    private class FakeEnvProvider(
        private val aicoreInstalled: Boolean = true,
        private val airplaneOn: Boolean = true,
        private val firebaseReady: Boolean = true,
    ) : DeviceEnvProvider {
        override fun inspectEnvironment(): AndroidEnvironmentMetadata = AndroidEnvironmentMetadata(
            executionMode = ExecutionMode.MOCKED_CONTRACT_TEST,
            deviceManufacturer = "Xiaomi",
            deviceModel = "2506BPN68G",
            socModel = "Dimensity 9400+",
            androidSdkInt = 35,
            androidRelease = "15",
            aicorePackageInstalled = aicoreInstalled,
            aicoreVersionName = if (aicoreInstalled) "1.0.0" else null,
            aicoreVersionCode = if (aicoreInstalled) 123456L else null,
            baseModelName = null,
            airplaneModeOn = airplaneOn,
            hasGoogleServicesJson = firebaseReady,
            firebaseAppInitialized = firebaseReady,
            pinnedVersions = mapOf("firebaseBom" to "35.2.0"),
            collectedAtIso = "1970-01-01T00:00:00Z",
        )

        override fun readUidNetworkBytes(): NetworkByteCounter = NetworkByteCounter(0L, 0L)

        override fun loadPromptTemplate(fileName: String): String = when (fileName) {
            "stage1.txt" -> "Analyze {has_citation} {previous_sentence} {sentence} {words_numbered}\n[0] {title_0} ({year_0})"
            "stage2.txt" -> "Check {word_cap} {context_sentence} {clause_text}\n<<EVIDENCE id=0>>\n{evidence_0}\n<</EVIDENCE>>"
            "b5.txt" -> "{section_a} {value_a} {unit_a} {window_a} vs {section_b} {value_b} {unit_b} {window_b}"
            "o2.txt" -> "{claim_text} | {header_text} | {row_text}"
            else -> "{approved_claim_text}"
        }

        override fun verifyPromptManifest(): Map<String, String> =
            PromptAndSchemaSot.PROMPT_FILES.associateWith { "0".repeat(64) }
    }

    private class FakeL1Driver(
        private val firebaseReady: Boolean = true,
        private val resolvedTier: L1Tier = L1Tier.STABLE,
        private val previewStatus: OnDeviceAvailability = if (resolvedTier == L1Tier.PREVIEW) OnDeviceAvailability.AVAILABLE else OnDeviceAvailability.UNAVAILABLE,
        private val stableStatus: OnDeviceAvailability = if (resolvedTier == L1Tier.STABLE) OnDeviceAvailability.AVAILABLE else OnDeviceAvailability.UNAVAILABLE,
        private val rawJsonExposed: Boolean = true,
        private val stage2LatencyMs: Long = 120L,
        private val baseModelName: String? = "gemini-nano-v4",
        private val failPrimaryWithMinus110: Set<String> = emptySet(),
        private val failAllCalls: Boolean = false,
        private val customLatencyOverride: ((schemaId: String, callNumber: Int) -> Pair<Boolean, Long>)? = null,
        private val customOutcomeOverride: ((schemaId: String, callNumber: Int, retryOnBusy: Boolean) -> L1SpikeCallOutcome?)? = null,
        private val customStreamOutcome: ((attempt: Int) -> L1StreamTimingOutcome)? = null,
        private val flatFallbackSucceeds: Boolean = true,
        private val textJsonFallbackSucceeds: Boolean = true,
    ) : L1SpikeDriver {
        val recordedCalls = ArrayList<Triple<String, L1Tier, String>>()
        val recordedRetryFlags = ArrayList<Pair<String, Boolean>>()
        private val schemaCallCounter = HashMap<String, Int>()
        private var streamAttemptCount = 0

        override fun isFirebaseInitialized(): Boolean = firebaseReady

        override suspend fun checkStatus(tier: L1Tier): OnDeviceAvailability = when (tier) {
            L1Tier.PREVIEW -> previewStatus
            L1Tier.STABLE -> stableStatus
            L1Tier.NONE -> OnDeviceAvailability.UNAVAILABLE
        }

        override suspend fun resolveTierCascade(): TierCascadeProbeResult =
            TierCascadeProbeResult(
                resolvedTier = resolvedTier,
                attempts = listOf(
                    TierAttemptRecord(
                        L1Tier.PREVIEW,
                        resolvedTier == L1Tier.PREVIEW,
                        if (resolvedTier == L1Tier.PREVIEW) "ON_DEVICE" else "NONE",
                        if (resolvedTier == L1Tier.PREVIEW) null else "AICoreException",
                        if (resolvedTier == L1Tier.PREVIEW) null else "606",
                        15L,
                    ),
                    TierAttemptRecord(
                        L1Tier.STABLE,
                        resolvedTier == L1Tier.STABLE,
                        if (resolvedTier == L1Tier.STABLE) "ON_DEVICE" else "NONE",
                        if (resolvedTier == L1Tier.STABLE) null else "FirebaseAIOnDeviceNotAvailableException",
                        if (resolvedTier == L1Tier.STABLE) null else "not_available",
                        20L,
                    ),
                ),
                onDeviceConfigClass = "com.google.firebase.ai.OnDeviceConfig",
                onDeviceModelOptionNames = listOf("PREVIEW", "PREVIEW_FAST", "STABLE"),
            )

        override suspend fun runSchemaCall(
            schemaId: String,
            prompt: String,
            tier: L1Tier,
            useFlatFallback: Boolean,
            retryOnBusy: Boolean,
        ): L1SpikeCallOutcome {
            recordedCalls.add(Triple(schemaId, tier, if (useFlatFallback) "flat" else "primary"))
            recordedRetryFlags.add(schemaId to retryOnBusy)
            val count = (schemaCallCounter[schemaId] ?: 0) + 1
            schemaCallCounter[schemaId] = count

            if (resolvedTier == L1Tier.NONE || tier == L1Tier.NONE || failAllCalls) {
                return L1SpikeCallOutcome(
                    success = false,
                    schemaId = schemaId,
                    tier = tier,
                    inferenceSource = "NONE",
                    rawText = null,
                    decodedSummary = "",
                    outputChars = 0,
                    latencyMs = 5L,
                    errorClass = "FirebaseAIOnDeviceNotAvailableException",
                    errorCode = "-1",
                    errorMessage = "On-device model is not available",
                    rootCause = "NotAvailable",
                )
            }
            if (!useFlatFallback && schemaId in failPrimaryWithMinus110) {
                return L1SpikeCallOutcome(
                    success = false,
                    schemaId = schemaId,
                    tier = tier,
                    inferenceSource = "NONE",
                    rawText = null,
                    decodedSummary = "",
                    outputChars = 0,
                    latencyMs = 6L,
                    errorClass = "FirebaseAIOnDeviceUnknownException",
                    errorCode = "-110",
                    errorMessage = "[ErrorCode -110] Caught IllegalArgumentException or NullPointerException: Invalid arguments were provided to the request.",
                    rootCause = "IllegalArgumentException: WorthG is neither a registered @Generable type nor a directly supported basic type",
                )
            }
            if (useFlatFallback && !flatFallbackSucceeds) {
                return L1SpikeCallOutcome(
                    success = false,
                    schemaId = schemaId,
                    tier = tier,
                    inferenceSource = "NONE",
                    rawText = null,
                    decodedSummary = "",
                    outputChars = 0,
                    latencyMs = 7L,
                    errorClass = "FirebaseAIOnDeviceUnknownException",
                    errorCode = "unknown",
                    errorMessage = "Flat fallback failed",
                )
            }
            val customOutcome = customOutcomeOverride?.invoke(schemaId, count, retryOnBusy)
            if (customOutcome != null) {
                return customOutcome
            }
            val custom = customLatencyOverride?.invoke(schemaId, count)
            if (custom != null && !custom.first) {
                return L1SpikeCallOutcome(
                    success = false,
                    schemaId = schemaId,
                    tier = tier,
                    inferenceSource = "NONE",
                    rawText = null,
                    decodedSummary = "",
                    outputChars = 0,
                    latencyMs = custom.second,
                    errorClass = "FirebaseAIOnDeviceUnknownException",
                    errorCode = "500",
                    errorMessage = "Simulated inference failure",
                )
            }
            val keys = PromptAndSchemaSot.SCHEMA_KEYS[schemaId].orEmpty()
            val json = if (rawJsonExposed) {
                keys.joinToString(",", prefix = "{", postfix = "}") { "\"$it\":\"ok\"" }
            } else {
                null
            }
            val latency = custom?.second ?: if (schemaId.startsWith("Verdict")) stage2LatencyMs else 80L
            return L1SpikeCallOutcome(
                success = true,
                schemaId = schemaId,
                tier = tier,
                inferenceSource = "ON_DEVICE",
                rawText = json,
                decodedSummary = json ?: "ok",
                outputChars = 80,
                latencyMs = latency,
                errorClass = null,
                errorCode = null,
                errorMessage = null,
            )
        }

        override suspend fun runTextJsonFallbackCall(
            schemaId: String,
            prompt: String,
            tier: L1Tier,
            retryOnBusy: Boolean,
        ): L1SpikeCallOutcome {
            recordedCalls.add(Triple(schemaId, tier, "text_json"))
            recordedRetryFlags.add("${schemaId}_text_json" to retryOnBusy)
            if (!textJsonFallbackSucceeds || tier == L1Tier.NONE || resolvedTier == L1Tier.NONE) {
                return L1SpikeCallOutcome(
                    success = false,
                    schemaId = schemaId,
                    tier = tier,
                    inferenceSource = "NONE",
                    rawText = null,
                    decodedSummary = "",
                    outputChars = 0,
                    latencyMs = 8L,
                    errorClass = "IllegalStateException",
                    errorCode = "json_parse_failed",
                    errorMessage = "Text JSON fallback failed",
                )
            }
            val keys = PromptAndSchemaSot.SCHEMA_KEYS[schemaId].orEmpty()
            val json = keys.joinToString(",", prefix = "{", postfix = "}") { "\"$it\":\"ok\"" }
            return L1SpikeCallOutcome(
                success = true,
                schemaId = schemaId,
                tier = tier,
                inferenceSource = "ON_DEVICE",
                rawText = json,
                decodedSummary = json,
                outputChars = 80,
                latencyMs = if (schemaId.startsWith("Verdict")) stage2LatencyMs else 85L,
                errorClass = null,
                errorCode = null,
                errorMessage = null,
            )
        }

        override suspend fun measureStreamingFirstToken(
            schemaId: String,
            prompt: String,
            tier: L1Tier,
        ): L1StreamTimingOutcome {
            recordedCalls.add(Triple(schemaId, tier, "stream"))
            streamAttemptCount++
            customStreamOutcome?.let { return it(streamAttemptCount) }
            return L1StreamTimingOutcome(true, 35L, 95L, 80, "ON_DEVICE", null)
        }

        override suspend fun getBaseModelName(): BaseModelProbeResult =
            BaseModelProbeResult(
                available = !baseModelName.isNullOrBlank(),
                baseModelName = baseModelName,
                errorClass = null,
                errorMessage = null,
            )

        override fun inspectLinkedFirebaseClasses(): LinkedClassAudit = LinkedClassAudit(
            forbiddenNetworkClassesFound = emptyList(),
            debugClassesFound = emptyList(),
            aiLogicPresent = true,
            appCheckCorePresent = false,
        )
    }

    private class FakeOcrDriver : OcrSpikeDriver {
        override suspend fun recognizeTableCase(scenario: O2TestPhotoCase): OcrRecognitionOutcome {
            if (scenario.category == O2PhotoCategory.CAPTURE_GATE_TILTED) {
                val lines = listOf(0.5f, 7.5f, 1.0f, 9.0f, 0.8f).mapIndexed { idx, ang ->
                    makeLine(listOf("R$idx", "10", "20%"), y = 100f + idx * 60f, angle = ang)
                }
                return OcrRecognitionOutcome(true, lines, 1200, 800, angleFieldPopulated = true, cornerPointsPopulated = true, null)
            }
            if (scenario.category == O2PhotoCategory.SHORT_TABLE) {
                val lines = listOf(
                    makeLine(scenario.headerRow1, y = 100f, angle = 4f),
                    makeLine(scenario.dataRows[0], y = 160f, angle = 11f),
                    makeLine(listOf("Note", "row", "3"), y = 220f, angle = 5f),
                )
                return OcrRecognitionOutcome(true, lines, 1200, 800, angleFieldPopulated = true, cornerPointsPopulated = true, null)
            }
            val lines = ArrayList<OcrLine>()
            var y = 100f
            if (scenario.hasTwoRowHeader) {
                lines.add(makeLine(scenario.headerRow1, y = y, angle = 0f, xStep = 360f))
                y += 60f
                lines.add(makeLine(scenario.headerRow2, y = y, angle = 0f, xStep = 180f))
                y += 60f
            } else {
                lines.add(makeLine(scenario.headerRow1, y = y, angle = 0f, xStep = 180f))
                y += 60f
            }
            for (r in scenario.dataRows) {
                lines.add(makeLine(r, y = y, angle = 0f, xStep = 180f))
                y += 60f
            }
            return OcrRecognitionOutcome(true, lines, 1200, 800, angleFieldPopulated = true, cornerPointsPopulated = true, null)
        }

        private fun makeLine(cells: List<String>, y: Float, angle: Float, xStep: Float = 180f): OcrLine {
            val elements = cells.mapIndexed { idx, txt ->
                val left = 80f + idx * xStep
                OcrElement(txt, OcrBox(left, y, left + 80f, y + 30f))
            }
            return OcrLine(
                text = cells.joinToString(" "),
                angle = angle,
                cornerPoints = listOf(OcrPoint(80f, y), OcrPoint(600f, y), OcrPoint(600f, y + 30f), OcrPoint(80f, y + 30f)),
                box = OcrBox(80f, y, 80f + cells.size * xStep, y + 30f),
                elements = elements,
            )
        }

        override suspend fun probePdfRendererTextApi(): PdfRendererProbeOutcome =
            PdfRendererProbeOutcome(35, true, 1, true, true, "Toulmin PDF probe", "ok")
    }

    private class FakeFtsDriver : FtsSpikeDriver {
        override suspend fun runRoomFts4Probe(
            documents: List<FtsEvidenceSeed>,
            queries: List<FtsQueryCase>,
        ): FtsProbeOutcome = FtsProbeOutcome(true, documents.size, queries.size, queries.size, "BundledSQLiteDriver", null)
    }

    @Test
    fun `all Android spikes pass with mocked healthy AICore and Firebase drivers`() = runTest {
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = FakeL1Driver(),
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val records = runner.runAll(
            SpikeRunOptions(
                executionMode = ExecutionMode.MOCKED_CONTRACT_TEST,
                includeQuotaBurst = true,
            ),
        )
        assertEquals(7, records.size)
        for (r in records) {
            assertEquals(SpikeStatus.PASS, r.status, "Expected PASS for ${r.spikeId}, got ${r.status}: ${r.summary}")
            assertTrue(r.primaryRecommended, "Expected primaryRecommended=true for ${r.spikeId}")
            assertEquals(ExecutionMode.MOCKED_CONTRACT_TEST, r.executionMode)
        }
    }

    @Test
    fun `S-A1 requires Airplane Mode and S-A3 requires quota burst for PASS`() = runTest {
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(airplaneOn = false),
            l1Driver = FakeL1Driver(),
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val sa1 = runner.runSA1(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        val sa3 = runner.runSA3(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST, includeQuotaBurst = false))
        assertEquals(SpikeStatus.MANUAL_REQUIRED, sa1.status)
        assertFalse(sa1.primaryRecommended)
        assertEquals(SpikeStatus.MANUAL_REQUIRED, sa3.status)
        assertFalse(sa3.primaryRecommended)
    }

    @Test
    fun `missing google-services reports UNAVAILABLE for S-A1 to S-A3 and S-A5 while S-A4 and S-RP stay runnable`() = runTest {
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(firebaseReady = false),
            l1Driver = FakeL1Driver(firebaseReady = false),
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val sa1 = runner.runSA1(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        val sa2 = runner.runSA2(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        val sa3 = runner.runSA3(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        val sa4 = runner.runSA4(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        val sa5 = runner.runSA5(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        val srp = runner.runSRPAndroidBoundary(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))

        assertEquals(SpikeStatus.UNAVAILABLE, sa1.status)
        assertEquals(SpikeStatus.UNAVAILABLE, sa2.status)
        assertEquals(SpikeStatus.UNAVAILABLE, sa3.status)
        assertEquals(SpikeStatus.UNAVAILABLE, sa5.status)
        assertEquals(SpikeStatus.PASS, sa4.status)
        assertEquals(SpikeStatus.PASS, srp.status)
        assertFalse(sa1.primaryRecommended)
    }

    @Test
    fun `S-A3 recommends reasoning_word_cap=30 when Stage 2 p95 exceeds 10s`() = runTest {
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = FakeL1Driver(stage2LatencyMs = 11_200L),
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val sa3 = runner.runSA3(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        assertEquals(SpikeStatus.FAIL, sa3.status)
        assertFalse(sa3.primaryRecommended)
        assertEquals("30", sa3.metrics["recommended_reasoning_word_cap"]?.content)
        assertEquals("30000", sa3.metrics["VerdictV1_recommended_l1_deadline_ms"]?.content)
    }

    @Test
    fun `smokeMode does not falsely emit PASS on S-A1 or S-A2`() = runTest {
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = FakeL1Driver(),
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val opts = SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST, smokeMode = true)
        assertEquals(SpikeStatus.MANUAL_REQUIRED, runner.runSA1(opts).status)
        assertEquals(SpikeStatus.MANUAL_REQUIRED, runner.runSA2(opts).status)
        assertEquals(SpikeStatus.MANUAL_REQUIRED, runner.runSA3(opts).status)
    }

    @Test
    fun `resolved PREVIEW tier propagates to S-A1, S-A2, S-A3, and S-A5 without hardcoding STABLE`() = runTest {
        val driver = FakeL1Driver(
            resolvedTier = L1Tier.PREVIEW,
            previewStatus = OnDeviceAvailability.AVAILABLE,
            stableStatus = OnDeviceAvailability.UNAVAILABLE,
        )
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = driver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val records = runner.runAll(
            SpikeRunOptions(
                executionMode = ExecutionMode.MOCKED_CONTRACT_TEST,
                includeQuotaBurst = true,
            ),
        )
        val l1Spikes = records.filter { it.spikeId in setOf("S-A1", "S-A2", "S-A3", "S-A5") }
        assertEquals(4, l1Spikes.size)
        for (rec in l1Spikes) {
            assertEquals(SpikeStatus.PASS, rec.status, "Expected PASS for ${rec.spikeId}")
            assertEquals("PREVIEW", rec.metrics["resolvedTier"]?.content)
            assertEquals("AVAILABLE", rec.metrics["previewStatus"]?.content)
            assertEquals("UNAVAILABLE", rec.metrics["stableStatus"]?.content)
        }
        assertTrue(driver.recordedCalls.isNotEmpty())
        assertTrue(
            driver.recordedCalls.all { it.second == L1Tier.PREVIEW },
            "Expected all L1 calls to use PREVIEW, got ${driver.recordedCalls.map { it.second }.distinct()}",
        )
    }

    @Test
    fun `S-A1 probes TriageV1 and falls back to TriageFlatV1 on ErrorCode -110`() = runTest {
        val driver = FakeL1Driver(
            resolvedTier = L1Tier.PREVIEW,
            failPrimaryWithMinus110 = setOf("TriageV1"),
        )
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = driver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val sa1 = runner.runSA1(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST))
        assertEquals(SpikeStatus.PASS, sa1.status)
        assertFalse(sa1.primaryRecommended)
        assertEquals("TriageFlatV1", sa1.metrics["schemaUsed"]?.content)
        assertEquals("false", sa1.metrics["triageV1Supported"]?.content)
        assertEquals("-110", sa1.metrics["triageV1ProbeErrorCode"]?.content)
        assertEquals("10", sa1.metrics["onDeviceSuccesses"]?.content)
    }

    @Test
    fun `S-A2 records errorMessage and probes flat and generateContent JSON fallbacks on -110`() = runTest {
        val driver = FakeL1Driver(
            resolvedTier = L1Tier.PREVIEW,
            failPrimaryWithMinus110 = setOf("TriageV1", "VerdictV1", "VerdictV1_cap30", "B5CheckV1", "O2PhysicalExtractV1"),
        )
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = driver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val sa2 = runner.runSA2(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST, sa2CallsPerSchema = 2))
        assertEquals(SpikeStatus.FAIL, sa2.status)
        assertEquals("4", sa2.metrics["flatFallbackTested"]?.content)
        assertEquals("4", sa2.metrics["flatFallbackPassed"]?.content)
        assertEquals("8", sa2.metrics["flatFallbackPassCalls"]?.content)
        assertEquals("8", sa2.metrics["flatFallbackTotalCalls"]?.content)
        assertEquals("5", sa2.metrics["textJsonFallbackTested"]?.content)
        assertEquals("5", sa2.metrics["textJsonFallbackPassed"]?.content)
        assertEquals("10", sa2.metrics["textJsonFallbackPassCalls"]?.content)
        assertEquals("10", sa2.metrics["textJsonFallbackTotalCalls"]?.content)
        val failedPrimary = sa2.rawSamples.first {
            it["phase"]?.jsonPrimitive?.content == "primary_generateObject" && it["success"]?.jsonPrimitive?.content == "false"
        }
        assertTrue(failedPrimary["errorMessage"]?.jsonPrimitive?.content?.contains("-110") == true)
    }

    @Test
    fun `S-A3 excludes failed calls from latency percentiles and reports -1 on zero successes`() = runTest {
        val zeroSuccessRunner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = FakeL1Driver(resolvedTier = L1Tier.PREVIEW, failAllCalls = true),
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val zeroSa3 = zeroSuccessRunner.runSA3(
            SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST, includeQuotaBurst = true, sa3CallsPerSchema = 3),
        )
        assertEquals(SpikeStatus.FAIL, zeroSa3.status)
        assertEquals("-1.0", zeroSa3.metrics["TriageV1_p95_ms"]?.content)
        assertEquals("-1", zeroSa3.metrics["recommended_reasoning_word_cap"]?.content)
        assertEquals("0", zeroSa3.metrics["TriageV1_success_count"]?.content)

        // Mix a 5 ms failure with 200 ms / 400 ms successes: failure must not lower p50/p95
        val mixedDriver = FakeL1Driver(
            resolvedTier = L1Tier.PREVIEW,
            failPrimaryWithMinus110 = setOf("TriageV1"),
            customLatencyOverride = { schemaId, callNumber ->
                when {
                    schemaId == "TriageFlatV1" && callNumber == 2 -> false to 5L
                    schemaId == "TriageFlatV1" && callNumber == 1 -> true to 200L
                    schemaId == "TriageFlatV1" && callNumber == 3 -> true to 400L
                    else -> true to 100L
                }
            },
        )
        val mixedRunner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = mixedDriver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val mixedSa3 = mixedRunner.runSA3(
            SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST, includeQuotaBurst = true, sa3CallsPerSchema = 3),
        )
        assertEquals(SpikeStatus.FAIL, mixedSa3.status) // 1 call failed so FAIL overall, but valid latencies reported
        assertEquals("TriageFlatV1", mixedSa3.metrics["TriageV1_measured_schema_id"]?.content)
        assertEquals("generateObject_flat_fallback", mixedSa3.metrics["TriageV1_measurement_mode"]?.content)
        assertEquals("2", mixedSa3.metrics["TriageV1_success_count"]?.content)
        val triageP50 = mixedSa3.metrics["TriageV1_p50_ms"]?.content?.toDouble() ?: -1.0
        assertTrue(triageP50 >= 200.0, "Expected failed 5 ms call to be excluded, got p50=$triageP50")
    }

    @Test
    fun `S-A3 uses retryOnBusy=false for quota burst and S-A2 skips fallbacks when primary passes`() = runTest {
        val driver = FakeL1Driver(resolvedTier = L1Tier.PREVIEW)
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = driver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
        )
        val sa2 = runner.runSA2(SpikeRunOptions(executionMode = ExecutionMode.MOCKED_CONTRACT_TEST, sa2CallsPerSchema = 2))
        assertEquals(SpikeStatus.PASS, sa2.status)
        assertEquals("0", sa2.metrics["flatFallbackTested"]?.content)
        assertEquals("0", sa2.metrics["textJsonFallbackTested"]?.content)

        driver.recordedRetryFlags.clear()
        val sa3 = runner.runSA3(
            SpikeRunOptions(
                executionMode = ExecutionMode.MOCKED_CONTRACT_TEST,
                includeQuotaBurst = true,
                sa3CallsPerSchema = 2,
                sa3BurstCalls = 5,
            ),
        )
        assertEquals(SpikeStatus.PASS, sa3.status)
        val seqCalls = driver.recordedRetryFlags.dropLast(5)
        val burstCalls = driver.recordedRetryFlags.takeLast(5)
        assertTrue(seqCalls.all { it.second }, "Sequential S-A3 latency calls should enable BUSY retry")
        assertTrue(burstCalls.all { !it.second }, "Quota burst probe should disable BUSY retry (retryOnBusy=false)")
    }

    @Test
    fun `S-A3 sequential calls recover from ErrorCode 9 throttling while burst preserves raw quota errors`() = runTest {
        val observedDelays = ArrayList<Long>()
        val driver = FakeL1Driver(
            resolvedTier = L1Tier.PREVIEW,
            failPrimaryWithMinus110 = setOf("TriageV1", "VerdictV1", "VerdictV1_cap30", "O2PhysicalExtractV1"),
            customOutcomeOverride = { schemaId, callNumber, retryOnBusy ->
                if (!retryOnBusy && callNumber >= 3) {
                    L1SpikeCallOutcome(
                        success = false,
                        schemaId = schemaId,
                        tier = L1Tier.PREVIEW,
                        inferenceSource = "NONE",
                        rawText = null,
                        decodedSummary = null,
                        outputChars = 0,
                        latencyMs = 10L,
                        errorClass = "FirebaseAIOnDeviceUnknownException",
                        errorCode = "9",
                        errorMessage = "[ErrorCode 9] Request cannot be processed. Either your app is out of usage quota (try again later)",
                    )
                } else if (retryOnBusy && schemaId == "VerdictFlatV1" && callNumber == 2) {
                    L1SpikeCallOutcome(
                        success = false,
                        schemaId = schemaId,
                        tier = L1Tier.PREVIEW,
                        inferenceSource = "NONE",
                        rawText = null,
                        decodedSummary = null,
                        outputChars = 0,
                        latencyMs = 9L,
                        errorClass = "FirebaseAIOnDeviceUnknownException",
                        errorCode = "9",
                        errorMessage = "[ErrorCode 9] Request cannot be processed. Either your app is out of usage quota (try again later)",
                    )
                } else if (retryOnBusy && schemaId == "O2PhysicalExtractFlatV1" && callNumber == 1) {
                    L1SpikeCallOutcome(
                        success = false,
                        schemaId = schemaId,
                        tier = L1Tier.PREVIEW,
                        inferenceSource = "NONE",
                        rawText = null,
                        decodedSummary = null,
                        outputChars = 0,
                        latencyMs = 11L,
                        errorClass = "FirebaseAIOnDeviceUnknownException",
                        errorCode = "9",
                        errorMessage = "[ErrorCode 9] Request cannot be processed. Either your app is out of usage quota (try again later)",
                    )
                } else {
                    null
                }
            },
            customStreamOutcome = { attempt ->
                if (attempt == 1) {
                    L1StreamTimingOutcome(
                        success = false,
                        timeToFirstTokenMs = -1L,
                        totalMs = 18L,
                        outputChars = 0,
                        inferenceSource = "NONE",
                        errorMessage = "[ErrorCode 9] Request cannot be processed.",
                        errorClass = "FirebaseAIOnDeviceUnknownException",
                        errorCode = "9",
                    )
                } else {
                    L1StreamTimingOutcome(
                        success = true,
                        timeToFirstTokenMs = 140L,
                        totalMs = 920L,
                        outputChars = 190,
                        inferenceSource = "ON_DEVICE",
                        errorMessage = null,
                    )
                }
            },
        )
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = driver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
            benchmarkDelayFn = { ms -> observedDelays.add(ms) },
        )
        val sa3 = runner.runSA3(
            SpikeRunOptions(
                executionMode = ExecutionMode.MOCKED_CONTRACT_TEST,
                includeQuotaBurst = true,
                sa3CallsPerSchema = 3,
                sa3BurstCalls = 5,
            ),
        )
        assertEquals(SpikeStatus.PASS, sa3.status)
        assertTrue(sa3.primaryRecommended, "spike_s_a3_primary must reflect cap=40 & p95<=10s even when S-A2 flat fallback is active")
        assertEquals("true", sa3.metrics["usedSchemaFallback"]?.content)
        assertEquals("40", sa3.metrics["recommended_reasoning_word_cap"]?.content)
        assertEquals("2", sa3.metrics["sequential_throttle_events"]?.content)
        assertEquals("true", sa3.metrics["stream_success"]?.content)
        assertEquals("140", sa3.metrics["stream_t_prefill_ms"]?.content)
        assertEquals("780", sa3.metrics["stream_decode_ms"]?.content)
        assertEquals("1", sa3.metrics["stream_throttle_cooldown_retries"]?.content)
        assertTrue(observedDelays.contains(5_000L))
        assertTrue(sa3.metrics["observedQuotaCodes"]?.content?.contains("FirebaseAIOnDeviceUnknownException:9") == true)
        assertTrue(sa3.rawSamples.any { it["phase"]?.jsonPrimitive?.content == "sequential_throttle_retry" })
    }

    @Test
    fun `S-A3 computes non-zero output token caps from decodedSummary and records streaming error diagnostics cleanly`() = runTest {
        val sampleDecodedJson = """{"s01_evidence_span":"mean systolic blood pressure declined by 12 mmHg","s02_evidence_idx":0,"s03_micro_reasoning":"The quote reports a 12 mmHg systolic blood pressure decline matching the claim.","s04_verdict":"SUPPORTED"}"""
        val driver = FakeL1Driver(
            resolvedTier = L1Tier.PREVIEW,
            failPrimaryWithMinus110 = setOf("TriageV1", "VerdictV1", "VerdictV1_cap30", "O2PhysicalExtractV1"),
            customOutcomeOverride = { schemaId, _, retryOnBusy ->
                if (retryOnBusy && schemaId == "VerdictFlatV1") {
                    L1SpikeCallOutcome(
                        success = true,
                        schemaId = schemaId,
                        tier = L1Tier.PREVIEW,
                        inferenceSource = "ON_DEVICE",
                        rawText = "",
                        decodedSummary = sampleDecodedJson,
                        outputChars = 0, // force runner fallback to decodedSummary length
                        latencyMs = 2_400L,
                        errorClass = null,
                        errorCode = null,
                        errorMessage = null,
                        busyRetries = 2,
                        busyWaitMs = 750L,
                    )
                } else {
                    null
                }
            },
            customStreamOutcome = {
                L1StreamTimingOutcome(
                    success = false,
                    timeToFirstTokenMs = -1L,
                    totalMs = 15L,
                    outputChars = 0,
                    inferenceSource = "NONE",
                    errorMessage = "Streaming not supported for this configuration",
                    errorClass = "java.lang.UnsupportedOperationException",
                    errorCode = null,
                )
            },
        )
        val runner = AndroidSpikeRunner(
            envProvider = FakeEnvProvider(),
            l1Driver = driver,
            ocrDriver = FakeOcrDriver(),
            ftsDriver = FakeFtsDriver(),
            clock = FakeClock(),
            benchmarkDelayFn = {},
        )
        val sa3 = runner.runSA3(
            SpikeRunOptions(
                executionMode = ExecutionMode.MOCKED_CONTRACT_TEST,
                includeQuotaBurst = true,
                sa3CallsPerSchema = 3,
                sa3BurstCalls = 3,
            ),
        )
        assertEquals(SpikeStatus.PASS, sa3.status)
        assertTrue(sa3.primaryRecommended)
        val recCap = sa3.metrics["VerdictV1_recommended_max_output_tokens"]?.content?.toInt() ?: -1
        assertTrue(recCap > 64, "Expected real output cap > 64 from decodedSummary, got $recCap")
        assertEquals("12", sa3.metrics["sequential_busy_retries"]?.content) // 3 cap40 + 3 cap30 calls * 2 retries = 12
        assertEquals("false", sa3.metrics["stream_success"]?.content)
        assertEquals("-1", sa3.metrics["stream_t_prefill_ms"]?.content)
        assertEquals("-1", sa3.metrics["stream_decode_ms"]?.content)
        assertEquals("java.lang.UnsupportedOperationException", sa3.metrics["stream_error_class"]?.content)
        assertTrue(sa3.metrics["stream_error_message"]?.content?.contains("Streaming not supported") == true)
        assertTrue(sa3.rawSamples.any { it["phase"]?.jsonPrimitive?.content == "streaming_probe" })
    }
}
