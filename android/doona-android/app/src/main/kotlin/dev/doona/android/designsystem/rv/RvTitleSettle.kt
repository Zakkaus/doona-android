package dev.doona.android.designsystem.rv

import androidx.compose.animation.core.animate
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlin.math.roundToInt

/** [RvTitleSettle] for the page that scrolls [scroll] under a bar whose controls end [barBottom] px down the window. */
@Composable
internal fun rememberRvTitleSettle(scroll: ScrollState, barBottom: Int): RvTitleSettle {
    val fling = ScrollableDefaults.flingBehavior()
    val motion = rememberUpdatedState(Rv.motion)
    return remember(scroll, barBottom, fling) { RvTitleSettle(scroll, barBottom, fling) { motion.value } }
}

/**
 * The page's [fling], after which a large title left partly collapsed settles at the nearer end: the page's top, or the
 * title's bottom edge at the bar's, where [RvScrollPage]'s collapse is complete. A page too short to scroll that far has
 * its own end in the latter's place. Only a finger's scroll settles; a field brought into view stays where it was put.
 * [title] goes on the title block.
 */
@Stable
internal class RvTitleSettle(
    private val scroll: ScrollState,
    barBottom: Int,
    private val fling: FlingBehavior,
    private val motion: () -> RvMotionScale,
) : FlingBehavior {
    /** The scroll at which the title is fully collapsed; 0 on a page without one. */
    private var collapsed = 0

    val title: Modifier = Modifier.onGloballyPositioned {
        // Unclipped, unlike boundsInWindow, so it holds with the title scrolled away.
        collapsed = scroll.value + (it.positionInWindow().y + it.size.height).roundToInt() - barBottom
    }

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val left = with(fling) { performFling(initialVelocity) }
        val from = scroll.value
        if (from >= collapsed) return left
        val end = minOf(collapsed, scroll.maxValue)
        val to = if (from * 2 < end) 0 else end
        var at = from.toFloat()
        animate(at, to.toFloat(), animationSpec = motion().settle(RvMotion.SNAP_MS, RvMotion.REST_PX)) { value, _ -> at += scrollBy(value - at) }
        return left
    }
}
