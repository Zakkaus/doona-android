package dev.doona.android.feature.policies

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.R
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.GroupReferences
import dev.doona.android.engine.Mode
import dev.doona.android.feature.attempt
import dev.doona.android.feature.connections.AfterSwitch
import dev.doona.android.feature.connections.RouteSwitch
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.localnetwork.retested
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RvPolicyState
import dev.doona.android.feature.model.RvRuleMatch
import dev.doona.android.feature.subscriptions.REFRESH_POLL_MS
import dev.doona.android.feature.subscriptions.refreshInTurn
import dev.doona.android.feature.subscriptions.refreshOrJoin
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkModePin
import dev.doona.android.honk.HonkRuntimeMode
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeProbes
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.NativeRuntime
import dev.doona.android.honk.SelectionNetwork
import dev.doona.android.honk.daeCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 策略 on honk's native API: its groups, nodes, subscriptions, rules, the file its routing is in and its DNS rules, read
 * into a profile on [io] at start, after each change made here, and on 重試, with honk's mode. The changes go to honk; the mode switches only while honk says it is writable, and the mode shown is
 * the one honk answers with, none while honk publishes none. A read that fails keeps the profile shown and shows
 * its failure with 重試. [places] places the nodes by name; [clock] is now, for the subscriptions' end dates.
 * [onMode] gets each mode the user chose, as honk took it.
 */
internal class PoliciesViewModel(
    private val api: NativeApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val places: NodePlaces = CoreNodePlaces,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val localNetwork: LocalNetworkAccess = LocalNetworkAccess { true },
    private val after: AfterSwitch = AfterSwitch { _, change -> change() },
    private val onMode: (HonkRuntimeMode) -> Unit = {},
) : ViewModel() {
    /** The node order, which honk does not have. */
    private val local = MutableStateFlow(RvPolicyState())
    private val read = MutableStateFlow<PolicyRead?>(null)
    private val failure = MutableStateFlow<PolicyFailure?>(null)
    private val native = MutableStateFlow<HonkRuntimeMode?>(null)
    private val running = MutableStateFlow(emptySet<PolicyAction>())

    /** The call that failed last, for the banner's 重試; null once an attempt succeeds. */
    private var retry: (() -> Unit)? = null
    private var reading: Job? = null
    private var watching: Job? = null
    private val writes = Mutex()

    val uiState: StateFlow<PoliciesUiState> =
        combine(native, read, local, failure, running, ::policiesUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), current())

    /** Reads honk again; a read still running gives way to it. While honk reports a refresh, reads again each second. */
    fun load() {
        reading?.cancel()
        watching?.cancel()
        reading = viewModelScope.launch {
            launch { native.value = withContext(io) { runCatching { NativeRuntime(api).mode() }.getOrNull() } }
            try {
                read.value = withContext(io) { readPolicies() }
                failure.update { it?.takeIf { failed -> failed.action != PolicyAction.Read } }
                watch()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                retry = ::load
                failure.value = PolicyFailure(PolicyAction.Read, error.errorCode())
            }
        }
    }

    private fun watch() {
        if (read.value?.policies?.subscriptions?.any { it.refreshing } != true) return
        watching = viewModelScope.launch {
            delay(REFRESH_POLL_MS)
            load()
        }
    }

    /**
     * The page changed its state to [next]. What differs from the state shown goes to honk: the mode with 全域's pin when
     * one was picked (no group's selection changes) and the main group's node. A tap on the mode already shown changes
     * nothing (16c22b3). The order stays here; the two switches are [blockAds] and [blockQuic].
     */
    fun onChange(next: RvPolicyState) {
        val shown = uiState.value
        // honk-gap:node-order
        local.update { it.copy(nodeSort = next.nodeSort) }
        val shownRead = read.value ?: return
        val pinned = next.globalTarget.takeIf { it != shown.state.globalTarget }
        val mode = next.mode
        if (PolicyAction.Mode !in running.value && shown.state.modeWritable && mode != null && (mode != shown.state.mode || pinned != null)) {
            val kind = if (shownRead.policies.groups.any { it.id == pinned }) "group" else "node"
            local.update { it.copy(mode = mode, globalTarget = next.globalTarget) }
            perform(PolicyAction.Mode, reread = false) {
                after.switch(RouteSwitch.Mode) { switchMode(engineMode(mode), pinned?.let { HonkModePin(kind, it) }) }
            }
        }
        val main = shown.profile?.main ?: return
        val picked = next.choices[main.id]
        if (PolicyAction.MainNode !in running.value && picked != null && picked != main.selectedId) {
            val groups = shownRead.policies.groups.associateBy { it.id }
            val member = groups[main.id]?.let { memberFor(it, picked, groups) } ?: picked
            local.update { it.copy(choices = mapOf(main.id to member)) }
            perform(PolicyAction.MainNode) {
                after.switch(RouteSwitch.Member(main.id, member, SelectionNetwork.Both, groups[main.id])) { NativeCatalog(api).select(main.id, member, SelectionNetwork.Both) }
            }
        }
    }

    /** 封鎖廣告 was turned [on] or off: written on the configuration as honk has it when the write's turn comes. */
    fun blockAds(on: Boolean) = perform(PolicyAction.Ads) {
        val native = NativeConfig(api)
        adsEdit(native.config(), NativeRouting(api).dnsRules(), on)?.let { (source, text) -> native.replace(source, text) }
    }

    /** 阻擋 QUIC was turned [on] or off, written as [blockAds] is; only a template's rules take it. */
    fun blockQuic(on: Boolean) = perform(PolicyAction.Quic) {
        val native = NativeConfig(api)
        val config = native.config()
        val routing = HonkRouting.of(config)
        if (routing.blockQuic == on || routing.template == null) return@perform
        val (source, text) = if (on) routing.source to routing.withBlockQuic() else withoutBlockQuic(config, NativeRouting(api).rules())
        native.replace(source, text)
    }

    /** Publishes [mode] and [pin] in honk and shows what honk then runs; after a failure, reads the mode again. */
    private fun switchMode(mode: Mode, pin: HonkModePin?) {
        val runtime = NativeRuntime(api)
        try {
            native.value = runtime.setMode(mode, pin).also(onMode)
        } catch (error: Exception) {
            native.value = runCatching { runtime.mode() }.getOrNull()
            throw error
        }
    }

    /**
     * Probes the members of every group. Nodes Android's local network refusal failed are tested again once access is
     * allowed ([retested]).
     */
    fun testAll() {
        if (PolicyAction.TestAll in running.value) return
        val groups = read.value?.policies?.groups ?: return
        perform(PolicyAction.TestAll) {
            val probes = NativeProbes(api)
            if (localNetwork.retested(probes.groups(groups), NativeCatalog(api), probes, io).refused) throw EngineException(ErrorCode.LocalNetwork)
        }
    }

    /** Refreshes every subscription, one after another in honk's order; the first failure is the one shown. */
    fun updateSubscriptions() {
        val ids = read.value?.policies?.subscriptions?.map { it.id } ?: return
        perform(PolicyAction.Update) {
            val catalog = NativeCatalog(api)
            refreshInTurn(ids) { catalog.refreshOrJoin(api, it, localNetwork) }?.let { (_, error) -> throw error }
        }
    }

    /**
     * Runs [call] on [io] and shows its failure when it ends, or clears the banner when it succeeds; honk's changes are
     * read back after it ([reread]). It starts at once, but the changes to the configuration ([CONFIG_WRITES]) go one at
     * a time in tap order, each reading the configuration when its turn comes. Until it ends, [action] is in [PoliciesUiState.running].
     */
    private fun perform(action: PolicyAction, reread: Boolean = true, call: suspend () -> Unit) {
        running.update { it + action }
        viewModelScope.launch {
            try {
                if (action in CONFIG_WRITES) writes.withLock { answered(action, reread, call) } else answered(action, reread, call)
            } finally {
                running.update { it - action }
            }
        }
    }

    private suspend fun answered(action: PolicyAction, reread: Boolean, call: suspend () -> Unit) {
        val error = attempt { withContext(io) { call() } }.exceptionOrNull()
        retry = error?.let { { perform(action, reread, call) } }
        failure.value = error?.let { PolicyFailure(action, it.errorCode(), (it as? GroupRefused)?.reason, (it as? GroupKept)?.users) }
        if (!reread) return
        load()
        // A read started meanwhile takes this one's place.
        while (reading?.isActive == true) reading?.join()
    }

    /** The groups card's remove control: honk deletes the group, or refuses one something still uses and names it. */
    fun removeGroup(id: String) {
        perform(PolicyAction.RemoveGroup) {
            try {
                NativeCatalog(api).removeGroup(id)
            } catch (refused: EngineException) {
                if (refused.code == ErrorCode.DeclaredTwice) throw GroupRefused(R.string.rv_group_declared_twice)
                throw GroupKept(groupUsers(id, refused.groupReferences ?: throw refused))
            }
        }
    }

    /** [references] by the names the last read gave. */
    private fun groupUsers(id: String, references: GroupReferences): GroupUsers {
        val policies = read.value?.policies
        val groups = policies?.groups.orEmpty().associate { it.id to it.name }
        val providers = policies?.providers.orEmpty().associate { it.id to it.name }
        return GroupUsers(
            name = groups[id] ?: id,
            rules = references.routingRules.size,
            fallback = references.routingFallback,
            groups = references.groups.map { groups[it] ?: it },
            dnsServers = references.dnsUpstreams,
            subscriptions = references.providers.map { providers[it] ?: it },
            downloads = references.downloadRoutes.any { it != GEODATA_ROUTE },
            geodata = GEODATA_ROUTE in references.downloadRoutes,
        )
    }

    /**
     * The groups card's drag: group [id] was dropped next to group [past], the last one it passed. Its block moves in its
     * file to just after [past]'s block when that is below it, or just before it when above, and honk checks the file
     * before it takes it. Groups in different files, or sharing a line with other code, are refused with the banner, and
     * the card shows honk's order again once it reads.
     */
    fun moveGroup(id: String, past: String) {
        perform(PolicyAction.MoveGroup) {
            val native = NativeConfig(api)
            val (source, lines, blocks) = groupLines(native.config(), id, past)
            val (block, at) = blocks
            native.replace(source, linesMoved(lines, block, at))
        }
    }

    /** Whole lines of the groups' blocks and comments, provided the blocks share a file but not lines with other code. */
    private fun groupLines(config: HonkConfig, id: String, past: String): Triple<HonkSource, List<String>, List<IntRange>> {
        val groups = read.value?.policies?.groups.orEmpty()
        val spans = listOf(id, past).map { group ->
            groups.firstOrNull { it.id == group }?.source ?: throw EngineException(ErrorCode.NotFound)
        }
        val sources = spans.map { config.spanned(it.sourceId, it.sha256) }
        val source = sources.first()
        if (sources.any { it.id != source.id }) throw GroupRefused(R.string.rv_group_other_file)
        val lines = source.content.split('\n')
        val blocks = spans.map { at ->
            val span = at.span
            val block = (span.startLine - 1) until span.endLine
            val before = lines[block.first].encodeToByteArray().decodeToString(endIndex = span.startColumn - 1)
            val after = lines[block.last].encodeToByteArray().decodeToString(startIndex = span.endColumn - 1)
            if (!before.isBlank() || daeCode(after).isNotEmpty()) throw GroupRefused(R.string.rv_group_shared_line)
            withCommentsAbove(lines, block)
        }
        return Triple(source, lines, blocks)
    }

    /** The banner's 重試: makes the failed call again, as it was first made. */
    fun retry() {
        retry?.invoke()
    }

    private suspend fun readPolicies(): PolicyRead = coroutineScope {
        val configRead = async { NativeConfig(api).config() }
        val dns = async { NativeRouting(api).dnsRules() }
        val rules = async { NativeRouting(api).rules() }
        val snapshot = NativeCatalog(api).snapshot()
        val policies = HonkPolicyRead(snapshot.groups, snapshot.nodes, snapshot.providers, rules.await())
        val config = configRead.await()
        val routing = HonkRouting.of(config)
        PolicyRead(policies, config, dns.await(), routing, policies.profile(places, clock(), routing, pausedRules(config)))
    }

    private fun current() = policiesUiState(native.value, read.value, local.value, failure.value, running.value)

    companion object {
        fun factory(api: NativeApi, localNetwork: LocalNetworkAccess, after: AfterSwitch, onMode: (HonkRuntimeMode) -> Unit): ViewModelProvider.Factory = viewModelFactory {
            initializer { PoliciesViewModel(api, localNetwork = localNetwork, after = after, onMode = onMode) }
        }
    }
}

/** The changes that rewrite a configuration file. */
private val CONFIG_WRITES = setOf(PolicyAction.Ads, PolicyAction.Quic, PolicyAction.MoveGroup, PolicyAction.RemoveGroup)

/** The download route honk keeps outside the configuration: the Geo data page's. */
private const val GEODATA_ROUTE = "geodata.download"

/** A group change that fails for [reason], which the banner says. */
private class GroupRefused(@StringRes val reason: Int) : Exception()

/** A group delete honk refused because [users] still use the group. */
private class GroupKept(val users: GroupUsers) : Exception()

/** One read of honk for 策略: what the profile was drawn from, kept for the changes made on it. */
private class PolicyRead(
    val policies: HonkPolicyRead,
    val config: HonkConfig,
    val dns: HonkDnsRules,
    val routing: HonkRouting,
    val profile: RvPolicyProfile,
)

/**
 * The page's state: the mode and 全域's pin as honk ([native]) publishes them, none while it publishes none; the two
 * switches as honk runs them, the order from [local].
 */
private fun policiesUiState(native: HonkRuntimeMode?, read: PolicyRead?, local: RvPolicyState, failure: PolicyFailure?, running: Set<PolicyAction>) = PoliciesUiState(
    loading = read == null && failure?.action != PolicyAction.Read,
    empty = read?.policies?.let {
        it.subscriptions.isEmpty() && it.nodes.none { node -> node.providerId != null } && it.groups.isEmpty() &&
            it.rules.fallback.source == null && read.profile.rules.all { rule -> rule.match == RvRuleMatch.Rest }
    } == true,
    state = RvPolicyState(
        mode = if (PolicyAction.Mode in running) local.mode else native?.engineMode?.let(::rvRouteMode),
        blockAds = read?.dns?.let(::blocksAds) ?: false,
        blockQuic = read?.routing?.blockQuic ?: false,
        nodeSort = local.nodeSort,
        choices = if (PolicyAction.MainNode in running) local.choices else emptyMap(),
        globalTarget = if (PolicyAction.Mode in running) local.globalTarget else native?.target?.id,
        modeWritable = native?.writable == true && PolicyAction.Mode !in running,
        adsWritable = read?.dns?.flat != true,
    ),
    profile = read?.profile,
    configRev = read?.config?.revision,
    failure = failure,
    running = running,
    refreshing = read?.policies?.subscriptions.orEmpty().filter { it.refreshing }.mapTo(HashSet()) { it.id },
)
