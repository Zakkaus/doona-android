package dev.doona.android.feature.settings

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.app.ActivityKey
import dev.doona.android.app.RvNavHost
import dev.doona.android.app.SettingsKey
import dev.doona.android.app.ThemeKey
import dev.doona.android.app.push
import dev.doona.android.designsystem.rv.RvSchemes
import dev.doona.android.designsystem.rv.RvSettingsSize
import dev.doona.android.designsystem.rv.RvSettingsSpace
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 主題's cards are whole pages: as the page is pushed they compose one a frame, none after the slide has brought its card into sight. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h891dp-notnight-xxhdpi")
class ThemeArrivalTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var stack: MutableList<NavKey>
    private val composed = mutableListOf<Int>()
    private val previews = List<RvThemePreviewPage>(PAGES) { i ->
        {
            DisposableEffect(Unit) {
                composed += i
                onDispose {}
            }
            Box(Modifier.fillMaxSize())
        }
    }

    @Test
    fun aPushComposesACardAFrameBeforeItsCardIsSeen() {
        val counts = open(ActivityKey, SettingsKey)
        assertEquals(listOf(0, 1), composed)
        assertTrue("$counts", counts.zipWithNext().all { (a, b) -> b - a <= 1 })
    }

    @Test
    fun aPageThatDoesNotSlideInComposesThemAtOnce() {
        val counts = open(ActivityKey, SettingsKey, ThemeKey)
        assertTrue("$counts", counts.all { it == 0 || it == 2 })
        assertEquals(2, counts.last())
    }

    /** How many cards are composed after each frame, [keys] shown and 主題 pushed unless it is there; every card in the window is. */
    private fun open(vararg keys: NavKey): List<Int> {
        compose.mainClock.autoAdvance = false
        val store = FakeSettingsStore()
        compose.setContent {
            val schemes = RvSchemes(rvSystemScheme(false), rvSystemScheme(true))
            RvTheme(rvSystemScheme(false), false) {
                stack = rememberNavBackStack(*keys)
                RvNavHost(stack, Modifier.fillMaxSize()) {
                    entry<ActivityKey> { BasicText("activity") }
                    entry<SettingsKey> { BasicText("settings") }
                    entry<ThemeKey> { Box(Modifier.fillMaxSize().testTag(PAGE)) { ThemeRoute(store, schemes, previews, onBack = {}) } }
                }
            }
        }
        if (ThemeKey !in keys) {
            compose.mainClock.advanceTimeBy(SETTLE_MS)
            compose.runOnUiThread { stack.push(ThemeKey) }
        }
        return List(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            val page = compose.onAllNodes(hasTestTag(PAGE)).fetchSemanticsNodes().firstOrNull()
            val from = page?.let { node -> with(compose.density) { node.positionInRoot.x.toDp() } } ?: return@List 0
            // The page waits for the store bare; from then on each card in the window is drawn whole.
            val mode = ApplicationProvider.getApplicationContext<Context>().getString(R.string.rv_settings_mode)
            if (compose.onAllNodesWithText(mode).fetchSemanticsNodes().isNotEmpty()) LEFTS.forEachIndexed { i, left -> assertTrue("frame $it, card $i at ${from + left}", from + left >= WINDOW || i in composed) }
            composed.size
        }
    }

    private companion object {
        const val PAGES = 4
        const val FRAMES = 40
        const val SETTLE_MS = 1_000L
        const val PAGE = "theme page"
        val WINDOW = 412.dp

        /** Where the centred card and the one peeking in stand on the page. */
        val LEFTS = ((WINDOW - RvSettingsSize.themeCard) / 2).let { listOf(it, it + RvSettingsSize.themeCard + RvSettingsSpace.themeCardGap) }
    }
}
