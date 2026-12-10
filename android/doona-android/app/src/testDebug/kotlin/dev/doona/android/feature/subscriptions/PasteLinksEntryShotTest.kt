package dev.doona.android.feature.subscriptions

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.doona.android.R
import dev.doona.android.app.DoonaApp
import dev.doona.android.app.DoonaApplication
import dev.doona.android.engine.Status
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.engine.fake.FakeInstalledApps
import dev.doona.android.honk.ActivityHonkFixtures.empty
import dev.doona.android.honk.FakeHonk
import dev.doona.android.prototype.rv.RV_EN
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.testing.SeedTheme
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
class PasteLinksEntryShotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun welcomeLight() = open()

    @Test fun welcomeDark() = open(dark = true)

    @Test fun welcomeFs200() = open(scale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun welcomeEnglish() = open(english = true)

    @Test fun activityWithoutClipboardLinks() = open(status = Status.Starting, clip = "ordinary clipboard text", expected = "")

    private fun open(dark: Boolean = false, scale: Float = 1f, english: Boolean = false, status: Status = Status.Stopped, clip: String = LINKS, expected: String = LINKS) {
        val app = ApplicationProvider.getApplicationContext<DoonaApplication>()
        (app.container.nativeApi as FakeHonk).empty()
        val label = app.getString(R.string.rv_paste_share_links)
        val title = app.getString(if (status == Status.Stopped) R.string.rv_welcome_title else R.string.rv_empty_subscription)
        if (scale != 1f) RuntimeEnvironment.setFontScale(scale)
        compose.rvShot(if (status == Status.Stopped) "paste-links" else "paste-links-activity", dark, fontScale = scale, english = english, prefix = "app-rv", windows = true, before = {
            waitUntil(5_000) { onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() && onAllNodesWithText(label).fetchSemanticsNodes().size == 1 }
            app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("links", clip))
            val entry = onNodeWithText(label)
            if (status != Status.Stopped) entry.performScrollTo()
            entry.performClick()
            waitUntil(5_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            onNode(hasSetTextAction()).assertTextContains(expected)
        }) { SeedTheme(dark) { DoonaApp(FakeEngine(status), FakeInstalledApps(), onConnect = {}) } }
    }

    private companion object {
        const val LINKS = "trojan://demo@one.example:443#One\ntrojan://demo@two.example:443#Two"
    }
}
