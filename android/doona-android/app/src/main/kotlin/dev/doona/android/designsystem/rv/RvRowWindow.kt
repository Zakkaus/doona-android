package dev.doona.android.designsystem.rv

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

/**
 * A page's `verticalScroll` ([scroll]) in a window [height] px tall, for the long lists in it, which compose only the rows
 * near what shows ([RvRowWindow]). [modifier] goes on the scrolling container, before its `verticalScroll`.
 */
@Stable
internal class RvViewport(val scroll: ScrollState) {
    var height by mutableIntStateOf(0)
    private val turns = Mutex()
    private var at: LayoutCoordinates? = null

    val modifier: Modifier = Modifier.onPlaced { at = it }

    /** How far down the scrolled content [part] starts; null before the page is placed. */
    fun topOf(part: LayoutCoordinates): Int? = at?.takeIf { it.isAttached && part.isAttached }?.let { scroll.value + it.localPositionOf(part, Offset.Zero).y.roundToInt() }

    /** Waits for a frame no other list of the page takes: what is composed ahead of need comes in one row a frame. */
    suspend fun turn() = turns.withLock { withFrameNanos {} }
}

/** The scroll a long list sits in; null outside a page, where a list composes every row. */
internal val LocalRvViewport = staticCompositionLocalOf<RvViewport?> { null }

@Composable
internal fun rememberRvViewport(scroll: ScrollState): RvViewport {
    val viewport = remember(scroll) { RvViewport(scroll) }
    viewport.height = LocalWindowInfo.current.containerSize.height
    return viewport
}

/**
 * Which rows of a long list ([RvItems]) are composed: those on the screen and [MARGIN] rows either side at once, and those
 * a window's height further one a frame ([RvViewport.turn]); the rest are room as tall as each was last measured, or as
 * the first row measured. Composed ahead and hidden ([LocalRvShown]) every row comes in one a frame. A page with every row
 * composed measured 432 ms of the UI thread at 259 rows on the phone, and 25 to 40 ms each frame that added a row to 500.
 *
 * The list's place on the page comes from [rvRowsTop]; before that it is taken to start [before] rows down the page. The
 * place and the heights are saved with the page, so it comes back where it was left. A lazy list cannot stand here: the
 * rows sit in a card among others on a page that scrolls as one, under folds and fades that measure them whole.
 */
@Stable
internal class RvRowWindow(private val viewport: RvViewport, private val shown: () -> Boolean, private var saved: IntArray? = null) {
    /** Every row is composed, and measured, as in a short list: one that can open into a long one, until it does. */
    var whole by mutableStateOf(false)

    private var top by mutableIntStateOf(UNPLACED)
    private val heights = HashMap<Any, Int>()
    private var keys: List<Any> = emptyList()
    private var look = 0
    private var guess = 0

    /** The height of a row not measured yet. */
    private var row = 1

    /** Changes when a row's known height does. */
    var version by mutableIntStateOf(0)
        private set

    /** The rows are [row] tall until one is measured; [look] is the width and type sizes the heights hold for. */
    fun attach(row: Int, before: Int, look: Int) {
        guess = before * row
        if (look == this.look) return
        val kept = saved?.takeIf { it[LOOK] == look }
        saved = kept
        heights.clear()
        top = kept?.get(TOP) ?: UNPLACED
        this.row = kept?.get(ROW) ?: row
        this.look = look
        version++
    }

    /** The list holds [keys], in order; saved heights are theirs when they are as many as were saved. */
    fun holds(keys: List<Any>) {
        this.keys = keys
        if (heights.isNotEmpty()) saved = null
        val heights = saved?.takeIf { it.size == HEIGHTS + keys.size } ?: return
        saved = null
        keys.forEachIndexed { i, key -> heights[HEIGHTS + i].let { if (it > 0) this.heights[key] = it } }
    }

    fun place(coordinates: LayoutCoordinates) {
        viewport.topOf(coordinates)?.let { top = it }
    }

    suspend fun turn() = viewport.turn()

    /** Whether the list starts above the window's foot. */
    fun onScreen(): Boolean = shown() && start() < viewport.scroll.value + viewport.height

    /** Each of [rows]' top in the list as it will stand at rest, then the list's height. */
    fun tops(rows: List<RvItemRow>): IntArray = Snapshot.withoutReadObservation {
        val tops = IntArray(rows.size + 1)
        rows.forEachIndexed { i, row -> tops[i + 1] = tops[i] + if (row.shown) height(row.key) else 0 }
        tops
    }

    /** The rows to compose of those at [tops]. */
    fun span(tops: IntArray): RvRowSpan {
        if (whole) return RvRowSpan(0 until tops.size - 1, IntRange.EMPTY)
        val view = viewport
        val from = view.scroll.value - start()
        // The first frame of a page composes no more than fills the window.
        val margin = if (top == UNPLACED) 0 else row * MARGIN
        val near = if (shown()) tops.rowsIn(from - margin, from + view.height + margin) else IntRange.EMPTY
        return RvRowSpan(near, tops.rowsIn(from - view.height, from + view.height * 2))
    }

    private fun start() = if (top == UNPLACED) guess else top

    fun height(key: Any): Int = heights[key] ?: row

    /**
     * [placed] are the rows measured now, of [rows]. A row first measured above what shows moves the page's scroll by what
     * its height was out, so what shows stays. [room] is how much of a row's height its place takes.
     */
    fun measured(rows: List<RvItemRow>, placed: Map<RvItemRow, Int>, room: (RvItemRow) -> Float) = Snapshot.withoutReadObservation {
        val guessed = row
        if (heights.isEmpty()) placed.entries.firstOrNull { (it, height) -> height > 0 && room(it) == 1f }?.let { row = it.value }
        val above = if (top == UNPLACED) 0 else viewport.scroll.value - top
        var changed = row != guessed
        var out = 0
        var y = 0
        rows.forEach { it ->
            val known = height(it.key)
            val now = placed[it]
            y += now ?: (known * room(it)).roundToInt()
            if (now == null || !it.shown || room(it) != 1f) return@forEach
            if (now != known) changed = true
            if (!it.measured && y <= above) out += now - known
            it.measured = true
            heights[it.key] = now
        }
        if (changed) version++
        if (out != 0) viewport.scroll.dispatchRawDelta(out.toFloat())
    }

    /** Fills [tops] and [heights] with the first [count] rows' of a list keyed by place. */
    fun measure(count: Int, tops: FloatArray, heights: FloatArray) {
        var y = 0f
        for (i in 0 until count) {
            tops[i] = y
            heights[i] = height(i).toFloat()
            y += heights[i]
        }
    }

    /** The row at [from] of a list keyed by place moves to [to], and its height with it. */
    fun moved(from: Int, to: Int) {
        val rows = keys.indices.mapTo(mutableListOf()) { heights[it] }
        if (from !in rows.indices || to !in rows.indices) return
        rows.add(to, rows.removeAt(from))
        rows.forEachIndexed { i, height -> if (height == null) heights.remove(i) else heights[i] = height }
        version++
    }

    private fun save() = saved?.takeIf { heights.isEmpty() } ?: (intArrayOf(look, row, top) + keys.map { heights[it] ?: 0 })

    companion object {
        /** Rows past either edge of the window composed with those in it. */
        private const val MARGIN = 2
        private const val UNPLACED = Int.MIN_VALUE

        private const val LOOK = 0
        private const val ROW = 1
        private const val TOP = 2
        private const val HEIGHTS = 3

        fun saver(viewport: RvViewport, shown: () -> Boolean) = Saver<RvRowWindow, IntArray>(save = { it.save() }, restore = { RvRowWindow(viewport, shown, it) })
    }
}

/** The rows of a list to compose: [near] at once, [reach] one a frame. */
internal data class RvRowSpan(val near: IntRange, val reach: IntRange)

/** A long list's [RvRowWindow], about [before] rows down the page; null outside a page. [whole] as [RvRowWindow.whole]. */
@Composable
internal fun rememberRvRowWindow(before: Int = 0, whole: Boolean = false): RvRowWindow? {
    val viewport = LocalRvViewport.current ?: return null
    val shown = LocalRvShown.current
    val density = LocalDensity.current
    val width = LocalWindowInfo.current.containerSize.width
    val window = rememberSaveable(viewport, shown, saver = RvRowWindow.saver(viewport, shown)) { RvRowWindow(viewport, shown) }
    window.whole = whole
    window.attach(with(density) { RvSize.rowTwoLine.roundToPx() }, before, listOf(width, density.density, density.fontScale).hashCode())
    return window
}

/** Where [window]'s list starts: on the list, or on what holds it and stands still while it folds or grows. */
internal fun Modifier.rvRowsTop(window: RvRowWindow?): Modifier = if (window == null) this else onGloballyPositioned(window::place)

/** Whether a section of a page's lists is composed: with what fills the window, or in its turn, one a frame. */
@Composable
internal fun rvDue(window: RvRowWindow?): Boolean {
    if (window == null) return true
    var due by remember(window) { mutableStateOf(false) }
    val onScreen by remember(window) { derivedStateOf { window.onScreen() } }
    if (!due) {
        LaunchedEffect(window) {
            window.turn()
            due = true
        }
    }
    return due || onScreen
}

/** The rows of [list] that [window] has composed. */
@Stable
internal class RvWindowedRows(val window: RvRowWindow, private val list: RvItemList<*>) {
    private val tops by derivedStateOf {
        list.changes
        window.version
        window.tops(list.rows)
    }
    private val span by derivedStateOf { window.span(tops) }

    /** Counts the rows let in ahead of need, plain flags of theirs. */
    private var ahead by mutableIntStateOf(0)

    /**
     * Whether [row], at [index], is composed. One [held] (dragged), focused, or leaving where it was seen stays. The
     * plain flag comes first: a row that is not composed has none of its states read.
     */
    fun composes(index: Int, row: RvItemRow, held: Boolean): Boolean {
        ahead
        if (row.leavesUnseen) return false
        val span = span
        return index in span.near || held || (row.composed && (row.focused || !row.shown || index in span.reach || list.wave != null))
    }

    /** Of [rows], about to be the list's, those that show. */
    fun near(rows: List<RvItemRow>): IntRange = Snapshot.withoutReadObservation { window.span(window.tops(rows)).near }

    /** Lets in the rows about to show, one a frame, the ones below first. */
    suspend fun fill() {
        while (true) {
            snapshotFlow { next() }.first { it != null }
            window.turn()
            next()?.let { it.composed = true }
            ahead++
        }
    }

    private fun next(): RvItemRow? {
        ahead
        val rows = list.rows
        val (near, reach) = span
        if (reach.isEmpty()) return null
        val first = if (near.isEmpty()) reach.first else near.first
        fun waits(i: Int) = rows.getOrNull(i)?.takeIf { !it.composed && !it.leavesUnseen }
        return (first..reach.last).firstNotNullOfOrNull(::waits) ?: (first downTo reach.first).firstNotNullOfOrNull(::waits)
    }
}

/**
 * Lays out the list's [rows] one under another, those composed (each [layoutId]'s) and the room of those not: whole,
 * unless the row comes or goes unseen. [share] is asked only of those that can have one, as it reads the row's animation.
 */
internal fun MeasureScope.rvWindowedStack(measurables: List<Measurable>, constraints: Constraints, rows: List<RvItemRow>, window: RvRowWindow, share: (RvItemRow) -> Float): MeasureResult {
    val own = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
    val placeables = measurables.associate { it.layoutId as RvItemRow to it.measure(own) }
    val room = { row: RvItemRow -> if (row in placeables || row.unseen) share(row) else 1f }
    window.measured(rows, placeables.mapValues { it.value.height }, room)
    var y = 0
    val tops = rows.map { row -> y.also { y += placeables[row]?.height ?: (window.height(row.key) * room(row)).roundToInt() } }
    return layout(constraints.maxWidth, constraints.constrainHeight(y)) {
        rows.forEachIndexed { i, row -> placeables[row]?.place(0, tops[i]) }
    }
}

/** The rows of these tops (one a row, then the foot) that stand between [from] and [to]. */
private fun IntArray.rowsIn(from: Int, to: Int): IntRange {
    var first = 0
    while (first < lastIndex && this[first + 1] <= from) first++
    var next = first
    while (next < lastIndex && this[next] < to) next++
    return first until next
}
