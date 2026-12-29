package dev.doona.android.prototype.rv.nodes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.nodes.LocalRvHideFailed
import dev.doona.android.honk.ProbeStability
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.policy.RvPolicyData
import dev.doona.android.prototype.rv.policy.RvPolicyPreview
import dev.doona.android.prototype.rv.policy.RvPolicyPreviewRoutes
import dev.doona.android.prototype.rv.policy.RvPolicyPreviewState
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvScrollBy
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import dev.doona.android.prototype.rv.settings.rvSampleSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The main node's picker in each order, light and dark, in the phone's window: 延遲 (`proto-rv-policy-picker-*`), 穩定
 * (`-stability-*`, each row's second trailing line how many tests answered), 名稱 (`-name-*`), and 地區
 * (`-region-*`, a card per country across both subscriptions; `-region-scrolled-*` shows 香港's card, whose nodes come
 * from both, and 日本's under it). `-edges-latency-*` and `-edges-name-*` show one card of six nodes under 延遲 and 名稱:
 * New York 05, whose last test timed out, and Amsterdam 01, never tested, sort last under both keys though their names
 * would lead or fall in the middle; the current node's long name ends in an ellipsis before its latency.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvNodeListShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun latencyLight() = compose.rvShot("policy-picker", dark = false) { Picker(RvNodeSort.Latency) }

    @Test
    fun latencyDark() = compose.rvShot("policy-picker", dark = true) { Picker(RvNodeSort.Latency) }

    @Test
    fun stabilityLight() = compose.rvShot("policy-picker-stability", dark = false) { Picker(RvNodeSort.Stability) }

    @Test
    fun stabilityDark() = compose.rvShot("policy-picker-stability", dark = true) { Picker(RvNodeSort.Stability) }

    @Test
    fun nameLight() = compose.rvShot("policy-picker-name", dark = false) { Picker(RvNodeSort.Name) }

    @Test
    fun nameDark() = compose.rvShot("policy-picker-name", dark = true) { Picker(RvNodeSort.Name) }

    @Test
    fun regionLight() = compose.rvShot("policy-picker-region", dark = false) { Picker(RvNodeSort.Region) }

    @Test
    fun regionDark() = compose.rvShot("policy-picker-region", dark = true) { Picker(RvNodeSort.Region) }

    @Test
    fun regionScrolledLight() = compose.rvShot("policy-picker-region-scrolled", dark = false, before = { rvScrollBy(REGION_SCROLL) }) {
        Picker(RvNodeSort.Region)
    }

    @Test
    fun regionScrolledDark() = compose.rvShot("policy-picker-region-scrolled", dark = true, before = { rvScrollBy(REGION_SCROLL) }) {
        Picker(RvNodeSort.Region)
    }

    @Test
    fun edgesLatencyLight() = compose.rvShot("policy-picker-edges-latency", dark = false) { Edges(RvNodeSort.Latency) }

    @Test
    fun edgesLatencyDark() = compose.rvShot("policy-picker-edges-latency", dark = true) { Edges(RvNodeSort.Latency) }

    @Test
    fun edgesNameLight() = compose.rvShot("policy-picker-edges-name", dark = false) { Edges(RvNodeSort.Name) }

    @Test
    fun edgesNameDark() = compose.rvShot("policy-picker-edges-name", dark = true) { Edges(RvNodeSort.Name) }

    /** The 訂閱 and 排序 chips (ruling q-p3c-mainchips) sit one stack gap under the page's search: two controls stacked in the head. */
    @Test
    fun theOrderSitsAStackGapUnderTheSearch() {
        compose.rvContent(dark = false) { Picker(RvNodeSort.Latency) }
        val search = compose.onNodeWithText(rvText(R.string.rv_search_nodes)).fetchSemanticsNode()
        val chip = compose.onNodeWithText(rvText(R.string.rv_nodes_all_subscriptions)).fetchSemanticsNode()
        val gap = (chip.boundsInRoot.top - search.boundsInRoot.bottom) / search.layoutInfo.density.density
        assertEquals("search → 訂閱 and 排序 chips, dp", RvSpace.controlToControl.value, gap, DP)
    }

    /** The pill opens the search page over the picker; a node picked there becomes the main node and the page closes. */
    @Test
    fun theSearchPillOpensTheSearchAndItsPickIsTheMainNode() {
        val state = RvPolicyPreviewState()
        var route by mutableStateOf(RvPolicyPreviewRoutes.PICKER)
        var popped = 0
        compose.rvContent(dark = false) { RvPolicyPreview(route, state, rvSampleSettings(), { route = it }, { popped++ }, {}) }
        compose.onNodeWithText(rvText(R.string.rv_search_nodes)).performClick()
        compose.waitForIdle()
        assertEquals(RvPolicyPreviewRoutes.PICKER_SEARCH, route)

        val other = RvData.nodes.first { it.id != RvData.CURRENT_ID }
        compose.onAllNodesWithText(other.name).onFirst().performClick()
        compose.waitForIdle()
        assertEquals(other.id, state.choices[RvPolicyData.main.id]?.tcpId)
        assertEquals(other.id, state.choices[RvPolicyData.main.id]?.udpId)
        assertEquals(1, popped)
    }

    /** 穩定's row counts honk's rounds, not the one test the app keeps of the node. */
    @Test
    fun theStabilityRowReadsHonksRounds() {
        val node = RvData.nodes.first().copy(history = listOf(90), stability = ProbeStability(attempts = 10, successes = 7, jitterMs = 4.0))
        val other = RvData.nodes.last().copy(stability = ProbeStability(attempts = 10, successes = 9, jitterMs = 2.0))
        compose.rvContent(dark = false) { RvNodePickerPageSample(listOf(node, other), RvData.subscriptions, RvData.CURRENT_ID, RvNodeSort.Stability, onSort = {}, onPick = {}, onBack = {}, onTest = {}, onSearch = {}) }
        compose.onNodeWithText("穩定 7/10").assertExists()
    }

    /** 節點's 隱藏測試失敗的節點 holds here too: New York 05, the one node whose last test failed, is counted instead of listed. */
    @Test
    fun aFailedNodeIsHiddenAndCountedAsOnTheNodesPage() {
        val failed = RvData.nodes.single { it.timedOut }
        compose.rvContent(dark = false) {
            CompositionLocalProvider(LocalRvHideFailed provides remember { mutableStateOf(true) }) { Picker(RvNodeSort.Latency) }
        }
        compose.onNodeWithText(failed.name).assertDoesNotExist()
        compose.onNodeWithText("顯示已隱藏的 1 個節點").assertExists()
    }

    /** With no two nodes tested twice, 依穩定性 cannot be picked, and the menu says what it needs. */
    @Test
    fun theOrderMenuSaysWhyStabilityIsOff() {
        val nodes = RvData.nodes.map { it.copy(stability = null) }
        compose.rvContent(dark = false) { RvNodePickerPageSample(nodes, RvData.subscriptions, RvData.CURRENT_ID, RvNodeSort.Latency, onSort = {}, onPick = {}, onBack = {}, onTest = {}, onSearch = {}) }
        compose.onNodeWithText(rvText(R.string.rv_nodes_by_latency)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(rvText(R.string.rv_nodes_stability_needs), useUnmergedTree = true).assertExists()
    }

    /** Hidden nodes are none 穩定 can compare: with one node left in the list the order falls back to 依延遲. */
    @Test
    fun hiddenNodesDoNotCountForStability() {
        val tested = ProbeStability(attempts = 10, successes = 7, jitterMs = 4.0)
        val failed = RvData.nodes.single { it.timedOut }.copy(stability = tested)
        val nodes = listOf(RvData.nodes.first { !it.timedOut }.copy(stability = tested), failed)
        compose.rvContent(dark = false) {
            CompositionLocalProvider(LocalRvHideFailed provides remember { mutableStateOf(true) }) {
                RvNodePickerPageSample(nodes, RvData.subscriptions, RvData.CURRENT_ID, RvNodeSort.Stability, onSort = {}, onPick = {}, onBack = {}, onTest = {}, onSearch = {})
            }
        }
        compose.onNodeWithText(rvText(R.string.rv_nodes_by_latency)).assertExists()
    }

    /** One subscription of six sample nodes: four answered, one timed out, one never tested, and a long name. */
    @Composable
    private fun Edges(sort: RvNodeSort) {
        val sub = RvData.subscriptions.first()
        val nodes = EDGE_NODES.map { id ->
            val node = RvData.nodes.first { it.id == id }
            when (id) {
                UNTESTED -> node.untested()
                RvData.CURRENT_ID -> node.copy(name = LONG_NAME)
                else -> node
            }.copy(subscription = sub.name, subscriptionId = sub.id)
        }
        RvNodePickerPageSample(nodes, listOf(sub), RvData.CURRENT_ID, sort, onSort = {}, onPick = {}, onBack = {}, onTest = {}, onSearch = {})
    }

    @Composable
    private fun Picker(sort: RvNodeSort) = RvNodePickerPageSample(RvData.nodes, RvData.subscriptions, RvData.CURRENT_ID, sort, onSort = {}, onPick = {}, onBack = {}, onTest = {}, onSearch = {})

    private companion object {
        /** Scrolled this far, 臺灣's card ends under the bar and 香港's follows in full. */
        const val REGION_SCROLL = 600f

        /** New York 05's last test timed out in the sample; Amsterdam 01 is made untested; hk-02 is the current node. */
        val EDGE_NODES = listOf("us-05", "nl-01", "tw-04", RvData.CURRENT_ID, "hk-01", "jp-01")
        const val UNTESTED = "nl-01"
        const val LONG_NAME = "Hong Kong 02 IPLC Premium Dedicated Business Line"
        const val DP = 0.5f
    }
}
