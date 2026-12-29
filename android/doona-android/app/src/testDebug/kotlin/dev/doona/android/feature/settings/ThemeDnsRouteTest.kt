package dev.doona.android.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.doona.android.R
import dev.doona.android.app.rvAppearance
import dev.doona.android.app.themeAppearance
import dev.doona.android.designsystem.rv.RV_THEMES
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvGeoInterval
import dev.doona.android.feature.model.RvThemeMode
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeSettings
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.honk.SettingsHonk
import dev.doona.android.honk.UPSTREAMS_PATH
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.RvTaps
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.seedSchemes
import dev.doona.android.prototype.rv.settings.RV_SAMPLE_THEME_PREVIEW
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * 檢查更新's newer release opens the releases page, and 日誌等級's row its page. 主題 stores a choice only on 套用, in
 * the form the app's theme reads; DNS saves a preset and 自訂's servers, IPv6 among them.
 */
@RunWith(RobolectricTestRunner::class)
// Tall enough that 模式 and 自訂 are on screen without a scroll.
@Config(qualifiers = "zh-rTW-w412dp-h1300dp")
class ThemeDnsRouteTest {
    @get:Rule
    val compose = createComposeRule()

    private val taps = RvTaps()

    @Test
    fun aThemeIsStoredOnlyOnApply() {
        val store = FakeSettingsStore()
        compose.rvContent(dark = false) {
            ThemeRoute(store, seedSchemes(), RV_SAMPLE_THEME_PREVIEW, onBack = {})
        }
        val before = store.appearance.value
        compose.onNodeWithText(MODE).performClick()
        compose.onNodeWithContentDescription(DARK).performClick()
        compose.waitForIdle()
        assertEquals(before, store.appearance.value)
        compose.onNodeWithText(APPLY).performClick()
        compose.waitForIdle()
        assertEquals(RvThemeMode.Dark, store.appearance.value.mode)
    }

    @Test
    fun narrowAccentChoicesWrapWithoutShrinkingTheirTargets() {
        val store = FakeSettingsStore()
        compose.rvContent(dark = false) {
            Box(Modifier.width(320.dp)) { ThemeRoute(store, seedSchemes(), RV_SAMPLE_THEME_PREVIEW, onBack = {}) }
        }
        compose.onNode(hasText("主題") and hasClickAction()).performClick()
        val bounds = RV_THEMES.map { label ->
            compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(label)).getUnclippedBoundsInRoot()
        }
        assertTrue(bounds.all { it.right - it.left >= RvSize.touch && it.bottom - it.top >= RvSize.touch })
        assertTrue(bounds.last().top >= bounds.first().bottom)
    }

    @Test
    fun systemPreviewUsesTheDevicesLightModeInsideADarkApp() {
        var previewDark = true
        compose.rvContent(dark = false) {
            val schemes = seedSchemes()
            RvTheme(schemes, true, 0) {
                RvThemePreview(RvAppearance(RvThemeMode.System, 0), schemes, { previewDark = Rv.colors.dark }, 160.dp)
            }
        }
        compose.runOnIdle { assertFalse(previewDark) }
    }

    @Test
    fun theStoredFormKeepsEveryChoice() {
        for (mode in RvThemeMode.entries) {
            for (accent in RV_THEMES.indices) {
                val appearance = RvAppearance(mode, accent)
                assertEquals(appearance, rvAppearance(themeAppearance(appearance)))
            }
        }
        assertTrue(RvAppearance(RvThemeMode.Dark, 0).isDark(systemDark = false))
        assertFalse(RvAppearance(RvThemeMode.Light, 0).isDark(systemDark = true))
        assertTrue(RvAppearance(RvThemeMode.System, 0).isDark(systemDark = true))
    }

    @Test
    fun retryingAFailedRemovalKeepsTheRuleNowInItsPlace() {
        val honk = honk()
        val rules = Json.parseToJsonElement(HonkFixtures.body("dns-rules/rv-sample")).jsonObject
        val moved = JsonObject(rules + ("request" to JsonArray(rules.getValue("request").jsonArray.drop(1))))
        felt { DnsRulesRoute(honk, onBack = {}) }
        val first = "qname(geosite:category-ads-all)"
        compose.waitUntil(5_000) { compose.onAllNodesWithText(first).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("刪除 $first").performScrollTo().performClick()
        honk.on("PUT", "/api/v1/config/sources/source-main", 412, HonkFixtures.body("errors/stale-revision"))
        honk.on("GET", "/api/v1/dns/rules", 200, moved.toString())
        compose.onNodeWithText("刪除").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(first).fetchSemanticsNodes().isEmpty() && compose.onAllNodesWithText("重載").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("the sheet's yes, then honk's refusal", listOf(HapticFeedbackType.Confirm, HapticFeedbackType.Reject), answers())
        val reads = honk.calls.count { it.path == "/api/v1/dns/rules" }
        compose.onNodeWithText("重載").performClick()
        compose.waitUntil(5_000) { synchronized(honk) { honk.calls.count { it.path == "/api/v1/dns/rules" } > reads } }
        compose.onNodeWithText("qname(geosite:cn)").assertExists()
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    /** 其餘查詢 opens its page: its action alone, nothing to match and nothing to delete. */
    @Test
    fun theFallbackRowOpensItsActionAlone() {
        val honk = honk()
        var opened by mutableStateOf<Pair<Boolean, String>?>(null)
        compose.rvContent(dark = false) {
            val page = opened
            if (page == null) {
                DnsRulesRoute(honk, onBack = {}, onOpen = { query, id -> opened = query to id })
            } else {
                DnsRuleEditRoute(honk, page.first, page.second, onBack = {}, onOpenSource = { _, _ -> })
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("其餘查詢").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("其餘查詢").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(APPLY).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(true to DNS_FALLBACK_ID, opened)
        compose.onAllNodesWithText("其餘查詢").onFirst().assertExists()
        compose.onNodeWithText("動作").assertExists()
        for (absent in listOf("依據", "啟用", "刪除規則", "位置")) compose.onNodeWithText(absent).assertDoesNotExist()
    }

    /** A flat table's rule offers no change; a tap opens its line. */
    @Test
    fun aFlatTablesRulesOnlyOpenTheirSource() {
        val opened = mutableListOf<Pair<String, Int>>()
        compose.rvContent(dark = false) { DnsRulesRoute(PolicyHonkFixtures.flatDns(), onBack = {}, onOpenSource = { path, line -> opened += path to line }) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("qname(geosite:cn)").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("新增規則").assertDoesNotExist()
        compose.onNodeWithContentDescription("刪除", substring = true).assertDoesNotExist()
        compose.onNodeWithText("qname(geosite:cn)").performScrollTo().performClick()
        assertEquals(listOf("config.dae" to 92), opened)
    }

    @Test
    fun aPresetAndATypedServerReachHonk() {
        val honk = honk()
        compose.rvContent(dark = false) { DnsRoute(honk, onBack = {}, onServers = {}, onRules = {}) }
        compose.onNodeWithText(QUAD9).performClick()
        // The immediate choice is DnsViewModelTest's; here the fake honk's reload may already have replaced it.
        // A preset also names the server after itself.
        assertEquals("quad9: 'https://9.9.9.9/dns-query?tls_server_name=dns.quad9.net' -> Proxy", written(honk, 1, "quad9"))
        compose.waitUntil(5_000) { honk.calls.count { it.path == "/api/v1/operations/op-config-01" } >= 1 }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(CUSTOM) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(CUSTOM).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("223.5.5.5")
        compose.onNodeWithText(SAVE).performClick()
        compose.waitForIdle()
        assertEquals("cloudflare: 'udp://223.5.5.5:53' -> Proxy", written(honk, 2))
    }

    @Test
    fun failedReadsOfferRetryAndMissingFallbacksKeepManagementAvailable() {
        val honk = honk()
        val rules = HonkFixtures.body("dns-rules/rv-sample")
        val path = "/api/v1/dns/rules"
        honk.on("GET", path, 200, rules.replace("generation-42", "generation-stale"))
        var managing by mutableStateOf(false)
        compose.rvContent(dark = false) {
            if (!managing) DnsRoute(honk, onBack = {}, onServers = { managing = true }, onRules = {})
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重試").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(QUAD9).assertIsNotEnabled()
        compose.onNodeWithText(CUSTOM).assertIsNotEnabled()
        honk.on("GET", path, 200, rules.replace("cloudflare", "undeclared"))
        compose.onNodeWithText("重試").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重試").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(QUAD9).assertIsNotEnabled()
        compose.onNodeWithText(CUSTOM).assertIsNotEnabled()
        compose.onNodeWithText("DNS 規則").assertIsEnabled()
        compose.onNodeWithText("DNS 伺服器").performScrollTo().performClick()
        assertTrue(managing)
        honk.on("GET", path, 200, rules)
        compose.runOnIdle { managing = false }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(CUSTOM) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(QUAD9).assertIsEnabled()
        compose.onNodeWithText(CUSTOM).assertIsEnabled()
        assertFalse(honk.calls.any { it.method == "PUT" })
    }

    /**
     * An IPv6 server, bare or as `[addr]:port`, reaches honk; a link-local one is refused, and the sheet's hint and error
     * name both forms (s1126b, 2026-11-26 07:14).
     */
    @Test
    fun anIpv6ServerReachesHonkAndALinkLocalOneSaysWhy() {
        val honk = honk()
        compose.rvContent(dark = false) { DnsRoute(honk, onBack = {}, onServers = {}, onRules = {}) }
        compose.onNodeWithText(CUSTOM).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(V6_HINT, useUnmergedTree = true).assertFits()
        compose.onNode(hasSetTextAction()).performTextReplacement("[2001:4860:4860::8888]:5353")
        compose.onNodeWithText(SAVE).performClick()
        compose.waitForIdle()
        assertEquals("cloudflare: 'udp://[2001:4860:4860::8888]:5353' -> Proxy", written(honk, 1))
        compose.waitUntil(5_000) { compose.onAllNodesWithText(SAVE).fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText(CUSTOM).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("fe80::1")
        compose.onNodeWithText(SAVE).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(V6_INVALID, useUnmergedTree = true).assertFits()
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    /** At Android's largest font the hint and the error take more than two lines; the library draws them whole. */
    @Test
    fun atFs200TheHintAndTheErrorAreWhole() {
        // The sheet is a window of its own, which takes the system's font scale rather than the page's density.
        RuntimeEnvironment.setFontScale(RV_FS200)
        compose.rvContent(dark = false, fontScale = RV_FS200) { DnsRoute(honk(), onBack = {}, onServers = {}, onRules = {}) }
        compose.onNodeWithText(CUSTOM).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(V6_HINT, useUnmergedTree = true).assertFits()
        compose.onNode(hasSetTextAction()).performTextReplacement("fe80::1")
        compose.onNodeWithText(SAVE).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(V6_INVALID, useUnmergedTree = true).assertFits()
    }

    /** A valid configuration with no `dns.upstream` block: the footnote says why the picker is off, whole at FS200. */
    @Test
    fun theBuiltInServerSaysWhyThePickerIsOff() {
        val source = """{"generation_id":"generation-42","""
        val honk = honk().apply {
            on("GET", "/api/v1/config", 200, HonkFixtures.body("config/editable"))
            on("GET", "/api/v1/dns/rules", 200, source + """"request":[{"rule_id":"f","index":0,"kind":"fallback","expression":"fallback: default","action":"upstream","upstream":"default","source":null}],"response":[]}""")
            on("GET", UPSTREAMS_PATH, 200, source + """"upstreams":[{"name":"default","scheme":"udp","host":"223.5.5.5","port":53,"path_present":false,"source":null}]}""")
        }
        RuntimeEnvironment.setFontScale(RV_FS200)
        compose.rvContent(dark = false, fontScale = RV_FS200) { DnsRoute(honk, onBack = {}, onServers = {}, onRules = {}) }
        val reason = RuntimeEnvironment.getApplication().getString(R.string.rv_settings_dns_built_in)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(reason).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(reason, useUnmergedTree = true).assertFits()
    }

    /**
     * 自動更新 under GeoIP/GeoSite (q-p6a-geointerval, 2026-11-26 07:13) names the stored interval and opens its page,
     * where a choice goes to honk.
     */
    @Test
    fun theGeoIntervalRowNamesTheChoiceAndItsPageStoresOne() {
        var opened = 0
        val honk = SettingsHonk.running()
        val native = NativeSettings(honk)
        val vm = SettingsViewModel(FakeEngine(), native, FakeSettingsStore(), io = Dispatchers.Unconfined)
        val interval = GeoIntervalViewModel(native, Dispatchers.Unconfined)
        var configOpened = false
        val nav = SettingsNav({}, {}, {}, {}, {}, geoInterval = { opened++ }, {}, {}, {}, {}, {}, config = { configOpened = true }, diagnostics = {})
        var page by mutableStateOf(false)
        compose.rvContent(dark = false) {
            if (page) GeoIntervalPage(interval, onBack = {}) else SettingsPage(vm, NoSystem, nav, "0.1.0", onTab = {})
        }
        compose.onNodeWithText("設定檔").performScrollTo().performClick()
        assertTrue(configOpened)
        compose.onNodeWithText(DAILY).performScrollTo().performClick()
        assertEquals(1, opened)

        page = true
        compose.waitForIdle()
        honk.now("GET", "/api/v1/runtime/settings", 200, SettingsHonk.runtimeSettings(enabled = false))
        compose.onNodeWithText(OFF).performClick()
        compose.waitForIdle()
        assertEquals(RvGeoInterval.Off, interval.state.value?.selected)
        assertEquals("""{"geodata":{"auto_update":{"enabled":false}}}""", honk.calls.last { it.method == "PATCH" }.body)
        compose.onNodeWithText(WEEKLY).performClick()
        compose.waitForIdle()
        assertEquals("""{"geodata":{"auto_update":{"enabled":true,"interval_hours":168}}}""", honk.calls.last { it.method == "PATCH" }.body)
    }

    /** 日誌等級's row under 回報問題 (q-p6a-logrow, 2026-11-26 07:13) names the core's level and opens its page. */
    @Test
    fun theLogLevelRowNamesTheLevelAndOpensItsPage() {
        var opened = 0
        val levels = object : LogLevels {
            override val level: StateFlow<RvLogLevel> = MutableStateFlow(RvLogLevel.Debug)

            override suspend fun set(level: RvLogLevel): Result<Unit> = Result.success(Unit)
        }
        val vm = SettingsViewModel(FakeEngine(), NativeSettings(SettingsHonk.running()), FakeSettingsStore(), levels = levels, io = Dispatchers.Unconfined)
        val nav = SettingsNav({}, {}, {}, {}, logLevel = { opened++ }, {}, {}, {}, {}, {}, {}, config = {}, diagnostics = {})
        compose.rvContent(dark = false) { SettingsPage(vm, NoSystem, nav, "0.1.0", onTab = {}) }
        compose.onNodeWithText(DEBUG).performScrollTo().assertExists()
        compose.onNodeWithText(LOG_LEVEL).performScrollTo().performClick()
        assertEquals(1, opened)
    }

    /** 更新間隔 for new subscriptions shows the stored interval, honk's default until chosen, and opens its page. */
    @Test
    fun theUpdateIntervalRowShowsTheIntervalAndOpensItsPage() {
        var opened = 0
        val vm = SettingsViewModel(FakeEngine(), NativeSettings(SettingsHonk.running()), FakeSettingsStore(), io = Dispatchers.Unconfined)
        val nav = SettingsNav({}, {}, {}, {}, {}, {}, {}, {}, {}, interval = { opened++ }, {}, config = {}, diagnostics = {})
        compose.rvContent(dark = false) { SettingsPage(vm, NoSystem, nav, "0.1.0", onTab = {}) }
        compose.onNode(hasText(UPDATE_INTERVAL) and hasText(EVERY_24_HOURS)).performScrollTo().performClick()
        assertEquals(1, opened)
    }

    /** Decision 148 (2026-11-23 21:35): the app downloads nothing; a newer release's banner opens the releases page. */
    @Test
    fun aNewerReleaseOpensTheReleasesPage() {
        var opened = 0
        val system = object : SettingsSystem {
            override fun openVpnSettings() = Unit

            override fun openReleases() {
                opened++
            }

            override fun openRepository() = Unit

            override fun openPrivacy() = Unit

            override fun requestTile(onAnswer: (TileAnswer) -> Unit) = Unit
        }
        val vm = SettingsViewModel(FakeEngine(), NativeSettings(SettingsHonk.running()), FakeSettingsStore(), releases = { Result.success("v9.0.0") }, io = Dispatchers.Unconfined)
        compose.rvContent(dark = false) { SettingsPage(vm, system, SettingsNav({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, config = {}, diagnostics = {}), "0.1.0", onTab = {}) }
        // 檢查更新 is both the hero's action and the row; either checks.
        compose.onAllNodesWithText(CHECK).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(VIEW).performScrollTo().performClick()
        assertEquals(1, opened)
    }

    /** 檢查更新 is felt when GitHub answers: a confirm for an answer, a reject for none; the page opens on nothing. */
    @Test
    fun aReleaseCheckConfirmsAnAnswerAndRejectsNone() {
        // GitHub answers when the test says, so the page sees the check under way as it would on a network.
        var answer = CompletableDeferred<Result<String?>>()
        val vm = SettingsViewModel(FakeEngine(), NativeSettings(SettingsHonk.running()), FakeSettingsStore(), releases = { answer.await() }, io = Dispatchers.Unconfined)
        felt { SettingsPage(vm, NoSystem, SettingsNav({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, config = {}, diagnostics = {}), "0.1.0", onTab = {}) }
        compose.waitForIdle()
        assertEquals(emptyList<HapticFeedbackType>(), answers())
        compose.onAllNodesWithText(CHECK).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("nothing on the tap", emptyList<HapticFeedbackType>(), answers())
        answer.complete(Result.success(null))
        compose.waitForIdle()
        assertEquals(listOf(HapticFeedbackType.Confirm), answers())
        answer = CompletableDeferred()
        compose.onAllNodesWithText(CHECK).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        answer.complete(Result.failure(IOException("offline")))
        compose.waitForIdle()
        assertEquals(listOf(HapticFeedbackType.Confirm, HapticFeedbackType.Reject), answers())
    }

    /** A preset honk refuses rejects once; the row's own tick is the choice's, not the answer's. */
    @Test
    fun aPresetHonkRefusesRejectsOnce() {
        val honk = honk().apply { on("PUT", "/api/v1/config/sources/source-main", 412, HonkFixtures.body("errors/stale-revision")) }
        felt { DnsRoute(honk, onBack = {}, onServers = {}, onRules = {}) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(QUAD9).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(QUAD9).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(SAVE_FAILED).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        assertEquals(listOf(HapticFeedbackType.Reject), answers())
    }

    /** A theme the store could not keep rejects. */
    @Test
    fun aThemeTheStoreCouldNotKeepRejects() {
        val store = object : SettingsStore by FakeSettingsStore() {
            override fun setAppearance(appearance: RvAppearance, saved: (Boolean) -> Unit) = saved(false)
        }
        felt { ThemeRoute(store, seedSchemes(), RV_SAMPLE_THEME_PREVIEW, onBack = {}) }
        compose.onNodeWithText(MODE).performClick()
        compose.onNodeWithContentDescription(DARK).performClick()
        compose.onNodeWithText(APPLY).performClick()
        compose.waitForIdle()
        assertEquals(listOf(HapticFeedbackType.Reject), answers())
    }

    /** [content] with its haptics recorded in [taps]. */
    private fun felt(content: @Composable () -> Unit) = compose.rvContent(dark = false) { CompositionLocalProvider(LocalHapticFeedback provides taps, content = content) }

    /** The confirms and rejects felt so far: an action's answers, apart from the ticks of the controls tapped. */
    private fun answers() = taps.kinds.filter { it == HapticFeedbackType.Confirm || it == HapticFeedbackType.Reject }

    /** The text is drawn whole: the field's two message lines hold it, with no ellipsis. */
    private fun SemanticsNodeInteraction.assertFits() {
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse("cut: ${layouts.first().layoutInput.text}", layouts.first().hasVisualOverflow)
    }

    private fun honk(): FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    /** The line of server [name] in the [n]th file [honk] was handed, once honk has it (the write runs on IO). */
    private fun written(honk: FakeHonk, n: Int, name: String = "cloudflare"): String {
        compose.waitUntil(5_000) { honk.calls.count { it.method == "PUT" } >= n }
        return Json.parseToJsonElement(checkNotNull(honk.calls.filter { it.method == "PUT" }[n - 1].body)).jsonObject
            .getValue("content").jsonPrimitive.content.lines().single { it.trim().startsWith("$name:") }.trim()
    }

    private companion object {
        const val DARK = "深色"
        const val MODE = "模式"
        const val APPLY = "套用"
        const val QUAD9 = "Quad9"
        const val CUSTOM = "自訂"
        const val SAVE = "儲存"
        const val SAVE_FAILED = "無法儲存"
        const val CHECK = "檢查更新"
        const val VIEW = "在 GitHub 檢視"
        const val LOG_LEVEL = "日誌等級"
        const val UPDATE_INTERVAL = "更新間隔"
        const val EVERY_24_HOURS = "每 24 小時"
        const val OFF = "關閉"
        const val DAILY = "每天"
        const val WEEKLY = "每週"
        const val DEBUG = "除錯"
        const val V6_HINT = "只輸入 IP 位址會使用未加密的 UDP DNS；要加密請輸入網址，例如 tls://1.1.1.1。"
        val V6_INVALID get() = RuntimeEnvironment.getApplication().getString(R.string.rv_settings_dns_custom_invalid)
    }

    private object NoSystem : SettingsSystem {
        override fun openVpnSettings() = Unit

        override fun openReleases() = Unit

        override fun openRepository() = Unit

        override fun openPrivacy() = Unit

        override fun requestTile(onAnswer: (TileAnswer) -> Unit) = Unit
    }
}
