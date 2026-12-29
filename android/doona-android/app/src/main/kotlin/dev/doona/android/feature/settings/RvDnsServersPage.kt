package dev.doona.android.feature.settings

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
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
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvEditPart
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvFieldStack
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvListEdit
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRowRemove
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsAddRow
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSkeletonCard
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.rememberRvLast
import dev.doona.android.designsystem.rv.rvDoneInput
import dev.doona.android.designsystem.rv.rvRowPress
import dev.doona.android.feature.model.RvDnsServer
import dev.doona.android.feature.policies.upstreamNameValid

/**
 * DNS 伺服器 (config plan row 17; owner 2026-11-26 13:53, q-dns-servers: its own page from 設定 › DNS): the servers dns.dae declares in `dns.upstream`, in file
 * order, each its name over its address, or honk's built-in server while none does, which is not [removable].
 * With [edit] each removable server ends with the remove
 * control and 新增伺服器 ends the card; 新增伺服器 opens [adding], whose 新增 hands [onCreate] the server. A removal asks first; a server a DNS rule still names is refused by the caller through [banner], as a group
 * is. [adding] is the new server's sheet, typed through [onAdding] (null closes it). Before the first read ([servers]
 * null) the title stands over a card of row skeletons, or over the read's failure in [banner] alone; the servers fade
 * in over the skeleton. With [edit] a tap on a declared server opens its own sheet ([editor]).
 */
@Composable
internal fun RvDnsServersPage(
    servers: List<RvDnsServer>?,
    onBack: () -> Unit,
    removable: Boolean = true,
    edit: RvListEdit? = null,
    banner: RvNotice? = null,
    adding: RvDnsServer? = null,
    onAdding: (RvDnsServer?) -> Unit = {},
    onCreate: (RvDnsServer) -> Unit = {},
    editor: RvDnsServerEditor = RvDnsServerEditor(),
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_config_dns_servers)
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    RvScrollPage(
        title,
        insets,
        onBack = onBack,
    ) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvGutter(banner = banner) {
            RvSkeletonFade(servers == null && banner == null, { RvSkeletonCard(description = title) { repeat(SKELETON_ROWS) { RvSkeletonRow(it) } } }) {
                if (servers != null) ServersCard(servers, removable, edit, editor, onAdding) { deleting = it }
            }
        }
    }
    // The sheet keeps naming the last server asked about while it falls.
    val asked = rememberRvLast(deleting)
    RvConfirmSheet(
        visible = deleting != null,
        title = stringResource(R.string.rv_list_delete_title, asked.orEmpty()),
        body = stringResource(R.string.rv_dns_server_delete_body),
        confirm = stringResource(R.string.rv_rule_delete_confirm),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            deleting?.let { edit?.onRemove(it) }
            deleting = null
        },
        onDismiss = { deleting = null },
        titleKeepWords = false,
        bodyKeepWords = false,
    )
    // A new server named as honk's built-in one replaces it (upstreamAdded), so that row takes no name.
    ServerSheet(if (removable) servers.orEmpty() else emptyList(), adding, onAdding, onCreate)
    ServerSheet(emptyList(), editor.draft, editor.onDraft, editor.onSave, editing = true)
}

/**
 * The declared servers' editing: the [draft] of the one whose sheet is open, typed through [onDraft] (null closes it) and
 * handed to [onSave] by 儲存. [readOnly] names the servers whose file cannot be written, which their rows say.
 */
internal class RvDnsServerEditor(
    val draft: RvDnsServer? = null,
    val onDraft: (RvDnsServer?) -> Unit = {},
    val onSave: (RvDnsServer) -> Unit = {},
    val readOnly: Set<String> = emptySet(),
)

/** The servers' card: a server added or removed comes or goes as a row, known by its name; then 新增伺服器 with [edit]. */
@Composable
private fun ServersCard(servers: List<RvDnsServer>, removable: Boolean, edit: RvListEdit?, editor: RvDnsServerEditor, onAdding: (RvDnsServer?) -> Unit, onRemove: (String) -> Unit) {
    RvCard {
        RvItems(servers, { it.name }) { server ->
            val readOnly = server.name in editor.readOnly
            val opens = edit != null && removable && !readOnly
            RvSettingsRow(
                server.name,
                modifier = if (opens) Modifier.rvRowPress(Role.Button, { editor.onDraft(server) }) else Modifier,
                icon = R.drawable.rv_sym_dns,
                subtitle = if (readOnly) "${server.address} / ${stringResource(R.string.rv_addnode_group_readonly)}" else server.address,
                // Only CJK is held together, so the address breaks as before and 唯讀檔案 does not split.
                subtitleKeepWords = readOnly,
                remove = edit?.takeIf { removable }?.let { RvRowRemove { onRemove(server.name) } },
                removeLabel = stringResource(R.string.rv_list_remove, server.name),
            )
        }
        RvItems(listOfNotNull(RvEditPart.ADD.takeIf { edit != null }), { it }) { RvSettingsAddRow(stringResource(R.string.rv_dns_server_new), { onAdding(RvDnsServer("", "")) }, disc = true) }
    }
}

/** The row skeletons a DNS server page waits on: a dns.dae names a server or two. */
private const val SKELETON_ROWS = 2

/**
 * 新增伺服器: the server's name, which DNS rules send to, and its address. 新增 takes a name no server has and an
 * address 自訂 would take ([DnsViewModel.honkAddress]), and writes the address in that form; each field says what is
 * wrong with it. [editing] a declared server, the name is shown and fixed, and 儲存 takes the address alone.
 */
@Composable
private fun ServerSheet(servers: List<RvDnsServer>, open: RvDnsServer?, onDraft: (RvDnsServer?) -> Unit, onDone: (RvDnsServer) -> Unit, editing: Boolean = false) {
    // The sheet keeps drawing its last form while it falls; visible reads [open] itself.
    val form = rememberRvLast(open)
    val name = form?.name?.trim().orEmpty()
    val address = form?.address?.trim().orEmpty()
    val taken = servers.any { it.name == name }
    // A declared server keeps the name its file writes, whatever a new one could be named.
    val badName = !editing && name.isNotEmpty() && !upstreamNameValid(name)
    val honkAddress = DnsViewModel.honkAddress(address)
    val badAddress = address.isNotEmpty() && honkAddress == null
    val canConfirm = name.isNotEmpty() && !taken && !badName && honkAddress != null
    // From the open form only: the one kept for the fall never acts.
    val confirm: () -> Unit = {
        open?.let { draft -> DnsViewModel.honkAddress(draft.address.trim())?.let { onDone(RvDnsServer(draft.name.trim(), it)) } }
        onDraft(null)
    }
    RvConfirmSheet(
        visible = open != null,
        title = stringResource(if (editing) R.string.rv_dns_server_edit_title else R.string.rv_dns_server_new),
        body = null,
        confirm = stringResource(if (editing) R.string.rv_save else R.string.rv_list_add),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = confirm,
        onDismiss = { onDraft(null) },
        confirmEnabled = canConfirm,
    ) {
        form?.let { draft -> RvFieldStack { ServerFields(draft, editing, taken, badName, badAddress, confirm.takeIf { canConfirm }, onDraft) } }
    }
}

@Composable
private fun ServerFields(draft: RvDnsServer, editing: Boolean, taken: Boolean, badName: Boolean, badAddress: Boolean, onDone: (() -> Unit)?, onDraft: (RvDnsServer?) -> Unit) {
    RvTextField(
        value = draft.name,
        onValueChange = { onDraft(draft.copy(name = it)) },
        label = stringResource(R.string.rv_group_edit_name),
        input = RvFieldInputOptions(enabled = !editing),
        error = when {
            taken -> stringResource(R.string.rv_dns_server_name_taken)
            badName -> stringResource(R.string.rv_dns_server_name_bad)
            else -> null
        },
    )
    RvTextField(
        value = draft.address,
        onValueChange = { onDraft(draft.copy(address = it)) },
        label = stringResource(R.string.rv_dns_server_address),
        error = if (badAddress) stringResource(R.string.rv_dns_server_address_bad) else null,
        input = rvDoneInput(onDone),
    )
}

/**
 * The banner of a group or DNS server the configuration would not lose, an error: [rules] rules still send traffic to
 * it, or with null other DNS settings may, so nothing changed; 查看規則 opens the rules.
 */
@Composable
internal fun rvDeleteRefusedBanner(name: String, rules: Int?, onRules: () -> Unit) = RvNotice(
    RvNoticeKind.Error,
    stringResource(R.string.rv_list_delete_failed_title, name),
    if (rules == null) stringResource(R.string.rv_dns_server_maybe_used) else pluralStringResource(R.plurals.rv_list_delete_refused_rules, rules, rules),
    stringResource(R.string.rv_list_delete_refused_action),
    onRules,
    titleKeepWords = false,
)
