package dev.doona.android.feature.policies

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvAddEntry
import dev.doona.android.designsystem.rv.RvBusySlot
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardHeader
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvEmptyState
import dev.doona.android.designsystem.rv.RvFilterChipRow
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLatencyChange
import dev.doona.android.designsystem.rv.RvNameDisc
import dev.doona.android.designsystem.rv.RvNodesSize
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSearchField
import dev.doona.android.designsystem.rv.RvSearchSlot
import dev.doona.android.designsystem.rv.RvSegmented
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonLine
import dev.doona.android.designsystem.rv.RvSkeletonSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvSwitchRow
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rvMarkName
import dev.doona.android.designsystem.rv.rvRowSelect
import dev.doona.android.designsystem.rv.rvShimmer
import dev.doona.android.designsystem.rv.rvShownName
import dev.doona.android.feature.model.RV_INLINE
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvMemberGroup
import dev.doona.android.feature.model.RvMemberState
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.model.RvScoreSwitches
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.model.rvSectionOrder
import dev.doona.android.feature.model.text
import dev.doona.android.feature.nodes.rememberRvNodeSort
import dev.doona.android.feature.nodes.ui.RvApplyCard
import dev.doona.android.feature.nodes.ui.RvApplyTo
import dev.doona.android.feature.nodes.ui.RvEmptyGroupsRow
import dev.doona.android.feature.nodes.ui.RvNodePickRow
import dev.doona.android.feature.nodes.ui.RvNodeSection
import dev.doona.android.feature.nodes.ui.matches
import dev.doona.android.feature.nodes.ui.rememberRvNodeTitles
import dev.doona.android.feature.nodes.ui.rememberRvPlaceLabels
import dev.doona.android.feature.nodes.ui.rememberRvSectionNodes
import dev.doona.android.feature.nodes.ui.rvComparable
import dev.doona.android.feature.nodes.ui.rvNodeChips
import dev.doona.android.feature.nodes.ui.rvNodeLine
import dev.doona.android.feature.nodes.ui.rvShownOrder

/**
 * A group page's taps: back, a node's row ([tap]; null where a tap chooses nothing, and a node's row opens its detail) and
 * its detail ([detail]), the switch, 套用到, and 測試群組; the last three are off when null.
 */
internal class RvGroupActions(
    val back: () -> Unit = {},
    val tap: ((String) -> Unit)? = {},
    val detail: (String) -> Unit = {},
    val apart: ((Boolean) -> Unit)? = {},
    val apply: ((RvApplyTo) -> Unit)? = {},
    val test: (() -> Unit)? = {},
    val edit: (() -> Unit)? = null,
    /** An empty group offers both 新增訂閱 and 新增節點 when these are given. */
    val addSubscription: (() -> Unit)? = null,
    val addNode: (() -> Unit)? = null,
)

/** What a group page shows besides the group: its subscriptions, network choices, and whether Score picks. */
internal class RvGroupContent(
    val group: RvPolicyGroup,
    val subscriptions: List<RvSubscription>,
    val choice: RvApplyChoice,
    val apply: RvApplyTo,
    val score: Boolean,
    val nowEpochMs: Long,
    val tcpLeaf: RvNode? = group.nodeOf(choice.tcpId),
    val udpLeaf: RvNode? = group.nodeOf(choice.udpId),
)

/**
 * What the group page's search field and two chips hold when it opens: [source] is the picked subscription's id, or
 * [RV_INLINE] for 設定檔內, null for every source.
 */
internal class RvGroupFilter(val query: String = "", val source: String? = null, val order: RvNodeSort = RvNodeSort.Latency)

/**
 * A selector group's page, the approved s1125d sample: the title and caption; 使用中 with the switch 分開選擇 TCP/UDP and
 * the node of each network; while the switch is on, the 套用到 control (TCP/UDP｜TCP｜UDP) that says which network the
 * next tap on a node is for; the search field; then the nodes in a card per subscription, as the node picker has them,
 * and the nodes added by hand under 設定檔內 last, a section folded from [RV_SECTIONS_OPEN_UP_TO] + 1 sections on, except
 * the sections that hold a chosen node. Names carry emoji drawn as our icons (emoji1). A row chosen on a network begins its line with it.
 *
 * In a Score group ([RvGroupContent.score]) Score picks each network's node itself, so a tap on a node opens its detail
 * and the 套用到 control is not there; the chosen rows begin with Score's mark (Score for both networks, Score TCP, Score
 * UDP). Member rows show the coverage state honk reports ([RvPolicyGroup.states]); the Score cards show the group's
 * compare count when combined and 「—」 when split.
 * A group with no member at all says so in place of the list, with nothing to search or test.
 *
 * Under the search field stand the 節點 page's two chips: the subscription (one picked, only its section shows, open; or
 * all of them) and the order (延遲, 穩定, 名稱 or 地區, applied inside each section). They filter the list below them,
 * not the 使用中 or the 套用到 card. The subscription is the page's own and the order the app's; [filter] is what they hold to begin with. A failed action's
 * [banner] heads the cards. Without [content] (a group known by its id alone) the page is [title] with its caption's
 * bar and 測試群組, off; once read, the caption and the cards fade in under the same header (q-group-cold 2026-11-29).
 */
@Composable
internal fun RvGroupPage(
    content: RvGroupContent?,
    actions: RvGroupActions,
    modifier: Modifier = Modifier,
    banner: RvNotice? = null,
    filter: RvGroupFilter = RvGroupFilter(),
    title: String = "",
    selecting: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val name = content?.group?.name?.text() ?: title
    val typed = rememberSaveable { mutableStateOf(filter.query) }
    val picked = rememberSaveable { mutableStateOf(filter.source) }
    val sorted = rememberRvNodeSort(filter.order)
    val edit = stringResource(R.string.rv_menu_edit)
    val empty = content?.group?.isEmpty() == true
    RvScrollPage(
        name,
        insets,
        modifier,
        onBack = actions.back,
        actions = actions.edit?.let { onEdit -> { glass -> RvGlassButton(glass, R.drawable.rv_sym_edit, edit, onEdit) } },
        bottomAction = if (empty) null else ({ RvPrimaryButton(stringResource(R.string.rv_policy_test_group), actions.test ?: {}, enabled = actions.test != null) }),
    ) { titleBlock ->
        // Known by its id alone, the page is its header and 測試群組 until the group is read; the caption and the cards
        // then fade in on the same page.
        val waiting = content == null
        RvPageHeader(name, titleBlock, insets, caption = {
            RvSkeletonFade(waiting, { RvSkeletonLine(Rv.type.rowSub, RvSkeletonSize.CAPTION, Modifier.rvShimmer()) }, alignment = Alignment.TopStart) {
                if (content != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(RvSpace.tight)) {
                        Caption(content.group, content.score)
                        if (picksItself(actions) && content.group.kind == RvGroupKind.Auto) RvCaption(stringResource(R.string.rv_policy_auto_note))
                    }
                }
            }
        })
        RvBusySlot(selecting)
        RvSkeletonFade(waiting, {}) {
            if (content != null) {
                Column(Modifier.fillMaxWidth()) { GroupBody(content, actions, banner, typed, picked, sorted) }
            }
        }
        RvEmptyState(
            empty && actions.addSubscription != null,
            stringResource(R.string.rv_group_empty),
            stringResource(R.string.rv_group_empty_line),
            stringResource(R.string.rv_add_subscription),
            actions.addSubscription ?: {},
            actions.addNode?.let { RvAddEntry(stringResource(R.string.rv_addnode), it) },
        )
    }
}

/**
 * A group whose nodes take no tap while the page can act picks by itself (the samples' Auto groups); a page with no
 * actions yet (drawn from the cache) is drawn as it will be once read, its controls disabled.
 */
private fun picksItself(actions: RvGroupActions) = actions.tap == null && actions.apart != null

/** Nothing to search, test or choose. */
private fun RvPolicyGroup.isEmpty() = members.isEmpty() && groups.isEmpty()

/** [RvGroupPage] under its header once the group is known: the cards, the search and chips, then the nodes; an empty group's cards alone. */
@Composable
private fun GroupBody(
    content: RvGroupContent,
    actions: RvGroupActions,
    banner: RvNotice?,
    typed: MutableState<String>,
    picked: MutableState<String?>,
    sorted: MutableState<RvNodeSort>,
) {
    val group = content.group
    val sources = content.subscriptions.map { it.id } + listOfNotNull(RV_INLINE.takeIf { group.members.any { it.inline } })
    // A pick whose subscription an update removed falls back to every subscription, chip and list alike.
    val pick = picked.value?.takeIf { it in sources }
    RvGutter(banner = banner) { GroupCards(content, actions) }
    if (group.isEmpty()) {
        Spacer(Modifier.height(RvSpace.controlGap))
        if (actions.addSubscription == null) RvGutter { RvEmptyCaption(stringResource(R.string.rv_group_empty), stringResource(R.string.rv_group_empty_line)) }
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = RvSpace.gutter)) {
        RvSearchSlot { RvSearchField(null, typed.value, { typed.value = it }, it) }
        val (subChip, orderChip) = rvNodeChips(content.subscriptions, group.members, pick, sorted.value, { picked.value = it }, { sorted.value = it })
        RvFilterChipRow(subChip, orderChip)
        Spacer(Modifier.height(RvSpace.controlGap))
    }
    GroupNodes(content, actions, sources, pick, typed.value, rvShownOrder(sorted.value, rvComparable(group.members, pick)))
}

/**
 * 使用中, then what the switch 分開選擇 TCP/UDP adds under it: Score's card for each network, or the 套用到 card, each
 * growing in with the gap above it and shrinking out again, then the member groups.
 */
@Composable
private fun GroupCards(content: RvGroupContent, actions: RvGroupActions) {
    val choice = content.choice
    Column {
        NetworkCard(
            choice,
            content.tcpLeaf,
            content.udpLeaf,
            actions.detail,
            rows = !content.score,
            footer = { MemberCounts(content.group) },
            onApart = actions.apart?.let { apart -> { apart(!it.apart) } },
        )
        if (content.score) {
            RvItems(scoreNetworks(content), { it }) { label ->
                Column {
                    Spacer(Modifier.height(RvSpace.cardGap))
                    ScoreCard(content, label, actions.detail)
                    if (label == R.string.rv_network_both) {
                        Spacer(Modifier.height(RvSpace.cardGap))
                        SwitchCard(content.group.switches)
                    }
                }
            }
        }
        RvItems(listOfNotNull(content.apply.takeIf { choice.apart && !content.score && !picksItself(actions) }), { APPLY }) { apply ->
            Column {
                Spacer(Modifier.height(RvSpace.cardGap))
                RvApplyCard(apply, actions.apply)
            }
        }
    }
    if (content.group.groups.isNotEmpty()) MemberGroupsCard(content.group.groups, choice, content.score, content.group.states, onTap = actions.tap)
}

/**
 * The nodes: a card per subscription, then 設定檔內, then the built-in nodes. Every section stays listed, keyed by its
 * source: one the 訂閱 chip or the search leaves out folds away, and a picked subscription's section opens afresh, the
 * last pick's open state not kept (DECISIONS 2026-11-30). A search that matches nothing says so, coming and going as a row does.
 */
@Composable
private fun GroupNodes(content: RvGroupContent, actions: RvGroupActions, sources: List<String>, pick: String?, typed: String, sorted: RvNodeSort) {
    val group = content.group
    val choice = content.choice
    val titles = rememberRvNodeTitles()
    val labels = rememberRvPlaceLabels(group.members)
    val scoped = group.members.filter { pick == null || it.subscriptionId == pick }
    val matching = scoped.filter { it.matches(typed.trim(), labels.getValue(it.id)) }.mapTo(mutableSetOf()) { it.id }
    val holders = listOfNotNull(content.tcpLeaf?.subscriptionId, content.udpLeaf?.subscriptionId)
    val open = sources.size <= RV_SECTIONS_OPEN_UP_TO
    // Score chooses the nodes, so a tap on one opens its detail rather than choose it.
    val pickNode = if (content.score) actions.detail else actions.tap
    val subs = content.subscriptions.associateBy { it.id }
    var before = 0
    sources.forEach { source ->
        key(source, pick.takeIf { it == source }) {
            val members = rememberRvSectionNodes(group.members, source, sorted, titles)
            RvNodeSection(
                subs[source],
                members,
                matching,
                choice.tcpId,
                searching = typed.isNotBlank(),
                onPick = pickNode ?: actions.detail,
                onDetail = actions.detail,
                before = before,
                nowEpochMs = content.nowEpochMs,
                modifier = Modifier,
                initiallyOpen = open || pick == source || source in holders,
                row = { node, label, _, order ->
                    SectionRow(node, label, order, choice, memberLead(content, node.id), pickNode, actions.detail)
                },
            )
            if (members.any { it.id in matching }) before += 1 + members.size
        }
    }
    // The card comes and goes with its last row; a new test or order moves the rows, a search folds the rows it leaves out.
    val builtins = scoped.filter { it.subscriptionId == null && it.id in matching }
    RvItems(listOfNotNull(builtins.takeIf { it.isNotEmpty() }), { BUILTINS }) { shown ->
        RvGutter {
            RvCard {
                RvItems(rvSectionOrder(shown, sorted, titles).withIndex().toList(), { it.value.id }) { (order, node) ->
                    // From the node itself: one leaving may no longer be a member.
                    SectionRow(node, stringResource(node.place.label), order, choice, memberLead(content, node.id), pickNode, actions.detail)
                }
            }
        }
    }
    RvItems(listOfNotNull(NO_MATCH.takeIf { group.members.isNotEmpty() && matching.isEmpty() }), { it }) {
        RvGutter { RvEmptyCaption(stringResource(R.string.rv_group_no_match), stringResource(R.string.rv_conn_none_line)) }
    }
}

/**
 * The line under the title: how the group picks. A Score group ([score]) is named as the templates name it.
 */
@Composable
private fun Caption(group: RvPolicyGroup, score: Boolean) {
    val kind = if (score) RvGroupKind.Score else group.kind
    RvCaption(stringResource(kind.label), kind.glyph)
}

/**
 * The groups among the members (honk lets a group list groups), above the search, which filters nodes: each under its
 * kind's glyph, flagged while chosen, its name over the networks that chose it and how it picks, and the node its own
 * choice ends on with that node's latency. A tap chooses the group as a tap on a node chooses the node. Groups with no
 * node to send through ([RvMemberGroup.empty]) cannot be chosen, as every proxied flow would fail through them: they
 * fold into one row at the card's foot ([RvEmptyGroupsRow]). The node pickers list the main group's member groups the same way, so each is selected by its
 * own member id. [states] adds a Score member's coverage state to its line. Score chooses in a [score] group, so a tap
 * there chooses nothing unless the caller makes the members [selectable].
 */
@Composable
internal fun MemberGroupsCard(groups: List<RvMemberGroup>, choice: RvApplyChoice, score: Boolean, states: Map<String, RvMemberState> = emptyMap(), selectable: Boolean = !score, onTap: ((String) -> Unit)?) {
    RvCard {
        RvCardHeader(stringResource(R.string.rv_policy_groups))
        val (empty, listed) = groups.partition { it.empty }
        listed.forEach { member ->
            val chosen = choice.chosen(member.id)
            val how = stringResource(member.kind.label)
            RvGroupRow(
                member.kind.glyph,
                member.name.text(),
                rvNodeLine(lead(choice, member.id, score), states[member.id]?.let { stringResource(it.label) }, how),
                member.node,
                member.latencyMs,
                if (!selectable || onTap == null) Modifier else Modifier.rvRowSelect(chosen, { onTap(member.id) }),
                current = chosen,
            )
        }
        if (empty.isNotEmpty()) RvEmptyGroupsRow(empty.map { it.name.text() })
    }
}

/** What a node's row says before its line: [lead], then Score's coverage state of the member where honk reports one. */
@Composable
private fun memberLead(content: RvGroupContent, id: String): String? =
    rvNodeLine(lead(content.choice, id, content.score), content.group.states[id]?.let { stringResource(it.label) }).ifEmpty { null }

/** A node of a section: the picker's row, its name's emoji drawn as our icons, [mark] before its line. */
@Composable
private fun SectionRow(node: RvNode, label: String, order: Int, choice: RvApplyChoice, mark: String?, onPick: ((String) -> Unit)?, onDetail: (String) -> Unit) {
    val shown = rvShownName(node.name)
    RvNodePickRow(
        node,
        label,
        choice.chosen(node.id),
        order,
        onPick ?: onDetail,
        onDetail = onDetail,
        pickInMenu = onPick != null,
        title = shown.text.ifEmpty { rvMarkName(shown.mark, label) },
        lead = mark,
        mark = { current -> RvNameDisc(shown.mark, node.place.flag, current, RvNodesSize.rowFlag) },
    )
}

/**
 * What a row chosen on a network says before its line: with the switch off nothing (one node serves both; in a Score group
 * Score's mark); on, the networks that chose it (TCP, UDP, or TCP/UDP for both, q-groupboth), after Score's mark in a Score
 * group: Score TCP, Score UDP, or Score TCP/UDP for both (q-scoreboth).
 */
@Composable
private fun lead(choice: RvApplyChoice, id: String, score: Boolean): String? {
    val mark = stringResource(R.string.rv_score_mark)
    if (!choice.apart) return mark.takeIf { score && id == choice.tcpId }
    val tcp = id == choice.tcpId
    val udp = id == choice.udpId
    val networks = listOfNotNull(stringResource(R.string.ui_tcp).takeIf { tcp }, stringResource(R.string.ui_udp).takeIf { udp }).joinToString("/")
    return when {
        networks.isEmpty() -> null
        score -> "$mark $networks"
        else -> networks
    }
}

/**
 * 目前使用中: the switch 分開選擇 TCP/UDP, then a row for each network, its line beginning with the network; a tap on a row
 * opens its node's detail ([onDetail], with the node's id). Without [rows] it holds the switch only: the Score cards
 * under it name each network's node. Without [onApart] the switch is off. [footer] closes the card.
 */
@Composable
internal fun NetworkCard(
    choice: RvApplyChoice,
    tcp: RvNode?,
    udp: RvNode?,
    onDetail: (String) -> Unit,
    rows: Boolean = true,
    footer: @Composable () -> Unit = {},
    onApart: ((RvApplyChoice) -> Unit)?,
) {
    RvCard {
        RvCardHeader(stringResource(R.string.rv_nodes_in_use))
        RvSwitchRow(R.drawable.rv_sym_call_split, stringResource(R.string.rv_group_apart), choice.apart, onChange = onApart?.let { apart -> { apart(choice) } })
        if (rows) {
            if (choice.apart || tcp?.id != udp?.id) {
                NetworkRow(tcp, stringResource(R.string.ui_tcp), onDetail = onDetail)
                NetworkRow(udp, stringResource(R.string.ui_udp), onDetail = onDetail)
            } else {
                NetworkRow(tcp, null, onDetail = onDetail)
            }
        }
        footer()
    }
}

/** How many nodes and member groups [group] has; a group of groups alone has no node row. */
@Composable
private fun MemberCounts(group: RvPolicyGroup) {
    val nodes = group.members.size
    val groups = group.groups.size
    if (nodes > 0 || groups == 0) RvStatRow(stringResource(R.string.rv_policy_nodes), nodes.toString())
    if (groups > 0) RvStatRow(stringResource(R.string.rv_policy_groups), groups.toString())
}

@Composable
private fun NetworkRow(node: RvNode?, network: String?, state: String? = null, onDetail: (String) -> Unit) {
    if (node == null) return RvStatRow(network ?: stringResource(R.string.rv_network_both), RV_NO_VALUE)
    val place = stringResource(node.place.label)
    val shown = rvShownName(node.name)
    RvRow(
        { RvNameDisc(shown.mark, node.place.flag, current = true) },
        shown.text.ifEmpty { rvMarkName(shown.mark, place) },
        rvNodeLine(network, state, node.protocol, place),
        onClick = { onDetail(node.id) },
        titleKeepWords = false,
    ) { RvLatencyChange(node.latencyMs, node.changeMs, node.timedOut) }
}

/**
 * What Score compared on each split network, or on TCP for the combined card. The current choice is known even when
 * honk has not provided evidence about it. honk's coverage is over both networks, the group's ([RvPolicyGroup.compared])
 * each member's ([RvPolicyGroup.states]) and its switches, so only the combined card shows the first two and [SwitchCard],
 * which holds the switches, stands under it alone; split cards keep 「—」 (DECISIONS, 2026-11-30). [scoreNetworks] says which
 * cards there are, each by its header's label.
 */
private fun scoreNetworks(content: RvGroupContent): List<Int> {
    val choice = content.choice
    val split = choice.apart || choice.tcpId != choice.udpId || content.tcpLeaf?.id != content.udpLeaf?.id
    return if (split) listOf(R.string.ui_tcp, R.string.ui_udp) else listOf(R.string.rv_network_both)
}

/** One of [scoreNetworks]' cards: [label] is its network's, or both networks' for the combined card. */
@Composable
private fun ScoreCard(content: RvGroupContent, @StringRes label: Int, onDetail: (String) -> Unit) {
    val choice = content.choice
    val udp = label == R.string.ui_udp
    val both = label == R.string.rv_network_both
    val compared = content.group.compared?.takeIf { both } ?: RV_NO_VALUE // honk-gap:score-evidence
    RvCard {
        RvCardHeader(stringResource(label), tag = stringResource(R.string.rv_score_coverage, compared))
        val leaf = if (udp) content.udpLeaf else content.tcpLeaf
        val memberId = if (udp) choice.udpId else choice.tcpId
        val state = content.group.states[memberId]?.takeIf { both }?.let { stringResource(it.label) }
        // A chosen member group whose leaf honk has not resolved keeps its name; the leaf shows 「—」.
        if (leaf != null) NetworkRow(leaf, null, state, onDetail) else RvStatRow(content.group.groups.firstOrNull { it.id == memberId }?.name?.text() ?: RV_NO_VALUE, state ?: RV_NO_VALUE)
    }
}

/** Score's automatic switches, one-line rows in a card of their own under the combined card. */
@Composable
private fun SwitchCard(switches: RvScoreSwitches?) {
    val format = rememberRvFormat()
    RvCard {
        RvCardHeader(stringResource(R.string.rv_score_auto_switch))
        RvStatRow(stringResource(R.string.rv_score_last_switch), switches?.lastAt?.let { "${format.date(it)} ${format.time(it)}" } ?: RV_NO_VALUE)
        switches?.reason?.let { RvStatRow(stringResource(R.string.rv_score_switch_reason), stringResource(it)) }
        RvStatRow(stringResource(R.string.rv_score_reversed), switches?.reversed ?: RV_NO_VALUE)
    }
}

/**
 * A group with this many subscriptions or fewer lists every one open; with more, only the section that holds the chosen
 * node starts open. Two sections are about a screenful, so the nodes are in reach by scrolling; from three on a page of
 * open sections is several screens, and the 訂閱 rows are the index to find a section by.
 * (nbmany)
 */
internal const val RV_SECTIONS_OPEN_UP_TO = 2

/** The slots of the cards and the line that come and go as rows do. */
private val APPLY = Any()
private val BUILTINS = Any()
private val NO_MATCH = Any()
