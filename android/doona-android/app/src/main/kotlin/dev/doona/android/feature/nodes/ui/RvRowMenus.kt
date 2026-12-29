package dev.doona.android.feature.nodes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvSubscription

/**
 * What the rows' long-press menus do (brief rv-gestures G3), given by the app's 節點 routes and by the running sample:
 * [useNode] makes a node the main one, [testNode] tests one node's latency, [copyLink] asks honk for a node's share link
 * and puts it on the clipboard (null: no 複製分享連結), [showQr] draws it as a QR code on a sheet (null: no 顯示 QR 碼),
 * [updateSubscription] updates one subscription,
 * [deleteSubscription] removes it, [deleteNode] asks to delete a node added by hand (設定檔內). The default does nothing
 * and offers no menu, as in the goldens and previews. [carried] are the nodes a pick can make the
 * main one (those a member of the main group carries); a row of any other node is faded, a tap on it picks nothing, and
 * its menu shows 設為主節點 disabled, as the node's page does. Null: every node. With [setsMain] false (the Global picker,
 * whose pick is not the main node) no menu offers 設為主節點. With [picks] false (a picker waiting on a read or a write) a
 * row keeps its look but offers no tap, and 設為主節點 is disabled.
 */
@Immutable
internal class RvRowActions(
    val useNode: ((String) -> Unit)? = null,
    val testNode: ((String) -> Unit)? = null,
    val updateSubscription: ((String) -> Unit)? = null,
    val deleteSubscription: ((String) -> Unit)? = null,
    val copyLink: ((String) -> Unit)? = null,
    val showQr: ((String) -> Unit)? = null,
    val deleteNode: ((String) -> Unit)? = null,
    val carried: Set<String>? = null,
    val setsMain: Boolean = true,
    val picks: Boolean = true,
) {
    /** Whether a pick can make [nodeId] the main node. */
    fun canPick(nodeId: String): Boolean = carried?.contains(nodeId) != false
}

internal val LocalRvRowActions = staticCompositionLocalOf { RvRowActions() }

/**
 * A node row's menu: 設為主節點 (left out for the main node or where [use] is null, disabled for a node no member of the
 * main group carries), 測試延遲 (where the page tests one node), 詳情 (its page, through [details]) and 複製分享連結
 * (honk's link through [RvRowActions.copyLink], to the clipboard; Android shows that it was copied), disabled for a node
 * honk never writes as a link ([RvNode.shareable]), and beside it 顯示 QR 碼 ([RvRowActions.showQr]) on the same terms; then, for a node added by hand (no subscription, 設定檔內) where the page can delete one,
 * 刪除節點 set apart, its glyph in the error hue, which asks first. [use] is the page's own switch: the picker's closes
 * it as a tap does. A page that neither tests nor deletes offers no menu.
 */
@Composable
internal fun rvNodeMenu(node: RvNode, current: Boolean, use: ((String) -> Unit)?, details: (String) -> Unit): List<RvMenuItem> {
    val actions = LocalRvRowActions.current
    val test = actions.testNode
    val delete = actions.deleteNode?.takeIf { node.subscription.isEmpty() }
    if (test == null && delete == null) return emptyList()
    val setMain = stringResource(R.string.rv_menu_set_main)
    val testLabel = stringResource(R.string.rv_test_latency)
    val detailsLabel = stringResource(R.string.rv_menu_details)
    val copy = stringResource(R.string.rv_menu_copy_link)
    val qr = stringResource(R.string.rv_menu_show_qr)
    val deleteLabel = stringResource(R.string.rv_node_delete)
    return buildList {
        if (use != null && !current && actions.setsMain) add(RvMenuItem(setMain, R.drawable.rv_nodes_ic_check_circle, enabled = actions.picks && actions.canPick(node.id)) { use(node.id) })
        if (test != null) add(RvMenuItem(testLabel, R.drawable.rv_sym_speed) { test(node.id) })
        add(RvMenuItem(detailsLabel, R.drawable.rv_sym_info) { details(node.id) })
        actions.copyLink?.let { copyLink -> add(RvMenuItem(copy, R.drawable.rv_sym_ios_share, enabled = node.shareable) { copyLink(node.id) }) }
        actions.showQr?.let { showQr -> add(RvMenuItem(qr, R.drawable.rv_sym_qr_code, enabled = node.shareable) { showQr(node.id) }) }
        if (delete != null) add(RvMenuItem(deleteLabel, R.drawable.rv_sym_delete, destructive = true, separated = true) { delete(node.id) })
    }
}

/**
 * A subscription row's menu: 更新, and 刪除 set apart, which runs [onDelete] to ask its question (the row's
 * [RvConfirmSheet]) where the sample can delete, held with its reason under it as [RvSubscription.deleteHeld] says.
 * 編輯 is left out: the picker has no subscription editor to open.
 */
@Composable
internal fun rvSubscriptionMenu(sub: RvSubscription, onDelete: () -> Unit): List<RvMenuItem> {
    val actions = LocalRvRowActions.current
    val update = actions.updateSubscription ?: return emptyList()
    val updateLabel = stringResource(R.string.rv_menu_update)
    val deleteLabel = stringResource(R.string.rv_menu_delete)
    val held = sub.deleteHeld?.let { stringResource(it) }
    return buildList {
        add(RvMenuItem(updateLabel, R.drawable.rv_stats_ic_sync) { update(sub.id) })
        if (actions.deleteSubscription != null) add(RvMenuItem(deleteLabel, R.drawable.rv_sym_delete, destructive = true, separated = true, enabled = held == null, reason = held, onClick = onDelete))
    }
}
