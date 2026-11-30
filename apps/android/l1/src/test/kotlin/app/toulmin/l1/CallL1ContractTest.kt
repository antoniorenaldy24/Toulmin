package app.toulmin.l1

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CallL1ContractTest {
    @BeforeEach
    fun reset() {
        L1SessionState.resetForTest()
        if (InferenceMutex.isLocked()) {
            InferenceMutex.unlock()
        }
    }

    @Test
    fun `deadline expiry waits for settle and invokes putLate while releasing mutex`() = runBlocking {
        var lateCaptured: String? = null
        val gate = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val result = CallL1.execute<String>(
                deadlineMs = 40L,
                settleCeilingMs = 500L,
                scope = scope,
                onLateResult = { data, _, _ -> lateCaptured = data },
            ) {
                delay(120L)
                gate.complete(Unit)
                Triple("late_value", "ON_DEVICE", "{}")
            }

            assertEquals("DEADLINE", result.error)
            assertEquals("late_value", lateCaptured)
            assertFalse(InferenceMutex.isLocked())
            assertFalse(L1SessionState.localUnavailable)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `never-settling call triggers SLOT_LOST and releases mutex`() = runBlocking {
        val blocker = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val first = CallL1.execute<String>(
                deadlineMs = 30L,
                settleCeilingMs = 50L,
                scope = scope,
            ) {
                blocker.await()
                Triple("never", "ON_DEVICE", "{}")
            }
            assertEquals("SLOT_LOST", first.error)
            assertTrue(L1SessionState.localUnavailable)
            assertFalse(InferenceMutex.isLocked())

            val second = CallL1.execute<String>(deadlineMs = 30L, scope = scope) {
                Triple("ok", "ON_DEVICE", "{}")
            }
            assertEquals("SLOT_LOST", second.error)
        } finally {
            blocker.complete(Unit)
            scope.cancel()
        }
    }

    @Test
    fun `cancellation propagates and releases mutex`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val blocker = CompletableDeferred<Unit>()
        val job = scope.async {
            CallL1.execute<String>(deadlineMs = 5_000L, scope = scope) {
                started.complete(Unit)
                blocker.await()
                Triple("ok", "ON_DEVICE", "{}")
            }
        }
        started.await()
        assertTrue(InferenceMutex.isLocked())
        job.cancel()
        val caught = runCatching { job.await() }.exceptionOrNull()
        assertTrue(caught is CancellationException)
        assertFalse(InferenceMutex.isLocked())
        blocker.complete(Unit)
        scope.cancel()
    }

    @Test
    fun `cancellation during settle wait propagates and releases mutex`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val settleEntered = CompletableDeferred<Unit>()
        val blocker = CompletableDeferred<Unit>()
        val job = scope.async {
            CallL1.execute<String>(
                deadlineMs = 25L,
                settleCeilingMs = 5_000L,
                scope = scope,
                onDeadline = { settleEntered.complete(Unit) },
            ) {
                blocker.await()
                Triple("late", "ON_DEVICE", "{}")
            }
        }
        settleEntered.await()
        assertTrue(InferenceMutex.isLocked())
        job.cancel()
        val caught = runCatching { job.await() }.exceptionOrNull()
        assertTrue(caught is CancellationException)
        assertFalse(InferenceMutex.isLocked())
        blocker.complete(Unit)
        scope.cancel()
    }

    @Test
    fun `error classification distinguishes BUSY and long-term quota`() {
        assertEquals("BUSY", classifyL1Error(RuntimeException("AICore BUSY error 601")))
        assertEquals(
            "BUSY",
            classifyL1Error(
                RuntimeException(
                    "[ErrorCode 9] Inference failed",
                    IllegalStateException("AICore failed with error type 2-INFERENCE_ERROR and error code 9-BUSY: Inference failed."),
                ),
            ),
        )
        assertEquals("BUSY", classifyL1Error(RuntimeException("[ErrorCode 9] Transient failure")))
        assertEquals("QUOTA_LONG_TERM", classifyL1Error(RuntimeException("Daily quota limit 608")))
        assertEquals("OTHER", classifyL1Error(RuntimeException("Unexpected internal state")))
    }

    @Test
    fun `extractNumericCode parses positive and negative codes including ErrorCode 9 and 9-BUSY`() {
        assertEquals(
            "9",
            CallL1.extractNumericCode(
                "[ErrorCode 9] AICore failed with error type 2-INFERENCE_ERROR and error code 9-BUSY: Inference failed.",
            ),
        )
        assertEquals("9", CallL1.extractNumericCode("AICore error code 9-BUSY: Inference failed."))
        assertEquals("9", CallL1.extractNumericCode("9-BUSY: Inference failed."))
        assertEquals(
            "-110",
            CallL1.extractNumericCode(
                "[ErrorCode -110] Caught IllegalArgumentException or NullPointerException: Invalid arguments were provided to the request.",
            ),
        )
        assertEquals("601", CallL1.extractNumericCode("AICore BUSY error 601"))
    }

    @Test
    fun `BUSY backoff retries at 250, 500, 1000 ms while releasing mutex and succeeds on 4th attempt`() = runBlocking {
        var attempts = 0
        val observedWaits = mutableListOf<Long>()
        val mutexLockedDuringWait = mutableListOf<Boolean>()
        val res = CallL1.execute<String>(
            deadlineMs = 1_000L,
            retryOnBusy = true,
            delayFn = { waitMs ->
                observedWaits.add(waitMs)
                mutexLockedDuringWait.add(InferenceMutex.isLocked())
            },
        ) {
            attempts++
            if (attempts <= 3) {
                throw RuntimeException("[ErrorCode 9] AICore failed with error code 9-BUSY: Inference failed.")
            }
            Triple("ok_after_backoff", "ON_DEVICE", "{}")
        }
        assertEquals(4, attempts)
        assertEquals(listOf(250L, 500L, 1_000L), observedWaits)
        assertEquals(listOf(false, false, false), mutexLockedDuringWait)
        assertEquals("ok_after_backoff", res.data)
        assertEquals(null, res.error)
        assertEquals(3, res.busyRetries)
        assertEquals(1_750L, res.busyWaitMs)
        assertFalse(InferenceMutex.isLocked())
    }

    @Test
    fun `BUSY backoff supports full k 0 to 4 schedule (5 retries totaling 7750 ms) with optional jitter`() = runBlocking {
        var attempts = 0
        val observedWaits = mutableListOf<Long>()
        val resSuccess = CallL1.execute<String>(
            deadlineMs = 1_000L,
            retryOnBusy = true,
            delayFn = { waitMs -> observedWaits.add(waitMs) },
            jitterFn = { 0.0 },
        ) {
            attempts++
            if (attempts <= 5) {
                throw RuntimeException("[ErrorCode 9] Request cannot be processed. Either your app is out of usage quota (try again later)")
            }
            Triple("recovered_on_6th", "ON_DEVICE", "{}")
        }
        assertEquals(6, attempts)
        assertEquals(listOf(250L, 500L, 1_000L, 2_000L, 4_000L), observedWaits)
        assertEquals("recovered_on_6th", resSuccess.data)
        assertEquals(null, resSuccess.error)
        assertEquals(5, resSuccess.busyRetries)
        assertEquals(7_750L, resSuccess.busyWaitMs)

        // Jitter u in [-0.2, 0.2] scales backoff and stops after 5 retries (6th BUSY response)
        val jitteredWaits = mutableListOf<Long>()
        val resExhausted = CallL1.execute<String>(
            deadlineMs = 1_000L,
            retryOnBusy = true,
            delayFn = { waitMs -> jitteredWaits.add(waitMs) },
            jitterFn = { 0.2 },
        ) {
            throw RuntimeException("[ErrorCode 9] Request cannot be processed.")
        }
        assertEquals(listOf(300L, 600L, 1_200L, 2_400L, 4_800L), jitteredWaits)
        assertEquals("BUSY", resExhausted.error)
        assertEquals("9", resExhausted.errorCode)
        assertEquals(5, resExhausted.busyRetries)
        assertEquals(9_300L, resExhausted.busyWaitMs)
        assertFalse(InferenceMutex.isLocked())
    }

    @Test
    fun `effectiveOutputChars falls back to decoded JSON when generateObject rawText is blank`() {
        val sampleJson = """{"s1_start":0,"s2_end":12,"s3_type":"QUANTITATIVE","s4_worth":"HIGH","s5_uncited":false}"""
        assertEquals(sampleJson.length, AndroidL1Bridge.effectiveOutputChars("", sampleJson))
        assertEquals(sampleJson.length, AndroidL1Bridge.effectiveOutputChars(null, sampleJson))
        assertEquals(10, AndroidL1Bridge.effectiveOutputChars("{\"ok\":123}", sampleJson))
        assertEquals(0, AndroidL1Bridge.effectiveOutputChars("", null))
    }

    @Test
    fun `retryOnBusy false returns ErrorCode 9 immediately without backoff`() = runBlocking {
        var attempts = 0
        val observedWaits = mutableListOf<Long>()
        val res = CallL1.execute<String>(
            deadlineMs = 1_000L,
            retryOnBusy = false,
            delayFn = { waitMs -> observedWaits.add(waitMs) },
        ) {
            attempts++
            throw RuntimeException("[ErrorCode 9] AICore failed with error code 9-BUSY: Inference failed.")
        }
        assertEquals(1, attempts)
        assertTrue(observedWaits.isEmpty())
        assertEquals("BUSY", res.error)
        assertEquals("9", res.errorCode)
        assertFalse(InferenceMutex.isLocked())
    }

    @Test
    fun `CallL1 execute captures errorCode and rootCause chain on failure`() = runBlocking {
        val root = IllegalArgumentException("WorthG is not a basic type")
        val outer = RuntimeException("[ErrorCode -110] Wrapped error", root)
        val res = CallL1.execute<String>(deadlineMs = 1_000L) {
            throw outer
        }
        assertEquals(null, res.data)
        assertEquals("-110", res.errorCode)
        assertEquals("OTHER", res.error)
        assertTrue(res.rootCause?.contains("IllegalArgumentException: WorthG is not a basic type") == true)
    }

    @Test
    fun `SchemaJsonDecoder validates and canonicalizes flat and nested schemas`() {
        val triageRaw = """{"s1_atoms":[{"a1_start":1,"a2_end":6,"a3_type":"QUANTITATIVE"}],"s2_worth":"HIGH","s3_uncited":false,"s4_bib":[0]}"""
        val triageDecoded = SchemaJsonDecoder.decodeAndCanonicalize("TriageV1", triageRaw)
        assertTrue(triageDecoded.isSuccess, triageDecoded.exceptionOrNull()?.message)

        val wrappedRaw = """
            ```json
            {"s1_start":1,"s2_end":6,"s3_type":"QUANTITATIVE","s4_worth":"HIGH","s5_uncited":false,}
            ```
        """.trimIndent()
        val flatDecoded = SchemaJsonDecoder.decodeAndCanonicalize("TriageFlatV1", wrappedRaw)
        assertTrue(flatDecoded.isSuccess, flatDecoded.exceptionOrNull()?.message)
        assertTrue(flatDecoded.getOrNull()?.contains(""""s4_worth":"HIGH"""") == true)
    }

    @Test
    fun `BundledRuntimeConfig and AndroidOutputCaps match locked Phase 0B constants`() {
        assertEquals(40, BundledRuntimeConfig.REASONING_WORD_CAP)
        assertEquals(30_000L, BundledRuntimeConfig.L1_DEADLINE_MS)
        assertEquals(120_000L, BundledRuntimeConfig.L1_SETTLE_CEILING_MS)
        assertEquals("ON_SETTLE", BundledRuntimeConfig.L1_SLOT_RELEASE)
        assertEquals(0.25, BundledRuntimeConfig.BM25_MIN_COV)
        assertEquals("p2.1", BundledRuntimeConfig.PROMPT_VERSION)
        assertFalse(BundledRuntimeConfig.SPIKE_S_A1_PRIMARY)
        assertFalse(BundledRuntimeConfig.SPIKE_S_A2_PRIMARY)
        assertTrue(BundledRuntimeConfig.SPIKE_S_A3_PRIMARY)
        assertTrue(BundledRuntimeConfig.USE_FLAT_SCHEMA_FALLBACK)
        assertTrue(BundledRuntimeConfig.USE_B5_TEXT_JSON_FALLBACK)

        assertEquals(50, AndroidOutputCaps.forSchema("TriageFlatV1"))
        assertEquals(212, AndroidOutputCaps.forSchema("VerdictFlatV1"))
        assertEquals(196, AndroidOutputCaps.forSchema("VerdictFlatV1_cap30"))
        assertEquals(196, AndroidOutputCaps.forSchema("VerdictV1_cap30"))
        assertEquals(145, AndroidOutputCaps.forSchema("B5CheckV1"))
        assertEquals(145, AndroidOutputCaps.forSchema("B5CheckV1_text_json"))
        assertEquals(71, AndroidOutputCaps.forSchema("O2PhysicalExtractFlatV1"))

        assertEquals("TriageFlatV1", BundledRuntimeConfig.activeSchemaIdFor("TriageV1"))
        assertEquals("VerdictFlatV1", BundledRuntimeConfig.activeSchemaIdFor("VerdictV1"))
        assertEquals("B5CheckV1_text_json", BundledRuntimeConfig.activeSchemaIdFor("B5CheckV1"))
        assertEquals("O2PhysicalExtractFlatV1", BundledRuntimeConfig.activeSchemaIdFor("O2PhysicalExtractV1"))
    }
}
