package dev.doona.android.designsystem.rv

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * A colour to pick, as 主題's mode discs (Revolut's Theme preview): a 36 dp disc of [color] in a 48 dp target, with the
 * pictures' hairline ring ([RvColors.flagRing]) so a disc of the page's own colour still shows; the [selected] one has a
 * ring of the text colour round it, a gap apart, fading in and out. A [split] disc is [color] on its left half and
 * [split] on its right, as 跟隨系統's dark and light. The screen reader hears [name]; while not [enabled] it takes no press
 * (the row dims it).
 */
@Composable
internal fun RvColorChoice(color: Color, name: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, split: Color? = null) {
    Box(
        modifier
            .size(RvSize.touch)
            .rvPressSelect(CircleShape, selected, onClick, enabled)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        // The ring fades in and out as the switch turns colour ([RvSpring.Fast], effects).
        val ink = Rv.colors.text
        val ring by animateColorAsState(if (selected) ink else ink.copy(alpha = 0f), Rv.motion.effects(RvSpring.Fast), label = "accent ring") // literal: the ring fades out to transparent
        Box(Modifier.size(RvSettingsSize.accentRing).then(if (ring.alpha > 0f) Modifier.border(RvSettingsSize.accentRingStroke, ring, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
            val fill = split?.let { Modifier.background(Brush.horizontalGradient(0.5f to color, 0.5f to it)) } ?: Modifier.background(color)
            Box(Modifier.size(RvSettingsSize.accentDisc).clip(CircleShape).then(fill).border(RvChrome.ring, Rv.colors.flagRing, CircleShape))
        }
    }
}
