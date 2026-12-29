package dev.doona.android.feature.nodes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.RvPart
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.SelectionNetwork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

/** The 節點 routes while honk runs in Global mode, and a node's name as its page draws it. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp")
class NodesGlobalRouteTest {
    @get:Rule
    val compose = createComposeRule()

    private val honk = HonkFixtures.rvSample().apply {
        val global = HonkFixtures.body("runtime-mode/rv-sample-global")
        on("GET", HonkFixtures.MODE_PATH, 200, global)
        on("PUT", HonkFixtures.MODE_PATH, 200, global)
        on("PUT", SELECTION, 200, HonkFixtures.SELECTED)
    }

    private fun viewModel() = NodesViewModel(honk, Dispatchers.Unconfined, CoreNodePlaces, clock = { 0L }).also { it.load() }

    private fun writes() = honk.calls.filter { it.method == "PUT" }.map { it.path }

    @Test
    fun `a search not opened from 活動 still makes the node the main one`() {
        val vm = viewModel()
        compose.setContent { RvTheme(rvSystemScheme(false), false) { NodeSearchRoute(vm, onClose = {}, onDetail = {}, onAdd = {}, onAddNode = {}) } }
        compose.waitForIdle()
        compose.onAllNodesWithText("Tokyo 02").onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { writes().isNotEmpty() }
        assertEquals(listOf(SELECTION), writes())
    }

    @Test
    fun `the Global picker takes a node with no main group and offers no 設為主節點`() {
        honk.on("GET", "/api/v1/rules", 200, """{"generation_id":"1","rules":[],"fallback":{"outbound":"direct","source":null}}""")
        val vm = viewModel()
        compose.setContent { RvTheme(rvSystemScheme(false), false) { NodeSearchRoute(vm, onClose = {}, onDetail = {}, onAdd = {}, onAddNode = {}, pinsGlobal = true) } }
        compose.waitForIdle()
        compose.onNodeWithText("Tap a node to use it in Global mode").assertExists()
        compose.onNodeWithText("Tokyo 02").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        compose.onNodeWithText("Test latency").assertExists()
        compose.onNodeWithText("Set as main node").assertDoesNotExist()
        compose.onAllNodesWithText("Tokyo 02").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { writes().isNotEmpty() }
        assertEquals(listOf(HonkFixtures.MODE_PATH), writes())
    }

    @Test
    fun `a failed Global pick is neither shown nor made again by a search that does not pin Global`() {
        honk.on("PUT", HonkFixtures.MODE_PATH, 409, ERROR)
        val vm = viewModel()
        var global by mutableStateOf(true)
        compose.setContent {
            RvTheme(rvSystemScheme(false), false) {
                if (global) {
                    NodeSearchRoute(vm, onClose = {}, onDetail = {}, onAdd = {}, onAddNode = {}, pinsGlobal = true)
                } else {
                    NodeSearchRoute(vm, onClose = {}, onDetail = {}, onAdd = {}, onAddNode = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("Tokyo 02").onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Retry").assertExists()
        global = false
        compose.waitForIdle()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.runOnIdle { vm.retry() }
        compose.waitForIdle()
        assertEquals(listOf(HonkFixtures.MODE_PATH), writes())
    }

    @Test
    fun `a node's page shows no failed Global pick, so none is made again from it`() {
        honk.on("PUT", HonkFixtures.MODE_PATH, 409, ERROR)
        val vm = viewModel()
        compose.setContent { RvTheme(rvSystemScheme(false), false) { NodeRoute(vm, TOKYO, onBack = {}) } }
        compose.waitForIdle()
        compose.runOnIdle { vm.pickInMode("n-0001938f00000000", SelectionNetwork.Both) {} }
        compose.waitForIdle()
        assertEquals(NodesAction.Select, vm.ui.value.failure?.action)
        compose.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun `a mode that cannot be read is shown with 重試 before any tap`() {
        honk.on("GET", HonkFixtures.MODE_PATH, 503, ERROR)
        val vm = viewModel()
        compose.setContent { RvTheme(rvSystemScheme(false), false) { NodeSearchRoute(vm, onClose = {}, onDetail = {}, onAdd = {}, onAddNode = {}, pinsGlobal = true) } }
        compose.waitForIdle()
        compose.onNodeWithText("Retry").assertExists()
        honk.on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global"))
        compose.onNodeWithText("Retry").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun `a row offers no pick while a Global pick is written`() {
        // Once shut, what it is given never runs: the write stays under way.
        var shut = false
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (!shut) block.run()
            }
        }
        val vm = NodesViewModel(honk, io, CoreNodePlaces, clock = { 0L }).also { it.load() }
        compose.setContent { RvTheme(rvSystemScheme(false), false) { NodeSearchRoute(vm, onClose = {}, onDetail = {}, onAdd = {}, onAddNode = {}, pinsGlobal = true) } }
        compose.waitForIdle()
        shut = true
        compose.onAllNodesWithText("Tokyo 02").onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onAllNodesWithText("Tokyo 02").onLast().assertHasNoClickAction()
    }

    /** A node's name is user text: its title breaks as the platform does, with no word joiner of ours in it. */
    @Test
    fun `a node's page puts no word joiner in the node's name`() {
        honk.on("GET", "/api/v1/nodes", 200, HonkFixtures.body("nodes/rv-sample").replace("\"Tokyo 01\"", "\"香港節點\""))
        honk.on("GET", "/api/v1/nodes/$TOKYO", 404, "{}")
        val vm = viewModel()
        compose.setContent { RvTheme(rvSystemScheme(false), false) { NodeRoute(vm, TOKYO, onBack = {}) } }
        compose.waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(RvPart.TITLE, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals("香港節點", layouts.single().layoutInput.text.text)
    }

    private companion object {
        const val SELECTION = "/api/v1/groups/g-Proxy/selection"
        const val TOKYO = "n-00019bab00000000"
        const val ERROR = """{"error":{"code":"conflict","message":"The request conflicts with the current state."},"request_id":"request-1"}"""
    }
}
