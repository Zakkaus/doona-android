package dev.doona.android.feature.activity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.app.afterSwitch
import dev.doona.android.app.localNetwork
import dev.doona.android.app.nativeApi
import dev.doona.android.app.saveMode
import dev.doona.android.designsystem.rv.RV_NAV_POLICY
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvPullLook
import dev.doona.android.engine.Engine
import dev.doona.android.engine.Mode
import dev.doona.android.engine.NetworkState
import dev.doona.android.engine.Status
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.readMessageRes
import dev.doona.android.report.CrashOffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * Where 活動 leads, the shell's to give: the page's own routes ([RvActivityRoutes] without the latency test, which the
 * ViewModel runs), the pages 更多's menu lists ([MoreAction]), and what each notice's action opens: 新增訂閱, the per-app
 * list, the update check, the report, 背景執行, and the system's network, notification and VPN settings. [exportReport] opens the
 * report and hands it a callback to call once the report page holds the crash's offer; only then is the offer taken down,
 * so a route that opens nothing never calls it and leaves the offer up.
 */
internal class ActivityRoutes(
    val traffic: (upload: Boolean) -> Unit,
    val stats: () -> Unit,
    val search: () -> Unit,
    val nodes: () -> Unit,
    val node: (String) -> Unit,
    val tab: (Int) -> Unit,
    val rule: (String) -> Unit,
    val rules: () -> Unit,
    val subscriptions: () -> Unit,
    val subscription: (String) -> Unit,
    val trace: () -> Unit,
    val diagnostics: () -> Unit,
    val report: () -> Unit,
    val addSubscription: () -> Unit,
    val pasteLinks: () -> Unit,
    val addNode: () -> Unit,
    val perApp: () -> Unit,
    val checkUpdate: () -> Unit,
    val exportReport: (onReportHasOffer: () -> Unit) -> Unit,
    val networkSettings: () -> Unit,
    val vpnSettings: () -> Unit,
    val notifySettings: () -> Unit,
    val background: () -> Unit,
)

/**
 * What 活動 does with the crash offer: [shown] once its notice reached the screen (it writes the disk, so the page calls
 * it on [disk], off the main thread), [dismiss] once 匯出報告 has opened the report and the report page holds the offer.
 * [ActivityRoute] takes them from `CrashOffer`.
 */
internal class ActivityCrashOffer(val shown: () -> Unit, val dismiss: () -> Unit, val disk: CoroutineContext = Dispatchers.IO)

/**
 * The 活動 entry: builds the ViewModel with [crashOffer]'s offer (none without one), the default [network] (the app's
 * `NetworkStateSource.state`) and what the user refused on the way to connecting ([refusals], which `MainActivity`
 * sets), and shows [ActivityPage]. [onTested] runs after each of 活動's latency tests; [added] is the subscription the app's
 * last import added.
 */
@Composable
internal fun ActivityRoute(
    engine: Engine,
    crashOffer: CrashOffer?,
    network: Flow<NetworkState>,
    refusals: ConnectRefusals,
    onConnect: () -> Unit,
    routes: ActivityRoutes,
    onTested: () -> Unit,
    added: Flow<RvSubscription?>,
    pull: RvPullLook = RvPullLook.None,
) {
    val offered = remember(crashOffer) { crashOffer?.offered ?: MutableStateFlow(false) }
    val online = remember(network) { steadyOnline(network.map { it.online }) }
    val signIn = remember(engine) { steadySignIn(engine.signIn) }
    val viewModel: ActivityViewModel = viewModel(factory = ActivityViewModel.factory(engine, nativeApi(), offered, online, signIn, refusals, afterSwitch(), saveMode(), localNetwork(), onTested, added) { network.first().online })
    LifecycleStartEffect(viewModel) {
        viewModel.load()
        onStopOrDispose {}
    }
    val crash = remember(crashOffer) { crashOffer?.let { ActivityCrashOffer(it::shown, it::dismiss) } }
    ActivityPage(viewModel, crash, onConnect, routes, pull)
}

/**
 * 活動 from [viewModel]: its page state, collected while the page is started and held while the pull or the picker
 * ([pull]) covers it, and read again once it is uncovered. A fresh connect goes through [onConnect] for consent;
 * a held capture can only retry itself. A failed action's banner comes before the regular notice. [crash] is the offer
 * the crash notice marks shown and 匯出報告 dismisses.
 */
@Composable
internal fun ActivityPage(viewModel: ActivityViewModel, crash: ActivityCrashOffer?, onConnect: () -> Unit, routes: ActivityRoutes, pull: RvPullLook = RvPullLook.None) {
    val live by viewModel.ui.collectAsStateWithLifecycle()
    val switchingTo by viewModel.switchingTo.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val writable by viewModel.modeWritable.collectAsStateWithLifecycle()
    val ui = rememberHeldWhileCovered(pull) { live }
    // The picker over 活動 can switch the main node or test the nodes: 活動 reads honk again as it comes back.
    LaunchedEffect(viewModel, pull) { snapshotFlow { pull.progress() > 0f }.drop(1).filter { !it }.collect { viewModel.load() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { viewModel.watchProfile() }
            viewModel.watchExit()
        }
    }
    val onAction = viewModel::onAction
    var hint by remember { mutableStateOf<Int?>(null) }
    val untestable = latencyHint(ui.state)
    LaunchedEffect(untestable) { hint = null }
    val page = remember(routes, viewModel, writable, untestable) {
        pageRoutes(routes, writable) { untestable?.let { hint = it } ?: viewModel.onAction(ActivityAction.TestLatency) }
    }
    if (ui.failure == null && ui.notice == RvActivityNotice.Crash && crash != null) {
        // The offer reached the screen: it is not made again for this crash, even if the user leaves without exporting.
        // A failed action's banner takes the notice's place, so the offer is not shown while one stands.
        LaunchedEffect(crash) { withContext(crash.disk) { crash.shown() } }
    }
    RvRejectHaptic(ui.failure?.takeIf { it.attempt == RvActivityAttempt.SwitchMode })
    val readError = ui.readError
    val failure = ui.failure
    val untested = hint
    val pickMode = { picked: Mode -> onAction(ActivityAction.SetMode(picked)) }.takeIf { writable && switchingTo == null && ui.state.mode != null }
    // Whether the notice has asked for 出站模式's menu.
    val modeAsked = remember { mutableStateOf(false) }
    val askMode = { modeAsked.value = true }.takeIf { pickMode != null }
    val banner = when {
        untested != null -> rvLatencyHintBanner(untested) { hint = null }

        // The separate capture banner owns Retry; ignore stale tunnel notices that could offer Connect.
        failure != null -> rvActivityFailureBanner(failure) { onAction(ActivityAction.Retry) }

        ui.notice != null && (ui.notice == RvActivityNotice.Crash || ui.noticeStatus == status) ->
            noticeBanner(ui.notice, status, askMode, remedy(ui.notice.remedy, routes, onConnect, onAction, crash))

        readError != null -> RvNotice(RvNoticeKind.Error, stringResource(R.string.rv_failed_read_profile), stringResource(readError.readMessageRes()), stringResource(R.string.rv_retry), viewModel::load)

        else -> null
    }
    RvActivityScreen(
        state = if (ui.state.status == status.forControls) ui.state else ui.state.steady().copy(status = status.forControls),
        onAction = onAction,
        onConnect = onConnect,
        routes = page,
        nodes = ui.nodes,
        subscriptions = ui.subscriptions.takeIf { readError == null },
        pull = pull,
        banner = banner,
        captureBanner = (status as? Status.Failed)?.takeIf { it.trafficHeld }?.let { held ->
            noticeBanner(RvActivityNotice.StartFailed, held, askMode) { viewModel.retryHeld(held) }
        },
        noSubscription = if (ui.hasSubscriptions) null else routes.addSubscription,
        loading = ui.loading,
        rules = ui.rules,
        cards = ui.cards,
        pickMode = pickMode,
        switching = switchingTo != null,
        modeAsked = modeAsked,
    )
}

/** The notice's banner, its action [mend]; for a saved Global node that is gone [askMode], null while no mode can be picked. */
@Composable
private fun noticeBanner(notice: RvActivityNotice, status: Status, askMode: (() -> Unit)?, mend: () -> Unit): RvNotice? {
    val picks = notice == RvActivityNotice.StartFailed && startAction(status) == R.string.act_mode
    return rvActivityBanner(notice, status, actionEnabled = !picks || askMode != null, onAction = if (picks) askMode ?: {} else mend)
}

private fun pageRoutes(routes: ActivityRoutes, modeWritable: Boolean, test: () -> Unit) = RvActivityRoutes(
    traffic = routes.traffic,
    stats = routes.stats,
    search = routes.search,
    nodes = routes.nodes,
    node = routes.node,
    tab = routes.tab,
    mode = if (modeWritable) ({ routes.tab(RV_NAV_POLICY) }) else null,
    rule = routes.rule,
    rules = routes.rules,
    test = test,
    subscriptions = routes.subscriptions,
    subscription = routes.subscription,
    perApp = routes.perApp,
    trace = routes.trace,
    diagnostics = routes.diagnostics,
    report = routes.report,
    addSubscription = routes.addSubscription,
    pasteLinks = routes.pasteLinks,
    addNode = routes.addNode,
)

/** What a notice's action does by its [remedy]; 匯出報告 opens the report first and takes the offer down once the report holds it. */
private fun remedy(remedy: ActivityRemedy, routes: ActivityRoutes, onConnect: () -> Unit, onAction: (ActivityAction) -> Unit, crash: ActivityCrashOffer?): () -> Unit = when (remedy) {
    ActivityRemedy.AddSubscription -> routes.addSubscription
    ActivityRemedy.PerApp -> routes.perApp
    ActivityRemedy.CheckUpdate -> routes.checkUpdate
    ActivityRemedy.Reconnect -> onConnect
    ActivityRemedy.Retest -> ({ onAction(ActivityAction.TestLatency) })
    ActivityRemedy.ExportReport -> ({ routes.exportReport { crash?.dismiss() } })
    ActivityRemedy.NetworkSettings -> routes.networkSettings
    ActivityRemedy.VpnSettings -> routes.vpnSettings
    ActivityRemedy.NotifySettings -> routes.notifySettings
    ActivityRemedy.Background -> routes.background
}
