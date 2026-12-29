package dev.doona.android.feature.subscriptions

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.attempt
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.OperationStatus
import dev.doona.android.honk.Provider
import dev.doona.android.honk.ProviderKind
import dev.doona.android.honk.catalogException
import dev.doona.android.honk.errorCode
import dev.doona.android.honk.fetchDetails
import dev.doona.android.honk.finished
import dev.doona.android.honk.unconfirmed
import dev.doona.android.report.AppEvents
import dev.doona.android.report.SubscriptionOperation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/** 訂閱 as the page draws it: the page's state, the subscriptions updating now, and whether the first read is running. */
@Immutable
internal data class SubsUiState(val page: RvSubsState, val updating: Set<String> = emptySet(), val loading: Boolean = false, val readError: ErrorCode? = null)

/**
 * What the view model keeps besides honk's providers: updates running, the last one that failed, the delete asked and
 * the last delete honk refused, each failure with its code.
 */
internal data class SubsLocal(
    val updating: Set<String> = emptySet(),
    val failed: RvSubFailure? = null,
    val deletingId: String? = null,
    val deleteFailed: RvSubFailure? = null,
    /** [failed]'s provider as first read after it. */
    val failedSeen: Provider? = null,
    val readError: ErrorCode? = null,
)

/**
 * 訂閱: honk's subscription providers mapped to the page ([listed] null until the first read ends), with the updates
 * the user started or honk reports running, the banner of the last one that failed (or of a provider whose last fetch failed, by honk's
 * `last_error`), the delete question, and the banner of a delete honk refused. [files] say which file declares each.
 */
internal fun subsUiState(listed: List<Provider>?, local: SubsLocal, nowEpochMs: Long, files: HonkConfig? = null): SubsUiState {
    val providers = listed.orEmpty().filter { it.kind == ProviderKind.Subscription }
    val ids = providers.map { it.id }.toSet()
    val updating = (local.updating intersect ids) + providers.filter { it.refreshing }.map { it.id }
    val reported = providers.firstNotNullOfOrNull { p -> p.lastError?.takeIf { p.id !in updating }?.let { RvSubFailure(p.id, it.errorCode(), it.fetchDetails()) } }
    val failed = local.failed?.takeIf { it.id in ids } ?: reported
    return SubsUiState(
        page = RvSubsState(
            providers.map { rvSubscription(it, files) },
            nowEpochMs,
            failed,
            local.deletingId?.takeIf { it in ids },
            local.deleteFailed?.takeIf { it.id in ids },
        ),
        updating = updating,
        loading = listed == null && local.readError == null,
        readError = local.readError,
    )
}

/**
 * The subscriptions page's state holder (plan §2.2): reads honk's providers on [io] at start and after each update or
 * delete, and updates and removes them. honk pushes nothing, so the list is as last read, and read again each second
 * while it reports a refresh running.
 */
internal class SubscriptionsViewModel(
    private val api: NativeApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val localNetwork: LocalNetworkAccess = LocalNetworkAccess { true },
) : ViewModel() {
    private val catalog = NativeCatalog(api)
    private val providers = MutableStateFlow<List<Provider>?>(null)
    private val local = MutableStateFlow(SubsLocal())
    private val config = NativeConfig(api)

    /** honk's configuration files, read again once a subscription is declared in none of them. */
    private val files = MutableStateFlow<HonkConfig?>(null)
    private var reading: Job? = null

    val uiState: StateFlow<SubsUiState> =
        combine(providers, local, files) { providers, local, files -> subsUiState(providers, local, clock(), files) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), subsUiState(providers.value, local.value, clock()))

    /** Reads the providers again; a failed read keeps the list last read (none before the first). */
    fun load() {
        reading?.cancel()
        reading = viewModelScope.launch {
            val read = withCatalog { providers() }
            read.onSuccess { list ->
                providers.value = list
                local.update { it.seen(list) }
            }
            local.update { it.copy(readError = read.exceptionOrNull()?.errorCode()) }
            // Until the files are read 刪除 is held.
            if (!files.value.declares(read.getOrNull().orEmpty())) withCatalog { config.config() }.onSuccess { files.value = it }
            if (read.getOrNull()?.any { it.refreshing } == true) {
                delay(REFRESH_POLL_MS)
                load()
            }
        }
    }

    /**
     * Updates [id]; a second tap while it runs does nothing. A failure shows the banner until the next update starts, or
     * a read finds honk has fetched it again.
     * [answered] hears whether honk took it, which the page's state cannot tell apart from a failure honk reported before.
     */
    fun update(id: String, answered: (Boolean) -> Unit = {}) {
        var started = false
        local.update {
            started = id !in it.updating
            if (started) it.copy(updating = it.updating + id, failed = it.failed?.takeUnless { failed -> failed.id == id }) else it
        }
        if (!started) return
        viewModelScope.launch {
            val failure = withCatalog { refreshOrJoin(api, id, localNetwork) }.exceptionOrNull()
            local.update { it.failed(id, failure) }
            answered(failure == null)
            load()
        }
    }

    /**
     * Updates every subscription, one after another, as honk runs one refresh of each at a time; each card shows what its
     * update brought as its bar ends. [answered] once, at the end.
     */
    fun updateAll(answered: (Boolean) -> Unit = {}) {
        val ids = providers.value.orEmpty().filter { it.kind == ProviderKind.Subscription }.map { it.id }.filterNot { it in local.value.updating }
        if (ids.isEmpty()) return
        local.update { it.copy(updating = it.updating + ids, failed = null) }
        viewModelScope.launch {
            val first = refreshInTurn(ids) { id ->
                val result = withCatalog { refreshOrJoin(api, id, localNetwork) }
                result.onSuccess { now -> providers.update { list -> list?.map { if (it.id == now.id) now else it } } }
                local.update { it.failed(id, result.exceptionOrNull()) }
                result.getOrThrow()
            }
            answered(first == null)
            load()
        }
    }

    /** Asks to delete [id], or closes the question when null. */
    fun delete(id: String?) = local.update { it.copy(deletingId = id) }

    /**
     * Deletes [id] after the question (重試 on the banner, again). A refusal leaves it in the list, with the banner saying
     * why. Nothing is sent while 刪除 is held ([RvSubscription.deleteHeld]).
     */
    fun confirmDelete(id: String) {
        local.update { it.copy(deletingId = null) }
        if (providers.value?.firstOrNull { it.id == id }?.let { rvSubscription(it, files.value).deleteHeld } != null) return
        local.update { it.copy(deleteFailed = null) }
        viewModelScope.launch {
            val code = withCatalog { removeProvider(id) }.exceptionOrNull()?.errorCode()
            if (code != null) local.update { it.copy(deleteFailed = RvSubFailure(id, code)) }
            load()
        }
    }

    /** [action] on honk's catalog on [io], through [attempt]. */
    private suspend fun <T> withCatalog(action: suspend NativeCatalog.() -> T): Result<T> = attempt { withContext(io) { catalog.action() } }
}

/** How often a refresh honk reports running is read again, as honk asks of its operations. */
internal const val REFRESH_POLL_MS = 1_000L

/**
 * Runs [refresh] on each of [items] in turn (honk queues at most 16): one that fails does not hold the others back, and a
 * cancellation stops the rest. Returns the first that failed with its failure, null when none did.
 */
internal suspend fun <T> refreshInTurn(items: List<T>, refresh: suspend (T) -> Unit): Pair<T, Throwable>? {
    var first: Pair<T, Throwable>? = null
    for (item in items) {
        // refresh blocks: a cleared ViewModel stops between two.
        currentCoroutineContext().ensureActive()
        val failure = attempt { refresh(item) }.exceptionOrNull() ?: continue
        if (first == null) first = item to failure
    }
    return first
}

/**
 * [refreshAsking], except that a refresh honk refuses because one is running waits for that one and takes its outcome:
 * the operation honk names, or for one it does not name (its own interval's) the provider until it stops refreshing.
 * Returns the provider as that refresh left it.
 */
internal suspend fun NativeCatalog.refreshOrJoin(api: NativeApi, id: String, localNetwork: LocalNetworkAccess): Provider {
    val started = TimeSource.Monotonic.markNow()
    return attempt { refreshJoining(api, id, localNetwork) }.onFailure {
        AppEvents.subscriptionFailure(SubscriptionOperation.Refresh, it, started.elapsedNow().inWholeMilliseconds)
    }.getOrThrow()
}

private suspend fun NativeCatalog.refreshJoining(api: NativeApi, id: String, localNetwork: LocalNetworkAccess): Provider {
    try {
        return refreshAsking(id, localNetwork)
    } catch (busy: EngineException) {
        if (busy.code != ErrorCode.Busy) throw busy
        val running = busy.operationId ?: return followRefreshing(id, busy)
        val operation = unconfirmed { api.finished("/api/v1/operations/$running") }
        if (operation.status == OperationStatus.Failed) throw failure(operation, id)
        return unconfirmed { provider(id) }
    }
}

/** Waits while honk reports [id] refreshing, then takes its `last_error`; [busy] when it reports no refresh. */
private suspend fun NativeCatalog.followRefreshing(id: String, busy: EngineException): Provider {
    var provider = runCatching { provider(id) }.getOrNull()?.takeIf { it.refreshing } ?: throw busy
    while (provider.refreshing) {
        delay(REFRESH_POLL_MS)
        provider = unconfirmed { provider(id) }
    }
    provider.lastError?.let { throw it.catalogException() }
    return provider
}

/** [id]'s update ended: a [failure] shows the banner with its code, until the next update starts. */
private fun SubsLocal.failed(id: String, failure: Throwable?) = copy(
    updating = updating - id,
    failed = failure?.let { RvSubFailure(id, it.errorCode(), (it as? EngineException)?.subscriptionFetch) } ?: failed,
    failedSeen = failedSeen.takeIf { failure == null },
)

/**
 * Drops the update's failure once honk's `updated_at` or `last_error` of that subscription changed since the first read
 * after it: honk fetched it again, and the banner follows honk.
 */
private fun SubsLocal.seen(read: List<Provider>): SubsLocal {
    val now = read.firstOrNull { it.id == failed?.id } ?: return this
    val then = failedSeen ?: return copy(failedSeen = now)
    val same = now.updatedAt == then.updatedAt && now.lastError?.code == then.lastError?.code && now.lastError?.details == then.lastError?.details
    return if (same) this else copy(failed = null)
}

/** How long a page's state keeps flowing after its last collector stops: a rotation does not restart it. */
internal const val STOP_MS = 5_000L
