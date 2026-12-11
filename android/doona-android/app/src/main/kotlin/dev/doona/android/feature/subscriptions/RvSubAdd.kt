package dev.doona.android.feature.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import dev.doona.android.BuildConfig
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_LINK_PLACEHOLDER
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvBusy
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvProgress
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetBody
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rememberRvLast
import dev.doona.android.designsystem.rv.rvRowPress
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.reasonRes
import dev.doona.android.feature.settings.RvIntervalChoices
import dev.doona.android.feature.settings.RvIntervalCustomSheet
import dev.doona.android.feature.settings.SECONDS_PER_HOUR
import dev.doona.android.feature.settings.SUBSCRIPTION_INTERVAL_HOURS
import dev.doona.android.feature.settings.intervalHours
import dev.doona.android.feature.settings.rvIntervalLabel
import dev.doona.android.honk.DAE_DEFAULT_INTERVAL

/** Why adding a subscription failed, without the link or response body. */
@Immutable
internal sealed interface RvAddFailure {
    data object Unreachable : RvAddFailure

    data object Dns : RvAddFailure

    data object Tls : RvAddFailure

    data object Timeout : RvAddFailure

    data object Compression : RvAddFailure

    /** A redirect from https to http, which honk does not follow. */
    data object Redirect : RvAddFailure

    data class Refused(val status: Int) : RvAddFailure

    data class HttpStatus(val status: Int?) : RvAddFailure

    data object NotSubscription : RvAddFailure

    data object TooLarge : RvAddFailure

    data class NotSaved(val code: ErrorCode) : RvAddFailure
}

/** Where an import stands: being typed, downloading, done with its subscription, or failed. */
@Immutable
internal sealed interface RvAddPhase {
    data object Editing : RvAddPhase

    /** Downloading; a provider that gives no length leaves [fraction] null, and the core reports no byte count at all ([downloadedBytes] null). */
    data class Importing(val downloadedBytes: Long?, val fraction: Float?) : RvAddPhase

    /** [degraded]: honk published the nodes while it runs degraded, which a warning says. */
    data class Done(val sub: RvSubscription, val degraded: Boolean = false) : RvAddPhase

    data class Failed(val failure: RvAddFailure, val providerId: String? = null) : RvAddPhase {
        /** Refused for its name, which another subscription has: the user changes the name. */
        val nameTaken: Boolean get() = providerId == null && failure == RvAddFailure.NotSaved(ErrorCode.DuplicateProviderName)

        /** Refused for its link, which another subscription has: the user changes the link. */
        val linkTaken: Boolean get() = providerId == null && failure == RvAddFailure.NotSaved(ErrorCode.DuplicateProviderUrl)
    }
}

/**
 * The add page's state: the link and the optional name and User-Agent typed so far, the update [interval] chosen in
 * seconds (null: [defaultInterval], itself null until read), whether honk's create takes one ([intervalOffered]), whether the clipboard's description
 * says it holds a link (read from the description only, so Android shows no paste notice until the row is tapped), and
 * the phase. The local network prompt a link on the local network raises at 匯入 is the app's, shown over every page.
 */
@Immutable
internal data class RvAddState(
    val link: String = "",
    val name: String = "",
    val userAgent: String = "",
    val interval: Int? = null,
    val defaultInterval: Int? = DAE_DEFAULT_INTERVAL,
    val intervalOffered: Boolean = true,
    val clipboardHasLink: Boolean = true,
    val phase: RvAddPhase = RvAddPhase.Editing,
    val scanProblem: RvScanProblem? = null,
    val sharedFileLimitKiB: Int? = null,
    val confirmHttp: Boolean = false,
)

/**
 * 新增訂閱, a pushed page with the large title, which collapses onto the bar as the page scrolls. While nothing is typed and the clipboard holds a link, a row offers it (the content
 * is read only when the row is tapped). Then the link, an optional name and an optional User-Agent (empty for the
 * default, which is its placeholder; a value the core would refuse shows the inline error and holds 匯入), the 更新間隔
 * row, which says the interval the subscription gets and opens the choices in a sheet over the form, and 匯入.
 * While importing, the fields rest
 * and a card shows the download over the bar; when done, a card says what came in (nodes, format, protocols) and 完成
 * returns; when it fails, the banner gives the reason and 重試, and the fields keep what was typed. A name or a link already
 * in use is that field's own error instead, with 匯入 held for a link: trying the same again could only fail. [protocols] counts
 * what came in by protocol, most nodes first. Under the clipboard's row, while nothing is typed, 掃描 QR 碼 runs
 * [onScan] (none on a device without a camera); a scan that could not run says why in the banner, with 開啟設定
 * ([onOpenSettings]) for a refused permission or 完成 ([onDismissScan]) for a camera that would not open.
 */
@Composable
internal fun RvSubAdd(
    state: RvAddState,
    onChange: (RvAddState) -> Unit,
    onPaste: () -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
    protocols: List<RvProtocolCount>,
    onScan: (() -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    onDismissScan: () -> Unit = {},
    onDismissSharedFileError: () -> Unit = {},
    onRetryWithClashMeta: (() -> Unit)? = null,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val phase = state.phase
    // Done fades through from the form, which keeps drawing what it last showed (the download card) while it goes.
    val form = rememberRvLast(state, phase !is RvAddPhase.Done)
    var intervalSheet by rememberSaveable { mutableStateOf<IntervalSheet?>(null) }
    RvScrollPage(
        stringResource(R.string.rv_add_subscription),
        insets,
        onBack = onBack,
        bottomAction = {
            RvFadeThrough(phase is RvAddPhase.Done, "import-done") { done ->
                if (done) {
                    RvPrimaryButton(stringResource(R.string.rv_done), onBack)
                } else {
                    // While it imports, 匯入 is busy where it stands (decision 2026-11-30): no second import is sent.
                    val ready = urlProblem(form.link) == null && rvNameValid(form.name) && rvAgentValid(form.userAgent) && (form.phase as? RvAddPhase.Failed)?.linkTaken != true
                    RvPrimaryButton(stringResource(R.string.rv_add_import), onImport, enabled = ready, busy = form.phase is RvAddPhase.Importing)
                }
            }
        },
    ) { titleBlock ->
        RvLargeTitle(stringResource(R.string.rv_add_subscription), titleBlock, insets)
        val degraded = (phase as? RvAddPhase.Done)?.takeIf { it.degraded }?.let { degradedNotice(it.sub, onBack) }
        val scan = state.scanProblem?.let { scanNotice(it, onOpenSettings, onDismissScan) }
        val sharedFile = state.sharedFileLimitKiB?.let { sharedFileNotice(it, onDismissSharedFileError) }
        val failed = (phase as? RvAddPhase.Failed)?.takeUnless { it.nameTaken || it.linkTaken }?.let { failed ->
            val retryWithClash = onRetryWithClashMeta?.takeIf {
                failed.failure.suggestsClash && rvAgentOf(state.userAgent) != CLASH_META_AGENT && urlProblem(state.link) == null && rvNameValid(state.name)
            }
            failure(failed, onImport, retryWithClash)
        }
        RvGutter(banner = sharedFile ?: failed ?: degraded ?: scan) {
            RvFadeThrough(phase as? RvAddPhase.Done, "imported", alignment = Alignment.TopStart) { done ->
                if (done != null) Imported(done.sub, protocols) else Form(form, onChange, onPaste, onScan) { intervalSheet = IntervalSheet.Choices }
            }
        }
    }
    IntervalSheets(intervalSheet, { intervalSheet = it }, (state.interval ?: state.defaultInterval)?.let(::intervalHours)) { onChange(state.copy(interval = it * SECONDS_PER_HOUR)) }
}

private enum class IntervalSheet { Choices, Custom }

/** The interval choices in a sheet, and 自訂's sheet, which takes its place; a choice goes to [onHours] and closes. */
@Composable
private fun IntervalSheets(sheet: IntervalSheet?, onSheet: (IntervalSheet?) -> Unit, selected: Int?, onHours: (Int) -> Unit) {
    val choosing = sheet == IntervalSheet.Choices
    var choicesGone by remember { mutableStateOf(!choosing) }
    if (choosing) SideEffect { choicesGone = false }
    var typed by rememberSaveable { mutableStateOf("") }
    RvSheet(choosing, { onSheet(null) }, RvSheetHead(stringResource(R.string.rv_settings_update_interval)), onGone = { choicesGone = true }) {
        RvSheetBody(null, block = {
            RvIntervalChoices(
                selected,
                SUBSCRIPTION_INTERVAL_HOURS,
                {
                    onSheet(null)
                    onHours(it)
                },
            ) {
                typed = it
                onSheet(IntervalSheet.Custom)
            }
        })
    }
    RvIntervalCustomSheet(
        sheet == IntervalSheet.Custom && choicesGone,
        typed,
        { typed = it },
        onSave = {
            onSheet(null)
            onHours(it)
        },
        onDismiss = { onSheet(null) },
    )
}

/**
 * The form: the clipboard's row, 掃描 QR 碼's row, the fields, and while it imports the download card, each block
 * [RvSpace.formGap] from the next in every state, the two row cards [RvSpace.cardGap] apart as stacked cards. The two
 * rows and the card come and go as rows do ([RvItems]), each with the gap beside it, so the fields move instead of
 * jumping.
 */
@Composable
private fun Form(state: RvAddState, onChange: (RvAddState) -> Unit, onPaste: () -> Unit, onScan: (() -> Unit)?, onInterval: () -> Unit) {
    val phase = state.phase
    val editable = phase !is RvAddPhase.Importing
    val taken = (phase as? RvAddPhase.Failed)?.nameTaken == true
    val linkTaken = (phase as? RvAddPhase.Failed)?.linkTaken == true
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(taken) { if (taken) nameFocus.requestFocus() }
    Column(Modifier.fillMaxWidth()) {
        val scan = onScan?.takeIf { state.link.isEmpty() && editable }
        RvItems(listOfNotNull(CLIPBOARD.takeIf { state.clipboardHasLink && state.link.isEmpty() }), { CLIPBOARD }) {
            // Stacked cards keep the card gap; the last block over the fields keeps the form's.
            RvCard(Modifier.padding(bottom = if (scan != null) RvSpace.cardGap else RvSpace.formGap)) { RvRow({ RvIconDisc(R.drawable.rv_sym_content_paste) }, stringResource(R.string.rv_add_clipboard), null, onClick = onPaste) }
        }
        RvItems(listOfNotNull(scan), { SCAN }) { onTap ->
            RvCard(Modifier.padding(bottom = RvSpace.formGap)) { RvRow({ RvIconDisc(R.drawable.rv_sym_qr_code_scanner) }, stringResource(R.string.rv_add_scan), null, onClick = onTap) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(RvSpace.formGap)) {
            RvTextField(
                value = state.link,
                onValueChange = { onChange(state.copy(link = it)) },
                label = stringResource(R.string.rv_add_link),
                placeholder = RV_LINK_PLACEHOLDER,
                // An empty field is not yet wrong; anything else 新增 would refuse says why.
                error = when {
                    urlProblem(state.link) == UrlProblem.Invalid -> stringResource(R.string.rv_add_link_invalid)
                    linkTaken -> stringResource(R.string.rv_reason_duplicate_provider_url)
                    else -> null
                },
                input = RvFieldInputOptions(
                    enabled = editable,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    sensitive = true,
                    // A pasted link often ends in a space or a newline.
                    accept = { it.trim() },
                ),
            )
            RvTextField(
                value = state.name,
                onValueChange = { onChange(state.copy(name = it)) },
                label = stringResource(R.string.rv_add_name),
                modifier = Modifier.focusRequester(nameFocus),
                error = when {
                    !rvNameValid(state.name) -> stringResource(R.string.rv_sub_name_invalid)
                    taken -> stringResource(R.string.rv_reason_duplicate_provider_name)
                    else -> null
                },
                input = RvFieldInputOptions(enabled = editable),
            )
            RvAddUserAgentField(state.userAgent, editable) { onChange(state.copy(userAgent = it)) }
            IntervalRow(state.interval ?: state.defaultInterval, state.intervalOffered, editable, onInterval)
        }
        // One row whatever the download has reached: a new byte count updates the card, it does not bring another.
        RvItems(listOfNotNull(phase as? RvAddPhase.Importing), { PROGRESS }) { Progress(it, Modifier.padding(top = RvSpace.formGap)) }
    }
}

/**
 * The interval the new subscription gets, as its page's 自動更新 row. Where honk's create takes none ([offered] false) it
 * rests with no chevron; while it imports it rests as the fields do.
 */
@Composable
private fun IntervalRow(seconds: Int?, offered: Boolean, editable: Boolean, onClick: () -> Unit) {
    RvCard {
        val enabled = offered && editable
        RvSettingsRow(
            stringResource(R.string.rv_settings_update_interval),
            if (enabled) Modifier.rvRowPress(Role.Button, onClick) else Modifier,
            R.drawable.rv_sym_schedule,
            seconds?.let { rvIntervalLabel(it) } ?: RV_NO_VALUE,
            enabled = enabled,
            trailing = if (offered) ({ RvChevron() }) else null,
        )
    }
}

/** The keys of [Form]'s clipboard and 掃描 QR 碼 rows and its download card. */
private val CLIPBOARD = Any()
private val SCAN = Any()
private val PROGRESS = Any()

/** The key of the download card's bar. */
private val BAR = Any()

/**
 * The download so far over the bar: a two-line row, then the bar on the card's padding. With no length there is no bar to
 * fill: the row carries the busy bar in its trailing slot, as 訂閱's row does while it updates, so a frame of it cannot
 * be read as a share. With no byte count the second line stays and shows a dash in its place.
 */
@Composable
private fun Progress(phase: RvAddPhase.Importing, modifier: Modifier = Modifier) {
    val format = rememberRvFormat()
    // honk-gap:sub-import-progress
    val bar = Modifier.padding(start = RvSpace.rowPadding, end = RvSpace.rowPadding, bottom = RvSpace.rowPadding)
    val busy: (@Composable () -> Unit)? = if (phase.fraction == null) ({ RvBusy(Modifier.width(RvSize.busy)) }) else null
    RvCard(modifier) {
        RvRow(
            { RvIconDisc(R.drawable.rv_stats_ic_sync) },
            stringResource(R.string.rv_add_importing),
            stringResource(R.string.rv_add_downloaded, phase.downloadedBytes?.let { format.bytes(it).toString() } ?: RV_NO_VALUE),
            trailing = busy,
        )
        // The bar grows in under the row once the download's length is known, rather than popping in.
        RvItems(listOfNotNull(phase.fraction), { BAR }) { RvProgress(it, bar) }
    }
}

/** A protocol and how many nodes of what came in speak it. */
@Immutable
internal data class RvProtocolCount(val protocol: String, val nodes: Int)

/**
 * What came in: the subscription with its node count and the format found, then a card of one stat row per protocol in
 * the order given, as Revolut's Key stats; apart, so the stat rows keep their own height ([rvCardRow]).
 */
@Composable
private fun Imported(sub: RvSubscription, protocols: List<RvProtocolCount>) {
    Column(verticalArrangement = Arrangement.spacedBy(RvSpace.cardGap)) {
        RvCard {
            RvRow(
                { RvIconDisc(R.drawable.rv_nodes_ic_check_circle, color = Rv.colors.done) },
                stringResource(R.string.rv_add_done, sub.name),
                pluralStringResource(R.plurals.rv_nodes_nodes, sub.nodes, sub.nodes) + sub.format?.let { SEPARATOR + stringResource(it.label) }.orEmpty(),
                titleKeepWords = false,
            )
        }
        if (protocols.isNotEmpty()) {
            RvCard {
                protocols.forEach { (protocol, count) -> RvStatRow(protocol, pluralStringResource(R.plurals.rv_nodes_nodes, count, count)) }
            }
        }
    }
}

/** A subscription added while honk runs degraded, a warning over what came in, as 訂閱's banner says it; 完成 returns. */
@Composable
private fun degradedNotice(sub: RvSubscription, onBack: () -> Unit) = RvNotice(
    RvNoticeKind.Warning,
    stringResource(R.string.rv_sub_degraded_title, sub.name),
    stringResource(ErrorCode.PublicationDegraded.reasonRes()),
    stringResource(R.string.rv_done),
    onBack,
    titleKeepWords = false,
)

@Composable
private fun sharedFileNotice(limitKiB: Int, onDismiss: () -> Unit) = RvNotice(
    RvNoticeKind.Error,
    stringResource(R.string.rv_shared_file_import_failed),
    stringResource(R.string.rv_shared_file_too_large, limitKiB),
    stringResource(R.string.rv_done),
    onDismiss,
)

internal val RvAddFailure.suggestsClash: Boolean
    get() = when (this) {
        RvAddFailure.NotSubscription -> true
        is RvAddFailure.Refused -> status == 403
        else -> false
    }

@Composable
private fun failure(phase: RvAddPhase.Failed, onRetry: () -> Unit, onRetryWithClashMeta: (() -> Unit)?): RvNotice {
    val title = if (phase.providerId == null) R.string.rv_add_failed else R.string.rv_add_first_refresh_failed
    val action = if (onRetryWithClashMeta == null) stringResource(R.string.rv_retry) else stringResource(R.string.rv_add_retry_agent, CLASH_META_AGENT)
    return RvNotice(RvNoticeKind.Error, stringResource(title), subscriptionFailureReason(phase.failure), action, onRetryWithClashMeta ?: onRetry)
}

@Composable
internal fun subscriptionFailureReason(failure: RvAddFailure): String = when (failure) {
    RvAddFailure.Unreachable -> stringResource(R.string.rv_add_unreachable)

    RvAddFailure.Dns -> stringResource(R.string.rv_add_dns_failed)

    RvAddFailure.Tls -> stringResource(R.string.rv_add_tls_failed)

    RvAddFailure.Timeout -> stringResource(R.string.rv_add_timeout)

    RvAddFailure.Compression -> stringResource(R.string.rv_add_compression)

    RvAddFailure.Redirect -> stringResource(R.string.rv_add_redirect_refused)

    RvAddFailure.NotSubscription -> stringResource(R.string.rv_add_not_subscription_reason)

    RvAddFailure.TooLarge -> stringResource(R.string.rv_add_too_large, rememberRvFormat().mebibytes(BuildConfig.SUBSCRIPTION_MAX_BODY_BYTES).unbroken())

    is RvAddFailure.Refused -> stringResource(R.string.rv_add_http_refused, failure.status)

    is RvAddFailure.HttpStatus -> if (failure.status == null) stringResource(R.string.rv_add_http_rejected) else stringResource(R.string.rv_add_http_status, failure.status)

    is RvAddFailure.NotSaved -> when (failure.code) {
        ErrorCode.LocalNetwork -> stringResource(R.string.rv_lan_denied_title)
        ErrorCode.Conflict -> stringResource(R.string.rv_add_conflict)
        else -> stringResource(failure.code.reasonRes())
    }
}
