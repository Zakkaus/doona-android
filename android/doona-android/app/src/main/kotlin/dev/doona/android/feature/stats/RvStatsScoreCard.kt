package dev.doona.android.feature.stats

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardHeader
import dev.doona.android.designsystem.rv.RvMeter
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvScorePick
import dev.doona.android.feature.nodes.ui.RvEmptyGroupsRow
import dev.doona.android.feature.nodes.ui.RvScoreChoiceRow
import dev.doona.android.feature.nodes.ui.rvNodeLine
import dev.doona.android.feature.nodes.ui.stateText
import java.text.NumberFormat

/** Score groups' connection count, completed node trials by outcome, and their choices per network. */
@Composable
internal fun RvScoreStatsCard(score: RvStatsScore) {
    val locale = LocalConfiguration.current.locales[0]
    val count = NumberFormat.getIntegerInstance(locale)
    val ok = score.trialsOk
    val failed = score.trialsFailed
    val trials = if (ok != null && failed != null) ok + failed else null
    fun share(value: Long?) = if (value != null && trials != null && trials > 0) value.toFloat() / trials else 0f
    fun shown(value: Long?) = value?.let(count::format) ?: RV_NO_VALUE
    RvCard {
        RvCardHeader(stringResource(R.string.policy_kind_score))
        RvStatRow(stringResource(R.string.rv_score_connections_started), shown(score.starts))
        RvCardHeader(stringResource(R.string.rv_score_trials), tag = shown(trials))
        Column(cardBody) {
            RvMeter(share(ok), shown(ok), stringResource(R.string.rv_score_trials_succeeded), Rv.colors.down.line, known = ok != null)
            RvMeter(share(failed), shown(failed), stringResource(R.string.rv_score_trials_failed), Rv.colors.textSecondary, known = failed != null)
        }
        // The group's name begins the line only when there is more than one group to tell apart.
        val named = score.groups.size > 1
        val (empty, listed) = score.groups.partition { it.empty }
        for (group in listed) {
            val name = group.name.takeIf { named }
            Choice(name, TCP, group.tcp, group.members)
            Choice(name, UDP, group.udp, group.members)
        }
        if (empty.isNotEmpty()) RvEmptyGroupsRow(empty.map { it.name })
    }
}

/** `TCP / 已選定` (`香港 / TCP / 已選定` with the [group]'s name) under the node the group chose on that network. */
@Composable
private fun Choice(group: String?, label: String, pick: RvScorePick, members: List<RvNode>) {
    RvScoreChoiceRow(pick, members, rvNodeLine(group, label, pick.stateText()))
}

private const val TCP = "TCP"
private const val UDP = "UDP"
