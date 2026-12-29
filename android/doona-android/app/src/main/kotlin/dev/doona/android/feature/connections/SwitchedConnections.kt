package dev.doona.android.feature.connections

import dev.doona.android.feature.attempt
import dev.doona.android.honk.ConnectionListDto
import dev.doona.android.honk.Group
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

    /**
     * Group [groupId] uses [memberId] on [network] now; null once its pin is cleared and the group picks again. [before]
     * is the group as read before the switch, where the caller has it.
     */
    data class Member(val groupId: String, val memberId: String?, val network: SelectionNetwork, val before: Group? = null) : RouteSwitch
}

/**
 * Whether [switch] leaves [connection] on the group's old route. honk records no chain for a connection it sends direct
 * or blocks, only the group routing chose, so such a connection is matched by the switched group's name, and left
 * behind only where the group used another member before.
 */
internal fun leftBehind(switch: RouteSwitch.Member, connection: HonkConnection): Boolean {
    val carried = when (switch.network) {
        SelectionNetwork.Both -> true
        SelectionNetwork.Tcp -> !connection.udp
        SelectionNetwork.Udp -> connection.udp
    }
    if (connection.chain.isEmpty()) {
        val group = switch.before?.takeIf { it.name == connection.outbound } ?: return false
        val used = group.runtime.selection.let { if (connection.udp) it.udp else it.tcp }?.memberId
        return carried && (switch.memberId == null || used != switch.memberId)
    }
    val at = connection.chain.indexOf(switch.groupId)
    return carried && at >= 0 && connection.chain.getOrNull(at + 1) != switch.memberId
}

/** Runs the route [change] on the caller's I/O dispatcher and schedules any ensuing cleanup. */
internal fun interface AfterSwitch {
    suspend fun switch(route: RouteSwitch, change: () -> Unit)
}

/**
 * While [enabled], closes connections open before the change: all for a mode change, or those left behind by a group
 * switch. honk lists only the newest 1,000, so older ones stay open once those listed hold none to close. Cleanup runs
 * in [scope] so leaving the page does not stop it.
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

    /**
     * Whether the cleanup of [route] closes [connection]. A newer switch keeps what runs on its member; a connection with
     * no chain names no member for it to keep.
     */
    private fun closes(route: RouteSwitch, connection: HonkConnection): Boolean {
        if (route !is RouteSwitch.Member) return true
        if (!leftBehind(route, connection)) return false
        val newer = latest[route.groupId to connection.udp]
        return connection.chain.isEmpty() || newer == null || leftBehind(newer, connection)
    }

    override suspend fun switch(route: RouteSwitch, change: () -> Unit) {
        val open = attempt { if (enabled.first()) connections.list() else null }.getOrNull()
        val before = System.currentTimeMillis()
        change()
        when (route) {
            RouteSwitch.Mode -> latest.clear()

            is RouteSwitch.Member -> {
                if (route.network != SelectionNetwork.Udp) latest[route.groupId to false] = route
                if (route.network != SelectionNetwork.Tcp) latest[route.groupId to true] = route
            }
        }
        if (open == null) return
        scope.launch(io) {
            var page: ConnectionListDto = open
            var rows = page.rows
            while (true) {
                var closed = false
                for (connection in rows) {
                    if (!closes(route, connection)) continue
                    if (runCatching { connections.close(connection.id) }.isSuccess) closed = true
                }
                if (!page.truncated || !closed) break
                page = attempt { connections.list() }.getOrNull() ?: break
                // A relist also sees connections opened after the switch.
                rows = page.rows.filter { it.startedAtEpochMs?.let { started -> started < before } == true }
            }
        }
    }
}
