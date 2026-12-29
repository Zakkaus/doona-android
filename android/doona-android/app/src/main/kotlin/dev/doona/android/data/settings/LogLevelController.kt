package dev.doona.android.data.settings

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.honk.NativeSettings
import dev.doona.android.report.AppEvents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlinx.coroutines.withContext
import java.io.IOException

/** Where the level outlives the process: 除錯's end, a wall-clock time in milliseconds (null when no capture runs), and the other levels' choice. */
interface DebugCaptureStore {
    suspend fun debugUntil(): Long?

    suspend fun setDebugUntil(wallMs: Long?)

    /** The Error, Warn or Info the person chose, which honk's override does not keep; null after a Debug capture or with no choice. */
    suspend fun level(): RvLogLevel?

    suspend fun setLevel(level: RvLogLevel?)
}

/** honk's log level, whose override has a version. */
interface HonkLogLevel {
    /**
     * Sets [level]; success carries the override's version. With [ifMatch], honk changes the level only while that
     * override still stands, and otherwise fails with [ErrorCode.Conflict].
     */
    suspend fun set(level: RvLogLevel, ifMatch: String?): Result<String?>

    /**
     * The level honk logs at now, null for `trace`, which the level page has no name for, and the version of the override
     * that set it: null while it is the configuration's own.
     */
    suspend fun level(): Result<Pair<RvLogLevel?, String?>>
}

/** [HonkLogLevel] over the native API, off the caller's thread. */
internal class NativeLogLevel(private val settings: NativeSettings, private val io: CoroutineDispatcher) : HonkLogLevel {
    override suspend fun set(level: RvLogLevel, ifMatch: String?) = call { settings.overrideLogLevel(level, ifMatch) }

    // No log settings reads as honk's default.
    override suspend fun level() = call {
        val log = settings.logSettings()
        val now = log?.level
        val level = RvLogLevel.entries.firstOrNull { it.name.lowercase() == now } ?: RvLogLevel.Info.takeUnless { now == "trace" }
        level to log?.levelVersion
    }

    private suspend fun <T> call(request: () -> T): Result<T> = try {
        Result.success(withContext(io) { request() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * The level honk logs at. A fresh honk starts at Info; the choice of Error, Warn or Info is kept in [saved], and Debug's end,
 * so a new process sets that level again ([restore]) or puts an unexpired Debug back and still ends it on time, on the [wall] clock since [clock] may restart. Debug's end resets only
 * its own override: a level set elsewhere, or by a configuration activation, stays and is shown instead.
 */
class LogLevelController(
    private val honk: HonkLogLevel,
    private val scope: CoroutineScope,
    private val saved: DebugCaptureStore? = null,
    private val wall: () -> Long = System::currentTimeMillis,
    private val clock: () -> Long,
) {
    private val edits = Mutex()
    private var version: String? = null // Guarded by edits; the override the running capture set.
    private var expiry: Job? = null
    private var resetStarted = false // Guarded by edits; prevents another reset while the retry is pending.
    private val current = MutableStateFlow(RvLogLevel.Info)
    val level: StateFlow<RvLogLevel> = current.asStateFlow()
    private val tracing = MutableStateFlow(false)

    /** honk logs at `trace`: [level] then reads Debug, the nearest it has, and 日誌檢視 asks for Trace. */
    val traced: StateFlow<Boolean> = tracing.asStateFlow()

    private val deadline = MutableStateFlow<Long?>(null)

    /** In the injected monotonic clock's milliseconds; null when no Debug capture is active. */
    val debugDeadlineMs: StateFlow<Long?> = deadline.asStateFlow()

    fun remainingMs(): Long = deadline.value?.let { (it - clock()).coerceAtLeast(0) } ?: 0

    // The core can commit even if the caller leaves; the process scope then publishes the result and owns the timer.
    suspend fun set(level: RvLogLevel): Result<Unit> = scope.async {
        edits.withLock {
            honk.set(level, null).map { started(level, DEBUG_CAPTURE_MS, it) }
        }
    }.await()

    /**
     * Shows the level honk has now. A configuration activation or a later set replaces the override, so a Debug capture
     * whose override is gone ends here, its timer and saved end with it, though the level may still read Debug.
     */
    fun refresh(): Job = scope.launch {
        edits.withLock {
            val (now, standing) = honk.level().getOrNull() ?: return@withLock
            show(now)
            if (standing == version || deadline.value == null) return@withLock
            expiry?.cancel()
            expiry = null
            resetStarted = false
            version = null
            deadline.value = null
            save(null)
        }
    }

    /** Puts back the Debug an earlier process left with time to run, until the end it saved, else the level chosen last. */
    fun restore(): Job = scope.launch {
        val store = saved ?: return@launch
        val until = stored { store.debugUntil() }
        val chosen = stored { store.level() }
        edits.withLock {
            val left = until?.let { it - wall() }
            when {
                current.value == RvLogLevel.Debug -> Unit

                left != null && left in 1..DEBUG_CAPTURE_MS -> honk.set(RvLogLevel.Debug, null).onSuccess { started(RvLogLevel.Debug, left, it) }

                else -> {
                    if (until != null) save(null)
                    chosen?.let { level -> honk.set(level, null).onSuccess { started(level, 0, it) } }
                }
            }
        }
    }

    /** The caller holds [edits]; honk took [level] as [override], and a Debug one runs for [forMs]. */
    private suspend fun started(level: RvLogLevel, forMs: Long, override: String?) {
        version = override
        val debug = level == RvLogLevel.Debug
        expiry?.cancel()
        resetStarted = false
        deadline.value = if (debug) clock() + forMs else null
        show(level)
        expiry = if (debug) {
            scope.launch {
                delay(remainingMs())
                edits.withLock {
                    expiry = null
                    reset()
                }
            }
        } else {
            null
        }
        save(if (debug) wall() + forMs else null)
        saved?.let { store -> stored { store.setLevel(level.takeUnless { debug }) } }
    }

    private fun show(level: RvLogLevel?) {
        tracing.value = level == null
        current.value = level ?: RvLogLevel.Debug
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
        if (deadline.value == null || resetStarted) return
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

    /**
     * Returns to Info while the capture's override stands. Once honk's level has moved on, the capture is over and the
     * level honk has now is shown; a failed read of it counts as a failed reset, which asks again.
     */
    private suspend fun applyReset(): Result<Unit> {
        val expected = version
        val now = if (expected == null) {
            honk.level().map { it.first }
        } else {
            val set = honk.set(RvLogLevel.Info, expected)
            if ((set.exceptionOrNull() as? EngineException)?.code == ErrorCode.Conflict) honk.level().map { it.first } else set.map { RvLogLevel.Info }
        }
        return now.map {
            version = null
            deadline.value = null
            show(it)
            save(null)
        }
    }

    companion object {
        private const val DEBUG_CAPTURE_MS = 60 * 60 * 1_000L
        private const val RESET_RETRY_MS = 1_000L
    }
}
