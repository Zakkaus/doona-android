package dev.doona.android.prototype.rv

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.pureBlack
import dev.doona.android.engine.fake.rvSampleEngine
import dev.doona.android.feature.activity.ActivityPage
import dev.doona.android.feature.activity.ActivityViewModel
import dev.doona.android.feature.activity.activityTestRoutes
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvThemeMode
import dev.doona.android.feature.nodes.RvNodesPage
import dev.doona.android.feature.settings.RvThemeScreen
import dev.doona.android.feature.subscriptions.RvSubDetailState
import dev.doona.android.feature.subscriptions.RvSubSheet
import dev.doona.android.honk.ActivityHonkFixtures
import dev.doona.android.prototype.rv.connections.RvConnectionsPage
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.nodes.sampleNodesPage
import dev.doona.android.prototype.rv.policy.RvPolicyData
import dev.doona.android.prototype.rv.settings.RV_SAMPLE_THEME_PREVIEW
import dev.doona.android.prototype.rv.settings.RvSettingsScreenSample
import dev.doona.android.prototype.rv.settings.rvSampleSettings
import dev.doona.android.prototype.rv.subs.RvSubDetailSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/**
 * 純黑 (`proto-rv-black-*` and `*-pureblack`): 主題 with it chosen, which wears it by itself, then pages, a sheet and a menu
 * on the dark scheme it blackens, as the app's theme does.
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
    fun theme() = compose.rvShot("black-theme", dark = true) { BlackTheme() }

    @Test
    fun themeModes() = compose.rvShot("black-theme-modes", dark = true, before = {
        onNodeWithContentDescription(rvText(R.string.rv_settings_mode)).performClick()
    }) { BlackTheme() }

    /** 藍色 staged and outlined. */
    @Test
    fun themeGallery() = compose.rvShot("black-theme-gallery", dark = true, windows = true, before = {
        onNodeWithContentDescription(rvText(R.string.rv_settings_theme)).performClick()
    }) { BlackTheme(accent = 2) }

    /** 主題 with 純黑 stored, and [accent] staged. */
    @Composable
    private fun BlackTheme(accent: Int = 0) {
        val stored = RvAppearance(RvThemeMode.Black, accent = 0)
        RvThemeScreen(stored, stored.copy(accent = accent), onStage = {}, onApply = {}, schemes = seedSchemes(), previewPages = RV_SAMPLE_THEME_PREVIEW, onBack = {})
    }

    @Test
    fun settings() = compose.rvShot("black-settings", dark = true) {
        Black { RvSettingsScreenSample(rvSampleSettings(), onChange = {}, onOpenTheme = {}) }
    }

    @Test
    fun nodes() = compose.rvShot("black-nodes", dark = true) {
        Black { RvNodesPage(sampleNodesPage(), onBack = {}, onOpen = {}, onAllNodes = {}, onAddNode = {}) }
    }

    @Test
    fun activity() = compose.rvShot("activity-pureblack", dark = true) {
        Black { RvActivityScreenSample(rvSampleActivity(), onAction = {}, onConnect = {}) }
    }

    @Test
    fun connections() = compose.rvShot("connections-pureblack", dark = true) {
        Black { RvConnectionsPage(RvPolicyData.connections) }
    }

    @Test
    fun subDetail() = compose.rvShot("sub-detail-pureblack", dark = true) { Black { SubDetail(RvSubDetailState()) } }

    @Test
    fun sheet() = compose.rvShot("sub-delete-sheet-pureblack", dark = true, windows = true) {
        Black { SubDetail(RvSubDetailState(RvSubSheet.Delete)) }
    }

    @Test
    fun more() {
        val model = ActivityViewModel(rvSampleEngine(), ActivityHonkFixtures.sample(), MutableStateFlow(false), Dispatchers.Unconfined, { RvData.nowEpochMs }, { ZoneOffset.UTC }, io = Dispatchers.Unconfined)
        model.load()
        compose.rvShot("activity-more-pureblack", dark = true, windows = true, before = {
            onAllNodes(hasText(rvText(R.string.rv_more)) and hasClickAction()).onFirst().performClick()
        }) {
            Black { ActivityPage(model, crash = null, onConnect = {}, routes = activityTestRoutes()) }
        }
    }

    @Composable
    private fun SubDetail(state: RvSubDetailState) = RvSubDetailSample(RvData.subscriptions.first(), state, {}, onBack = {}, onUpdate = {})

    @Composable
    private fun Black(content: @Composable () -> Unit) = RvTheme(seedColorScheme(Seed.Cyan.argb, true).pureBlack(), true, content)
}
