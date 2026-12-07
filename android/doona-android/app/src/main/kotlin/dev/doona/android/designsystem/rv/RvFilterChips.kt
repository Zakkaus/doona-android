package dev.doona.android.designsystem.rv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier

/**
 * One chip of [RvFilterChipRow]. With no menu items, the chip is disabled. [filter] names a filter that is on in the
 * chip's menu: the chip then stands with a check, and a screen reader says the name.
 */
@Immutable
internal class RvChipPick(val label: String, val items: List<RvMenuItem> = emptyList(), val filter: String? = null)

/**
 * Analytics' two chips under a title or a search: the subscription at the start, the order at the end. The 節點 page and
 * a policy group's page list nodes the same way and share this row. When the controls do not fit together, the end chip
 * moves to the next line instead of being cut off.
 */
@Composable
internal fun RvFilterChipRow(start: RvChipPick?, end: RvChipPick?, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(RvChrome.buttonGap)) {
        start?.let { Chip(it) }
        end?.let { Chip(it) }
    }
}

@Composable
private fun Chip(pick: RvChipPick) {
    RvMenuAnchor(pick.items) { open, actions -> RvFilterChip(pick.label, open, actions, filter = pick.filter) }
}
