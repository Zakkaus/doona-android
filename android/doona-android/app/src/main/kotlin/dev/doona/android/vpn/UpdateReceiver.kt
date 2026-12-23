package dev.doona.android.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import dev.doona.android.app.DoonaApplication
import dev.doona.android.report.ExitCause
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Brings back the session an update of doona ended. Android stops the process to install the update and, unlike after
 * another process death, does not restart a START_STICKY service.
 */
internal class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as DoonaApplication
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                if (shouldRestart(app)) DoonaVpnService.restart(app)
            } catch (e: IllegalStateException) {
                VpnLog.warn("update: service not started (${e.javaClass.simpleName})")
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun shouldRestart(app: DoonaApplication): Boolean {
        val death = VpnNotifications.previousDeath() ?: return false
        // Android 14 gave an update an exit reason of its own; there these two are a stop from outside doona.
        val stopped = death.cause == ExitCause.UserRequested || death.cause == ExitCause.ForceStopped
        if (stopped && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        // Generation 0: this process has had no session, neither always-on's nor one the user has stopped since.
        if ((app.container.engine as ServiceEngine).controller.session.value.generation != 0L) return false
        // Before prepare, which disconnects another app's VPN once doona has been allowed before.
        if (app.getSystemService(ConnectivityManager::class.java).otherVpnUp()) return false
        return VpnService.prepare(app) == null
    }
}
