package dev.doona.android.prototype.rv

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.feature.nodes.RV_PICKER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Drags that start on 活動's hero, on a clock the test drives: a horizontal one turns the tabs, a vertical one scrolls
 * 活動 or pulls the picker down.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvHeroDragTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    private val traffic = rvText(R.string.backend_connected) + SEPARATOR + rvText(R.string.rv_mode_rule)

    @Test
    fun aVerticalDragOnTheHeroStillScrolls() {
        app()
        val top = compose.onNodeWithText(traffic).getUnclippedBoundsInRoot().top
        drag(-SHORT)
        compose.mainClock.advanceTimeBy(RvMotion.SNAP_MS * 3L)
        val scrolled = top - compose.onNodeWithText(traffic).getUnclippedBoundsInRoot().top
        assertTrue("活動 scrolled up: $scrolled", scrolled > SHORT / 2)
    }

    @Test
    fun aPullDownOnTheHeroStillOpensThePicker() {
        app()
        drag(FAR)
        compose.mainClock.advanceTimeBy(RvMotion.REVEAL_MS * 2L)
        assertEquals("the picker is open", 0f, compose.onNodeWithTag(RV_PICKER).getUnclippedBoundsInRoot().top.value, NEAR)
    }

    @Test
    fun aHorizontalDragOnTheHeroTurnsTheTabs() {
        app()
        swipe(-FAR, STEPS)
        compose.mainClock.advanceTimeBy(RvMotion.TAB_MS * 3L)
        compose.onAllNodesWithText(traffic).assertCountIs(0, "活動 has slid away to the next tab")
    }

    private fun app() {
        compose.setContent {
            RvPreviewApp(RvSampleStart())
        }
        compose.mainClock.autoAdvance = false
    }

    /** A horizontal drag on the hero by [by] (right when positive) in [count] moves a frame apart. */
    private fun swipe(by: Dp, count: Int) {
        compose.onNodeWithText(traffic).performTouchInput {
            down(center)
            steps(Offset(by.toPx() / count, 0f), count, FRAME_MS)
            up()
        }
    }

    /** A slow vertical drag from the traffic caption by [by] (down when positive). */
    private fun drag(by: Dp) {
        compose.onNodeWithText(traffic).performTouchInput {
            down(center)
            steps(Offset(0f, by.toPx() / STEPS), STEPS, FRAME_MS)
            up()
        }
    }

    private fun TouchInjectionScope.steps(step: Offset, count: Int, ms: Long) = repeat(count) { moveBy(step, delayMillis = ms) }

    private companion object {
        /** Past half of the 412 dp hero, and a quarter of it. */
        val FAR = 300.dp
        val SHORT = 100.dp

        /** 300 dp in 40 moves a frame apart: a slow drag. */
        const val STEPS = 40
        const val FRAME_MS = 16L
        const val NEAR = 1.5f
    }
}
