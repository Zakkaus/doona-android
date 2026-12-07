package dev.doona.android.prototype.rv

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.pureBlack
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvThemeMode
import dev.doona.android.feature.nodes.RvNodesPage
import dev.doona.android.feature.settings.RvThemeScreen
import dev.doona.android.prototype.rv.nodes.sampleNodesPage
import dev.doona.android.prototype.rv.settings.RV_SAMPLE_THEME_PREVIEW
import dev.doona.android.prototype.rv.settings.RvSettingsScreenSample
import dev.doona.android.prototype.rv.settings.rvSampleSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 純黑 (`proto-rv-black-*`): 主題 with it chosen, which wears it by itself, then 設定 and 節點 on the dark scheme it blackens,
 * as the app's theme does.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvPureBlackShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun theme() = compose.rvShot("black-theme", dark = true) {
        val appearance = RvAppearance(RvThemeMode.Black, followWallpaper = false, accent = 0)
        RvThemeScreen(appearance, onChange = {}, schemes = seedSchemes(), previewPage = RV_SAMPLE_THEME_PREVIEW, onBack = {})
    }

    @Test
    fun settings() = compose.rvShot("black-settings", dark = true) {
        Black { RvSettingsScreenSample(rvSampleSettings(), onChange = {}, onOpenTheme = {}) }
    }

    @Test
    fun nodes() = compose.rvShot("black-nodes", dark = true) {
        Black { RvNodesPage(sampleNodesPage(), onBack = {}, onOpen = {}, onAllNodes = {}, onAddNode = {}) }
    }

    @Composable
    private fun Black(content: @Composable () -> Unit) = RvTheme(seedColorScheme(Seed.Cyan.argb, true).pureBlack(), true, content)
}
