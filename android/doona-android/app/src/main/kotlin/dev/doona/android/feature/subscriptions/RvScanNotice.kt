package dev.doona.android.feature.subscriptions

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind

/**
 * Why a scan gave nothing: the camera permission refused, a camera that would not open, or, from 新增節點, a code that is
 * neither a share link nor a subscription.
 */
internal enum class RvScanProblem { Denied, Camera, NotLink }

/** Why a scan gave nothing, a warning over the form: a refused permission leads to the app's settings. */
@Composable
internal fun scanNotice(problem: RvScanProblem, onOpenSettings: () -> Unit, onDismiss: () -> Unit): RvNotice = when (problem) {
    RvScanProblem.Denied -> RvNotice(RvNoticeKind.Warning, stringResource(R.string.rv_scan_denied_title), stringResource(R.string.rv_scan_denied_reason), stringResource(R.string.rv_lan_open_settings), onOpenSettings)
    RvScanProblem.Camera -> RvNotice(RvNoticeKind.Warning, stringResource(R.string.rv_scan_camera_failed), null, stringResource(R.string.ui_dismiss), onDismiss)
    RvScanProblem.NotLink -> RvNotice(RvNoticeKind.Warning, stringResource(R.string.rv_scan_not_link), null, stringResource(R.string.ui_dismiss), onDismiss)
}
