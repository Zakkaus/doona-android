package dev.doona.android.feature.connections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NAV_CONNECTIONS
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvAppDisc
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvChipPick
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvEndSub
import dev.doona.android.designsystem.rv.RvEndValue
import dev.doona.android.designsystem.rv.RvEndValues
import dev.doona.android.designsystem.rv.RvFilterChipRow
import dev.doona.android.designsystem.rv.RvFloatingNav
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGlass
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvLazyTabPage
import dev.doona.android.designsystem.rv.RvLongPressTiming
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPart
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSearchField
import dev.doona.android.designsystem.rv.RvSearchPill
import dev.doona.android.designsystem.rv.RvSkeletonCard
import dev.doona.android.designsystem.rv.RvSkeletonEnd
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonLine
import dev.doona.android.designsystem.rv.RvSkeletonRow
import dev.doona.android.designsystem.rv.RvSkeletonSize
import dev.doona.android.designsystem.rv.RvSkeletonText
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvTabHeader
import dev.doona.android.designsystem.rv.RvValueFade
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rvCardRim
import dev.doona.android.designsystem.rv.rvItem
import dev.doona.android.designsystem.rv.rvKeepRuns
import dev.doona.android.designsystem.rv.rvShimmer
import dev.doona.android.designsystem.rv.rvSkeletonRowsToFill
import dev.doona.android.feature.model.RvRuleEnd
import dev.doona.android.honk.wide
import java.math.BigInteger

/** Where the 連線 tab leads: a connection's page, the search ([query] null ends it), the other tabs, and 全部關閉. */
internal class RvConnectionsRoutes(
    val open: (String) -> Unit = {},
    val query: (String?) -> Unit = {},
    val tab: (Int) -> Unit = {},
    val closeAll: (List<String>) -> Unit = {},
)

/**
 * 連線, the third of the four tabs, in the language of 節點: the tabs' bar, its capsule 搜尋連線; the app and order chips
 * as its control row (the app chip keeps one app's connections, while one is open, and lists the apps known by their
 * owner), then a caption counting the open connections and their bytes as the list's header over one card of the
 * connections open now ([connections], newest first), each its app's icon, where it went over the app and the rule's group, and its
 * bytes over how long it has been open. A connection opens its page. The capsule starts a search ([query] set): it
 * becomes the field, the count of matches replaces the caption and the chips, and the card keeps the connections whose
 * host, app, group or node holds the query; back ends it. With the VPN not running ([connected] false, the card titled [off]), or nothing matching, the card says
 * so in the library's empty caption, with no action: 連線 is 活動's. While connections are listed, the bar's round button
 * 全部關閉 asks before it closes the ones listed. Host names are shown from memory and never logged
 * (D21).
 */
@Composable
internal fun RvConnectionsPage(
    connections: List<RvConnection>,
    routes: RvConnectionsRoutes = RvConnectionsRoutes(),
    query: String? = null,
    connected: Boolean = true,
    nowEpochMs: Long,
    loaded: Boolean = true,
    truncatedTotal: Long? = null,
    banner: RvNotice? = null,
    closing: Boolean = false,
    off: Int = R.string.rv_conn_off_title,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val scroll = rememberLazyListState()
    val hint = stringResource(R.string.rv_conn_search)
    var order by rememberSaveable { mutableIntStateOf(R.string.rv_conn_newest) }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    // A search, which hides the chips, looks through every app.
    val picked = app?.takeIf { query == null && connections.any { c -> c.packageName == it } }
    // The picked app's last connection closed: the filter ends with it, not to come back by itself with its next one.
    val gone = loaded && app != null && query == null && picked == null
    if (gone) LaunchedEffect(Unit) { app = null }
    val shown = remember(connections, query, order, picked) {
        val ofApp = if (picked == null) connections else connections.filter { it.packageName == picked }
        val matches = if (query.isNullOrBlank()) ofApp else ofApp.filter { c -> listOfNotNull(c.host, c.app, c.group?.name, c.node?.name).any { it.contains(query, ignoreCase = true) } }
        if (order == R.string.rv_conn_oldest) matches.sortedWith(compareBy(nullsLast()) { it.startedAtEpochMs }) else matches
    }
    // The bar has no close: back ends a search. The field's keyboard goes down on the first back ([RvSearchField]),
    // and a predictive back the finger takes back keeps the search, as this handler only runs on a back that ends.
    BackHandler(enabled = query != null) { routes.query(null) }
    // Only the capsule's tap brings the keyboard up: a search kept while a connection's page was open is not started anew.
    var tapped by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf<List<String>?>(null) }
    val head = headOf(connected, loaded, query, banner)
    RvLazyTabPage(
        insets,
        scroll = scroll,
        field = { glass, modifier ->
            if (query == null) {
                RvSearchPill({
                    tapped = true
                    routes.query("")
                }, modifier, glass, hint = hint)
            } else {
                SearchField(glass, query, tapped, routes, modifier, hint)
            }
        },
        actions = closeAllButton(head != Head.Bare && (closing || shown.isNotEmpty()), closing) { asked = shown.map { it.id } },
        overlay = { glass ->
            RvFloatingNav(RV_NAV_CONNECTIONS, routes.tab, glass, scroll, insets, Modifier.align(Alignment.BottomCenter))
        },
    ) {
        // Each header is an item of its own, as the list's states are: the old fades out, the new fades in, and the rows
        // move once to the new height (the item's placement, not a height tween they would chase). The count and the
        // summary follow the list as it changes.
        item(key = head.name) {
            Header(rvItem(), head, insets, shown.size, { Summary(connections, truncatedTotal, loaded) }) { Filters(connections, loaded, picked, { app = it }, order) { order = it } }
        }
        // One item always, so the banner's slot grows and shrinks it as it comes and goes.
        item(key = BANNER) { RvGutter(banner = banner) {} }
        states(shown, query, connected, off, loaded, banner, nowEpochMs, routes.open)
        if (connected && loaded && truncatedTotal != null) item(key = SCOPE) { RvFootnote(stringResource(R.string.rv_conn_loaded_scope, connections.size, truncatedTotal), rvItem(), whole = true) }
    }
    CloseAllSheet(asked, { asked = null }, routes.closeAll)
}

/**
 * The list under the header: the tunnel off, the wait for the first read, an empty list or search, or the rows of
 * [shown]. Each state of the list is an item of its own, so going from one to another fades the one out and the other
 * in, and a row stays put (keyed by its connection) while the list is read again.
 */
private fun LazyListScope.states(
    shown: List<RvConnection>,
    query: String?,
    connected: Boolean,
    off: Int,
    loaded: Boolean,
    banner: RvNotice?,
    nowEpochMs: Long,
    open: (String) -> Unit,
) {
    when {
        !connected -> item(key = OFF) { Disconnected(off, rvItem()) }

        !loaded -> if (banner == null) item(key = WAIT) { Waiting(rvItem()) }

        shown.isEmpty() -> item(key = if (query.isNullOrBlank()) EMPTY else NONE) {
            RvGutter(rvItem()) {
                if (query.isNullOrBlank()) {
                    RvEmptyCaption(stringResource(R.string.rv_conn_empty_title), stringResource(R.string.rv_conn_empty_line))
                } else {
                    RvEmptyCaption(stringResource(R.string.rv_conn_none_title), stringResource(R.string.rv_conn_none_line))
                }
            }
        }

        else -> itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
            // The rows read as one card: only the first and the last round its corners.
            val top = Rv.cardRadius * (if (i == 0) 1 else 0)
            val bottom = Rv.cardRadius * (if (i == shown.lastIndex) 1 else 0)
            Box(rvItem().padding(horizontal = RvSpace.gutter).testTag(RvPart.CARD_ROW).clip(RoundedCornerShape(top, top, bottom, bottom)).background(Rv.colors.card).rvCardRim(first = i == 0, last = i == shown.lastIndex)) {
                RvLongPressTiming { RvConnectionRow(c, nowEpochMs) { open(c.id) } }
            }
        }
    }
}

/** The list's header for [head]: nothing, the chips over the [summary], or how many of a search match. */
@Composable
private fun Header(modifier: Modifier, head: Head, insets: WindowInsets, matches: Int, summary: @Composable () -> Unit, filters: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        when (head) {
            Head.Bare -> RvTabHeader(insets)
            Head.Summary -> RvTabHeader(insets, caption = { summary() }, control = filters)
            Head.Matches -> RvTabHeader(insets, caption = { RvCaption(pluralStringResource(R.plurals.rv_conn_matches, matches, matches)) })
        }
    }
}

/** The bar's 全部關閉 while connections are [listed], busy and not to be asked again while it is [closing]; no button otherwise. */
@Composable
private fun closeAllButton(listed: Boolean, closing: Boolean, ask: () -> Unit): (@Composable (RvGlass) -> Unit)? {
    if (!listed) return null
    val label = stringResource(R.string.rv_conn_close_all)
    return { glass -> RvGlassButton(glass, R.drawable.rv_sym_link_off, label, { if (!closing) ask() }, busy = closing) }
}

/** 全部關閉's question about the connections [ids] listed when it was tapped; null while none is asked. */
@Composable
private fun CloseAllSheet(ids: List<String>?, onDone: () -> Unit, onClose: (List<String>) -> Unit) {
    val count = ids?.size ?: 0
    RvConfirmSheet(
        ids != null,
        pluralStringResource(R.plurals.rv_conn_close_all_title, count, count),
        stringResource(R.string.rv_conn_close_all_body),
        stringResource(R.string.rv_conn_close_all),
        stringResource(R.string.rv_cancel),
        onConfirm = {
            ids?.let(onClose)
            onDone()
        },
        onDismiss = onDone,
    )
}

/** What the header shows: nothing under the bar with the tunnel off, or before the list is read in a search or after a failed read; the summary and the chips; or a search's count. */
private enum class Head {
    Bare,
    Summary,
    Matches,
}

private fun headOf(connected: Boolean, loaded: Boolean, query: String?, banner: RvNotice?) = when {
    !connected || (!loaded && (query != null || banner != null)) -> Head.Bare
    query == null -> Head.Summary
    else -> Head.Matches
}

private const val BANNER = "banner"
private const val SCOPE = "scope"
private const val OFF = "off"
private const val WAIT = "wait"
private const val EMPTY = "empty"
private const val NONE = "none"

/** Before the first read: a card of connection rows' skeletons, each as a row is laid out, running past the window's foot as the list does. */
@Composable
private fun Waiting(modifier: Modifier) {
    val loading = stringResource(R.string.rv_conn_loading)
    val rows = rvSkeletonRowsToFill()
    RvGutter(modifier) {
        RvSkeletonFade(true, { RvSkeletonCard(description = loading) { repeat(rows) { RvSkeletonRow(it, end = RvSkeletonEnd.Latency, titleKeepWords = false, subtitleKeepWords = false) } } }) {}
    }
}

/** The bar's capsule while searching: the field holding [query], with the cursor (and the keyboard) when the capsule was just [tapped]. */
@Composable
private fun SearchField(glass: RvGlass, query: String, tapped: Boolean, routes: RvConnectionsRoutes, modifier: Modifier, hint: String) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) {
        if (!tapped) return@LaunchedEffect
        // One frame later the field is placed and can take the focus.
        withFrameNanos {}
        focus.requestFocus()
    }
    RvSearchField(glass, query, { routes.query(it) }, modifier, focus, hint, onClose = { routes.query(null) })
}

/** The VPN is not running: nothing to list, under the [title] of where it stands. 連線 is 活動's; the page does not repeat it. */
@Composable
private fun Disconnected(title: Int, modifier: Modifier) {
    RvGutter(modifier) { RvEmptyCaption(stringResource(title), stringResource(R.string.rv_conn_off_line)) }
}

/** How many connections are open and what they moved each way: the list's header, under the chips; its skeleton until they are [loaded]. */
@Composable
private fun Summary(connections: List<RvConnection>, truncatedTotal: Long?, loaded: Boolean) {
    val format = rememberRvFormat()
    fun total(bytes: (RvConnection) -> ULong?): BigInteger? {
        if (truncatedTotal != null) return null
        return connections.sumOf { bytes(it)?.wide() ?: return null }
    }
    val down = format.bytes(total(RvConnection::downBytes)).toString()
    val up = format.bytes(total(RvConnection::upBytes)).toString()
    val count = truncatedTotal ?: connections.size.toLong()
    RvSkeletonFade(!loaded, { RvSkeletonLine(Rv.type.rowSub, RvSkeletonSize.CAPTION, Modifier.rvShimmer(), RvSkeletonText.Mixed) }, alignment = Alignment.TopStart) {
        RvCaption(rvKeepRuns(pluralStringResource(R.plurals.rv_conn_summary, count.toInt(), count, down, up)))
    }
}

/** The app and order chips, the header's control row: one at each end of the gutter. With no app known, the app chip has no menu; before the list is [loaded], neither has. */
@Composable
private fun Filters(connections: List<RvConnection>, loaded: Boolean, picked: String?, onApp: (String?) -> Unit, order: Int, onOrder: (Int) -> Unit) {
    val choices = listOf(R.string.rv_conn_newest, R.string.rv_conn_oldest).map { label ->
        RvMenuItem(stringResource(label), R.drawable.rv_sym_schedule) { onOrder(label) }
    }
    val all = stringResource(R.string.rv_conn_all_apps)
    val owned = connections.filter { it.packageName.isNotEmpty() }.distinctBy { it.packageName }.sortedBy { it.app }
    val apps = if (owned.isEmpty()) emptyList() else listOf(RvMenuItem(all, R.drawable.rv_sym_apps) { onApp(null) }) + owned.map { RvMenuItem(it.app, R.drawable.rv_sym_apps, app = it.packageName) { onApp(it.packageName) } }
    RvFilterChipRow(RvChipPick(owned.firstOrNull { it.packageName == picked }?.app ?: all, items = apps), RvChipPick(stringResource(order), items = if (loaded) choices else emptyList()))
}

/**
 * One connection: the app's own icon; host:port, cut in the middle when it is too long, so the start of the name and
 * the port both stay; the app's name and the rule's group (or 直連) under it; and at the end, as a node row's latency
 * over its change, the bytes it moved both ways over how long it has been open. A tap or a long press opens its page
 * ([onClick]), which splits the bytes and shows the whole host.
 */
@Composable
internal fun RvConnectionRow(connection: RvConnection, nowEpochMs: Long, onClick: () -> Unit) {
    val format = rememberRvFormat()
    val bytes = format.bytes(connection.totalBytes).toString()
    val age = connection.startedAtEpochMs?.let { rvAge((nowEpochMs - it) / MS_PER_SECOND) } ?: RV_NO_VALUE
    RvRow(
        { RvAppDisc(connection.packageName) },
        connection.endpoint,
        listOfNotNull(connection.app.ifEmpty { null }, connection.targetName()).joinToString(SEPARATOR),
        onClick = onClick,
        onLongClick = onClick,
        titleLines = 1,
        titleOverflow = TextOverflow.MiddleEllipsis,
        subtitleKeepWords = false,
    ) {
        RvEndValues {
            // The bytes cross-fade as the figure shown changes, as 活動's day usage does; the age only counts.
            RvValueFade(bytes, Alignment.TopEnd) { RvEndValue(it) }
            RvEndSub(age)
        }
    }
}

/** How long a connection has been open: seconds under a minute, minutes under an hour, then hours and minutes. */
@Composable
internal fun rvAge(seconds: Long): String = when {
    seconds < SECONDS_PER_MINUTE -> stringResource(R.string.rv_conn_seconds, seconds.toInt())
    seconds < SECONDS_PER_HOUR -> stringResource(R.string.rv_conn_minutes, (seconds / SECONDS_PER_MINUTE).toInt())
    else -> stringResource(R.string.rv_duration, (seconds / SECONDS_PER_HOUR).toInt(), (seconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE).toInt())
}

internal const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L

/** Where a connection went: its group's or standalone node's name, 直連, 拒絕 or a missing group; null when honk recorded no outbound. */
@Composable
internal fun RvConnection.targetName(): String? = group?.name ?: node?.name ?: end?.let {
    stringResource(
        when (it) {
            RvRuleEnd.Direct -> R.string.mode_direct
            RvRuleEnd.Reject -> R.string.rv_policy_reject
            RvRuleEnd.Missing -> R.string.rv_policy_target_missing
        },
    )
}
