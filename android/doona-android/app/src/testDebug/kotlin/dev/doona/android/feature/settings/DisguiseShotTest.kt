package dev.doona.android.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvConfirmContent
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSheetLayout
import dev.doona.android.feature.model.RvDisguise
import dev.doona.android.prototype.rv.RV_EN
import dev.doona.android.prototype.rv.RV_FS115
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.rvContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 偽裝圖示 (`app-rv-settings-disguise*`) with 計算機 chosen, its question over the page, and that only 更換 changes the icon. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class DisguiseShotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test fun light() = compose.app("settings-disguise", whole = true) { Page() }

    @Test fun dark() = compose.app("settings-disguise", dark = true, whole = true) { Page() }

    @Test fun fs115() = compose.app("settings-disguise", fontScale = RV_FS115, whole = true) { Page() }

    @Test fun fs200() = compose.app("settings-disguise", fontScale = RV_FS200, whole = true) { Page() }

    @Test
    @Config(qualifiers = RV_EN)
    fun english() = compose.app("settings-disguise-en", whole = true) { Page() }

    @Test
    @Config(qualifiers = RV_EN)
    fun englishFs200() = compose.app("settings-disguise-en", fontScale = RV_FS200, whole = true) { Page() }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    fun simplified() = compose.app("settings-disguise-zh-cn", whole = true) { Page() }

    @Test fun confirmLight() = compose.app("settings-disguise-confirm") { Confirm() }

    @Test fun confirmDark() = compose.app("settings-disguise-confirm", dark = true) { Confirm() }

    @Test
    fun anIconIsAskedAboutAndChangesOnlyOnceConfirmed() {
        val store = FakeSettingsStore()
        compose.rvContent(dark = false) { DisguiseRoute(store, onBack = {}) }
        val calculator = compose.onNodeWithContentDescription("計算機")

        calculator.performClick()
        compose.onNodeWithText("將圖示換成「計算機」？").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.waitForIdle()
        assertEquals(RvDisguise.Doona, store.disguise())
        calculator.assertIsNotSelected()

        calculator.performClick()
        compose.onNodeWithText("更換").performClick()
        compose.waitForIdle()
        assertEquals(RvDisguise.Calculator, store.disguise())
        calculator.assertIsSelected()
    }

    @Composable
    private fun Page() = RvDisguiseScreen(RvDisguise.Calculator, onSelect = {}, onBack = {})

    /** The question as [RvDisguiseScreen]'s sheet words it, drawn in the page's own window. */
    @Composable
    private fun Confirm() = Box {
        RvDisguiseScreen(RvDisguise.Doona, onSelect = {}, onBack = {})
        RvSheetLayout({ 1f }, {}, RvSheetHead(stringResource(R.string.rv_disguise_confirm_title, stringResource(R.string.rv_disguise_calculator)))) {
            RvConfirmContent(stringResource(R.string.rv_disguise_confirm_body), stringResource(R.string.rv_disguise_confirm), stringResource(R.string.rv_cancel), {}, {})
        }
    }
}
