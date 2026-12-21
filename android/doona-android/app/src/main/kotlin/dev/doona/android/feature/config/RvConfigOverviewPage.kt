package dev.doona.android.feature.config

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvListEdit
import dev.doona.android.designsystem.rv.RvNavEnd
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvRowRemove
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSeeAll
import dev.doona.android.designsystem.rv.RvSettingsAddRow
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.designsystem.rv.rememberRvLast
import dev.doona.android.designsystem.rv.rvConfigLine
import dev.doona.android.designsystem.rv.rvDoneInput
import dev.doona.android.designsystem.rv.rvRowPress
import java.time.Instant
import java.time.ZoneId

/**
 * 設定檔, under 策略 and linked from 設定, in node detail's grammar:
 * the large title; 檔案, the applied revision and when, then the entry and each include as a plain navigation row naming
 * the file that includes it, its lines and what was skipped in it; 內容, the summary's counts, ending in 檢視生效設定 (the running
 * projection); 相容性, the settings not or partly applied, with the way into the skipped list; 更多, import and 範本.
 * With [edit] each include ends with the remove control (the entry keeps its place empty: it cannot go) and 新增檔案
 * ends the files' card; a removal is a draft, shown as its change before it applies. [addFile] is the new file's sheet while it is open;
 * a [banner] (a removal the phone could not stage) heads the sections.
 * Without [edit] the page is the approved one. Before the first read ([state] null) the page is its title, the read's
 * failure in [banner], and 範本's row; the sections fade in over it under the same title once read.
 */
@Composable
internal fun RvConfigOverviewPage(
    state: RvConfigState?,
    onBack: () -> Unit,
    onFile: (String) -> Unit = {},
    onSkipped: () -> Unit = {},
    onEffective: () -> Unit = {},
    onHistory: () -> Unit = {},
    onImport: () -> Unit = {},
    edit: RvListEdit? = null,
    addFile: RvConfigAddFile? = null,
    banner: RvNotice? = null,
    onTemplate: () -> Unit = {},
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_config_title)
    val template: @Composable () -> Unit = { RvGutter { RvCard { RvSettingsNavRow(stringResource(R.string.rv_policy_template), R.drawable.rv_sym_rule, onTemplate) } } }
    RvScrollPage(title, insets, onBack = onBack) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        // A refused edit's [banner] heads the sections; the files' title then keeps its gap above.
        RvBannerSlot(banner, if (state == null) RvSpace.cardGap else RvSpace.none)
        // Until the first read only 範本 stands under the title; the sections then fade in over it.
        RvSkeletonFade(state == null && banner == null, template) {
            Column(Modifier.fillMaxWidth()) { if (state == null) template() else OverviewSections(state, banner == null, onFile, onSkipped, onEffective, onHistory, onImport, edit, onTemplate) }
        }
    }
    AddFileSheet(state, addFile)
}

@Composable
private fun OverviewSections(
    state: RvConfigState,
    first: Boolean,
    onFile: (String) -> Unit,
    onSkipped: () -> Unit,
    onEffective: () -> Unit,
    onHistory: () -> Unit,
    onImport: () -> Unit,
    edit: RvListEdit?,
    onTemplate: () -> Unit,
) {
    RvSectionTitle(stringResource(R.string.rv_config_files), Modifier.padding(horizontal = RvSpace.gutter), first = first)
    RvGutter { FilesCard(state, onFile, edit, onHistory) }
    RvConfigSection(R.string.rv_config_contents) { ContentsCard(state.summary, onEffective) }
    RvConfigSection(R.string.rv_config_compat) { CompatCard(state, onSkipped) }
    RvConfigSection(R.string.rv_more) {
        RvCard {
            RvSettingsNavRow(stringResource(R.string.rv_config_import), R.drawable.rv_sym_download, onImport)
            RvSettingsNavRow(stringResource(R.string.rv_policy_template), R.drawable.rv_sym_rule, onTemplate)
        }
    }
}

/** A section of the configuration pages: the outside title over its cards on the gutter. */
@Composable
internal fun RvConfigSection(title: Int, content: @Composable () -> Unit) {
    RvSectionTitle(stringResource(title), Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter { content() }
}

/**
 * Each file of the tree: the entry first, then each include under the file that names it, as they load. In an editable
 * list ([editing]) an include ends with the remove control, whose sheet says which line goes with it and which files it
 * includes go too; the entry keeps the control's place empty; 新增檔案 ends the card.
 */
@Composable
private fun FilesCard(state: RvConfigState, onFile: (String) -> Unit, editing: RvListEdit?, onHistory: () -> Unit) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    RvCard {
        RvSettingsRow(stringResource(R.string.rv_settings_version), Modifier.rvRowPress(Role.Button, onHistory)) {
            RvNavEnd(value = state.rev?.toString() ?: RV_NO_VALUE)
        }
        RvStatRow(stringResource(R.string.rv_config_applied_at), rvConfigWhen(state.appliedAtEpochMs, state.nowEpochMs))
        // A file added or removed comes or goes as a row, known by its path.
        RvItems(state.files, { it.path }) { file ->
            val remove = editing?.let { RvRowRemove(if (file.parent == null) null else ({ deleting = file.path })) }
            val origin = file.parent?.let { stringResource(R.string.rv_config_included_by, it) } ?: stringResource(R.string.rv_config_entry)
            val skipped = state.skippedIn(file.path)
            val parts = listOfNotNull(
                origin,
                pluralStringResource(R.plurals.rv_config_lines, file.lines, file.lines),
                if (skipped > 0) pluralStringResource(R.plurals.rv_config_skipped_count, skipped, skipped) else null,
            )
            RvSettingsNavRow(
                file.path,
                null,
                { onFile(file.path) },
                subtitle = rvConfigLine(parts),
                titleKeepWords = false,
                remove = remove,
                removeLabel = stringResource(R.string.rv_config_file_remove_label, file.path),
            )
        }
        if (editing != null) RvSettingsAddRow(stringResource(R.string.rv_config_file_new), editing.onAdd, disc = false)
    }
    // The sheet keeps naming the last file asked about while it falls.
    val live = deleting?.let { path -> state.files.firstOrNull { it.path == path } }
    val asked = rememberRvLast(live?.let { it to state.includedUnder(it.path) })
    val target = asked?.first
    val nested = asked?.second.orEmpty().joinToString(stringResource(R.string.rv_effective_list_separator))
    val parent = target?.parent.orEmpty()
    RvConfirmSheet(
        visible = live != null,
        title = stringResource(R.string.rv_config_file_remove_title, target?.path.orEmpty()),
        body = if (nested.isEmpty()) stringResource(R.string.rv_config_file_delete_body, parent) else stringResource(R.string.rv_config_file_delete_body_nested, parent, nested),
        confirm = stringResource(R.string.rv_policy_change_remove),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            deleting?.let { editing?.onRemove(it) }
            deleting = null
        },
        onDismiss = { deleting = null },
        titleKeepWords = false,
        bodyKeepWords = false,
    )
}

/**
 * The new file's sheet (新增檔案): its [path] relative to the entry, which the entry then includes where honk adds that
 * line ([RvConfigState.canInclude]; honk takes it in no other file), else it loads only where a file already includes
 * that path. [onPath] types into it and with null closes it; [onCreate] takes a path that is relative, names a `.dae`
 * file, is not in the tree yet and, for an include line, has no [NOT_LITERAL] character; null while honk takes no new
 * file.
 */
@Immutable
internal class RvConfigAddFile(val path: String, val onPath: (String?) -> Unit, val onCreate: ((String) -> Unit)?)

@Composable
private fun AddFileSheet(state: RvConfigState?, add: RvConfigAddFile?) {
    // The sheet keeps drawing its last form while it falls; visible reads [add] itself.
    val form = rememberRvLast(add)
    val path = form?.path?.trim().orEmpty()
    val entry = state?.takeIf { it.canInclude }?.files?.firstOrNull { it.parent == null }?.path
    val reason = addFileReason(path, entry != null)
    val taken = state?.files.orEmpty().any { it.path == path }
    val valid = path.isNotEmpty() && reason == null && !taken
    val save: () -> Unit = {
        add?.onCreate?.invoke(path)
        add?.onPath(null)
    }
    RvConfirmSheet(
        visible = add != null,
        title = stringResource(R.string.rv_config_file_new),
        body = if (entry == null) stringResource(R.string.rv_config_file_new_body) else stringResource(R.string.rv_config_file_new_include_body, entry),
        confirm = stringResource(R.string.rv_list_create),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = save,
        onDismiss = { add?.onPath(null) },
        confirmEnabled = valid && form?.onCreate != null,
        bodyKeepWords = false,
    ) {
        form?.let {
            val name = stringResource(R.string.rv_config_file_new)
            RvTextField(
                value = it.path,
                onValueChange = { text -> it.onPath(text) },
                label = null,
                name = name,
                placeholder = stringResource(R.string.rv_config_file_new_placeholder),
                error = when {
                    reason != null -> stringResource(reason)
                    add != null && taken -> stringResource(R.string.rv_reason_file_exists)
                    else -> null
                },
                input = rvDoneInput(save.takeIf { valid && form.onCreate != null }),
            )
        }
    }
}

private const val DAE = ".dae"

/** The string that says why a typed [path] is no new file's, null for none typed or one honk takes; an include line ([includes]) takes no [NOT_LITERAL] character. */
internal fun addFileReason(path: String, includes: Boolean): Int? = when {
    path.isEmpty() -> null
    path.startsWith("/") || ".." in path.split('/') -> R.string.rv_config_file_path_relative
    !path.endsWith(DAE) -> R.string.rv_config_file_path_dae
    includes && path.any { it.isWhitespace() || it in NOT_LITERAL } -> R.string.rv_config_file_path_literal
    else -> null
}

/** What honk refuses in the path of an include line it writes. */
private const val NOT_LITERAL = "*?[]{}'\"#\\"

/** The summary's counts, DNS request and response rules apart; then the running projection. */
@Composable
private fun ContentsCard(summary: RvConfigSummary, onEffective: () -> Unit) {
    RvCard {
        RvStatRow(stringResource(R.string.rv_settings_group_subscription), summary.subscriptions.toString())
        RvStatRow(stringResource(R.string.rv_policy_nodes), summary.nodes.toString())
        RvStatRow(stringResource(R.string.rv_policy_groups), summary.groups.toString())
        RvStatRow(stringResource(R.string.rv_policy_rules), pluralStringResource(R.plurals.rv_rules_count, summary.trafficRules, summary.trafficRules))
        RvStatRow(stringResource(R.string.rv_config_dns_servers), summary.dnsUpstreams.toString())
        RvStatRow(stringResource(R.string.rv_config_dns_queries), pluralStringResource(R.plurals.rv_rules_count, summary.dnsRequestRules, summary.dnsRequestRules))
        RvStatRow(stringResource(R.string.rv_config_dns_answers), pluralStringResource(R.plurals.rv_rules_count, summary.dnsResponseRules, summary.dnsResponseRules))
        RvSeeAll(stringResource(R.string.rv_effective_open), onClick = onEffective)
    }
}

/**
 * How many of the files' settings honk ignores and applies in part; then the list: the DNS rules, nodes and the like that
 * honk left out, and those settings, each under its own titles.
 */
@Composable
private fun CompatCard(state: RvConfigState, onSkipped: () -> Unit) {
    val skipped = state.skipped.size
    RvCard {
        RvStatRow(stringResource(R.string.rv_config_unapplied), state.unapplied?.toString() ?: RV_NO_VALUE)
        RvStatRow(stringResource(R.string.rv_config_constrained), state.partlyApplied?.toString() ?: RV_NO_VALUE)
        val listed = skipped + state.settings.size
        val label = if (state.settings.isEmpty()) R.plurals.rv_config_see_all_items else R.plurals.rv_config_see_all_listed
        if (listed > 0) RvSeeAll(pluralStringResource(label, listed, listed), onClick = onSkipped)
    }
}

/** When something happened: its time when it is [nowEpochMs]'s day, else its date and time. */
@Composable
internal fun rvConfigWhen(epochMs: Long, nowEpochMs: Long): String {
    val format = rememberRvFormat()
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate() == Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
    return if (today) format.time(epochMs) else stringResource(R.string.rv_config_date_time, format.date(epochMs), format.time(epochMs))
}
