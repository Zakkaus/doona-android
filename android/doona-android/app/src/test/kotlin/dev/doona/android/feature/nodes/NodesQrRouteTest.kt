package dev.doona.android.feature.nodes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.LocalRvUnder
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rememberRvPullState
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.honk.FakeHonk
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

/** 顯示 QR 碼 belongs to the picker or page it was asked from: another page in front never shows its link. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp")
class NodesQrRouteTest {
    @get:Rule
    val compose = createComposeRule()

    /** Runs what it is given at once, or keeps it while [holds]. */
    private class Io : CoroutineDispatcher() {
        val held = mutableListOf<Runnable>()
        var holds = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (holds) held += block else block.run()
        }
    }

    /** The picker stays drawn under the page opened from it, as [LocalRvUnder] tells it. */
    @Test
    fun `a QR code asked for in the picker does not open on the node's page over it`() {
        val io = Io()
        val vm = NodesViewModel(honk(), io, CoreNodePlaces, clock = { NOW }).also { it.load() }
        var over by mutableStateOf(false)
        compose.setContent {
            RvTheme(rvSystemScheme(false), false) {
                CompositionLocalProvider(LocalRvUnder provides { over }) {
                    NodesPull(vm, rememberRvPullState(open = true), onDetail = {}, onAdd = {}, onAddNode = {}) {}
                }
                if (over) NodeRoute(vm, "n-1", onBack = {})
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("Tokyo 01").onFirst().performTouchInput { longClick() }
        compose.waitForIdle()
        io.holds = true
        compose.onNodeWithText("Show QR code").performClick()
        compose.waitForIdle()
        assertTrue("the link is on its way", io.held.isNotEmpty())
        over = true
        compose.waitForIdle()
        io.holds = false
        compose.runOnIdle { io.held.toList().forEach { it.run() } }
        compose.waitForIdle()
        assertNull(vm.shown.value)
    }

    private companion object {
        const val NOW = 1_764_000_000_000L

        /** honk with one node, `n-1`, in its main group. */
        fun honk() = FakeHonk().apply {
            val node = """{"id":"n-1","name":"Tokyo 01","protocol":"vless","stream_transport":null,"subscription_tag":"s1","provider_id":"s1","group_ids":[],"health":[]}"""
            val provider = """{"id":"s1","name":"Harbor","kind":"subscription","url_redacted":"https://sub.example/s1","node_count":1,""" +
                """"updated_at":null,"expires_at":null,"traffic":null,"status":"ok","last_error":null}"""
            val chosen = """{"member_id":"n-1","resolved_leaf_node_id":"n-1","source":"runtime"}"""
            on("GET", "/api/v1/nodes", 200, """{"nodes":[$node],"next_cursor":null}""")
            on("GET", "/api/v1/nodes/n-1", 200, node)
            on("GET", "/api/v1/providers", 200, """{"providers":[$provider],"next_cursor":null}""")
            on("GET", "/api/v1/groups", 200, """[{"id":"g-Proxy","name":"Proxy"}]""")
            on(
                "GET",
                "/api/v1/groups/g-Proxy",
                200,
                """{"id":"g-Proxy","name":"Proxy","icon":null,"policy":{"kind":"selector","native":"selector"},"members":[{"id":"n-1","name":"Tokyo 01","kind":"node"}],""" +
                    """"runtime":{"selection":{"tcp":$chosen,"udp":$chosen},"health":[]},"capabilities":{"can_select":true,"can_override":false}}""",
            )
            on("GET", "/api/v1/rules", 200, """{"generation_id":"1","rules":[],"fallback":{"outbound":"Proxy","source":null}}""")
            on("GET", "/api/v1/x-honk/nodes/n-1/share-link", 200, """{"link":"socks5://a.example:1080"}""")
        }
    }
}
