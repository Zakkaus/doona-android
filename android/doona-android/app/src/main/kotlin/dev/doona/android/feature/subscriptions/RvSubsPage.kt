package dev.doona.android.feature.subscriptions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.LocalRvUpdating
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvAddMenuButton
import dev.doona.android.designsystem.rv.RvBusy
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvEmptyState
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvGlass
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvLongPressMenu
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.designsystem.rv.RvNavEnd
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvProgress
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvRowRemove
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSkeletonCard
import dev.doona.android.designsystem.rv.RvSkeletonCards
import dev.doona.android.designsystem.rv.RvSkeletonGoal
import dev.doona.android.designsystem.rv.RvSkeletonRow
import dev.doona.android.designsystem.rv.RvSkeletonText
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rvFirstNotice
import dev.doona.android.designsystem.rv.rvRemoveTrailing
import dev.doona.android.designsystem.rv.rvYields
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.SubscriptionFetchDetails
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.reasonRes
import dev.doona.android.feature.rvReasonLine

/**
 * What the subscriptions page shows: the subscriptions, now (for their end dates), the one whose last update failed, the
 * one asked to delete, and the one the core would not delete, each failure with the core's code for why.
 */
@Immutable
internal data class RvSubsState(
    val subscriptions: List<RvSubscription>,
    val nowEpochMs: Long,
    val failed: RvSubFailure? = null,
    val deletingId: String? = null,
    val deleteFailed: RvSubFailure? = null,
)

/** A subscription [id] the core refused an action on, with its [code] for why. */
@Immutable
internal data class RvSubFailure(val id: String, val code: ErrorCode, val fetch: SubscriptionFetchDetails? = null)

/**
 * Where the subscriptions page leads: back, a subscription's page, the add page; and what it asks for.
 */
internal class RvSubsActions(
    val back: () -> Unit = {},
    val open: (String) -> Unit = {},
    val add: () -> Unit = {},
    val update: (String) -> Unit = {},
    val updateAll: () -> Unit = {},
    val delete: (String?) -> Unit = {},
    val confirmDelete: (String) -> Unit = {},
)

/**
 * 訂閱: a pushed page with the large title and 更新全部訂閱 in the bar. A failed update or delete shows the banner first,
 * with 重試; a failed delete, the latest thing the user asked for, takes the place.
 * Each subscription is a card: its row (name, node count and last update, chevron to its page), then what it has used
 * of its quota and when it ends over the progress bar. A long press on a card opens 更新, 編輯 and 刪除; 刪除 asks in
 * the confirm sheet. 新增 floats at the bottom, a menu of 新增訂閱 and, with [addNode], 新增節點 (owner, 2026-11-26 21:58).
 * With no subscription there is nothing to update: the bar's 更新全部訂閱 gives way, and the empty state shows. While [loading]
 * (before the engine is ready) the cards are skeletons of subscription cards ([SubsSkeleton]), and the cards fade in
 * over them in place; the title and the bar's actions are there from the start. [extra] (the 設定檔內 card) follows the
 * subscription cards once they are loaded, as the list's last row while [extraShown] (leaving, it draws what it last
 * showed); [extraKeepsPage] keeps the page for it when there is no subscription (nodes
 * added by hand), with nothing to update. [banner] (what the last add or node delete did) takes the banner's place first.
 * With [removable] each subscription's row ends with the remove control (its place empty for one declared in an included
 * file, whose 刪除 says why), which asks in the same sheet; 新增 stays
 * the bottom button (owner, q-add-primary 2026-11-26).
 */
@Composable
internal fun RvSubsPage(
    state: RvSubsState,
    actions: RvSubsActions,
    loading: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
    extraKeepsPage: Boolean = false,
    extraShown: Boolean = extra != null,
    banner: RvNotice? = null,
    addNode: (() -> Unit)? = null,
    removable: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_subscriptions)
    val updateAll: (@Composable (RvGlass) -> Unit)? = if (state.subscriptions.isEmpty()) {
        null
    } else {
        { glass -> RvGlassButton(glass, R.drawable.rv_stats_ic_sync, stringResource(R.string.rv_stats_update_all), actions.updateAll) }
    }
    // One 新增 for both kinds, the same menu as 全部規則's (owner, 2026-11-26 21:58).
    val items = listOfNotNull(
        RvMenuItem(stringResource(R.string.rv_subs_add_subscription), R.drawable.rv_sym_rss_feed, onClick = actions.add),
        addNode?.let { RvMenuItem(stringResource(R.string.rv_subs_add_node), R.drawable.rv_sym_link, onClick = it) },
    )
    val add: @Composable () -> Unit = { RvAddMenuButton(stringResource(R.string.rv_list_add), items) }
    // A failed update's banner waits for the cards: while they load it is not known yet.
    val failed = if (loading) {
        null
    } else {
        state.deleteFailed?.let { f -> state.subscriptions.firstOrNull { it.id == f.id }?.let { rvDeleteFailedBanner(it, f.code) { actions.confirmDelete(it.id) } } }
            ?: state.failed?.let { f -> state.subscriptions.firstOrNull { it.id == f.id }?.let { rvFailedBanner(it, f.code, f.fetch) { actions.update(it.id) } } }
    }
    RvScrollPage(title, insets, onBack = actions.back, actions = updateAll, bottomAction = add) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        // The 設定檔內 card is the list's last row, so it comes and goes with its gap as a card does.
        val rows: List<Any> = state.subscriptions + listOfNotNull(EXTRA.takeIf { extra != null && extraShown })
        val empty = !loading && rows.isEmpty() && !extraKeepsPage
        RvGutter(banner = rvFirstNotice(banner.takeUnless { loading }, failed)) {
            Box(Modifier.rvYields(empty)) {
                RvSkeletonCards(loading, { SubsSkeleton(state.subscriptions) }) {
                    RvItems(rows, { if (it is RvSubscription) it.id else EXTRA }, RvSpace.cardGap) { row ->
                        if (row is RvSubscription) SubscriptionCard(row, actions, state.nowEpochMs, if (removable) RvRowRemove({ actions.delete(row.id) }.takeIf { row.deleteHeld == null }) else null) else extra?.invoke()
                    }
                }
            }
        }
        RvEmptyState(empty, stringResource(R.string.rv_empty_subscription), stringResource(R.string.rv_empty_subscription_line), null, {})
    }
    val deleting = state.subscriptions.firstOrNull { it.id == state.deletingId }
    RvDeleteSubscriptionSheet(deleting, { actions.confirmDelete(it.id) }, { actions.delete(null) })
}

@Composable
internal fun RvDeleteSubscriptionSheet(deleting: RvSubscription?, onConfirm: (RvSubscription) -> Unit, onDismiss: () -> Unit) {
    RvConfirmSheet(
        visible = deleting != null,
        title = stringResource(R.string.rv_sub_delete_title, deleting?.name.orEmpty()),
        body = pluralStringResource(R.plurals.rv_sub_delete_body, deleting?.nodes ?: 0, deleting?.nodes ?: 0),
        confirm = stringResource(R.string.rv_menu_delete),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = { deleting?.let(onConfirm) },
        onDismiss = onDismiss,
        titleKeepWords = false,
    )
}

/** The key of [RvSubsPage]'s row for its extra card. */
private val EXTRA = Any()

/**
 * Failures after which the last nodes honk published are still the ones in use: honk refused the new ones, fetched
 * none, refused the request before it began (busy or unavailable), or was not asked (local network access refused).
 */
private val KEEPS_NODES = setOf(ErrorCode.PublicationRejected, ErrorCode.FetchFailed, ErrorCode.ParseFailed, ErrorCode.DnsFailed, ErrorCode.NoNodes, ErrorCode.TooLarge, ErrorCode.Busy, ErrorCode.LocalNetwork)

/**
 * The banner of a subscription whose last update failed, an error: why ([code]), that it keeps its last nodes when the
 * failure shows honk did not change them (none to keep, for one that never delivered a node), and 重試 updates it again. New nodes honk published while it runs degraded
 * are a warning that says so; an update honk did not confirm says only that. Neither claims a node count: the page's
 * own count is read again.
 */
@Composable
internal fun rvFailedBanner(sub: RvSubscription, code: ErrorCode, fetch: SubscriptionFetchDetails? = null, onRetry: () -> Unit): RvNotice {
    val fetchFailure = rvAddFailure(code, fetch)
    // A subscription that never delivered a node has none to keep.
    val kept = if (sub.nodes == 0 && sub.updatedAtEpochMs == null) stringResource(R.string.rv_sub_no_nodes_yet) else pluralStringResource(R.plurals.rv_sub_kept_nodes, sub.nodes, sub.nodes)
    val specific = code in KEEPS_NODES && fetchFailure !is RvAddFailure.NotSaved && fetchFailure != RvAddFailure.Unreachable
    val reason = when {
        code == ErrorCode.PublicationDegraded -> stringResource(code.reasonRes())

        specific -> stringResource(R.string.rv_sentences, subscriptionFailureReason(fetchFailure), kept)

        code == ErrorCode.FetchFailed && sub.lastFetchError != null ->
            stringResource(R.string.rv_sentences, rvRecentFetchError(sub, sub.lastFetchError), kept)

        code in KEEPS_NODES -> rvReasonLine(code, kept)

        else -> stringResource(code.reasonRes())
    }
    return RvNotice(
        if (code == ErrorCode.PublicationDegraded) RvNoticeKind.Warning else RvNoticeKind.Error,
        stringResource(if (code == ErrorCode.PublicationDegraded) R.string.rv_sub_degraded_title else R.string.rv_sub_failed_title, sub.name),
        reason,
        stringResource(R.string.rv_retry),
        onRetry,
        titleKeepWords = false,
        reasonMaxLines = Int.MAX_VALUE.takeUnless { code == ErrorCode.PublicationDegraded },
    )
}

/** [sub]'s last failure [code], in the words of adding a subscription when honk's details give an HTTP status or say more than [code]. */
@Composable
private fun rvRecentFetchError(sub: RvSubscription, code: ErrorCode): String {
    val failure = sub.lastFetchDetails?.let { rvAddFailure(code, it) }
    // A refused status reads as any other: the add flow advises another User-Agent for it.
    val status = (failure as? RvAddFailure.Refused)?.status ?: (failure as? RvAddFailure.HttpStatus)?.status
    val reason = when {
        status != null -> stringResource(R.string.rv_add_http_status, status)
        failure == RvAddFailure.Timeout || failure == RvAddFailure.Tls || failure == RvAddFailure.Compression || failure == RvAddFailure.Redirect -> subscriptionFailureReason(failure)
        else -> stringResource(code.reasonRes())
    }
    return stringResource(R.string.rv_recent_fetch_error, reason)
}

/** The banner of a subscription the core would not delete, an error: why ([code]), nothing changed, and 重試 deletes it again. */
@Composable
internal fun rvDeleteFailedBanner(sub: RvSubscription, code: ErrorCode, onRetry: () -> Unit) = RvNotice(
    RvNoticeKind.Error,
    if (code == ErrorCode.NotFound) sub.name else stringResource(R.string.rv_sub_delete_failed_title, sub.name),
    if (code == ErrorCode.NotFound) stringResource(R.string.rv_delete_unknown) else rvReasonLine(code, stringResource(R.string.rv_sub_delete_failed_reason)),
    stringResource(R.string.rv_retry),
    onRetry,
    titleKeepWords = false,
)

/** The banner of a User-Agent the core would not save, an error: why ([code]), it is unchanged, and 重試 saves it again. */
@Composable
internal fun rvAgentFailedBanner(code: ErrorCode, onRetry: () -> Unit) = RvNotice(
    RvNoticeKind.Error,
    stringResource(R.string.rv_sub_agent_failed_title),
    rvReasonLine(code, stringResource(R.string.rv_sub_agent_failed_reason)),
    stringResource(R.string.rv_retry),
    onRetry,
    titleKeepWords = false,
)

/**
 * A subscription: its row, with a busy bar before the chevron while it updates ([LocalRvUpdating], as the node picker's
 * row), then its use; with [remove] the remove control stands in the chevron's place.
 */
@Composable
private fun SubscriptionCard(sub: RvSubscription, actions: RvSubsActions, nowEpochMs: Long, remove: RvRowRemove?) {
    val menu = rvSubscriptionMenu(onUpdate = { actions.update(sub.id) }, onEdit = { actions.open(sub.id) }, onDelete = { actions.delete(sub.id) }, deleteHeld = sub.deleteHeld)
    val updating = sub.id in LocalRvUpdating.current
    RvCard {
        RvLongPressMenu(menu, onClick = { actions.open(sub.id) }) { press ->
            Column(press) {
                val removeLabel = stringResource(R.string.rv_list_remove, sub.name)
                // Entering or leaving 編輯, the chevron gives way to the remove control, or comes back, beside it.
                val end = rvRemoveTrailing(remove, removeLabel) { SubscriptionEnd(updating) }
                // A degraded publication did apply the new nodes; the banner tells it.
                val error = sub.lastFetchError?.takeIf { !updating && it != ErrorCode.PublicationDegraded }
                val subtitle = error?.let { rvRecentFetchError(sub, it) } ?: rvNodesUpdated(sub)
                RvRow({ RvIconDisc(R.drawable.rv_sym_rss_feed) }, sub.name, subtitle, titleKeepWords = false, subtitleError = error != null) {
                    if (remove == null) {
                        end?.invoke()
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // The bar fades in and out before the remove control, as the chevron's does (RvNavEnd).
                            RvFadeThrough(updating, "busy", alignment = Alignment.CenterEnd) { if (it) RvBusy(Modifier.width(RvSize.busy)) }
                            end?.invoke()
                        }
                    }
                }
                Usage(sub, nowEpochMs)
            }
        }
    }
}

/** A subscription row's end: the chevron, after a busy bar while it updates. */
@Composable
private fun SubscriptionEnd(updating: Boolean) = RvNavEnd(busy = updating)

/**
 * 訂閱's cards while it loads: subscription cards, each its row (the name over its nodes and update, the chevron's room)
 * and its quota's goal. The names of the [subscriptions] are known before the engine is ready and take their lines, so a
 * name that wraps keeps its row's height; the figures are bars.
 */
@Composable
private fun SubsSkeleton(subscriptions: List<RvSubscription>) {
    repeat(SKELETON_CARDS) {
        RvSkeletonCard {
            RvSkeletonRow(it, RvSkeletonText.Mixed, chevron = true, title = subscriptions.getOrNull(it)?.name, titleKeepWords = false)
            RvSkeletonGoal()
        }
    }
}

/** The subscription cards the skeleton shows: two, as Revolut's list skeleton shows two rows (revolut-UX §11). */
private const val SKELETON_CARDS = 2

/**
 * Used of total at the start and the end date as of [nowEpochMs] at the end, over the quota's bar (Revolut's goal card,
 * #13). A subscription that reports no use leaves the end date (or that it gives none) alone at the start, with no bar.
 */
@Composable
private fun Usage(sub: RvSubscription, nowEpochMs: Long) {
    val format = rememberRvFormat()
    val total = format.bytes(sub.totalBytes)
    val ends = sub.expiresAtEpochMs?.let { stringResource(R.string.rv_expires, format.expiry(it, nowEpochMs)) } ?: stringResource(R.string.rv_subs_no_expiry)
    Column(Modifier.padding(start = RvSpace.rowPadding, end = RvSpace.rowPadding, bottom = RvSpace.rowPadding)) {
        Row {
            if (sub.usedBytes != null || sub.totalBytes != null) {
                val used = stringResource(R.string.rv_subs_used, format.usedOf(sub.usedBytes, total), total.toString())
                RvText(used, Rv.type.rowSub, Modifier.weight(1f), color = Rv.colors.textSecondary)
                Spacer(Modifier.width(RvSpace.trailingGap))
            }
            RvText(ends, Rv.type.rowSub, color = Rv.colors.textSecondary, align = TextAlign.End)
        }
        if (sub.usedBytes != null && sub.totalBytes != null && sub.totalBytes.signum() > 0) {
            Spacer(Modifier.height(RvSpace.barGap))
            RvProgress(sub.usedBytes.toFloat() / sub.totalBytes.toFloat())
        }
    }
}

/** `32 個節點 / 06:00 更新`, or `0 個節點 / 尚未更新` for a subscription never fetched. */
@Composable
internal fun rvNodesUpdated(sub: RvSubscription): String {
    val nodes = pluralStringResource(R.plurals.rv_nodes_nodes, sub.nodes, sub.nodes)
    val at = sub.updatedAtEpochMs ?: return stringResource(R.string.rv_subs_nodes_not_updated, nodes)
    return stringResource(R.string.rv_subs_nodes_updated, nodes, rememberRvFormat().time(at))
}

/**
 * A subscription's menu: 更新, 編輯, then 刪除 set apart, its glyph in the error hue, held with its reason under it while
 * [deleteHeld] has one ([RvSubscription.deleteHeld]).
 */
@Composable
internal fun rvSubscriptionMenu(onUpdate: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, deleteHeld: Int? = null): List<RvMenuItem> = listOf(
    RvMenuItem(stringResource(R.string.rv_menu_update), R.drawable.rv_stats_ic_sync, onClick = onUpdate),
    RvMenuItem(stringResource(R.string.rv_menu_edit), R.drawable.rv_sym_edit, onClick = onEdit),
    RvMenuItem(
        stringResource(R.string.rv_menu_delete),
        R.drawable.rv_sym_delete,
        destructive = true,
        separated = true,
        enabled = deleteHeld == null,
        reason = deleteHeld?.let { stringResource(it) },
        onClick = onDelete,
    ),
)
