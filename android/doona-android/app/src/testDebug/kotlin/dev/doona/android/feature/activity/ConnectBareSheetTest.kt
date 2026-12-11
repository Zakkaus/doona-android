package dev.doona.android.feature.activity

import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.R
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.prototype.rv.RV_EN
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 活動's 連線 with no node (owner): under 規則 or 全域 it asks first, 新增節點 leads to the add-node sheet, 仍要連線 connects, and
 * closing the sheet does neither; under 直連, or with a node, or before the catalogue is read, it connects at once.
 * Goldens `app-rv-activity-connect-bare-*`: light, dark, fs200 and English.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class ConnectBareSheetTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    private var connected = 0
    private var added = 0

    @Test fun ruleWithNoNodeAsksFirst() = asks(RvRouteMode.Rule)

    @Test fun globalWithNoNodeAsksFirst() = asks(RvRouteMode.Global)

    @Test
    fun directConnectsAtOnce() = connectsAtOnce(RvActivityState(mode = RvRouteMode.Direct, noNodes = true))

    @Test
    fun aNodeConnectsAtOnce() = connectsAtOnce(RvActivityState(mode = RvRouteMode.Rule, noNodes = false))

    @Test
    fun anUnreadCatalogueConnectsAtOnce() = connectsAtOnce(RvActivityState(mode = RvRouteMode.Global))

    @Test
    fun addNodeLeadsToTheAddNodeSheetAndConnectsNothing() {
        show(RvRouteMode.Rule)
        press(R.string.rv_connect)
        press(R.string.rv_addnode)
        compose.waitForIdle()
        assertEquals("add node", 1, added)
        assertEquals("connect", 0, connected)
        compose.onNodeWithText(rvText(R.string.rv_connect_bare_title)).assertDoesNotExist()
    }

    @Test
    fun connectAnywayConnectsAndAddsNothing() {
        show(RvRouteMode.Rule)
        press(R.string.rv_connect)
        press(R.string.rv_connect_anyway)
        compose.waitForIdle()
        assertEquals("add node", 0, added)
        assertEquals("connect", 1, connected)
        compose.onNodeWithText(rvText(R.string.rv_connect_bare_title)).assertDoesNotExist()
    }

    @Test
    fun backOnlyClosesTheSheet() {
        show(RvRouteMode.Global)
        press(R.string.rv_connect)
        // Back as the system sends it, to the sheet's own window.
        val sheet = (compose.onNodeWithText(rvText(R.string.rv_connect_bare_title)).fetchSemanticsNode().root as View).rootView
        compose.runOnIdle {
            sheet.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            sheet.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        compose.waitForIdle()
        assertEquals("add node", 0, added)
        assertEquals("connect", 0, connected)
        compose.onNodeWithText(rvText(R.string.rv_connect_bare_title)).assertDoesNotExist()
    }

    @Test fun light() = shot(dark = false)

    @Test fun dark() = shot(dark = true)

    @Test fun fs200() = shot(dark = false, fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun english() = shot(dark = false, english = true)

    private fun asks(mode: RvRouteMode) {
        show(mode)
        press(R.string.rv_connect)
        compose.onNodeWithText(rvText(R.string.rv_connect_bare_title)).assertExists()
        compose.onNodeWithText(rvText(R.string.rv_connect_bare_body)).assertExists()
        assertEquals("connect", 0, connected)
    }

    private fun connectsAtOnce(state: RvActivityState) {
        compose.rvContent(dark = false) { Hero(state) }
        press(R.string.rv_connect)
        compose.waitForIdle()
        assertEquals("connect", 1, connected)
        compose.onNodeWithText(rvText(R.string.rv_connect_bare_title)).assertDoesNotExist()
    }

    private fun show(mode: RvRouteMode) = compose.rvContent(dark = false) { Hero(RvActivityState(mode = mode, noNodes = true)) }

    private fun press(label: Int) {
        compose.onAllNodes(hasText(rvText(label)) and hasClickAction()).onFirst().performClick()
    }

    private fun shot(dark: Boolean, fontScale: Float = 1f, english: Boolean = false) {
        // The sheet is a window of its own, which only the system's font scale reaches.
        if (fontScale != 1f) RuntimeEnvironment.setFontScale(fontScale)
        compose.rvShot("activity-connect-bare", dark, fontScale = fontScale, english = english, prefix = "app-rv", windows = true, before = {
            press(R.string.rv_connect)
        }) { Hero(RvActivityState(mode = RvRouteMode.Rule, noNodes = true)) }
    }

    @Composable
    private fun Hero(state: RvActivityState) {
        Box(Modifier.fillMaxSize()) {
            HeroActions(state, onAction = {}, onConnect = { connected++ }, routes = rvTestRoutes(), pickMode = null)
        }
    }

    private fun rvTestRoutes() = RvActivityRoutes(
        traffic = {}, stats = {}, search = {}, nodes = {}, node = {}, tab = {}, mode = null, rule = {}, rules = {}, test = {},
        subscriptions = {}, subscription = {}, perApp = {}, trace = {}, diagnostics = {}, report = {}, addSubscription = {},
        pasteLinks = {}, addNode = { added++ },
    )
}
