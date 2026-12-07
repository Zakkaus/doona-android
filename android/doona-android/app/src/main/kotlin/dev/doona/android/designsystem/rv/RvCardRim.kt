package dev.doona.android.designsystem.rv

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * A card's outline where its fill is the page's black ([RvColors.cardRim]), over its content; nothing in any other look.
 * A card laid one row at a time draws one outline around the group: each row its sides, the [first] the top and the
 * [last] the bottom.
 */
@Composable
internal fun Modifier.rvCardRim(first: Boolean = true, last: Boolean = true): Modifier {
    val colour = Rv.colors.cardRim ?: return this
    val radius = Rv.cardRadius
    return drawWithContent {
        drawContent()
        val width = RvChrome.navRim.toPx()
        val corner = radius.toPx()
        // An end this row does not have lies past its bounds, where the clip cuts it away.
        val top = if (first) 0f else -(corner + width)
        val bottom = if (last) size.height else size.height + corner + width
        clipRect {
            drawRoundRect(colour, Offset(width / 2, top + width / 2), Size(size.width - width, bottom - top - width), CornerRadius(corner - width / 2), style = Stroke(width))
        }
    }
}
