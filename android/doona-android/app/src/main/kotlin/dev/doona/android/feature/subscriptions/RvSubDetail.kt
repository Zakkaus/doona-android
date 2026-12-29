package dev.doona.android.feature.subscriptions

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonStatRow
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rvRowPress
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.SubscriptionFetchDetails
import dev.doona.android.feature.model.RvSubFormat
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.rvReasonLine
import dev.doona.android.feature.settings.rvIntervalLabel

/**
 * A subscription's page: which sheet is open, if any, the name or User-Agent being typed into it or the download [route], the code of the last rename the core refused ([renameFailed], why
 * under the field until the name changes; [renameUser] is the group whose filter held it), and the last update, User-Agent, interval, route or delete it refused
 * ([failed], a banner saying why over the page until the next try).
 */
@Immutable
internal data class RvSubDetailState(
    val sheet: RvSubSheet? = null,
    val name: String = "",
    val userAgent: String = "",
    val renameFailed: ErrorCode? = null,
    val failed: RvSubDetailFailure? = null,
    val route: String? = null,
    val renameUser: String? = null,
)

/** What the core refused on a subscription's page, with its [code] for why; 重試 asks for the same again. */
@Immutable
internal sealed interface RvSubDetailFailure {
    val code: ErrorCode

    data class Update(override val code: ErrorCode, val fetch: SubscriptionFetchDetails? = null) : RvSubDetailFailure

    /** Saving [userAgent] (null: back to the default). */
    data class UserAgent(override val code: ErrorCode, val userAgent: String?) : RvSubDetailFailure

    /** Saving an update interval of [seconds]. */
    data class Interval(override val code: ErrorCode, val seconds: Int) : RvSubDetailFailure

    /** Saving the download [route]. */
    data class Route(override val code: ErrorCode, val route: String) : RvSubDetailFailure

    data class Delete(override val code: ErrorCode) : RvSubDetailFailure
}

internal enum class RvSubSheet { Rename, UserAgent, Route, Delete }

/** A subscription fetched as the routing rules send it; with [ROUTE_DIRECT] and a group's name, a download route. */
internal const val ROUTE_ROUTING = "routing"

/** A subscription fetched straight from its host, past the routing rules. */
internal const val ROUTE_DIRECT = "direct"

/**
 * A subscription's page, pushed from 訂閱: the name as the large title; its key stats (nodes, used of its quota, end
 * date, last update, format); 更新 with the auto-update [interval] (seconds, 「—」 when unknown) and the User-Agent honk
 * fetches with. The interval opens 更新間隔 through [onInterval] when set. The
 * User-Agent opens a sheet with an empty field, the current one its placeholder: 儲存 saves what was typed through
 * [onUserAgent], and 恢復預設 sends null, back to honk's default. 下載路由 shows the [route] the subscription itself is
 * fetched by, 「—」 when unknown, and, when [onRoute] is set, opens a sheet of 按路由規則, 直連 and honk's [routeGroups], the current one
 * chosen; 儲存 sends a changed one. [cleared] says honk dropped the nodes after an edit,
 * with 立即更新. 訂閱 with the name
 * (重新命名 in a sheet with a field) and the link's host, which copies the link through [onCopyLink] when set; then 刪除訂閱 alone in its card, its glyph in the error hue,
 * asking in the confirm sheet, or held with where to delete it for a subscription declared in an included file. 立即更新 floats at the bottom, busy where it stands while [updating] (decision 2026-11-30), so no second update is sent. A saved name goes to [onRename], a confirmed delete to [onDelete].
 * Before [sub] is read the page is its title over a stat row's skeleton, and the page fades in over it; a failed read
 * shows [readFailure] alone.
 */
@Composable
internal fun RvSubDetail(
    sub: RvSubscription?,
    state: RvSubDetailState,
    onChange: (RvSubDetailState) -> Unit,
    onBack: () -> Unit,
    onUpdate: () -> Unit,
    onUserAgent: (String?) -> Unit = {},
    onInterval: (() -> Unit)? = null,
    onRename: (String) -> Unit = {},
    onDelete: () -> Unit = {},
    readFailure: RvNotice? = null,
    updating: Boolean = false,
    cleared: Boolean = false,
    onCopyLink: (() -> Unit)? = null,
    route: String? = ROUTE_ROUTING,
    routeGroups: List<String> = emptyList(),
    onRoute: ((String) -> Unit)? = null,
    interval: Int? = null,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val waiting = stringResource(R.string.rv_sub_section)
    val title = sub?.name ?: waiting
    RvScrollPage(
        title,
        insets,
        onBack = onBack,
        bottomAction = sub?.let { { RvPrimaryButton(stringResource(R.string.rv_sub_update_now), onUpdate, busy = updating) } },
    ) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        // Before the subscription is read its stat row waits under the title, and the page fades in over it under the
        // same bar and scroll; a failed read leaves its banner alone.
        RvSkeletonFade(sub == null && readFailure == null, { RvGutter { RvSkeletonStatRow(waiting) } }) {
            Column(Modifier.fillMaxWidth()) {
                if (sub == null) {
                    RvGutter(banner = readFailure) {}
                } else {
                    SubDetailBody(sub, state, onChange, readFailure, cleared, onUpdate, onUserAgent, interval, onInterval, onDelete, onCopyLink, route, onRoute)
                }
            }
        }
    }
    if (sub == null) return
    val close = { onChange(state.copy(sheet = null)) }
    val canRename = state.name.isNotBlank() && rvNameValid(state.name)
    val rename = {
        // Closes first: a refusal opens the sheet again, and closing on this state would shut it.
        close()
        onRename(state.name.trim())
    }
    RvConfirmSheet(
        visible = state.sheet == RvSubSheet.Rename,
        title = stringResource(R.string.rv_sub_rename),
        body = null,
        confirm = stringResource(R.string.rv_save),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = rename,
        onDismiss = close,
        confirmEnabled = canRename,
    ) { RvRenameField(state.name, state.renameFailed, state.renameUser, onDone = rename.takeIf { canRename }) { onChange(state.copy(name = it, renameFailed = null, renameUser = null)) } }
    RvConfirmSheet(
        visible = state.sheet == RvSubSheet.UserAgent,
        title = stringResource(R.string.rv_sub_user_agent),
        body = null,
        confirm = stringResource(R.string.rv_save),
        dismiss = stringResource(R.string.rv_sub_user_agent_reset),
        onConfirm = {
            // Closes first: the call clears the banner, and closing on this state would bring it back.
            close()
            onUserAgent(rvAgentOf(state.userAgent))
        },
        onDismiss = {
            close()
            // Already the default: nothing to write, and a write could drop the nodes.
            if (sub.userAgent != null) onUserAgent(null)
        },
        confirmEnabled = rvAgentOf(state.userAgent) != null && rvAgentValid(state.userAgent),
        onDismissRequest = close,
    ) { RvUserAgentField(state.userAgent, { onChange(state.copy(userAgent = it)) }, current = sub.userAgent) }
    RvRouteSheet(
        visible = state.sheet == RvSubSheet.Route,
        help = stringResource(R.string.rv_sub_route_help),
        current = route,
        groups = routeGroups,
        picked = state.route,
        onPick = { onChange(state.copy(route = it)) },
        onSave = { onRoute?.invoke(it) },
        onDismiss = close,
    )
    RvDeleteSubscriptionSheet(
        sub.takeIf { state.sheet == RvSubSheet.Delete },
        onConfirm = {
            close()
            onDelete()
        },
        onDismiss = close,
    )
}

/** A read subscription's page under its title: the key stats under the page's banner, then 更新's card and 訂閱's. */
@Composable
private fun SubDetailBody(
    sub: RvSubscription,
    state: RvSubDetailState,
    onChange: (RvSubDetailState) -> Unit,
    readFailure: RvNotice?,
    cleared: Boolean,
    onUpdate: () -> Unit,
    onUserAgent: (String?) -> Unit,
    interval: Int?,
    onInterval: (() -> Unit)?,
    onDelete: () -> Unit,
    onCopyLink: (() -> Unit)?,
    route: String?,
    onRoute: ((String) -> Unit)?,
) {
    // honk's published nodes stay said when the read after them failed.
    val degraded = (state.failed as? RvSubDetailFailure.Update)?.takeIf { it.code == ErrorCode.PublicationDegraded }
    val banner = degraded?.let { rvFailedBanner(sub, it.code, onRetry = onUpdate) } ?: readFailure ?: state.failed?.let { rvSubDetailBanner(sub, it, onUpdate, onUserAgent, onInterval, onRoute, onDelete) }
    RvGutter(banner = banner ?: if (cleared) rvClearedBanner(onUpdate) else null) { KeyStats(sub) }
    RvSectionTitle(stringResource(R.string.rv_sub_updates), Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter {
        UpdatesCard(
            sub.userAgent,
            interval,
            onInterval,
            route,
            onRoute?.let { { onChange(state.copy(sheet = RvSubSheet.Route, route = route)) } },
        ) { onChange(state.copy(sheet = RvSubSheet.UserAgent, userAgent = "")) }
    }
    RvSectionTitle(stringResource(R.string.rv_sub_section), Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter {
        RvCard {
            RvSettingsNavRow(stringResource(R.string.rv_sub_name), R.drawable.rv_sym_edit, { onChange(state.copy(sheet = RvSubSheet.Rename, name = sub.name)) }, sub.name, subtitleKeepWords = false)
            // A link to copy, or none: no chevron either way, since nothing opens.
            RvRow({ RvIconDisc(R.drawable.rv_sym_link) }, stringResource(R.string.rv_sub_link), sub.host, onClick = onCopyLink?.takeIf { sub.host.isNotEmpty() }, subtitleKeepWords = false)
        }
        RvCard {
            val held = sub.deleteHeld?.let { stringResource(it) }
            RvRow({ RvIconDisc(R.drawable.rv_sym_delete, destructive = true) }, stringResource(R.string.rv_sub_delete), held, onClick = { onChange(state.copy(sheet = RvSubSheet.Delete)) }, enabled = held == null)
        }
    }
}

/** The banner of what the core refused on the page: why, what stayed, and 重試 asking for the same again. */
@Composable
private fun rvSubDetailBanner(
    sub: RvSubscription,
    failed: RvSubDetailFailure,
    onUpdate: () -> Unit,
    onUserAgent: (String?) -> Unit,
    onInterval: (() -> Unit)?,
    onRoute: ((String) -> Unit)?,
    onDelete: () -> Unit,
) = when (failed) {
    is RvSubDetailFailure.Update -> rvFailedBanner(sub, failed.code, failed.fetch, onUpdate)

    is RvSubDetailFailure.UserAgent -> rvAgentFailedBanner(failed.code) { onUserAgent(failed.userAgent) }

    is RvSubDetailFailure.Interval -> rvIntervalFailedBanner(failed.code) { onInterval?.invoke() }

    is RvSubDetailFailure.Route -> RvNotice(
        RvNoticeKind.Error,
        stringResource(R.string.rv_sub_route_failed_title),
        rvReasonLine(failed.code, stringResource(R.string.rv_sub_route_failed_reason)),
        stringResource(R.string.rv_retry),
        { onRoute?.invoke(failed.route) },
    )

    is RvSubDetailFailure.Delete -> rvDeleteFailedBanner(sub, failed.code, onDelete)
}

/** The banner of an update interval the core refused, with why; 重試 runs [retry]. */
@Composable
internal fun rvIntervalFailedBanner(code: ErrorCode, retry: () -> Unit) = RvNotice(
    RvNoticeKind.Error,
    stringResource(R.string.rv_sub_interval_failed_title),
    rvReasonLine(code, stringResource(R.string.rv_sub_interval_failed_reason)),
    stringResource(R.string.rv_retry),
    retry,
)

/**
 * The rename sheet's field: the sheet's title names it, so it has no label of its own (Addendum 3). A name the core
 * would refuse shows the inline error, as does a rename the core refused ([failed], saying why) and one not sent because
 * the filter of the group [user] names the subscription. Done on the keyboard
 * runs [onDone] while there is one (a name the sheet can save), felt as the sheet's 儲存 is (RvInputContent).
 */
@Composable
internal fun RvRenameField(name: String, failed: ErrorCode? = null, user: String? = null, onDone: (() -> Unit)? = null, onName: (String) -> Unit) {
    val error = when {
        !rvNameValid(name) -> stringResource(R.string.rv_sub_name_invalid)
        user != null -> stringResource(R.string.rv_sub_rename_in_use, user)
        failed != null -> rvReasonLine(failed, stringResource(R.string.rv_sub_rename_failed_reason))
        else -> null
    }
    val haptic = LocalHapticFeedback.current
    RvTextField(
        value = name,
        onValueChange = onName,
        label = null,
        name = stringResource(R.string.rv_sub_rename),
        error = error,
        input = RvFieldInputOptions(
            keyboard = KeyboardOptions(imeAction = ImeAction.Done),
            onAction = {
                onDone?.let {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    it()
                }
            },
        ),
    )
}

/** Whether the core takes [name] (`Engine.renameSubscription`): at most [MAX_NAME] code points, none a control or line break. */
internal fun rvNameValid(name: String): Boolean =
    name.codePointCount(0, name.length) <= MAX_NAME &&
        name.none { Character.isISOControl(it) || it == LINE_SEPARATOR || it == PARAGRAPH_SEPARATOR }

private const val MAX_NAME = 64
private const val LINE_SEPARATOR = '\u2028'
private const val PARAGRAPH_SEPARATOR = '\u2029'

/**
 * A subscription's User-Agent field, in the User-Agent sheet (named by its title) and on 新增訂閱 (with a [heading]).
 * Its placeholder is the [current] User-Agent, which the field does not hold until typed over, or 預設 for honk's own.
 * A value the core would refuse shows the inline error.
 */
@Composable
internal fun RvUserAgentField(
    userAgent: String,
    onUserAgent: (String) -> Unit,
    enabled: Boolean = true,
    current: String? = null,
    modifier: Modifier = Modifier,
    heading: (@Composable () -> Unit)? = null,
) {
    val placeholder = current ?: stringResource(R.string.rv_sub_user_agent_default)
    val error = if (rvAgentValid(userAgent)) null else stringResource(R.string.rv_sub_user_agent_invalid)
    RvTextField(
        value = userAgent,
        onValueChange = onUserAgent,
        label = null,
        modifier = modifier,
        name = stringResource(R.string.rv_sub_user_agent),
        placeholder = placeholder,
        error = error,
        input = RvFieldInputOptions(enabled = enabled),
        heading = heading,
    )
}

/** Whether [agent] can be saved, by the core's rule: empty or blank for the default, else 256 printable ASCII characters at most. */
internal fun rvAgentValid(agent: String) = agent.length <= MAX_AGENT && agent.all { it in ' '..'~' }

/** What a valid typed User-Agent saves: null for the default, else the value trimmed, as the core keeps it. */
internal fun rvAgentOf(agent: String): String? = agent.trim().ifEmpty { null }

private const val MAX_AGENT = 256

/** Revolut's Key stats card (measured §11): what the subscription holds and when it was last fetched. */
@Composable
private fun KeyStats(sub: RvSubscription) {
    val format = rememberRvFormat()
    val total = format.bytes(sub.totalBytes)
    // A provider that sends no quota has no use to show against it.
    val used = if (sub.usedBytes == null && sub.totalBytes == null) RV_NO_VALUE else stringResource(R.string.rv_subs_used, format.usedOf(sub.usedBytes, total), total.toString())
    RvCard {
        RvStatRow(stringResource(R.string.rv_sub_node_count), sub.nodes.toString())
        RvStatRow(stringResource(R.string.rv_sub_used), used)
        RvStatRow(stringResource(R.string.rv_sub_expires), sub.expiresAtEpochMs?.let { format.date(it) } ?: stringResource(R.string.rv_subs_no_expiry))
        // A subscription never fetched has neither yet.
        RvStatRow(stringResource(R.string.rv_sub_updated), sub.updatedAtEpochMs?.let(format::time) ?: RV_NO_VALUE)
        RvStatRow(stringResource(R.string.rv_sub_format), sub.format?.let { stringResource(it.label) } ?: RV_NO_VALUE)
    }
}

@Composable
private fun UpdatesCard(userAgent: String?, interval: Int?, onInterval: (() -> Unit)?, route: String?, onRoute: (() -> Unit)?, onUserAgent: () -> Unit) {
    RvCard {
        RvSettingsRow(
            stringResource(R.string.rv_sub_auto_update),
            onInterval?.let { Modifier.rvRowPress(Role.Button, it) } ?: Modifier,
            R.drawable.rv_sym_schedule,
            interval?.let { rvIntervalLabel(it) } ?: RV_NO_VALUE,
            trailing = onInterval?.let { { RvChevron() } },
        )
        RvSettingsNavRow(
            stringResource(R.string.rv_sub_user_agent),
            R.drawable.rv_sym_dns,
            onUserAgent,
            userAgent ?: stringResource(R.string.rv_sub_user_agent_default),
            subtitleKeepWords = false,
        )
        RvSettingsRow(
            stringResource(R.string.rv_sub_route),
            onRoute?.let { Modifier.rvRowPress(Role.Button, it) } ?: Modifier,
            R.drawable.rv_sym_directions,
            route?.let { rvRouteLabel(it) } ?: RV_NO_VALUE,
            subtitleKeepWords = route == null || route == ROUTE_ROUTING || route == ROUTE_DIRECT,
            trailing = onRoute?.let { { RvChevron() } },
        )
    }
}

/** A download route as a page names it: 按路由規則, 直連, or the group's name. */
@Composable
internal fun rvRouteLabel(route: String) = when (route) {
    ROUTE_ROUTING -> stringResource(R.string.rv_sub_route_routing)
    ROUTE_DIRECT -> stringResource(R.string.rv_sub_route_direct)
    else -> route
}

/**
 * 下載路由's sheet, for a subscription and for GeoIP/GeoSite: 按路由規則, 直連 and [groups] under [help], [picked] chosen.
 * 儲存 closes it and passes a [picked] that differs from [current] to [onSave].
 */
@Composable
internal fun RvRouteSheet(visible: Boolean, help: String, current: String?, groups: List<String>, picked: String?, onPick: (String) -> Unit, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    RvConfirmSheet(
        visible = visible,
        title = stringResource(R.string.rv_sub_route),
        body = help,
        confirm = stringResource(R.string.rv_save),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            onDismiss()
            picked?.takeIf { it != current }?.let(onSave)
        },
        onDismiss = onDismiss,
        confirmEnabled = picked != null,
        pinActions = true,
    ) { RvRouteChoices(current, groups, picked, onPick) }
}

/** The sheet's card of choices. A route naming a group honk does not list is [current], so it is still shown. */
@Composable
internal fun RvRouteChoices(current: String?, groups: List<String>, picked: String?, onPick: (String) -> Unit) {
    RvCard {
        (listOf(ROUTE_ROUTING, ROUTE_DIRECT) + (groups + listOfNotNull(current)).distinct().filter { it != ROUTE_ROUTING && it != ROUTE_DIRECT }).forEach { choice ->
            RvRadioRow(null, rvRouteLabel(choice), choice == picked, titleKeepWords = choice == ROUTE_ROUTING || choice == ROUTE_DIRECT) { onPick(choice) }
        }
    }
}

@get:StringRes
internal val RvSubFormat.label: Int
    get() = when (this) {
        RvSubFormat.Clash -> R.string.rv_sub_format_clash
        RvSubFormat.SingBox -> R.string.rv_sub_format_sing_box
        RvSubFormat.Sip008 -> R.string.rv_sub_format_sip008
        RvSubFormat.Links -> R.string.rv_sub_format_links
        RvSubFormat.Records -> R.string.rv_sub_format_records
    }

/** honk dropped the nodes of the old User-Agent: 立即更新 fetches the new ones. */
@Composable
private fun rvClearedBanner(onUpdate: () -> Unit) = RvNotice(
    RvNoticeKind.Info,
    stringResource(R.string.rv_sub_cleared_title),
    stringResource(R.string.rv_sub_cleared_reason),
    stringResource(R.string.rv_sub_update_now),
    onUpdate,
)
