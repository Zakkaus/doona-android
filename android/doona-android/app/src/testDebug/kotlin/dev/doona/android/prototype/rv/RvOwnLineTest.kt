package dev.doona.android.prototype.rv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_OWN_LINE_SCALE
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvEndMark
import dev.doona.android.designsystem.rv.RvEndSub
import dev.doona.android.designsystem.rv.RvEndValue
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvLatencyChange
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvRowEnd
import dev.doona.android.designsystem.rv.RvRowPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * From font scale [RV_OWN_LINE_SCALE] up the values of a row with a disc stand on a line of their own under its text,
 * from the text's start, though they would fit beside it; a chevron or a mark, a row without a disc and a settings row
 * stay as they are.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvOwnLineTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun justUnderTheScaleAValueStandsBesideItsText() {
        show(RV_OWN_LINE_SCALE - JUST_UNDER) { RvRow({ Disc() }, TITLE, SUBTITLE) { RvEndValue(VALUE) } }
        assertBeside(VALUE)
    }

    @Test
    fun atTheScaleAValueStandsUnderItsText() {
        show { RvRow({ Disc() }, TITLE, SUBTITLE) { RvEndValue(VALUE) } }
        assertUnder(VALUE, SUBTITLE)
    }

    /** A title alone over its value reads as a title over its subtitle: the disc's top is the title's. */
    @Test
    fun withNoSubtitleTheValueStandsUnderTheTitle() {
        show { RvRow({ Disc() }, TITLE, null) { RvEndValue(VALUE) } }
        assertUnder(VALUE, TITLE)
        assertEquals("the disc's top on the title's", box(TITLE).top, part(RvRowPart.ICON_DISC).top, HALF)
    }

    @Test
    fun aChevronStaysAtTheEndCentredOnTheRow() {
        show { RvRow({ Disc() }, TITLE, SUBTITLE) { RvChevron() } }
        val chevron = part(RvRowPart.END)
        assertEquals(CONTENT_END, chevron.right, HALF)
        assertEquals((box(TITLE).top + box(SUBTITLE).bottom) / 2, chevron.center.y, 1f)
    }

    @Test
    fun aOneLineRowWithAChevronKeepsItsDiscCentred() {
        show { RvRow({ Disc() }, TITLE, null) { RvChevron() } }
        assertEquals(CONTENT_END, part(RvRowPart.END).right, HALF)
        assertEquals(box(TITLE).center.y, part(RvRowPart.ICON_DISC).center.y, 1f)
    }

    @Test
    fun aLatencyAndItsChangeShareTheLine() {
        show { RvRow({ Disc() }, TITLE, SUBTITLE) { RvLatencyChange(LATENCY, CHANGE) } }
        assertUnder(LATENCY_TEXT, SUBTITLE)
        val change = box(CHANGE_TEXT)
        assertTrue("the change after the latency", change.left > box(LATENCY_TEXT).right)
        assertTrue("on one line", abs(change.center.y - box(LATENCY_TEXT).center.y) < LINE)
    }

    /** The info mark stays at the row's end, on the value's line. */
    @Test
    fun aMarkStaysAtTheEnd() {
        show { RvRow({ Disc() }, TITLE, SUBTITLE) { RvRowEnd({ RvLatencyChange(LATENCY, CHANGE) }) { RvEndMark(R.drawable.rv_sym_info, MARK) {} } } }
        assertUnder(LATENCY_TEXT, SUBTITLE)
        assertEquals(CONTENT_END, part(RvRowPart.END).right, HALF)
        assertEquals(CONTENT_END, part(RvRowPart.TARGET).center.x + GLYPH / 2, HALF)
    }

    @Test
    fun theEndsOfARowsTwoLinesShareTheLine() {
        show { RvRow({ Disc() }, TITLE, SUBTITLE, titleEnd = { RvEndValue(VALUE) }, subtitleEnd = { RvEndSub(SECOND) }) }
        assertUnder(VALUE, SUBTITLE)
        assertTrue("the second after the first", box(SECOND).left > box(VALUE).right)
    }

    @Test
    fun aRowWithoutADiscKeepsItsValueAtTheEnd() {
        show { RvRow(null, TITLE, SUBTITLE) { RvEndValue(VALUE) } }
        assertBeside(VALUE)
    }

    @Test
    fun aSettingsRowKeepsItsValueAtTheEnd() {
        show { RvRow({ Disc() }, TITLE, SUBTITLE, settings = true) { RvEndValue(VALUE) } }
        assertBeside(VALUE)
    }

    /** Under the scale, a title's end that does not fit beside the title goes to the subtitle's line, over the subtitle's end. */
    @Test
    fun aTitlesEndWithNoRoomStandsOnTheSubtitlesLine() {
        show(1f) { WideEnds(SUBTITLE) }
        assertSubtitleUnderTitle(SUBTITLE)
        assertEquals("on the subtitle's line", box(SUBTITLE).center.y, box(VALUE).center.y, 1f)
        assertEndsStacked()
    }

    @Test
    fun endsWithNoRoomBesideTheSubtitleStandUnderIt() {
        show(1f) { WideEnds(LONG_SUBTITLE) }
        assertSubtitleUnderTitle(LONG_SUBTITLE)
        assertEquals("under the subtitle", box(LONG_SUBTITLE).bottom, box(VALUE).top, HALF)
        assertEndsStacked()
    }

    /** A row whose title's end leaves the title less than its share of the line. */
    @Composable
    private fun WideEnds(subtitle: String) = RvRow(
        null,
        LONG_TITLE,
        subtitle,
        titleEnd = { Box(Modifier.width(WIDE.dp), contentAlignment = Alignment.CenterEnd) { RvEndValue(VALUE) } },
        subtitleEnd = { RvEndSub(SECOND) },
    )

    private fun assertSubtitleUnderTitle(subtitle: String) {
        assertEquals("right under the title", box(LONG_TITLE).bottom + GAP, box(subtitle).top, HALF)
        assertEquals("from the title's start", box(LONG_TITLE).left, box(subtitle).left, HALF)
    }

    private fun assertEndsStacked() {
        assertEquals("at the row's end", CONTENT_END, box(VALUE).right, HALF)
        assertEquals("the second at the row's end", CONTENT_END, box(SECOND).right, HALF)
        assertEquals("the second under the first", box(VALUE).bottom, box(SECOND).top, HALF)
    }

    private fun show(fontScale: Float = RV_OWN_LINE_SCALE, row: @Composable () -> Unit) {
        compose.rvContent(false, fontScale) { Column { RvCard { row() } } }
        compose.waitForIdle()
    }

    @Composable
    private fun Disc() = RvIconDisc(R.drawable.rv_sym_rule)

    private fun box(text: String): Rect = compose.rvRowNodes().single { it.text == text }.box

    private fun part(tag: String): Rect = compose.rvRowNodes().single { it.tag == tag }.box

    private fun assertBeside(value: String) {
        assertEquals("at the row's end", CONTENT_END, box(value).right, HALF)
        assertTrue("beside the text", box(value).top < box(SUBTITLE).bottom - HALF)
    }

    private fun assertUnder(value: String, last: String) {
        assertEquals("from the text's start", box(TITLE).left, box(value).left, HALF)
        assertEquals("under the text", box(last).bottom + GAP, box(value).top, 1f)
        assertEquals("the row keeps the rules", emptyList<RvRowBreak>(), rvRowBreaks(rvRowsOf(compose.rvRowNodes())).filter { it.rule in RULES })
    }

    private companion object {
        const val JUST_UNDER = 0.01f
        const val TITLE = "出口"
        const val SUBTITLE = "規則"
        const val LONG_TITLE = "l4proto(udp) && dport(443)"
        const val LONG_SUBTITLE = "香港與臺灣的節點都會經過這條規則"
        const val VALUE = "769 MB"
        const val SECOND = "2 分"
        const val LATENCY = 32
        const val CHANGE = -2
        const val LATENCY_TEXT = "32 毫秒"
        const val CHANGE_TEXT = "2 毫秒"
        const val MARK = "詳細資料"
        const val GLYPH = 22f
        const val WIDE = 260
        const val GAP = 2f
        const val LINE = 12f
        const val HALF = 0.5f

        /** The row content's end: the window's 412 dp less the row's padding (the card here has no gutter). */
        const val CONTENT_END = 396f
        val RULES = setOf("R6", "R9", "R11v", "R16")
    }
}
