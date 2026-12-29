package dev.doona.android.feature.policies

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.doona.android.R
import dev.doona.android.app.ActivityKey
import dev.doona.android.app.DoonaApp
import dev.doona.android.app.DoonaApplication
import dev.doona.android.app.PoliciesKey
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.engine.fake.FakeInstalledApps
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvRowRules
import dev.doona.android.testing.SeedTheme
import dev.doona.android.testing.drawFully
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 策略 as the app draws it: honk's native API ([HonkFixtures]), PoliciesViewModel, the mapper, then the page (goldens
 * `app-rv-policy-*`); the mode is honk's. On the RV sample in 規則 it is the page of `proto-rv-policy-*`, in
 * the same windows; before the first read ends it is the skeleton of `proto-rv-policy-loading-*`, and with no
 * subscription the empty state of `proto-rv-policy-empty-*`. The sample instant, 2026-11-22 10:24 UTC, is the page's now.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class AppRvPolicyShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    @Config(qualifiers = WHOLE_RULE)
    fun ruleLight() = shot("policy", dark = false, whole = true) { Page(PolicyHonkFixtures::rvSample) }

    @Test
    @Config(qualifiers = WHOLE_RULE)
    fun ruleDark() = shot("policy", dark = true, whole = true) { Page(PolicyHonkFixtures::rvSample) }

    @Test
    fun ruleFs200() = shot("policy", dark = false, fontScale = RV_FS200) { Page(PolicyHonkFixtures::rvSample) }

    @Test
    @Config(qualifiers = WHOLE_RULE_EN)
    fun ruleEnLight() = shot("policy-en", dark = false, whole = true) { Page(PolicyHonkFixtures::rvSample) }

    /**
     * Groups as a user writes them in honk by hand ([PolicyHonkFixtures.honkGroups]): no main group, nested groups, a fallback, an empty
     * group. Its rules lead with a REJECT (拒絕), and the sample's rules name groups this profile lacks (找不到群組).
     */
    @Test
    fun honkGroupsLight() = shot("policy-honk", dark = false) { Page(PolicyHonkFixtures::honkGroups) }

    /** The first read failed: the banner with 重試 in place of the cards, no skeleton left standing. */
    @Test
    fun readFailedLight() = shot("policy-read-failed", dark = false) { Page(::unreadable) }

    @Test
    fun loadingLight() = shot("policy-loading", dark = false) { Page(PolicyHonkFixtures::rvSample, io = StandardTestDispatcher()) }

    @Test
    fun loadingDark() = shot("policy-loading", dark = true) { Page(PolicyHonkFixtures::rvSample, io = StandardTestDispatcher()) }

    @Test
    fun emptyLight() = shot("policy-empty", dark = false) { Page(::noSubscription) }

    @Test
    fun emptyDark() = shot("policy-empty", dark = true) { Page(::noSubscription) }

    /** A failed mode switch leaves the library's banner at the top: what failed, honk's reason and 重試 (plan 8). */
    @Test
    fun aFailedModeSwitchShowsItsBannerAndRetries() {
        val honk = PolicyHonkFixtures.rvSample().apply { on("PUT", HonkFixtures.MODE_PATH, 503, HonkFixtures.body("errors/temporarily-unavailable-example")) }
        compose.rvContent(dark = false) { Page({ honk }) }
        compose.onAllNodes(hasText(text(R.string.rv_failed_switch_mode)), useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        // The mode switch heads the page; the rules below it can also go 直連.
        compose.onAllNodes(hasText(text(R.string.mode_direct)), useUnmergedTree = true)[0].performClick()
        compose.waitForIdle()
        compose.onNode(hasText(text(R.string.rv_failed_switch_mode)), useUnmergedTree = true).assertExists()
        compose.onNode(hasText(text(R.string.error_busy)), useUnmergedTree = true).assertExists()
        honk.on("PUT", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rule").replace("\"rule\"", "\"direct\""))
        compose.onNode(hasText(text(R.string.rv_retry)), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(2, honk.calls.count { it.method == "PUT" && it.path == HonkFixtures.MODE_PATH })
        compose.onAllNodes(hasText(text(R.string.rv_failed_switch_mode)), useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    /** 封鎖廣告 cannot be written in a flat DNS table: its row is off and says why. */
    @Test
    fun aFlatDnsTableTurnsBlockAdsOffWithItsReason() {
        compose.rvContent(dark = false) { Page(PolicyHonkFixtures::flatDns) }
        compose.onNode(hasText(text(R.string.rv_policy_block_ads)) and hasText(text(R.string.rv_reason_flat_dns))).assertIsNotEnabled()
    }

    /** A delete honk refuses names the first users of the group, counts the rest, and opens the rules. */
    @Test
    @Config(qualifiers = "+h2500dp")
    fun aGroupStillInUseShowsWhatUsesIt() {
        val details = """{"routing_fallback":true,"routing_rules":[1,3],"dns_upstreams":["alidns"],"groups":["g-Proxy"],"download_routes":["assets.route"],"providers":["s1"]}"""
        val honk = PolicyHonkFixtures.rvSample().apply {
            on("DELETE", "/api/v1/groups/g-JP", 409, """{"error":{"code":"state_conflict","message":"m","details":$details},"request_id":"r1"}""")
        }
        var opened = false
        compose.rvContent(dark = false) { Page({ honk }, routes = RvPolicyRoutes(rules = { opened = true })) }
        compose.onNodeWithContentDescription("刪除 JP").performScrollTo().performClick()
        compose.onNode(hasText(text(R.string.rv_rule_delete_confirm)) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasText("策略群組 Proxy", substring = true), useUnmergedTree = true).assertExists()
        compose.onNode(hasText("另有 3 項", substring = true), useUnmergedTree = true).assertExists()
        compose.onNode(hasText(text(R.string.rv_list_delete_refused_action)), useUnmergedTree = true).assertExists()
        capture("app-rv-policy-delete-refused-light")
        compose.onNode(hasText(text(R.string.rv_list_delete_refused_action)), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(true, opened)
    }

    /** 新增群組 filled in with a name and a member: 建立 is on, as honk's capabilities (`groups.can_create`) allow it. */
    @Test
    fun addGroupOpensTheFormWithRealMembers() {
        val honk = PolicyHonkFixtures.rvSample().apply { on("GET", "/api/v1/capabilities", 200, HonkFixtures.body("capabilities/available")) }
        compose.rvContent(dark = false) { Page({ honk }) }
        compose.onNode(hasText(text(R.string.rv_group_new)), useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("travel")
        compose.onNode(hasText(text(R.string.rv_group_edit_add_member)), useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasText("Proxy"), useUnmergedTree = true).performScrollTo().performClick()
        compose.onNode(hasText("Proxy"), useUnmergedTree = true).assertExists()
        compose.onNode(hasText(text(R.string.rv_group_edit_options)), useUnmergedTree = true).assertExists()
        compose.onNode(hasText(text(R.string.rv_list_create)) and hasClickAction()).assertIsEnabled()
        capture("app-rv-group-new-light")
    }

    @Test
    fun theEmptyStateOpensTheAddSubscriptionPage() {
        (ApplicationProvider.getApplicationContext<DoonaApplication>().container.nativeApi as FakeHonk).withoutSubscription()
        compose.setContent { SeedTheme { DoonaApp(FakeEngine(), FakeInstalledApps(), onConnect = {}, start = listOf(ActivityKey, PoliciesKey)) } }
        val add = text(R.string.rv_add_subscription)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(add).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(add) and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText(text(R.string.rv_add_import)) and hasClickAction()).assertExists()
    }

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private fun shot(screen: String, dark: Boolean, fontScale: Float = 1f, whole: Boolean = false, content: @Composable () -> Unit) {
        compose.rvContent(dark, fontScale, content = content)
        if (whole) compose.assertWhole()
        val variant = when {
            fontScale != 1f -> "fs${(fontScale * PERCENT).toInt()}"
            dark -> "dark"
            else -> "light"
        }
        capture("app-rv-$screen-$variant")
    }

    private fun capture(name: String) {
        compose.drawFully()
        compose.rvRowRules(name)
        compose.onRoot().captureToImage().asAndroidBitmap().captureRoboImage("$SHOTS/$name.png")
    }

    /** The route on a view model with the sample's clock, reading [honk] on [io] (the test's thread by default). */
    @Composable
    private fun Page(
        honk: () -> FakeHonk,
        io: CoroutineDispatcher = Dispatchers.Unconfined,
        routes: RvPolicyRoutes = RvPolicyRoutes(),
    ) {
        val api = remember { honk() }
        val vm = remember { PoliciesViewModel(api, clock = { SAMPLE_NOW }, io = io) }
        // 新增群組 and its 新增成員 are pages of their own over 策略, on its ViewModels, as the app pushes them.
        var page by remember { mutableIntStateOf(0) }
        when (page) {
            0 -> PoliciesRoute(vm, onOpenGroup = { _, _ -> }, onAddSubscription = {}, routes = routes, onNewGroup = { page = 1 })
            1 -> GroupNewRoute(vm, api, onBack = { page = 0 }, onPick = {}, onAddMember = { page = 2 }, onConfig = {}, io = io)
            else -> GroupMembersRoute(null, vm, onBack = { page = 1 })
        }
    }

    /** The sample whose rules honk cannot read. */
    private fun unreadable(): FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("GET", "/api/v1/rules", 503, HonkFixtures.body("errors/snapshot-unavailable"))
    }

    /** The sample with no subscription: nothing to route. */
    private fun noSubscription(): FakeHonk = PolicyHonkFixtures.rvSample().withoutSubscription()

    private fun FakeHonk.withoutSubscription(): FakeHonk = apply {
        val config = HonkFixtures.body("config/editable").replace("routing {\\n  fallback: direct\\n}\\n", "global {\\n  log_level: info\\n}\\n")
        on("GET", "/api/v1/config", 200, config)
        on("GET", "/api/v1/groups", 200, "[]")
        on("GET", "/api/v1/nodes", 200, HonkFixtures.emptyNodes)
        on("GET", "/api/v1/rules", 200, """{"generation_id":"generation-42","rules":[{"rule_id":"traffic:0","index":0,"expression":"fallback: direct","outbound":"direct","must":false,"source":null,"kind":"fallback","upload_bytes":"0","download_bytes":"0"}],"fallback":{"outbound":"direct","source":null}}""")
        on("GET", "/api/v1/providers", 200, """{"providers": [], "next_cursor": null}""")
    }

    private companion object {
        val SHOTS: String = System.getProperty("doona.shots") ?: "src/test/screenshots"
        const val PERCENT = 100
        const val SAMPLE_NOW = 1_795_343_040_000L

        /** `proto-rv-policy-{light,dark}`'s window, as tall as the page whole. */
        const val WHOLE_RULE = "+h2275dp"
        const val WHOLE_RULE_EN = "en-w412dp-h2362dp-notnight-xhdpi"
    }
}
