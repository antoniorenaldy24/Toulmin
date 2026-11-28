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
        assertFalse(InferenceMutex.isLocked())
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
}
