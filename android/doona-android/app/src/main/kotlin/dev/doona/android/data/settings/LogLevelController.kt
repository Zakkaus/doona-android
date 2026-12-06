package dev.doona.android.data.settings

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.report.AppEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Where 除錯's end outlives the process: a wall-clock time in milliseconds, null when no capture runs. */
interface DebugCaptureStore {
    suspend fun debugUntil(): Long?

    suspend fun setDebugUntil(wallMs: Long?)
}

/**
 * The level honk logs at. A fresh honk starts at Info; Debug's end is kept in [saved], so a new process puts an unexpired
 * Debug back ([restore]) and still ends it on time, on the [wall] clock since [clock] may restart.
 */
class LogLevelController(
    private val applyLevel: suspend (RvLogLevel) -> Result<Unit>,
    private val scope: CoroutineScope,
    private val saved: DebugCaptureStore? = null,
    private val wall: () -> Long = System::currentTimeMillis,
    private val clock: () -> Long,
) {
    private val edits = Mutex()
    private var expiry: Job? = null
    private var resetStarted = false // Guarded by edits; prevents another reset while the retry is pending.
    private val current = MutableStateFlow(RvLogLevel.Info)
    val level: StateFlow<RvLogLevel> = current.asStateFlow()

    private val deadline = MutableStateFlow<Long?>(null)

    /** In the injected monotonic clock's milliseconds; null when no Debug capture is active. */
    val debugDeadlineMs: StateFlow<Long?> = deadline.asStateFlow()

    fun remainingMs(): Long = deadline.value?.let { (it - clock()).coerceAtLeast(0) } ?: 0

    // The core can commit even if the caller leaves; the process scope then publishes the result and owns the timer.
    suspend fun set(level: RvLogLevel): Result<Unit> = scope.async {
        edits.withLock {
            applyLevel(level).onSuccess { started(level, DEBUG_CAPTURE_MS) }
        }
    }.await()

    /** Puts back the Debug an earlier process left with time to run, until the end it saved. */
    fun restore(): Job = scope.launch {
        val until = saved?.let { store -> stored { store.debugUntil() } } ?: return@launch
        edits.withLock {
            val left = until - wall()
            when {
                current.value == RvLogLevel.Debug -> Unit
                left in 1..DEBUG_CAPTURE_MS -> applyLevel(RvLogLevel.Debug).onSuccess { started(RvLogLevel.Debug, left) }
                else -> save(null)
            }
        }
    }

    /** The caller holds [edits]; honk took [level], and a Debug one runs for [forMs]. */
    private suspend fun started(level: RvLogLevel, forMs: Long) {
        val debug = level == RvLogLevel.Debug
        expiry?.cancel()
        resetStarted = false
        deadline.value = if (debug) clock() + forMs else null
        current.value = level
        expiry = if (debug) {
            scope.launch {
                delay(remainingMs())
                expireIfDue()
            }
        } else {
            null
        }
        save(if (debug) wall() + forMs else null)
    }

    /** A write that fails leaves the old end: a new process then restores Debug at most until it. */
    private suspend fun save(wallMs: Long?) {
        val store = saved ?: return
        stored { store.setDebugUntil(wallMs) }
    }

    private suspend fun <T> stored(use: suspend () -> T): T? = try {
        use()
    } catch (_: IOException) {
        null
    }

    /** Ends Debug without changing a manually selected Error, Warn or Info level. */
    internal fun endCapture(): Job = scope.launch {
        edits.withLock { reset() }
    }

    /** Handler delays use uptime, so an interaction also checks the elapsed clock after deep sleep. */
    internal fun expireIfDue(): Job? {
        if (!due()) return null
        return scope.launch { edits.withLock { if (due()) reset() } }
    }

    private fun due(): Boolean = deadline.value?.let { clock() >= it } == true

    private suspend fun reset() {
        if (current.value != RvLogLevel.Debug || resetStarted) return
        resetStarted = true
        expiry?.cancel()
        expiry = null
        applyReset().onFailure { failure ->
            val code = (failure as? EngineException)?.code ?: ErrorCode.Internal
            AppEvents.action("setLogLevel", "reset", "failed", code.name)
            expiry = scope.launch {
                delay(RESET_RETRY_MS)
                edits.withLock {
                    expiry = null
                    applyReset().onFailure { resetStarted = false }
                }
            }
        }
    }

    private suspend fun applyReset(): Result<Unit> = applyLevel(RvLogLevel.Info).onSuccess {
        deadline.value = null
        current.value = RvLogLevel.Info
        save(null)
    }

    companion object {
        private const val DEBUG_CAPTURE_MS = 60 * 60 * 1_000L
        private const val RESET_RETRY_MS = 1_000L
    }
}
