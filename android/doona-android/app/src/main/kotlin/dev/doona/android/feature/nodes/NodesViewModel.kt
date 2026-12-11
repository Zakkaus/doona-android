package dev.doona.android.feature.nodes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.connections.AfterSwitch
import dev.doona.android.feature.connections.RouteSwitch
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.localnetwork.retested
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodeListSettings
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.model.byNode
import dev.doona.android.feature.policies.memberFor
import dev.doona.android.feature.qr.RvShownLink
import dev.doona.android.feature.subscriptions.REFRESH_POLL_MS
import dev.doona.android.feature.subscriptions.refreshOrJoin
import dev.doona.android.honk.Group
import dev.doona.android.honk.HealthObservation
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeProbes
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.Node
import dev.doona.android.honk.PolicyKind
import dev.doona.android.honk.SelectionNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The D30 picker's, 節點's, a node's page's and search's state, one instance scoped to 活動's entry and shared by the four
 * (plan 2.2). honk pushes nothing, so the nodes, providers and groups are read on [io] at start, after each change made
 * here, after 活動's test and on 重試, and mapped once into immutable values. A pick selects the node in the main group ([pick], see
 * [mainGroup]); a test probes every group's members ([test]) or one node ([testNode]); the rows' menus refresh or delete a
 * provider ([update], [remove]). A failure stays until the same action next succeeds, and [retry] runs it again. [clock]
 * is now, for the subscriptions' end dates. Score marks reflect selections, not comparison statistics.
 */
class NodesViewModel internal constructor(
    private val api: NativeApi,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val places: NodePlaces = CoreNodePlaces,
    private val clock: () -> Long = System::currentTimeMillis,
    private val localNetwork: LocalNetworkAccess = LocalNetworkAccess { true },
    private val after: AfterSwitch = AfterSwitch { _, change -> change() },
    private val settings: NodeListSettings? = null,
) : ViewModel() {
    private val catalog = NativeCatalog(api)
    private val probes = NativeProbes(api)
    private val read = MutableStateFlow<Read?>(null)
    private val failure = MutableStateFlow<NodesFailure?>(null)
    private val running = MutableStateFlow<Set<String>?>(null) // null: idle; empty: all groups; otherwise: the node under test.
    private val updating = MutableStateFlow(emptySet<String>())
    private var reading: Job? = null
    private var watching: Job? = null

    /** The subscriptions whose update was asked here, which [NodesHaptics] follows. */
    internal val asked: StateFlow<Set<String>> = updating

    /** 排序, one choice for every node list. */
    internal val sort = RvStored(RvNodeSort.Latency) { picked -> keep { setNodeSort(picked.name) } }

    /** 隱藏測試失敗的節點, one choice for 節點 and the node picker. */
    internal val hideFailed = RvStored(false) { hide -> keep { setHideFailedNodes(hide) } }

    init {
        keep {
            val kept = nodeList()
            sort.restore(RvNodeSort.entries.firstOrNull { it.name == kept.sort } ?: RvNodeSort.Latency)
            hideFailed.restore(kept.hideFailed)
        }
    }

    /** The node of the last one-node test (null: every group's). */
    private var lastTest: String? = null

    /** The node of the last copy of a share link, which [retry] makes again after it failed. */
    private var lastShare: String? = null

    /** Whether the last share link asked for was for 顯示 QR 碼 rather than the clipboard, so 重試 does the same. */
    private var lastShareShown = false
    private val shownLink = MutableStateFlow<RvShownLink?>(null)

    /** The share link 顯示 QR 碼's sheet draws, while it is open; never saved or logged. */
    internal val shown: StateFlow<RvShownLink?> = shownLink

    /**
     * The last pick that has not succeeded yet; [retry] makes it again after it failed. Ids alone: a page's callbacks hold
     * its activity, which this outlives, so they come with each call and are not kept.
     */
    private var lastPick: Pick? = null
    private val pending = MutableStateFlow<Pick?>(null)

    private class Pick(val nodeId: String, val network: SelectionNetwork, val member: String) {
        fun shown(state: NodesState): NodesState {
            val tcp = network != SelectionNetwork.Udp
            val udp = network != SelectionNetwork.Tcp
            val leaf = state.main?.groups?.firstOrNull { it.id == nodeId }?.node?.id ?: nodeId
            return state.copy(
                currentId = if (tcp) leaf else state.currentId,
                udpId = if (udp) leaf else state.udpId,
                main = if (tcp) state.main?.choosing(member) else state.main,
                udpMemberId = if (udp) member else state.udpMemberId,
            )
        }
    }

    /** One read: the pages' state, every group and node, for [test], and the providers honk reports [refreshing]. */
    private class Read(val state: NodesState, val groups: List<Group>, val nodes: List<Node>, val refreshing: Set<String>, val score: RvScoreMarks? = null)

    internal val ui: StateFlow<NodesUi> = combine(read, running, failure, updating, pending) { read, testing, failure, updating, pick ->
        NodesUi(
            state = read?.state?.let { pick?.shown(it) ?: it } ?: NodesState.Empty,
            selecting = pick != null,
            loaded = read != null,
            testing = testing,
            score = read?.score,
            failure = failure,
            nowEpochMs = clock(),
            updating = updating + read?.refreshing.orEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), NodesUi())

    /**
     * Reads everything again. A failed read keeps what was shown under its banner; a first read that fails shows no node,
     * so the pages leave their skeletons. While honk reports a provider refreshing, reads again each second.
     */
    internal fun load(tested: Map<String, HealthObservation> = emptyMap()) {
        reading?.cancel()
        watching?.cancel()
        reading = viewModelScope.launch {
            if (!attempt(NodesAction.Read) { read.value = withContext(io) { readAll(tested) } }) return@launch
            if (read.value?.refreshing.isNullOrEmpty()) return@launch
            watching = viewModelScope.launch {
                delay(REFRESH_POLL_MS)
                load(tested)
            }
        }
    }

    internal suspend fun catalogState(): NodesState? {
        reading?.join()
        return read.value?.state?.takeUnless { failure.value?.action == NodesAction.Read }
    }

    /** Node [id] with honk's recent samples, for its page; null when honk does not answer, and the page keeps the last probe. */
    internal suspend fun detail(id: String): Node? = withContext(io) { runCatching { catalog.node(id) }.getOrNull() }

    private suspend fun readAll(tested: Map<String, HealthObservation>): Read {
        val (groups, nodes, providers) = catalog.snapshot()
        val state = nodesState(nodes, providers, mainGroup(groups, NativeRouting(api).rules()), places, tested, groups.associateBy { it.id })
        val scoring = groups.filter { it.policy.kind == PolicyKind.Score }
        val marks = scoring.takeIf { it.isNotEmpty() }?.let {
            RvScoreMarks(
                it.mapNotNullTo(mutableSetOf()) { g -> g.runtime.selection.tcp?.resolvedLeafNodeId },
                it.mapNotNullTo(mutableSetOf()) { g -> g.runtime.selection.udp?.resolvedLeafNodeId },
            )
        }
        return Read(state, groups, nodes, providers.filter { it.refreshing }.mapTo(HashSet()) { it.id }, marks)
    }

    /**
     * Makes [nodeId] the main group's node on [network] (both, unless the caller's 套用到 row chose one). [onPicked] runs
     * once honk has switched, never after a failure (Busy included), so a page that closes on a pick stays open to show
     * the failure and its 重試. Does nothing before the first read, or with no main group (the pages say so). honk selects
     * the group's own members, so the node goes as the member that carries it ([memberFor]).
     */
    internal fun pick(nodeId: String, network: SelectionNetwork = SelectionNetwork.Both, onPicked: () -> Unit = {}) {
        val shown = read.value ?: return
        val main = shown.state.main?.id ?: return
        val groups = shown.groups.associateBy { it.id }
        val member = groups[main]?.let { memberFor(it, nodeId, groups) } ?: nodeId
        val pick = Pick(nodeId, network, member).also { lastPick = it }
        pending.value = pick
        viewModelScope.launch {
            val done = attempt(NodesAction.Select) {
                withContext(io) { after.switch(RouteSwitch.Member(main, member, network)) { catalog.select(main, member, network) } }
            }
            // A pick a later one superseded does not close the page while the later one is still switching.
            if (done && lastPick === pick) {
                lastPick = null
                load()
                onPicked()
                reading?.join()
            }
            pending.compareAndSet(pick, null)
        }
    }

    /**
     * Probes every group's nodes, then every node in no group on its own; the rows show the test running until honk has recorded
     * the results. The read after it shows each node's own result ([byNode]). Nodes Android's local network refusal
     * failed are tested again once access is allowed ([retested]); refused, the test fails with [ErrorCode.LocalNetwork]
     * and its results still show.
     */
    fun test() = probe(null)

    /** Probes [nodeId] alone (a row's menu, the node's page); the read after it shows this test's result, not honk's latest probe. */
    fun testNode(nodeId: String) = probe(nodeId)

    private fun probe(nodeId: String?) {
        if (running.value != null) return
        lastTest = nodeId
        running.value = nodeId?.let(::setOf).orEmpty()
        val groups = read.value?.groups.orEmpty()
        val nodes = read.value?.nodes.orEmpty()
        viewModelScope.launch {
            try {
                var tested = emptyMap<String, HealthObservation>()
                attempt(NodesAction.Test) {
                    val results = withContext(io) { if (nodeId != null) probes.node(nodeId) else probes.groups(groups, nodes) }
                    val probed = localNetwork.retested(results, catalog, probes, io)
                    tested = probed.results.byNode()
                    if (probed.refused) throw EngineException(ErrorCode.LocalNetwork)
                }
                load(tested)
            } finally {
                running.value = null
            }
        }
    }

    /** Refreshes provider [id]; its row shows it updating until honk has fetched it ([NodesUi.updating]). */
    fun update(id: String) {
        if (id in updating.value) return
        updating.update { it + id }
        viewModelScope.launch {
            try {
                if (attempt(NodesAction.Update, subscriptionName(id), providerId = id) { withContext(io) { catalog.refreshOrJoin(api, id, localNetwork) } }) load()
            } finally {
                updating.update { it - id }
            }
        }
    }

    /** Deletes provider [id], once its row's sheet has asked. */
    fun remove(id: String) {
        viewModelScope.launch {
            if (attempt(NodesAction.Remove, providerId = id) { withContext(io) { catalog.removeProvider(id) } }) load()
        }
    }

    /**
     * Asks honk for node [id]'s share link, only now that the user asked for it, and hands it to [put] (the clipboard);
     * the link is kept nowhere else.
     */
    fun copyLink(id: String, put: (String) -> Unit) {
        lastShare = id
        lastShareShown = false
        viewModelScope.launch { attempt(NodesAction.Share) { put(withContext(io) { catalog.shareLink(id) }) } }
    }

    /** As [copyLink], for 顯示 QR 碼: the link goes to its sheet ([shown]), with the node's name; a failure is the same banner. */
    fun showQr(id: String) {
        lastShare = id
        lastShareShown = true
        val name = read.value?.state?.node(id)?.name.orEmpty()
        viewModelScope.launch { attempt(NodesAction.Share) { shownLink.value = RvShownLink(name, withContext(io) { catalog.shareLink(id) }) } }
    }

    /** Closes 顯示 QR 碼's sheet; the link goes with it. */
    fun closeQr() {
        shownLink.value = null
    }

    /**
     * Runs the failed action again: the last pick, test, read, update, deletion or copy. The page that asks gives what a
     * pick does once honk has switched ([onPicked]) and where a link goes ([put]), as for the first attempt.
     */
    fun retry(onPicked: () -> Unit = {}, put: (String) -> Unit = {}) {
        val failed = failure.value ?: return
        when (failed.action) {
            NodesAction.Select -> lastPick?.let { pick(it.nodeId, it.network, onPicked) }
            NodesAction.Test -> probe(lastTest)
            NodesAction.Read -> load()
            NodesAction.Update -> failed.providerId?.let(::update)
            NodesAction.Remove -> failed.providerId?.let(::remove)
            NodesAction.Share -> lastShare?.let { if (lastShareShown) showQr(it) else copyLink(it, put) }
        }
    }

    private fun keep(use: suspend NodeListSettings.() -> Unit) {
        val kept = settings ?: return
        viewModelScope.launch { kept.use() }
    }

    private fun subscriptionName(id: String): String? = read.value?.state?.subscriptions?.firstOrNull { it.id == id }?.name

    /** A success clears the failure only if it matches the action and subscription, when there is one. */
    private suspend fun attempt(
        action: NodesAction,
        subject: String? = null,
        providerId: String? = null,
        call: suspend () -> Unit,
    ): Boolean {
        val error = try {
            call()
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            error
        }
        failure.update { last ->
            when {
                error != null -> NodesFailure(action, error.errorCode(), subject, providerId)
                last?.action == action && last.providerId == providerId -> null
                else -> last
            }
        }
        return error == null
    }

    companion object {
        private const val STOP_MS = 5_000L

        internal fun factory(api: NativeApi, localNetwork: LocalNetworkAccess, after: AfterSwitch, settings: NodeListSettings): ViewModelProvider.Factory = viewModelFactory {
            initializer { NodesViewModel(api, localNetwork = localNetwork, after = after, settings = settings) }
        }
    }
}
