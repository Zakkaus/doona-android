package dev.doona.android.feature.config

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.doona.android.designsystem.rv.RvDiffAt
import dev.doona.android.designsystem.rv.RvReveal
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.prototype.rv.RV_FS115
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Seed
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.seedColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The source editor and the diff before 套用 (PV-f item 3), samples only: `rules/cn.dae` checked clean
 * (`proto-rv-config-source-*`) and with an undeclared group after the multibyte `影音` on line 7
 * (`proto-rv-config-source-error-*`); the check's diff (`proto-rv-config-diff-*`) and the same once revision 10 became
 * the head (`proto-rv-config-diff-stale-*`). Light and dark hold the whole page; fs115 and fs200 the first screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvConfigSourceShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    @Config(qualifiers = WHOLE_SOURCE)
    fun sourceLight() = compose.rvShot("config-source", dark = false, before = { assertWhole() }) { Source(RvConfigSourceData.source) }

    @Test
    @Config(qualifiers = WHOLE_SOURCE)
    fun sourceDark() = compose.rvShot("config-source", dark = true, before = { assertWhole() }) { Source(RvConfigSourceData.source) }

    @Test
    fun sourceFs115() = compose.rvShot("config-source", dark = false, fontScale = RV_FS115) { Source(RvConfigSourceData.source) }

    @Test
    fun sourceFs200() = compose.rvShot("config-source", dark = false, fontScale = RV_FS200) { Source(RvConfigSourceData.source) }

    @Test
    @Config(qualifiers = WHOLE_ERROR)
    fun errorLight() = compose.rvShot("config-source-error", dark = false, before = { assertWhole() }) { Source(RvConfigSourceData.error) }

    @Test
    @Config(qualifiers = WHOLE_ERROR)
    fun errorDark() = compose.rvShot("config-source-error", dark = true, before = { assertWhole() }) { Source(RvConfigSourceData.error) }

    @Test
    fun errorFs115() = compose.rvShot("config-source-error", dark = false, fontScale = RV_FS115) { Source(RvConfigSourceData.error) }

    @Test
    fun errorFs200() = compose.rvShot("config-source-error", dark = false, fontScale = RV_FS200) { Source(RvConfigSourceData.error) }

    @Test fun typedErrorLight() = compose.rvShot("config-source-typed-error", dark = false) { TypedError() }

    @Test fun typedErrorDark() = compose.rvShot("config-source-typed-error", dark = true) { TypedError() }

    @Test fun typedErrorFs200() = compose.rvShot("config-source-typed-error", dark = false, fontScale = RV_FS200) { TypedError() }

    @Test
    fun anErrorTypedSaysItsLineOverReview() {
        var edited by mutableStateOf(false)
        compose.setContent { Themed { TypedError(edited) } }
        compose.onNodeWithText("第 7 行：這段設定無效").assertDoesNotExist()
        edited = true
        compose.onNodeWithText("第 7 行：這段設定無效").assertIsDisplayed()
        compose.onNodeWithText(REVIEW).assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = WHOLE_ERROR)
    fun anErrorAtTheCursorIsSaidOnce() {
        var onError by mutableStateOf(false)
        compose.setContent { Themed { TypedError(onError = onError) } }
        compose.onAllNodesWithText("第 7 行：這段設定無效").assertCountEquals(1)
        onError = true
        compose.onAllNodesWithText("第 7 行：這段設定無效").assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = WHOLE_DIFF)
    fun diffLight() = compose.rvShot("config-diff", dark = false, before = { assertWhole() }) { Diff(RvConfigSourceData.diff) }

    @Test
    @Config(qualifiers = WHOLE_DIFF)
    fun diffDark() = compose.rvShot("config-diff", dark = true, before = { assertWhole() }) { Diff(RvConfigSourceData.diff) }

    @Test
    fun diffFs115() = compose.rvShot("config-diff", dark = false, fontScale = RV_FS115) { Diff(RvConfigSourceData.diff) }

    @Test
    fun diffFs200() = compose.rvShot("config-diff", dark = false, fontScale = RV_FS200) { Diff(RvConfigSourceData.diff) }

    @Test
    @Config(qualifiers = WHOLE_STALE)
    fun staleLight() = compose.rvShot("config-diff-stale", dark = false, before = { assertWhole() }) { Diff(RvConfigSourceData.stale) }

    @Test
    @Config(qualifiers = WHOLE_STALE)
    fun staleDark() = compose.rvShot("config-diff-stale", dark = true, before = { assertWhole() }) { Diff(RvConfigSourceData.stale) }

    @Test
    fun staleFs115() = compose.rvShot("config-diff-stale", dark = false, fontScale = RV_FS115) { Diff(RvConfigSourceData.stale) }

    @Test
    fun staleFs200() = compose.rvShot("config-diff-stale", dark = false, fontScale = RV_FS200) { Diff(RvConfigSourceData.stale) }

    @Test
    fun aLinkedLineInALongFileIsVisibleAboveReview() {
        val text = "alpha\n".repeat(100)
        val value = TextFieldValue(text, TextRange(6 * 74))
        compose.setContent { Themed { RvConfigSourcePage(RvSourceDraft("test.dae", text, 1), value, {}, {}) } }
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = field.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val layout = layouts.single()
        val y = field.positionInRoot.y
        val button = compose.onNodeWithText(REVIEW).fetchSemanticsNode().boundsInRoot
        assertTrue("linked line is above the floating action", y + layout.getLineBottom(74) <= button.top)
        assertTrue("linked line is on screen", y + layout.getLineTop(74) >= 0f)
        val page = compose.onRoot().fetchSemanticsNode().size.height
        assertTrue("linked line is in the upper third", y + layout.getLineTop(74) <= page / 3f + 1f)
    }

    /**
     * 搜尋檔案's jump to an empty first line selects offset zero, which is otherwise no selection, and which may reach the
     * page after the request does.
     */
    @Test
    fun aJumpToAnEmptyFirstLineScrollsThere() {
        val text = "\n" + "alpha\n".repeat(100)
        var value by mutableStateOf(TextFieldValue(text, TextRange(6 * 74)))
        var request by mutableStateOf<RvReveal?>(null)
        compose.setContent { Themed { RvConfigSourcePage(RvSourceDraft("test.dae", text, 1), value, { value = it }, {}, {}, searchRequest = request) } }
        compose.waitForIdle()
        request = RvReveal(1, TextRange.Zero)
        compose.waitForIdle()
        value = value.copy(selection = TextRange.Zero)
        compose.waitForIdle()
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = field.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val y = field.positionInRoot.y
        assertTrue("the first line is on screen", y >= 0f)
        assertTrue("and above the floating action", y + layouts.single().getLineBottom(0) <= compose.onNodeWithText(REVIEW).fetchSemanticsNode().boundsInRoot.top)
    }

    @Test
    fun reviewWaitsWhileADiagnosticStands() {
        compose.setContent { Themed { Source(RvConfigSourceData.error) } }
        compose.onNodeWithText(REVIEW).assertIsNotEnabled()
    }

    @Test
    fun aCleanDraftCanBeReviewed() {
        compose.setContent { Themed { Source(RvConfigSourceData.source) } }
        compose.onNodeWithText(REVIEW).assertIsEnabled()
    }

    @Test
    fun anEditDropsTheDiagnosticOfTheCheckedTextAndLetsTheDraftBeReviewed() {
        val draft = RvConfigSourceData.error
        var value by mutableStateOf(TextFieldValue(draft.text))
        compose.setContent { Themed { RvConfigSourcePage(draft, value, { value = it }, onBack = {}) } }
        // The mark's message shows only on a tap; the field carries it as its error from the start.
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)).assertExists()
        value = TextFieldValue("\n" + draft.text)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)).assertDoesNotExist()
        compose.onNodeWithText(REVIEW).assertIsEnabled()
    }

    @Test
    fun fixingTheGroupLetsTheDraftBeReviewed() {
        val draft = RvConfigSourceData.error
        var value by mutableStateOf(TextFieldValue(draft.text))
        compose.setContent { Themed { RvConfigSourcePage(draft, value, { value = it }, onBack = {}) } }
        compose.onNodeWithText(REVIEW).assertIsNotEnabled()
        value = TextFieldValue(draft.text.replace("-> stream", "-> media"))
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)).assertDoesNotExist()
        compose.onNodeWithText(REVIEW).assertIsEnabled()
    }

    @Test
    fun copyingTheWholeFileCarriesItsLineFeedsAndMarksItSensitive() {
        val draft = RvConfigSourceData.source
        val all = TextFieldValue(draft.text, TextRange(0, draft.text.length))
        compose.setContent { Themed { RvConfigSourcePage(draft, all, {}, onBack = {}) } }
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.CopyText)
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        assertEquals(draft.text, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(clipboard.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
    }

    @Test
    fun keysTypedBeforeTheCallerEchoesTheFirstAreKept() {
        val draft = RvConfigSourceData.source
        // The caller shows a value a composition late, as a ViewModel's collected state does.
        var shown by mutableStateOf(TextFieldValue(draft.text))
        val handed = mutableListOf<TextFieldValue>()
        compose.setContent { Themed { RvConfigSourcePage(draft, shown, { handed += it }, onBack = {}) } }
        val field = compose.onNode(hasSetTextAction())
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performTextInput("a")
        field.performTextInput("b")
        shown = handed.first { it.text.startsWith("a") }
        field.performTextInput("c")
        assertTrue("the keys typed meanwhile stay", handed.last().text.startsWith("abc"))
    }

    @Test
    fun aStaleDraftCannotBeApplied() {
        compose.setContent { Themed { Diff(RvConfigSourceData.stale) } }
        compose.onNodeWithText(APPLY).assertIsNotEnabled()
    }

    @Test
    fun aDiffLineOpensItsFileThere() {
        var opened: Pair<String, RvDiffAt>? = null
        compose.setContent { Themed { RvConfigDiffPage(RvConfigSourceData.diff, onBack = {}, onOpen = { file, at -> opened = file to at }) } }
        compose.onNodeWithContentDescription("新增，第 13 行：  domain(suffix: wiki.corp.example) -> direct").performScrollTo().performClick()
        assertEquals(RvConfigSourceData.CN to RvDiffAt(13, base = false), opened)
    }

    /** Line 7 was removed from the base and added to the draft: each opens its own side. */
    @Test
    fun aRemovedLineOpensTheBaseAndItsReplacementTheDraft() {
        var opened: Pair<String, RvDiffAt>? = null
        compose.setContent { Themed { RvConfigDiffPage(RvConfigSourceData.diff, onBack = {}, onOpen = { file, at -> opened = file to at }) } }
        compose.onNodeWithContentDescription("移除，第 7 行：  domain(keyword: 影音) -> proxy").performScrollTo().performClick()
        assertEquals(RvConfigSourceData.CN to RvDiffAt(7, base = true), opened)
        compose.onNodeWithContentDescription("新增，第 7 行：  domain(keyword: 影音) -> media").performScrollTo().performClick()
        assertEquals(RvConfigSourceData.CN to RvDiffAt(7, base = false), opened)
    }

    @Composable
    private fun Themed(content: @Composable () -> Unit) = RvTheme(seedColorScheme(Seed.Cyan.argb, false), false, content)

    /** A syntax error on line 7, as 檢視變更 found it in what was typed. */
    @Composable
    private fun TypedError(edited: Boolean = true, onError: Boolean = false) {
        val text = RvConfigSourceData.clean.replace("影音) ->", "影音) =>")
        val at = text.substringBefore("=>").encodeToByteArray().size
        val draft = RvSourceDraft(RvConfigSourceData.CN, text, RvConfigData.REV.toLong(), RvConfigDiagnostic(at, at + 2, null))
        RvConfigSourcePage(draft, TextFieldValue(text, TextRange(if (onError) text.indexOf("=>") else 0)), {}, onBack = {}, edited = edited)
    }

    /** The page over [draft] as checked, its text held here as the app's editor state holds it. */
    @Composable
    private fun Source(draft: RvSourceDraft) {
        var value by remember(draft) { mutableStateOf(TextFieldValue(draft.text)) }
        RvConfigSourcePage(draft, value, { value = it }, onBack = {})
    }

    @Composable
    private fun Diff(diff: RvConfigDiff) = RvConfigDiffPage(diff, onBack = {})

    private companion object {
        const val WHOLE_SOURCE = "+h1139dp"
        const val WHOLE_ERROR = "+h1139dp"
        const val WHOLE_DIFF = "+h915dp"
        const val WHOLE_STALE = "+h1034dp"
        const val REVIEW = "檢視變更"
        const val APPLY = "套用"
    }
}
