package dev.doona.android.designsystem.rv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState

/** One chip of [RvFilterChipRow]. With no menu items, the chip is disabled. */
@Immutable
internal class RvChipPick(val label: String, val items: List<RvMenuItem> = emptyList())

/** An on or off filter beside [RvFilterChipRow]'s end chip: a tap flips it, and while [on] a check stands before [label]. */
@Immutable
internal class RvChipToggle(val label: String, val on: Boolean, val onToggle: () -> Unit)

/**
 * Analytics' two chips under a title or a search: the subscription at the start, the order at the end. The 節點 page and
 * a policy group's page list nodes the same way and share this row. When the controls do not fit together, the end chip
 * moves to the next line instead of being cut off, with the [toggle] that stands after it.
 */
@Composable
internal fun RvFilterChipRow(start: RvChipPick, end: RvChipPick, modifier: Modifier = Modifier, toggle: RvChipToggle? = null) {
    val lines = Arrangement.spacedBy(RvChrome.buttonGap)
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = lines) {
        Chip(start)
        if (toggle == null) {
            Chip(end)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RvChrome.buttonGap), verticalArrangement = lines) {
                Chip(end)
                ToggleChip(toggle)
            }
        }
    }
}

@Composable
private fun Chip(pick: RvChipPick) {
    RvMenuAnchor(pick.items) { open, actions -> RvFilterChip(pick.label, open, actions) }
}

/** [RvFilterChip]'s pill with no menu and so no chevron; the check marks it on, as on a chosen range chip. */
@Composable
private fun ToggleChip(toggle: RvChipToggle) {
    val size = RvControlSize
    val fill = Modifier.clip(CircleShape).background(Rv.colors.segmentTrack)
    Row(
        Modifier
            .heightIn(min = size.chip)
            .rvPress(CircleShape, Role.Checkbox, toggle.onToggle, fill = fill)
            .semantics { toggleableState = ToggleableState(toggle.on) }
            .padding(horizontal = size.chipStart, vertical = RvSpace.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) { RvChoiceLabel(toggle.label, toggle.on, Rv.type.rowTitle, Rv.type.rowTitle, Rv.colors.text) }
}
