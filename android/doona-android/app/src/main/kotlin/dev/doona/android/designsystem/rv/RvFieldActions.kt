package dev.doona.android.designsystem.rv

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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

/**
 * A field's [label] over a field drawn without one, with [actions] ([RvTextAction]s) at the line's end. The line keeps
 * the label's height, so [RvSpace.noteGap] under it is a labelled field's gap; the actions' targets reach past it, as
 * [RvEndMark]'s does. Actions that do not fit beside the label (a large font) take a line of their own, still at the end.
 */
@Composable
internal fun RvFieldLabelRow(label: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    val line = with(LocalDensity.current) { Rv.type.rowSub.lineHeight.toDp() }
    FlowRow(modifier.fillMaxWidth()) {
        RvText(label, Rv.type.rowSub, Modifier.padding(start = RvSpace.rowPadding), color = Rv.colors.textSecondary)
        Row(Modifier.weight(1f).height(line), Arrangement.End, Alignment.CenterVertically, actions)
    }
}

/** A text action with an optional leading [icon]. Disabled, it is at [RvAlpha.DISABLED] and takes no tap. */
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
            .then(if (icon == null) Modifier.heightIn(min = RvSize.touch) else Modifier.requiredHeight(RvSize.touch))
            .graphicsLayer { alpha = if (enabled) 1f else RvAlpha.DISABLED }
            .then(press)
            .padding(horizontal = RvSpace.rowPadding),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null) RvText(text, Rv.type.action, color = Rv.colors.textSecondary) else RvInline(icon, text, Rv.colors.text, Rv.type.action)
    }
}
