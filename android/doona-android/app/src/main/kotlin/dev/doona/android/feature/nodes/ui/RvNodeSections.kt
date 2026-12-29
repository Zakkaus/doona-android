package dev.doona.android.feature.nodes.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalRvUpdating
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvEndMark
import dev.doona.android.designsystem.rv.RvFold
import dev.doona.android.designsystem.rv.RvFoldRow
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLatencyChange
import dev.doona.android.designsystem.rv.RvMenuAnchor
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.designsystem.rv.RvNodesSize
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvRowEnd
import dev.doona.android.designsystem.rv.RvSkeletonCard
import dev.doona.android.designsystem.rv.RvSkeletonEnd
import dev.doona.android.designsystem.rv.RvSkeletonRow
import dev.doona.android.designsystem.rv.RvSkeletonText
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rememberRvRowWindow
import dev.doona.android.designsystem.rv.rvDue
import dev.doona.android.designsystem.rv.rvRowsTop
import dev.doona.android.designsystem.rv.rvSharedFlag
import dev.doona.android.designsystem.rv.rvSkeletonRowsToFill
import dev.doona.android.feature.model.RV_INLINE
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.model.rvSectionOrder
import dev.doona.android.feature.nodes.RvScoreMarks
import dev.doona.android.feature.subscriptions.RvDeleteSubscriptionSheet
import kotlinx.coroutines.flow.first

/**
 * One subscription, or with no [sub] the nodes added by hand (設定檔內): its 訂閱 row, then its nodes. The row opens and closes the group (always open while searching); the
 * group folds away when none of its nodes match. The pieces of the node picker and of a policy group's page, which lists
 * its nodes the same way: the group starts open unless [initiallyOpen] is false. A page that marks its rows its own way
 * (a name's emoji drawn as our icons, the network a node is chosen on) draws them with [row] in place of [RvNodePickRow].
 * A null [sub] is the section of the nodes of no subscription, 設定檔內, headed by [RvInlineFold]. Besides [currentId], the
 * nodes in [alsoCurrent] are checked too (the main group's UDP node while its networks are apart). [before] rows stand
 * over the group on its page: one that starts below the window comes in after those above it, one a frame.
 */
@Composable
internal fun RvNodeSection(
    sub: RvSubscription?,
    members: List<RvNode>,
    matching: Set<String>,
    currentId: String,
    searching: Boolean,
    onPick: (String) -> Unit,
    onDetail: (String) -> Unit,
    before: Int,
    nowEpochMs: Long,
    modifier: Modifier,
    initiallyOpen: Boolean = true,
    row: (@Composable (node: RvNode, label: String, current: Boolean, order: Int) -> Unit)? = null,
    alsoCurrent: Set<String> = emptySet(),
    score: RvScoreMarks? = null,
) {
    // The group's head row stands over its nodes.
    val window = rememberRvRowWindow(before + 1)
    if (!rvDue(window)) return
    val motion = Rv.motion
    var open by rememberSaveable(sub?.id ?: RV_INLINE) { mutableStateOf(initiallyOpen) }
    val size = motion.tween<IntSize>(RvMotion.MOVE_MS)
    val ids = remember(members) { members.mapTo(HashSet<Any>()) { it.id } }
    val listed = members.withIndex().filter { it.value.id in matching }
    RvFold(listed.isNotEmpty(), modifier.rvRowsTop(window)) {
        Column(Modifier.padding(horizontal = RvSpace.gutter)) {
            RvCard {
                if (sub != null) {
                    RvSubscriptionFold(sub, open || searching, enabled = !searching, nowEpochMs) { open = !open }
                } else {
                    RvInlineFold(members.size, open || searching, enabled = !searching) { open = !open }
                }
                AnimatedVisibility(open || searching, enter = expandVertically(size), exit = shrinkVertically(size)) {
                    RvItems(listed, { it.value.id }, window = window, folds = ids) { (order, node) ->
                        // From the node itself: one leaving may no longer be a member.
                        val label = stringResource(node.place.label)
                        val current = node.id == currentId || node.id in alsoCurrent
                        if (row != null) row(node, label, current, order) else RvNodePickRow(node, label, current, order, onPick, onDetail, lead = score?.mark(node.id), mainForBoth = current && alsoCurrent.all { it == node.id })
                    }
                }
            }
            Spacer(Modifier.height(RvSpace.cardGap))
        }
    }
}

/**
 * The 設定檔內 section's head row: the link disc, 設定檔內 over how many nodes it holds, and the chevron; no menu, as there is
 * no feed to update or delete.
 */
@Composable
internal fun RvInlineFold(count: Int, open: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    RvFoldRow(R.drawable.rv_sym_link, stringResource(R.string.rv_nodes_inline), pluralStringResource(R.plurals.rv_nodes_nodes, count, count), "", open, enabled, onToggle)
}

/**
 * 活動's 訂閱 row for [sub] (use, quota, end date, what is left; its node count and no figure where it reports none of
 * these), with a chevron that turns down while [open]; a long
 * press opens its menu (更新, 刪除, which asks first in [RvDeleteSubscriptionSheet]), and an update in progress shows a busy bar
 * where what is left would be.
 */
@Composable
internal fun RvSubscriptionFold(sub: RvSubscription, open: Boolean, enabled: Boolean, nowEpochMs: Long, onToggle: () -> Unit) {
    val format = rememberRvFormat()
    val updating = sub.id in LocalRvUpdating.current
    var deleting by remember { mutableStateOf(false) }
    RvMenuAnchor(rvSubscriptionMenu(sub) { deleting = true }) { menu, actions ->
        RvFoldRow(
            R.drawable.rv_sym_rss_feed,
            sub.name,
            rvSubscriptionUsage(sub, nowEpochMs) ?: pluralStringResource(R.plurals.rv_nodes_nodes, sub.nodes, sub.nodes),
            sub.leftBytes?.let { format.bytes(it).toString() }.orEmpty(),
            open,
            enabled,
            onToggle,
            actions,
            menu,
            busy = updating,
        )
    }
    val delete = LocalRvRowActions.current.deleteSubscription
    RvDeleteSubscriptionSheet(
        sub.takeIf { deleting },
        onConfirm = {
            deleting = false
            delete?.invoke(it.id)
        },
        onDismiss = { deleting = false },
    )
}

/**
 * The node lists before the catalog is read (the pickers' and the main node's page's `loading`), as after process death:
 * a section's card, its 訂閱 row's skeleton over its nodes' rows' (latency over change, the info mark's room) to the
 * window's foot, so the list's place shows that nodes are coming, never the empty state.
 */
@Composable
internal fun RvNodeSectionSkeleton() {
    RvGutter {
        RvSkeletonCard {
            RvSkeletonRow(0, RvSkeletonText.Mixed, RvSkeletonEnd.Value, chevron = true, titleKeepWords = false)
            repeat(rvSkeletonRowsToFill()) { RvSkeletonRow(it + 1, RvSkeletonText.Mixed, RvSkeletonEnd.LatencyLines, titleKeepWords = false, infoMark = true) }
        }
    }
}

/**
 * 節點's row with an info mark at its end: a tap picks the node, the mark opens its page, and a long press opens its
 * menu (設為主節點, 測試延遲, 詳情, 複製分享連結), or its page where the sample offers no menus. A page may show the node
 * under another [title] (a name without its emoji), put [lead] before the line under it (the network a node is chosen on,
 * its Score mark) and draw its leading disc itself with [mark], told whether the node is chosen. With [pickInMenu] false
 * the menu leaves 設為主節點 out: a page where a tap opens the node rather than picking it (訂閱's 設定檔內 card). The menu
 * offers 設為主節點 unless the node is already the main one on both networks ([mainForBoth]): one chosen for TCP or UDP
 * alone can still be made the main node of both.
 */
@Composable
internal fun RvNodePickRow(
    node: RvNode,
    label: String,
    current: Boolean,
    order: Int,
    onPick: (String) -> Unit,
    onDetail: (String) -> Unit,
    title: String = rvNodeTitle(node),
    lead: String? = null,
    mark: (@Composable (current: Boolean) -> Unit)? = null,
    pickInMenu: Boolean = true,
    mainForBoth: Boolean = current,
) {
    // A node no member of the main group carries cannot be picked: its row is faded and is no button. Its long press,
    // its menu's TalkBack actions and its info mark stay.
    val canPick = !pickInMenu || LocalRvRowActions.current.canPick(node.id)
    // While the page takes no pick a row keeps its look but offers no tap.
    val picks = canPick && (!pickInMenu || LocalRvRowActions.current.picks)
    // Each row is a layer of its own: a row composed after the others records itself, not the whole card again.
    RvMenuAnchor(rvNodeMenu(node, mainForBoth, onPick.takeIf { pickInMenu }, onDetail), Modifier.graphicsLayer {}) { menu, actions ->
        val longPress = menu ?: { onDetail(node.id) }
        // A row with no tap takes no press, so the long press is the row's own.
        val hold = if (picks) Modifier else Modifier.pointerInput(node.id) { detectTapGestures(onLongPress = { longPress() }) }
        RvRow(
            { if (mark != null) mark(current) else RvNodeDisc(node, RvNodesSize.rowFlag, Modifier.rvSharedFlag(node.id), current = current) },
            title,
            rvNodeSubtitle(node, lead, placeLabel = label),
            hold.rvNodeCurrentState(current).then(actions),
            onClick = { onPick(node.id) }.takeIf { picks },
            enabled = canPick,
            onLongClick = longPress,
            titleKeepWords = false,
        ) { RvNodeTrailing(node, order, onDetail) }
    }
}

/** The row's latency and change, then the info mark that opens the node's page, on the latency's line ([RvRowEnd]). */
@Composable
internal fun RvNodeTrailing(node: RvNode, order: Int, onDetail: (String) -> Unit) {
    val details = stringResource(R.string.rv_nodes_details_of, rvNodeTitle(node))
    RvRowEnd({ RvLatencyChange(node.latencyMs, node.changeMs, node.timedOut, order, node.id) }) {
        RvEndMark(R.drawable.rv_sym_info, details) { onDetail(node.id) }
    }
}

/** Whether [query] (trimmed) is in the node's name, short code, protocol or place [label], ignoring case. */
internal fun RvNode.matches(query: String, label: String): Boolean =
    query.isEmpty() || listOf(name, short, protocol, label).any { it.contains(query, ignoreCase = true) }

/** Each of [nodes]' place in the screen's language, by id. */
@Composable
internal fun rememberRvPlaceLabels(nodes: List<RvNode>): Map<String, String> {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(nodes, resources, configuration) { nodes.associate { it.id to resources.getString(it.place.label) } }
}

/** [source]'s nodes of [nodes] (a subscription's, or 設定檔內's) in [order], kept while they stay: a search does not sort them again. */
@Composable
internal fun rememberRvSectionNodes(nodes: List<RvNode>, source: String, order: RvNodeSort, titles: (RvNode) -> String): List<RvNode> =
    remember(nodes, source, order, titles) { rvSectionOrder(nodes.filter { it.subscriptionId == source }, order, titles) }
