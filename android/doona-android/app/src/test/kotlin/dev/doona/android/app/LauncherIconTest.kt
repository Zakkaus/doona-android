package dev.doona.android.app

import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.doona.android.R
import dev.doona.android.feature.model.RvDisguise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAppTask

/** The launcher entries of the manifest, and the switch between them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = FakeEngineApplication::class)
class LauncherIconTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the manifest enables doona's launcher entry alone, and only it has the shortcuts`() {
        assertEquals(listOf(entry(RvDisguise.Doona)), launcherEntries())
        for (disguise in RvDisguise.entries) {
            val flags = PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS
            val info = app.packageManager.getActivityInfo(LauncherIcon.entry(app, disguise), flags)
            assertEquals(MainActivity::class.java.name, info.targetActivity)
            assertEquals(disguise.icon, info.iconResource)
            assertEquals(disguise.label, info.labelRes)
            val shortcuts = if (disguise == RvDisguise.Doona) R.xml.doona_shortcuts else 0
            assertEquals("$disguise", shortcuts, info.metaData?.getInt("android.app.shortcuts") ?: 0)
        }
    }

    @Test
    fun `a choice is the one entry enabled and is read back`() {
        for (disguise in listOf(RvDisguise.Calculator, RvDisguise.Flashlight, RvDisguise.Doona)) {
            LauncherIcon.set(app, disguise)
            assertEquals(listOf(entry(disguise)), launcherEntries())
            assertEquals(disguise, LauncherIcon.current(app))
        }
    }

    /** Between the two steps both are on, and the app moves to a new task under the new one, so Android has none to remove. */
    @Test
    fun `the new entry is on and has a new task on the disguise page before the old one goes off`() {
        val started = mutableListOf<Intent>()
        var during = emptyList<String>()
        val task = ShadowAppTask.newInstance()
        shadowOf(app.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        val context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                started += intent
                during = launcherEntries()
                assertTrue("the old task would take the start", shadowOf(task).isFinishedAndRemoved)
            }
        }
        LauncherIcon.set(context, RvDisguise.Notes)
        val intent = started.single()
        assertEquals(entry(RvDisguise.Notes), intent.component?.className)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertEquals(listOf(ActivityKey, SettingsKey, DisguiseKey), startPages(intent))
        assertEquals(setOf(entry(RvDisguise.Doona), entry(RvDisguise.Notes)), during.toSet())
    }

    @Test
    fun `a start from the launcher opens on the first page`() {
        assertEquals(listOf(ActivityKey), startPages(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)))
    }

    private fun entry(disguise: RvDisguise) = LauncherIcon.entry(app, disguise).className

    /** What a launcher lists for the app, without the debug build's design sample. */
    private fun launcherEntries(): List<String> =
        app.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName), 0)
            .map { it.activityInfo.name }.filterNot { it.endsWith(".RvPreviewActivity") }
}
