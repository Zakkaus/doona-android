package dev.doona.android.feature.nodes

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.doona.android.R
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.data.rvTestTimes
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A node that cannot be used says why over 使用此節點, in the page's action hint. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class NodeDetailReasonTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theReasonStandsOverTheOffButton() {
        val reason = rvText(R.string.rv_main_node_outside)
        compose.rvContent(dark = false) {
            RvNodeDetail(RvData.nodes.first(), current = false, rvTestTimes(), onBack = {}, onUse = {}, onTest = {}, canUse = false, reason = reason)
        }
        compose.mainClock.advanceTimeBy(1_000)
        val use = compose.onNodeWithText(rvText(R.string.rv_nodes_use))
        use.assertIsNotEnabled()
        val rise = use.getBoundsInRoot().top - compose.onNodeWithText(reason).getBoundsInRoot().top
        assertTrue("the reason is the line right over the button, not a footnote under the cards: $rise", rise in 0.dp..80.dp)
    }
}
