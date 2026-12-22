package dev.doona.android.feature.activity

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvAction
import dev.doona.android.designsystem.rv.RvChrome
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvDelta
import dev.doona.android.designsystem.rv.RvDotMotion
import dev.doona.android.designsystem.rv.RvDots
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvFilterChip
import dev.doona.android.designsystem.rv.RvHeader
import dev.doona.android.designsystem.rv.RvHero
import dev.doona.android.designsystem.rv.RvHeroSwipe
import dev.doona.android.designsystem.rv.RvMenuAnchor
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.designsystem.rv.RvPullLook
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonHero
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatsDots
import dev.doona.android.designsystem.rv.RvSteadyHero
import dev.doona.android.designsystem.rv.RvSteadyInline
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.RvValueFade
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.figure
import dev.doona.android.designsystem.rv.rvActionRowFit
import dev.doona.android.designsystem.rv.rvActionsStack
import dev.doona.android.designsystem.rv.rvAwake
import dev.doona.android.designsystem.rv.rvGlidingRate
import dev.doona.android.designsystem.rv.rvMapPan
import dev.doona.android.designsystem.rv.rvPullAnchor
import dev.doona.android.designsystem.rv.rvShortWindow
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Mode
import dev.doona.android.engine.Status
import dev.doona.android.engine.trafficHeld
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.feature.nodes.ui.rvLatencyFigure
import dev.doona.android.feature.nodes.ui.rvNodeTitle
import dev.doona.android.feature.policies.glyph
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest

/** [state] without the second's rates, which only the hero's figures read, from [ticking]; the map's pulse rests while [resting]. */
@Composable
internal fun Header(state: RvActivityState, ticking: State<RvActivityState>, mode: RvRouteMode?, resting: () -> Boolean, insets: WindowInsets, hero: HeroLook, node: (String) -> RvNode?, actions: @Composable () -> Unit) {
    val running = state.status is Status.Running || state.status is Status.Starting
    // Direct traffic uses no node, so the map marks no place; a node marks its city, or its country's centroid. A short
    // window marks none either: its hero stands where the marker would.
    val short = rvShortWindow()
    val spot = state.node?.takeIf { mode != RvRouteMode.Direct && !short }?.let { node(it.id)?.spot }
    val statusBar = with(LocalDensity.current) { insets.getTop(this).toDp() }
    var heroBounds by remember { mutableStateOf<Rect?>(null) }
    val pan = rvMapPan(spot)
    val live = RvDotMotion(rvPulse(state.status is Status.Running && spot != null, resting), pan.first, pan.second)
    // The dots run up behind the status bar, as Revolut's texture does, in the accent only while connected and in the fair
    // tone while it connects or disconnects (PV-c v3, the hero tinted by the connection state).
    val dots = when {
        state.status.busy -> Rv.colors.fair
        running -> Rv.colors.dots
        else -> Rv.colors.dotsIdle
    }
    RvHeader(spot, statusBar + RvDots.focusTop, statusBar, dots, heroBounds, live = live) {
        Spacer(Modifier.windowInsetsTopHeight(insets))
        // A short window (a phone in landscape) keeps only the bar's row over the hero, so the round actions are on the
        // first screen; every gap and target under it stays as it is.
        Spacer(Modifier.height(if (short) RvChrome.tabBarTop + RvChrome.control + RvSpace.controlToControl else RvSpace.headerTop))
        HeroBlock(state, ticking, mode, hero, Modifier.onPlaced { heroBounds = it.boundsInParent() })
        actions()
    }
}

/**
 * The hero ([placed] where the map keeps its dots faint) and the gap under it. H0 shows the
 * traffic. H1 shows it and the main node as two views a horizontal swipe turns between ([RvHeroPages]); 統計's pager dots
 * at the gap's top mark which one (owner item a11y-page-dots: they mark it only; TalkBack and the keyboard turn the
 * views on [RvHeroPages]). The dots' [RvSize.touch] band is the gap, so the node pill under it ([NodesPill]) stays where it is.
 */
@Composable
private fun HeroBlock(state: RvActivityState, ticking: State<RvActivityState>, mode: RvRouteMode?, hero: HeroLook, placed: Modifier) {
    if (hero.swipe == RvHeroSwipe.Off) {
        HeroFigure(ticking, mode, placed, hero.loading)
        Spacer(Modifier.height(RvSpace.controlGap))
        return
    }
    val pager = rememberRvHeroPager(HERO_VIEWS)
    val names = listOf(stringResource(R.string.rv_hero_all_traffic), stringResource(R.string.rv_main_node))
    RvHeroPages(pager, names, placed) { if (it == 0) HeroFigure(ticking, mode, Modifier, hero.loading) else MainNodeFigure(state, mode, hero.nodes) }
    RvStatsDots(names.size, pager.view, Modifier, band = RvSize.touch)
}

/**
 * The main node's name under the hero, 節點 where there is none (Direct, or honk names none yet), as Revolut's Accounts
 * pill under the balance, a gap over the actions: the pull-down's anchor ([rvPullAnchor]), sharp while 活動 washes out
 * under the pull, the picker growing out of it. A tap opens the picker as the pull's release does, or 節點's page
 * ([onNodes]) where 活動 has no pull. A long name ends in an ellipsis inside the gutters.
 */
@Composable
internal fun NodesPill(state: RvActivityState, listed: (String) -> RvNode?, pull: RvPullLook, onNodes: () -> Unit) {
    val node = state.node?.takeIf { state.mode != RvRouteMode.Direct }
    val label = node?.let { rvNodeTitle(it.name, listed(it.id)?.place) } ?: stringResource(R.string.rv_nodes_title)
    Box(Modifier.fillMaxWidth().padding(horizontal = RvSpace.gutter), contentAlignment = Alignment.Center) {
        RvFilterChip(label, pull.open ?: onNodes, Modifier.rvPullAnchor(pull).testTag(RV_NODES_PILL))
    }
    Spacer(Modifier.height(RvSpace.controlGap))
}

internal const val RV_NODES_PILL = "rv-nodes-pill"

/**
 * The state and the mode over the download rate, the upload rate under it; a new state fades through the old (the two
 * captions differ in length, so a cross-fade would lay them over each other), the rates glide to each second's value
 * ([rvGlidingRate]). Read
 * from [ticking] here, so that a tick recomposes the figures and not the header around them. While [loading], their
 * skeleton.
 */
@Composable
private fun HeroFigure(ticking: State<RvActivityState>, mode: RvRouteMode?, modifier: Modifier, loading: Boolean) {
    RvSkeletonFade(loading, { RvSkeletonHero() }, modifier) { HeroLines(ticking, mode) }
}

@Composable
private fun HeroLines(ticking: State<RvActivityState>, mode: RvRouteMode?) {
    val state = ticking.value
    // As wide as the page, so a rate line's centred place in it changes with the line's width and the line glides there.
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val line = if (state.connectedBare) stringResource(R.string.rv_connected_no_nodes) else stringResource(state.status.label) + SEPARATOR + modeText(mode)
        RvFadeThrough(line, "caption", alignment = Alignment.TopCenter) { RvText(it, Rv.type.caption) }
        Spacer(Modifier.height(RvSpace.tight))
        val down = rvGlidingRate(state.liveRate(state.downRate), state.status)
        val spoken = stringResource(R.string.rv_a11y_download, down.toString())
        RvSteadyHero(down, spoken)
        Spacer(Modifier.height(RvSpace.subGap))
        // The hero is the download rate, so the line under it carries the other direction only (N-10).
        val up = rvGlidingRate(state.liveRate(state.upRate), state.status)
        RvSteadyInline(R.drawable.rv_sym_arrow_upward, up, Rv.colors.textSecondary, Rv.type.sub, stringResource(R.string.rv_a11y_upload, up.toString()))
    }
}

/**
 * H1's second view in the hero's three slots: 主節點 and the node's place, its latency as the figure (the number large,
 * the unit small, as the rate's), its name and the change since the test before under it. Direct traffic uses no node,
 * so it shows dashes. A node switch cross-fades, as the outbound card's row does; keyed by the node's id, so a new test
 * of the same node fades only its latency.
 */
@Composable
private fun MainNodeFigure(state: RvActivityState, mode: RvRouteMode?, nodes: List<RvNode>) {
    RvValueFade(state.node?.takeIf { mode != RvRouteMode.Direct }, Alignment.TopCenter, keyOf = { it?.id }) { node ->
        val listed = node?.let { at -> nodes.firstOrNull { it.id == at.id } }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            RvText(stringResource(R.string.rv_main_node) + SEPARATOR + (listed?.let { stringResource(it.place.label) } ?: RV_NO_VALUE), Rv.type.caption)
            Spacer(Modifier.height(RvSpace.tight))
            RvValueFade(node?.latencyMs?.takeUnless { node.failed }, Alignment.Center) { latency ->
                val figure = rvLatencyFigure(latency)
                RvHero(figure.whole, figure.unit)
            }
            Spacer(Modifier.height(RvSpace.subGap))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RvSpace.tight)) {
                RvText(node?.let { rvNodeTitle(it.name, listed?.place) } ?: RV_NO_VALUE, Rv.type.sub, color = Rv.colors.textSecondary)
                RvDelta(listed?.changeMs?.takeUnless { node.failed })
            }
        }
    }
}

/**
 * Connect or disconnect (busy while either is under way), the outbound mode and a latency test (Mode and Latency
 * drawn, their full names read, so the four labels keep their size) and more, their labels one size ([rvActionRowFit]); two rows of two where a large font would crowd one ([rvActionsStack]). 中斷連線 holds from the connect's start to the disconnect's end, so a disconnect
 * under way keeps its word beside its busy bar and turns to 連線 with the glyph when it has ended; while it is under way
 * the action takes no tap.
 */
@Composable
internal fun HeroActions(state: RvActivityState, onAction: (ActivityAction) -> Unit, onConnect: () -> Unit, routes: RvActivityRoutes, pickMode: ((Mode) -> Unit)?) {
    var asking by remember { mutableStateOf(false) }
    val on = state.status is Status.Running || state.status.busy || state.status.trafficHeld
    val labels = listOf(
        stringResource(if (on) R.string.rv_disconnect else R.string.rv_connect),
        stringResource(R.string.rv_action_mode),
        stringResource(R.string.rv_action_latency),
        stringResource(R.string.rv_more),
    )
    val testName = stringResource(R.string.rv_test_latency)
    // Both words of the toggle, so connecting never changes the layout.
    val words = labels + stringResource(R.string.rv_connect) + stringResource(R.string.rv_disconnect)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = RvSpace.gutter)) {
        val stacked = rvActionsStack(words, maxWidth / labels.size)
        val style = rvActionRowFit(labels, maxWidth / if (stacked) 2 else labels.size)
        val first: @Composable RowScope.() -> Unit = {
            val toggle = if (on) {
                ({ onAction(ActivityAction.Disconnect) })
            } else if (state.bare) {
                ({ asking = true })
            } else {
                onConnect
            }
            // A disconnect under way takes no second one: the tap would only start it again.
            RvAction(R.drawable.rv_sym_power, labels[0], toggle, Modifier.weight(1f), busy = state.status.busy, labelStyle = style, enabled = state.status != Status.Stopping)
            ModeAction(state.mode, pickMode, labels[1], style, Modifier.weight(1f))
        }
        val second: @Composable RowScope.() -> Unit = {
            RvAction(R.drawable.rv_sym_speed, labels[2], routes.test, Modifier.weight(1f), busy = state.testing, labelStyle = style, enabled = !state.testing, description = testName)
            MoreAction(routes, labels[3], style, Modifier.weight(1f))
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(RvSpace.controlToControl)) {
                Row(Modifier.fillMaxWidth(), content = first)
                Row(Modifier.fillMaxWidth(), content = second)
            }
        } else {
            Row(Modifier.fillMaxWidth()) {
                first()
                second()
            }
        }
    }
    ConnectionTicks(state.status)
    ConnectBareSheet(asking, { asking = false }, routes.addNode, onConnect)
}

/** Asked before connecting with no node under 規則 or 全域: [addNode] leads to 新增節點, [connect] goes on without one; a tap outside, a drag or Back only closes. */
@Composable
private fun ConnectBareSheet(visible: Boolean, close: () -> Unit, addNode: () -> Unit, connect: () -> Unit) {
    RvConfirmSheet(
        visible = visible,
        title = stringResource(R.string.rv_connect_bare_title),
        body = stringResource(R.string.rv_connect_bare_body),
        confirm = stringResource(R.string.rv_addnode),
        dismiss = stringResource(R.string.rv_connect_anyway),
        onConfirm = {
            close()
            addNode()
        },
        onDismiss = {
            close()
            connect()
        },
        onDismissRequest = close,
    )
}

/**
 * 出站模式: a tap opens a menu of 規則, 全域 and 直連, the [current] one checked; picking another gives it to [pick].
 * Disabled with no [pick]. A pick ticks as a segment does; a failed switch rejects (ActivityRoute's RvRejectHaptic).
 */
@Composable
private fun ModeAction(current: RvRouteMode?, pick: ((Mode) -> Unit)?, label: String, style: TextStyle, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val items = if (pick == null) {
        emptyList()
    } else {
        RvRouteMode.entries.map { mode ->
            val chosen = mode == current
            RvMenuItem(stringResource(mode.label), if (chosen) R.drawable.rv_sym_check else mode.glyph, selected = chosen) {
                if (!chosen) {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    pick(mode.engineMode())
                }
            }
        }
    }
    val name = stringResource(R.string.act_mode)
    RvMenuAnchor(items, modifier) { open, _ ->
        RvAction(R.drawable.rv_sym_directions, label, open ?: {}, Modifier.fillMaxWidth(), labelStyle = style, enabled = open != null, description = name)
    }
}

/** A connect or a disconnect is under way. */
private val Status.busy: Boolean get() = this == Status.Starting || this == Status.Stopping

/**
 * One haptic confirm when [status] becomes connected and one when a disconnect ends, a reject when a connect fails;
 * none on the first look.
 */
@Composable
private fun ConnectionTicks(status: Status) {
    val haptic = LocalHapticFeedback.current
    val last = remember { arrayOf(status) }
    LaunchedEffect(status) {
        val before = last[0]
        last[0] = status
        when {
            status is Status.Running && before !is Status.Running -> haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            status == Status.Stopped && before == Status.Stopping -> haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            status is Status.Failed && before == Status.Starting -> haptic.performHapticFeedback(HapticFeedbackType.Reject)
        }
    }
}

/**
 * The marker's pulse while [on] (connected, with a place to mark): 0 to 1 each [RvMotion.PULSE_MS]; 0 off, without
 * motion, on 活動 kept under another tab ([rvAwake]), or while [resting] (read where it is drawn, so resting redraws
 * nothing but the ring, once).
 */
@Composable
internal fun rvPulse(on: Boolean, resting: () -> Boolean): () -> Float {
    if (!on || Rv.motion.instant || !rvAwake()) return { 0f }
    var phase by remember { mutableFloatStateOf(0f) }
    // The loop runs only while the ring is not resting: a resting pulse asks for no frame (it used to keep an infinite
    // transition going and only stop reading it). It starts again from the ring's first frame. Each frame is an infinite
    // animation's frame, so a test that waits for idle stops the loop, as it stops an infinite transition.
    LaunchedEffect(resting) {
        snapshotFlow { resting() }.collectLatest { paused ->
            phase = 0f
            if (paused) return@collectLatest
            val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            val period = RvMotion.PULSE_MS * 1_000_000L * scale
            var start = -1L
            while (true) {
                withInfiniteAnimationFrameNanos { now ->
                    if (start < 0) start = now
                    phase = RvMotion.Decelerate.transform(((now - start) % period.toLong().coerceAtLeast(1L)) / period)
                }
            }
        }
    }
    return { if (resting()) 0f else phase }
}

/** H1's hero: 全部流量, then 主節點. */
private const val HERO_VIEWS = 2

/**
 * The header's status: a short word, never a reason sentence (owner decision q-actcaption, 2026-11-26), which the
 * notice below gives. Every failed start reads 連線失敗, the VPN notification's word; a VPN another app or the system
 * turned off reads 未連線, as the approved vpn-taken sample does.
 */
private val Status.label: Int
    get() = when (this) {
        is Status.Running -> R.string.backend_connected

        Status.Starting -> R.string.status_starting

        Status.Stopping -> R.string.status_stopping

        Status.Stopped -> R.string.status_stopped

        is Status.Failed -> when (reason) {
            FailureReason.NoAllowedApps, FailureReason.StartFailed, FailureReason.IncompatibleCore, FailureReason.VpnNotEstablished -> R.string.vpn_status_failed
            FailureReason.CoreStopped -> R.string.status_failed_core_stopped
            FailureReason.Revoked -> R.string.status_stopped
        }
    }

/**
 * What a page that needs the VPN says of a status that is not Running: 未連線 only once the VPN is off, else the
 * header's word (a held tunnel is up, and one waiting for another start reads 連線中). Null while Running.
 */
internal val Status.awayLabel: Int?
    get() = when {
        this is Status.Running -> null
        ended -> R.string.status_stopped
        else -> forControls.label
    }
