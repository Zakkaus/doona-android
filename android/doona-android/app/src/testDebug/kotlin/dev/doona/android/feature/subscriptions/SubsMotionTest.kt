package dev.doona.android.feature.subscriptions

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextRange
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvCount
import dev.doona.android.prototype.rv.subs.rvSubsStateSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 訂閱's transitions on a clock the test drives (motion lane mo-misc-b): 新增節點's sheet keeps either form while it falls
 * (m-13); the 設定檔內 card keeps its last node while it leaves (m-30); 新增訂閱 is busy while it imports and keeps one
 * download card whatever it has reached (m-32); 立即更新 is busy while it updates (m-33). And 連結, which copies the
 * link where the page has one to copy, and takes no press where it has none.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class SubsMotionTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun theChainSheetKeepsItsFormWhileItFalls() {
        var sheet by mutableStateOf<RvAddNodeSheet?>(RvAddNodeSheet(chain = true, name = CHAIN))
        compose.rvContent(dark = false) { RvAddNodeSheet(sheet, RvInlineActions()) }
        assertEquals(1, compose.rvCount(CHAIN))
        fall { sheet = null }
        assertEquals("the falling sheet still shows the chain's name", 1, compose.rvCount(CHAIN))
        assertEquals("and not the link's form", 0, compose.rvCount(LINK_LABEL))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("until it has gone", 0, compose.rvCount(CHAIN))
    }

    @Test
    fun theLinkSheetKeepsItsTextWhileItFalls() {
        var sheet by mutableStateOf<RvAddNodeSheet?>(RvAddNodeSheet(text = LINK))
        compose.rvContent(dark = false) { RvAddNodeSheet(sheet, RvInlineActions()) }
        assertEquals(1, compose.rvCount(LINK))
        fall { sheet = null }
        assertEquals("the falling sheet still shows the link pasted", 1, compose.rvCount(LINK))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("until it has gone", 0, compose.rvCount(LINK))
    }

    @Test
    fun aChainBeingAddedIsBusyAndHoldsItsTabsAndHops() {
        var taps = 0
        val nodes = RvData.nodes.take(2)
        val sheet = RvAddNodeSheet(chain = true, name = CHAIN, hops = nodes.map { it.id }, adding = true)
        compose.rvContent(dark = false) { RvAddNodeSheet(sheet, RvInlineActions(confirmAdd = { taps++ }, hop = { taps++ }), hopNodes = nodes) }
        compose.onNode(hasText(LINK_ROW)).assertIsNotEnabled()
        compose.onNode(hasText(nodes.first().name)).performClick()
        compose.onNode(hasText(IMPORT) and hasClickAction()).assertIsEnabled().performClick()
        assertEquals("no hop changed and no second add", 0, taps)
        assertEquals("the pinned hint says so", 1, compose.rvCount(IMPORTING))
    }

    @Test
    fun aLinkBeingAddedSaysSoOverItsButtons() {
        compose.rvContent(dark = false) { RvAddNodeSheet(RvAddNodeSheet(text = LINK, adding = true), RvInlineActions()) }
        assertEquals(1, compose.rvCount(IMPORTING))
    }

    @Test
    fun theInlineCardKeepsItsLastNodeWhileItLeaves() {
        val node = RvData.nodes.first()
        var nodes by mutableStateOf(listOf(node))
        compose.rvContent(dark = false) {
            RvSubsPage(rvSubsStateSample(), RvSubsActions(), extra = { RvInlineCard(nodes, RvInlineActions()) }, extraShown = nodes.isNotEmpty())
        }
        assertEquals(1, compose.rvCount(INLINE))
        fall { nodes = emptyList() }
        compose.mainClock.advanceTimeBy(RvMotion.ITEM_OUT_MS / 2L)
        assertEquals("the leaving card still says what it is", 1, compose.rvCount(INLINE))
        assertEquals("and draws its last node", 1, compose.rvCount(node.name))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("until it has gone", 0, compose.rvCount(INLINE))
    }

    @Test
    fun anImportIsBusyAndSendsNoSecond() {
        var imports = 0
        compose.rvContent(dark = false) { RvSubAdd(RvAddState(link = URL, phase = RvAddPhase.Importing(BYTES, null)), {}, {}, { imports++ }, {}, emptyList()) }
        compose.onNode(hasText(IMPORT) and hasClickAction()).assertIsEnabled().performClick()
        assertEquals("no second import", 0, imports)
    }

    @Test
    fun aNewByteCountKeepsTheDownloadCard() {
        var state by mutableStateOf(RvAddState(link = URL, phase = RvAddPhase.Importing(BYTES, null)))
        compose.rvContent(dark = false) { RvSubAdd(state, {}, {}, {}, {}, emptyList()) }
        val card = compose.onAllNodesWithText(IMPORTING)[0].fetchSemanticsNode().id
        compose.runOnIdle { state = state.copy(phase = RvAddPhase.Importing(BYTES * 2, null)) }
        compose.waitForIdle()
        assertEquals("one download card", 1, compose.rvCount(IMPORTING))
        assertEquals("the same card, updated in place", card, compose.onAllNodesWithText(IMPORTING)[0].fetchSemanticsNode().id)
    }

    @Test
    fun customIntervalWaitsForTheChoicesDialogToLeave() {
        compose.rvContent(dark = false) { RvSubAdd(RvAddState(link = URL), {}, {}, {}, {}, emptyList()) }
        compose.onNode(hasText("更新間隔") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.mainClock.autoAdvance = false
        compose.onNode(hasText("自訂") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        assertEquals(0, compose.rvCount("自訂更新間隔"))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        assertEquals(1, compose.rvCount("自訂更新間隔"))
    }

    @Test
    fun cuttingASubscriptionLinkMarksItSensitiveButCopyingItsNameDoesNot() {
        var state by mutableStateOf(RvAddState(link = URL, name = "Example"))
        compose.rvContent(dark = false) { RvSubAdd(state, { state = it }, {}, {}, {}, emptyList()) }
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        val link = compose.onNode(hasText(URL) and hasSetTextAction()).requestFocus()
        link.performTextInputSelection(TextRange(0, URL.length), relativeToOriginalText = true)
        link.performKeyInput { pressKey(Key.Cut) }
        compose.runOnIdle {
            assertEquals(URL, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            assertTrue(clipboard.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
            assertEquals("", state.link)
        }

        val name = compose.onNode(hasText("Example") and hasSetTextAction()).requestFocus()
        name.performTextInputSelection(TextRange(0, "Example".length), relativeToOriginalText = true)
        name.performSemanticsAction(SemanticsActions.CopyText)
        compose.runOnIdle {
            assertEquals("Example", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            assertFalse(clipboard.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
        }
    }

    @Test
    fun copyingANodeLinkMarksItSensitive() {
        compose.rvContent(dark = false) { RvAddNodeSheet(RvAddNodeSheet(text = LINK), RvInlineActions()) }
        val field = compose.onNode(hasSetTextAction()).requestFocus()
        field.performTextInputSelection(TextRange(0, LINK.length), relativeToOriginalText = true)
        field.performSemanticsAction(SemanticsActions.CopyText)
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        compose.runOnIdle {
            assertEquals(LINK, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            assertTrue(clipboard.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
        }
    }

    @Test
    fun updatingNowIsBusyAndSendsNoSecond() {
        var updates = 0
        compose.rvContent(dark = false) { RvSubDetail(RvData.subscriptions.first(), RvSubDetailState(), {}, {}, { updates++ }, updating = true) }
        compose.onNode(hasText(UPDATE_NOW) and hasClickAction()).assertIsEnabled().performClick()
        assertEquals("no second update", 0, updates)
    }

    @Test
    fun theLinkRowCopiesOnlyWhereThereIsALink() {
        var copies = 0
        var copy: (() -> Unit)? by mutableStateOf(null)
        compose.rvContent(dark = false) { RvSubDetail(RvData.subscriptions.first(), RvSubDetailState(), {}, {}, {}, onCopyLink = copy) }
        compose.onNode(hasText(LINK_ROW)).assert(hasClickAction().not())
        copy = { copies++ }
        // The row stands under the floating 立即更新 at this height, so the click goes to it as an action, not a touch.
        compose.onNode(hasText(LINK_ROW) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, copies)
    }

    /** Runs [write] on a paused clock and lets two frames go: the sheet or card has started to leave. */
    private fun fall(write: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            write()
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
    }

    private companion object {
        const val CHAIN = "跳板鏈"
        const val LINK = "vless://example@203.0.113.9:443#hop"
        const val LINK_LABEL = "節點連結"
        const val INLINE = "設定檔內"
        const val URL = "https://sub.example.com/a"
        const val BYTES = 2_048L
        const val IMPORT = "新增"
        const val IMPORTING = "正在新增…"
        const val UPDATE_NOW = "立即更新"
        const val LINK_ROW = "連結"
    }
}
