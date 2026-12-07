package dev.doona.android.prototype.rv.subs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NODE_LINK_PLACEHOLDER
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvBanner
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCheckRow
import dev.doona.android.designsystem.rv.RvConfirmContent
import dev.doona.android.designsystem.rv.RvDelta
import dev.doona.android.designsystem.rv.RvEndMark
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvInline
import dev.doona.android.designsystem.rv.RvLatencyText
import dev.doona.android.designsystem.rv.RvNodesSize
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSegmented
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSheetLayout
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.rvPress
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.messageRes
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.nodes.ui.RvNodeDisc
import dev.doona.android.feature.nodes.ui.rvNodeLine
import dev.doona.android.feature.nodes.ui.rvNodeTitle
import dev.doona.android.feature.subscriptions.RvGroupPick
import dev.doona.android.feature.subscriptions.RvSubsActions
import dev.doona.android.feature.subscriptions.RvSubsPage
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.rvShot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Samples of 新增節點's sheet redesigned inside the library (`proto-rv-addnode-sample-<a|b|c>-<state>`), for the owner
 * to pick one before the build-out (「我是說界面難看」, 2026-12-07). Each over 訂閱, at the phone's height, in three states:
 * the link tab empty with a link on the clipboard (`link`), a link honk refused (`error`), the chain tab (`chain`).
 * - a: 新增訂閱's form spacing. The segmented control, clipboard row, field and preview card stand [RvSpace.fieldGap] and
 *   [RvSpace.cardGap] apart; chain rows are 節點's row (latency on the title and subtitle lines, no info mark).
 * - b: a, the error as a banner under the switch (in sight with the title, with 重試), and the four preview rows, which
 *   only show 「—」 (honk-gap:node-link-preview), moved to the sheet's end and shown only once something is pasted.
 * - c: b, a one-line explanation, and the clipboard row as a paste mark inside the field's end.
 *
 * Round 2, for several links, one a line (「如果多個節點多行怎麼辦　C 版的按鈕很奇怪，不知道是不是位置問題」, 2026-12-07);
 * `multi` is three links pasted:
 * - c-multi: c as it is, so its mark is seen on a field of several lines.
 * - d: c, with 貼上 at the end of the field's label line, a field that grows with its links, and a count under it.
 * - e: b's clipboard row with c's one-line explanation, and d's growing field.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvAddNodeSampleShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test fun aLink() = shot(Variant.A, State.Link)

    @Test fun aError() = shot(Variant.A, State.Error)

    @Test fun aChain() = shot(Variant.A, State.Chain)

    @Test fun bLink() = shot(Variant.B, State.Link)

    @Test fun bError() = shot(Variant.B, State.Error)

    @Test fun bChain() = shot(Variant.B, State.Chain)

    @Test fun cLink() = shot(Variant.C, State.Link)

    @Test fun cError() = shot(Variant.C, State.Error)

    @Test fun cChain() = shot(Variant.C, State.Chain)

    @Test fun cMulti() = shot(Variant.C, State.Multi)

    @Test fun dLink() = shot(Variant.D, State.Link)

    @Test fun dMulti() = shot(Variant.D, State.Multi)

    @Test fun dError() = shot(Variant.D, State.Error)

    @Test fun dChain() = shot(Variant.D, State.Chain)

    @Test fun eLink() = shot(Variant.E, State.Link)

    @Test fun eMulti() = shot(Variant.E, State.Multi)

    private enum class Variant { A, B, C, D, E }

    private enum class State { Link, Error, Chain, Multi }

    private fun shot(variant: Variant, state: State) =
        compose.rvShot("addnode-sample-${variant.name.lowercase()}-${state.name.lowercase()}", dark = false) {
            Box(Modifier.fillMaxSize()) {
                RvSubsPage(rvSubsStateSample(), RvSubsActions())
                Sheet(variant, state)
            }
        }

    @Composable
    private fun Sheet(variant: Variant, state: State) {
        val title = stringResource(R.string.rv_addnode)
        val chain = state == State.Chain
        val help = when {
            chain -> R.string.rv_addnode_chain_help
            variant == Variant.A || variant == Variant.B -> R.string.rv_addnode_help
            else -> R.string.rv_addnode_help_short
        }
        RvSheetLayout({ 1f }, {}, RvSheetHead(title)) {
            RvConfirmContent(
                stringResource(help),
                stringResource(R.string.rv_add_import),
                stringResource(R.string.rv_cancel),
                onConfirm = {},
                onDismiss = {},
                confirmEnabled = state == State.Error || state == State.Multi,
                extra = {
                    RvSegmented(listOf(stringResource(R.string.rv_sub_link), stringResource(R.string.rv_node_chain)), if (chain) 1 else 0, {})
                    Spacer(Modifier.height(RvSpace.fieldGap))
                    if (chain) Chain() else Link(variant, state)
                },
            )
        }
    }

    /** The link tab: the clipboard's row or mark, the field, then 加入策略群組 and the preview once it can add. */
    @Composable
    private fun ColumnScope.Link(variant: Variant, state: State) {
        val failed = state == State.Error
        val pasted = state != State.Link
        val message = if (failed) stringResource(ErrorCode.Internal.messageRes()) else null
        if (failed && variant != Variant.A) {
            RvBanner(RvNotice(RvNoticeKind.Error, message.orEmpty(), null, stringResource(R.string.rv_retry), {}))
            Spacer(Modifier.height(RvSpace.cardGap))
        }
        if (!failed && variant != Variant.C && variant != Variant.D) {
            val paste = stringResource(R.string.rv_add_clipboard)
            RvCard(Modifier.padding(bottom = RvSpace.cardGap)) { RvRow({ RvIconDisc(R.drawable.rv_sym_content_paste) }, paste, null, onClick = {}) }
        }
        Field(variant, state, message.takeIf { variant == Variant.A })
        // honk-gap:node-link-preview: a keeps the card under the field; the others show it at the end once a link is in.
        if (variant == Variant.A) Preview(Modifier.padding(top = RvSpace.cardGap))
        if (pasted) Groups()
        if (variant != Variant.A && pasted) Preview(Modifier.padding(top = RvSpace.cardGap))
    }

    /** The link field: c's mark inside its end; d's label line over it and count under it; d and e grow with the links. */
    @Composable
    private fun Field(variant: Variant, state: State, error: String?) {
        val label = stringResource(R.string.rv_addnode_link)
        val own = variant == Variant.D
        if (own) {
            PasteLabel(label)
            Spacer(Modifier.height(RvSpace.noteGap))
        }
        val value = when {
            state == State.Link -> ""
            state == State.Multi -> listOf(LINK, TROJAN, SHADOWSOCKS).joinToString("\n")
            own -> listOf(LINK, BAD, SHADOWSOCKS).joinToString("\n")
            else -> LINK
        }
        val count = when {
            !own || state == State.Link -> null
            state == State.Error -> COUNT_BAD
            else -> COUNT
        }
        val mark: (@Composable () -> Unit)? =
            if (variant == Variant.C && state != State.Error) ({ RvEndMark(R.drawable.rv_sym_content_paste, stringResource(R.string.rv_add_clipboard)) {} }) else null
        RvTextField(
            value,
            {},
            label.takeUnless { own },
            name = label,
            placeholder = RV_NODE_LINK_PLACEHOLDER,
            supporting = count,
            error = error,
            trailing = mark,
            lines = if (variant == Variant.D || variant == Variant.E) GROWN_LINES else LINK_LINES,
        )
    }

    /**
     * The field's label with 貼上 at the line's end, in ink. The line keeps the label's height, so the gap to the field is
     * a labelled field's; 貼上's 48 dp target reaches past it, as [RvEndMark]'s does.
     */
    @Composable
    private fun PasteLabel(label: String) {
        val line = with(LocalDensity.current) { Rv.type.rowSub.lineHeight.toDp() }
        Row(Modifier.fillMaxWidth().height(line), verticalAlignment = Alignment.CenterVertically) {
            RvText(label, Rv.type.rowSub, Modifier.weight(1f).padding(start = RvSpace.rowPadding), color = Rv.colors.textSecondary)
            Box(
                Modifier.requiredHeight(RvSize.touch).rvPress(CircleShape, Role.Button, {}).padding(horizontal = RvSpace.rowPadding),
                contentAlignment = Alignment.Center,
            ) { RvInline(R.drawable.rv_sym_content_paste, PASTE, Rv.colors.text, Rv.type.action) }
        }
    }

    @Composable
    private fun Preview(modifier: Modifier) {
        RvCard(modifier) {
            RvStatRow(stringResource(R.string.rv_addnode_preview_name), RV_NO_VALUE)
            RvStatRow(stringResource(R.string.rv_addnode_preview_count), RV_NO_VALUE)
            RvStatRow(stringResource(R.string.rv_addnode_preview_skipped), RV_NO_VALUE)
            RvStatRow(stringResource(R.string.rv_addnode_preview_error), RV_NO_VALUE)
        }
    }

    /** 加入策略群組 as the sheet has it today (GroupPicks): a gutter under what it follows, its caption a tight gap over the card. */
    @Composable
    private fun Groups() {
        Column(Modifier.padding(top = RvSpace.gutter)) {
            Box(Modifier.padding(horizontal = RvSpace.rowPadding)) { RvCaption(stringResource(R.string.rv_addnode_groups)) }
            Spacer(Modifier.height(RvSpace.tight))
            RvCard {
                GROUPS.forEach { group ->
                    val line = if (group.every) stringResource(R.string.rv_addnode_group_every) else null
                    RvCheckRow({ RvIconDisc(R.drawable.rv_sym_account_tree) }, group.name, line, group.every, {}, enabled = group.enabled, titleKeepWords = false)
                }
            }
        }
    }

    /** The chain tab: its name, then the nodes as 節點's rows, the first two picked as hops 2 and 1. */
    @Composable
    private fun Chain() {
        RvTextField(CHAIN, {}, stringResource(R.string.rv_sub_name))
        val nodes = RvData.nodes.filter { it.name.startsWith("Hong Kong") }.sortedBy { it.name } + RvData.nodes.filter { it.name.startsWith("Taipei") }.take(2)
        val hops = nodes.take(2).map { it.id }.reversed()
        RvCard(Modifier.padding(top = RvSpace.cardGap)) {
            nodes.forEach { node ->
                val at = hops.indexOf(node.id)
                HopRow(node, at.takeIf { it >= 0 }?.let { stringResource(R.string.rv_node_hop, it + 1) })
            }
        }
    }

    /** 節點's row (RvNodeList's NodeRow): the latency on the title's line, its change on the subtitle's, no info mark. */
    @Composable
    private fun HopRow(node: RvNode, lead: String?) {
        RvRow(
            { RvNodeDisc(node, RvNodesSize.rowFlag, current = lead != null) },
            rvNodeTitle(node),
            rvNodeLine(lead, node.protocol, stringResource(node.place.label)),
            onClick = {},
            titleEnd = { RvLatencyText(node.latencyMs, node.timedOut) },
            subtitleEnd = { RvDelta(node.changeMs) },
            titleKeepWords = false,
        )
    }

    private companion object {
        const val LINK = "vless://b831381d-6324-4d53-ad4f-8cda48b30811@203.0.113.24:443?security=reality&type=tcp#%E6%9D%B1%E4%BA%AC%2003"
        const val CHAIN = "HK relay"
        const val LINK_LINES = 4
        const val TROJAN = "trojan://9f2c1a7e5b3d4c8fa1e6@198.51.100.7:443?security=tls&sni=hk.example.com&type=ws#Hong%20Kong%2005"
        const val SHADOWSOCKS = "ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTpleGFtcGxlLXBhc3N3b3Jk@192.0.2.58:8388?plugin=obfs-local#Taipei%2002"

        /** [TROJAN] without its scheme. */
        const val BAD = "9f2c1a7e5b3d4c8fa1e6@198.51.100.7:443?security=tls&sni=hk.example.com&type=ws#Hong%20Kong%2005"
        const val GROWN_LINES = 12

        // Sample text, zh-TW only, until the owner picks a variant.
        const val PASTE = "貼上"
        const val COUNT = "3 個節點"
        const val COUNT_BAD = "2 個節點，1 行無法讀取"
        val GROUPS = listOf(RvGroupPick("Proxy", every = true, writable = true), RvGroupPick("Auto", every = true, writable = true), RvGroupPick("Streaming", every = false, writable = true))
    }
}
