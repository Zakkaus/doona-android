package dev.doona.android.report

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.SubscriptionFetchStage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File

internal const val ACTION_COMMANDS = "start|stop|restore|setLogLevel|export"
internal val ACTION_CODES = ErrorCode.entries.map { it.name } + FailureReason.entries.map { it.name } + listOf("ok", "ForegroundStartNotAllowed", "IOException", "config_invalid", "unsupported_feature", "resource_budget", "tunnel_io", "internal")
private val codes = ACTION_CODES.joinToString("|")

// Allow values, not just characters: even a single-label host or token can be an ASCII identifier.
internal val ACTION_TEXT = "command=(?:$ACTION_COMMANDS) phase=(?:dispatch|complete|deadline|write|reset|retry) " +
    "outcome=(?:ok|failed|superseded|partial) code=(?:$codes)(?: elapsedMs=\\d{1,19})?"
internal val actionText = Regex(ACTION_TEXT)
internal const val SUBSCRIPTION_READY_TIMEOUT = "subscription-refresh: core readiness timed out"

internal enum class SubscriptionOperation(val wire: String) { Add("add"), Refresh("refresh") }

private val subscriptionCodes = setOf(
    "fetch_failed", "route_unavailable", "store_unavailable", "publication_degraded", "publication_rejected",
    "state_conflict", "resource_not_found", "capability_not_supported", "temporarily_unavailable",
    "unsupported_value", "request_too_large", "invalid_request", "invalid_json", "rate_limited",
)
private val subscriptionStages = SubscriptionFetchStage.entries.joinToString("|") { it.wire }
internal val subscriptionEventText = Regex(
    "subscription (?:add|refresh) failed stage=(?:$subscriptionStages|request) " +
        "code=(?:${subscriptionCodes.joinToString("|")}|$codes)(?: httpStatus=[1-5]\\d{2})? elapsedMs=\\d{1,19}",
)

// An event is a line, not a document.
private const val MAX_TEXT = 200

/** How severe an app event is. */
enum class AppEventLevel { Info, Warn }

/** Optional identifiers come from structured records, never from parsing log text. */
data class AppEvent(
    val atEpochMs: Long,
    val level: AppEventLevel,
    val text: String,
    val visitedDomain: String? = null,
    val appPackage: String? = null,
)

/** The app and VPN share this log for the lifetime of the process. */
internal object AppEvents : AppEventLog() {
    const val CAPACITY = 200
}

/**
 * The last [AppEvents.CAPACITY] events, oldest first, for the diagnostic report. Writable from any thread.
 * Event text follows ARCH D21 (`VpnLog`): no URL, node address, credential, DNS name or exception message.
 */
internal open class AppEventLog {
    private val installLock = Any()

    @Volatile
    private var ring = AppEventRing()

    internal fun install(io: CoroutineDispatcher = Dispatchers.IO, file: () -> File) = synchronized(installLock) {
        val previous = ring
        ring = AppEventRing(file, io, previous.startupEvents())
        previous.close()
    }

    fun record(
        level: AppEventLevel,
        text: String,
        atEpochMs: Long = System.currentTimeMillis(),
        visitedDomain: String? = null,
        appPackage: String? = null,
    ): AppEvent {
        val event = AppEvent(atEpochMs, level, text.take(MAX_TEXT), visitedDomain, appPackage)
        synchronized(installLock) { ring.add(event) }
        return event
    }

    internal fun action(command: String, phase: String, outcome: String, code: String, elapsedMs: Long? = null): AppEvent {
        val level = if (outcome == "failed" || outcome == "partial") AppEventLevel.Warn else AppEventLevel.Info
        val elapsed = elapsedMs?.let { " elapsedMs=$it" }.orEmpty()
        return record(level, "command=$command phase=$phase outcome=$outcome code=$code$elapsed")
    }

    internal fun subscriptionFailure(operation: SubscriptionOperation, failure: Throwable, elapsedMs: Long): AppEvent {
        val error = failure as? EngineException
        val fetch = error?.subscriptionFetch
        val stage = fetch?.stage?.wire ?: "request"
        val code = error?.nativeCode?.takeIf { it in subscriptionCodes } ?: (error?.code ?: ErrorCode.Internal).name
        val status = fetch?.httpStatus?.let { " httpStatus=$it" }.orEmpty()
        return record(AppEventLevel.Warn, "subscription ${operation.wire} failed stage=$stage code=$code$status elapsedMs=$elapsedMs")
    }

    /** The events kept in memory now, oldest first. Never waits for disk. */
    fun snapshot(): List<AppEvent> = ring.snapshot()

    internal suspend fun reportSnapshot(): List<AppEvent> = ring.loadedSnapshot()

    /** Only allowlisted actions from this process go into a new crash file. */
    internal fun breadcrumbs(limit: Int): List<AppEvent> = ring.breadcrumbs(limit)

    /** Drops every event; for tests, which share the process. */
    internal fun clear() = synchronized(installLock) {
        val previous = ring
        ring = AppEventRing()
        previous.close()
    }
}
