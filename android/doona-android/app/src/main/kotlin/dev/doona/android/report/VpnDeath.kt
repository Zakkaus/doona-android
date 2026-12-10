package dev.doona.android.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.annotation.StringRes
import dev.doona.android.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Why Android ended the process a session died with, as the next process reads it: the words of its drop. */
internal enum class ExitCause(@StringRes val text: Int) {
    ForceStopped(R.string.vpn_drop_force_stopped),
    UserRequested(R.string.vpn_drop_killed),
    Killed(R.string.vpn_drop_killed),
    LowMemory(R.string.vpn_drop_low_memory),
    Crashed(R.string.vpn_drop_crashed),
    Anr(R.string.vpn_drop_crashed),

    /** Android recorded no exit for it, or one doona has no words for. */
    Unknown(R.string.vpn_failure_core_stopped),
    ;

    val eventText = "session: ended with its process (cause=$name)"

    companion object {
        fun of(reason: Int?, description: String? = null): ExitCause = when (reason) {
            // Android shares this reason between force stop, the app-stop control and removal from Recents.
            // AOSP includes the subreason in the public description. Never export that description.
            ApplicationExitInfo.REASON_USER_REQUESTED -> if (description?.startsWith("[FORCE STOP]") == true) ForceStopped else UserRequested

            ApplicationExitInfo.REASON_SIGNALED -> Killed

            ApplicationExitInfo.REASON_LOW_MEMORY -> LowMemory

            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> Crashed

            ApplicationExitInfo.REASON_ANR -> Anr

            else -> Unknown
        }
    }
}

/** A session its process died in: when the tunnel went down with it ([atEpochMs]) and why. */
internal data class VpnDeath(val atEpochMs: Long, val cause: ExitCause)

/** The death the VPN notices found when this process started, for 事件 and 活動's notice. */
internal object VpnDeaths {
    val last = MutableStateFlow<VpnDeath?>(null)

    /** Whether the system ended it, which 背景執行's settings can prevent; not the user, doona's own crash or a cause unknown. */
    val bySystem: Flow<Boolean> = last.map { it?.cause == ExitCause.Killed || it?.cause == ExitCause.LowMemory }
}

/**
 * The death of the session that process [pid] held: the exit Android recorded for it; otherwise all that is known is
 * that it ended before [now]. The process is matched by its id, as the phone's clock may have moved. 0, for a mark an
 * older version left, takes any process. Blocking: it asks the system.
 */
internal fun vpnDeath(context: Context, pid: Int, now: Long = System.currentTimeMillis()): VpnDeath {
    val exit = context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(context.packageName, pid, 0)
        .maxByOrNull { it.timestamp }
    val reason = exit?.reason
    val description = exit?.takeIf { reason == ApplicationExitInfo.REASON_USER_REQUESTED }?.description
    return VpnDeath(exit?.timestamp ?: now, ExitCause.of(reason, description))
}
