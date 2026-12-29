package dev.doona.android.feature.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.doona.android.honk.DAE_DEFAULT_INTERVAL
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What 新增訂閱 typed and follows: the fields, the update interval chosen (null: the default), whether the clipboard may
 * hold a link, the import it waits for, and why the last 掃描 QR 碼 could not scan.
 */
internal data class SubAddLocal(
    val link: String = "",
    val name: String = "",
    val userAgent: String = "",
    val interval: Int? = null,
    val clipboardHasLink: Boolean = false,
    val own: Long? = null,
    val scanProblem: RvScanProblem? = null,
    val sharedFileLimitKiB: Int? = null,
    val pendingHttp: ImportRequest? = null,
) {
    /** The import the fields describe. */
    val request: ImportRequest get() = ImportRequest(link.trim(), name.trim().ifEmpty { null }, rvAgentOf(userAgent), interval)
}

/**
 * The update interval a new subscription gets unless the page chooses one ([seconds], null until read), and whether
 * honk's create takes one at all ([offered]).
 */
internal data class SubAddDefault(val seconds: Int? = null, val offered: Boolean = false)

/**
 * Where the page's own import stands: none yet, running (the core reports neither a byte count nor a length, so the
 * page shows the unknown progress), failed with its reason, or done with the subscription it added. While the local
 * network prompt is up ([lanAsking]) the import waits on the user, not the network, so the page under the prompt keeps
 * its form; the progress shows once the import runs again.
 */
internal fun rvAddPhase(own: Long?, import: ImportState, lanAsking: Boolean): RvAddPhase {
    if (own == null || import.lastId != own) return RvAddPhase.Editing
    if (import.busy) return if (lanAsking) RvAddPhase.Editing else RvAddPhase.Importing(downloadedBytes = null, fraction = null)
    import.error?.let { return RvAddPhase.Failed(rvAddFailure(it, import.fetchFailure), import.providerId) }
    return import.added?.let { RvAddPhase.Done(it, import.degraded) } ?: RvAddPhase.Editing
}

/**
 * [rvAddPhase] for the fields as typed: a failure belongs to the request that failed, so it goes once a field no longer
 * makes that request. A name in use stays until the name changes, a link already added until the link or the User-Agent
 * does.
 */
internal fun subAddPhase(local: SubAddLocal, import: ImportState, lanAsking: Boolean): RvAddPhase {
    val phase = rvAddPhase(local.own, import, lanAsking)
    if (phase !is RvAddPhase.Failed) return phase
    val typed = local.request
    val failed = import.request
    val same = when {
        phase.nameTaken -> typed.providerName == failed?.providerName
        phase.linkTaken -> typed.url == failed?.url && typed.userAgent == failed.userAgent
        else -> typed == failed
    }
    return if (same) phase else RvAddPhase.Editing
}

internal fun subAddState(local: SubAddLocal, import: ImportState, lanAsking: Boolean, default: SubAddDefault) = RvAddState(
    link = local.link,
    name = local.name,
    userAgent = local.userAgent,
    interval = local.interval,
    defaultInterval = default.seconds,
    intervalOffered = default.offered,
    clipboardHasLink = local.clipboardHasLink,
    phase = subAddPhase(local, import, lanAsking),
    scanProblem = local.scanProblem,
    sharedFileLimitKiB = local.sharedFileLimitKiB,
    confirmHttp = local.pendingHttp != null,
)

/**
 * 新增訂閱's state holder (plan §2.2). The import is [imports]', which outlives the page: a page opened while one runs,
 * or after one failed while the page was away, follows it and shows what it fetches. The clipboard's content is read
 * only when the user taps its row ([paste]); [refreshClipboard] reads only whether it may hold a link. [protocols]
 * counts what the page's import brought in, by protocol, once it is done: honk's nodes of the new provider, read on
 * [io]. [lanAsking] is whether the local network prompt is up, which an import of a link on the local network waits on.
 */
internal class SubAddViewModel(
    private val api: NativeApi,
    private val imports: SubscriptionImports,
    private val clipboard: ClipboardLinks,
    lanAsking: Flow<Boolean>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val local = MutableStateFlow(followed())
    private val counted = MutableStateFlow<List<RvProtocolCount>>(emptyList())
    private val default = MutableStateFlow(SubAddDefault())

    val uiState: StateFlow<RvAddState> = combine(local, imports.state, lanAsking, default, ::subAddState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), subAddState(local.value, imports.state.value, lanAsking = false, default.value))

    val protocols: StateFlow<List<RvProtocolCount>> = counted

    init {
        refreshClipboard()
        val shown = local.value
        // A failed import whose subscription has fetched since leaves an empty form, unless the user typed meanwhile.
        viewModelScope.launch {
            if (imports.forgetFetched()) local.compareAndSet(shown, SubAddLocal(clipboardHasLink = shown.clipboardHasLink))
        }
        viewModelScope.launch {
            val chosen = imports.defaultInterval()
            // A failed read offers no choice; the import still sends 設定's interval where honk takes one.
            val offered = withContext(io) { runCatching { NativeCatalog(api).createInterval() }.getOrNull() }
            default.value = SubAddDefault(chosen ?: offered ?: DAE_DEFAULT_INTERVAL, offered != null)
        }
        viewModelScope.launch {
            // Both flows: an import can end inside start(), before the page has noted it as its own.
            val added = combine(local, imports.state) { page, import -> import.added?.takeIf { page.own != null && import.lastId == page.own && !import.busy } }
                .filterNotNull()
                .first()
            // honk answers the add once the provider is active. Every node counts, whether or not a group names it; a
            // failed read counts none.
            val nodes = try {
                withContext(io) { NativeCatalog(api).nodes() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            counted.value = rvProtocolCounts(nodes.filter { it.providerId == added.id }.mapNotNull { it.protocol })
        }
    }

    /** The fields as typed; the last import's failure shows only while they make the same request ([subAddPhase]). */
    fun edit(state: RvAddState) = local.update {
        it.copy(
            link = state.link,
            name = state.name,
            userAgent = state.userAgent,
            interval = state.interval,
            scanProblem = null,
            pendingHttp = null,
        )
    }

    /** Whether the clipboard may hold a link, from its description only; the page calls it when it comes to the front. */
    fun refreshClipboard() = local.update { it.copy(clipboardHasLink = clipboard.mayHoldLink()) }

    /** The clipboard's link into the link field, read now that the user asked for it. */
    fun paste() {
        val link = clipboard.link()
        local.update {
            if (link == null) it.copy(clipboardHasLink = false) else it.copy(link = link, scanProblem = null, pendingHttp = null)
        }
    }

    /**
     * The page filled from outside it: a link another app sent or a QR code held ([IncomingImport]), the link and any
     * name it gave in their fields, the User-Agent and the interval back to the default. A rejected file shows its
     * error and leaves the fields alone. A running import is not interrupted.
     */
    fun prefill(incoming: IncomingImport) {
        val (link, name) = when (incoming) {
            is IncomingImport.Subscription -> incoming.url to incoming.name.orEmpty()

            is IncomingImport.Invalid -> incoming.text to ""

            is IncomingImport.Nodes -> return

            is IncomingImport.SharedFileTooLarge -> {
                local.update { it.copy(sharedFileLimitKiB = incoming.limitKiB) }
                return
            }
        }
        val import = imports.state.value
        if (import.busy && local.value.own.let { it != null && it == import.lastId }) return
        local.update { SubAddLocal(link = link.trim(), name = name, clipboardHasLink = it.clipboardHasLink) }
    }

    /** Why 掃描 QR 碼 could not scan, said over the form until the user does something else ([dismissScanProblem]). */
    fun scanFailed(problem: RvScanProblem) = local.update { it.copy(scanProblem = problem) }

    fun dismissScanProblem() = local.update { it.copy(scanProblem = null) }

    fun dismissSharedFileError() = local.update { it.copy(sharedFileLimitKiB = null) }

    /** Imports what the fields describe (重試 does the same). Nothing starts while an import runs or the fields are not valid. */
    fun import() = submit(local.value)

    fun retryWithClashMeta() {
        val typed = local.value
        val last = imports.state.value
        val failed = subAddPhase(typed, last, lanAsking = false) as? RvAddPhase.Failed ?: return
        if (!failed.failure.suggestsClash || rvAgentOf(typed.userAgent) == CLASH_META_AGENT) return
        submit(typed.copy(userAgent = CLASH_META_AGENT), consentedUrl = last.request?.url)
    }

    private fun submit(typed: SubAddLocal, consentedUrl: String? = null) {
        val request = typed.request
        if (imports.state.value.busy || urlProblem(request.url) != null || !rvNameValid(typed.name) || !rvAgentValid(typed.userAgent)) return
        local.update { it.copy(userAgent = typed.userAgent) }
        if (needsHttpConsent(request.url) && request.url != consentedUrl) {
            local.update { it.copy(pendingHttp = request) }
        } else {
            startImport(request)
        }
    }

    fun dismissHttp() = local.update { it.copy(pendingHttp = null) }

    fun confirmHttp() {
        val request = local.value.pendingHttp ?: return
        dismissHttp()
        startImport(request)
    }

    private fun startImport(request: ImportRequest) {
        val id = imports.start(request) ?: return
        local.update { it.copy(own = id) }
    }

    /** An import that failed here was seen: the next page starts empty, and the subscription it left stays in the list. */
    override fun onCleared() {
        local.value.own?.let(imports::leave)
    }

    /** A running import, or one that failed while no page showed it, is this page's to follow, with what it was asked to fetch. */
    private fun followed(): SubAddLocal {
        val import = imports.state.value
        val request = import.request
        if (request == null || !(import.busy || import.error != null)) return SubAddLocal()
        return SubAddLocal(request.url, request.name.orEmpty(), request.userAgent.orEmpty(), request.interval, own = import.lastId)
    }
}
