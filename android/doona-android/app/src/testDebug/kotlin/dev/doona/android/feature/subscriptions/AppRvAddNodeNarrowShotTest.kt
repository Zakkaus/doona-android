package dev.doona.android.feature.subscriptions

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.doona.android.R
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 新增節點's 連結 tab on a 320 dp wide phone with a camera (`app-rv-addnode-narrow-en`): 掃描, 貼上 and 匯入 do not fit on
 * one line in English, so 匯入 stands under them, its target clear of theirs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppRvAddNodeNarrowShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    @Config(qualifiers = "en-w320dp-h915dp-notnight-xhdpi")
    fun narrowEn() = compose.rvShot("addnode-narrow", dark = false, before = {
        waitForIdle()
        val paste = onNodeWithText(rvText(R.string.rv_addnode_paste)).fetchSemanticsNode().boundsInRoot
        val import = onNodeWithText(rvText(R.string.rv_addnode_import)).fetchSemanticsNode().boundsInRoot
        assertTrue("$paste $import", import.top >= paste.bottom)
    }, prefix = "app-rv", english = true, windows = true) { RvAddNodeSheet(RvAddNodeSheet(clipboard = true), RvInlineActions(), onScan = {}) }
}
