package dev.doona.android.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.annotation.StringRes
import dev.doona.android.R
import kotlinx.coroutines.flow.MutableStateFlow

/** Why Android ended the process a session died with, as the next process reads it: the words of its drop. */
internal enum class ExitCause(@StringRes val text: Int) {
    ForceStopped(R.string.vpn_drop_force_stopped),
    Killed(R.string.vpn_drop_killed),
    LowMemory(R.string.vpn_drop_low_memory),
    Crashed(R.string.vpn_drop_crashed),

    /** Android recorded no exit for it, or one doona has no words for. */
    Unknown(R.string.vpn_failure_core_stopped),
    ;

    companion object {
        fun of(reason: Int?): ExitCause = when (reason) {
            ApplicationExitInfo.REASON_USER_REQUESTED -> ForceStopped
            ApplicationExitInfo.REASON_SIGNALED -> Killed
            ApplicationExitInfo.REASON_LOW_MEMORY -> LowMemory
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR -> Crashed
            else -> Unknown
        }
    }
}

/** A session its process died in: when the tunnel went down with it ([atEpochMs]) and why. */
internal data class VpnDeath(val atEpochMs: Long, val cause: ExitCause)

/** The death the VPN notices found when this process started, for 事件. */
internal object VpnDeaths {
    val last = MutableStateFlow<VpnDeath?>(null)
}

/**
 * The death of the session marked at [opened]: the last exit Android recorded for this app's process, if it came after
 * that; otherwise all that is known is that it ended before [now]. Blocking: it asks the system.
 */
internal fun vpnDeath(context: Context, opened: Long, now: Long = System.currentTimeMillis()): VpnDeath {
    val process = context.applicationInfo.processName
    val exit = context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(context.packageName, 0, 0)
        .filter { it.processName == process }
        .maxByOrNull { it.timestamp }
        ?.takeIf { it.timestamp >= opened }
    return VpnDeath(exit?.timestamp ?: now, ExitCause.of(exit?.reason))
}
