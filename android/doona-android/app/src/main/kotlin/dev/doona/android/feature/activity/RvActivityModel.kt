package dev.doona.android.feature.activity

import androidx.compose.runtime.Immutable
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.Mode
import dev.doona.android.engine.Status
import dev.doona.android.feature.model.RvDay
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.feature.model.RvSubscription

/**
 * What 活動's header, hero and traffic tiles read: the connection [status], the routing [mode] (null while honk publishes
 * none), the [node] that carries the traffic no rule picks (null in Direct, with no mode, or while nothing resolves), and the second's rates with the last minute's
 * samples, whether 活動's latency test is [testing], and whether the group that node comes from has nowhere to send
 * ([stranded]: it chose a group with no node, or has none), which the node's row warns of, whether honk's catalogue is
 * read and holds no node at all ([noNodes]), and the public address that
 * node's traffic leaves by ([exit], null until honk has answered). Only the rates and the
 * samples change on a second's tick ([steady] drops them).
 */
@Immutable
internal data class RvActivityState(
    val status: Status = Status.Stopped,
    val mode: RvRouteMode? = RvRouteMode.Rule,
    val node: RvMainNode? = null,
    val downRate: ULong? = null,
    val upRate: ULong? = null,
    val downHistory: List<Float> = emptyList(),
    val upHistory: List<Float> = emptyList(),
    val testing: Boolean = false,
    val stranded: Boolean = false,
    val noNodes: Boolean = false,
    val exit: RvExit? = null,
) {
    /** Traffic to carry (規則 or 全域) and nothing to carry it. */
    val bare: Boolean
        get() = noNodes && (mode == RvRouteMode.Rule || mode == RvRouteMode.Global)

    /** Connected with [bare] traffic: the header says so instead of the mode. */
    val connectedBare: Boolean
        get() = status is Status.Running && bare

    /** This state without what a second's tick changes: the rates and the minute's samples. */
    fun steady(): RvActivityState = copy(downRate = null, upRate = null, downHistory = emptyList(), upHistory = emptyList())

    fun liveRate(rate: ULong?): Double? = if (status is Status.Running) rate?.toDouble() else 0.0
}

/** The node the main group's TCP selection ends on, as 活動 shows it: its name and its last test. */
@Immutable
internal data class RvMainNode(val id: String, val name: String, val latencyMs: Int?, val failed: Boolean)

/** The public [address] traffic leaves by, as honk saw it at [atEpochMs]. No data class: its text must reach no log or report. */
@Immutable
internal class RvExit(val address: String, val atEpochMs: Long)

/** The way out 活動 shows: [nodeId], which group [groupId] chose, then through its [exit] node; no group where 全域 is pinned to the node itself. */
internal data class WayOut(val groupId: String?, val exit: String?, val nodeId: String)

/** The [way] out of the connection that began at [sinceEpochMs], which honk is asked the public address of once. */
internal data class ExitQuery(val sinceEpochMs: Long, val way: WayOut)

/** honk's answer to [query]. */
internal class ExitAnswer(val query: ExitQuery, val exit: RvExit)

/** The engine mode the mode action's menu switches to for [this]. */
internal fun RvRouteMode.engineMode(): Mode = when (this) {
    RvRouteMode.Rule -> Mode.Rule
    RvRouteMode.Global -> Mode.Global
    RvRouteMode.Direct -> Mode.Direct
}

internal fun Mode.routeMode(): RvRouteMode = when (this) {
    Mode.Rule -> RvRouteMode.Rule
    Mode.Global -> RvRouteMode.Global
    Mode.Direct -> RvRouteMode.Direct
}

/**
 * A rule target: the group's [label] and [groupId] (both null for 直連, which the page names), the node the group's TCP
 * selection ends on and, when the group's UDP ends on another node, that one; the bytes both ways the rules sent there
 * since the configuration was applied.
 */
@Immutable
internal data class RvActivityRule(val label: String?, val groupId: String?, val nodeId: String?, val bytes: Long?, val udpNodeId: String?)

/**
 * What 活動's cards read besides [RvActivityState] and its lists: today's bytes by the hour and where now falls in the day
 * (今日用量); now, for the subscriptions' end dates; how many rules the profile has (the
 * see-all line); the node the main group's selection ends on, which 最快節點 checks while no node is in use; a node by
 * its id, for the map's spot and the rule rows; and how a rule group picks, by its id.
 */
@Immutable
internal class RvActivityCards(
    val today: RvDay?,
    val nowHour: Float,
    val nowEpochMs: Long,
    val ruleCount: Int,
    val mainNodeId: String,
    val node: (String) -> RvNode?,
    val groupKind: (String) -> RvGroupKind?,
)

/**
 * What 活動 says when it cannot carry traffic, one at a time; the page's banner names each (see the sample's
 * `rvActivityBanner`). [route] is the sample's name for it.
 */
internal enum class RvActivityNotice(val route: String) {
    NoSubscription("empty"),
    NoNode("no-node"),
    VpnTaken("vpn-taken"),
    SignIn("sign-in"),
    Offline("offline"),
    CoreStopped("core-stopped"),
    Crash("crash"),
    StartFailed("failed-start"),
    StartNoApps("failed-no-apps"),
    StartIncompatible("failed-incompatible"),
    StartNoNodes("failed-no-nodes"),
    ConsentDenied("consent-denied"),
    NotifyDenied("notify-denied"),
    SystemStopped("system-stopped"),
}

/**
 * Where a notice's one action leads (owner decisions q-fail and q-startfail): what can mend its cause. Only a cause that
 * may pass on its own is retried by connecting again ([Reconnect]); no node leads to 新增訂閱, no allowed app to the
 * per-app list, an incompatible core to the update check, a refused VPN consent to the VPN settings, where another
 * app's always-on VPN, which refuses it without a prompt, is turned off.
 */
internal enum class ActivityRemedy { AddSubscription, PerApp, CheckUpdate, Reconnect, Retest, ExportReport, NetworkSettings, VpnSettings, NotifySettings, Background }

internal val RvActivityNotice.remedy: ActivityRemedy
    get() = when (this) {
        RvActivityNotice.NoSubscription, RvActivityNotice.StartNoNodes -> ActivityRemedy.AddSubscription
        RvActivityNotice.StartNoApps -> ActivityRemedy.PerApp
        RvActivityNotice.StartIncompatible -> ActivityRemedy.CheckUpdate
        RvActivityNotice.StartFailed, RvActivityNotice.CoreStopped, RvActivityNotice.VpnTaken -> ActivityRemedy.Reconnect
        RvActivityNotice.NoNode -> ActivityRemedy.Retest
        RvActivityNotice.Crash -> ActivityRemedy.ExportReport
        RvActivityNotice.SignIn, RvActivityNotice.Offline -> ActivityRemedy.NetworkSettings
        RvActivityNotice.ConsentDenied -> ActivityRemedy.VpnSettings
        RvActivityNotice.NotifyDenied -> ActivityRemedy.NotifySettings
        RvActivityNotice.SystemStopped -> ActivityRemedy.Background
    }

/** An action of 活動's that failed: which one, the engine's [code], and the action that tries it again. */
@Immutable
internal data class RvActivityFailure(val attempt: RvActivityAttempt, val code: ErrorCode, val retry: ActivityAction)

/** The actions whose failure 活動 shows as a banner where it happened (plan 8). */
internal enum class RvActivityAttempt { SwitchMode, TestLatency }

/**
 * Everything 活動 shows: the header's [state], the lists its cards read ([nodes], [subscriptions], [rules] by bytes),
 * the [cards]' own values, the one [notice] that heads the cards, a failed action's [failure], whether the page
 * still waits for its data ([loading]), and what to ask honk the public address of ([exitQuery], null while not connected).
 */
@Immutable
internal data class RvActivityUi(
    val state: RvActivityState,
    val noticeStatus: Status,
    val nodes: List<RvNode>,
    val subscriptions: List<RvSubscription>,
    val rules: List<RvActivityRule>?,
    val cards: RvActivityCards,
    val notice: RvActivityNotice?,
    val failure: RvActivityFailure?,
    val loading: Boolean,
    val hasSubscriptions: Boolean,
    val readError: ErrorCode? = null,
    val exitQuery: ExitQuery? = null,
)
