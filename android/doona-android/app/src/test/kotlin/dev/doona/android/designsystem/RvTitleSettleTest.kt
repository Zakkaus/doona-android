package dev.doona.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvPart
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvBarHeight
import dev.doona.android.testing.Seed
import dev.doona.android.testing.seedColorScheme
import dev.doona.android.testing.setDoonaContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

/** A drag let go with the large title partly collapsed leaves it at the nearer end (LAYOUT-RULES A4). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xxhdpi")
class RvTitleSettleTest {
    @get:Rule
    val compose = createComposeRule()

    private val scroll = ScrollState(0)

    @Test
    fun aTitleLessThanHalfwayOpensAgain() = assertEquals(0, settledFrom(0.25f).first)

    @Test
    fun aTitlePastHalfwayCollapses() {
        val (at, collapsed) = settledFrom(0.75f)
        assertEquals(collapsed, at)
    }

    /** Where the page rests after a drag of [share] of the way to the collapsed title, and where that is. */
    private fun settledFrom(share: Float): Pair<Int, Int> {
        compose.setDoonaContent {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) {
                RvScrollPage("page", WindowInsets(0, 0, 0, 0), onBack = {}, scroll = scroll) { titleBlock ->
                    RvPageHeader("page", titleBlock, WindowInsets(0, 0, 0, 0))
                    repeat(ROWS) { Box(Modifier.fillMaxWidth().height(ROW)) }
                }
            }
        }
        val title = compose.onNodeWithTag(RvPart.TITLE).fetchSemanticsNode()
        val collapsed = (title.positionInWindow.y + title.size.height - rvBarHeight().value * compose.density.density).roundToInt()
        compose.onRoot().performTouchInput {
            down(center)
            // The slop is not scrolled; the rest of the move is.
            moveBy(Offset(0f, -(viewConfiguration.touchSlop + collapsed * share)))
            // Held still before it lets go, so there is no fling.
            advanceEventTime(HOLD_MS)
            moveBy(Offset.Zero)
            up()
        }
        compose.waitForIdle()
        return scroll.value to collapsed
    }

    private companion object {
        val ROW = 56.dp
        const val ROWS = 30
        const val HOLD_MS = 500L
    }
}
