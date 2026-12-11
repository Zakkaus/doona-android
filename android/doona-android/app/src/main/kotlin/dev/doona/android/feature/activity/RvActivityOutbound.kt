package dev.doona.android.feature.activity

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardNote
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvEndValue
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLatencyChange
import dev.doona.android.designsystem.rv.RvNameDisc
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSeeAll
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvValueFade
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rvShownName
import dev.doona.android.feature.config.rvConfigWhen
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.feature.nodes.ui.RvNodeDisc
import dev.doona.android.feature.nodes.ui.rvNodeTitle

/**
 * The outbound card (item 24), in the 最快節點 card's rows, five at most: the mode, then in
 * 規則 the main node, the public address its traffic leaves by and the two rule groups the rules sent the most traffic to since the configuration was applied (a
 * line under them says so), and 查看全部 for the rest; in 全域 the one node and its address; in 直連 a line that no node is in use. With no
 * [mode] (honk publishes none) the rows are 規則's, the mode, the node and the address 「—」.
 */
@Composable
internal fun OutboundCard(state: RvActivityState, mode: RvRouteMode?, routes: RvActivityRoutes, nodes: List<RvNode>, rules: List<RvActivityRule>?, cards: RvActivityCards) {
    RvCard {
        RvRow({ RvIconDisc(R.drawable.rv_sym_directions) }, stringResource(R.string.act_mode), modeText(mode), onClick = routes.mode) {
            if (routes.mode != null) RvChevron()
        }
        // What a mode adds under its row comes and goes as rows do when the mode changes: 直連's line, the node, 規則's rules.
        val parts = when (mode) {
            RvRouteMode.Direct -> listOf(OutboundPart.DirectNote)
            RvRouteMode.Global -> listOf(OutboundPart.Node, OutboundPart.Exit)
            else -> listOf(OutboundPart.Node, OutboundPart.Exit, OutboundPart.Rules)
        }
        RvItems(parts, { it }) { part ->
            when (part) {
                OutboundPart.DirectNote -> RvCardNote(stringResource(R.string.rv_direct_note), Modifier.padding(bottom = RvSpace.rowPadding))
                OutboundPart.Node -> NodeRow(state.node, state.stranded, mode, nodes, routes)
                OutboundPart.Exit -> ExitRow(state.exit, cards.nowEpochMs)
                OutboundPart.Rules -> Column { Rules(rules, cards, routes) }
            }
        }
    }
}

/** The outbound card's parts under the mode's row. */
private enum class OutboundPart { DirectNote, Node, Exit, Rules }

/**
 * The node in use, 全域's node or 規則's main node; a node switch cross-fades the row to the new flag and name. Keyed by
 * the node's id, so a new test of the same node changes only its latency. While its group has nowhere to send
 * ([stranded]: every proxied flow fails), its line says so in the error hue, as a row whose action failed, and a tap
 * opens 節點 to choose another.
 */
@Composable
private fun NodeRow(shown: RvMainNode?, stranded: Boolean, mode: RvRouteMode?, nodes: List<RvNode>, routes: RvActivityRoutes) {
    val role = stringResource(if (mode == RvRouteMode.Global) R.string.nav_nodes else R.string.rv_main_node)
    val line = if (stranded) role + SEPARATOR + stringResource(R.string.rv_main_node_no_node) else role
    RvValueFade(shown, Alignment.TopStart, keyOf = { it?.id }) { node ->
        val listed = node?.let { at -> nodes.firstOrNull { it.id == at.id } }
        RvRow(
            // The node in use: its flag carries the current node's check.
            { RvNameDisc(node?.let { rvShownName(it.name).mark }, listed?.place?.flag, current = node != null) },
            node?.let { rvNodeTitle(it.name, listed?.place) } ?: RV_NO_VALUE,
            line,
            // A stranded group is mended on 節點, where its member groups are chosen.
            onClick = node?.let { at -> { routes.node(at.id) } } ?: routes.nodes.takeIf { stranded },
            titleKeepWords = false,
            subtitleError = stranded,
            // Its latency over the change since the test before, as 節點 and the 最快節點 rows show it (L-12).
        ) { RvLatencyChange(node?.latencyMs?.takeUnless { node.failed }, listed?.changeMs?.takeUnless { node.failed }, node?.failed == true) }
    }
}

/** The public address the node's traffic leaves by, and when honk saw it; 「—」 until honk has answered. */
@Composable
private fun ExitRow(exit: RvExit?, nowEpochMs: Long) = RvRow(
    { RvIconDisc(R.drawable.rv_sym_vpn_lock) },
    stringResource(R.string.rv_exit_ip),
    exit?.address ?: RV_NO_VALUE,
    subtitleKeepWords = false,
    trailing = exit?.let { { RvEndValue(rvConfigWhen(it.atEpochMs, nowEpochMs)) } },
)

/** 規則's rule groups, the line on what their bytes cover, and 查看全部. */
@Composable
private fun Rules(rules: List<RvActivityRule>?, cards: RvActivityCards, routes: RvActivityRoutes) {
    if (rules == null) {
        RvRow({ RvIconDisc(groupGlyph(null)) }, RV_NO_VALUE, null)
    } else {
        // A group that enters or leaves the top two comes or goes as a row; 直連's row has no group.
        RvItems(rules.take(RULE_ROWS), { it.groupId ?: RvRouteMode.Direct }) { RuleRow(it, cards, routes) }
        if (rules.isNotEmpty()) RulesScope()
    }
    RvSeeAll(pluralStringResource(R.plurals.rv_see_all_rules, cards.ruleCount, cards.ruleCount), onClick = routes.rules)
}

/** The glyph of how a group picks ([kind]), as 策略 draws it; a selector's for a group 策略 does not list. */
private fun groupGlyph(kind: RvGroupKind?): Int = (kind ?: RvGroupKind.Select).glyph

/**
 * A rule group that the rules sent traffic to: the node's flag, or for 直連 its own straight arrow (the diamond is the
 * mode's), the group (直連 when the rules send there themselves, then with no subtitle: [ruleRowText]), its node, its
 * rules' bytes; a tap opens the group, or the rules for 直連. A group whose UDP uses another node (a sample) names both, a line each, each
 * after its network (`TCP Taipei 04`, `UDP Hong Kong 01`); when the two are in different places no one flag stands for
 * them, and the group's glyph (how it picks, as 策略 draws the group) leads the row ([ruleLead]).
 */
@Composable
private fun RuleRow(rule: RvActivityRule, cards: RvActivityCards, routes: RvActivityRoutes) {
    val format = rememberRvFormat()
    val node = rule.nodeId?.let(cards.node)
    val udp = rule.udpNodeId?.takeIf { it != rule.nodeId }?.let(cards.node)
    val direct = stringResource(R.string.mode_direct)
    val line = when {
        rule.groupId == null -> direct

        node == null -> udp?.let { stringResource(R.string.rv_network_node, stringResource(R.string.ui_udp), rvNodeTitle(it)) } ?: RV_NO_VALUE

        udp == null -> rvNodeTitle(node)

        else -> stringResource(R.string.rv_network_node, stringResource(R.string.ui_tcp), rvNodeTitle(node)) + "\n" +
            stringResource(R.string.rv_network_node, stringResource(R.string.ui_udp), rvNodeTitle(udp))
    }
    val text = ruleRowText(rule.label, line, direct)
    RvRow(
        {
            when (ruleLead(rule.groupId, node, udp)) {
                RuleLead.Direct -> RvIconDisc(R.drawable.rv_sym_arrow_right_alt)
                RuleLead.GroupGlyph -> RvIconDisc(groupGlyph(rule.groupId?.let(cards.groupKind)))
                RuleLead.Flag -> RvNodeDisc(checkNotNull(node ?: udp), RvSize.rowDisc)
            }
        },
        text.title,
        text.subtitle,
        onClick = { rule.groupId?.let(routes.rule) ?: routes.rules() },
        titleKeepWords = false,
        subtitleKeepWords = false,
    ) { RvEndValue(rule.bytes?.let { format.bytes(it).toString() } ?: RV_NO_VALUE) }
}

/** What the rule rows' bytes cover, under them; the skeleton draws it too, as its words are fixed. */
@Composable
internal fun RulesScope() = RvCardNote(stringResource(R.string.rv_rule_bytes_since))

/** The outbound card lists two rule groups after the main node. */
internal const val RULE_ROWS = 2
