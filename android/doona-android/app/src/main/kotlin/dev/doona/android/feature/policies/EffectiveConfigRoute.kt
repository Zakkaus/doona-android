package dev.doona.android.feature.policies

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.app.nativeApi
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.engine.Engine
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.model.RvPolicyState
import dev.doona.android.feature.nodes.copySensitive
import dev.doona.android.feature.readMessageRes
import dev.doona.android.feature.settings.changeBanner

/**
 * 檢視生效設定 (from 全部規則): builds the ViewModel and draws the page from its state while the screen is started. 複製
 * puts honk's exported configuration on the clipboard, marked sensitive, and 匯出 writes it to the file the system's
 * picker gives, once the configuration has been read; [onRules] opens 全部規則, [onTrace] 路由測試. A read, copy or export
 * that failed shows its banner with 重試.
 */
@Composable
internal fun EffectiveConfigRoute(engine: Engine, onBack: () -> Unit, onRules: () -> Unit, onTrace: () -> Unit) {
    val viewModel: EffectiveConfigViewModel = viewModel(factory = EffectiveConfigViewModel.factory(engine, nativeApi()))
    EffectiveConfigRoute(viewModel, onBack, onRules, onTrace)
}

/** 生效設定 on a given [viewModel], for a caller (a test) that makes its own. */
@Composable
internal fun EffectiveConfigRoute(viewModel: EffectiveConfigViewModel, onBack: () -> Unit, onRules: () -> Unit, onTrace: () -> Unit = {}) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val exported by viewModel.exported.collectAsStateWithLifecycle()
    val export by viewModel.exportState.collectAsStateWithLifecycle()
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var copying by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        viewModel.exportHandled(uri?.let { { context.contentResolver.openOutputStream(it, "wt") } })
        pickerOpen = false
    }
    LaunchedEffect(exported) {
        if (exported != null && !pickerOpen) {
            pickerOpen = true
            picker.launch(EXPORT_NAME)
        }
    }
    val copy = {
        copying = true
        viewModel.copy { context.copySensitive(it, haptic) }
    }
    val save = {
        copying = false
        viewModel.export()
    }
    RvRejectHaptic(export.failure)
    val banner = ui.failure?.let {
        RvNotice(RvNoticeKind.Error, stringResource(R.string.rv_effective_failed), stringResource(it.readMessageRes()), stringResource(R.string.rv_retry), viewModel::retry)
    } ?: export.failure?.let {
        changeBanner(stringResource(if (copying) R.string.rv_effective_copy_failed else R.string.rv_config_export_failed), it, if (copying) copy else save)
    } ?: RvNotice(RvNoticeKind.Info, stringResource(R.string.rv_config_export_done), null, stringResource(R.string.rv_done), viewModel::exportSeen).takeIf { export.saved }
    val read = ui.config != null
    RvEffectiveConfigPage(
        RvPolicyState(mode = ui.mode),
        onBack,
        onRules,
        onCopy = copy.takeIf { read },
        onExport = save.takeIf { read },
        banner = banner,
        config = ui.config,
        perApp = ui.perApp,
        onTrace = onTrace,
    )
}

/** The name honk gives its export, offered by the picker. */
private const val EXPORT_NAME = "honk.dae"
