package dev.doona.android.feature.nodes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvRow

/**
 * The groups with no node to send through, folded into one row under the groups that have one: how many they are, over
 * their [names]. It takes no tap, and is set in the full ink, so it reads in light too.
 */
@Composable
internal fun RvEmptyGroupsRow(names: List<String>) {
    RvRow({ RvIconDisc(R.drawable.rv_sym_block) }, pluralStringResource(R.plurals.rv_groups_empty, names.size, names.size), rvNodeLine(*names.toTypedArray()))
}
