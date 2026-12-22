package dev.doona.android.feature.nodes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RvAddEntry
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvBusySlot
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvEmptyState
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.rvYields
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.model.rvNodeGroups
import dev.doona.android.feature.nodes.ui.RvApplyCard
import dev.doona.android.feature.nodes.ui.RvApplyTo
import dev.doona.android.feature.nodes.ui.RvNodeGroups
import dev.doona.android.feature.nodes.ui.RvNodePickerControls
import dev.doona.android.feature.nodes.ui.RvNodeSectionSkeleton
import dev.doona.android.feature.nodes.ui.inPicked
import dev.doona.android.feature.nodes.ui.rememberRvNodeTitles
import dev.doona.android.feature.nodes.ui.rvComparable
import dev.doona.android.feature.nodes.ui.rvNodeChips
import dev.doona.android.feature.nodes.ui.rvPicked
import dev.doona.android.feature.nodes.ui.rvShownOrder

/**
 * The main node's picker, pushed from 規則's 主節點 card: the back disc and 測試延遲 in the bar, 主節點 as the large title
 * over what the choice does, the search pill and every node picker's 訂閱 and 排序 chips (ruling q-p3c-mainchips), then
 * the node list, the 訂閱 chip's pick only. A tap picks the node and stays, the
 * check moving to it. The order is the caller's ([sort], [onSort]), so the page keeps its last choice across visits;
 * the search pill opens the search page ([onSearch]).
 * With no node (no subscription) the order has nothing to order and the list gives way to the empty state, whose 新增訂閱
 * runs [onAdd]. A subscription's end date reads as of [nowEpochMs]. A failed pick or test shows its [banner] under the
 * title. While the main group's networks are apart ([apply] not null) 套用到 stands over the list (decision 2026-11-25
 * 14:37) and the node of each network is checked ([currentId], [alsoCurrent]). The main group's member groups
 * ([memberGroups], the group page's card) stand over the list, as on the group's page. A long press on a node opens its
 * menu (as [RvNodeGroups]), 詳情 opening the node's page through [onDetail].
 */
@Composable
internal fun RvNodePickerPage(
    nodes: List<RvNode>,
    subscriptions: List<RvSubscription>,
    currentId: String,
    sort: RvNodeSort,
    onSort: (RvNodeSort) -> Unit,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    onTest: () -> Unit,
    onSearch: () -> Unit,
    nowEpochMs: Long,
    onAdd: () -> Unit = {},
    caption: String? = stringResource(R.string.rv_main_node_hint),
    banner: RvNotice? = null,
    alsoCurrent: Set<String> = emptySet(),
    score: RvScoreMarks? = null,
    apply: RvApplyTo? = null,
    onApply: (RvApplyTo) -> Unit = {},
    loading: Boolean = false,
    selecting: Boolean = false,
    memberGroups: (@Composable () -> Unit)? = null,
    onDetail: ((String) -> Unit)? = null,
    onAddNode: (() -> Unit)?,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_main_node)
    val test = stringResource(R.string.rv_test_latency)
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val picked = rvPicked(chosen, nodes)
    val titles = rememberRvNodeTitles()
    val order = rvShownOrder(sort, rvComparable(nodes, picked))
    val groups = remember(nodes, subscriptions, order, picked, titles) { rvNodeGroups(nodes.filter { inPicked(it, picked) }, subscriptions, order, titles) }
    RvScrollPage(title, insets, onBack = onBack, actions = { glass -> RvGlassButton(glass, R.drawable.rv_sym_speed, test, onTest) }) { titleBlock ->
        // Before the catalog is read the controls stand (their labels are known) over the list's skeleton.
        val empty = !loading && nodes.isEmpty()
        val controls: (@Composable () -> Unit)? = if (rvNoChips(empty, loading, banner)) {
            null
        } else {
            {
                val (subChip, orderChip) = rvNodeChips(subscriptions, nodes, picked, sort, { chosen = it }, onSort)
                RvNodePickerControls(subChip, orderChip, onSearch)
            }
        }
        RvPageHeader(title, titleBlock, insets, caption = caption?.let { line -> { RvCaption(line) } }, control = controls)
        RvBannerSlot(banner)
        RvBusySlot(selecting)
        // The list's skeleton fades into the list (or the empty state) in its place, under the same controls and scroll;
        // a failed read leaves the banner alone.
        RvSkeletonFade(loading && banner == null, { RvNodeSectionSkeleton() }, Modifier.rvYields(empty)) {
            Column(Modifier.fillMaxWidth()) {
                if (!empty && !loading) {
                    RvMainChoices(apply, onApply, memberGroups)
                    RvNodeGroups(groups, currentId, order, nowEpochMs, alsoCurrent, score, onDetail, onPick)
                }
            }
        }
        RvNoSubscription(empty, subscriptions.isEmpty(), onAdd, onAddNode)
    }
}

/** Over a main node list: the 套用到 card while TCP and UDP differ ([apply]), then the main group's member groups, each with its gap. */
@Composable
internal fun RvMainChoices(apply: RvApplyTo?, onApply: (RvApplyTo) -> Unit, memberGroups: (@Composable () -> Unit)?) {
    if (apply != null) {
        RvGutter { RvApplyCard(apply, onApply) }
        Spacer(Modifier.height(RvSpace.cardGap))
    }
    if (memberGroups != null) {
        RvGutter { memberGroups() }
        Spacer(Modifier.height(RvSpace.cardGap))
    }
}

/** Whether a node page hides its chips: with no node, or over a first read that failed, there is nothing to pick or order. */
internal fun rvNoChips(empty: Boolean, loading: Boolean, banner: RvNotice?): Boolean = empty || (loading && banner != null)

/** The node lists' empty state: no subscription yet ([none]) or none with a node, 新增訂閱 ([onAdd]) and, with [onAddNode], 新增節點. One for the main node's page and the pickers. */
@Composable
internal fun ColumnScope.RvNoSubscription(shown: Boolean, none: Boolean, onAdd: () -> Unit, onAddNode: (() -> Unit)?) = RvEmptyState(
    shown,
    stringResource(if (none) R.string.rv_empty_subscription else R.string.rv_no_nodes_yet),
    stringResource(R.string.rv_empty_nodes_line),
    stringResource(R.string.rv_add_subscription),
    onAdd,
    onAddNode?.let { RvAddEntry(stringResource(R.string.rv_addnode), it) },
)
