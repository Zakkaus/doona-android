package dev.doona.android.feature.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvBusy
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvEndSub
import dev.doona.android.designsystem.rv.RvEndValue
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvFootnoted
import dev.doona.android.designsystem.rv.RvGlass
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSeeAll
import dev.doona.android.designsystem.rv.RvSettingsAddRow
import dev.doona.android.designsystem.rv.RvSettingsCard
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetBody
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvSwitchRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.RvWhole
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.feature.model.text
import dev.doona.android.feature.nodes.rememberRowsComposed

/**
 * DNS 查詢 (doona web's DNS › 查詢, `POST /dns/query`): the name to ask, then the request's settings as settings rows
 * (類型, A and AAAA unless [type] picks one; 上游, 依規則 leaving the pick to `dns.routing` unless [upstream] picks one,
 * absent when honk lists none and none is picked; each picks in a sheet; 略過快取), and 查詢 at the bottom. Each result follows under
 * its name and type: whether the cache answered, the status, the resolver that answered, the upstream, the route's source and rule, and the time;
 * then 回答記錄, each answer's whole data over its owner (when it is not the name asked, as down a CNAME chain), type and TTL.
 * 新增規則 starts a rule from the name; 檢視快取 opens DNS 快取.
 * The keyboard's search key submits as 查詢 does, and either puts the keyboard away, off the result.
 * [onQuery] is null with no name to ask; while a query runs ([querying]) 查詢 shows it is busy and takes no second tap.
 */
@Composable
internal fun RvDnsQueryScreen(
    domain: String,
    onDomain: (String) -> Unit,
    bypass: Boolean,
    onBypass: (Boolean) -> Unit,
    results: List<RvDnsResult>,
    banner: RvNotice?,
    onQuery: (() -> Unit)?,
    onBack: () -> Unit,
    onViewCache: () -> Unit,
    onAddRule: () -> Unit,
    querying: Boolean = false,
    type: RvDnsPick = RvDnsPick(),
    upstream: RvDnsPick = RvDnsPick(),
) {
    var pickingType by rememberSaveable { mutableStateOf(false) }
    var pickingUpstream by rememberSaveable { mutableStateOf(false) }
    val typeTitle = stringResource(R.string.rv_diag_type)
    val upstreamTitle = stringResource(R.string.rv_diag_upstream)
    val allTypes = RV_DNS_TYPES.joinToString(SEPARATOR)
    val byRule = stringResource(R.string.rv_diag_by_rule)
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val submit = {
        keyboard?.hide()
        focus.clearFocus()
        onQuery?.invoke()
        Unit
    }
    RvDiagPage(
        stringResource(R.string.rv_diag_dns_query),
        onBack,
        bottomAction = { RvPrimaryButton(stringResource(R.string.rv_diag_query), submit, enabled = onQuery != null || querying, busy = querying) },
    ) {
        RvGutter(banner = banner) {
            Column(verticalArrangement = Arrangement.spacedBy(RvSpace.formGap)) {
                RvTextField(
                    value = domain,
                    onValueChange = onDomain,
                    label = stringResource(R.string.rv_rule_edit_domain),
                    input = RvFieldInputOptions(
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                        onAction = KeyboardActionHandler { submit() },
                    ),
                )
                RvSettingsCard {
                    RvSettingsNavRow(typeTitle, R.drawable.rv_sym_dns, { pickingType = true }, type.picked ?: allTypes)
                    if (upstream.options.isNotEmpty() || upstream.picked != null) {
                        RvSettingsNavRow(upstreamTitle, R.drawable.rv_sym_link, { pickingUpstream = true }, upstream.picked ?: byRule, subtitleKeepWords = upstream.picked == null)
                    }
                    RvSwitchRow(R.drawable.rv_sym_sync_alt, stringResource(R.string.rv_diag_bypass_cache), bypass, onChange = onBypass)
                }
            }
        }
        // The first answer opens under the fields as one block; another answer fades through it in place.
        RvItems(listOfNotNull(results.takeIf { it.isNotEmpty() }), key = { RESULTS }) { shown ->
            RvFadeThrough(shown, "dns results", alignment = Alignment.TopCenter) { answer ->
                Column(Modifier.fillMaxWidth()) {
                    answer.forEach { result ->
                        Result(result) {
                            if (result === answer.last()) {
                                RvCard { RvSettingsAddRow(stringResource(R.string.rv_policy_new_rule), onAddRule, disc = true) }
                                RvCard { RvDiagNavRow(R.drawable.rv_sym_memory, stringResource(R.string.rv_diag_view_cache), onClick = onViewCache) }
                            }
                        }
                    }
                }
            }
        }
    }
    PickSheet(pickingType, typeTitle, allTypes, type) { pickingType = false }
    PickSheet(pickingUpstream, upstreamTitle, byRule, upstream) { pickingUpstream = false }
}

/** A setting of the query as a sheet of choices: [unpicked] first, then each of [pick]'s options; a tap picks and closes. */
@Composable
private fun PickSheet(visible: Boolean, title: String, unpicked: String, pick: RvDnsPick, onDismiss: () -> Unit) {
    RvSheet(visible, onDismiss, RvSheetHead(title)) {
        RvSheetBody(null, block = {
            RvSettingsRadioCard {
                (listOf(null) + pick.options).forEach { value ->
                    RvRadioRow(null, value ?: unpicked, value == pick.picked, titleKeepWords = value == null) {
                        pick.onPick(value)
                        onDismiss()
                    }
                }
            }
        })
    }
}

@Composable
private fun Result(result: RvDnsResult, after: @Composable ColumnScope.() -> Unit) {
    RvDiagSection(result.domain + " " + result.type)
    RvGutter {
        RvCard {
            RvStatRow(stringResource(R.string.rv_diag_cache), cacheText(result.cached))
            RvStatRow(stringResource(R.string.rv_diag_state), result.status)
            RvStatRow(stringResource(R.string.rv_diag_resolver), result.resolver ?: RV_NO_VALUE, valueKeepWords = false)
            RvStatRow(stringResource(R.string.rv_diag_upstream), result.upstream ?: RV_NO_VALUE, valueKeepWords = false)
            RvStatRow(stringResource(R.string.rv_diag_route_source), result.routeSource.text())
            RvStatRow(stringResource(R.string.rv_diag_route_rule), result.routeRule ?: RV_NO_VALUE, valueKeepWords = false)
            RvStatRow(stringResource(R.string.rv_diag_elapsed), rvMs(result.elapsedMs))
        }
    }
    Answers(result.answers, result.domain, result.status, after)
}

/** 回答記錄: each answer as a row, or with none the library's empty caption with the [status] honk answered; then [after]. */
@Composable
private fun Answers(answers: List<RvDnsAnswer>, asked: String, status: String, after: @Composable ColumnScope.() -> Unit) {
    RvDiagSection(stringResource(R.string.rv_diag_answers))
    RvGutter {
        if (answers.isEmpty()) {
            RvEmptyCaption(stringResource(R.string.rv_diag_no_answers), status)
        } else {
            RvCard {
                answers.forEach { a ->
                    val owner = a.owner?.takeUnless { it.equals(asked, ignoreCase = true) }
                    val line = listOfNotNull(owner, a.type, stringResource(R.string.rv_diag_ttl, a.ttl)).joinToString(SEPARATOR)
                    RvRow(null, a.data, line, titleLines = Int.MAX_VALUE, titleKeepWords = false, subtitleKeepWords = false, titleWhole = RvWhole.HonkText)
                }
            }
        }
        after()
    }
}

/**
 * DNS 快取 (doona web's DNS › 快取, `GET /dns/cache`): the bar's capsule matches names (the web's 比對內容, whose
 * matches 刪除符合項目 deletes); the chips pick a
 * type and whether expired entries show, each shown while the entries have a choice. Each entry is its name, its type, when it expires and until when honk may
 * still serve it stale, with its status at the end. Under the entries a footnote counts the runtime cache and says it
 * lives only in memory. 清除全部快取 ends the page; while
 * [clearing] its row stays and a busy bar fades in at its end, and the entries read after it fade through the old.
 * A tap opens an entry's details, unless [onEntry] is null.
 */
@Composable
internal fun RvDnsCacheScreen(
    entries: List<RvDnsCacheEntry>,
    total: Long?,
    banner: RvNotice?,
    clearing: Boolean,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onEntry: ((RvDnsCacheEntry) -> Unit)? = null,
) {
    val count = total?.let(::rvCount) ?: RV_NO_VALUE
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var withExpired by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val types = (entries.filter { withExpired == true || !it.expired }.map { it.type } + listOfNotNull(type)).distinct().sorted().map { it to it }
    val composed = rememberRowsComposed(entries.size)
    RvDiagPage(
        stringResource(R.string.rv_diag_dns_cache),
        onBack,
        control = rvDiagChips(
            rvDiagPick(stringResource(R.string.rv_diag_all_types), types, type, R.drawable.rv_sym_dns) { type = it },
            rvDiagPick(
                stringResource(R.string.rv_diag_without_expired),
                listOf(true to stringResource(R.string.rv_diag_with_expired)),
                withExpired,
                R.drawable.rv_sym_schedule,
                shown = withExpired != null || entries.any { it.expired },
            ) { withExpired = it },
        ),
        field = rvDiagSearch(entries.isNotEmpty(), query, { query = it }, stringResource(R.string.rv_diag_match_names)),
    ) {
        RvGutter(banner = banner) {
            RvFootnoted(pluralStringResource(R.plurals.rv_diag_cache_caption, total?.toInt() ?: 0, count)) {
                RvFadeThrough(entries, "dns cache", alignment = Alignment.TopCenter) { held ->
                    val shown = held.filter { (withExpired == true || !it.expired) && (type == null || it.type == type) && it.domain.contains(query.trim(), ignoreCase = true) }
                    when {
                        shown.isNotEmpty() -> CacheEntries(shown.take(composed()), onEntry)
                        held.isNotEmpty() -> RvNoMatches()
                        total != null -> RvNoRecords()
                    }
                }
            }
            DeleteCard(stringResource(R.string.rv_diag_clear_all_cache), clearing, onClear)
        }
    }
}

/** A destructive action of the cache; while [busy] it takes no tap and a busy bar fades in at its end. */
@Composable
private fun DeleteCard(title: String, busy: Boolean, onClick: () -> Unit) {
    RvCard {
        RvRow(
            { RvIconDisc(R.drawable.rv_sym_delete, destructive = true) },
            title,
            null,
            onClick = { if (!busy) onClick() },
            trailing = { RvFadeThrough(busy, "busy", alignment = Alignment.CenterEnd) { if (it) RvBusy(Modifier.width(RvSize.busy)) } },
        )
    }
}

@Composable
private fun CacheEntries(entries: List<RvDnsCacheEntry>, onEntry: ((RvDnsCacheEntry) -> Unit)?) {
    val format = rememberRvFormat()
    RvCard {
        entries.forEach { e ->
            val expires = stringResource(R.string.rv_diag_expires, format.time(e.expiresAtEpochMs))
            val stale = e.staleUntilEpochMs?.let { stringResource(R.string.rv_diag_stale_until, format.time(it)) }
            RvRow(
                null,
                e.domain,
                listOfNotNull(e.type, expires, stale).joinToString(SEPARATOR),
                onClick = onEntry?.let { { it(e) } },
                titleEnd = { RvEndValue(e.status) },
                titleKeepWords = false,
            )
        }
    }
}

/**
 * A cache entry's details, laid out as a DNS record's: the name; 類型, then of each of its [entries] 狀態, 到期, 逾期可用至
 * and 上游 over 回答記錄, busy while [reading]; and 刪除此筆快取, absent when [onRemove] is null. An entry [gone] from honk's cache says only that.
 */
@Composable
internal fun RvDnsCacheEntryScreen(
    domain: String,
    type: String,
    entries: List<RvDnsCacheEntry>,
    reading: Boolean,
    banner: RvNotice?,
    removing: Boolean,
    onRemove: (() -> Unit)?,
    onBack: () -> Unit,
    gone: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val format = rememberRvFormat()
    val remove: @Composable ColumnScope.() -> Unit = { onRemove?.let { DeleteCard(stringResource(R.string.rv_diag_delete_cache_entry), removing, it) } }
    RvScrollPage(domain, insets, onBack = onBack) { titleBlock ->
        RvPageHeader(domain, titleBlock, insets)
        if (gone) RvGutter { RvCard { RvRow(null, stringResource(R.string.rv_reason_not_found), null) } }
        // With no entry to show while reading or after a failed read (restored alone), only what was asked.
        (if (gone) emptyList() else entries.ifEmpty { listOf(null) }).forEachIndexed { i, e ->
            RvGutter(banner = banner.takeIf { i == 0 }) {
                RvCard {
                    RvStatRow(stringResource(R.string.rv_diag_type), type)
                    RvStatRow(stringResource(R.string.rv_diag_state), e?.status ?: RV_NO_VALUE)
                    RvStatRow(stringResource(R.string.rv_diag_expiry), e?.let { format.time(it.expiresAtEpochMs) } ?: RV_NO_VALUE)
                    RvStatRow(stringResource(R.string.rv_diag_stale_limit), e?.staleUntilEpochMs?.let { format.time(it) } ?: RV_NO_VALUE)
                    RvStatRow(stringResource(R.string.rv_diag_upstream), e?.upstream ?: RV_NO_VALUE, valueKeepWords = false)
                }
            }
            val after: @Composable ColumnScope.() -> Unit = { if (i >= entries.lastIndex) remove() }
            val answers = e?.answers
            if (answers != null) {
                Answers(answers, domain, e.status, after)
            } else {
                RvDiagSection(stringResource(R.string.rv_diag_answers))
                RvGutter {
                    if (reading) RvBusy() else RvCard { RvRow(null, RV_NO_VALUE, null) }
                    after()
                }
            }
        }
    }
}

/**
 * DNS 記錄 (doona web's DNS › 解析記錄, `GET /dns/log`): the bar's capsule filters names; the chips pick a type and a device, each shown while the records have a choice. Each record
 * is the name asked over its type and its result (the answers, or the failing status in the error hue), its time over
 * where the answer came from (快取命中, or the upstream and its time); a tap opens the record, by its place in all
 * [pages]. Under the list a footnote counts what honk retains and what is loaded. 載入較舊記錄 loads the next page, which opens under the ones loaded as one block; 匯出 CSV stays disabled
 * and says why. With no record, a caption says so, and when [unrecorded] that honk records none.
 */
@Composable
internal fun RvDnsLogScreen(
    pages: List<List<RvDnsLogRecord>>,
    retained: Int,
    banner: RvNotice?,
    onOlder: (() -> Unit)?,
    onRecord: (Int) -> Unit,
    onBack: () -> Unit,
    unrecorded: Boolean = false,
) {
    val loaded = pages.sumOf { it.size }
    val filter = dnsLogFilter(pages.flatten())
    // A page leaving (the list read again) is drawn from its own records, not from the pages now held.
    val starts = pages.runningFold(0) { at, page -> at + page.size }
    val blocks = pages.mapIndexed { p, page -> DnsLogBlock(p, page.mapIndexed { i, r -> IndexedValue(starts[p] + i, r) }.filter { filter.matches(it.value) }) }
    // The first page's rows that fill the window in the page's first frame, the rest one a frame after, as the node
    // picker's; a page 載入較舊記錄 adds opens as one block.
    val composed = rememberRowsComposed(pages.firstOrNull()?.size ?: 0)
    RvDiagPage(
        stringResource(R.string.rv_diag_dns_log),
        onBack,
        control = filter.control,
        field = filter.field,
    ) {
        RvGutter(banner = banner) {
            val none = blocks.all { it.records.isEmpty() }
            if (loaded == 0) {
                RvDnsLogEmpty(unrecorded)
            } else if (none) {
                RvNoMatches()
            }
            if (!none || onOlder != null) {
                RvFootnoted(stringResource(R.string.rv_diag_dns_log_caption, retained, loaded)) {
                    RvCard {
                        // Each page is one block: a page loaded later opens as a whole, not row by row.
                        RvItems(blocks, key = { it.index }) { block ->
                            Column(Modifier.fillMaxWidth()) {
                                (if (block.index == 0) block.records.take(composed()) else block.records).forEach { (at, r) -> DnsLogRow(r) { onRecord(at) } }
                            }
                        }
                        RvSeeAll(stringResource(R.string.rv_diag_load_older_records), shown = onOlder != null) { onOlder?.invoke() }
                    }
                }
            }
            RvCard { RvDiagNavRow(R.drawable.rv_sym_download, stringResource(R.string.rv_diag_export_csv), stringResource(R.string.rv_diag_export_unavailable), onClick = null) }
        }
    }
}

@Composable
private fun DnsLogRow(r: RvDnsLogRecord, onClick: () -> Unit) {
    val format = rememberRvFormat()
    val failed = r.status != DNS_OK
    // The row names what the question asked for; a CNAME on the way is on the record's page.
    val result = if (failed) r.status else r.answers.filter { it.type == r.type }.joinToString(SEPARATOR) { it.data }
    RvRow(
        null,
        r.name,
        stringResource(R.string.rv_diag_dns_log_line, r.type, result),
        onClick = onClick,
        titleEnd = { RvEndValue(format.clock(r.atEpochMs)) },
        subtitleEnd = { RvEndSub(if (r.cached) cacheText(true) else listOfNotNull(r.upstream, rvMs(r.elapsedMs)).joinToString(SEPARATOR)) },
        titleKeepWords = false,
        subtitleError = failed,
    )
}

/** What a DNS page says without a record: that there is none yet, or, [unrecorded], only that honk records none. */
@Composable
internal fun RvDnsLogEmpty(unrecorded: Boolean) =
    if (unrecorded) {
        RvEmptyCaption(stringResource(R.string.rv_diag_dns_unrecorded), stringResource(R.string.rv_diag_dns_unrecorded_caption))
    } else {
        RvEmptyCaption(stringResource(R.string.rv_diag_dns_no_records), stringResource(R.string.rv_diag_dns_no_records_caption))
    }

/** DNS 記錄's filters over the [records] loaded: the chips, the bar's search, and whether a record passes them. */
@Composable
private fun dnsLogFilter(records: List<RvDnsLogRecord>): DnsLogFilter {
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var device by rememberSaveable { mutableStateOf<String?>(null) }
    val self = stringResource(R.string.rv_diag_the_resolver_itself)
    val types = (records.map { it.type } + listOfNotNull(type)).distinct().sorted().map { it to it }
    val devices = (records.map { it.device() } + listOfNotNull(device)).distinct().sorted().map { it to it.ifEmpty { self } }
    return DnsLogFilter(
        rvDiagChips(
            rvDiagPick(stringResource(R.string.rv_diag_all_types), types, type, R.drawable.rv_sym_dns) { type = it },
            rvDiagPick(stringResource(R.string.rv_diag_all_devices), devices, device, R.drawable.rv_sym_apps) { device = it },
        ),
        rvDiagSearch(records.isNotEmpty(), query, { query = it }, stringResource(R.string.rv_diag_domain_contains)),
    ) { (type == null || it.type == type) && (device == null || it.device() == device) && it.name.contains(query.trim(), ignoreCase = true) }
}

private class DnsLogFilter(val control: (@Composable () -> Unit)?, val field: (@Composable (RvGlass, Modifier) -> Unit)?, val matches: (RvDnsLogRecord) -> Boolean)

/** The address a query came from, without its port; empty for the resolver's own. */
private fun RvDnsLogRecord.device(): String = src?.substringBeforeLast(':').orEmpty()

/** DNS 記錄's page [index] of those loaded: its records that pass the filters, each with its place in all of them. */
private data class DnsLogBlock(val index: Int, val records: List<IndexedValue<RvDnsLogRecord>>)

/**
 * A DNS record (doona web's 解析記錄 drawer): the name; the facts (類型, 裝置, 狀態, 快取, 上游,
 * 路由來源, 路由規則, 耗時, 時間), 回答記錄, and 新增規則 from the record.
 */
@Composable
internal fun RvDnsRecordScreen(record: RvDnsLogRecord, onBack: () -> Unit, onAddRule: () -> Unit) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val clock = rememberRvFormat().clock(record.atEpochMs)
    RvScrollPage(record.name, insets, onBack = onBack) { titleBlock ->
        RvPageHeader(record.name, titleBlock, insets)
        RvGutter {
            RvCard {
                RvStatRow(stringResource(R.string.rv_diag_type), record.type)
                RvStatRow(stringResource(R.string.rv_report_device), record.src ?: stringResource(R.string.rv_diag_the_resolver_itself), valueKeepWords = false)
                RvStatRow(stringResource(R.string.rv_diag_state), record.status)
                RvStatRow(stringResource(R.string.rv_diag_cache), cacheText(record.cached))
                RvStatRow(stringResource(R.string.rv_diag_upstream), record.upstream ?: RV_NO_VALUE, valueKeepWords = false)
                RvStatRow(stringResource(R.string.rv_diag_route_source), record.routeSource.text())
                RvStatRow(stringResource(R.string.rv_diag_route_rule), record.routeRule ?: RV_NO_VALUE, valueKeepWords = false)
                RvStatRow(stringResource(R.string.rv_diag_elapsed), rvMs(record.elapsedMs))
                RvStatRow(stringResource(R.string.rv_diag_time), clock)
            }
        }
        Answers(record.answers, record.name, record.status) { RvCard { RvSettingsAddRow(stringResource(R.string.rv_policy_new_rule), onAddRule, disc = true) } }
    }
}

@Composable
private fun cacheText(cached: Boolean): String = if (cached) stringResource(R.string.rv_diag_cache_hit) else stringResource(R.string.rv_diag_cache_miss)

/** The status of a lookup that honk answered. */
internal const val DNS_OK = "NOERROR"

/** The key of DNS 查詢's answers as one block. */
private const val RESULTS = "results"

/** The types DNS 查詢 asks honk for unless one is picked. */
internal val RV_DNS_TYPES = listOf("A", "AAAA")

/** The types DNS 查詢 offers when honk advertises none. */
internal val RV_DNS_COMMON_TYPES = listOf("A", "AAAA", "CNAME", "HTTPS", "MX", "NS", "TXT")

/** A setting of DNS 查詢: the value [picked], null for the default, and the [options] its sheet offers beside that. */
internal class RvDnsPick(val picked: String? = null, val options: List<String> = emptyList(), val onPick: (String?) -> Unit = {})
