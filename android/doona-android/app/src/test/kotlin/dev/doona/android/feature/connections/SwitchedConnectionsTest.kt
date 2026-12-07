package dev.doona.android.feature.connections

import dev.doona.android.honk.HonkConnection
import dev.doona.android.honk.SelectionNetwork
import org.junit.Assert.assertEquals
import org.junit.Test

/** [leftBehind]: which open connections a group's switch closes. */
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

    private fun chosen(member: String?, network: SelectionNetwork) =
        leftBehind(RouteSwitch.Member("main", member, network), open).map { it.id }

    private fun connection(id: String, chain: List<String>, udp: Boolean = false) =
        HonkConnection(id, udp, "example.com", 443, true, null, null, null, chain, null, null, null, null, null)
}
