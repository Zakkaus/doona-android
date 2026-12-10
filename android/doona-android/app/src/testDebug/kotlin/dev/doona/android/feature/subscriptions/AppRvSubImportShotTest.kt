package dev.doona.android.feature.subscriptions

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.prototype.rv.RV_EN
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvShot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class AppRvSubImportShotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test fun presetsLight() = presets()

    @Test fun presetsDark() = presets(dark = true)

    @Test fun presetsFs200() = presets(fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun presetsEn() = presets(english = true)

    @Test fun forbiddenLight() = refusal()

    @Test fun forbiddenDark() = refusal(dark = true)

    @Test fun forbiddenFs200() = refusal(fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun forbiddenEn() = refusal(english = true)

    @Test fun notSubscriptionLight() = contentError()

    @Test fun notSubscriptionDark() = contentError(dark = true)

    @Test fun notSubscriptionFs200() = contentError(fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun notSubscriptionEn() = contentError(english = true)

    @Test
    fun theUserAgentHeadingKeepsItsFieldGapAndPresetTouchTarget() {
        compose.rvContent(dark = false) { RvAddUserAgentField("", enabled = true, onChange = {}) }
        val resources = RuntimeEnvironment.getApplication().resources
        val label = compose.onNodeWithText(resources.getString(R.string.rv_add_user_agent)).getUnclippedBoundsInRoot()
        val field = compose.onNode(hasSetTextAction() and hasContentDescription(resources.getString(R.string.rv_sub_user_agent))).getUnclippedBoundsInRoot()
        val presets = compose.onNodeWithText(resources.getString(R.string.rv_add_agent_presets)).getUnclippedBoundsInRoot()
        assertTrue("the field leaves the standard gap below the label", field.top - label.bottom >= RvSpace.noteGap)
        assertTrue("the preset action keeps its touch height", presets.bottom - presets.top >= RvSize.touch)
    }

    private fun presets(dark: Boolean = false, fontScale: Float = 1f, english: Boolean = false) = compose.rvShot(
        "sub-add-agent-presets",
        dark,
        fontScale = fontScale,
        english = english,
        windows = true,
        prefix = "app-rv",
        before = {
            val resources = RuntimeEnvironment.getApplication().resources
            onNodeWithText(resources.getString(R.string.rv_add_agent_presets)).performScrollTo().performClick()
            for (agent in listOf("clash.meta", "ClashMetaForAndroid", "mihomo", "v2rayN", "sing-box")) {
                onNodeWithText(agent).assertIsDisplayed()
            }
            onNodeWithText(resources.getString(R.string.rv_add_agent_custom)).assertIsDisplayed()
        },
    ) { RvSubAdd(RvAddState(link = LINK), {}, {}, {}, {}, emptyList()) }

    private fun refusal(dark: Boolean = false, fontScale: Float = 1f, english: Boolean = false) = failure(
        "sub-add-http-403",
        RvAddFailure.Refused(403),
        R.string.rv_add_http_refused,
        dark,
        fontScale,
        english,
    )

    private fun contentError(dark: Boolean = false, fontScale: Float = 1f, english: Boolean = false) = failure(
        "sub-add-content-error",
        RvAddFailure.NotSubscription,
        R.string.rv_add_not_subscription_reason,
        dark,
        fontScale,
        english,
    )

    private fun failure(name: String, failure: RvAddFailure, reason: Int, dark: Boolean, fontScale: Float, english: Boolean) = compose.rvShot(
        name,
        dark,
        fontScale = fontScale,
        english = english,
        prefix = "app-rv",
        before = {
            val resources = RuntimeEnvironment.getApplication().resources
            val line = onNodeWithText(resources.getString(reason, 403), useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            val _ = line.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse(layout.hasVisualOverflow || layout.isLineEllipsized(layout.lineCount - 1))
            onNodeWithText(resources.getString(R.string.rv_add_retry_agent, "clash.meta")).assertIsDisplayed()
        },
    ) {
        val state = RvAddState(link = LINK, phase = RvAddPhase.Failed(failure, "s1"))
        RvSubAdd(state, {}, {}, {}, {}, emptyList(), onRetryWithClashMeta = {})
    }

    private companion object {
        const val LINK = "https://subscriptions.example/list"
    }
}
