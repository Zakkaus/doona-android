package dev.doona.android.feature.connections

import dev.doona.android.honk.HonkConnection
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConnections
import dev.doona.android.honk.SelectionNetwork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** A change of route that connections already open do not follow. */
internal sealed interface RouteSwitch {
    /** The outbound mode, or 全域's target, changed: any connection may route differently now. */
    data object Mode : RouteSwitch

    /** Group [groupId] uses [memberId] on [network] now; null once its pin is cleared and the group picks again. */
    data class Member(val groupId: String, val memberId: String?, val network: SelectionNetwork) : RouteSwitch
}

/**
 * The [connections] a [switch] of a group leaves on their old route: those of its network whose chain goes through the
 * group to a member other than the new one.
 */
internal fun leftBehind(switch: RouteSwitch.Member, connections: List<HonkConnection>): List<HonkConnection> = connections.filter {
    val carried = when (switch.network) {
        SelectionNetwork.Both -> true
        SelectionNetwork.Tcp -> !it.udp
        SelectionNetwork.Udp -> it.udp
    }
    val at = it.chain.indexOf(switch.groupId)
    carried && at >= 0 && it.chain.getOrNull(at + 1) != switch.memberId
}

/** Told once honk has switched a route. */
internal fun interface AfterSwitch {
    fun switched(switch: RouteSwitch)
}

/**
 * Closes what a switch left on its old route, while [enabled] (切換後中斷舊連線): every connection after a change of mode,
 * [leftBehind] after a group's. It runs in [scope], so leaving the page does not stop it, and may run after a newer switch
 * of the group, whose connections it keeps. A connection honk does not carry itself, or that is already gone, stays as it
 * is.
 */
internal class CloseSwitched(
    api: NativeApi,
    private val enabled: Flow<Boolean>,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) : AfterSwitch {
    private val connections = NativeConnections(api)

    /** Each group's latest switch, by group and whether it is UDP's. */
    private val latest = ConcurrentHashMap<Pair<String, Boolean>, RouteSwitch.Member>()

    override fun switched(switch: RouteSwitch) {
        if (switch is RouteSwitch.Member) {
            if (switch.network != SelectionNetwork.Udp) latest[switch.groupId to false] = switch
            if (switch.network != SelectionNetwork.Tcp) latest[switch.groupId to true] = switch
        }
        scope.launch(io) {
            val _ = runCatching { if (enabled.first()) close(switch) }
        }
    }

    private fun close(switch: RouteSwitch) {
        when (switch) {
            // honk refuses a bulk close of more than a list's worth: the newest of them then close one by one.
            RouteSwitch.Mode -> if (runCatching { connections.closeAll() }.isFailure) closeEach(connections.list().rows)

            is RouteSwitch.Member -> closeEach(
                leftBehind(switch, connections.list().rows).filter { leftBehind(latest.getValue(switch.groupId to it.udp), listOf(it)).isNotEmpty() },
            )
        }
    }

    private fun closeEach(open: List<HonkConnection>) {
        open.forEach { val _ = runCatching { connections.close(it.id) } }
    }
}
