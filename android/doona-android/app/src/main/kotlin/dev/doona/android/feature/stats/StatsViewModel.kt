package dev.doona.android.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.feature.activity.HonkProfile
import dev.doona.android.feature.activity.readHonkProfile
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.subscriptions.REFRESH_POLL_MS
import dev.doona.android.feature.subscriptions.refreshOrJoin
import dev.doona.android.honk.HonkUsage
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeProbes
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.NativeRuntime
import dev.doona.android.honk.OutboundTraffic
import dev.doona.android.honk.ProviderKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/** What [StatsViewModel] has read so far, and whether its first read is still under way. */
private class StatsRead(val profile: HonkProfile?, val outbounds: List<OutboundTraffic>?, val usage: HonkUsage?, val waiting: Boolean)

/**
 * The 統計 page: reads honk's profile ([api]: providers, nodes, groups, rules), its bytes per outbound and its bytes per
 * hour by [load] and maps them with [rvStatsState] by the chips' picks (the range, the subscription) and the local days
 * of [zone] on [work]. While the page is shown only the bytes per hour are read again, every [USAGE_MS], so 今日
 * follows a download; the rest waits for a tool to run. A read that fails keeps the
 * last answer. The tools probe every group's members and refresh every
 * provider, then read the profile again; a tool that fails leaves its [failure] until it next succeeds. A week starts on
 * [firstDay], the locale's.
 */
internal class StatsViewModel(
    private val api: NativeApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val firstDay: () -> DayOfWeek = { WeekFields.of(Locale.getDefault()).firstDayOfWeek },
    work: CoroutineDispatcher = Dispatchers.Default,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val localNetwork: LocalNetworkAccess = LocalNetworkAccess { true },
) : ViewModel() {
    private val catalog = NativeCatalog(api)
    private val routing = NativeRouting(api)
    private val probes = NativeProbes(api)
    private val runtime = NativeRuntime(api)
    private val outbounds = MutableStateFlow<List<OutboundTraffic>?>(null)
    private val usage = MutableStateFlow<HonkUsage?>(null)
    private val profile = MutableStateFlow<HonkProfile?>(null)
    private var reading: Job? = null
    private var watching: Job? = null
    private val waiting = MutableStateFlow(true)

    private val range = MutableStateFlow(RvStatsRange.Today)
    private val subscription = MutableStateFlow<String?>(null)

    /** [usage], read again every [USAGE_MS] while collected; honk adds to it each second while the app is seen. */
    private val liveUsage: Flow<HonkUsage?> = channelFlow {
        launch {
            while (true) {
                delay(USAGE_MS)
                withContext(io) { runCatching { runtime.usage() } }.onSuccess { usage.value = it }
            }
        }
        usage.collect { send(it) }
    }

    private val read = combine(profile, outbounds, liveUsage, waiting) { profile, outbounds, usage, waiting -> StatsRead(profile, outbounds, usage, waiting) }

    val uiState: StateFlow<RvStatsState> = combine(read, range, subscription) { read, range, subscription ->
        rvStatsState(StatsInput(read.profile, clock(), zone(), range, subscription, firstDay(), read.outbounds, read.usage, read.waiting))
    }
        .flowOn(work)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), rvStatsState(StatsInput(null, clock(), zone(), firstDay = firstDay(), waiting = true)))

    private val failed = MutableStateFlow<StatsFailure?>(null)
    private val running = MutableStateFlow(emptySet<StatsTool>())

    /** The tools running now; 更新所有訂閱 also while honk reports a subscription refreshing. */
    val runningTools: StateFlow<Set<StatsTool>> = combine(running, profile) { tools, read -> if (read.refreshing()) tools + StatsTool.UpdateAll else tools }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** The last tool that failed, shown as a banner until that tool next succeeds. */
    val failure: StateFlow<StatsFailure?> = failed.asStateFlow()

    /**
     * Reads honk's profile, its bytes per outbound and its bytes per hour; a failed read keeps the last one. While honk
     * reports a subscription refreshing, reads again each second.
     */
    fun load() {
        reading?.cancel()
        watching?.cancel()
        reading = viewModelScope.launch {
            val fresh = withContext(io) { runCatching { readHonkProfile(catalog, routing) } }.onSuccess { profile.value = it }.getOrNull()
            withContext(io) { runCatching { runtime.outbounds() } }.onSuccess { outbounds.value = it }
            withContext(io) { runCatching { runtime.usage() } }.onSuccess { usage.value = it }
            waiting.value = false
            if (fresh.refreshing()) {
                watching = viewModelScope.launch {
                    delay(REFRESH_POLL_MS)
                    load()
                }
            }
        }
    }

    /** The range chip's pick: 今天, 本週 or 本月. */
    fun pickRange(picked: RvStatsRange) {
        range.value = picked
    }

    /** The subscription chip's pick, by id; null is 全部訂閱. */
    fun pickSubscription(id: String?) {
        subscription.value = id
    }

    /** 測試所有節點: a probe of every group's members. */
    fun testAll() = attempt(StatsTool.TestAll) {
        val snapshot = profile.value
        runCatching { probes.groups(snapshot?.groups ?: catalog.groups(), snapshot?.nodes ?: catalog.nodes()) }.exceptionOrNull()?.let { StatsFailure(StatsTool.TestAll, it.errorCode()) }
    }

    /**
     * 更新所有訂閱: each provider refreshed in turn (honk queues at most 16), and one that fails does not hold the others
     * back; the first that failed names the banner.
     */
    fun updateAll() = attempt(StatsTool.UpdateAll) {
        val providers = (profile.value?.providers ?: catalog.providers()).filter { it.kind == ProviderKind.Subscription }
        val results = providers.map { provider ->
            // refreshOrJoin blocks, and runCatching keeps a cancellation: a cleared ViewModel stops here.
            ensureActive()
            provider to runCatching { catalog.refreshOrJoin(api, provider.id, localNetwork) }.exceptionOrNull()
        }
        results.firstNotNullOfOrNull { (provider, error) -> error?.let { StatsFailure(StatsTool.UpdateAll, it.errorCode(), provider.name) } }
    }

    /** The banner's 重試: the failed tool again. */
    fun retry() {
        when (failed.value?.tool) {
            StatsTool.TestAll -> testAll()
            StatsTool.UpdateAll -> updateAll()
            null -> Unit
        }
    }

    /** Runs [tool] on [io], then reads the profile again: a failure replaces the banner, a success clears that tool's own. */
    private fun attempt(tool: StatsTool, call: suspend CoroutineScope.() -> StatsFailure?) {
        if (tool in running.value) return
        running.value += tool
        viewModelScope.launch {
            val failure = withContext(io) { runCatching { coroutineScope { call() } }.getOrElse { StatsFailure(tool, it.errorCode()) } }
            failed.update { shown -> failure ?: shown?.takeUnless { it.tool == tool } }
            running.value -= tool
            load()
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** As often as 連線 reads honk. */
        const val USAGE_MS = 1_000L

        fun factory(api: NativeApi, localNetwork: LocalNetworkAccess): ViewModelProvider.Factory = viewModelFactory {
            initializer { StatsViewModel(api, localNetwork = localNetwork) }
        }
    }
}

/** Whether honk reports a subscription of this profile refreshing. */
private fun HonkProfile?.refreshing(): Boolean = this?.providers.orEmpty().any { it.kind == ProviderKind.Subscription && it.refreshing }
