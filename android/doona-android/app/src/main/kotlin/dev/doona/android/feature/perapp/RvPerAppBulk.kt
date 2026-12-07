package dev.doona.android.feature.perapp

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvFieldLabelRow
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvTextAction
import dev.doona.android.designsystem.rv.rememberRvLast

/** A change to every listed app at once: the words of its action and of the question before it. */
private enum class Bulk(@StringRes val action: Int, @PluralsRes val question: Int) {
    CheckAll(R.string.rv_perapp_check_all, R.plurals.rv_perapp_check_all_question),
    Invert(R.string.rv_perapp_invert, R.plurals.rv_perapp_invert_question),
}

/**
 * The line over the apps' card: how many apps are checked, then 全選 and 反選 for the apps listed under it, the search's
 * matches while there is a query. Each asks first, since one tap changes many switches and the page has no undo. With no
 * app listed both are off.
 */
@Composable
internal fun RvPerAppBulkRow(state: RvPerAppState, actions: RvPerAppActions) {
    var asked by rememberSaveable { mutableStateOf<Bulk?>(null) }
    val listed = state.shown
    val checked = state.installed?.count { it.packageName in state.edited.packages } ?: state.edited.packages.size
    Column {
        RvFieldLabelRow(pluralStringResource(R.plurals.rv_perapp_checked, checked, checked)) {
            RvTextAction(R.drawable.rv_sym_check, stringResource(Bulk.CheckAll.action), { asked = Bulk.CheckAll }, enabled = listed.isNotEmpty())
            RvTextAction(R.drawable.rv_sym_sync_alt, stringResource(Bulk.Invert.action), { asked = Bulk.Invert }, enabled = listed.isNotEmpty())
        }
        Spacer(Modifier.height(RvSpace.noteGap))
    }
    // The sheet keeps its last question while it falls.
    val question = rememberRvLast(asked)
    RvConfirmSheet(
        visible = asked != null,
        title = question?.let { pluralStringResource(it.question, listed.size, listed.size) }.orEmpty(),
        body = stringResource(R.string.rv_perapp_bulk_body),
        confirm = question?.let { stringResource(it.action) }.orEmpty(),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            val packages = listed.mapTo(HashSet()) { it.packageName }
            when (asked) {
                Bulk.CheckAll -> actions.checkAll(packages)
                Bulk.Invert -> actions.invert(packages)
                null -> Unit
            }
            asked = null
        },
        onDismiss = { asked = null },
    )
}
