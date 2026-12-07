package dev.doona.android.feature.subscriptions

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind

/** Why 掃描 QR 碼 could not scan: the camera permission refused, or a camera that would not open. */
internal enum class RvScanProblem { Denied, Camera }

/** Why 掃描 QR 碼 could not scan, a warning over the form: a refused permission leads to the app's settings. */
@Composable
internal fun scanNotice(problem: RvScanProblem, onOpenSettings: () -> Unit, onDismiss: () -> Unit): RvNotice = when (problem) {
    RvScanProblem.Denied -> RvNotice(RvNoticeKind.Warning, stringResource(R.string.rv_scan_denied_title), stringResource(R.string.rv_scan_denied_reason), stringResource(R.string.rv_lan_open_settings), onOpenSettings)
    RvScanProblem.Camera -> RvNotice(RvNoticeKind.Warning, stringResource(R.string.rv_scan_camera_failed), null, stringResource(R.string.rv_done), onDismiss)
}
