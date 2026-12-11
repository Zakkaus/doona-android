package dev.doona.android.prototype.rv

import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.feature.nodes.RV_PICKER
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sample's launch actions, which adb sends: it runs 連線 on screen (through 連線中, with its one tick) or opens on 節點, the picker.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvShortcutsTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    private val taps = RvTaps()

    @Test
    fun theConnectShortcutConnectsOnScreen() {
        app(RvSampleStart(connected = false, launch = RvLaunch.Connect))
        compose.mainClock.advanceTimeBy(RvMotion.FADE_MS + FRAMES_MS)
        compose.onNodeWithText(caption(R.string.status_starting)).assertExists()
        compose.mainClock.advanceTimeBy(RV_CONNECT_MS + RvMotion.FADE_MS)
        compose.onNodeWithText(caption(R.string.backend_connected)).assertExists()
        assertEquals(listOf(HapticFeedbackType.Confirm), taps.kinds)
    }

    @Test
    fun theNodesShortcutOpensOnThePicker() {
        app(RvSampleStart(launch = RvLaunch.Nodes))
        compose.mainClock.advanceTimeBy(FRAMES_MS)
        assertEquals(0f, compose.onNodeWithTag(RV_PICKER).getUnclippedBoundsInRoot().top.value, EDGE)
    }

    @Test
    fun aRouteNamingNothingStartsOnActivityEvenBelowTheTopPage() {
        val context = RuntimeEnvironment.getApplication()
        val invalid = listOf("connection", "connection:999", "license:-1", "license:999", "edit:13", "edit:999", "rule:999", "node:missing", "sub:missing", "group:missing")
        for (route in invalid) {
            assertEquals(route, listOf(ACTIVITY), RvSampleStart(page = route).stack(context))
            assertEquals(route, listOf(ACTIVITY), RvSampleStart(routes = listOf(SETTINGS, route, THEME)).stack(context))
        }
        assertEquals(listOf(ACTIVITY, "connection:0"), RvSampleStart(page = "connection:0").stack(context))
        assertEquals(listOf(SETTINGS, THEME), RvSampleStart(routes = listOf(SETTINGS, THEME)).stack(context))
        app(RvSampleStart(page = "license:999"))
        compose.mainClock.advanceTimeBy(FRAMES_MS)
        compose.onNodeWithText(caption(R.string.backend_connected)).assertExists()
    }

    private fun app(start: RvSampleStart) {
        compose.setContent { CompositionLocalProvider(LocalHapticFeedback provides taps) { RvPreviewApp(RvMotionOptions(), start) } }
        compose.mainClock.autoAdvance = false
    }

    /** 活動's caption in a state: the state, then the mode (規則). */
    private fun caption(@StringRes state: Int) = rvText(state) + SEPARATOR + rvText(R.string.rv_mode_rule)

    private companion object {
        const val FRAMES_MS = 50L
        const val EDGE = 0.5f
    }
}
