package dev.doona.android.feature.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvPart
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.feature.model.RvLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 診斷 composes what its first frame shows and leaves what is under the window to the frames after. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "zh-rTW-w412dp-h891dp-notnight-xxhdpi")
class DiagFirstFrameTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theOverviewFillsThePhonesWindowFirst() = firstFrame()

    @Test
    @Config(qualifiers = "zh-rTW-w800dp-h1280dp-notnight-xhdpi")
    fun theOverviewFillsATabletsWindowFirst() = firstFrame()

    @Test
    fun aPageMadeAnewKeepsItsScroll() {
        val restored = StateRestorationTester(compose)
        restored.setContent { Themed { Overview() } }
        compose.onNodeWithText(text(EXPORT)).performScrollTo().assertIsDisplayed()
        val before = compose.onNodeWithText(text(EXPORT)).getBoundsInRoot()
        restored.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(text(EXPORT)).assertIsDisplayed()
        assertEquals(before, compose.onNodeWithText(text(EXPORT)).getBoundsInRoot())
    }

    /** In the first frame the stat rows run past the window's foot, and the page's last row is not composed yet. */
    private fun firstFrame() {
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { Overview() } }
        assertEquals(0, ends())
        assertTrue(lastRowBottom() >= compose.onRoot().getBoundsInRoot().height)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, ends())
    }

    /** The unclipped bottom of the last stat row composed. */
    private fun lastRowBottom(): Dp = with(compose.density) {
        val row = compose.onAllNodes(hasTestTag(RvPart.STAT)).onLast().fetchSemanticsNode()
        (row.positionInRoot.y + row.size.height).toDp()
    }

    private fun ends(): Int = compose.onAllNodesWithText(text(EXPORT)).fetchSemanticsNodes().size

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<android.content.Context>().getString(id)

    @Composable
    private fun Themed(page: @Composable () -> Unit) = RvTheme(rvSystemScheme(false), false, page)

    @Composable
    private fun Overview() = RvOverviewScreen(RvOverview(features = List(FEATURES) { RvLabel.Text("feature $it") to true }), onBack = {}, onPage = {}, onHistory = {})

    private companion object {
        val EXPORT = R.string.rv_diag_export_status_json
        const val FEATURES = 8
    }
}
