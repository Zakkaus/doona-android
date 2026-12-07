package dev.doona.android.feature.perapp

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvFieldLabelRow
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvTextAction

/**
 * The line over the apps' card: how many apps are checked, then 全選 and 反選 for the apps listed under it, the search's
 * matches while there is a query. A tap changes the edits at once, which 儲存 then stores, as a switch does. With no app
 * listed both are off.
 */
@Composable
internal fun RvPerAppBulkRow(state: RvPerAppState, actions: RvPerAppActions) {
    val listed = state.shown
    val checked = state.installed?.count { it.packageName in state.edited.packages } ?: state.edited.packages.size
    val packages = { listed.mapTo(HashSet()) { it.packageName } }
    Column {
        RvFieldLabelRow(pluralStringResource(R.plurals.rv_perapp_checked, checked, checked)) {
            RvTextAction(R.drawable.rv_sym_check, stringResource(R.string.rv_perapp_check_all), { actions.checkAll(packages()) }, enabled = listed.isNotEmpty())
            RvTextAction(R.drawable.rv_sym_sync_alt, stringResource(R.string.rv_perapp_invert), { actions.invert(packages()) }, enabled = listed.isNotEmpty())
        }
        Spacer(Modifier.height(RvSpace.noteGap))
    }
}
