package dev.doona.android.designsystem

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.RvBarSpacer
import dev.doona.android.designsystem.rv.RvChrome
import dev.doona.android.designsystem.rv.RvPart
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvBarHeight
import dev.doona.android.testing.Seed
import dev.doona.android.testing.seedColorScheme
import dev.doona.android.testing.setDoonaContent
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * A page's bottom action never stands over its content (LAYOUT-RULES A1, A2): in a window too short for the page (a phone
 * in landscape, 新增訂閱 and 節點詳情 on the device, 2026-12-07), the page scrolls above the action, and a field focused
 * at the page's end comes into view between the bar and the action. A text field comes up whole, or its pill whole where
 * label and pill do not fit. Robolectric raises no keyboard, so a short page stands in for the part over one.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w915dp-h412dp-notnight-xxhdpi")
class RvBottomActionTest {
    @get:Rule
    val compose = createComposeRule()

    private fun page() =
        compose.setDoonaContent {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) {
                RvScrollPage(
                    "page",
                    WindowInsets(0, 0, 0, 0),
                    onBack = {},
                    bottomAction = { Box(Modifier.fillMaxWidth().height(ACTION).testTag("action")) },
                ) {
                    RvBarSpacer(WindowInsets(0, 0, 0, 0))
                    repeat(ROWS) { Box(Modifier.fillMaxWidth().height(ROW).testTag("row$it")) }
                    Box(Modifier.fillMaxWidth().height(ROW).testTag("field").focusable())
                }
            }
        }

    /** A text field under the fold of a page whose clear part under the bar is [clear] tall; its top and bottom, in px. */
    private fun focusTextField(clear: Dp): Pair<Float, Float> {
        compose.setDoonaContent {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) {
                Box(Modifier.height(rvBarHeight() + clear)) {
                    RvScrollPage("page", WindowInsets(0, 0, 0, 0), onBack = {}) {
                        RvBarSpacer(WindowInsets(0, 0, 0, 0))
                        repeat(ROWS) { Box(Modifier.fillMaxWidth().height(ROW)) }
                        RvTextField(value = "", onValueChange = {}, label = "label")
                    }
                }
            }
        }
        compose.onNodeWithTag(RvPart.FIELD).requestFocus()
        compose.waitForIdle()
        // Unclipped, unlike boundsInRoot, so a part the scroll hides still counts.
        val node = compose.onNodeWithTag(RvPart.FIELD).fetchSemanticsNode()
        return node.positionInRoot.y to node.positionInRoot.y + node.size.height
    }

    @Test
    fun aTextFieldComesIntoViewWithItsLabel() {
        val (top, bottom) = focusTextField(TALL)
        val bar = px(rvBarHeight().value)
        assertTrue("the field at $top..$bottom px, outside $bar..${bar + px(TALL.value)} px", top >= bar - SLACK && bottom <= bar + px(TALL.value) + SLACK)
    }

    @Test
    fun aTextFieldWhoseLabelDoesNotFitKeepsItsPillWhole() {
        val (_, bottom) = focusTextField(SHORT)
        val end = px(rvBarHeight().value + SHORT.value)
        // The pill ends the field, so its lower border is the field's bottom: at the clear part's end, not past it.
        assertTrue("the pill ends at $bottom px, the clear part at $end px", abs(bottom - end) <= SLACK)
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun px(dp: Float) = dp * compose.density.density

    @Test
    fun noRowStandsUnderTheActionAtRest() {
        page()
        // What the page shows ends above the action's strip, its fade included.
        val clear = bounds("action").top - px(RvChrome.stripFade.value)
        (0 until ROWS).map { bounds("row$it") }.filter { it.height > 0f }.forEach { row ->
            assertTrue("a row shown down to ${row.bottom} px, under the action's strip from $clear px", row.bottom <= clear + SLACK)
        }
    }

    @Test
    fun aFocusedFieldAtThePageEndComesIntoViewAboveTheAction() {
        page()
        compose.onNodeWithTag("field").requestFocus()
        compose.waitForIdle()
        val field = bounds("field")
        val top = px(rvBarHeight().value)
        val bottom = bounds("action").top - px(RvChrome.stripFade.value + RvSpace.gutter.value)
        assertTrue("the field shows ${field.height} px of ${px(ROW.value)}", field.height >= px(ROW.value) - SLACK)
        assertTrue("the field at ${field.top}..${field.bottom} px, outside the clear part $top..$bottom px", field.top >= top - SLACK && field.bottom <= bottom + SLACK)
    }

    private companion object {
        val ROW = 56.dp
        val ACTION = 52.dp

        // The pill is 52 dp; with its label and the gap over it, 86.
        val TALL = 120.dp
        val SHORT = 70.dp
        const val ROWS = 8
        const val SLACK = 1f
    }
}
