package dev.doona.android.feature.subscriptions

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import dev.doona.android.R
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.rvShot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 新增節點's 鏈式節點 tab over a long node list (`app-rv-addnode-chain-long-*`): 新增 and 取消 stay at the sheet's foot
 * with the list scrolling above them, and 新增 is off with the reason over it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class AppRvAddNodeChainShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun longListLight() = shoot(1f)

    @Test
    fun longListFs200() = shoot(RV_FS200)

    @Test
    fun midListLight() = shoot(1f, "addnode-chain-mid", dark = false, middle = true)

    @Test
    fun midListDark() = shoot(1f, "addnode-chain-mid", dark = true, middle = true)

    @Test
    fun noNameLight() = shoot(1f, "addnode-chain-no-name", middle = true, add = true)

    @Test
    fun noNameDark() = shoot(1f, "addnode-chain-no-name", dark = true, middle = true, add = true)

    private fun shoot(fontScale: Float, screen: String = "addnode-chain-long", dark: Boolean = false, middle: Boolean = false, add: Boolean = false) {
        if (fontScale != 1f) RuntimeEnvironment.setFontScale(fontScale)
        val text = { id: Int -> ApplicationProvider.getApplicationContext<android.content.Context>().getString(id) }
        val sheet = RvAddNodeSheet(chain = true)
        compose.rvShot(screen, dark, before = {
            waitForIdle()
            onNodeWithText(text(R.string.rv_add_import)).assertIsDisplayed()
            onNodeWithText(text(R.string.rv_cancel)).assertIsDisplayed()
            onNodeWithText(text(R.string.rv_addnode_chain_needs_name)).assertIsDisplayed()
            if (middle) {
                onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, MIDDLE_PX) }
                waitForIdle()
            }
            if (add) {
                onNodeWithText(text(R.string.rv_addnode_chain_needs_name)).assertIsNotDisplayed()
                onNodeWithText(text(R.string.rv_add_import)).performClick()
                waitForIdle()
                onNodeWithText(text(R.string.rv_addnode_chain_needs_name)).assertIsDisplayed()
            }
        }, fontScale = fontScale, prefix = "app-rv", windows = true) { RvAddNodeSheet(sheet, RvInlineActions(), hopNodes = NODES) }
    }

    private companion object {
        const val MIDDLE_PX = 4400f
        val NODES = List(60) { RvData.nodes[it % RvData.nodes.size].copy(id = "long-$it", name = "${RvData.nodes[it % RvData.nodes.size].name} $it") }
    }
}
