package dev.doona.android.prototype.rv.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.feature.background.BackgroundRoutes
import dev.doona.android.feature.background.BackgroundState
import dev.doona.android.feature.background.Oem
import dev.doona.android.feature.background.RvBackgroundScreen
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Seed
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import dev.doona.android.prototype.rv.seedColorScheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 背景執行 as the app draws it (`proto-rv-settings-background-<v>`: light with the battery restricted on a Xiaomi,
 * dark with it allowed, fs200, en-light, and a Samsung variant, whose button opens the battery settings). A tap on
 * each row goes to its route.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h700dp-notnight-xhdpi")
class BackgroundShotTest {
    @get:Rule
    val compose = createComposeRule()

    private val routes = BackgroundRoutes({}, {}, {})

    @Test
    @Config(qualifiers = PAGE)
    fun backgroundLight() = compose.rvShot("settings-background", dark = false, before = { assertWhole() }) {
        RvBackgroundScreen(BackgroundState(false), Oem.Xiaomi, routes, onBack = {})
    }

    @Test
    @Config(qualifiers = PAGE)
    fun backgroundDark() = compose.rvShot("settings-background", dark = true, before = { assertWhole() }) {
        RvBackgroundScreen(BackgroundState(true), Oem.Xiaomi, routes, onBack = {})
    }

    @Test
    @Config(qualifiers = PAGE_FS200)
    fun backgroundFs200() = compose.rvShot("settings-background", dark = false, before = { assertWhole() }, fontScale = RV_FS200) {
        RvBackgroundScreen(BackgroundState(false), Oem.Xiaomi, routes, onBack = {})
    }

    @Test
    @Config(qualifiers = PAGE_EN)
    fun backgroundEn() = compose.rvShot("settings-background-en", dark = false, before = { assertWhole() }) {
        RvBackgroundScreen(BackgroundState(false), Oem.Xiaomi, routes, onBack = {})
    }

    @Test
    @Config(qualifiers = PAGE_SAMSUNG)
    fun backgroundSamsung() = compose.rvShot("settings-background-samsung", dark = false, before = { assertWhole() }) {
        RvBackgroundScreen(BackgroundState(null), Oem.Samsung, routes, onBack = {})
    }

    @Test
    fun batteryStatusReplacesTheInitialSubtitle() {
        val state = mutableStateOf(BackgroundState())
        compose.setContent { RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { RvBackgroundScreen(state.value, Oem.Xiaomi, routes, onBack = {}) } }
        val battery = hasText(rvText(R.string.rv_bg_battery))
        val guidance = hasText(rvText(R.string.rv_bg_battery_sub))
        compose.onNode(battery and guidance).assertIsDisplayed()

        listOf(true to R.string.rv_bg_allowed, false to R.string.rv_bg_restricted).forEach { (unrestricted, subtitle) ->
            compose.runOnIdle { state.value = BackgroundState(unrestricted) }
            compose.onNode(battery and guidance).assertDoesNotExist()
            compose.onNode(battery and hasText(rvText(subtitle))).assertIsDisplayed()
        }
    }

    @Test
    fun rowsGoToTheirRoutes() {
        val taps = mutableListOf<String>()
        val tapped = BackgroundRoutes({ taps += "battery" }, { taps += "maker" }, { taps += "alwaysOn" })
        compose.setContent { RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { RvBackgroundScreen(BackgroundState(false), Oem.Xiaomi, tapped, onBack = {}) } }
        listOf(R.string.rv_bg_battery, R.string.rv_bg_open_autostart, R.string.rv_settings_always_on).forEach { compose.onNodeWithText(rvText(it)).performClick() }
        assertEquals(listOf("battery", "maker", "alwaysOn"), taps)
    }

    private companion object {
        // A window as tall as the page, whole (assertWhole), at each variant's measured height.
        const val PAGE = "zh-rTW-w412dp-h846dp-notnight-xhdpi"
        const val PAGE_FS200 = "zh-rTW-w412dp-h1346dp-notnight-xhdpi"
        const val PAGE_EN = "en-w412dp-h897dp-notnight-xhdpi"
        const val PAGE_SAMSUNG = "zh-rTW-w412dp-h830dp-notnight-xhdpi"
    }
}
