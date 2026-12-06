package dev.doona.android.designsystem.rv

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import dev.doona.android.R

/**
 * A mark on a source file: the UTF-8 byte span [start] until [end] (zero-based, end-exclusive, as honk locates a
 * declaration) and the [message] the field shows and announces for it.
 */
@Immutable
internal class RvSourceMark(val start: Int, val end: Int, val message: String)

/**
 * The multiline source field (config plan, source editor): a card holding the file's text in the row subtitle's 17 sp,
 * wrapping (also inside a long token, [rvCodeBreaks]), highlighted as all honk text is ([RvCodeText]'s roles), with
 * each line's number in a gutter at its start, in secondary ink and tabular figures, [RvSpace.trailingGap] before the
 * text. Each of [marks] is shown as a code editor shows an error (owner 2026-11-24: 「看看編輯器怎麼寫？」): a wavy
 * underline in the error hue under its span, which keeps its code colours, and a dot in the error hue in the gutter
 * beside its line's number, so the hue is not the only sign. Its message ([RvFieldMessage], led by its line) shows under
 * the card while the cursor stands on the span, that is once the span is tapped. The caller owns [value], so it can also
 * open the field at a span ([rvSourceSelection]). [name] (the file) names the field for a screen reader, which hears the
 * first mark's message as the field's error.
 */
@Composable
internal fun RvSourceField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    name: String,
    modifier: Modifier = Modifier,
    marks: List<RvSourceMark> = emptyList(),
    revealRequest: Int = 0,
) {
    val colors = Rv.colors
    val text = value.text
    val ranges = remember(text, marks) { marks.map { rvSourceSelection(text, it) } }
    val shown = remember(text) { RvCodeShown(text) }
    val inks = rememberRvCodeColors()
    val lines = remember(text) { lineStarts(text) }
    val marked = remember(lines, ranges) { ranges.map { lineOf(lines, it.start) }.toSet() }
    val style = rvSourceStyle()
    val numbers = rvLineNumberStyle()
    val measurer = rememberTextMeasurer()
    val space = rvSpaceWidth(style, measurer)
    val gutter = rvLineNumberWidth(measurer, lines.size, numbers)
    // Each number is measured once per count of lines and marks, not on every frame; an edit within a line keeps them.
    val labels = remember(lines.size, numbers, colors, measurer) {
        List(lines.size) { measurer.measure((it + 1).toString(), numbers.copy(color = colors.textSecondary)) }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val reveal = remember { BringIntoViewRequester() }
    val window = LocalWindowInfo.current.containerSize.height
    val field = rememberSourceText(value, onValueChange)
    // Opening at a line, search and a diff row's jump set the selection from outside the field ([SourceText.moves]),
    // which does not scroll to it by itself; a tap or a keystroke in the field does not move the page. The line goes to
    // the upper third of the page, clear of the bar over its top and of whatever floats at its foot: a window-tall span
    // with the line a third down fills the page, which scrolls to show it all.
    LaunchedEffect(field.moves, layout != null, revealRequest) {
        val result = layout ?: return@LaunchedEffect
        if (value.selection == TextRange.Zero) return@LaunchedEffect
        val index = shown.offsets.originalToTransformed(value.selection.min)
        if (index <= result.layoutInput.text.length) {
            val cursor = result.getCursorRect(index)
            val top = cursor.top - window / REVEAL_THIRD
            reveal.bringIntoView(Rect(cursor.left, top, cursor.right, top + window))
        }
    }
    val source = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth()) {
        RvCard(Modifier.indication(source, rvFocusIndication(RoundedCornerShape(Rv.cardRadius)))) {
            BasicTextField(
                field.state,
                Modifier
                    .padding(RvSpace.rowPadding)
                    .bringIntoViewRequester(reveal)
                    .semantics {
                        contentDescription = name
                        marks.firstOrNull()?.let { error(it.message) }
                    }
                    .drawWithCache {
                        // Placed once per layout of the text (the cache reads it), then only drawn on each frame.
                        val placed = layout?.let { placeLineNumbers(it, LineAnchors(lines, shown.offsets), labels, gutter.toPx()) }.orEmpty()
                        val dot = RvSize.dot.toPx() / 2
                        val dots = marked.mapNotNull { placed.getOrNull(it) }.map { (number, at) -> Offset(at.x - RvSpace.tight.toPx() - dot, at.y + number.size.height / 2f) }
                        val wave = SquiggleSize(RvSourceSize.wave.toPx(), RvSourceSize.depth.toPx(), RvSourceSize.drop.toPx())
                        val origin = (gutter + RvSpace.trailingGap).toPx()
                        val waves = layout?.let { text -> ranges.flatMap { squiggles(text, shown.offsets, it, origin, wave) } }.orEmpty()
                        val stroke = Stroke(RvSourceSize.stroke.toPx())
                        onDrawBehind {
                            placed.forEach { (number, at) -> drawText(number, topLeft = at) }
                            dots.forEach { drawCircle(colors.error, dot, it) }
                            waves.forEach { drawPath(it, colors.error, style = stroke) }
                        }
                    },
                textStyle = style.copy(color = colors.text),
                onTextLayout = { result -> layout = result() },
                interactionSource = source,
                cursorBrush = SolidColor(colors.positive),
                outputTransformation = SourceMarks(shown, space, inks),
                decorator = TextFieldDecorator { field ->
                    Row {
                        Spacer(Modifier.width(gutter + RvSpace.trailingGap))
                        Box(Modifier.weight(1f)) { field() }
                    }
                },
            )
        }
        // The message of the mark the cursor stands on, as an editor shows it where the pointer rests.
        val cursor = value.selection.takeIf { it.collapsed }?.start
        val here = cursor?.let { c -> ranges.indexOfFirst { c in it.start..it.end } } ?: -1
        if (here >= 0) RvFieldMessage(stringResource(R.string.rv_source_line, lineOf(lines, ranges[here].start) + 1, marks[here].message), keepWords = false)
    }
}

/** A wavy underline's [wave] length, peak-to-peak [depth] and [drop] under the baseline, in pixels. */
private class SquiggleSize(val wave: Float, val depth: Float, val drop: Float)

/**
 * The wavy underline of [range] (source offsets; [offsets] maps them into the shown text of [layout]), one zigzag path
 * per row it covers, [drop] under the row's baseline, shifted right by the gutter ([origin]).
 */
private fun squiggles(layout: TextLayoutResult, offsets: RvCodeOffsets, range: TextRange, origin: Float, size: SquiggleSize): List<Path> {
    val length = layout.layoutInput.text.length
    val start = offsets.originalToTransformed(range.start).coerceAtMost(length)
    val end = offsets.originalToTransformed(range.end).coerceAtMost(length)
    if (end <= start) return emptyList()
    val first = layout.getLineForOffset(start)
    val last = layout.getLineForOffset(end - 1)
    return (first..last).map { row ->
        val from = if (row == first) layout.getHorizontalPosition(start, true) else layout.getLineLeft(row)
        val to = if (row == last) layout.getHorizontalPosition(end, true) else layout.getLineRight(row)
        zigzag(origin + from, origin + to, layout.getLineBaseline(row) + size.drop, size)
    }
}

/** A zigzag from [x0] to [x1], its top at [top], half a [SquiggleSize.wave] per stroke. */
private fun zigzag(x0: Float, x1: Float, top: Float, size: SquiggleSize): Path = Path().apply {
    moveTo(x0, top + size.depth)
    var x = x0
    var down = false
    while (x < x1) {
        x = minOf(x + size.wave / 2, x1)
        lineTo(x, if (down) top + size.depth else top)
        down = !down
    }
}

/** Where each line starts in the source ([starts]) and where the shown text, with its breaks, has it ([offsets]). */
private class LineAnchors(val starts: IntArray, val offsets: RvCodeOffsets)

/**
 * Where each line's measured number ([labels], a line holding a mark in the marked ink) is drawn: ending at [right] and
 * on the baseline of the line's first row in [layout] (a row with CJK in Noto sits lower in its line box), so a
 * wrapped line keeps one number.
 */
private fun placeLineNumbers(layout: TextLayoutResult, lines: LineAnchors, labels: List<TextLayoutResult>, right: Float): List<Pair<TextLayoutResult, Offset>> =
    lines.starts.zip(labels) { start, number ->
        val row = layout.getLineForOffset(lines.offsets.originalToTransformed(start).coerceAtMost(layout.layoutInput.text.length))
        number to Offset(right - number.size.width, layout.getLineBaseline(row) - number.firstBaseline)
    }

/**
 * Source text: the row subtitle's 17 sp with Inter's contextual alternates and ligatures off, so `->` stays two
 * characters and does not become Inter's arrow. Every line takes the full 24 sp line box, untrimmed, so a line set
 * apart (a diff's row) is as tall with CJK in Noto, whose ascent and descent are taller than Inter's, as without.
 */
@Composable
internal fun rvSourceStyle(): TextStyle = Rv.type.rowSub.rvVerbatim().copy(lineHeightStyle = FULL_LINE)

/** [this] with Inter's contextual alternates and ligatures off, for any text that quotes source (`->` stays `->`). */
internal fun TextStyle.rvVerbatim(): TextStyle = copy(fontFeatureSettings = VERBATIM)

/** A line number: the row subtitle's 17 sp in tabular figures, so every number of a gutter ends on one edge. */
@Composable
internal fun rvLineNumberStyle(): TextStyle = Rv.type.rowSub.copy(fontFeatureSettings = RvTypeScale.TABULAR, lineHeightStyle = FULL_LINE)

/** A line box that keeps its whole height on the first and last line, its text centred in it. */
private val FULL_LINE = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** The width of the gutter for [count] lines: the widest number in tabular figures, all its digits the same width. */
@Composable
internal fun rvLineNumberWidth(measurer: TextMeasurer, count: Int, style: TextStyle): Dp {
    val widest = remember(count) { NINE.repeat(count.coerceAtLeast(1).toString().length) }
    val px = remember(widest, style, measurer) { measurer.measure(widest, style).size.width }
    return with(LocalDensity.current) { px.toDp() }
}

/**
 * The source as the field draws it ([shown]): CJK runs in Noto, as [RvText] sets them, a break opportunity inside each
 * long token, each token in its role's ink ([addCode]), and each line a paragraph of its own that
 * hangs by its indent ([rvHang]; [space] is one blank's width). A paragraph that ends in a line feed shows an empty line
 * after it, so the feed is drawn as a word joiner, which has no width and keeps its offset; a text that ends in a feed
 * gets one more joiner for its last, empty line. [RvCodeOffsets] maps the cursor past the inserted breaks.
 */
private data class SourceMarks(val shown: RvCodeShown, val space: TextUnit, val inks: RvCodeColors) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val source = toString()
        val view = if (shown.source == source) shown else RvCodeShown(source)
        val at = view.offsets::originalToTransformed
        val closed = source.endsWith('\n')
        val total = source.length + if (closed) 1 else 0
        showMarks(view)
        if (closed) insert(length, LINE_END.toString())
        for (run in scripted(toString()).spanStyles) addStyle(run.item, run.start, run.end)
        view.styleCode(inks) { style, start, end -> addStyle(style, start, end) }
        var from = 0
        while (from < total) {
            val end = source.indexOf('\n', from).let { if (it < 0 || it + 1 >= total) total else it + 1 }
            addStyle(ParagraphStyle(textIndent = rvHang(rvBlankColumns(source.substring(from, end.coerceAtMost(source.length))), space)), at(from), at(end))
            from = end
        }
    }
}

/**
 * [view]'s marks and line feeds put into its source: each feed becomes a [LINE_END], and each mark goes in with the
 * character before it, one replaced span, so a cursor right after that character lands after the mark, as
 * [RvCodeOffsets] maps it (an insertion alone would put it before).
 */
private fun TextFieldBuffer.showMarks(view: RvCodeShown) {
    val source = view.source
    val marks = view.marks
    var next = 0
    for (i in source.indices) {
        val first = next
        while (next < marks.size && marks[next] == i + 1) next++
        if (source[i] != '\n' && next == first) continue
        val shown = buildString {
            append(if (source[i] == '\n') LINE_END else source[i])
            for (k in first until next) append(view.text[marks[k] + k])
        }
        // Every mark before this character went in ahead of it, one character each.
        replace(i + first, i + first + 1, shown)
    }
}

/**
 * The field's state for a [TextFieldValue] its caller owns: an edit or a move of the cursor reaches the caller, and a
 * value the caller sets (opening at a line, search, a diff row's jump) reaches the field and counts in [moves].
 */
@Stable
private class SourceText(initial: TextFieldValue) {
    val state = TextFieldState(initial.text, initial.selection)

    /** The value the field and its caller last agreed on: the caller's last, or the field's last change. */
    var agreed = initial

    /** How many values the caller set since the field opened, at the value it opened with. */
    var moves by mutableIntStateOf(0)
        private set

    /**
     * Brings the field and its caller together after a composition that read the field's [typed] text and its
     * selection [at]: a value the caller set wins and goes into the field; otherwise a change the user made in the
     * field goes to the caller.
     */
    fun sync(value: TextFieldValue, typed: CharSequence, at: TextRange, onChange: (TextFieldValue) -> Unit) {
        if (value != agreed) {
            agreed = value
            if (state.text.contentEquals(value.text) && state.selection == value.selection) return
            state.edit {
                if (!asCharSequence().contentEquals(value.text)) replace(0, length, value.text)
                selection = value.selection
            }
            moves++
            return
        }
        if (typed.contentEquals(agreed.text) && at == agreed.selection) return
        agreed = TextFieldValue(typed.toString(), at)
        onChange(agreed)
    }
}

/**
 * [SourceText] for [value]. The field's text and selection are read here, so an edit or a move of the cursor recomposes
 * the field, which hands it to the caller: no collector outlives the field.
 */
@Composable
private fun rememberSourceText(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit): SourceText {
    val text = remember { SourceText(value) }
    val typed = text.state.text
    val at = text.state.selection
    SideEffect { text.sync(value, typed, at, onValueChange) }
    return text
}

private const val LINE_END = '\u2060'

/** A revealed line stands this fraction of the window down the page: a third. */
private const val REVEAL_THIRD = 3f

/** The width of one blank in [style]: what a column of a line's indent is. */
@Composable
internal fun rvSpaceWidth(style: TextStyle, measurer: TextMeasurer): TextUnit {
    val density = LocalDensity.current
    return remember(style, measurer, density) {
        val px = measurer.measure("a a", style).size.width - measurer.measure("aa", style).size.width
        with(density) { px.toSp() }
    }
}

/** How many columns of blanks [line] begins with: a space is one, a tab four. */
internal fun rvBlankColumns(line: CharSequence): Int {
    var columns = 0
    for (c in line) {
        columns += when (c) {
            ' ' -> 1
            '\t' -> TAB_COLUMNS
            else -> return columns
        }
    }
    return columns
}

/**
 * The indent a wrapped line's continuation takes: the line's own [columns] of leading blanks, so it hangs under its
 * first character of text and not under the margin, where it reads as the next line of the file.
 */
internal fun rvHang(columns: Int, space: TextUnit): TextIndent = if (columns == 0) TextIndent.None else TextIndent(restLine = space * columns)

private const val TAB_COLUMNS = 4

/** The selection in [text] of [mark]'s byte span: where the field puts the cursor to open at it. */
internal fun rvSourceSelection(text: String, mark: RvSourceMark): TextRange = TextRange(rvUtf16Index(text, mark.start), rvUtf16Index(text, mark.end))

/**
 * The UTF-16 index in [text] of the zero-based UTF-8 byte offset [byte]: honk counts bytes, Compose counts UTF-16
 * units, and the two part at the first character outside ASCII. A byte inside a character lands on that character's
 * start; an offset past the end lands at the end.
 */
internal fun rvUtf16Index(text: String, byte: Int): Int {
    var bytes = 0
    var i = 0
    while (i < text.length) {
        val point = text.codePointAt(i)
        bytes += utf8Length(point)
        if (bytes > byte) return i
        i += Character.charCount(point)
    }
    return text.length
}

private fun utf8Length(point: Int) = when {
    point < UTF8_ONE -> 1
    point < UTF8_TWO -> 2
    point < UTF8_THREE -> 3
    else -> 4
}

/** The UTF-16 start of each line of [text]: 0, then the index after each line feed. */
private fun lineStarts(text: String): IntArray {
    val starts = ArrayList<Int>().apply { add(0) }
    text.forEachIndexed { i, c -> if (c == '\n') starts.add(i + 1) }
    return starts.toIntArray()
}

/** The zero-based line of [lines] that holds UTF-16 index [index]. */
private fun lineOf(lines: IntArray, index: Int): Int {
    val found = lines.binarySearch(index)
    return if (found >= 0) found else -found - 2
}

/** The first code points that take two, three and four bytes in UTF-8. */
private const val UTF8_ONE = 0x80
private const val UTF8_TWO = 0x800
private const val UTF8_THREE = 0x10000
private const val NINE = "9"
private const val VERBATIM = "calt 0, liga 0"
