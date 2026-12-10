package dev.doona.android.feature.nodes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvFlag
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvScorePick
import dev.doona.android.feature.model.RvScoreWait

/**
 * The node a Score group chose, badged, over [line]. A subgroup or a tag honk cannot tie to one node shows its name
 * only; with no eligible candidate the row says 沒有可用的節點, over [line] only when it has one.
 */
@Composable
internal fun RvScoreChoiceRow(pick: RvScorePick, members: List<RvNode>, line: String?) {
    val chosen = members.firstOrNull { it.id == pick.selectedId }
    when {
        chosen != null -> RvRow(
            { RvFlag(chosen.place.flag, RvSize.rowDisc, current = true) },
            chosen.name,
            line,
        )

        // A subgroup, or a tag honk cannot tie to one node: its name only.
        pick.selectedName != null -> RvRow({ RvIconDisc(R.drawable.rv_sym_account_tree) }, pick.selectedName, line)

        else -> RvRow({ RvIconDisc(R.drawable.rv_sym_block) }, stringResource(R.string.rv_no_node), line)
    }
}

/** The state in words, then what it waits for when it waits. Null when nothing is chosen or under way ([RvScorePick.idle]). */
@Composable
internal fun RvScorePick.stateText(): String? {
    if (settled == null) return RV_NO_VALUE // honk-gap:score-evidence
    if (idle) return null
    val word = stringResource(if (settled) R.string.rv_score_selected else R.string.rv_score_evaluating)
    val waiting = when (wait) {
        RvScoreWait.Traffic -> R.string.rv_score_wait_traffic
        RvScoreWait.Budget -> R.string.rv_score_wait_budget
        RvScoreWait.Testing -> R.string.rv_score_wait_testing
        RvScoreWait.Backoff -> R.string.rv_score_wait_backoff
        null -> null
    }
    return rvNodeLine(word, waiting?.let { stringResource(it) })
}
