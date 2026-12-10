package dev.doona.android.prototype.rv

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvThemeMode
import dev.doona.android.feature.settings.RvThemeScreen
import dev.doona.android.prototype.rv.settings.RV_SAMPLE_THEME_PREVIEW
import dev.doona.android.prototype.rv.settings.RvSettingsScreenSample
import dev.doona.android.prototype.rv.settings.rvSampleSettings
import dev.doona.android.prototype.rv.stats.RvStatsScreenSample
import dev.doona.android.prototype.rv.stats.rvStatsSample
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvAccentShotTest(private val name: String, accent: Int, private val dark: Boolean) {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    private val appearance = RvAppearance(if (dark) RvThemeMode.Dark else RvThemeMode.Light, accent)
    private val schemes = seedSchemes()

    @Test fun theme() = shot("settings-theme") {
        RvThemeScreen(appearance, appearance, onStage = {}, onApply = {}, schemes = schemes, previewPages = RV_SAMPLE_THEME_PREVIEW, onBack = {})
    }

    @Test fun activity() = shot("activity") { RvActivityScreenSample(rvSampleActivity(), onAction = {}, onConnect = {}) }

    @Test fun settings() = shot("settings") { RvSettingsScreenSample(rvSampleSettings().copy(appearance = appearance), onChange = {}, onOpenTheme = {}) }

    @Test fun stats() = shot("stats") { RvStatsScreenSample(rvStatsSample()) }

    private fun shot(page: String, content: @Composable () -> Unit) = compose.rvShot("$page-$name", dark) {
        val scheme = schemes.scheme(dark, appearance.accent)
        RvMaterialPlumbing(scheme) { RvTheme(scheme, dark, content) }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} dark={2}")
        fun palettes() = listOf("purple" to 3, "orange" to 4).flatMap { (name, accent) ->
            listOf(false, true).map { dark -> arrayOf<Any>(name, accent, dark) }
        }
    }
}
