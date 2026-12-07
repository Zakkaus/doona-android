package dev.doona.android.designsystem.rv

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import kotlinx.coroutines.flow.collectLatest

/** What a [RvScrollPage] keeps round a text field it brings into view, besides [LocalRvClearPart]. */
internal interface RvFieldRoom {
    /** The px to keep over and under a part [shown] px tall whose pill starts [above] px down it. */
    fun around(shown: Float, above: Float): Pair<Float, Float>

    /** The focused field's pill is [pill] px tall; 0 once it has lost the focus. */
    fun focused(pill: Int)
}

internal val LocalRvFieldRoom = staticCompositionLocalOf<RvFieldRoom?> { null }

/** A field's modifiers for [rememberRvFieldInView]: [field] on the whole of it, [box] on its pill. */
@Stable
internal class RvFieldInView(val field: Modifier, val box: Modifier)

/**
 * Brings a field up whole rather than its cursor's line alone (LAYOUT-RULES A2): in a page with a clear part
 * ([LocalRvClearPart]), what the field or its cursor asks to show becomes label, pill and message; where that is too
 * tall, label and pill; where that is too, the pill, its label going under the bar. A pill taller than the clear part
 * leaves the request as it is, so the cursor stays in view. The part shown also keeps [LocalRvFieldRoom] round it: its
 * pill clear of the bar's strip and fade, then the gap over the keyboard.
 */
@Composable
internal fun rememberRvFieldInView(focused: Boolean): RvFieldInView {
    val clear = LocalRvClearPart.current
    val room = LocalRvFieldRoom.current
    val pill = remember { RvPlacedPill() }
    val ask = remember { BringIntoViewRequester() }
    // The keyboard rises after focus has asked, so a focused field asks again whenever the clear part changes.
    if (focused && clear != null) {
        LaunchedEffect(clear) {
            snapshotFlow { clear() }.collectLatest { part ->
                withFrameNanos {} // the page is laid out for the new part
                val height = pill.at?.takeIf { it.isAttached }?.size?.height ?: return@collectLatest
                room?.focused(height)
                if (height <= part.endInclusive - part.start) ask.bringIntoView()
            }
        }
        DisposableEffect(room) { onDispose { room?.focused(0) } }
    }
    return remember(clear, room) { RvFieldInView(RvFieldInViewElement(clear, room, pill), Modifier.onPlaced { pill.at = it }.bringIntoViewRequester(ask)) }
}

private class RvPlacedPill {
    var at: LayoutCoordinates? = null
}

private data class RvFieldInViewElement(
    val clear: (() -> ClosedFloatingPointRange<Float>)?,
    val room: RvFieldRoom?,
    val pill: RvPlacedPill,
) : ModifierNodeElement<RvFieldInViewNode>() {
    override fun create() = RvFieldInViewNode(clear, room, pill)

    override fun update(node: RvFieldInViewNode) {
        node.clear = clear
        node.room = room
        node.pill = pill
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "rvFieldInView"
    }
}

private class RvFieldInViewNode(var clear: (() -> ClosedFloatingPointRange<Float>)?, var room: RvFieldRoom?, var pill: RvPlacedPill) :
    Modifier.Node(),
    BringIntoViewModifierNode,
    LayoutAwareModifierNode {
    private var here: LayoutCoordinates? = null

    override fun onPlaced(coordinates: LayoutCoordinates) {
        here = coordinates
    }

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        bringIntoView { shown(childCoordinates, boundsProvider) }
    }

    /** What to show, in this node's px, for a request for [bounds] in [child]'s. */
    private fun shown(child: LayoutCoordinates, bounds: () -> Rect?): Rect? {
        val own = here?.takeIf { it.isAttached && child.isAttached } ?: return null
        val asked = bounds()?.translate(own.localPositionOf(child, Offset.Zero))
        val part = clear?.invoke() ?: return asked
        val box = pill.at?.takeIf { it.isAttached } ?: return asked
        val height = part.endInclusive - part.start
        val width = own.size.width.toFloat()
        val top = own.localPositionOf(box, Offset.Zero).y
        val bottom = top + box.size.height
        fun spaced(from: Float, to: Float): Rect {
            val (over, under) = room?.around(to - from, top - from) ?: (0f to 0f)
            return Rect(0f, from - over, width, to + under)
        }
        return when {
            own.size.height <= height -> spaced(0f, own.size.height.toFloat())
            bottom <= height -> spaced(0f, bottom)
            box.size.height <= height -> spaced(top, bottom)
            else -> asked
        }
    }
}
