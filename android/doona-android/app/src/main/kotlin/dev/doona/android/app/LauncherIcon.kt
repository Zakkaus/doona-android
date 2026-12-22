package dev.doona.android.app

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.doona.android.feature.model.RvDisguise

/**
 * 偽裝圖示: the manifest gives [MainActivity] one launcher `<activity-alias>` for each [RvDisguise], of which one is
 * enabled. PackageManager's state is the only record of the choice.
 */
internal object LauncherIcon {
    /** Opens a new [MainActivity] on 偽裝圖示. Another app may send it too: it names no page and changes nothing. */
    const val EXTRA_REOPEN = "dev.doona.android.extra.REOPEN_DISGUISE"

    fun current(context: Context): RvDisguise = RvDisguise.entries.firstOrNull { it != RvDisguise.Doona && enabled(context, it) } ?: RvDisguise.Doona

    /**
     * Turns [disguise]'s entry on, then the others off. In between the app moves to a new task, started through the new
     * entry on 偽裝圖示 ([EXTRA_REOPEN]): Android removes a task first started through an entry that is turned off
     * (RecentTasks.cleanupDisabledPackageTasksLocked), and a task keeps its first intent, even when it is cleared. The
     * old task goes first, since MainActivity is singleTop: on top, it would take the start as a new intent.
     */
    fun set(context: Context, disguise: RvDisguise) {
        val packages = context.packageManager
        packages.setComponentEnabledSetting(entry(context, disguise), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        val reopen = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(entry(context, disguise)).putExtra(EXTRA_REOPEN, true)
        context.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
        context.startActivity(reopen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        RvDisguise.entries.filter { it != disguise && enabled(context, it) }.forEach {
            packages.setComponentEnabledSetting(entry(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }

    /** The alias's class name, which has no build type's suffix. */
    internal fun entry(context: Context, disguise: RvDisguise) = ComponentName(context, "dev.doona.android.app.Launcher${disguise.name}")

    /** As the manifest has it until the first change: doona's entry alone. */
    private fun enabled(context: Context, disguise: RvDisguise): Boolean = when (context.packageManager.getComponentEnabledSetting(entry(context, disguise))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> disguise == RvDisguise.Doona
        else -> false
    }
}
