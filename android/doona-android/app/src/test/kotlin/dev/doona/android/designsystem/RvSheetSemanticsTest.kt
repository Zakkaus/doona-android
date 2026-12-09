package dev.doona.android.designsystem

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSheetLayout
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.feature.qr.RvQrSheet
import dev.doona.android.feature.qr.RvShownLink
import dev.doona.android.testing.Seed
import dev.doona.android.testing.seedColorScheme
import dev.doona.android.testing.setDoonaContent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** What a sheet's scrim says to a screen reader. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xxhdpi")
class RvSheetSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun clickLabelled(label: String) = SemanticsMatcher("click labelled $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    @Test
    @Config(qualifiers = "en-w915dp-h412dp-land")
    fun pageControlsAndSheetAvoidBothSideInsets() {
        val sides = WindowInsets(left = 80, right = 100)
        compose.setDoonaContent {
            CompositionLocalProvider(LocalFrameInsets provides sides) {
                RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) {
                    Box(Modifier.fillMaxSize().testTag("frame")) {
                        RvScrollPage("Page", sides, onBack = {}, actions = { Box(Modifier.size(48.dp).testTag("action")) }) {}
                        RvSheetLayout({ 1f }, {}, RvSheetHead("Sheet")) {}
                    }
                }
            }
        }
        val width = compose.onNodeWithTag("frame").fetchSemanticsNode().boundsInRoot.width
        val back = compose.onNodeWithContentDescription("Back").fetchSemanticsNode().boundsInRoot
        val action = compose.onNodeWithTag("action").fetchSemanticsNode().boundsInRoot
        val sheet = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Sheet")).fetchSemanticsNode().boundsInRoot
        assertTrue(back.left >= 80 && action.right <= width - 100)
        assertTrue(sheet.left >= 80 && sheet.right <= width - 100)
    }

    @Test
    @Config(sdk = [31, 32, 33])
    fun qrIsProtectedUntilItsDialogFinishesClosing() {
        var shown by mutableStateOf<RvShownLink?>(RvShownLink("Sample", "sample-link"))
        var recents = true
        val activity = object : Activity() {
            override fun setRecentsScreenshotEnabled(enabled: Boolean) {
                recents = enabled
            }
        }
        compose.setDoonaContent {
            CompositionLocalProvider(LocalActivity provides activity) {
                RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { RvQrSheet(shown, {}, { shown = null }) }
            }
        }
        compose.waitForIdle()
        val dialog = ShadowDialog.getLatestDialog()
        fun checkProtected() {
            assertTrue(dialog.isShowing)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                assertFalse(recents)
            } else {
                assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
        }
        checkProtected()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { shown = null }
        compose.mainClock.advanceTimeByFrame()
        checkProtected()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse(dialog.isShowing)
        assertTrue(recents)
    }

    @Test
    fun theScrimReadsAsDismissNotAsTheSheetsTitle() {
        val title = "刪除「香港 01」?"
        compose.setDoonaContent {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { RvSheetLayout({ 1f }, {}, RvSheetHead(title)) {} }
        }
        compose.onAllNodes(clickLabelled("關閉")).assertCountEquals(1)
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("關閉"))).assertCountEquals(1)
        compose.onAllNodes(clickLabelled(title)).assertCountEquals(0)
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertCountEquals(1)
    }
}
