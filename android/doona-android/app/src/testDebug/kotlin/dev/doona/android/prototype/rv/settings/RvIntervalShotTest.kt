package dev.doona.android.prototype.rv.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.feature.settings.RvIntervalScreen
import dev.doona.android.feature.settings.customHours
import dev.doona.android.feature.settings.intervalAmount
import dev.doona.android.prototype.rv.RV_FS115
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Seed
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import dev.doona.android.prototype.rv.seedColorScheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 更新間隔 (`proto-rv-settings-interval-*`), light, dark, fs115 and fs200, at the sample's 12 hours; then that a preset
 * row chooses its hours and 自訂 saves the hours typed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvIntervalShotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test fun light() = compose.rvShot("settings-interval", dark = false) { Page() }

    @Test fun dark() = compose.rvShot("settings-interval", dark = true) { Page() }

    @Test fun fs115() = compose.rvShot("settings-interval", dark = false, fontScale = RV_FS115) { Page() }

    @Test fun fs200() = compose.rvShot("settings-interval", dark = false, fontScale = RV_FS200) { Page() }

    @Test
    fun aPresetChoosesItsHoursAndCustomSavesTheHoursTyped() {
        val picked = mutableListOf<Int>()
        compose.setContent {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { RvIntervalScreen(RvData.UPDATE_HOURS, RvData.UPDATE_INTERVALS, { picked += it }, onBack = {}) }
        }
        compose.onNodeWithText(hours(RvData.UPDATE_HOURS)).assertIsSelected()
        compose.onNodeWithText(hours(1)).performClick()
        compose.onNodeWithText(hours(24)).performClick()
        compose.onNodeWithText(rvText(R.string.rv_sub_interval_off)).performClick()
        compose.onNodeWithText(rvText(R.string.rv_settings_dns_custom)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("72")
        compose.onNodeWithText(rvText(R.string.rv_save)).performClick()
        assertEquals(listOf(1, 24, 0, 72), picked)
        assertEquals(listOf(null, null, 1, 168, null), listOf("0", "169", " 1 ", "168", "1.5").map(::customHours))
        val units = listOf(21600, 1800, 90).map(::intervalAmount)
        assertEquals(listOf(R.plurals.rv_interval_hours to 6, R.plurals.rv_interval_minutes to 30, R.plurals.rv_interval_seconds to 90), units)
    }

    @Test
    fun customSaveIsOffWhileTheRangeErrorShows() {
        val picked = mutableListOf<Int>()
        compose.setContent {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { RvIntervalScreen(RvData.UPDATE_HOURS, RvData.UPDATE_INTERVALS, { picked += it }, onBack = {}) }
        }
        compose.onNodeWithText(rvText(R.string.rv_settings_dns_custom)).performClick()
        for (typed in listOf("0", "169", "abc")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(typed)
            compose.onNodeWithText(rvText(R.string.rv_save)).assertIsNotEnabled()
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("24")
        compose.onNodeWithText(rvText(R.string.rv_save)).assertIsEnabled()
        assertEquals(emptyList<Int>(), picked)
    }

    private fun hours(n: Int) = RuntimeEnvironment.getApplication().resources.getQuantityString(R.plurals.rv_interval_hours, n, n)

    @Test
    fun theRowsAreOneRadioGroup() {
        compose.setContent { RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { Page() } }
        compose.assertOneRadioGroup(RvData.UPDATE_INTERVALS.size)
    }

    @Composable
    private fun Page() = RvIntervalScreen(RvData.UPDATE_HOURS, RvData.UPDATE_INTERVALS, onSelect = {}, onBack = {})
}
