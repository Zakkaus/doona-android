package dev.doona.android.designsystem.rv

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import java.util.WeakHashMap

/**
 * Leaves the activity's picture in Android's recents blank while this is composed, for a page or a sheet that may show
 * a password. Several may hold it at once (a page and the one coming in over it): the picture is back once the last
 * has left. Below API 33 a page has only FLAG_SECURE on the activity's window, which also blocks the user's own
 * screenshots of that page. A page kept out of sight ([LocalRvUnder]) stays composed, so it must not call this there.
 */
@Composable
internal fun RvHideFromRecents() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        holdRecents(activity, 1)
        onDispose { holdRecents(activity, -1) }
    }
}

/** How many [RvHideFromRecents] each activity has; used on the main thread only. */
private val holders = WeakHashMap<Activity, Int>()

private fun holdRecents(activity: Activity, change: Int) {
    val before = holders[activity] ?: 0
    val now = before + change
    holders[activity] = now
    val hidden = now > 0
    if (hidden == before > 0) return
    when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> activity.setRecentsScreenshotEnabled(!hidden)
        hidden -> activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else -> activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
