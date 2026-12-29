package dev.doona.android.feature.activity

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import dev.doona.android.engine.TunnelExitCode
import dev.doona.android.engine.vpnTrafficPaused
import dev.doona.android.feature.messageRes

/** What the 延遲 tile says when it cannot test: no node to test, else no connection to test through; null where it can. */
@StringRes
internal fun latencyHint(state: RvActivityState): Int? = when {
    state.noNodes -> R.string.rv_test_add_node_first
    state.status !is Status.Running -> R.string.rv_test_connect_first
    else -> null
}

/**
 * The notice's banner, with one action ([onAction]): 重新測試, 重新連線, 網路設定 or 匯出報告; none with no subscription,
 * where 活動 shows the empty state instead. A failed start is titled 連線失敗, the reason the notification's
 * (`vpn_failure_*`), and its action what can mend it: 重試, 調整清單, 檢查更新 or 新增訂閱; 出站模式 for a
 * saved Global node that is gone, off while no mode can be picked ([actionEnabled]). A refusal's action is the way
 * back: 開啟 VPN 設定, where another app's always-on VPN is turned off (the page's own connect button asks for the
 * consent again), and 開啟設定, the app's notification settings. A VPN the
 * system stopped leads to 背景執行. Its kind picks
 * its glyph: the core stopping, every node failing and a failed start are errors; another app's VPN, no network, a
 * network that waits for a sign-in, a VPN the system stopped and a refused VPN consent, outside doona, warnings; the crash's log and a refused notification permission, nothing broken
 * now, info.
 */
@Composable
internal fun rvActivityBanner(notice: RvActivityNotice, status: Status = Status.Stopped, actionEnabled: Boolean = true, onAction: () -> Unit): RvNotice? {
    val (kind, title, reason, action) = when (notice) {
        RvActivityNotice.NoSubscription -> return null
        RvActivityNotice.NoNode -> Words(RvNoticeKind.Error, R.string.rv_latency_all_failed, R.string.rv_no_node_reason, R.string.rv_retest)
        RvActivityNotice.VpnTaken -> Words(RvNoticeKind.Warning, R.string.rv_vpn_taken, R.string.rv_vpn_taken_reason, R.string.rv_reconnect)
        RvActivityNotice.SignIn -> Words(RvNoticeKind.Warning, R.string.rv_sign_in, R.string.rv_sign_in_reason, R.string.rv_network_settings)
        RvActivityNotice.Offline -> Words(RvNoticeKind.Warning, R.string.rv_offline, offlineReason(status), R.string.rv_network_settings)
        RvActivityNotice.CoreStopped -> Words(RvNoticeKind.Error, R.string.rv_core_stopped, R.string.rv_core_stopped_reason, R.string.rv_reconnect)
        RvActivityNotice.Crash -> Words(RvNoticeKind.Info, R.string.rv_crash, R.string.rv_crash_reason, R.string.rv_crash_export)
        RvActivityNotice.StartFailed -> started(startReason(status), startAction(status))
        RvActivityNotice.StartNoApps -> started(R.string.vpn_failure_no_allowed_apps, R.string.rv_edit_app_list)
        RvActivityNotice.StartIncompatible -> started(R.string.vpn_failure_incompatible_core, R.string.rv_settings_check_update)
        RvActivityNotice.StartNoNodes -> started(R.string.first_no_nodes, R.string.rv_add_subscription)
        RvActivityNotice.ConsentDenied -> Words(RvNoticeKind.Warning, R.string.rv_vpn_denied, R.string.rv_vpn_denied_reason, R.string.rv_vpn_settings)
        RvActivityNotice.NotifyDenied -> Words(RvNoticeKind.Info, R.string.rv_notify_denied, R.string.rv_notify_denied_reason, R.string.rv_lan_open_settings)
        RvActivityNotice.SystemStopped -> Words(RvNoticeKind.Warning, R.string.rv_bg_stopped, null, R.string.rv_bg_prompt_open)
    }
    val whole = wholeReason(status, exitCause(notice, status), reason)
    val detail = whole ?: reason?.let { stringResource(it) }
    return RvNotice(kind, stringResource(title), detail, stringResource(action), onAction, reasonMaxLines = Int.MAX_VALUE.takeIf { whole != null }, actionEnabled = actionEnabled)
}

/** Connecting again keeps the saved Global node, so one that is gone takes a new mode. */
@StringRes
internal fun startAction(status: Status): Int =
    if ((status as? Status.Failed)?.reason == FailureReason.SavedNodeGone) R.string.act_mode else R.string.rv_retry

/** The reason never to cut: the [cause], and while another start is coming on its own, the [cause] or [reason] saying so too. */
@Composable
private fun wholeReason(status: Status, cause: String?, @StringRes reason: Int?): String? {
    if (status !is Status.Failed || !status.retryPending) return cause
    val said = cause ?: stringResource(reason ?: return null)
    return stringResource(R.string.rv_sentences, said, stringResource(R.string.rv_retrying_auto))
}

/** What broke the running VPN, when honk named it, or the saved node that is gone, before the pause of the VPN's traffic. */
@Composable
private fun exitCause(notice: RvActivityNotice, status: Status): String? {
    if (notice != RvActivityNotice.StartFailed || status !is Status.Failed) return null
    val gone = R.string.vpn_failure_saved_node_gone.takeIf { status.reason == FailureReason.SavedNodeGone }
    val cause = gone ?: status.tunnelExit?.code?.let(::exitReason) ?: return null
    if (!status.vpnTrafficPaused) return stringResource(cause)
    return stringResource(R.string.rv_sentences, stringResource(cause), stringResource(R.string.vpn_failure_traffic_held))
}

@StringRes
private fun exitReason(code: TunnelExitCode): Int? = when (code) {
    TunnelExitCode.ReadError -> R.string.vpn_failure_tunnel_read
    TunnelExitCode.WriteError -> R.string.vpn_failure_tunnel_write
    TunnelExitCode.WorkerError -> R.string.vpn_failure_internal
    TunnelExitCode.WorkerPanic -> R.string.vpn_failure_worker_panic
    TunnelExitCode.Eof, TunnelExitCode.EndpointClosed, TunnelExitCode.OwnerDropped -> null
}

/** A tunnel that is up or coming up stays so with no network, and carries traffic again once the network returns. */
@StringRes
private fun offlineReason(status: Status): Int =
    if (status is Status.Running || status == Status.Starting) R.string.rv_offline_reason_connected else R.string.rv_offline_reason

@StringRes
private fun startReason(status: Status): Int =
    if (status.vpnTrafficPaused) R.string.vpn_failure_traffic_held else R.string.vpn_failure_start_failed

/** A failed start: 連線失敗 over the [reason] and the one [action] that can mend it. */
private fun started(@StringRes reason: Int, @StringRes action: Int) = Words(RvNoticeKind.Error, R.string.vpn_status_failed, reason, action)

private data class Words(val kind: RvNoticeKind, @StringRes val title: Int, @StringRes val reason: Int?, @StringRes val action: Int)

/**
 * The banner a failed action leaves on 活動 (plan 8): what failed, titled as the shared action-failed banner's words are
 * (pv-d M8), over the engine's own reason, and 重試 ([onRetry]).
 */
@Composable
internal fun rvActivityFailureBanner(failure: RvActivityFailure, onRetry: () -> Unit): RvNotice {
    val title = when (failure.attempt) {
        RvActivityAttempt.SwitchMode -> R.string.rv_failed_switch_mode
        RvActivityAttempt.TestLatency -> R.string.rv_failed_test_latency
    }
    return RvNotice(RvNoticeKind.Error, stringResource(title), stringResource(failure.code.messageRes()), stringResource(R.string.rv_retry), onRetry)
}

/** What the 延遲 tile says in [hint]'s place: one line, and 完成 puts it away. */
@Composable
internal fun rvLatencyHintBanner(@StringRes hint: Int, onDone: () -> Unit) =
    RvNotice(RvNoticeKind.Info, stringResource(hint), null, stringResource(R.string.rv_done), onDone)
