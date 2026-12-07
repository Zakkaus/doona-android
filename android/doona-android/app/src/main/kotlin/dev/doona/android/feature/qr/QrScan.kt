package dev.doona.android.feature.qr

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.doona.android.app.QrScanActivity

/** How 掃描 QR 碼 ended: a code's [Text], back without one, the camera permission refused, or a camera that would not open. */
internal sealed interface QrScanResult {
    data class Text(val text: String) : QrScanResult

    data object Cancelled : QrScanResult

    data object Denied : QrScanResult

    data object CameraFailed : QrScanResult
}

/** Opens [QrScanActivity] and reads how it ended. */
internal class ScanQrCode : ActivityResultContract<Unit, QrScanResult>() {
    override fun createIntent(context: Context, input: Unit): Intent = Intent(context, QrScanActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): QrScanResult = when (resultCode) {
        Activity.RESULT_OK -> intent?.getStringExtra(QrScanActivity.EXTRA_TEXT)?.let(QrScanResult::Text) ?: QrScanResult.Cancelled
        QrScanActivity.RESULT_CAMERA_FAILED -> QrScanResult.CameraFailed
        else -> QrScanResult.Cancelled
    }
}

/** Whether the device has a camera at all; without one no 掃描 QR 碼 row is offered. */
internal fun Context.hasCamera(): Boolean = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

/**
 * 掃描 QR 碼 for a sheet's row: asks for the camera permission the first time it is tapped, then opens the scanner;
 * [onResult] gets how it ended. Any sheet can take it: 新增訂閱 now, 新增節點 with its redesign.
 */
@Composable
internal fun rememberQrScan(onResult: (QrScanResult) -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val scan = rememberLauncherForActivityResult(ScanQrCode()) { result(it) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scan.launch(Unit) else result(QrScanResult.Denied)
    }
    return remember(context, scan, permission) {
        {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                scan.launch(Unit)
            } else {
                permission.launch(Manifest.permission.CAMERA)
            }
        }
    }
}

/** The app's page in the system settings, where a refused camera permission can still be allowed; nothing where a device has none. */
internal fun Context.openAppSettings() {
    try {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // No settings app: the banner stays, and the user can allow the camera from the system settings themselves.
    }
}
