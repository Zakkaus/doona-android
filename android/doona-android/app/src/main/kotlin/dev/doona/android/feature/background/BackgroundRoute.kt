package dev.doona.android.feature.background

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 背景執行 over [system]. The battery state is read off the main thread, once the page is first up and again on each
 * return to the app, since the user changes it in the system's own screen; until the first read ends the row has no chip.
 */
@Composable
internal fun BackgroundRoute(system: BackgroundSystem, onBack: () -> Unit, io: CoroutineDispatcher = Dispatchers.IO) {
    var state by remember { mutableStateOf(BackgroundState()) }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch { state = BackgroundState(withContext(io) { system.batteryUnrestricted() }) }
    }
    val routes = remember(system) { BackgroundRoutes(system::requestBatteryExemption, system::openMakerSettings, system::openVpnSettings) }
    RvBackgroundScreen(state, system.oem, routes, onBack)
}
