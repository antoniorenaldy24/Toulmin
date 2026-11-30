package app.toulmin.l1

import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

object InferenceMutex {
    private val mutex = Mutex()

    suspend fun lock() = mutex.lock()
    fun unlock() = mutex.unlock()
    fun isLocked(): Boolean = mutex.isLocked
    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}

object L1SessionState {
    @Volatile
    var localUnavailable: Boolean = false
        private set

    fun markLocalUnavailable() {
        localUnavailable = true
    }

    fun resetForTest() {
        localUnavailable = false
    }
}

data class L1CallResult<T>(
    val data: T?,
    val rawText: String?,
    val inferenceSource: String,
    val ms: Long,
    val error: String?,
    val errorClass: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val rootCause: String? = null,
    val busyRetries: Int = 0,
    val busyWaitMs: Long = 0L,
)

@OptIn(PublicPreviewAPI::class)
fun mapInferenceSource(source: InferenceSource?): String = when (source) {
    InferenceSource.ON_DEVICE -> "ON_DEVICE"
    InferenceSource.IN_CLOUD -> "IN_CLOUD"
    else -> "NONE"
}

fun classifyL1Error(t: Throwable): String {
    val chainMessages = generateSequence(t) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
    val msg = chainMessages.uppercase()
    val cls = generateSequence(t) { it.cause }
        .map { it.javaClass.simpleName.uppercase() }
        .joinToString(" ")
    val numericCode = generateSequence(t) { it.cause }
        .firstNotNullOfOrNull { CallL1.extractNumericCode(it.message) }
    return when {
        msg.contains("BUSY") || msg.contains("IN_PROGRESS") || numericCode == "9" || numericCode == "601" -> "BUSY"
        msg.contains("QUOTA") || msg.contains("LIMIT") || numericCode == "608" || numericCode == "609" -> "QUOTA_LONG_TERM"
        msg.contains("TRUNCATED") || msg.contains("UNEXPECTED END") -> "TRUNCATED"
        msg.contains("NETWORK") || cls.contains("IOEXCEPTION") -> "NETWORK"
        else -> "OTHER"
    }
}

object CallL1 {
    private val defaultScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Spec 04 §1.3: Android BUSY backoff k = 0..4 -> 250 ms * 2^k * (1 + u), u in [-0.2, 0.2]
    private val BUSY_BACKOFF_MS = longArrayOf(250L, 500L, 1_000L, 2_000L, 4_000L)

    suspend fun <T : Any> execute(
        deadlineMs: Long,
        settleCeilingMs: Long = 120_000L,
        scope: CoroutineScope = defaultScope,
        clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
        retryOnBusy: Boolean = true,
        delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
        jitterFn: () -> Double = { 0.0 },
        onBusyRetry: (retryAttempt: Int, waitMs: Long) -> Unit = { _, _ -> },
        onDeadline: () -> Unit = {},
        onLateResult: (T, String, String?) -> Unit = { _, _, _ -> },
        block: suspend () -> Triple<T, String, String?>,
    ): L1CallResult<T> {
        val maxRetries = if (retryOnBusy) BUSY_BACKOFF_MS.size else 0
        var totalBusyRetries = 0
        var totalBusyWaitMs = 0L
        for (attempt in 0..maxRetries) {
            val result = executeOnce(
                deadlineMs = deadlineMs,
                settleCeilingMs = settleCeilingMs,
                scope = scope,
                clockMs = clockMs,
                onDeadline = onDeadline,
                onLateResult = onLateResult,
                block = block,
            )
            if (result.error != "BUSY" || !retryOnBusy || attempt >= BUSY_BACKOFF_MS.size || L1SessionState.localUnavailable) {
                return result.copy(
                    busyRetries = totalBusyRetries,
                    busyWaitMs = totalBusyWaitMs,
                )
            }
            val u = jitterFn().coerceIn(-0.2, 0.2)
            val waitMs = kotlin.math.round(BUSY_BACKOFF_MS[attempt] * (1.0 + u)).toLong().coerceAtLeast(1L)
            totalBusyRetries++
            totalBusyWaitMs += waitMs
            onBusyRetry(attempt + 1, waitMs)
            delayFn(waitMs)
        }
        return L1CallResult(
            data = null,
            rawText = null,
            inferenceSource = "NONE",
            ms = 0L,
            error = "BUSY",
            busyRetries = totalBusyRetries,
            busyWaitMs = totalBusyWaitMs,
        )
    }

    private suspend fun <T : Any> executeOnce(
        deadlineMs: Long,
        settleCeilingMs: Long,
        scope: CoroutineScope,
        clockMs: () -> Long,
        onDeadline: () -> Unit,
        onLateResult: (T, String, String?) -> Unit,
        block: suspend () -> Triple<T, String, String?>,
    ): L1CallResult<T> {
        if (L1SessionState.localUnavailable) {
            return L1CallResult(null, null, "NONE", 0L, "SLOT_LOST")
        }
        InferenceMutex.lock()
        try {
            val t0 = clockMs()
            val call = scope.async {
                try {
                    Result.success(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }
            val done = withTimeoutOrNull(deadlineMs) { call.await() }
            if (done == null) {
                onDeadline()
                val settled = withTimeoutOrNull(settleCeilingMs) {
                    call.join()
                    true
                }
                if (settled == null) {
                    L1SessionState.markLocalUnavailable()
                    return L1CallResult(null, null, "NONE", deadlineMs, "SLOT_LOST")
                }
                val lateOutcome = call.await().getOrNull()
                if (lateOutcome != null) {
                    onLateResult(lateOutcome.first, lateOutcome.second, lateOutcome.third)
                }
                return L1CallResult(null, null, "NONE", deadlineMs, "DEADLINE")
            }
            val elapsed = maxOf(0L, clockMs() - t0)
            return done.fold(
                onSuccess = { (data, src, rawText) ->
                    L1CallResult(data, rawText, src, elapsed, null)
                },
                onFailure = { e ->
                    val root = generateSequence(e.cause) { it.cause }.lastOrNull()
                    val code = generateSequence(e) { it.cause }
                        .firstNotNullOfOrNull { extractNumericCode(it.message) }
                    L1CallResult(
                        data = null,
                        rawText = null,
                        inferenceSource = "NONE",
                        ms = elapsed,
                        error = classifyL1Error(e),
                        errorClass = e.javaClass.name,
                        errorCode = code,
                        errorMessage = e.message,
                        rootCause = root?.let { "${it.javaClass.name}: ${it.message}" },
                    )
                },
            )
        } finally {
            if (InferenceMutex.isLocked()) {
                InferenceMutex.unlock()
            }
        }
    }

    internal fun extractNumericCode(message: String?): String? {
        if (message.isNullOrBlank()) return null
        val lower = message.lowercase()
        val markers = listOf(
            "errorcode ",
            "errorcode:",
            "error code ",
            "error code:",
            "code=",
            "code:",
            "code ",
            "status=",
            "status:",
            "status ",
            "error ",
            "error:",
            "#",
        )
        for (m in markers) {
            var searchFrom = 0
            while (searchFrom < lower.length) {
                val idx = lower.indexOf(m, startIndex = searchFrom)
                if (idx < 0) break
                var pos = idx + m.length
                while (pos < message.length && message[pos] == ' ') pos++
                val hasMinus = pos < message.length && message[pos] == '-'
                val digitStart = if (hasMinus) pos + 1 else pos
                val digits = message.substring(digitStart).takeWhile { it in '0'..'9' }
                if (digits.length in 1..5) return if (hasMinus) "-$digits" else digits
                searchFrom = idx + m.length
            }
        }
        // Fallback: <digits>-BUSY or standalone 3..4 digit integer token bounded by non-alphanumeric chars
        var i = 0
        while (i < message.length) {
            if (message[i] in '0'..'9') {
                val start = i
                while (i < message.length && message[i] in '0'..'9') i++
                val hasMinus = start > 0 && message[start - 1] == '-' &&
                    (start - 1 == 0 || !message[start - 2].isLetterOrDigit())
                val prevOk = hasMinus || start == 0 || !message[start - 1].isLetterOrDigit()
                val isBusySuffix = !hasMinus && lower.startsWith("-busy", startIndex = i)
                val nextOk = i == message.length || !message[i].isLetterOrDigit()
                val len = i - start
                if (prevOk && (isBusySuffix || (nextOk && len in 3..4))) {
                    val token = message.substring(start, i)
                    return if (hasMinus) "-$token" else token
                }
            } else {
                i++
            }
        }
        return null
    }
}
