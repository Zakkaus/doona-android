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
import dev.doona.android.honk.DaeSubscription
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.Provider
import dev.doona.android.honk.daeSubscription
import dev.doona.android.honk.daeSubtagUser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A subscription's page as it is drawn: the subscription and the sheet open on it. Once a
 * read finds no such provider (removed here or elsewhere, or before a back stack restored after process death) [gone]
 * is set and the page leaves; [sub] then stays the last one read, so the page is still drawn while it leaves. Before
 * the first read the page draws nothing and stays. While the page's own update runs, or honk reports one, [updating]
 * is set and 立即更新 waits. [editable] while honk edits the subscription itself,
 * to change it there; [cleared] after an edit for which honk dropped the nodes, until the next read. [interval] is how
 * often it refreshes, in seconds (0: never by itself), as honk reports it, null for an inline provider. [route] is the download route the subscription itself is fetched by, null when unknown, and [routeGroups] the groups
 * honk lists for one; [entryEditable] while honk edits the subscription or its entry is in a file doona can rewrite,
 * which the download route and the update interval need.
 */
@Immutable
internal data class SubDetailUiState(
    val sub: RvSubscription?,
    val sheet: RvSubDetailState = RvSubDetailState(),
    val gone: Boolean = false,
    val readError: ErrorCode? = null,
    val updating: Boolean = false,
    val editable: Boolean = false,
    val cleared: Boolean = false,
    val route: String? = null,
    val routeGroups: List<String> = emptyList(),
    val entryEditable: Boolean = false,
    val interval: Int? = null,
)

/** honk's provider as last read, and whether honk edits it; [gone] once a read finds none. */
private data class SubRead(
    val sub: RvSubscription? = null,
    val gone: Boolean = false,
    val error: ErrorCode? = null,
    val retryName: String? = null,
    val editable: Boolean = false,
    val cleared: Boolean = false,
    val route: String? = null,
    val groups: List<String> = emptyList(),
    val entryEditable: Boolean = false,
    val interval: Int? = null,
    val refreshing: Boolean = false,
)

/**
 * Subscription [id]'s page state holder (plan §2.2): honk's provider, read on [io] at start and after each change. The
 * page offers 立即更新, 重新命名, the User-Agent and download route sheets, 更新間隔 and 刪除訂閱. honk edits a subscription
 * declared in its main file itself (`PATCH /x-honk/providers/{id}`) and answers with it, its id new when its
 * User-Agent changed; one declared in an included file is renamed or given a User-Agent by rewriting its entry in the
 * `subscription {}` block, as doona web does, and honk reloads, after which the page follows it by its name. The
 * download route and the update interval go the same two ways. A call that fails leaves the subscription
 * as honk has it and says why: a rename under its field, the others in the page's banner.
 */
internal class SubDetailViewModel(
    private val api: NativeApi,
    private var id: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val localNetwork: LocalNetworkAccess = LocalNetworkAccess { true },
) : ViewModel() {
    private val catalog = NativeCatalog(api)
    private val config = NativeConfig(api)
    private val read = MutableStateFlow(SubRead())
    private val sheet = MutableStateFlow(RvSubDetailState())
    private val updating = MutableStateFlow(false)
    private var reading: Job? = null
    private var watching: Job? = null
    private var intervalWrite: Job? = null
    private var intervalOpen = false

    /** The link honk gave with the last read, kept for [copyLink] alone: never in the page's state, never logged. */
    private var link: String? = null

    /** The subscription as shown before a rename, until honk reports a fetch again ([fetched]). */
    private var renamedFrom: RvSubscription? = null

    val uiState: StateFlow<SubDetailUiState> =
        combine(read, sheet, updating) { read, sheet, updating -> SubDetailUiState(read.sub, sheet, read.gone, read.error, updating || read.refreshing, read.editable, read.cleared, read.route, read.groups, read.entryEditable, read.interval) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), SubDetailUiState(null))

    init {
        load()
    }

    fun retryRead() = load(read.value.retryName)

    /** Reads the provider again, by [name] after a change to its entry, else by its id; a failed read keeps the last. */
    private fun load(name: String? = null) {
        stopReading()
        reading = viewModelScope.launch {
            val provider = withCatalog { providers().firstOrNull { if (name != null) it.name == name else it.id == id } }.getOrElse { e ->
                read.update { it.copy(error = e.errorCode(), retryName = name) }
                return@launch
            }
            if (provider == null) {
                read.update { it.copy(gone = true) }
                return@launch
            }
            val files = withCatalog { config.config() }.getOrNull()
            // The file, where honk says the provider is declared.
            val file = provider.source?.let { files?.source(it.sourceId, it.sha256) }
            // Its entry, where doona can read it: honk also edits one written as a bare link.
            val entry = provider.source?.let { at -> file?.let { daeSubscription(it.content, at.span.startLine) } }
            // Unknown, the page keeps to rewriting the entry, which works wherever it is declared.
            val editable = file != null && file.id == files?.main?.id && withCatalog { canEditProviders() }.getOrDefault(false)
            val groups = withCatalog { summaries() }.getOrDefault(emptyList())
            // The entry's own route names a group; honk's names it by id, and says what applies when the entry sets none.
            val route = entry?.route ?: when (provider.download?.route) {
                ROUTE_DIRECT -> ROUTE_DIRECT

                ROUTE_ROUTING -> ROUTE_ROUTING

                // A group the list does not name, or a list that could not be read: unknown, not the routing rules.
                "group" -> groups.firstOrNull { it.id == provider.download.groupId }?.name

                else -> null
            }
            id = provider.id
            link = provider.urlRedacted
            read.value = SubRead(fetched(rvSubscription(provider, files)), editable = editable, route = route, groups = groups.map { it.name }, entryEditable = editable || (entry != null && file?.writable == true), interval = provider.updateInterval, refreshing = provider.refreshing)
            watch(provider)
        }
    }

    /** Gives up the read under way and the one due, before another takes their place. */
    private fun stopReading() {
        reading?.cancel()
        watching?.cancel()
    }

    /** While honk reports [provider] refreshing, reads the page again each second until it does not. */
    private fun watch(provider: Provider) {
        if (!provider.refreshing) return
        watching = viewModelScope.launch {
            delay(REFRESH_POLL_MS)
            load()
        }
    }

    /** Hands the subscription's link to [copy] (the clipboard), when honk gave one. */
    fun copyLink(copy: (String) -> Unit) {
        link?.let(copy)
    }

    fun change(state: RvSubDetailState) = sheet.update { state }

    /** Updates through honk (重試 on the banner, again), then runs [done]; a refusal shows the banner, saying why. */
    fun update(done: () -> Unit = {}) {
        if (!updating.compareAndSet(expect = false, update = true)) return
        call({ error ->
            val code = error.errorCode()
            if (code == ErrorCode.FetchFailed || code == ErrorCode.ParseFailed || code == ErrorCode.DnsFailed || code == ErrorCode.TooLarge || code == ErrorCode.PublicationDegraded) load()
            RvSubDetailFailure.Update(code, (error as? EngineException)?.subscriptionFetch)
        }) {
            withCatalog {
                try {
                    refreshOrJoin(api, id, localNetwork)
                } finally {
                    updating.value = false
                }
            }.onSuccess {
                load()
                done()
            }
        }
    }

    /**
     * Renames the provider's entry; a refusal (a name already in use, which honk's reload rejects, among them) opens
     * the sheet again on [name] with why under it. So does a group whose filter names the subscription, with nothing
     * written: honk saves such a rename, and the group's filter no longer finds the subscription. Files that cannot be
     * read refuse it too, as nothing says whether a group does.
     */
    fun rename(name: String) {
        val shown = read.value.sub
        // The same name: nothing to write, and no new configuration version.
        if (shown?.name == name) return
        fun refuse(why: ErrorCode, user: String? = null) = sheet.update { it.copy(sheet = RvSubSheet.Rename, name = name, renameFailed = why, renameUser = user) }
        viewModelScope.launch {
            val files = withCatalog { config.config() }.getOrElse { e -> return@launch refuse(e.errorCode()) }.files
            val user = shown?.let { sub -> files.firstNotNullOfOrNull { daeSubtagUser(it.content, sub.name, name) } }
            if (user != null) return@launch refuse(ErrorCode.InUse, user)
            renamedFrom = shown
            save(buildJsonObject { put("name", name) }, follow = name) { it.renamed(name) }.onFailure { e -> refuse(e.errorCode()) }
        }
    }

    /** Saves [userAgent], null for honk's default (重試 on the banner, again); a refusal shows the banner, saying why. */
    fun setUserAgent(userAgent: String?) = call({ RvSubDetailFailure.UserAgent(it.errorCode(), userAgent) }) {
        // Another User-Agent may fetch another body: what the last fetch reported no longer holds.
        renamedFrom = null
        save(buildJsonObject { put("user_agent", userAgent) }) { it.withUserAgent(userAgent) }
    }

    /** Sets the update interval in [seconds], 0 for none (重試 on the banner, again). */
    fun setInterval(seconds: Int) {
        sheet.update { it.copy(failed = null) }
        val previous = intervalWrite
        intervalWrite = viewModelScope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            save(buildJsonObject { put("update_interval", seconds) }) { it.withInterval(seconds) }.onSuccess {
                reading?.join()
                read.update { it.copy(interval = seconds) }
            }.onFailure { error ->
                if (intervalWrite === coroutineContext.job) {
                    sheet.update { it.copy(failed = RvSubDetailFailure.Interval(error.errorCode(), seconds)) }
                }
            }
        }
        intervalWrite?.start()
    }

    /** 更新間隔 was opened over the page, which reads again when it shows next ([onResume]). */
    fun intervalOpened() {
        intervalOpen = true
    }

    fun onResume() {
        if (!intervalOpen) return
        intervalOpen = false
        load()
    }

    /**
     * Sets the download [route] (重試 on the banner, again), [ROUTE_ROUTING] sent too: an entry without one takes
     * `assets.route`, direct in the starting configuration. The subscription is then updated through that route.
     */
    fun setRoute(route: String) = call({ RvSubDetailFailure.Route(it.errorCode(), route) }) {
        save(buildJsonObject { put("route", route) }) { it.withRoute(route) }.map {
            // A rewritten entry is read again first; honk's edit has answered with the provider already.
            reading?.join()
            read.update { it.copy(route = route) }
            update()
        }
    }

    /**
     * Deletes through honk (重試 on the banner, again); a refusal shows the banner over the page, saying why. Nothing is
     * sent while 刪除 is held ([RvSubscription.deleteHeld]).
     */
    fun delete() {
        if (read.value.sub?.deleteHeld != null) return
        call({ error ->
            val code = error.errorCode()
            // A delete honk did not confirm may have landed: the read finds out.
            if (code == ErrorCode.NotFound || code == ErrorCode.Unconfirmed) load()
            RvSubDetailFailure.Delete(code)
        }) { withCatalog { removeProvider(id) }.onSuccess { read.update { it.copy(gone = true) } } }
    }

    /**
     * [fields] through honk's edit when it makes one, else [source] of the provider's entry and a read by its name
     * after the change, [follow] for a rename.
     */
    private suspend fun save(fields: JsonObject, follow: String? = null, source: (DaeSubscription) -> String): Result<Unit> =
        if (read.value.editable) patch(fields) else withCatalog { edit(source) }.map { load(follow ?: it) }

    /** [fields] through honk's edit; the page takes the provider honk answers, its id and node count included. */
    private suspend fun patch(fields: JsonObject): Result<Unit> = withCatalog { editProvider(id, fields) }.map { edit ->
        stopReading()
        id = edit.provider.id
        link = edit.provider.urlRedacted
        // honk edits only what its main file declares, which it also deletes.
        read.value = SubRead(fetched(rvSubscription(edit.provider).copy(deleteHeld = null)), editable = true, cleared = edit.nodesCleared, route = read.value.route, groups = read.value.groups, entryEditable = read.value.entryEditable, interval = edit.provider.updateInterval, refreshing = edit.provider.refreshing)
        watch(edit.provider)
    }

    /**
     * [sub], or after a rename, while honk reports no fetch, [sub] with the last fetch's time, format, traffic and expiry
     * as shown before it: honk forgets them with any change to the entry, its name included, though its nodes are still
     * those of that fetch.
     */
    private fun fetched(sub: RvSubscription): RvSubscription {
        val before = renamedFrom ?: return sub
        if (sub.updatedAtEpochMs != null) {
            renamedFrom = null
            return sub
        }
        return sub.copy(
            updatedAtEpochMs = before.updatedAtEpochMs,
            format = before.format,
            usedBytes = before.usedBytes,
            totalBytes = before.totalBytes,
            expiresAtEpochMs = before.expiresAtEpochMs,
        )
    }

    /** Replaces the file holding the provider's entry with [change] of it, and waits for honk's reload; the provider's name. */
    private suspend fun NativeCatalog.edit(change: (DaeSubscription) -> String): String {
        val name = checkNotNull(read.value.sub) { "a change before the first read" }.name
        val at = providers().firstOrNull { it.name == name }?.source ?: throw EngineException(ErrorCode.NotFound)
        val source = config.config().spanned(at.sourceId, at.sha256)
        val entry = daeSubscription(source.content, at.span.startLine) ?: throw EngineException(ErrorCode.NotFound)
        config.replace(source, change(entry))
        return name
    }

    /** Runs [action] in place of the banner; its refusal becomes the banner [failure] makes of it. */
    private fun call(failure: (Throwable) -> RvSubDetailFailure, action: suspend () -> Result<*>) {
        sheet.update { it.copy(failed = null) }
        viewModelScope.launch {
            action().onFailure { e ->
                val failed = failure(e)
                sheet.update { it.copy(failed = failed) }
            }
        }
    }

    /** [action] on honk's catalog on [io], through [attempt]. */
    private suspend fun <T> withCatalog(action: suspend NativeCatalog.() -> T): Result<T> = attempt { withContext(io) { catalog.action() } }
}
