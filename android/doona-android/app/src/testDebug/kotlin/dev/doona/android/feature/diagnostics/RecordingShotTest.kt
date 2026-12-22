package dev.doona.android.feature.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.feature.model.RvRecorder
import dev.doona.android.feature.model.RvRecording
import dev.doona.android.feature.model.RvRecordingMode
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvShot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 記錄設定 as usual, with the DNS recorder refused by the configuration, and with a limit's choices open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RecordingShotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "+h1300dp")
    fun light() = shot("recording", dark = false, denied = false)

    @Test
    @Config(qualifiers = "+h1300dp")
    fun dark() = shot("recording", dark = true, denied = false)

    @Test
    @Config(qualifiers = "+h1300dp")
    fun deniedLight() = shot("recording-denied", dark = false, denied = true)

    @Test
    @Config(qualifiers = "+h1300dp")
    fun deniedDark() = shot("recording-denied", dark = true, denied = true)

    @Test
    fun picker() = compose.rvShot("recording-picker", dark = false, before = { onNodeWithText("完成後保留時間").performClick() }, prefix = "app-rv", windows = true) {
        Page(denied = false)
    }

    private fun shot(screen: String, dark: Boolean, denied: Boolean) =
        compose.rvShot(screen, dark, before = { assertWhole() }, prefix = "app-rv") { Page(denied) }

    @Composable
    private fun Page(denied: Boolean) {
        val auto = RvRecorder(allowed = true, mode = RvRecordingMode.Auto, active = true, records = 1024)
        val recording = RvRecording(
            flows = auto,
            logs = auto.copy(mode = RvRecordingMode.On, records = 512),
            dns = auto.copy(allowed = !denied, active = false, records = 512),
            retentionSeconds = 300,
        )
        RvRecordingScreen(recording, RvLogLevel.Info, onBack = {}, onWrite = {}, onLogLevel = {})
    }
}
