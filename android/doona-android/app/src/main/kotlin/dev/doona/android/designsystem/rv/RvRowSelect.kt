package dev.doona.android.designsystem.rv

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

/**
 * A radio row's choice: the whole row selects it, with [rvRowPress]'s highlight and a tick on a new choice; while not
 * [enabled] it takes no press. With [onLongClick] a long press runs that and chooses nothing, where it would otherwise
 * release as a tap.
 */
@Composable
internal fun Modifier.rvRowSelect(selected: Boolean, onClick: () -> Unit, enabled: Boolean = true, onLongClick: (() -> Unit)? = null): Modifier {
    val haptic = LocalHapticFeedback.current
    val choose = {
        if (!selected) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        onClick()
    }
    return if (onLongClick == null) {
        selectable(selected, enabled = enabled, interactionSource = null, indication = rvRowIndication(), role = Role.RadioButton, onClick = choose)
    } else {
        combinedClickable(interactionSource = null, indication = rvRowIndication(), enabled = enabled, role = Role.RadioButton, onLongClick = onLongClick, onClick = choose)
            .semantics { this.selected = selected }
    }
}
