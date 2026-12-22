package dev.doona.android.data.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aCorruptFileGivesDefaults() = runBlocking {
        val file = folder.root.resolve("app_settings.preferences_pb")
        file.writeBytes(ByteArray(8) { -1 })
        val reader = SupervisorJob()
        try {
            val settings = AppSettings(AppSettings.store(CoroutineScope(reader + Dispatchers.IO)) { file })
            assertTrue(settings.notifyOnDrop.first())
            assertFalse(settings.welcomeDismissed.first())
            assertEquals(ThemeAppearance(ThemeMode.System, ThemeAccent.System), settings.appearance.first())
        } finally {
            reader.cancelAndJoin()
        }
    }

    @Test
    fun editsSurviveReopeningTheStore() = runBlocking {
        val file = folder.root.resolve("app_settings.preferences_pb")
        val writer = SupervisorJob()
        try {
            val settings = AppSettings(AppSettings.store(CoroutineScope(writer + Dispatchers.IO)) { file })
            settings.setNotifyOnDrop(false)
            assertFalse(settings.welcomeDismissed.first())
            assertFalse(settings.backgroundPromptDismissed.first())
            settings.dismissWelcome()
            settings.dismissBackgroundPrompt()
            settings.setAppearance(ThemeAppearance(ThemeMode.Light, accent = ThemeAccent.Purple))
            assertFalse(settings.performanceMode.first())
            settings.setPerformanceMode(true)
            assertEquals(ThemeMode.Light, settings.appearance.first().mode)
        } finally {
            writer.cancelAndJoin()
        }
        val reader = SupervisorJob()
        try {
            val settings = AppSettings(AppSettings.store(CoroutineScope(reader + Dispatchers.IO)) { file })
            assertFalse(settings.notifyOnDrop.first())
            assertEquals(ThemeAppearance(ThemeMode.Light, ThemeAccent.Purple), settings.appearance.first())
            assertTrue(settings.performanceMode.first())
            assertTrue(settings.welcomeDismissed.first())
            assertTrue(settings.backgroundPromptDismissed.first())
        } finally {
            reader.cancelAndJoin()
        }
        assertTrue(file.delete())
        val fresh = SupervisorJob()
        try {
            val settings = AppSettings(AppSettings.store(CoroutineScope(fresh + Dispatchers.IO)) { file })
            assertFalse(settings.welcomeDismissed.first())
            assertFalse(settings.backgroundPromptDismissed.first())
        } finally {
            fresh.cancelAndJoin()
        }
    }
}
