@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.doona.android.feature.connections

import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkConnection
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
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
    fun aConnectionSentDirectIsMatchedByTheGroupRoutingChose() = runTest {
        val rows = listOf("here" to "Proxy", "elsewhere" to "Video").joinToString(",") { (id, outbound) ->
            """{"id":"$id","dst":"192.0.2.1:443","outbound":"$outbound","chain":[],"started_at":null}"""
        }
        val honk = FakeHonk().apply {
            on("GET", "/api/v1/connections?limit=1000&detail=full", 200, """{"tcp":[$rows],"udp":[],"truncated":false,"total_tcp":2,"total_udp":0}""")
            on(
                "GET",
                "/api/v1/groups/main",
                200,
                """{"id":"main","name":"Proxy","icon":null,"policy":{"kind":"selector","native":"selector"},"members":[],""" +
                    """"runtime":{"selection":{"tcp":{"member_id":"tokyo","source":"override"},"udp":null},"health":[]},""" +
                    """"capabilities":{"can_select":true,"can_override":false}}""",
            )
            on("DELETE", "/api/v1/connections/here", 204, "")
        }
        val before = NativeCatalog(honk).group("main")
        val close = CloseSwitched(honk, flowOf(true), this, StandardTestDispatcher(testScheduler))
        close.switch(RouteSwitch.Member("main", "tokyo", SelectionNetwork.Both, before)) {}
        advanceUntilIdle()
        assertEquals("the member did not change", emptyList<String>(), honk.calls.filter { it.method == "DELETE" }.map { it.path })
        // A later pick of the member used before does not spare what the earlier switch left behind.
        close.switch(RouteSwitch.Member("main", "osaka", SelectionNetwork.Both, before)) {}
        close.switch(RouteSwitch.Member("main", "tokyo", SelectionNetwork.Both, before)) {}
        advanceUntilIdle()
        assertEquals(listOf("/api/v1/connections/here"), honk.calls.filter { it.method == "DELETE" }.map { it.path })
    }

    @Test
    fun aCleanupRunningAfterANewerSwitchKeepsTheNewerMembersConnections() = runTest {
        val honk = FakeHonk().apply {
            on("GET", "/api/v1/connections?limit=1000&detail=full", 200, """{"tcp":[${row("a", "tokyo")},${row("c", "kyoto")}],"udp":[],"truncated":false,"total_tcp":2,"total_udp":0}""")
            on("DELETE", "/api/v1/connections/a", 204, "")
        }
        val close = CloseSwitched(honk, flowOf(true), this, StandardTestDispatcher(testScheduler))
        close.switch(RouteSwitch.Member("main", "osaka", SelectionNetwork.Both)) {}
        close.switch(RouteSwitch.Member("main", "kyoto", SelectionNetwork.Both)) {}
        advanceUntilIdle()
        assertEquals(setOf("/api/v1/connections/a"), honk.calls.filter { it.method == "DELETE" }.map { it.path }.toSet())
    }

    @Test
    fun aModeSwitchClearsLatestWithoutThrowingInAConcurrentMemberCleanup() = runTest {
        val honk = FakeHonk().apply {
            on("GET", "/api/v1/connections?limit=1000&detail=full", 200, """{"tcp":[${row("a", "tokyo")}],"udp":[],"truncated":false,"total_tcp":1,"total_udp":0}""")
            on("DELETE", "/api/v1/connections/a", 204, "")
        }
        val close = CloseSwitched(honk, flowOf(true), this, StandardTestDispatcher(testScheduler))
        close.switch(RouteSwitch.Member("main", "osaka", SelectionNetwork.Both)) {}
        close.switch(RouteSwitch.Mode) {}
        advanceUntilIdle()
        assertEquals(setOf("/api/v1/connections/a"), honk.calls.filter { it.method == "DELETE" }.map { it.path }.toSet())
    }

    @Test
    fun aSwitchClosesOnlyConnectionsFromBeforeTheChange() = runTest {
        val path = "/api/v1/connections?limit=1000&detail=full"
        for (route in listOf(RouteSwitch.Mode, RouteSwitch.Member("main", null, SelectionNetwork.Both))) {
            val honk = FakeHonk().apply {
                on("GET", path, 200, """{"tcp":[${row("old", "tokyo")}],"udp":[],"truncated":false,"total_tcp":1,"total_udp":0}""")
                on("DELETE", "/api/v1/connections/old", 204, "")
            }
            val close = CloseSwitched(honk, flowOf(true), this, StandardTestDispatcher(testScheduler))
            close.switch(route) {
                honk.on("GET", path, 200, """{"tcp":[${row("old", "tokyo")},${row("new", "osaka")}],"udp":[],"truncated":false,"total_tcp":2,"total_udp":0}""")
            }
            advanceUntilIdle()
            assertEquals(listOf("/api/v1/connections/old"), honk.calls.filter { it.method == "DELETE" }.map { it.path })
        }
    }

    @Test
    fun truncatedCleanupRelistsUntilNothingCloses() = runTest {
        val listPath = "/api/v1/connections?limit=1000&detail=full"
        val first = row("first", "tokyo")
        val older = row("older", "tokyo", "2000-01-01T00:00:00Z")
        val refused = row("refused", "tokyo", "2000-01-01T00:00:00Z")
        val new = row("new", "osaka", "2100-01-01T00:00:00Z")
        val honk = FakeHonk().apply {
            on("GET", listPath, 200, truncated(first))
            on("DELETE", "/api/v1/connections/first", 204, "")
            on("DELETE", "/api/v1/connections/older", 204, "")
            on("DELETE", "/api/v1/connections/refused", 404, "{}")
        }
        val api = object : NativeApi by honk {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>) =
                honk.call(method, path, body, headers).also {
                    when (path) {
                        "/api/v1/connections/first" -> honk.on("GET", listPath, 200, truncated(new, older))
                        "/api/v1/connections/older" -> honk.on("GET", listPath, 200, truncated(new, refused))
                        else -> Unit
                    }
                }
        }
        val close = CloseSwitched(api, flowOf(true), this, StandardTestDispatcher(testScheduler))
        close.switch(RouteSwitch.Mode) {}
        advanceUntilIdle()
        assertEquals(listOf(listPath, "/api/v1/connections/first", listPath, "/api/v1/connections/older", listPath, "/api/v1/connections/refused"), honk.calls.map { it.path })
    }

    private fun truncated(vararg rows: String) = """{"tcp":[${rows.joinToString(",")}],"udp":[],"truncated":true,"total_tcp":1001,"total_udp":0}"""

    private fun chosen(member: String?, network: SelectionNetwork) =
        open.filter { leftBehind(RouteSwitch.Member("main", member, network), it) }.map { it.id }

    private fun row(id: String, member: String, startedAt: String? = null) =
        """{"id":"$id","dst":"192.0.2.1:443","chain":["main","$member"],"started_at":${startedAt?.let { "\"$it\"" }}}"""

    private fun connection(id: String, chain: List<String>, udp: Boolean = false) =
        HonkConnection(id, udp, "example.com", 443, true, null, null, null, chain, null, null, null, null, null)
}
