package dev.doona.android.designsystem.rv

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

/**
 * A field's [label] over a field drawn without one, with [actions] ([RvTextAction]s) at the line's end. The line keeps
 * the label's height, so [RvSpace.noteGap] under it is a labelled field's gap; the actions' targets reach past it, as
 * [RvEndMark]'s does. Actions that do not fit beside the label (a large font) take a line of their own, still at the end,
 * and where that is too narrow for them all, further ones [RvSize.touch] apart, so that no two targets overlap.
 */
@Composable
internal fun RvFieldLabelRow(label: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    val line = labelLine()
    FlowRow(modifier.fillMaxWidth()) {
        RvText(label, Rv.type.rowSub, Modifier.padding(start = RvSpace.rowPadding), color = Rv.colors.textSecondary)
        // Its width on one line decides whether it goes beside the label: a FlowRow's own least width is its widest action's.
        FlowRow(
            Modifier.weight(1f).width(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.End,
            verticalArrangement = Arrangement.spacedBy(maxOf(RvSize.touch, line) - line),
        ) { actions() }
    }
}

/** The height of [RvFieldLabelRow]'s label, which each of its actions takes up. */
@Composable
private fun labelLine(): Dp = with(LocalDensity.current) { Rv.type.rowSub.lineHeight.toDp() }

/** A text action of [RvFieldLabelRow] with an optional leading [icon]. Disabled, it is at [RvAlpha.DISABLED] and takes no tap. */
@Composable
internal fun RvTextAction(@DrawableRes icon: Int?, text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val press = if (enabled) {
        Modifier.rvPress(CircleShape, Role.Button, onClick)
    } else {
        Modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            disabled()
        }
    }
    Box(
        Modifier
            .width(IntrinsicSize.Max)
            .height(labelLine())
            .requiredHeight(RvSize.touch)
            .graphicsLayer { alpha = if (enabled) 1f else RvAlpha.DISABLED }
            .then(press)
            .padding(horizontal = RvSpace.rowPadding),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null) RvText(text, Rv.type.action, color = Rv.colors.textSecondary) else RvInline(icon, text, Rv.colors.text, Rv.type.action)
    }
}
