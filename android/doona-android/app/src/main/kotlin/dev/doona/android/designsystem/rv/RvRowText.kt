package dev.doona.android.designsystem.rv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import kotlin.math.max
import kotlin.math.min

// RvRow's text: the one row rule's line counts, a row's text as it is laid out and measured, and a line-wise row's two lines.

/**
 * The one row rule, every list row's ([RvRow] and the settings rows), as Revolut's measured rows (`07-set-interface.xml`,
 * `07-privacy.xml`): the title wraps to two lines and the subtitle to three, the last ending in an ellipsis; the
 * subtitle's line box starts [RvSpace.titleToSubtitle] under the title's (owner, q-s1125c-titlegap).
 */
internal const val RV_ROW_TITLE_LINES = 2
internal const val RV_ROW_SUBTITLE_LINES = 3

/** The share of a line a row's title keeps, if it needs it, before the end of the line takes the rest. */
internal const val RV_ROW_TITLE_SHARE = 0.4f

/**
 * The two lines of a line-wise [RvRow]: [title] with its end over [subtitle] with its own, [RvSpace.titleToSubtitle] apart.
 * A line's text keeps its own width up to [RV_ROW_TITLE_SHARE] of the line, the end takes what it needs of the rest, and
 * the text then gets what the end leaves. Where the end does not fit whole on that line, or the text (but a title cut in
 * the middle, [titleOverflow]) does not read well beside it or would take more lines there than on the whole line, the
 * end goes under the text on the line's end and each has the whole line, so neither is cut or squeezed. The title's end
 * never parts the two texts: with a subtitle it goes to the subtitle's first line, over [subtitleEnd], and the two stand
 * beside or under the subtitle as one end. The middle of a title's end that left its line is [RvEndUnder].
 */
@Composable
internal fun RowLines(title: RowText, titleOverflow: TextOverflow, titleEnd: (@Composable () -> Unit)?, subtitle: RowText?, subtitleEnd: (@Composable () -> Unit)?) {
    RowLines(
        RowLine(title.takeIf { titleOverflow == TextOverflow.Ellipsis }, titleEnd) { title.Shown(overflow = titleOverflow) },
        if (subtitle == null) null else RowLine(subtitle, subtitleEnd) { subtitle.Shown() },
    )
}

/**
 * One line of [RowLines]: what stands at its [start] and its [end], one layout each, and the [words] that must read well
 * beside the end; without them the end's width alone decides.
 */
internal class RowLine(val words: RowText?, val end: (@Composable () -> Unit)?, val start: @Composable () -> Unit)

/** [RowLines] of a [title] and [subtitle] line however they are drawn: a row's text, or its skeleton's bars ([RvSkeletonRow]). */
@Composable
internal fun RowLines(title: RowLine, subtitle: RowLine?) {
    val measurer = rememberTextMeasurer()
    val subtitleBox = if (subtitle == null) null else rvLineBox(Rv.type.rowSub)
    Layout({
        title.start()
        title.end?.invoke()
        if (subtitle != null) {
            subtitle.start()
            subtitle.end?.invoke()
        }
    }) { parts, constraints ->
        val width = constraints.maxWidth
        val next = parts.iterator()
        val titlePart = next.next()
        val titleEnds = if (title.end != null) listOf(next.next()) else emptyList<Measurable>()
        val titleRoom = roomBeside(measurer, titlePart, titleEnds, title.words, constraints)
        if (subtitle == null) {
            val line = measureLine(titlePart, titleEnds, titleRoom, width)
            layout(width, line.height, if (titleRoom == null) line.endUnder(0) else emptyMap()) { placeLine(line, 0, width) }
        } else {
            val moved = titleRoom == null
            val subtitlePart = next.next()
            val ends = (if (moved) titleEnds else emptyList<Measurable>()) + next.asSequence()
            val first = measureLine(titlePart, if (moved) emptyList<Measurable>() else titleEnds, titleRoom, width)
            val second = measureLine(subtitlePart, ends, roomBeside(measurer, subtitlePart, ends, subtitle.words, constraints), width, subtitleBox.takeIf { moved })
            val top = first.height + RvSpace.titleToSubtitle.roundToPx()
            layout(width, top + second.height, if (moved) second.endUnder(top) else emptyMap()) {
                placeLine(first, 0, width)
                placeLine(second, top, width)
            }
        }
    }
}

/** A line's text and its [ends], one over the other, as measured, and where each starts from the line's top. */
private class MeasuredLine(val start: Placeable, val startY: Int, val ends: List<Placeable>, val endsY: Int) {
    val height = max(startY + start.height, endsY + ends.sumOf { it.height })

    /** [RvEndUnder] at the middle of the first end, of a line [top] px down. */
    fun endUnder(top: Int): Map<AlignmentLine, Int> = mapOf(RvEndUnder to top + endsY + ends.first().height / 2)
}

/** The room [ends] have beside [start] ([text], when given), or null where they go under it ([RowLines]). */
private fun Density.roomBeside(measurer: TextMeasurer, start: Measurable, ends: List<Measurable>, text: RowText?, constraints: Constraints): Int? {
    val endWidth = ends.maxOfOrNull { it.maxIntrinsicWidth(constraints.maxHeight) } ?: return 0
    val width = constraints.maxWidth
    val gap = RvSpace.trailingGap.roundToPx()
    val keep = min(start.maxIntrinsicWidth(constraints.maxHeight), (width * RV_ROW_TITLE_SHARE).toInt())
    val room = max(0, width - keep - gap)
    return room.takeIf { endWidth <= room && (text == null || measurer.keeps(text, max(0, width - endWidth - gap), width)) }
}

/**
 * [start] with its [ends] in the [room] beside it, centred on each other, or under it without one. Given [firstLine], the
 * line box of [start] under a title whose end moved here, the first of the [ends] is centred on that line instead, no
 * higher than the title's bottom.
 */
private fun Density.measureLine(start: Measurable, ends: List<Measurable>, room: Int?, width: Int, firstLine: RvLineBox? = null): MeasuredLine {
    val endParts = ends.map { it.measure(Constraints(maxWidth = room ?: width)) }
    val taken = endParts.maxOfOrNull { it.width + RvSpace.trailingGap.roundToPx() } ?: 0
    val startPart = start.measure(Constraints(maxWidth = if (room == null) width else max(0, width - taken)))
    val endsHeight = endParts.sumOf { it.height }
    val height = max(startPart.height, endsHeight)
    return when {
        room == null -> MeasuredLine(startPart, 0, endParts, startPart.height)
        firstLine != null -> MeasuredLine(startPart, 0, endParts, max(-RvSpace.titleToSubtitle.roundToPx(), (firstLine.first - endParts.first().height) / 2))
        else -> MeasuredLine(startPart, (height - startPart.height) / 2, endParts, (height - endsHeight) / 2)
    }
}

/** Places [line] [top] px down, its ends on the end of the [width]. */
private fun Placeable.PlacementScope.placeLine(line: MeasuredLine, top: Int, width: Int) {
    line.start.place(0, top + line.startY)
    var y = top + line.endsY
    line.ends.forEach {
        it.place(width - it.width, y)
        y += it.height
    }
}

/**
 * A row's text as it is laid out: its words, its role and [color], how many lines it may take, whether its words are held
 * ([RvText]'s `keepWords`), the exception that shows it whole, and whether it is honk [code] ([RvCodeText]: a skipped
 * declaration, which keeps the code view's line boxes); [words] is the text as its [RvText] takes it ([rvWords]), taken
 * once for the text.
 */
internal class RowText(val text: String, val style: TextStyle, val lines: Int, val keepWords: Boolean, val whole: RvWhole?, val color: Color, val code: Boolean) {
    val words = rvWords(text, lines, keepWords)

    /** The text in its role's Latin line box (code in its own), as the row shows it. */
    @Composable
    fun Shown(overflow: TextOverflow = TextOverflow.Ellipsis) = if (code) {
        RvCodeText(text, style, maxLines = lines)
    } else {
        RvText(text, style, rvWhole(whole), color = color, maxLines = lines, overflow = overflow, lineBox = true, keepWords = keepWords)
    }
}

/**
 * A row text tagged [RvRowPart.WHOLE] with [whole]'s id where it has no limit by that exception. The row checks the
 * exception against the text's lines once, on entry ([rvRequireWhole]).
 */
internal fun rvWhole(whole: RvWhole?): Modifier = whole?.let { Modifier.testTag("${RvRowPart.WHOLE}:${it.id}") } ?: Modifier

/**
 * A text given an exception [whole] takes [Int.MAX_VALUE] lines; one of [lines] lines would be cut all the same, so the
 * exception would do nothing: an error.
 */
internal fun rvRequireWhole(whole: RvWhole?, lines: Int) =
    require(whole == null || lines == Int.MAX_VALUE) { "a text given $whole takes $lines lines: a text shown whole takes Int.MAX_VALUE" }

@Composable
internal fun rememberRowText(text: String, style: TextStyle, lines: Int, keepWords: Boolean, whole: RvWhole?, color: Color, code: Boolean = false) =
    remember(text, style, lines, keepWords, whole, color, code) { RowText(text, style, lines, keepWords, whole, color, code) }

/** [text] laid out [width] px wide as its [RvText] lays it out. */
internal fun TextMeasurer.layout(text: RowText, width: Int) = rvLayout(text.words, text.style, text.lines, width)

/**
 * Whether [text] reads well [width] px wide ([rvReadsWell]) on no more lines than it takes [wide] px wide: an end beside a
 * line may not make it wrap (`VLESS /` over `臺灣`, `Hysteria` over `2`) where the whole line holds it.
 */
private fun TextMeasurer.keeps(text: RowText, width: Int, wide: Int): Boolean {
    val narrow = layout(text, width)
    return rvReadsWell(narrow) && (width >= wide || narrow.lineCount <= layout(text, wide).lineCount)
}
