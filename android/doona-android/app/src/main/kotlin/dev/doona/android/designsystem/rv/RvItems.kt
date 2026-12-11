package dev.doona.android.designsystem.rv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.zIndex
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * [items], each keyed by [key], one under another [gap] apart, that come, go and move instead of jumping. A row new since
 * the last change grows to its height over [RvMotion.ITEM_MS], its content sliding in with the growing edge, rows arriving
 * together [RvMotion.STAGGER_MS] apart (the first [RvMotion.STAGGER_ROWS], then together); a row gone shrinks where it
 * stood, its content riding the edge up, and leaves the list when it has. A leaving row's content fades out in
 * [RvMotion.ITEM_OUT_MS] and an arriving one's only after that, so text never sits over text. When the rows that stay
 * change order, each moves to its new place ([rvMoves]). The gap next to a row grows and shrinks with it, so a row coming
 * or going never leaves a gap behind or doubles one: put the rows' gap here, not in the parent's arrangement. A row
 * leaving takes no touch ([rvNoTouch]), and is drawn with the item it last had. [empty], if
 * given, stands in for the rows while there are none, and comes and goes as a row does. The rows shown first stand at
 * rest, so a page opens and renders as it always did; at animator scale 0 every change is immediate.
 *
 * Rows the user drags into a new order ([reorder], each row's content taking [rvReorder]) take that order in the frame
 * the dragged row lands, as [RvReorderState] needs, and do not move again: the drag has shown the move. The held row's
 * box draws over the others.
 *
 * A list that can be long is given its [window], and composes only the rows near what shows; a row coming or going
 * where it is not seen takes or gives up its room with the others, in [RvMotion.ITEM_MS]. With [folds], the keys of
 * every row a search leaves or shows, rows come and go as [RvFold]s, all at once in [RvMotion.MOVE_MS], and one that
 * was not among them, or no longer is, comes or goes with no motion.
 */
@Composable
internal fun <T> RvItems(
    items: List<T>,
    key: (T) -> Any,
    gap: Dp = RvSpace.none,
    empty: (@Composable () -> Unit)? = null,
    reorder: RvReorderState? = null,
    window: RvRowWindow? = null,
    folds: Set<Any>? = null,
    content: @Composable (T) -> Unit,
) {
    require(window == null || gap == RvSpace.none) { "a long list's rows have no gap" }
    val motion = Rv.motion
    val list = remember { RvItemList(items, key, empty != null, folds) }
    val windowed = remember(window) { window?.let { RvWindowedRows(it, list) } }
    if (windowed != null) {
        remember(items, windowed) { items.map(key).also(windowed.window::holds) }
        LaunchedEffect(windowed) { windowed.fill() }
        list.wave?.let { wave ->
            LaunchedEffect(wave) {
                wave.animateTo(1f, motion.tween(if (folds != null) RvMotion.MOVE_MS else RvMotion.ITEM_MS))
                list.land()
            }
        }
    }
    // Rows come and go after the frame that saw the change, never while composing; a row's own data is the latest.
    LaunchedEffect(items, empty != null, folds) { list.see(items, key, empty != null, windowed, folds) }
    val latest = items.associateBy(key)
    val keys = if (reorder == null) emptyList() else items.map(key)
    val places = keys.withIndex().associate { it.value to it.index }
    val rows = if (reorder == null) list.rows else list.rows.inOrderOf(keys)
    val reordered = list.reordered && reorder == null
    if (reordered) {
        LaunchedEffect(list.changes) {
            delay(RvMotion.MOVE_MS.toLong())
            list.settled()
        }
    }
    Layout(
        content = {
            rows.forEachIndexed { i, row ->
                val lifted = reorder != null && reorder.moving(places[row.key] ?: -1)
                if (windowed != null && !windowed.composes(i, row, lifted)) return@forEachIndexed
                key(row.key) {
                    if (windowed != null) {
                        DisposableEffect(row) {
                            row.composed = true
                            onDispose { row.hide() }
                        }
                    }
                    LaunchedEffect(row, row.shown) {
                        row.play(motion, folds != null)
                        if (!row.shown) list.drop(row)
                    }
                    val seen = if (windowed == null) Modifier else Modifier.layoutId(row).onFocusChanged { row.focused = it.hasFocus }
                    Box(seen.zIndex(if (lifted) LIFTED_Z else 0f).rvMoves(reordered).rvReveal({ list.share(row) }, { list.alpha(row) }).rvNoTouch(!row.shown)) {
                        if (row.key === RvItemList.EMPTY) {
                            empty?.invoke()
                        } else {
                            @Suppress("UNCHECKED_CAST")
                            content(latest[row.key] ?: row.item as T)
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        if (window != null) {
            // Read for its coming alone: it moves rows that are not composed, and [rows] can stay as it is.
            list.wave
            rvWindowedStack(measurables, constraints, rows, window, list::share)
        } else {
            rvStack(measurables, constraints, gap.roundToPx()) { rows.getOrNull(it)?.progress?.value ?: 1f }
        }
    }
}

/** A page's busy bar while [busy], over its cards: it comes and goes as a row does, with the gap under it, so the cards move instead of jumping. */
@Composable
internal fun RvBusySlot(busy: Boolean) {
    RvItems(if (busy) BUSY else emptyList(), { it }) {
        RvGutter(Modifier.padding(bottom = RvSpace.cardGap)) { RvBusy() }
    }
}

private val BUSY = listOf(Unit)

/**
 * A lazy item's coming, going and moving, as [RvItems]' rows: one leaving fades out in [RvMotion.ITEM_OUT_MS], one
 * arriving fades in after it, so text never sits over text, and one that stays moves to its new place in
 * [RvMotion.MOVE_MS], as a re-sorted list does ([rvMoves]). At animator scale 0 nothing animates, and an item under way
 * lands where it goes. A lazy list cannot hold [RvItems]; this is its form there.
 */
@Composable
internal fun LazyItemScope.rvItem(): Modifier {
    val motion = Rv.motion
    if (motion.instant) return Modifier
    return Modifier.animateItem(
        fadeInSpec = motion.tween(RvMotion.FADE_MS, RvMotion.Standard, RvMotion.ITEM_OUT_MS),
        placementSpec = motion.tween(RvMotion.MOVE_MS),
        fadeOutSpec = motion.tween(RvMotion.ITEM_OUT_MS, RvMotion.Accelerate),
    )
}

/**
 * [content] folding open while [visible] and away after: it fades in as it grows to its height over [RvMotion.MOVE_MS],
 * and fades out as it shrinks, as a node group or the apps under a policy do; at animator scale 0 at once.
 */
@Composable
internal fun RvFold(visible: Boolean, modifier: Modifier = Modifier, content: @Composable AnimatedVisibilityScope.() -> Unit) {
    val motion = Rv.motion
    val fade = motion.tween<Float>(RvMotion.MOVE_MS)
    val size = motion.tween<IntSize>(RvMotion.MOVE_MS)
    AnimatedVisibility(visible, modifier, enter = fadeIn(fade) + expandVertically(size), exit = fadeOut(fade) + shrinkVertically(size), content = content)
}

/**
 * Lays out [measurables] one under another: the gap before each is [gap] times how far it is shown and how far the
 * rows above it are, so a row at 0 has none on either side and the first row shown none above it.
 */
private fun MeasureScope.rvStack(measurables: List<Measurable>, constraints: Constraints, gap: Int, shown: (Int) -> Float): MeasureResult {
    val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)) }
    val tops = IntArray(placeables.size)
    var y = 0
    var above = 0f
    placeables.forEachIndexed { i, placeable ->
        val share = shown(i)
        if (i > 0) y += (gap * share * above).roundToInt()
        tops[i] = y
        y += placeable.height
        above = maxOf(above, share)
    }
    val width = maxOf(constraints.minWidth, placeables.maxOfOrNull { it.width } ?: 0)
    return layout(width, constraints.constrainHeight(y)) { placeables.forEachIndexed { i, it -> it.place(0, tops[i]) } }
}

/** These rows in the order of [keys] when that is only a new order of them, every one shown; else as they are. */
private fun List<RvItemRow>.inOrderOf(keys: List<Any>): List<RvItemRow> {
    val byKey = associateBy { it.key }
    return if (size == keys.size && all { it.shown } && keys.all { it in byKey }) keys.map(byKey::getValue) else this
}

/**
 * [progress] of its height shown, the content's foot on the shown part's foot (it slides in with the growing edge and out
 * with the shrinking one), the rest clipped, at [alpha]: a row growing in or shrinking out.
 */
private fun Modifier.rvReveal(progress: () -> Float, alpha: () -> Float): Modifier = graphicsLayer {
    this.alpha = alpha()
    clip = progress() < 1f
}.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val shown = (placeable.height * progress()).roundToInt()
    layout(placeable.width, shown) { placeable.place(0, shown - placeable.height) }
}

/**
 * A row [RvItems] shows: [item] under [key], [shown] while it is in the list, [order] among the rows that arrived with it,
 * how far its height is shown ([progress]) and how opaque its content is ([alpha]).
 */
@Stable
internal class RvItemRow(val key: Any, var item: Any?, shown: Boolean, val order: Int, private var at: Float) {
    var shown by mutableStateOf(shown)
    val progress: Animatable<Float, AnimationVector1D> by lazy(LazyThreadSafetyMode.NONE) { Animatable(at) }
    val alpha: Animatable<Float, AnimationVector1D> by lazy(LazyThreadSafetyMode.NONE) { Animatable(at) }

    /** In a long list: the row holds the focus. */
    var focused by mutableStateOf(false)

    /** In a long list: the row is composed, or let in to be. */
    var composed = false

    /** In a long list: its height has been measured since it was composed. */
    var measured = false

    /** In a long list: it comes or goes where it is not seen, with the list's [RvItemList.wave]. */
    var unseen = false
        set(value) {
            field = value
            if (value) at = 1f
        }

    val leavesUnseen: Boolean get() = unseen && !shown

    fun hide() {
        composed = false
        measured = false
    }

    /** Grows in or shrinks out, or with [folds] folds as [RvFold] does. */
    suspend fun play(motion: RvMotionScale, folds: Boolean) = coroutineScope {
        val target = if (shown) 1f else 0f
        if (progress.value == target && alpha.value == target) return@coroutineScope
        val delay = order.coerceAtMost(RvMotion.STAGGER_ROWS) * RvMotion.STAGGER_MS
        val fade = launch {
            val spec = when {
                folds -> motion.tween<Float>(RvMotion.MOVE_MS)
                shown -> motion.tween(RvMotion.FADE_MS, RvMotion.Standard, delay + RvMotion.ITEM_OUT_MS)
                else -> motion.tween(RvMotion.ITEM_OUT_MS, RvMotion.Accelerate)
            }
            alpha.animateTo(target, spec)
        }
        // Standard, not Emphasized: an arriving row grows evenly enough to be seen sliding in once its words show.
        val spec = when {
            folds -> motion.tween<Float>(RvMotion.MOVE_MS)
            shown -> motion.tween(RvMotion.ITEM_MS, RvMotion.Standard, delay)
            else -> motion.tween(RvMotion.ITEM_MS, RvMotion.Accelerate)
        }
        progress.animateTo(target, spec)
        fade.join()
    }
}

/** The rows [RvItems] shows for the last list it saw: those in it, in its order, and those leaving, where they stood. */
@Stable
internal class RvItemList<T>(items: List<T>, key: (T) -> Any, empty: Boolean, private var folds: Set<Any>?) {
    private var seen: List<T> = items
    private var seenEmpty = empty

    var rows by mutableStateOf(keys(items, key, empty).mapIndexed { i, k -> RvItemRow(k, items.getOrNull(i), true, 0, 1f) })
        private set

    /** Whether the last change moved rows that stayed. */
    var reordered by mutableStateOf(false)
        private set

    /** The rows that stayed are in their new places: what moves them from now on is not the list's order. */
    fun settled() {
        reordered = false
    }

    /** Counts the changes seen: a row that leaves in its place leaves [rows] as they are. */
    var changes by mutableIntStateOf(0)
        private set

    /** How far the rows coming and going unseen in the last change have come, 0 to 1; null once they have. */
    var wave by mutableStateOf<Animatable<Float, AnimationVector1D>?>(null)
        private set

    /** How much of [row]'s height shows. */
    fun share(row: RvItemRow): Float = wave?.value?.takeIf { row.unseen }?.let { if (row.shown) it else 1f - it } ?: row.progress.value

    /** How opaque [row] is. */
    fun alpha(row: RvItemRow): Float = wave?.value?.takeIf { row.unseen } ?: row.alpha.value

    /** The rows that were coming and going unseen are in their places, or gone. */
    fun land() {
        if (wave == null) return
        wave = null
        rows = rows.filterNot { it.leavesUnseen }
        rows.forEach { it.unseen = false }
        changes++
    }

    fun see(items: List<T>, key: (T) -> Any, empty: Boolean, window: RvWindowedRows?, folds: Set<Any>?) {
        val folded = this.folds
        this.folds = folds
        if (items == seen && empty == seenEmpty) return
        land()
        seen = items
        seenEmpty = empty
        val keys = keys(items, key, empty)
        val now = keys.toSet()
        val before = rows
        val byKey = before.associateBy { it.key }
        reordered = keys.filter { it in byKey } != before.filter { it.key in now && it.shown }.map { it.key }
        var arriving = 0
        // Each row that leaves stands under the row that stays it stood under, the first of them under none.
        val leaving = HashMap<Any?, MutableList<RvItemRow>>()
        var above: Any? = null
        before.forEach { row ->
            if (row.key in now) {
                above = row.key
            } else if (folds == null || row.key in folds) {
                row.shown = false
                leaving.getOrPut(above) { mutableListOf() } += row
            }
        }
        val result = leaving[null].orEmpty().toMutableList()
        keys.forEachIndexed { i, k ->
            val item = items.getOrNull(i)
            result += byKey[k]?.also {
                it.item = item
                it.shown = true
            } ?: RvItemRow(k, item, true, arriving++, if (folded != null && k !in folded) 1f else 0f)
            result += leaving[k].orEmpty()
        }
        if (window != null) {
            val near = window.near(result)
            result.forEachIndexed { i, row -> row.unseen = if (row.shown) row.key !in byKey && i !in near else !row.composed }
            if (result.any { it.unseen }) wave = Animatable(0f)
        }
        rows = result
        changes++
    }

    /** Takes [row] out once it has gone, unless it came back meanwhile. */
    fun drop(row: RvItemRow) {
        if (!row.shown) rows = rows - row
    }

    private fun keys(items: List<T>, key: (T) -> Any, empty: Boolean): List<Any> = if (items.isEmpty() && empty) listOf(EMPTY) else items.map(key)

    companion object {
        /** The key of the stand-in shown while there are no rows. */
        val EMPTY = Any()
    }
}
