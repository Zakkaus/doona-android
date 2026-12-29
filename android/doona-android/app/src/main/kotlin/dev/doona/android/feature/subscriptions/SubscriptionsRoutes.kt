package dev.doona.android.feature.subscriptions

import android.content.ClipboardManager
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.R
import dev.doona.android.app.DoonaApplication
import dev.doona.android.app.localNetwork
import dev.doona.android.app.nativeApi
import dev.doona.android.designsystem.rv.LocalRvUnder
import dev.doona.android.designsystem.rv.LocalRvUpdating
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvHideFromRecents
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.feature.RvActionHaptic
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.nodes.copySensitive
import dev.doona.android.feature.nodes.shareReason
import dev.doona.android.feature.nodes.ui.LocalRvRowActions
import dev.doona.android.feature.nodes.ui.RvRowActions
import dev.doona.android.feature.opened
import dev.doona.android.feature.qr.QrScanResult
import dev.doona.android.feature.qr.hasCamera
import dev.doona.android.feature.qr.openAppSettings
import dev.doona.android.feature.qr.rememberQrScan
import dev.doona.android.feature.rvAnswerHaptic
import dev.doona.android.feature.rvAnswered
import dev.doona.android.feature.settings.RvIntervalScreen
import dev.doona.android.feature.settings.SECONDS_PER_HOUR
import dev.doona.android.feature.settings.SUBSCRIPTION_INTERVAL_HOURS
import dev.doona.android.feature.settings.changeBanner
import dev.doona.android.feature.settings.intervalHours
import kotlinx.coroutines.flow.Flow

/**
 * 訂閱: the subscriptions, which open their page ([onOpen], also the menu's 編輯) and lead to 新增訂閱 ([onAdd]); under
 * them the 設定檔內 card, whose nodes open their page ([onOpenNode]) and whose 新增節點 opens its sheet. After an add the
 * banner's 查看策略群組 runs [onViewGroups]. End dates count from [clock]. The subscriptions are honk's, read through the
 * app's [nativeApi] unless a caller (a test) gives its own [viewModel]; so are the 設定檔內 card's nodes, unless it gives
 * its own [nodes]. [openNodeSheet] opens 新增節點 on arrival, its field holding [nodeText]. Share links its 掃描 reads go
 * into the field; any other code closes the sheet and goes to [onScanned], as a link another app sent does.
 */
@Composable
internal fun SubscriptionsRoute(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    onOpenNode: (String) -> Unit = {},
    onViewGroups: () -> Unit = {},
    clock: () -> Long = System::currentTimeMillis,
    viewModel: SubscriptionsViewModel = localNetwork().let { net -> nativeApi().let { api -> viewModel(factory = viewModelFactory { initializer { SubscriptionsViewModel(api, clock, localNetwork = net) } }) } },
    nodes: AddNodeViewModel = run {
        val application = LocalContext.current.applicationContext as DoonaApplication
        val container = application.container
        val clipboard = application.getSystemService(ClipboardManager::class.java)
        viewModel(factory = viewModelFactory { initializer { AddNodeViewModel(container.nativeApi, AndroidClipboardLinks(clipboard), container.uiScope) } })
    },
    openNodeSheet: Boolean = false,
    nodeText: String = "",
    onSheetOpened: () -> Unit = {},
    onScanned: (IncomingImport) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val inline by nodes.uiState.collectAsStateWithLifecycle()
    if (openNodeSheet) {
        LaunchedEffect(nodes) {
            nodes.open(nodeText)
            onSheetOpened()
        }
    }
    // Read on start, as the page comes in: it resumes only once its push has ended.
    LifecycleStartEffect(viewModel, nodes) {
        viewModel.load()
        nodes.load()
        onStopOrDispose {}
    }
    // Android gives the clipboard only to the app in front.
    LifecycleResumeEffect(nodes) {
        nodes.refreshClipboard()
        onPauseOrDispose {}
    }
    val answered = rvAnswerHaptic()
    val actions = remember(viewModel, nodes, onBack, onOpen, onAdd, answered) {
        // Anything else asked of the page puts the last add's banner away.
        RvSubsActions(
            back = onBack,
            open = onOpen,
            add = onAdd,
            update = {
                nodes.dismissAdded()
                viewModel.update(it, answered)
            },
            updateAll = {
                nodes.dismissAdded()
                viewModel.updateAll(answered)
            },
            delete = {
                nodes.dismissAdded()
                viewModel.delete(it)
            },
            confirmDelete = viewModel::confirmDelete,
        )
    }
    val context = LocalContext.current
    val inlineActions = rememberInlineActions(nodes, onOpenNode, onViewGroups)
    val scan = rememberNodeScan(nodes, onScanned)
    // A delete, a node's deletion and an add confirmed on their sheets' yes; each is felt again only when it fails.
    RvRejectHaptic(state.page.deleteFailed)
    RvRejectHaptic(inline.deleteFailed)
    RvRejectHaptic(inline.copyFailed)
    RvRejectHaptic(inline.added?.failed)
    RvActionHaptic(inline.sheet) { before, now -> HapticFeedbackType.Reject.takeIf { before?.adding == true && now?.adding == false } }
    val haptic = LocalHapticFeedback.current
    val put: (String) -> Unit = { context.copySensitive(it, haptic) }
    val readError = state.readError ?: inline.readError
    val banner = readError?.let { changeBanner(stringResource(if (state.readError != null) R.string.rv_sub_failed_read else R.string.rv_failed_read_nodes), it, if (state.readError != null) viewModel::load else nodes::load) }
        ?: inline.deleteFailed?.let { rvNodeDeleteFailedBanner(it, { nodes.confirmDelete(it.id) }, onViewGroups) }
        ?: inline.copyFailed?.let { RvNotice(RvNoticeKind.Error, stringResource(R.string.rv_failed_copy_link), stringResource(shareReason(it)), stringResource(R.string.rv_retry), { nodes.retryCopy(put) }) }
        ?: inline.added?.let { rvAddedBanner(it, if (it.unconfirmed.isEmpty()) onViewGroups else nodes::confirmGroups) }
    val rowActions = remember(nodes, inline.canManage, context, haptic) {
        RvRowActions(deleteNode = nodes::delete.takeIf { inline.canManage }, copyLink = { id -> nodes.copyLink(id, put) })
    }
    CompositionLocalProvider(LocalRvUpdating provides state.updating, LocalRvRowActions provides rowActions) {
        RvSubsPage(state.page, actions, loading = readError == null && (state.loading || inline.loading), extra = { RvInlineCard(inline.nodes, inlineActions) }, extraKeepsPage = readError != null || inline.nodes.isNotEmpty(), extraShown = inline.nodes.isNotEmpty(), banner = banner, addNode = inlineActions.add, removable = true)
        RvAddNodeSheet(inline.sheet, inlineActions, inline.readError?.let { changeBanner(stringResource(R.string.rv_failed_read_nodes), it, nodes::load) }, inline.hopNodes, scan)
        RvNodeDeleteSheet(inline.nodes.firstOrNull { it.id == inline.deletingId }, inlineActions)
    }
}

/** What 新增節點's sheet and the 設定檔內 card ask of [nodes] and the page. */
@Composable
private fun rememberInlineActions(nodes: AddNodeViewModel, onOpenNode: (String) -> Unit, onViewGroups: () -> Unit): RvInlineActions {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val name = { resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }
        nodes.importFile(name) { resolver.openInputStream(uri) }
    }
    return remember(nodes, onOpenNode, onViewGroups, context, picker) {
        val openSettings = {
            nodes.dismissScanProblem()
            context.openAppSettings()
        }
        RvInlineActions({ nodes.open() }, nodes::close, nodes::edit, nodes::paste, nodes::add, onOpenNode, nodes::delete, nodes::confirmDelete, onViewGroups, nodes::pick, nodes::loadGroups, nodes::tab, nodes::nameChain, nodes::hop, openSettings, nodes::dismissScanProblem, nodes::refreshClipboard, { picker.opened(arrayOf("*/*")) })
    }
}

/**
 * 新增節點's 掃描, null without a camera: what it reads goes to [AddNodeViewModel.scanned], and a subscription it hands
 * back to [onScanned], which opens 新增訂閱.
 */
@Composable
private fun rememberNodeScan(nodes: AddNodeViewModel, onScanned: (IncomingImport) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val scan = rememberQrScan { result ->
        when (result) {
            is QrScanResult.Text -> nodes.scanned(result.text)?.let(onScanned)
            QrScanResult.Denied -> nodes.scanFailed(RvScanProblem.Denied)
            QrScanResult.CameraFailed -> nodes.scanFailed(RvScanProblem.Camera)
            QrScanResult.Cancelled -> Unit
        }
    }
    val canScan = remember(context) { context.hasCamera() }
    return scan.takeIf { canScan }
}

/**
 * 新增訂閱 over [imports], the app's import in flight; 完成 and back run [onBack]. The clipboard is asked whether it may
 * hold a link each time the page comes to the front. [prefill] fills the form once ([onPrefilled] takes it): a link
 * another app sent, or a QR code scanned here, which the app routes through [onScanned] (share links go to 新增節點). [lanAsking] is whether the local network prompt is up: an import
 * waiting on it leaves the form as it is under the prompt. The import adds to honk; the page counts the new
 * subscription's nodes through the app's [nativeApi] unless a caller (a test) gives its own [viewModel].
 */
@Composable
internal fun SubAddRoute(
    imports: SubscriptionImports,
    lanAsking: Flow<Boolean>,
    onBack: () -> Unit,
    prefill: IncomingImport? = null,
    onPrefilled: () -> Unit = {},
    onScanned: (IncomingImport) -> Unit = {},
    viewModel: SubAddViewModel = nativeApi().let { api ->
        val clipboard = LocalContext.current.applicationContext.getSystemService(ClipboardManager::class.java)
        viewModel(factory = viewModelFactory { initializer { SubAddViewModel(api, imports, AndroidClipboardLinks(clipboard), lanAsking) } })
    },
) {
    // The link can carry the subscription's token.
    if (!LocalRvUnder.current()) RvHideFromRecents()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (prefill != null) {
        LaunchedEffect(viewModel, prefill) {
            viewModel.prefill(prefill)
            onPrefilled()
        }
    }
    val context = LocalContext.current
    val scan = rememberQrScan { result ->
        when (result) {
            is QrScanResult.Text -> classifyIncoming(result.text)?.let(onScanned)
            QrScanResult.Denied -> viewModel.scanFailed(RvScanProblem.Denied)
            QrScanResult.CameraFailed -> viewModel.scanFailed(RvScanProblem.Camera)
            QrScanResult.Cancelled -> Unit
        }
    }
    val canScan = remember(context) { context.hasCamera() }
    val protocols by viewModel.protocols.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshClipboard()
        onPauseOrDispose {}
    }
    // The import is felt when it ends: a confirm when the subscription came in, a reject when it failed.
    RvActionHaptic(state.phase) { before, now -> rvAnswered(before is RvAddPhase.Importing && now !is RvAddPhase.Importing && now !is RvAddPhase.Editing, now is RvAddPhase.Failed) }
    RvSubAdd(
        state,
        viewModel::edit,
        viewModel::paste,
        viewModel::import,
        onBack,
        protocols,
        onScan = scan.takeIf { canScan },
        onOpenSettings = {
            viewModel.dismissScanProblem()
            context.openAppSettings()
        },
        onDismissScan = viewModel::dismissScanProblem,
        onDismissSharedFileError = viewModel::dismissSharedFileError,
        onRetryWithClashMeta = viewModel::retryWithClashMeta,
    )
    SubscriptionHttpWarning(state.confirmHttp, viewModel::confirmHttp, viewModel::dismissHttp)
}

/**
 * The plain-HTTP question, whose yes reads [confirm]; [unchecked] when the file could not be checked and only may contain
 * such a subscription.
 */
@Composable
internal fun SubscriptionHttpWarning(visible: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit, unchecked: Boolean = false, @StringRes confirm: Int = R.string.rv_add_http_confirm) {
    RvConfirmSheet(
        visible = visible,
        title = stringResource(if (unchecked) R.string.rv_add_http_unchecked_title else R.string.rv_add_http_title),
        body = stringResource(if (unchecked) R.string.rv_add_http_unchecked_body else R.string.rv_add_http_body),
        confirm = stringResource(confirm),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/**
 * Subscription [id]'s page; it leaves ([onBack]) once the subscription is gone, deleted here or elsewhere. 自動更新 opens
 * 更新間隔 through [onInterval] with the subscription's id as it is then.
 */
@Composable
internal fun SubDetailRoute(
    id: String,
    onBack: () -> Unit,
    onInterval: (String) -> Unit = {},
    viewModel: SubDetailViewModel = localNetwork().let { net -> nativeApi().let { api -> viewModel(factory = viewModelFactory { initializer { SubDetailViewModel(api, id, localNetwork = net) } }) } },
) {
    if (!LocalRvUnder.current()) RvHideFromRecents()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.gone) LaunchedEffect(Unit) { onBack() }
    val failure = state.readError?.let { changeBanner(stringResource(R.string.rv_sub_failed_read), it, viewModel::retryRead) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    val openInterval = {
        val shown = state.sub
        if (shown != null) {
            viewModel.intervalOpened()
            onInterval(shown.id)
        }
    }
    // 更新 is felt when honk took it; the sheets' saves and the delete confirmed on their yes. Any refusal rejects.
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val update = remember(viewModel, haptic) { { viewModel.update { haptic.performHapticFeedback(HapticFeedbackType.Confirm) } } }
    RvRejectHaptic(state.sheet.failed)
    RvRejectHaptic(state.sheet.renameFailed)
    RvSubDetail(
        state.sub,
        state.sheet,
        viewModel::change,
        onBack,
        update,
        viewModel::setUserAgent,
        openInterval.takeIf { state.entryEditable },
        viewModel::rename,
        viewModel::delete,
        failure,
        state.updating,
        state.cleared,
        onCopyLink = { viewModel.copyLink { context.copySensitive(it, haptic) } },
        route = state.route,
        routeGroups = state.routeGroups,
        onRoute = viewModel::setRoute.takeIf { state.entryEditable },
        interval = state.interval,
    )
}

/** 更新間隔 of subscription [id] (自動更新 on its page): a preset is saved at once, and the page shows what was saved. */
@Composable
internal fun SubIntervalRoute(
    id: String,
    onBack: () -> Unit,
    viewModel: SubDetailViewModel = localNetwork().let { net -> nativeApi().let { api -> viewModel(factory = viewModelFactory { initializer { SubDetailViewModel(api, id, localNetwork = net) } }) } },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.gone) LaunchedEffect(Unit) { onBack() }
    RvRejectHaptic(state.sheet.failed)
    val failed = state.sheet.failed as? RvSubDetailFailure.Interval
    val banner = failed?.let { rvIntervalFailedBanner(it.code) { viewModel.setInterval(it.seconds) } }
        ?: state.readError?.let { changeBanner(stringResource(R.string.rv_sub_failed_read), it, viewModel::retryRead) }
    RvIntervalScreen(
        state.interval?.let(::intervalHours),
        SUBSCRIPTION_INTERVAL_HOURS,
        { hours: Int -> viewModel.setInterval(hours * SECONDS_PER_HOUR) }.takeIf { state.entryEditable },
        onBack,
        banner,
    )
}
