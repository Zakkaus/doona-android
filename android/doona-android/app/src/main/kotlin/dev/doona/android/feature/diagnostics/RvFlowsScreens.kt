package dev.doona.android.feature.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvAppDisc
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardHeader
import dev.doona.android.designsystem.rv.RvEndSub
import dev.doona.android.designsystem.rv.RvEndValue
import dev.doona.android.designsystem.rv.RvEndValues
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvFlag
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSegmented
import dev.doona.android.designsystem.rv.RvSettingsAddRow
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvStatusChip
import dev.doona.android.designsystem.rv.RvTag
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.text
import dev.doona.android.feature.nodes.rememberRowsComposed

/**
 * 流量記錄 (doona web's 分流 › 記錄): what honk recorded of the flows it routed, newest first. The two
 * chips filter by the web toolbar's 網路協定 and 狀態, each shown while the list has a choice. 流量路徑 opens
 * the web's map tab as a page of its own. Each flow is its app (honk's uid), its target, the outbound it
 * went to, its state over its start; a tap opens the flow. Under the list a footnote counts the retained flows,
 * 觀測涵蓋範圍 says what honk can
 * see (the web's coverage badge spelt out), and 記錄設定 shows the recorder's mode (`recording.flows`) and opens the page
 * that changes it.
 */
@Composable
internal fun RvFlowsScreen(
    flows: List<RvFlow>,
    map: RvFlowMap,
    coverage: List<RvCoverage>,
    recording: RvLabel?,
    onBack: () -> Unit,
    onMap: () -> Unit,
    onFlow: (RvFlow) -> Unit,
    onRecording: () -> Unit,
    unrecorded: Boolean = false,
) {
    var udp by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var state by rememberSaveable { mutableStateOf<RvFlowState?>(null) }
    val protocols = (flows.map { it.udp } + listOfNotNull(udp)).distinct().sorted().map { it to stringResource(if (it) R.string.ui_udp else R.string.ui_tcp) }
    val states = (flows.map { it.state } + listOfNotNull(state)).distinct().sorted().map { it to stringResource(it.label) }
    val shown = flows.filter { (udp == null || it.udp == udp) && (state == null || it.state == state) }
    RvDiagPage(
        stringResource(R.string.rv_diag_flows),
        onBack,
        control = rvDiagChips(
            rvDiagPick(stringResource(R.string.rv_diag_all_protocols), protocols, udp, R.drawable.rv_sym_sync_alt) { udp = it },
            rvDiagPick(stringResource(R.string.rv_diag_all_states), states, state, R.drawable.rv_sym_info) { state = it },
        ),
    ) {
        RvGutter {
            RvCard {
                RvDiagNavRow(
                    R.drawable.rv_sym_call_split,
                    stringResource(R.string.rv_diag_traffic_path),
                    listOf(R.plurals.rv_diag_n_rules to map.rules.size, R.plurals.rv_diag_n_outbounds to map.outbounds.size, R.plurals.rv_diag_n_nodes to map.nodes.size)
                        .map { (id, n) -> pluralStringResource(id, n, n) }.joinToString(SEPARATOR),
                    onClick = onMap,
                )
            }
            // The rows that fill the window in the page's first frame, the rest one a frame after, as the node picker's.
            val composed = rememberRowsComposed(shown.size)
            Column {
                when {
                    shown.isNotEmpty() -> RvCard { shown.take(composed()).forEach { FlowLine(it) { onFlow(it) } } }
                    flows.isNotEmpty() -> RvNoMatches()
                    unrecorded -> RvUnrecorded(R.string.rv_diag_flows_unrecorded)
                    else -> RvNoRecords()
                }
                RvFootnote(pluralStringResource(R.plurals.rv_diag_flows_retained, flows.size, flows.size))
            }
        }
        RvDiagSection(stringResource(R.string.rv_diag_observation_coverage))
        RvGutter {
            RvCard { coverage.forEach { RvStatRow(it.scope.text(), it.value.text()) } }
            RvCard { RvDiagNavRow(R.drawable.rv_sym_settings, stringResource(R.string.rv_diag_recording_settings), recording?.text() ?: RV_NO_VALUE, onClick = onRecording) }
        }
    }
}

/** One flow, as 連線's rows: the app's icon, target:port cut in the middle over the app and the outbound, the state over the start. */
@Composable
private fun FlowLine(flow: RvFlow, onClick: () -> Unit) {
    val format = rememberRvFormat()
    val clock = flow.startedAtEpochMs?.let(format::clock) ?: RV_NO_VALUE
    RvRow(
        { RvAppDisc(flow.packageName) },
        (flow.target ?: flow.id) + flow.port?.let { PORT + it }.orEmpty(),
        listOfNotNull(flow.app.ifEmpty { null }, flow.out?.group?.text()).joinToString(SEPARATOR),
        onClick = onClick,
        titleLines = 1,
        titleOverflow = TextOverflow.MiddleEllipsis,
        subtitleKeepWords = false,
    ) {
        RvEndValues {
            RvEndValue(stringResource(flow.state.label), flow.state.trouble)
            RvEndSub(clock)
        }
    }
}

/** The rule that decided, the fallback in the rule pages' words; 「—」 without one. */
@Composable
private fun ruleText(flow: RvFlow): String = if (flow.rest) stringResource(R.string.rv_policy_rest) else flow.rule ?: RV_NO_VALUE

/**
 * A flow (doona web's record drawer): the app's disc over the target, and the trace's chips:
 * 完整 or 不完整, and its revision. Then the facts the drawer lists (App, 傳輸方式, 出站, 節點, 狀態, 規則 and, for a partial trace,
 * 不完整原因, with 規則來源 when honk re-evaluated the rule), 檢視連線 (disabled once the flow has ended), 新增規則 from this
 * flow, and 追蹤: each recorded stage in order, its time since the flow began on its header and its fields under it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RvFlowDetailScreen(flow: RvFlow, onBack: () -> Unit, onConnection: (String) -> Unit, onAddRule: () -> Unit) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val format = rememberRvFormat()
    val target = (flow.target ?: flow.id) + flow.port?.let { PORT + it }.orEmpty()
    RvScrollPage(target, insets, onBack = onBack) { titleBlock ->
        RvPageHeader(
            target,
            titleBlock,
            insets,
            mark = { RvAppDisc(flow.packageName, size = RvSize.headerDisc) },
            control = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(RvSpace.tight * 2), verticalArrangement = Arrangement.spacedBy(RvSpace.tight * 2)) {
                    if (flow.complete) {
                        RvStatusChip(R.drawable.rv_nodes_ic_check_circle, stringResource(R.string.rv_diag_complete), Rv.colors.positive)
                    } else {
                        RvStatusChip(R.drawable.rv_nodes_ic_warning, stringResource(R.string.rv_diag_partial), Rv.colors.fair)
                    }
                    RvTag(stringResource(R.string.rv_diag_revision, flow.revision))
                }
            },
        )
        RvGutter {
            RvCard {
                RvStatRow(stringResource(R.string.rv_diag_app), flow.app, valueKeepWords = false)
                RvStatRow(stringResource(R.string.rv_nodes_transport), stringResource(if (flow.udp) R.string.ui_udp else R.string.ui_tcp))
                RvStatRow(stringResource(R.string.rv_service_outbound), flow.out?.group?.text() ?: RV_NO_VALUE)
                if (flow.out == null || flow.out.node != null) RvStatRow(stringResource(R.string.rv_subs_add_node), flow.out?.node ?: RV_NO_VALUE, valueKeepWords = false)
                RvStatRow(stringResource(R.string.rv_diag_state), stringResource(flow.state.label))
                RvStatRow(stringResource(R.string.mode_rule), ruleText(flow), valueKeepWords = false)
                if (flow.recomputed) RvStatRow(stringResource(R.string.rv_diag_rule_source), stringResource(R.string.rv_diag_re_evaluated))
                if (flow.missing.isNotEmpty()) RvStatRow(stringResource(R.string.rv_diag_why_incomplete), flow.missing.map { it.text() }.joinToString(SEPARATOR))
                RvStatRow(stringResource(R.string.rv_diag_started), flow.startedAtEpochMs?.let(format::clock) ?: RV_NO_VALUE)
            }
            flow.connectionId?.let { id ->
                // honk keeps the id after the flow ends, when 連線 no longer has the connection: the row stays, disabled.
                val ended = flow.state == RvFlowState.Closed || flow.state == RvFlowState.Blocked || flow.state == RvFlowState.Failed
                RvCard { RvDiagNavRow(R.drawable.rv_sym_sync_alt, stringResource(R.string.rv_diag_view_connection), onClick = if (ended) null else ({ onConnection(id) })) }
            }
            RvCard { RvSettingsAddRow(stringResource(R.string.rv_policy_new_rule), onAddRule, disc = true) }
        }
        if (flow.steps.isNotEmpty()) {
            RvDiagSection(stringResource(R.string.rv_diag_trace))
            RvGutter {
                flow.steps.forEach { step ->
                    RvCard {
                        val clock = step.atEpochMs?.let(format::clock) ?: RV_NO_VALUE
                        val elapsed = step.elapsedUs?.let { stringResource(R.string.rv_diag_microseconds, rvCount(it)) } ?: RV_NO_VALUE
                        RvCardHeader(step.stage.text(), tag = clock + SEPARATOR + elapsed)
                        step.facts.forEach { RvStatRow(it.label.text(), it.value.text(), valueKeepWords = false) }
                    }
                }
            }
        }
    }
}

/**
 * 流量路徑 (doona web's 分流 › 總覽, the topology): the flows honk keeps, grouped by the rule that decided them (or by
 * the device that sent them), the outbound each rule sends to, and the node each group picked, each with its count of
 * flows. The first card counts all of them. A rule's line names its outbound, an outbound's its node, a node's the
 * outbounds that reach it; 直連 and 拒絕
 * end the path.
 */
@Composable
internal fun RvFlowMapScreen(map: RvFlowMap, total: Int, byDevice: Boolean, onByDevice: (Boolean) -> Unit, onBack: () -> Unit) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_diag_traffic_path)
    RvScrollPage(title, insets, onBack = onBack) { titleBlock ->
        val options = listOf(stringResource(R.string.rv_diag_by_rule), stringResource(R.string.rv_diag_by_device))
        RvPageHeader(title, titleBlock, insets, control = { RvSegmented(options, if (byDevice) 1 else 0, { onByDevice(it == 1) }) })
        RvGutter {
            RvCard { RvStatRow(stringResource(R.string.rv_diag_flows), rvCount(total.toLong())) }
            if (total == 0) RvNoRecords()
        }
        // The control stays; the other grouping fades through this one under it.
        RvFadeThrough(byDevice, "flow map", alignment = Alignment.TopCenter) { devices ->
            Column(Modifier.fillMaxWidth()) {
                Tiles(stringResource(if (devices) R.string.rv_diag_devices else R.string.rv_mode_rule), if (devices) map.devices else map.rules) {
                    RvIconDisc(if (devices) R.drawable.rv_sym_apps else R.drawable.rv_sym_rule)
                }
            }
        }
        Tiles(stringResource(R.string.rv_diag_outbounds), map.outbounds) { RvIconDisc(it.glyph ?: R.drawable.rv_sym_account_tree) }
        Tiles(stringResource(R.string.rv_nodes_title), map.nodes) { RvFlag(it.place?.flag, RvSize.rowDisc) }
    }
}

/** A section of the map: its [tiles] in a card under its [title], nothing without any. */
@Composable
private fun Tiles(title: String, tiles: List<RvMapTile>, leading: @Composable (RvMapTile) -> Unit) {
    if (tiles.isEmpty()) return
    RvDiagSection(title)
    RvGutter { RvCard { tiles.forEach { Tile(it) { leading(it) } } } }
}

/** A tile of the map as a row: its glyph, its name, its line, and its count of flows at the end. */
@Composable
private fun Tile(tile: RvMapTile, leading: @Composable () -> Unit) {
    val n = tile.flows
    RvRow(
        leading,
        tile.title.text(),
        tile.line?.text(),
        titleKeepWords = false,
        subtitleKeepWords = false,
        titleCode = tile.code,
        trailing = { RvEndValue(pluralStringResource(R.plurals.rv_diag_n_flows_short, n, n)) },
    )
}

private const val PORT = ":"
