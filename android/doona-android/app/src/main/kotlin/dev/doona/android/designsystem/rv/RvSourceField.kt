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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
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

/** A jump to the selection [at]; [count] tells one request from the last, so the same hit can be asked for again. */
@Immutable
internal data class RvReveal(val count: Int, val at: TextRange)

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
    revealRequest: RvReveal? = null,
) = RvSensitiveClipboard {
    val colors = Rv.colors
    val field = rememberSourceText(value)
    val current = field.value
    val text = current.text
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
    val labels = remember(numbers, colors, measurer) { LineLabels(measurer, numbers.copy(color = colors.textSecondary)) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val reveal = remember { BringIntoViewRequester() }
    RevealMoves(field, layout, shown.offsets, revealRequest, reveal)
    val source = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth()) {
        RvCard(Modifier.indication(source, rvFocusIndication(RoundedCornerShape(Rv.cardRadius)))) {
            BasicTextField(
                current,
                { field.edit(it, onValueChange) },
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
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                visualTransformation = SourceMarks(shown, space, inks, style),
                onTextLayout = { layout = it },
                interactionSource = source,
                cursorBrush = SolidColor(colors.positive),
                decorationBox = { inner ->
                    Row {
                        Spacer(Modifier.width(gutter + RvSpace.trailingGap))
                        Box(Modifier.weight(1f)) { inner() }
                    }
                },
            )
        }
        // The message of the mark the cursor stands on, as an editor shows it where the pointer rests.
        val here = ranges.indexOfFirst { current.standsOn(it) }
        if (here >= 0) RvFieldMessage(stringResource(R.string.rv_source_line, lineOf(lines, ranges[here].start) + 1, marks[here].message), keepWords = false)
    }
}

/**
 * Opening at a line, search and a diff row's jump set the selection from outside the field ([SourceText.moves], and
 * [request] for the same hit again), which does not scroll to it by itself; a tap or a keystroke in the field does not
 * move the page. The line goes to the upper third of the page, clear of the bar over its top and of whatever floats at
 * its foot: a span as tall as the page's part in the clear ([LocalRvClearPart]: under the bar, above the bottom action
 * and the keyboard while it is up; the window before the page is placed), starting as far above the line as the part's
 * top is above a third of the window, fills that part, which the page scrolls to show it all, so the line lands a third
 * of the window down. A selection at the very start is none (a file opened at no line) unless a new [request] asks for
 * it, as a jump to an empty first line does. A new request waits for the selection it asks for, which may come after it.
 */
@Composable
private fun RevealMoves(field: SourceText, layout: TextLayoutResult?, offsets: RvCodeOffsets, request: RvReveal?, reveal: BringIntoViewRequester) {
    val window = LocalWindowInfo.current.containerSize.height
    val clear = LocalRvClearPart.current
    // The last request scrolled to: one still unanswered stays so if the move it came with restarts the scroll.
    var answered by remember { mutableStateOf(request) }
    LaunchedEffect(field.moves, layout != null, request) {
        val result = layout ?: return@LaunchedEffect
        val selection = field.value.selection
        val waiting = if (request == null || request == answered) selection == TextRange.Zero else selection != request.at
        if (waiting) return@LaunchedEffect
        val index = offsets.originalToTransformed(selection.min)
        if (index <= result.layoutInput.text.length) {
            val cursor = result.getCursorRect(index)
            val part = clear?.invoke()?.takeIf { it.endInclusive > it.start } ?: 0f..window.toFloat()
            val top = cursor.top - (window / REVEAL_THIRD - part.start).coerceAtLeast(0f)
            reveal.bringIntoView(Rect(cursor.left, top, cursor.right, top + part.endInclusive - part.start))
            answered = request
        }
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
 * Each line's number measured in [style], once: a line added or removed measures the one number the gutter gains and
 * keeps the rest, where measuring them all for each new count took a 2,000-line file 2,000 measures per feed typed.
 */
private class LineLabels(private val measurer: TextMeasurer, private val style: TextStyle) {
    private val measured = ArrayList<TextLayoutResult>()

    /** The zero-based [line]'s number. */
    operator fun get(line: Int): TextLayoutResult {
        while (measured.size <= line) measured += measurer.measure((measured.size + 1).toString(), style)
        return measured[line]
    }
}

/**
 * Where each line's measured number ([labels], a line holding a mark in the marked ink) is drawn: ending at [right] and
 * on the baseline of the line's first row in [layout] (a row with CJK in Noto sits lower in its line box), so a
 * wrapped line keeps one number.
 */
private fun placeLineNumbers(layout: TextLayoutResult, lines: LineAnchors, labels: LineLabels, right: Float): List<Pair<TextLayoutResult, Offset>> =
    lines.starts.mapIndexed { line, start ->
        val number = labels[line]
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
 * long token, each token in its role's ink ([addCode]), and each line hanging by its indent ([rvHang]; [space] is one
 * blank's width). A paragraph's indent holds for every line in it (the platform starts each line feed's line as a
 * paragraph of its own within it), so a run of lines with one indent is one paragraph, and a blank line joins the run it
 * stands in. A paragraph that ends in a line feed shows an empty line after it, so the feed that ends a run is drawn as
 * a word joiner, which has no width and keeps its offset; a text that ends in a feed gets one more joiner for its last,
 * empty line. [RvCodeOffsets] maps the cursor past the inserted breaks.
 *
 * A paragraph per line made a 2,000-line file 2,000 paragraphs, each laid out apart and each sorting every token's
 * colour out of the whole file's, again on every key; a run per indent makes them as many as the indent changes.
 *
 * A visual transformation, not an output transformation: this builds the shown text once, in time linear in the file,
 * and the field copies and cuts its own value. An output transformation puts each break and feed into a buffer, one
 * edit each, and each edit away from the last copies the whole file (Compose 1.13's gap buffer), so a 2,000-line
 * file took seconds per key; and the field copied the shown text, its feeds word joiners, which pasted as one line.
 */
private data class SourceMarks(val shown: RvCodeShown, val space: TextUnit, val inks: RvCodeColors, val style: TextStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val source = text.text
        val view = if (shown.source == source) shown else RvCodeShown(source)
        val at = view.offsets::originalToTransformed
        val closed = source.endsWith('\n')
        val total = source.length + if (closed) 1 else 0
        val runs = hangRuns(source, total)
        val chars = CharArray(view.text.length + if (closed) 1 else 0)
        view.text.toCharArray(chars)
        if (closed) chars[chars.lastIndex] = LINE_END
        // Each run but the last ends in the feed of its last line.
        for (k in 0 until runs.size - 1) chars[at(runs[k].end - 1)] = LINE_END
        val drawn = buildAnnotatedString {
            append(style.scripted(String(chars)))
            addCode(view, inks)
            runs.forEach { addStyle(ParagraphStyle(textIndent = rvHang(it.columns, space)), at(it.start), at(it.end)) }
        }
        return TransformedText(drawn, view.offsets)
    }
}

/** A run of lines of the source from [start] until [end] (after its last line's feed) that hang by the same [columns]. */
private class HangRun(val start: Int, val end: Int, val columns: Int)

/**
 * The runs of [source]'s lines with one indent, up to [total] (the source's length, and one more for a text that ends in
 * a feed: its last, empty line). A line of blanks alone wraps nowhere and joins the run it stands in.
 */
private fun hangRuns(source: String, total: Int): List<HangRun> {
    val runs = ArrayList<HangRun>()
    var start = 0
    var columns = 0
    var from = 0
    while (from < total) {
        val end = source.indexOf('\n', from).let { if (it < 0 || it + 1 >= total) total else it + 1 }
        val hang = rvBlankColumns(source, from, end.coerceAtMost(source.length))
        if (hang >= 0 && hang != columns) {
            if (from > start) runs += HangRun(start, from, columns)
            start = from
            columns = hang
        }
        from = end
    }
    if (total > start) runs += HangRun(start, total, columns)
    return runs
}

/**
 * The field's value for a [TextFieldValue] its caller owns: an edit or a move of the cursor shows at once and goes to
 * the caller, and a value the caller sets (opening at a line, search, a diff row's jump) goes into the field and counts
 * in [moves]. The caller's value comes back a composition or more late (a ViewModel's state, collected), so a value the
 * field handed it and it has not echoed yet ([sent]) is an echo, not a value it set: taken for one, it put back the text
 * of a few keys before and dropped the keys typed since (`abcdefghij` typed fast became `abegj`).
 */
@Stable
private class SourceText(initial: TextFieldValue) {
    /** What the field shows. */
    var value by mutableStateOf(initial)
        private set

    /** The caller's value as the field last saw it. */
    private var caller = initial

    /** The values handed to the caller that it has not echoed yet, oldest first. */
    private val sent = ArrayDeque<TextFieldValue>()

    /** How many values the caller set since the field opened, at the value it opened with. */
    var moves by mutableIntStateOf(0)
        private set

    /** A change the user made in the field: shown at once and handed to the caller. */
    fun edit(new: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
        if (new == value) return
        value = new
        if (sent.size == SENT_MAX) sent.removeFirst()
        sent.addLast(new)
        onChange(new)
    }

    /** The caller's [given] value after a composition: one it set goes into the field. */
    fun follow(given: TextFieldValue) {
        if (given == caller) return
        caller = given
        val echo = sent.indexOf(given)
        if (echo >= 0) {
            repeat(echo + 1) { sent.removeFirst() }
            return
        }
        sent.clear()
        if (given == value) return
        value = given
        moves++
    }
}

/** [SourceText] for the caller's [value], which it follows after each composition. */
@Composable
private fun rememberSourceText(value: TextFieldValue): SourceText {
    val text = remember { SourceText(value) }
    SideEffect { text.follow(value) }
    return text
}

private const val LINE_END = '\u2060'

/** How many values handed to the caller a field waits on for their echo: a caller that drops values does not grow it. */
internal const val SENT_MAX = 32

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

/**
 * How many columns of blanks the line of [text] from [from] until [end] begins with: a space is one, a tab four; -1 for
 * a line of blanks alone, which has no indent of its own.
 */
internal fun rvBlankColumns(text: CharSequence, from: Int = 0, end: Int = text.length): Int {
    var columns = 0
    for (i in from until end) {
        columns += when (text[i]) {
            ' ' -> 1
            '\t' -> TAB_COLUMNS
            '\n' -> return -1
            else -> return columns
        }
    }
    return -1
}

/**
 * The indent a wrapped line's continuation takes: the line's own [columns] of leading blanks, so it hangs under its
 * first character of text and not under the margin, where it reads as the next line of the file.
 */
internal fun rvHang(columns: Int, space: TextUnit): TextIndent = if (columns == 0) TextIndent.None else TextIndent(restLine = space * columns)

private const val TAB_COLUMNS = 4

/** Whether the cursor is on [span], where the field shows the span's message. */
internal fun TextFieldValue.standsOn(span: TextRange): Boolean = selection.collapsed && selection.start in span.start..span.end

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
