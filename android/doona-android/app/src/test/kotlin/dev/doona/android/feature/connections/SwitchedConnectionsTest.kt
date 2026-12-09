@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.doona.android.feature.connections

import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkConnection
import dev.doona.android.honk.SelectionNetwork
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** [leftBehind] and [CloseSwitched]: which open connections a group's switch closes. */
class SwitchedConnectionsTest {
    private val open = listOf(
        connection("old", listOf("main", "tokyo")),
        connection("new", listOf("main", "osaka")),
        connection("old-udp", listOf("main", "tokyo"), udp = true),
        connection("nested", listOf("video", "main", "tokyo")),
        connection("other", listOf("video", "tokyo")),
        connection("unrecorded", emptyList()),
    )

    @Test
    fun itTakesTheGroupsConnectionsOnOtherMembers() {
        assertEquals(listOf("old", "old-udp", "nested"), chosen("osaka", SelectionNetwork.Both))
    }

    @Test
    fun oneNetworksSwitchLeavesTheOtherNetworkAlone() {
        assertEquals(listOf("old", "nested"), chosen("osaka", SelectionNetwork.Tcp))
        assertEquals(listOf("old-udp"), chosen("osaka", SelectionNetwork.Udp))
    }

    @Test
    fun aClearedPinTakesEveryConnectionThroughTheGroup() {
        assertEquals(listOf("old", "new", "old-udp", "nested"), chosen(null, SelectionNetwork.Both))
    }

    @Test
    fun aCleanupRunningAfterANewerSwitchKeepsTheNewerMembersConnections() = runTest {
        fun row(id: String, member: String) = """{"id":"$id","dst":"192.0.2.1:443","chain":["main","$member"],"started_at":null}"""
        val honk = FakeHonk().apply {
            on("GET", "/api/v1/connections?limit=1000&detail=full", 200, """{"tcp":[${row("a", "tokyo")},${row("c", "kyoto")}],"udp":[],"truncated":false,"total_tcp":2,"total_udp":0}""")
            on("DELETE", "/api/v1/connections/a", 204, "")
        }
        val close = CloseSwitched(honk, flowOf(true), this, StandardTestDispatcher(testScheduler))
        close.switched(RouteSwitch.Member("main", "osaka", SelectionNetwork.Both))
        close.switched(RouteSwitch.Member("main", "kyoto", SelectionNetwork.Both))
        advanceUntilIdle()
        assertEquals(setOf("/api/v1/connections/a"), honk.calls.filter { it.method == "DELETE" }.map { it.path }.toSet())
    }

    private fun chosen(member: String?, network: SelectionNetwork) =
        leftBehind(RouteSwitch.Member("main", member, network), open).map { it.id }

    private fun connection(id: String, chain: List<String>, udp: Boolean = false) =
        HonkConnection(id, udp, "example.com", 443, true, null, null, null, chain, null, null, null, null, null)
}
