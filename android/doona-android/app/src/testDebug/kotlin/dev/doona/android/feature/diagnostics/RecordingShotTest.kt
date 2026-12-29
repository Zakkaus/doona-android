package dev.doona.android.feature.diagnostics

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.feature.model.RvRecorder
import dev.doona.android.feature.model.RvRecorderKind
import dev.doona.android.feature.model.RvRecording
import dev.doona.android.feature.model.RvRecordingMode
import dev.doona.android.feature.model.RvRecordingWrite
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvShot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 記錄設定 as usual, with the DNS recorder refused by the configuration, with a limit's choices open, and while a write runs. */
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

    @Test
    @Config(qualifiers = "+h1300dp")
    fun whileAWriteRunsEveryCardSaysSoAndAnOpenPickerTakesNoChoice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var writing by mutableStateOf<RvRecordingWrite?>(null)
        var written = 0
        compose.setContent { RvTheme(rvSystemScheme(false), false) { Page(denied = false, writing) { written++ } } }
        compose.onNodeWithText("完成後保留時間").performClick()
        compose.runOnIdle { writing = RvRecordingWrite.Mode(RvRecorderKind.Flows, RvRecordingMode.Off) }
        compose.onNodeWithText(context.getString(R.string.rv_diag_seconds, "60")).performClick()
        assertEquals(0, written)
        // The three cards and the sheet.
        compose.onAllNodesWithText(context.getString(R.string.rv_diag_recording_applying)).assertCountEquals(4)
        val reason = compose.onNode(hasText(context.getString(R.string.rv_diag_recording_applying)) and hasAnyAncestor(isDialog())).fetchSemanticsNode()
        val choice = compose.onNodeWithText(context.getString(R.string.rv_diag_seconds, "60")).fetchSemanticsNode()
        assertTrue("the sheet's reason stands before its choices", reason.boundsInRoot.bottom <= choice.boundsInRoot.top)
    }

    private fun shot(screen: String, dark: Boolean, denied: Boolean) =
        compose.rvShot(screen, dark, before = { assertWhole() }, prefix = "app-rv") { Page(denied) }

    @Composable
    private fun Page(denied: Boolean, writing: RvRecordingWrite? = null, onWrite: (RvRecordingWrite) -> Unit = {}) {
        val auto = RvRecorder(allowed = true, mode = RvRecordingMode.Auto, active = true, records = 1024)
        val recording = RvRecording(
            flows = auto,
            logs = auto.copy(mode = RvRecordingMode.On, records = 512),
            dns = auto.copy(allowed = !denied, active = false, records = 512),
            retentionSeconds = 300,
        )
        RvRecordingScreen(recording, RvLogLevel.Info, onBack = {}, onWrite = onWrite, onLogLevel = {}, writing = writing)
    }
}
