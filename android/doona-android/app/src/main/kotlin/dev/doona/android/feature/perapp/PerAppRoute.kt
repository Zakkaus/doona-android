package dev.doona.android.feature.perapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.engine.Engine
import dev.doona.android.engine.InstalledApps
import dev.doona.android.feature.RvActionHaptic
import dev.doona.android.feature.rvAnswered

/** Per-app routing settings. A rebuild retry stays on the capture that reported the failure. */
@Composable
fun PerAppRoute(
    engine: Engine,
    installedApps: InstalledApps,
    onAddSubscription: () -> Unit,
    onCheckUpdate: () -> Unit,
    onVpnSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val viewModel: PerAppViewModel = viewModel(factory = PerAppViewModel.factory(engine, installedApps))
    val system = remember(onAddSubscription, onCheckUpdate, onVpnSettings) {
        PerAppSystem(addSubscription = onAddSubscription, checkUpdate = onCheckUpdate, vpnSettings = onVpnSettings)
    }
    PerAppPage(viewModel, system, onBack)
}

/**
 * Where the page sends the user to mend a failed rebuild: 訂閱 ([addSubscription]) and the releases page ([checkUpdate]);
 * and the system's VPN settings ([vpnSettings]), where blocking connections without VPN is turned off.
 */
internal class PerAppSystem(val addSubscription: () -> Unit, val checkUpdate: () -> Unit, val vpnSettings: () -> Unit)

/** The page on [viewModel]'s state, collected while the page is started; the goldens drive their own ViewModel through it. */
@Composable
internal fun PerAppPage(viewModel: PerAppViewModel, system: PerAppSystem, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // The first start reads the device's apps; each later one reads them again, since an app may have come or gone.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onAction(PerAppAction.Resume) }
    // 儲存 is felt when the engine answers: a reject when the write failed or the tunnel could not be rebuilt on it.
    RvActionHaptic(state.save) { before, now -> rvAnswered(before == RvSave.Saving && now != RvSave.Saving, now == RvSave.Failed || state.rebuildFailed) }
    val failure = state.retryFailure
    val actions = remember(viewModel, failure, system) {
        RvPerAppActions(
            policy = { viewModel.onAction(PerAppAction.SetPolicy(it)) },
            toggle = { pkg, on -> viewModel.onAction(PerAppAction.Toggle(pkg, on)) },
            query = { viewModel.onAction(PerAppAction.SetQuery(it)) },
            save = { viewModel.onAction(PerAppAction.Save) },
            reconnect = { failure?.let { viewModel.onAction(PerAppAction.Retry(it)) } },
            addSubscription = {
                viewModel.onAction(PerAppAction.AddSubscription)
                system.addSubscription()
            },
            editList = { viewModel.onAction(PerAppAction.EditList) },
            reload = { viewModel.onAction(PerAppAction.Reload) },
            checkUpdate = {
                viewModel.onAction(PerAppAction.CheckUpdate)
                system.checkUpdate()
            },
            checkAll = { viewModel.onAction(PerAppAction.CheckAll(it)) },
            invert = { viewModel.onAction(PerAppAction.Invert(it)) },
            vpnSettings = system.vpnSettings,
        )
    }
    RvPerAppScreen(state, actions, onBack)
}
