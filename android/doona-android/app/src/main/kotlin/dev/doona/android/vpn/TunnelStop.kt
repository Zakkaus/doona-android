package dev.doona.android.vpn

import dev.doona.android.engine.ErrorCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal suspend inline fun HonkCore.stopTunnelWithWatchdog(
    scope: CoroutineScope,
    deadlineMs: Long,
    crossinline killProcess: () -> Unit,
    afterStop: suspend () -> Unit,
) {
    // A native call cannot be cancelled: if stop hangs, only ending the process frees the tun.
    val watchdog = scope.launch {
        delay(deadlineMs)
        VpnLog.action("stop", "deadline", "failed", ErrorCode.Internal.name, deadlineMs)
        killProcess()
    }
    val state = try {
        stopTunnel().also { afterStop() }
    } catch (e: Exception) {
        null
    } catch (e: LinkageError) {
        null
    } finally {
        watchdog.cancel()
    }
    // A failed cleanup or unexpected state leaves teardown unconfirmed.
    if (state != HonkState.STANDBY) {
        VpnLog.action("stop", "complete", "failed", ErrorCode.Internal.name)
        // honk may still hold the duplicate fd: nothing may report the tunnel stopped until the process is gone.
        killProcess()
        awaitCancellation()
    }
}
