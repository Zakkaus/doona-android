package dev.doona.android.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_ROW_TITLE_LINES
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvEditPart
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvListEdit
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRowRemove
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSettingsAddRow
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSkeletonCard
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonRow
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvWhole
import dev.doona.android.designsystem.rv.SEPARATOR

/** The two DNS lists of honk's `dns.routing` (schema 4 §8): `request` (查詢) and `response` (回應). */
internal enum class RvDnsList { Query, Response }

/**
 * A DNS statement's action: `reject`, `asis` (to the server the query was addressed to) and an upstream for a query;
 * `accept`, `reject` and an upstream (asked again) for a response.
 */
internal enum class RvDnsAction { Reject, AsIs, Accept, Upstream }

/**
 * A statement of a DNS list as the list shows it: its match in honk text ([source], null for the list's fallback, the
 * last row), what it does, the server it names and whether it runs ([enabled]; a paused one is listed as off). [key]
 * names the statement in the config it was read from, and a removal asks by it.
 */
@Immutable
internal data class RvDnsRow(val source: String?, val action: RvDnsAction, val upstream: String? = null, val enabled: Boolean = true, val key: String? = null)

/** honk's flat DNS tables: `routing` (查詢), `node_host` (節點網域) and a named resolver's `response` (回應). */
internal enum class RvDnsTableKind(val list: RvDnsList) {
    Routing(RvDnsList.Query),
    NodeHost(RvDnsList.Query),
    Resolver(RvDnsList.Response),
}

/** A flat table's rules in honk's order, those of the [resolver] named for its own. */
@Immutable
internal data class RvDnsTable(val kind: RvDnsTableKind, val rows: List<RvDnsTableRow>, val resolver: String? = null)

/**
 * A flat table's rule: its match in honk text ([source], null for the fallback), the file and line it is [at] (null when
 * honk could not place it, and then nothing else is known), its [action] and server when 動作 has a word for it, and its
 * other [stages] in honk text.
 */
@Immutable
internal data class RvDnsTableRow(
    val source: String?,
    val at: Pair<String, Int>?,
    val action: RvDnsAction? = null,
    val upstream: String? = null,
    val stages: List<String> = emptyList(),
)

/**
 * The two DNS lists of the config, query and response, each in file order and ending with its fallback, and its flat
 * [tables]; a routing table runs in place of the two lists.
 */
@Immutable
internal data class RvDnsLists(val query: List<RvDnsRow>, val response: List<RvDnsRow>, val tables: List<RvDnsTable> = emptyList())

/**
 * DNS 規則 (config plan row 17; no prototype, sample only): the config's DNS query and response statements, each list
 * as its own section in file order, how they are tried under the title. A row is the statement's match in honk text
 * (what the user finds in dns.dae), over its action and the server it names, after its action's glyph. The last row
 * is the list's fallback (其餘查詢, 其餘回應), which stays. A tap opens the row's page (the DNS rule page; a fallback's
 * holds its action alone). With
 * [edit] each statement ends with the remove control (the fallback keeps its chevron) and 新增規則 ends each card.
 * A [banner] (a removal the phone could not stage, a failed read) heads the sections. Before the first read ([lists]
 * null) each section's card is a skeleton of nav rows under its title, and the statements fade in over it. The flat
 * tables are read-only, each its own section: a tap opens the rule's line ([onOpenSource]), as the footnote says.
 */
@Composable
internal fun RvDnsRulesPage(
    lists: RvDnsLists?,
    onBack: () -> Unit,
    onOpen: (RvDnsList, Int) -> Unit = { _, _ -> },
    onAdd: (RvDnsList) -> Unit = {},
    onOpenSource: (String, Int) -> Unit = { _, _ -> },
    edit: RvListEdit? = null,
    banner: RvNotice? = null,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_dns_rules_title)
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    RvScrollPage(
        title,
        insets,
        onBack = onBack,
    ) { titleBlock ->
        RvPageHeader(title, titleBlock, insets, caption = { RvCaption(stringResource(R.string.rv_policy_rules_order)) })
        RvBannerSlot(banner, RvSpace.none)
        val tables = lists?.tables.orEmpty()
        val flat = tables.any { it.kind == RvDnsTableKind.Routing }
        if (!flat) {
            DnsSection(RvDnsList.Query, lists?.query, first = banner == null, edit, onOpen, { onAdd(RvDnsList.Query) }) { deleting = it }
            DnsSection(RvDnsList.Response, lists?.response, first = false, edit, onOpen, { onAdd(RvDnsList.Response) }) { deleting = it }
        }
        tables.forEachIndexed { i, table -> TableSection(table, first = flat && i == 0 && banner == null, onOpenSource) }
        if (tables.isNotEmpty()) RvFootnote(stringResource(R.string.rv_dns_rules_source_only))
    }
    // A list read again from a newer config has no statement of this key, so the question is dropped.
    val target = lists?.let { read ->
        read.query.withIndex().firstOrNull { (i, row) -> row.keyAt(RvDnsList.Query, i) == deleting }
            ?: read.response.withIndex().firstOrNull { (i, row) -> row.keyAt(RvDnsList.Response, i) == deleting }
    }?.value
    RvConfirmSheet(
        visible = target != null,
        title = stringResource(R.string.rv_rule_delete_title),
        body = stringResource(R.string.rv_rule_delete_body, target?.source.orEmpty()),
        confirm = stringResource(R.string.rv_rule_delete_confirm),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            deleting?.let { edit?.onRemove(it) }
            deleting = null
        },
        onDismiss = { deleting = null },
        bodyKeepWords = false,
    )
}

/** The row's [RvDnsRow.key]; its place in [list] for a sample, which was read from no config. */
private fun RvDnsRow.keyAt(list: RvDnsList, index: Int): String = key ?: "${list.name}:$index"

/**
 * One DNS list under its title: its statements, the fallback last; in an editable list the remove controls and 新增規則.
 * Until the list is read ([rows] null) the card is a skeleton of nav rows.
 */
@Composable
private fun DnsSection(
    list: RvDnsList,
    rows: List<RvDnsRow>?,
    first: Boolean,
    editing: RvListEdit?,
    onOpen: (RvDnsList, Int) -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
) {
    val heading = if (list == RvDnsList.Query) R.string.rv_config_dns_queries else R.string.rv_config_dns_answers
    val section = stringResource(heading)
    RvSectionTitle(section, Modifier.padding(horizontal = RvSpace.gutter), first = first)
    RvGutter {
        RvSkeletonFade(rows == null, { RvSkeletonCard(description = section) { repeat(SKELETON_ROWS) { RvSkeletonRow(it, chevron = true) } } }) {
            if (rows != null) Statements(list, rows, editing, onOpen, onAdd, onRemove)
        }
    }
}

/** One flat table under its title. */
@Composable
private fun TableSection(table: RvDnsTable, first: Boolean, onOpenSource: (String, Int) -> Unit) {
    val title = when (table.kind) {
        RvDnsTableKind.Routing -> stringResource(R.string.rv_config_dns_queries)
        RvDnsTableKind.NodeHost -> stringResource(R.string.rv_dns_node_host_rules)
        RvDnsTableKind.Resolver -> stringResource(R.string.rv_dns_resolver_rules, table.resolver.orEmpty())
    }
    RvSectionTitle(title, Modifier.padding(horizontal = RvSpace.gutter), first = first, identifier = table.resolver != null)
    RvGutter {
        RvCard { table.rows.forEachIndexed { i, row -> TableRow(table, i, row, onOpenSource) } }
    }
}

@Composable
private fun TableRow(table: RvDnsTable, index: Int, row: RvDnsTableRow, onOpenSource: (String, Int) -> Unit) {
    val icon = row.action?.glyph ?: if (row.stages.any { it.startsWith("reject(") }) R.drawable.rv_sym_block else R.drawable.rv_sym_dns
    val at = row.at ?: return RvSettingsRow(stringResource(R.string.rv_rule_edit_position_line, index + 1, table.rows.size), icon = icon)
    val rest = if (table.kind.list == RvDnsList.Query) R.string.rv_dns_rest_query else R.string.rv_dns_rest_response
    val source = row.source
    RvSettingsNavRow(
        source ?: stringResource(rest),
        icon,
        { onOpenSource(at.first, at.second) },
        subtitle = (listOfNotNull(row.action?.let { stringResource(rvDnsActionLabel(table.kind.list, it)) }, row.upstream) + row.stages).joinToString(SEPARATOR),
        code = source != null,
        titleLines = if (source != null) Int.MAX_VALUE else RV_ROW_TITLE_LINES,
        titleKeepWords = source == null,
        titleWhole = RvWhole.HonkText.takeIf { source != null },
    )
}

/** A read DNS list's card. */
@Composable
private fun Statements(list: RvDnsList, rows: List<RvDnsRow>, editing: RvListEdit?, onOpen: (RvDnsList, Int) -> Unit, onAdd: () -> Unit, onRemove: (String) -> Unit) {
    RvCard {
        rows.forEachIndexed { i, row ->
            val source = row.source
            val subtitle = dnsRowLine(list, row)
            if (source == null) {
                val title = stringResource(if (list == RvDnsList.Query) R.string.rv_dns_rest_query else R.string.rv_dns_rest_response)
                RvSettingsNavRow(title, row.action.glyph, { onOpen(list, i) }, subtitle = subtitle)
            } else {
                RvSettingsNavRow(
                    source,
                    row.action.glyph,
                    { onOpen(list, i) },
                    subtitle = subtitle,
                    code = true,
                    titleLines = Int.MAX_VALUE,
                    titleKeepWords = false,
                    titleWhole = RvWhole.HonkText,
                    remove = editing?.let { RvRowRemove { onRemove(row.keyAt(list, i)) } },
                    removeLabel = stringResource(R.string.rv_list_remove, source),
                )
            }
        }
        // Entering 編輯 it grows in under the rows, and leaving it folds away, as a row does.
        RvItems(listOfNotNull(RvEditPart.ADD.takeIf { editing != null }), { it }) { RvSettingsAddRow(stringResource(R.string.rv_policy_new_rule), onAdd, disc = true) }
    }
}

/** A row's line: its action, the server it names and, when paused, that it is off. */
@Composable
private fun dnsRowLine(list: RvDnsList, row: RvDnsRow): String = listOfNotNull(
    stringResource(rvDnsActionLabel(list, row.action)),
    row.upstream,
    stringResource(R.string.rv_rules_off).takeUnless { row.enabled },
).joinToString(SEPARATOR)

/** An action's glyph: 拒絕's block, a server's DNS mark, 原伺服器's onward arrow, 接受's check. */
@get:DrawableRes
private val RvDnsAction.glyph: Int
    get() = when (this) {
        RvDnsAction.Reject -> R.drawable.rv_sym_block
        RvDnsAction.Upstream -> R.drawable.rv_sym_dns
        RvDnsAction.AsIs -> R.drawable.rv_sym_arrow_right_alt
        RvDnsAction.Accept -> R.drawable.rv_sym_check
    }

@StringRes
internal fun rvDnsActionLabel(list: RvDnsList, action: RvDnsAction): Int = when (action) {
    RvDnsAction.Reject -> R.string.rv_policy_reject
    RvDnsAction.AsIs -> R.string.rv_dns_action_original
    RvDnsAction.Accept -> R.string.rv_dns_action_accept
    RvDnsAction.Upstream -> if (list == RvDnsList.Query) R.string.rv_dns_action_server else R.string.rv_dns_action_requery
}

/** Rows in each list's skeleton, as on DNS 伺服器. */
private const val SKELETON_ROWS = 2
