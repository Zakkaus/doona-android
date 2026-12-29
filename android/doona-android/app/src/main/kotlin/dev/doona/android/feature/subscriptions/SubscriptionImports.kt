package dev.doona.android.feature.subscriptions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.SubscriptionFetchDetails
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.localnetwork.entry
import dev.doona.android.feature.localnetwork.localHost
import dev.doona.android.feature.localnetwork.refused
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.honk.HonkSocketError
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.Provider
import dev.doona.android.honk.ProviderKind
import dev.doona.android.honk.nativeJson
import dev.doona.android.report.AppEvents
import dev.doona.android.report.SubscriptionOperation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

/**
 * What an import was asked to fetch: the link, the name and User-Agent typed with it and the update [interval] chosen
 * for it, in seconds (0: no periodic refresh); each null for its default.
 */
@Immutable
data class ImportRequest(val url: String, val name: String?, val userAgent: String?, val interval: Int? = null) {
    // The link and the User-Agent stay out of logs (D21).
    override fun toString() = "ImportRequest([redacted])"

    internal val providerName: String get() = name ?: subscriptionHost(url)
}

/**
 * The import in flight and how the last one ended. [lastId] names the latest import started, which a page compares
 * with the one it follows; [request] is what that import fetches; [error] is how it failed and [added] the
 * subscription it added, once it ended, [degraded] when honk published its nodes while it runs degraded. [providerId]
 * is the provider the import created, and [replacing] the failed one it has still to take the place of.
 */
@Immutable
internal data class ImportState(
    val busy: Boolean = false,
    val error: ErrorCode? = null,
    val fetchFailure: SubscriptionFetchDetails? = null,
    val lastId: Long = 0,
    val request: ImportRequest? = null,
    val added: RvSubscription? = null,
    val providerId: String? = null,
    val providerRequest: ImportRequest? = null,
    val degraded: Boolean = false,
    val replacing: String? = null,
)

/**
 * The one subscription import in flight, kept above the pages that add one: honk's add cannot be cancelled, so a page
 * that is left during a slow import must neither lose it nor let the page it returns to start a second one that also
 * commits. The import adds a provider to honk on [io] and runs in [scope], which outlives every page. honk requires a
 * name, so a request with none is named by its link's host; a name already in use fails with
 * [ErrorCode.DuplicateProviderName]. A failed first fetch can be retried on its provider, with another User-Agent or
 * interval too. A corrected link replaces an unfetched provider of the same name, which is deleted only once honk has
 * added the new one; other failed providers stay in the list. A create whose operation was lost is looked up by its
 * name, not sent again.
 */
internal class SubscriptionImports(
    private val api: NativeApi,
    private val localNetwork: LocalNetworkAccess,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** 設定's 更新間隔 in seconds, given to a new provider whose request chose none; null leaves honk's default. */
    val defaultInterval: suspend () -> Int? = { null },
) {
    private val current = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = current.asStateFlow()

    /** Starts importing [request] and returns its id, or does nothing and returns null while an import is running. */
    fun start(request: ImportRequest): Long? {
        val (id, lostCreate) = claim(request) ?: return null
        scope.launch {
            val started = TimeSource.Monotonic.markNow()
            val result = try {
                Result.success(add(request, lostCreate))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            val error = result.exceptionOrNull()
            if (error != null) AppEvents.subscriptionFailure(SubscriptionOperation.Add, error, started.elapsedNow().inWholeMilliseconds)
            current.update { state ->
                state.copy(
                    busy = false,
                    error = error?.errorCode(),
                    fetchFailure = (error as? EngineException)?.subscriptionFetch,
                    added = result.getOrNull()?.let { rvSubscription(it.first) },
                    degraded = result.getOrNull()?.second == true,
                )
            }
        }
        return id
    }

    /** Forgets a failed import whose provider has fetched since, as 更新 on 訂閱 does; true when it did. */
    suspend fun forgetFetched(): Boolean {
        val seen = current.value
        val id = seen.providerId?.takeIf { !seen.busy && seen.error != null } ?: return false
        val fetched = withContext(io) { runCatching { NativeCatalog(api).provider(id).updatedAt != null }.getOrDefault(false) }
        return fetched && current.compareAndSet(seen, ImportState(lastId = seen.lastId))
    }

    /** Leaves import [id] behind once it has failed: the next one neither retries nor replaces its provider. */
    fun leave(id: Long) = current.update { if (it.lastId == id && !it.busy && it.error != null) ImportState(lastId = id) else it }

    /** The provider [request] added, and whether honk published its nodes while it runs degraded. */
    private suspend fun add(request: ImportRequest, lostCreate: Boolean): Pair<Provider, Boolean> {
        if (onLocalNetwork(request.url) && !localNetwork.allowed()) throw EngineException(ErrorCode.LocalNetwork)
        return withContext(io) {
            val catalog = NativeCatalog(api)
            val provider = catalog.target(request, lostCreate, request.interval ?: defaultInterval())
            current.update { it.copy(providerId = provider.id, providerRequest = request) }
            try {
                catalog.refreshRetrying(provider.id, localNetwork) to false
            } catch (error: EngineException) {
                when (error.code) {
                    ErrorCode.NotFound -> current.update { it.copy(providerId = null, providerRequest = null) }

                    // honk published the new nodes: the subscription is added, and only its count is read again.
                    ErrorCode.PublicationDegraded -> return@withContext (runCatching { catalog.provider(provider.id) }.getOrNull() ?: provider) to true

                    else -> Unit
                }
                throw error
            }
        }
    }

    private suspend fun NativeCatalog.target(request: ImportRequest, lostCreate: Boolean, interval: Int?): Provider {
        val previous = current.value
        val kept = kept(previous, request.providerName)
        if (kept != null) {
            val original = checkNotNull(previous.providerRequest).copy(name = request.name)
            if (original == request) return kept
            if (kept.updatedAt == null) {
                if (original.url != request.url) return replaced(kept.id, request, interval)
                val edited = buildJsonObject {
                    if (original.userAgent != request.userAgent) put("user_agent", request.userAgent)
                    if (original.interval != request.interval && interval != null) put("update_interval", interval)
                }
                return if (edited.isEmpty()) kept else editProvider(kept.id, edited).provider
            }
        }
        if (previous.providerId != null) current.update { it.copy(providerId = null, providerRequest = null, replacing = null) }
        return created(request.providerName, request, lostCreate, interval)
    }

    /** The provider the last try created, if honk still has it, under [name] once a replacement left part way is finished. */
    private suspend fun NativeCatalog.kept(previous: ImportState, name: String): Provider? {
        val id = previous.providerId ?: return null
        val kept = try {
            provider(id)
        } catch (error: EngineException) {
            if (error.code != ErrorCode.NotFound) throw error
            return null
        }
        val failed = previous.replacing ?: return kept
        return takeOver(failed, id, name)
    }

    /**
     * Adds [request] in place of the provider [failed], which has its name: under a free name first, so that a link honk
     * refuses leaves [failed] as it is, and under its own once [failed] is deleted.
     */
    private suspend fun NativeCatalog.replaced(failed: String, request: ImportRequest, interval: Int?): Provider {
        val names = providers().map { it.name }
        val free = generateSequence(1) { it + 1 }.map { "import-$it" }.first { it !in names }
        val added = created(free, request, lostCreate = false, interval)
        current.update { it.copy(providerId = added.id, providerRequest = request, replacing = failed) }
        return takeOver(failed, added.id, request.providerName)
    }

    /** Deletes the provider [failed], then gives [added] its [name]; a retry may run both again. */
    private suspend fun NativeCatalog.takeOver(failed: String, added: String, name: String): Provider {
        removeProvider(failed)
        val renamed = editProvider(added, buildJsonObject { put("name", name) }).provider
        current.update { it.copy(replacing = null) }
        return renamed
    }

    private suspend fun NativeCatalog.created(name: String, request: ImportRequest, lostCreate: Boolean, interval: Int?): Provider {
        val listed = { providers().firstOrNull { it.kind == ProviderKind.Subscription && it.name == name } }
        return (if (lostCreate) listed() else null) ?: try {
            addProvider(name, request.url, request.userAgent, interval)
        } catch (error: EngineException) {
            // honk took the create; a name honk lists now is the provider it made.
            if (error.code != ErrorCode.Unconfirmed) throw error
            runCatching(listed).getOrNull() ?: throw error
        }
    }

    /**
     * The new import's id and whether the last try of the same request lost its create's answer, or null while one runs.
     */
    private fun claim(request: ImportRequest): Pair<Long, Boolean>? {
        while (true) {
            val seen = current.value
            if (seen.busy) return null
            val id = seen.lastId + 1
            val previous = seen.providerRequest?.takeIf { seen.error != null && it.providerName == request.providerName }
            val kept = seen.providerId.takeIf { previous != null }
            val next = ImportState(busy = true, lastId = id, request = request, providerId = kept, providerRequest = previous, replacing = seen.replacing.takeIf { kept != null })
            if (current.compareAndSet(seen, next)) return id to (seen.request == request && kept == null && seen.error == ErrorCode.Unconfirmed)
        }
    }
}

/**
 * An import holder on [api] that lives as long as the composition: for a host that has no app-wide one, and so no
 * local network prompt; it adds a link on the local network as if access were allowed.
 */
@Composable
internal fun rememberSubscriptionImports(api: NativeApi): SubscriptionImports {
    val scope = rememberCoroutineScope()
    return remember(api, scope) { SubscriptionImports(api, LocalNetworkAccess { true }, scope) }
}

/**
 * Refreshes provider [id]. Unless access is allowed, the provider is read again first for the route honk fetches it by
 * now: fetched straight from an address on the local network, it waits for access, and a refusal fails with
 * [ErrorCode.LocalNetwork] before honk is asked. A fetch that failed otherwise is judged after it ([refreshRetrying]).
 * Blocking: run it on `Dispatchers.IO`.
 */
internal suspend fun NativeCatalog.refreshAsking(id: String, localNetwork: LocalNetworkAccess): Provider {
    if (!localNetwork.isAllowed()) {
        val provider = provider(id)
        if (provider.download?.route == "direct" && onLocalNetwork(provider.urlRedacted.orEmpty()) && !localNetwork.allowed()) throw EngineException(ErrorCode.LocalNetwork)
    }
    return refreshRetrying(id, localNetwork)
}

/**
 * Refreshes provider [id]. A fetch that failed while access is not allowed, and that Android's refusal explains
 * ([refusedFetch]), asks for access: allowed, the refresh runs once more; refused, it fails with
 * [ErrorCode.LocalNetwork]. Blocking: run it on `Dispatchers.IO`.
 */
internal suspend fun NativeCatalog.refreshRetrying(id: String, localNetwork: LocalNetworkAccess): Provider {
    try {
        return refreshProvider(id)
    } catch (error: EngineException) {
        if (error.code != ErrorCode.FetchFailed || localNetwork.isAllowed() || !refusedFetch(id)) throw error
    }
    if (!localNetwork.allowed()) throw EngineException(ErrorCode.LocalNetwork)
    return refreshProvider(id)
}

/**
 * Whether provider [id]'s last fetch failed for Android's refusal. A `socket_error` in its details decides it
 * ([refused]). Without one: Android drops a refused TCP connection without an answer, so honk could not connect or timed
 * out, and does not say where it dialled. The phone dialled the node the fetch went through (a chain's first hop), or
 * the link's own host when it went straight out; on the local network ([localHost]), the fetch counts as refused.
 * False when honk cannot be read now. Blocking.
 */
private fun NativeCatalog.refusedFetch(id: String): Boolean = try {
    val provider = provider(id)
    val details = provider.lastError?.takeIf { it.code == "fetch_failed" }?.details
    val socketError = details?.get("socket_error") as? JsonObject
    if (socketError != null) {
        nativeJson.decodeFromJsonElement(HonkSocketError.serializer(), socketError).refused()
    } else {
        val stage = (details?.get("stage") as? JsonPrimitive)?.contentOrNull
        val node = (details?.get("node") as? JsonPrimitive)?.contentOrNull
        val host = when {
            stage !in UNREACHED -> null
            node == null -> subscriptionHost(provider.urlRedacted.orEmpty())
            else -> nodes().associateBy { it.name }.let { byName -> byName[node]?.entry(byName) }
        }
        host != null && localHost(host)
    }
} catch (_: EngineException) {
    false
}

/** A fetch's stages for a connection that got no answer, or none in time. */
private val UNREACHED = setOf("connection_failed", "download_timeout")

/** Whether [url]'s host is an address literal on the local network ([localHost]); a name is honk's to look up. */
internal fun onLocalNetwork(url: String): Boolean = localHost(subscriptionHost(url)) { emptyArray() }
