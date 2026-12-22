package dev.doona.android.feature.stats

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvFigure
import dev.doona.android.designsystem.rv.RvSpanText
import dev.doona.android.designsystem.rv.RvValueFade
import dev.doona.android.designsystem.rv.scripted

/**
 * A card's figure: the number in [style], its unit in [unitStyle] on the same baseline. A new figure shown (the bytes as
 * they grow, another range's) cross-fades over the old one ([RvValueFade]).
 */
@Composable
internal fun RvStatsFigure(figure: RvFigure, style: TextStyle = Rv.type.cardValue, unitStyle: TextStyle = Rv.type.cardUnit) {
    RvValueFade(figure.whole to figure.unit, Alignment.TopStart) { (whole, unit) ->
        val text = buildAnnotatedString {
            append(style.scripted(whole))
            withStyle(unitStyle.toSpanStyle()) { append(unitStyle.scripted(unit)) }
        }
        RvSpanText(text, style.copy(color = Rv.colors.text), maxLines = 1)
    }
}
