package dev.doona.android.designsystem

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.LocalRvUnder
import dev.doona.android.designsystem.rv.RvHideFromRecents
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.engine.fake.RvSampleConfig
import dev.doona.android.engine.fake.rvSampleEngine
import dev.doona.android.feature.config.ConfigDiffRoute
import dev.doona.android.feature.config.ConfigOverviewViewModel
import dev.doona.android.feature.config.ConfigRevisionRoute
import dev.doona.android.feature.config.ConfigRevisionViewModel
import dev.doona.android.feature.config.ConfigSkippedRoute
import dev.doona.android.feature.config.ConfigSourceRoute
import dev.doona.android.feature.config.ConfigSourceViewModel
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.policies.EffectiveConfigRoute
import dev.doona.android.feature.policies.EffectiveConfigViewModel
import dev.doona.android.feature.policies.TemplateImpactRoute
import dev.doona.android.feature.policies.TemplateImpactViewModel
import dev.doona.android.feature.policies.TemplateOptions
import dev.doona.android.feature.subscriptions.HeldClipboard
import dev.doona.android.feature.subscriptions.RvAddNodeSheet
import dev.doona.android.feature.subscriptions.RvInlineActions
import dev.doona.android.feature.subscriptions.SubAddRoute
import dev.doona.android.feature.subscriptions.SubAddViewModel
import dev.doona.android.feature.subscriptions.SubDetailRoute
import dev.doona.android.feature.subscriptions.SubDetailViewModel
import dev.doona.android.feature.subscriptions.SubscriptionImports
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.testing.Seed
import dev.doona.android.testing.seedColorScheme
import dev.doona.android.testing.setDoonaContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** When the activity's picture in Android's recents is blank: from API 33 on by its own switch, below by FLAG_SECURE. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [32, 33])
class RvHideFromRecentsTest {
    @get:Rule
    val compose = createComposeRule()

    private val activity = Robolectric.buildActivity(RecentsActivity::class.java).get()

    private fun hidden(): Boolean {
        compose.waitForIdle()
        val secure = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) !activity.recents && !secure else secure
    }

    private fun show(content: @Composable () -> Unit) = compose.setDoonaContent {
        CompositionLocalProvider(LocalActivity provides activity) { RvTheme(seedColorScheme(Seed.Cyan.argb, false), false, content) }
    }

    @Test
    fun thePictureIsBackOnlyOnceTheLastHolderLeft() {
        var first by mutableStateOf(true)
        var second by mutableStateOf(false)
        show {
            if (first) RvHideFromRecents()
            if (second) RvHideFromRecents()
        }
        assertTrue(hidden())
        compose.runOnIdle { second = true }
        assertTrue(hidden())
        compose.runOnIdle { first = false }
        assertTrue(hidden())
        compose.runOnIdle { second = false }
        assertFalse(hidden())
        compose.runOnIdle { first = true }
        assertTrue(hidden())
    }

    @Test
    fun theEditorAndItsDiffHideWhileOneOfThemIsOnScreen() {
        val vm = ConfigSourceViewModel(PolicyHonkFixtures.configTree(), "rules/cn.dae", Dispatchers.Unconfined).apply {
            onValueChange(TextFieldValue(RvSampleConfig.cn("media", wiki = true)))
            review()
        }
        var editor by mutableStateOf(true)
        var under by mutableStateOf(false)
        var diff by mutableStateOf(false)
        show {
            if (editor) CompositionLocalProvider(LocalRvUnder provides { under }) { ConfigSourceRoute(vm, {}, {}, {}) }
            if (diff) ConfigDiffRoute(vm, {}, {})
        }
        assertTrue(hidden())
        compose.runOnIdle { diff = true }
        assertTrue(hidden())
        compose.runOnIdle { under = true }
        assertTrue(hidden())
        compose.runOnIdle { diff = false }
        assertFalse(hidden())
        compose.runOnIdle { under = false }
        assertTrue(hidden())
        compose.runOnIdle { editor = false }
        assertFalse(hidden())
    }

    @Test
    fun theAddSubscriptionPageHidesWhileItIsOnScreen() {
        val honk = FakeHonk()
        val imports = SubscriptionImports(honk, LocalNetworkAccess { true }, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
        val vm = SubAddViewModel(honk, imports, HeldClipboard(), flowOf(false), io = Dispatchers.Unconfined)
        var page by mutableStateOf(true)
        show { if (page) SubAddRoute(imports, flowOf(false), onBack = {}, viewModel = vm) }
        assertTrue(hidden())
        compose.runOnIdle { page = false }
        assertFalse(hidden())
    }

    @Test
    fun thePagesThatMayShowAPasswordHideWhileOnScreen() {
        val honk = PolicyHonkFixtures.configTree()
        val io = Dispatchers.Unconfined
        val overview = ConfigOverviewViewModel(honk, reads = io)
        val revision = ConfigRevisionViewModel(honk, 8, reads = io)
        val effective = EffectiveConfigViewModel(rvSampleEngine(), honk, io = io)
        val template = TemplateImpactViewModel(honk, "cn-direct", TemplateOptions(blockAds = true, blockQuic = false), io)
        val subscription = SubDetailViewModel(honk, "s1", io = io)
        val pages = listOf<@Composable () -> Unit>(
            { ConfigSkippedRoute(overview, {}) { _, _ -> } },
            { ConfigRevisionRoute(revision, {}, {}) },
            { EffectiveConfigRoute(effective, {}, {}) },
            { TemplateImpactRoute(template, {}, {}) },
            { SubDetailRoute("s1", {}, viewModel = subscription) },
        )
        var page by mutableStateOf<Int?>(null)
        var under by mutableStateOf(false)
        show { page?.let { CompositionLocalProvider(LocalRvUnder provides { under }) { pages[it]() } } }
        assertFalse(hidden())
        pages.indices.forEach {
            compose.runOnIdle { page = it }
            assertTrue("page $it", hidden())
            compose.runOnIdle { under = true }
            assertFalse("page $it under another", hidden())
            compose.runOnIdle { under = false }
            assertTrue("page $it back", hidden())
            compose.runOnIdle { page = null }
            assertFalse("page $it gone", hidden())
        }
    }

    /** Below API 33 the sheet's own window is secure, not the activity's. */
    @Test
    fun theAddNodeSheetHidesUntilItIsGone() {
        var sheet by mutableStateOf<RvAddNodeSheet?>(RvAddNodeSheet(text = "sample-link"))
        show { RvAddNodeSheet(sheet, RvInlineActions()) }
        compose.waitForIdle()
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertTrue(hidden())
        } else {
            assertTrue(checkNotNull(dialog.window).attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        compose.runOnIdle { sheet = null }
        assertFalse(hidden())
        assertFalse(dialog.isShowing)
    }

    /** Keeps what it was last told about its picture in the recents. */
    class RecentsActivity : Activity() {
        var recents = true

        override fun setRecentsScreenshotEnabled(enabled: Boolean) {
            recents = enabled
        }
    }
}
