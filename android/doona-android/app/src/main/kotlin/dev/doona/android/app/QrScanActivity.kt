package dev.doona.android.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.doona.android.R
import dev.doona.android.data.settings.AppSettings
import dev.doona.android.data.settings.LanguageSettings
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvBackDisc
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChrome
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.feature.qr.QrAnalyzer
import dev.doona.android.vpn.VpnLog
import kotlinx.coroutines.awaitCancellation
import java.util.concurrent.Executors

/**
 * 掃描 QR 碼: the back camera over the whole screen, the back disc, and under them a row that says what to do. The first
 * QR code read ends it with its text ([EXTRA_TEXT]); back ends it with none, so the sheet that opened it is as it was;
 * a camera that cannot be opened ends it with [RESULT_CAMERA_FAILED]. Not exported: only this app opens it, after the
 * camera permission is given ([rememberQrScan]).
 */
class QrScanActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // As MainActivity: below Android 13 the app's language is applied here.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val tags = LanguageSettings.languageTags(base)
            if (tags.isNotEmpty()) applyOverrideConfiguration(Configuration().apply { setLocales(LocaleList.forLanguageTags(tags)) })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val settings = AppSettings.get(this)
        setContent {
            AppTheme(settings) { QrScanScreen(::deliver, ::failed, ::finish) }
        }
    }

    private fun deliver(text: String) {
        if (isFinishing) return
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
        finish()
    }

    private fun failed() {
        if (isFinishing) return
        setResult(RESULT_CAMERA_FAILED)
        finish()
    }

    companion object {
        const val EXTRA_TEXT = "dev.doona.android.extra.QR_TEXT"
        const val RESULT_CAMERA_FAILED = Activity.RESULT_FIRST_USER
    }
}

/**
 * The scanner's screen: the camera bound to this screen's lifecycle, its frames read by [QrAnalyzer]; [onCode] gets the
 * first code, [onFailed] runs when the camera cannot be had or closes on an error.
 */
@Composable
private fun QrScanScreen(onCode: (String) -> Unit, onFailed: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val code by rememberUpdatedState(onCode)
    val failed by rememberUpdatedState(onFailed)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(lifecycle) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (e: IllegalStateException) {
            VpnLog.warn("qr: camera not available (${e.javaClass.simpleName})")
            return@LaunchedEffect failed()
        }
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val main = ContextCompat.getMainExecutor(context)
        val frames = Executors.newSingleThreadExecutor()
        analysis.setAnalyzer(frames, QrAnalyzer { text -> main.execute { code(text) } })
        try {
            val camera = provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            // A camera another app holds, or one that fails, closes with an error and opens no more.
            camera.cameraInfo.cameraState.observe(lifecycle) { state ->
                if (state.type == CameraState.Type.CLOSED && state.error != null) failed()
            }
            awaitCancellation()
        } catch (e: IllegalArgumentException) {
            // No back camera.
            VpnLog.warn("qr: camera not bound (${e.javaClass.simpleName})")
            failed()
        } catch (e: IllegalStateException) {
            VpnLog.warn("qr: camera not bound (${e.javaClass.simpleName})")
            failed()
        } finally {
            provider.unbind(preview, analysis)
            frames.shutdown()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        request?.let { CameraXViewfinder(it, Modifier.fillMaxSize()) }
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Rv.colors.page))
        RvBackDisc(onBack, Modifier.statusBarsPadding().padding(top = RvChrome.barTop - RvChrome.touchPad))
        RvCard(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(RvSpace.gutter)) {
            RvRow({ RvIconDisc(R.drawable.rv_sym_qr_code_scanner) }, stringResource(R.string.rv_qr_scan_hint), null)
        }
    }
}
