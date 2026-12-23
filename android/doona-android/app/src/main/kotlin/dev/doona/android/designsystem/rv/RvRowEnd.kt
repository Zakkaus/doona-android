package dev.doona.android.designsystem.rv

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import kotlin.math.max
import kotlin.math.min

// A row's end (RvRow): its values, the glyph after one, and where they stand.

/**
 * A name a user gave (a group's, a node's) as the end of a row's title line ([RvRow]'s `titleEnd`), in the row's value
 * type at the line's end. It takes as many lines as a title ([RV_ROW_TITLE_LINES]) with the platform's breaks, as a name
 * keeps them, so a name too long to stand beside its title wraps where it goes under the title rather than being cut.
 */
@Composable
internal fun RvRowEndName(name: String) = RvText(name, Rv.type.rowValue, align = rvEndAlign(), maxLines = RV_ROW_TITLE_LINES, keepWords = false)

/** A row's value on its title's line, in the row's value type; [trouble] in the error hue. */
@Composable
internal fun RvEndValue(text: String, trouble: Boolean = false) {
    RvText(text, Rv.type.rowValue, if (text.isEmpty()) Modifier else Modifier.rvEndText(), color = if (trouble) Rv.colors.error else Rv.colors.text, align = rvEndAlign(), lineBox = rvEndLineBox())
}

/** A row's second value on its subtitle's line, in secondary text. */
@Composable
internal fun RvEndSub(text: String) {
    RvText(text, Rv.type.rowSub, color = Rv.colors.textSecondary, align = rvEndAlign())
}

/**
 * Where a row's end went (set by the row as it lays itself out, read by the end's parts as they place themselves):
 * [under] its text, or beside it. In a row of [ownLine] (a large font size: [RV_OWN_LINE_SCALE]) its values are set on
 * a line of their own under the text, from the text's start; [wentUnder], read only by the row's own layout, says that
 * its end is one.
 */
internal class RvEndSide(val ownLine: Boolean) {
    var under by mutableStateOf(ownLine)
    var wentUnder = false
}

/** From this font scale up a row with a leading visual sets its values on a line of their own ([RvEndSide.ownLine]). */
internal const val RV_OWN_LINE_SCALE = 1.5f

/** The side of the row's end its parts are in ([RvRowEnd], a latency's busy bar); none outside a row: beside. */
internal val LocalRvEndSide = staticCompositionLocalOf<RvEndSide?> { null }

/**
 * Where an end's first line ends, from its top (a latency's figure over its change): an end under its text puts its
 * busy bar and its glyph ([RvRowEnd]) on that line.
 */
internal val RvEndFirstLine = HorizontalAlignmentLine(::min)

/** Published by an end that is a value ([rvEndText]), not a chevron or a control. */
internal val RvEndText = VerticalAlignmentLine(::min)

/** Says that this part of a row's end is a value ([RvEndText]): a text, or a latency with its change. */
internal fun Modifier.rvEndText(): Modifier = layout { measurable, constraints ->
    val part = measurable.measure(constraints)
    layout(part.width, part.height, mapOf(RvEndText to 0)) { part.place(0, 0) }
}

/** Where a row's values have a line of their own they read from its start, else they end at the row's end. */
@Composable
private fun rvEndAlign(): TextAlign = if (LocalRvEndSide.current?.ownLine == true) TextAlign.Start else TextAlign.End

/** A value on a line of its own takes its role's Latin line box, as one on its row's line does. */
@Composable
private fun rvEndLineBox(): Boolean = LocalRvRowLine.current || LocalRvEndSide.current?.ownLine == true

/**
 * A row's trailing [values]: one over the other at the row's end, or, where they have a line of their own
 * ([RvEndSide.ownLine]), on it ([RvEndLine]).
 */
@Composable
internal fun RvEndValues(values: @Composable () -> Unit) {
    if (LocalRvEndSide.current?.ownLine == true) {
        CompositionLocalProvider(LocalRvRowLine provides true) { RvEndLine(Modifier.rvEndText(), values) }
    } else {
        Column(Modifier.rvEndText(), horizontalAlignment = Alignment.End) { values() }
    }
}

/**
 * A row's [values] on the line of their own, from its start, [RvSpace.valueGap] apart on one baseline
 * (`32 毫秒 ▼2 毫秒`); one under the other where the line does not hold them all. The middle of its first line is
 * [RvEndUnder].
 */
@Composable
internal fun RvEndLine(modifier: Modifier = Modifier, values: @Composable () -> Unit) {
    Layout(values, modifier) { parts, constraints ->
        val gap = RvSpace.valueGap.roundToPx()
        val placed = parts.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val wide = placed.sumOf { it.width } + gap * max(0, placed.size - 1)
        if (wide <= constraints.maxWidth) {
            val base = placed.maxOfOrNull { it.baseline() } ?: 0
            val height = placed.maxOfOrNull { base - it.baseline() + it.height } ?: 0
            layout(wide, height, mapOf(RvEndUnder to height / 2)) {
                var x = 0
                placed.forEach {
                    it.place(x, base - it.baseline())
                    x += it.width + gap
                }
            }
        } else {
            layout(placed.maxOf { it.width }, placed.sumOf { it.height }, mapOf(RvEndUnder to placed.first().height / 2)) {
                var y = 0
                placed.forEach {
                    it.place(0, y)
                    y += it.height
                }
            }
        }
    }
}

/** Its first text's baseline, or its bottom without one. */
private fun Placeable.baseline(): Int = this[FirstBaseline].let { if (it == AlignmentLine.Unspecified) height else it }

/** Where what an end shows starts, from its start: a busy bar at the end of its latency's room. */
internal val RvEndInk = VerticalAlignmentLine(::max)

/** The middle of the line of a line-wise title's end that went under it ([RowLines]): the busy bar's line ([BusyAtEnd]). */
internal val RvEndUnder = HorizontalAlignmentLine(::min)

/** This part's height as its end's first line ([RvEndFirstLine]): a latency's figure. */
internal fun Modifier.rvEndFirstLine(): Modifier = layout { measurable, constraints ->
    val part = measurable.measure(constraints)
    layout(part.width, part.height, mapOf(RvEndFirstLine to part.height)) { part.place(0, 0) }
}

/**
 * A row's end: its [value] and, after it, the [glyph] that belongs to it (節點's info mark). Beside the row's text the two
 * are centred on each other; where the end went under the text ([LocalRvEndSide]) the glyph sits on the value's first
 * line ([RvEndFirstLine]: a latency's figure, or the busy bar standing in for it), so it moves with the end, on its line. A
 * value on a line of its own ([RvEndSide.ownLine]) starts that line, and the glyph stays at the row's end.
 */
@Composable
internal fun RvRowEnd(value: @Composable () -> Unit, glyph: @Composable () -> Unit) {
    val side = LocalRvEndSide.current
    Layout({
        value()
        glyph()
    }) { (valuePart, glyphPart), constraints ->
        val mark = glyphPart.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val shown = valuePart.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = max(0, constraints.maxWidth - mark.width)))
        val height = max(constraints.minHeight, max(shown.height, mark.height))
        val own = side?.ownLine == true && shown[RvEndText] != AlignmentLine.Unspecified
        val width = if (own) constraints.maxWidth else max(constraints.minWidth, shown.width + mark.width)
        layout(width, height) {
            val markAt = if (own) width - mark.width else shown.width
            val line = shown[RvEndFirstLine]
            if (side?.under == true && line != AlignmentLine.Unspecified) {
                shown.place(0, 0)
                // Centred on the line even where its touch target is taller than the line and reaches above the end.
                mark.place(markAt, line / 2 - mark.height / 2)
            } else {
                shown.place(0, Alignment.CenterVertically.align(shown.height, height))
                mark.place(markAt, Alignment.CenterVertically.align(mark.height, height))
            }
        }
    }
}

/**
 * A row end's glyph button ([RvRowEnd]'s glyph: 節點's info mark), [RvSpace.trailingGap] after the value it follows: laid
 * out at its ink, the 22 dp glyph, so it takes from the row's text only what it draws (it took a 48 dp box, 26 dp more:
 * `Hong Kong 02 IPLC` wrapped beside it, s1125c). Its 48 dp target ([RvRowPart.TARGET]) is placed round the glyph past
 * that layout, so it reaches into the row's padding and over the gap; the glyph ends where every trailing ink ends.
 */
@Composable
internal fun RvEndMark(@DrawableRes glyph: Int, description: String, onClick: () -> Unit) {
    Layout({
        Box(
            Modifier
                .size(RvSize.touch)
                .testTag(RvRowPart.TARGET)
                .rvPress(CircleShape, Role.Button, onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) { RvGlyph(glyph, RvSize.rowGlyph, Rv.colors.control) }
    }) { (target), _ ->
        val box = target.measure(Constraints())
        val gap = RvSpace.trailingGap.roundToPx()
        val ink = RvSize.rowGlyph.roundToPx()
        layout(gap + ink, ink) { box.place(gap - (box.width - ink) / 2, -(box.height - ink) / 2) }
    }
}
