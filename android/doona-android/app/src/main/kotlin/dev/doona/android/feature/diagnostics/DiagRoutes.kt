package dev.doona.android.feature.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.app.diagStreams
import dev.doona.android.designsystem.rv.LocalRvUnder
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.InstalledApps
import dev.doona.android.engine.Status
import dev.doona.android.feature.activity.awayLabel
import dev.doona.android.feature.connections.rvRuleTarget
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.messageRes
import dev.doona.android.feature.passing
import dev.doona.android.feature.readMessageRes
import dev.doona.android.feature.reasonRes
import dev.doona.android.honk.NativeApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Most diagnostic pages read once when they open. DNS 記錄 and DNS 統計 poll while in front;
// 日誌檢視 and 事件 follow honk's streams instead.

/**
 * Where the diagnostic pages lead: another page, a flow, 流量路徑, a DNS record and a cache entry (steps of their pages),
 * a connection, a new rule for a destination (null: none), DNS 組態 and 記錄設定.
 */
internal class DiagNav(
    val onPage: (RvDiagPageKind) -> Unit,
    val onFlow: (String) -> Unit,
    val onFlowMap: () -> Unit,
    val onRecording: () -> Unit,
    val onDnsRecord: (Int) -> Unit,
    val onDnsCacheEntry: (domain: String, type: String) -> Unit,
    val onConnection: (String) -> Unit,
    val onAddRule: (String?) -> Unit,
    val onDnsConfig: () -> Unit,
)

/** 總覽 on `GET /runtime`, `/version`, `/runtime/memory` and `/capabilities`; its card opens the other pages. */
@Composable
internal fun DiagOverviewRoute(api: NativeApi, onBack: () -> Unit, onPage: (RvDiagPageKind) -> Unit, onHistory: () -> Unit) {
    val model = viewModel { ReloadModel(api) }
    val state by model.uiState.collectAsStateWithLifecycle()
    DiagRead(stringResource(R.string.rv_diag_title), onBack, diagRead { api.overview() }) { o, reread, failed ->
        val reload = { model.reload(reread) }
        val banner = state.failure?.let { failureNotice(R.string.rv_diag_reload_failed, it, reload, reason = it.reasonRes()) } ?: failed
        RvOverviewScreen(o, onBack, onPage, onHistory, reload.takeIf { o.canReload }, state.busy, banner)
    }
}

/** One of the pages 總覽 opens. */
@Composable
internal fun DiagPageRoute(api: NativeApi, page: RvDiagPageKind, nav: DiagNav, onBack: () -> Unit) {
    when (page) {
        RvDiagPageKind.Flows -> FlowsRoute(api, nav, onBack)

        RvDiagPageKind.DnsQuery -> DnsQueryRoute(api, nav, onBack)

        RvDiagPageKind.DnsCache -> DnsCacheRoute(api, nav, onBack)

        RvDiagPageKind.DnsLog -> DnsLogRoute(api, nav, onBack)

        RvDiagPageKind.DnsStats -> DnsStatsRoute(api, nav, onBack)

        RvDiagPageKind.Logs -> LogsRoute(api, diagStreams(), nav, onBack)

        RvDiagPageKind.Events -> {
            val streams = diagStreams()
            val (events, banner) = diagStream(streams.events)
            val tunnel by streams.tunnel.collectAsStateWithLifecycle()
            RvEventsScreen(events, tunnel is Status.Running, onBack, banner, tunnel.awayLabel ?: R.string.status_stopped)
        }
    }
}

/** 日誌檢視 over [streams]' records; the recorder's state is read as the page opens and as it comes back. */
@Composable
internal fun LogsRoute(api: NativeApi, streams: DiagStreams, nav: DiagNav, onBack: () -> Unit) {
    val (records, banner) = diagStream(streams.logs)
    val level by streams.logLevel.collectAsStateWithLifecycle()
    val recorder by diagRead { runCatching { api.logsOff() }.getOrDefault(false) }.uiState.collectAsStateWithLifecycle()
    RvLogsScreen(records, onBack, nav.onRecording, banner, level.asRvLevel(), unrecorded = recorder.value == true)
}

/**
 * A stream page's items, the process's [model] followed while the page is started and in sight, with the notice and
 * 重試 of a refusal. A refused stream shows no items, as a failed read does.
 */
@Composable
private fun <T> diagStream(model: DiagStream<T>): Pair<List<T>?, RvNotice?> {
    if (!LocalRvUnder.current()) {
        LifecycleStartEffect(model) {
            model.shown()
            onStopOrDispose { model.hidden() }
        }
    }
    val stream by model.uiState.collectAsStateWithLifecycle()
    val failure = stream.failure ?: return stream.items to null
    return null to failureNotice(R.string.rv_diag_read_failed, failure, model::retry)
}

/**
 * A flow by honk's [id] (`GET /flows/{id}`), its app found by its owner's uid in [apps]: 檢視連線 opens its connection, 新增規則 starts a rule for its target, or an
 * empty one when honk gives no host or address.
 */
@Composable
internal fun DiagFlowRoute(api: NativeApi, apps: InstalledApps, id: String, nav: DiagNav, onBack: () -> Unit) {
    DiagRead(stringResource(R.string.rv_diag_flows), onBack, diagRead { api.flow(id, apps) }) { flow, _, _ ->
        // A flow with no domain gives its address, which a rule matches as a CIDR (as 連線 does).
        RvFlowDetailScreen(flow, onBack, nav.onConnection, onAddRule = { nav.onAddRule(flow.target?.let(::rvRuleTarget)) })
    }
}

@Composable
private fun FlowsRoute(api: NativeApi, nav: DiagNav, onBack: () -> Unit) {
    DiagRead(stringResource(R.string.rv_diag_flows), onBack, flowsRead(api)) { (f, recording), _, _ ->
        RvFlowsScreen(f.flows, f.map, f.coverage, recording?.first, onBack, onMap = nav.onFlowMap, onFlow = { nav.onFlow(it.id) }, onRecording = nav.onRecording, unrecorded = recording?.second == true)
    }
}

/** 流量路徑, a step of 流量記錄: the flows that page read, mapped; restored alone, it reads them as that page would. */
@Composable
internal fun DiagFlowMapRoute(api: NativeApi, onBack: () -> Unit) {
    var byDevice by rememberSaveable { mutableStateOf(false) }
    DiagRead(stringResource(R.string.rv_diag_traffic_path), onBack, flowsRead(api)) { (f, _), _, _ ->
        RvFlowMapScreen(f.map, f.flows.size, byDevice, { byDevice = it }, onBack)
    }
}

/** 流量記錄's read, which 流量路徑 shares as its step. */
@Composable
private fun flowsRead(api: NativeApi) = diagRead { api.flows() to runCatching { api.flowRecording() }.getOrNull() }

/**
 * DNS 查詢: its choices are read as the page opens, and again when a query's outcome changes; the name is asked only when
 * 查詢 is pressed.
 */
@Composable
private fun DnsQueryRoute(api: NativeApi, nav: DiagNav, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var domain by rememberSaveable { mutableStateOf("") }
    var bypass by rememberSaveable { mutableStateOf(false) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var upstream by rememberSaveable { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf(emptyList<RvDnsResult>()) }
    var failure by remember { mutableStateOf<ErrorCode?>(null) }
    val options by produceState(RvDnsQueryOptions(), api, failure, results.isEmpty()) {
        val last = value
        value = withContext(Dispatchers.IO) { api.dnsQueryOptions(last) }
    }
    var busy by remember { mutableStateOf(false) }
    val query = query@{
        if (busy) return@query
        val name = domain.trim()
        busy = true
        scope.launch {
            val answer = withContext(Dispatchers.IO) { runCatching { api.dnsQuery(name, bypass, type, upstream) } }
            results = answer.getOrDefault(emptyList())
            failure = answer.exceptionOrNull()?.errorCode()
            busy = false
        }
        Unit
    }
    RvDnsQueryScreen(
        domain,
        { domain = it },
        bypass,
        { bypass = it },
        results,
        failure?.let { failureNotice(R.string.rv_diag_query_failed, it, query) },
        onQuery = query.takeIf { domain.isNotBlank() },
        onBack,
        onViewCache = { nav.onPage(RvDiagPageKind.DnsCache) },
        onAddRule = { nav.onAddRule(results.firstOrNull()?.domain?.trimEnd('.')) },
        querying = busy,
        type = RvDnsPick(type, options.types) { type = it },
        upstream = RvDnsPick(upstream, options.upstreams) { upstream = it },
    )
}

/**
 * DNS 快取: 清除全部快取 flushes honk's cache and reads it again. A cache honk cannot read (one past its snapshot's
 * size) can still be cleared: the page then shows no entries, the read's failure and its 重試.
 */
@Composable
private fun DnsCacheRoute(api: NativeApi, nav: DiagNav, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    DiagRead(stringResource(R.string.rv_diag_dns_cache), onBack, cacheRead(api)) { read, reload, _ ->
        var failure by remember { mutableStateOf<ErrorCode?>(null) }
        var busy by remember { mutableStateOf(false) }
        // 清除全部快取 is felt when honk answers: a confirm when the cache is empty, a reject when it refused.
        val haptic = LocalHapticFeedback.current
        val clear = {
            busy = true
            scope.launch {
                failure = withContext(Dispatchers.IO) { runCatching { api.flushDnsCache() } }.exceptionOrNull()?.errorCode()
                busy = false
                haptic.performHapticFeedback(if (failure == null) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
                if (failure == null) reload()
            }
            Unit
        }
        val cache = read.getOrNull()
        val banner = failure?.let { failureNotice(R.string.rv_diag_flush_failed, it, clear, reason = it.messageRes()) }
            ?: read.exceptionOrNull()?.let { failureNotice(R.string.rv_diag_read_failed, it.errorCode(), reload) }
        val open = { e: RvDnsCacheEntry -> nav.onDnsCacheEntry(e.domain, e.type) }.takeIf { cache?.details == true }
        RvDnsCacheScreen(cache?.entries.orEmpty(), cache?.usage?.entries, banner, clearing = busy, onClear = clear, onBack, onEntry = open)
    }
}

/** DNS 快取's read, which an entry's details share as its step. */
@Composable
private fun cacheRead(api: NativeApi) = diagRead { runCatching { api.dnsCache() } }

/**
 * The cache's entries of [domain] and [type], read from honk as the details open; the list's facts show until it answers.
 * 刪除 evicts that name and type, goes back and reads the list again.
 */
@Composable
internal fun DnsCacheEntryRoute(api: NativeApi, domain: String, type: String, onBack: () -> Unit) {
    val list = cacheRead(api)
    val listed by list.uiState.collectAsStateWithLifecycle()
    val cache = listed.value?.getOrNull()
    var attempt by remember { mutableIntStateOf(0) }
    val read by produceState<Result<List<RvDnsCacheEntry>>?>(null, attempt) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { api.dnsCacheEntry(domain, type) } }
    }
    var failure by remember { mutableStateOf<ErrorCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val remove = remove@{
        if (busy) return@remove
        busy = true
        // In the list model's scope: Back during a slow delete still reads the list again.
        list.viewModelScope.launch {
            failure = withContext(Dispatchers.IO) { runCatching { api.deleteDnsCacheEntry(domain, type) } }.exceptionOrNull()?.errorCode()
            busy = false
            haptic.performHapticFeedback(if (failure == null) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
            if (failure == null) {
                list.reload()
                onBack()
            }
        }
        Unit
    }
    val banner = failure?.let { failureNotice(R.string.rv_diag_flush_failed, it, remove, reason = it.messageRes(), enabled = !busy) }
        ?: read?.exceptionOrNull()?.let { failureNotice(R.string.rv_diag_read_failed, it.errorCode(), { attempt++ }) }
    val entries = read?.getOrNull() ?: cache?.entries.orEmpty().filter { it.domain == domain && it.type == type }
    RvDnsCacheEntryScreen(domain, type, entries, reading = read == null, banner, removing = busy, onRemove = remove.takeIf { cache?.removable == true }, onBack, gone = read?.getOrNull()?.isEmpty() == true)
}

/**
 * DNS 記錄 refreshes from the newest record while in front. An expired cursor's 重試 starts over from the newest page.
 * A record opens from the snapshot the user tapped, which the refresh cannot change.
 */
@Composable
private fun DnsLogRoute(api: NativeApi, nav: DiagNav, onBack: () -> Unit) {
    val model = dnsLogModel(api)
    DnsWatch(model) { api.refreshDnsLog(it) }
    val read by model.uiState.collectAsStateWithLifecycle()
    DiagRead(stringResource(R.string.rv_diag_dns_log), onBack, model) { pages, reload, readFailed ->
        val older = pages.last().next?.let { cursor -> { model.more({ api.dnsLog(cursor) }) { held, page -> held + page } } }
        val banner = readFailed ?: read.moreFailure?.let { failureNotice(R.string.rv_diag_read_failed, it, if (it == ErrorCode.NotFound) reload else older ?: reload) }
        RvDnsLogScreen(
            pages.map { it.records },
            pages.last().retained,
            banner,
            older,
            onRecord = { index ->
                model.stepValue = pages
                nav.onDnsRecord(index)
            },
            onBack = onBack,
            unrecorded = pages.first().unrecorded,
        )
    }
}

/**
 * A record of DNS 記錄 by its [index] in the tapped snapshot. Restored without it, the step goes back to the list.
 */
@Composable
internal fun DnsRecordRoute(api: NativeApi, index: Int, nav: DiagNav, onBack: () -> Unit) {
    val record = dnsLogModel(api).stepValue?.asSequence()?.flatMap { it.records.asSequence() }?.elementAtOrNull(index)
    if (record == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    RvDnsRecordScreen(record, onBack, onAddRule = { nav.onAddRule(record.name.trimEnd('.')) })
}

/** DNS 記錄's model is shared with its record step; only the list starts a read. */
@Composable
private fun dnsLogModel(api: NativeApi): DiagReadModel<List<RvDnsLogPage>> = dnsModel { listOf(api.dnsLogHead()) }

/** DNS 統計 over honk's counters, the retained log's newest [STATS_PAGES] pages and the cache's usage. */
@Composable
private fun DnsStatsRoute(api: NativeApi, nav: DiagNav, onBack: () -> Unit) {
    val model = dnsModel {
        Triple(
            api.dnsLogHead(STATS_PAGES),
            runCatching { api.dnsCacheUsage() }.getOrNull(),
            runCatching { api.dnsTotals() }.getOrNull(),
        )
    }
    DnsWatch(model)
    DiagRead(stringResource(R.string.rv_diag_dns_statistics), onBack, model) { (log, usage, totals), _, _ ->
        var byDomain by rememberSaveable { mutableStateOf(true) }
        RvDnsStatsScreen(log.records, log.retained, usage, byDomain, { byDomain = it }, onBack, nav.onDnsConfig, onViewCache = { nav.onPage(RvDiagPageKind.DnsCache) }, unrecorded = log.unrecorded, totals = totals)
    }
}

@Composable
private fun <T> dnsModel(read: () -> T): DiagReadModel<T> =
    viewModel(factory = DiagReadModel.factory(startImmediately = false, read = read))

@Composable
private fun <T> DnsWatch(model: DiagReadModel<T>, refresh: ((T?) -> T)? = null) {
    if (!LocalRvUnder.current()) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.watchDns(refresh) }
        }
    }
}

/** How many pages of the DNS log DNS 統計 reads: 1,000 records at honk's page of 200. */
private const val STATS_PAGES = 5

/** The read of the page this entry (or the page it is a step of) shows, made on its first use, read again as [DiagReadModel.shown] says. */
@Composable
private fun <T> diagRead(read: () -> T): DiagReadModel<T> {
    val model: DiagReadModel<T> = viewModel(factory = DiagReadModel.factory(read = read))
    // A page kept out of sight under another does not show the read: it shows it again as it comes back.
    if (!LocalRvUnder.current()) {
        DisposableEffect(model) {
            model.shown()
            onDispose { model.hidden() }
        }
    }
    return model
}

/**
 * The page of [model]'s read: [content] gets the value, the reload, and the notice with 重試 of a read again that failed
 * for a passing reason ([diagAnswer]) over the value read before. Until the first answer the page is its bare frame
 * under [title]; a failure with nothing read, or one that does not pass, is that frame with the reason and 重試. A
 * reload keeps what the page showed until honk answers. The wait gives way to the answer as a skeleton does
 * ([RvSkeletonFade]); an answer and a failure fade through each other ([RvFadeThrough]) by which they are, so an answer
 * that replaces another shows without a fade.
 */
@Composable
private fun <T> DiagRead(title: String, onBack: () -> Unit, model: DiagReadModel<T>, content: @Composable (T, reload: () -> Unit, failed: RvNotice?) -> Unit) {
    val read by model.uiState.collectAsStateWithLifecycle()
    RvSkeletonFade(!read.answered, { RvDiagPage(title, onBack) {} }) {
        RvFadeThrough(read.failure.takeIf { read.value == null }, "diag read") { failure ->
            if (failure == null) {
                content(read.value ?: return@RvFadeThrough, model::reload, read.failure?.let { failureNotice(R.string.rv_diag_read_failed, it, model::reload) })
            } else {
                // What honk no longer keeps (410 flow_expired) cannot come back: the notice leads back instead of 重試.
                val notice = if (failure == ErrorCode.NotFound) failureNotice(R.string.rv_diag_read_failed, failure, onBack, R.string.ui_back) else failureNotice(R.string.rv_diag_read_failed, failure, model::reload)
                RvDiagPage(title, onBack) { RvGutter(banner = notice) {} }
            }
        }
    }
}

/**
 * What a diagnostic page shows after [answer] over what it [shown]: a read that failed for a passing reason
 * ([ErrorCode.passing]) keeps the value read before, with that failure's code; any other answer takes its place.
 */
internal fun <T> diagAnswer(shown: Pair<Result<T>, ErrorCode?>?, answer: Result<T>): Pair<Result<T>, ErrorCode?> {
    val code = answer.exceptionOrNull()?.errorCode()
    val kept = shown?.first?.takeIf { it.isSuccess }
    return if (kept != null && code != null && code.passing) kept to code else answer to null
}

@Composable
internal fun failureNotice(title: Int, code: ErrorCode, retry: () -> Unit, action: Int = R.string.rv_retry, reason: Int = code.readMessageRes(), enabled: Boolean = true) =
    RvNotice(RvNoticeKind.Error, stringResource(title), stringResource(reason), stringResource(action), retry, actionEnabled = enabled)
