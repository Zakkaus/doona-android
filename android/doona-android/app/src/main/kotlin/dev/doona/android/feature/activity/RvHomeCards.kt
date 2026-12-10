package dev.doona.android.feature.activity

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardHeader
import dev.doona.android.designsystem.rv.RvFigureText
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLatencyChange
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.RvUsageChart
import dev.doona.android.designsystem.rv.figure
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.feature.model.RvDay
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.nodes.ui.NODE_SEPARATOR
import dev.doona.android.feature.nodes.ui.RvNodeDisc
import dev.doona.android.feature.nodes.ui.RvSubscriptionRow
import dev.doona.android.feature.nodes.ui.rvNodeCurrentState
import dev.doona.android.feature.nodes.ui.rvNodeLine
import dev.doona.android.feature.nodes.ui.rvNodeTitle
import dev.doona.android.feature.stats.RvUsageLayout
import kotlin.math.abs

/**
 * 今日用量 in the style of Revolut's 'Spent this month' (measured §10.2, study §5), laid out as 統計's 已用流量
 * ([RvUsageLayout]): today's total and a comparison with yesterday, and download and upload as stepped cumulative areas
 * stacked, so the top edge is the total. The comparison has no colour: traffic has no good or bad direction.
 */
@Composable
internal fun RvUsageCard(day: RvDay?, nowHour: Float, yesterdayByNow: Long?) {
    val format = rememberRvFormat()
    val change = day?.total?.let { total -> yesterdayByNow?.let { total - it } }
    RvUsageLayout(stringResource(R.string.rv_today_usage), day, { RvUsageChart(day, nowHour, Modifier.fillMaxSize()) }) {
        if (change != null) {
            val compare = if (change < 0) R.string.rv_less_than_yesterday else R.string.rv_more_than_yesterday
            RvText(stringResource(compare, format.bytes(abs(change)).toString()), Rv.type.rowSub, color = Rv.colors.textSecondary, maxLines = Int.MAX_VALUE)
        }
    }
}

/**
 * 訂閱 in the style of Revolut's Total wealth: the card's own header, the data left on every subscription (left out
 * unless each reports it), and a row for each, with a neutral disc (colour means a direction on this page, L-17), its
 * use against its quota, its end date as of [nowEpochMs] and what is left. Its header opens 訂閱 ([onOpen]), a row its
 * subscription's page ([onSubscription]).
 */
@Composable
internal fun RvSubscriptionsCard(subscriptions: List<RvSubscription>, nowEpochMs: Long, onSubscription: (String) -> Unit, onOpen: () -> Unit) {
    val format = rememberRvFormat()
    RvCard {
        RvCardHeader(stringResource(R.string.rv_subscriptions), onOpen)
        val left = subscriptions.mapNotNull { it.leftBytes }.takeIf { it.size == subscriptions.size }?.sumOf { it }
        if (left != null) {
            Row(Modifier.padding(horizontal = RvSpace.rowPadding), verticalAlignment = Alignment.Bottom) {
                RvFigureText(format.bytes(left).figure(), Rv.type.cardValue, Rv.type.cardUnit, Modifier.alignByBaseline())
                Spacer(Modifier.width(RvSpace.tight * 2))
                RvText(stringResource(R.string.rv_remaining), Rv.type.cardUnit, Modifier.alignByBaseline(), color = Rv.colors.textSecondary)
            }
            Spacer(Modifier.height(RvSpace.tight))
        }
        RvItems(subscriptions, { it.id }) { sub -> RvSubscriptionRow(sub, nowEpochMs) { onSubscription(sub.id) } }
    }
}

/**
 * 最快節點 in the style of Revolut's Watchlist: its header opens 節點 ([onOpen]); a row per node with its flag (the
 * [currentId] node's with the check), its name, its protocol and region, and its latency over its [RvDelta]. A row opens
 * its node's page ([onNode]).
 */
@Composable
internal fun RvFastestCard(nodes: List<RvNode>, currentId: String, onNode: (String) -> Unit, onOpen: () -> Unit) {
    RvCard {
        RvCardHeader(stringResource(R.string.rv_fastest_nodes), onOpen)
        // A new test re-sorts the rows: each moves to its new place, and a node that enters or leaves the top comes or goes.
        RvItems(nodes.withIndex().toList(), { it.value.id }) { (order, node) ->
            val current = node.id == currentId
            RvRow(
                { RvNodeDisc(node, RvSize.rowDisc, current = current) },
                rvNodeTitle(node),
                rvNodeLine(node.protocol, stringResource(node.place.label)),
                Modifier.rvNodeCurrentState(current),
                onClick = { onNode(node.id) },
                titleKeepWords = false,
            ) { RvLatencyChange(node.latencyMs, node.changeMs, node.timedOut, order, node.id) }
        }
    }
}
