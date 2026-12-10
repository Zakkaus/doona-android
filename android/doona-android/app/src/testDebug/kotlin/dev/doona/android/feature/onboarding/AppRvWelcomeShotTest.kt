package dev.doona.android.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.feature.subscriptions.ImportState
import dev.doona.android.honk.ActivityHonkFixtures.empty
import dev.doona.android.honk.FakeHonk
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvShot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class AppRvWelcomeShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Config(qualifiers = "+h967dp")
    @Test
    fun welcomeLight() = shot()

    @Config(qualifiers = "+h967dp")
    @Test
    fun welcomeDark() = shot(dark = true)

    @Test fun welcomeFs200() = shot(fontScale = RV_FS200, whole = false)

    @Test
    @Config(qualifiers = WELCOME_EN)
    fun welcomeEn() = shot(english = true)

    @Test
    @Config(qualifiers = "+zh-rCN-h967dp")
    fun welcomeZhCn() = shot("welcome-zhcn")

    private fun shot(name: String = "welcome", dark: Boolean = false, fontScale: Float = 1f, english: Boolean = false, whole: Boolean = true) = compose.rvShot(
        name,
        dark,
        before = {
            waitForIdle()
            if (whole) assertWhole()
        },
        fontScale = fontScale,
        prefix = "app-rv",
        english = english,
    ) { Welcome() }

    @Composable
    private fun Welcome() = FirstRunGate(remember { FirstRunViewModel(FakeEngine(), NO_NODES, MutableStateFlow(ImportState()), flowOf(false), Dispatchers.Unconfined) }, onAdd = {}, onPasteLinks = {}, onDismiss = {}, frame = { _, page -> page() }) {}

    private companion object {
        /** honk with no subscription and no node: the first run's welcome page shows. */
        val NO_NODES = FakeHonk().empty()
        const val WELCOME_EN = "en-w412dp-h1025dp-notnight-xhdpi"
    }
}
