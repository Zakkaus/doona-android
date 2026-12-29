package dev.doona.android.feature.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalRvUnder
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.rereads
import dev.doona.android.feature.settings.LogLevels
import dev.doona.android.feature.settings.changeBanner
import dev.doona.android.honk.NativeSettings

/** 記錄設定 over [honk]'s recorders, with the level of [levels]; [onLogLevel] opens 日誌等級. */
@Composable
internal fun RecordingRoute(honk: NativeSettings, levels: LogLevels, onBack: () -> Unit, onLogLevel: () -> Unit) {
    val model: RecordingViewModel = viewModel(factory = RecordingViewModel.factory(honk))
    // honk forgets these settings on a reload or a restart, and stops an automatic recorder by itself, so the page reads
    // them on each return and again while it is in front.
    if (!LocalRvUnder.current()) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.watch() }
        }
    }
    val state by model.uiState.collectAsStateWithLifecycle()
    val level by levels.level.collectAsStateWithLifecycle()
    val title = stringResource(R.string.rv_diag_recording_settings)
    RvRejectHaptic(state.writeFailure)
    RvSkeletonFade(!state.answered, { RvDiagPage(title, onBack) {} }) {
        RvFadeThrough(state.failure.takeIf { state.value == null }, "recording read") { failure ->
            if (failure != null) {
                val notice = failureNotice(R.string.rv_diag_read_failed, failure, model::load)
                RvDiagPage(title, onBack) { RvGutter(banner = notice) {} }
                return@RvFadeThrough
            }
            val recording = state.value ?: return@RvFadeThrough
            val banner = state.writeFailure?.let { (write, code) -> changeBanner(stringResource(R.string.rv_save_failed), code) { if (code.rereads) model.reread() else model.write(write) } }
                ?: state.failure?.let { failureNotice(R.string.rv_diag_read_failed, it, model::load) }
            RvRecordingScreen(recording, level, onBack, model::write, onLogLevel, banner, state.writing)
        }
    }
}
