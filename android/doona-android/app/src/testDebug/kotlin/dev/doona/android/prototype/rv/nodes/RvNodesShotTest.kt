package dev.doona.android.prototype.rv.nodes

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.feature.nodes.RvNodeDetail
import dev.doona.android.feature.nodes.RvNodesPage
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.data.rvDetailSample
import dev.doona.android.prototype.rv.data.rvTestTimes
import dev.doona.android.prototype.rv.rvShot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Revolut-style 節點 page and a node's page, light and dark, in the scheme of the owner's wallpaper, each in one
 * capture of the whole page: the 節點 page (`proto-rv-nodes-page-light` and `-dark`), and the node's page, sg-03
 * slowing down, with every key stat and the space it keeps clear above its floating actions
 * (`proto-rv-node-detail-light` and `-dark`),
 * and the page with its failed nodes hidden (`proto-rv-nodes-page-hidden-light`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvNodesShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun pageLight() = compose.rvShot("nodes-page", dark = false, before = { assertWhole() }) { Page() }

    @Test
    @Config(qualifiers = WHOLE_PAGE)
    fun pageDark() = compose.rvShot("nodes-page", dark = true, before = { assertWhole() }) { Page() }

    /** 隱藏測試失敗的節點 on: the sample's one timed-out node leaves the rows and is counted at the list's end. */
    @Test
    @Config(qualifiers = WHOLE_HIDING)
    fun pageHidesFailed() = compose.rvShot(
        "nodes-page-hidden",
        dark = false,
        before = {
            onNodeWithText("依延遲").performClick()
            onNodeWithText("隱藏測試失敗的節點").performClick()
            onNodeWithText("顯示已隱藏的 1 個節點").assertExists()
            assertWhole()
        },
    ) { Page() }

    @Test
    @Config(qualifiers = WHOLE_DETAIL)
    fun detailLight() = compose.rvShot("node-detail", dark = false, before = { assertWhole() }) { Detail() }

    @Test
    @Config(qualifiers = WHOLE_DETAIL)
    fun detailDark() = compose.rvShot("node-detail", dark = true, before = { assertWhole() }) { Detail() }

    @Composable
    private fun Page() = RvNodesPage(sampleNodesPage(), onBack = {}, onOpen = {}, onAllNodes = {}, onAddNode = {})

    @Composable
    private fun Detail() {
        val page = sampleNodesPage()
        val node = page.nodes.first { it.id == RV_NODES_DETAIL }
        RvNodeDetail(rvDetailSample(node), current = node.id in page.current, rvTestTimes(10), onBack = {}, onUse = {}, onTest = {})
    }

    private companion object {
        /** A window as tall as the whole 節點 page, so one capture holds every card. */
        const val WHOLE_PAGE = "+h2953dp"

        /** [WHOLE_PAGE] for the page that hides the failed nodes. */
        const val WHOLE_HIDING = "+h3027dp"

        /** A window as tall as the whole node page, so one capture holds every stat above the floating actions. */
        const val WHOLE_DETAIL = "+h1359dp"
    }
}
