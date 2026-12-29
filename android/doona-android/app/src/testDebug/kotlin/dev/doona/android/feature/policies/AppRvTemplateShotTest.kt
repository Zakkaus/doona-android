package dev.doona.android.feature.policies

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.doona.android.R
import dev.doona.android.engine.fake.RvSampleConfig
import dev.doona.android.engine.fake.rvSampleEngine
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvRowRules
import dev.doona.android.testing.drawFully
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 範本, its review and 生效設定 as the app draws them from an engine (goldens `app-rv-template-*`,
 * `app-rv-template-impact-*`, `app-rv-effective-config-*`). 範本 lists doona's templates, 繞過中國大陸 in
 * use and GFW waiting for GeoSite data; the review opens from rules that come from no template, as [handWritten]'s do.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class AppRvTemplateShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun templateLight() = shot("template", dark = false) { Templates() }

    @Test
    @Config(qualifiers = WHOLE_TEMPLATE)
    fun templateDark() = shot("template", dark = true, whole = true) { Templates() }

    @Test
    @Config(qualifiers = WHOLE_TEMPLATE_FS200)
    fun templateFs200() = shot("template", dark = false, fontScale = RV_FS200, whole = true) {
        Templates()
    }

    @Test
    @Config(qualifiers = WHOLE_TEMPLATE_EN)
    fun templateEnLight() = shot("template-en", dark = false, whole = true) { Templates() }

    @Test
    fun templateHandWrittenLight() = shot("template-hand", dark = false) { Templates(PolicyHonkFixtures.handWritten()) }

    @Test
    fun templateReadFailedLight() = shot("template-read-failed", dark = false) { Templates(unreadable()) }

    @Test
    fun impactLight() = shot("template-impact", dark = false) { Impact() }

    /** The review with other options over the hand-written file: 封鎖廣告 off takes its DNS rule out, 封鎖 QUIC adds its rule. */
    @Test
    @Config(qualifiers = WHOLE_IMPACT_CREATE)
    fun impactCreateLight() {
        val (sampleSha, handSha) = listOf("config/rv-sample", "config/rv-sample-hand").map { HonkFixtures.body(it).substringAfter("\"content_sha256\": \"").substringBefore('"') }
        val rules = HonkFixtures.body("dns-rules/rv-sample").replace("line\": 78,", "line\": 79,").replace(sampleSha, handSha)
        // 封鎖 QUIC comes first, so the rules the template adds sit one place lower.
        val quic = "\"after\": 0 }, { \"kind\": \"added\", \"before\": null, \"after\": 3"
        val added = HonkFixtures.body("config-validate/rv-sample-hand").replace("\"added_count\": 2", "\"added_count\": 3")
            .replace("\"after\": 3", "\"after\": 4").replace("\"after\": 2", quic)
        val honk = hand().apply {
            on("GET", "/api/v1/dns/rules", 200, rules)
            on("POST", "/api/v1/config/validate", 200, added)
        }
        shot("template-impact-create", dark = false, whole = true) { Impact(honk, options = TemplateOptions(blockAds = false, blockQuic = true)) }
    }

    /** Before honk's config is read (a back stack restored after the process died, DS 1126i 1): the review's skeleton. */
    @Test
    fun impactLoadingLight() = shot("template-impact-loading", dark = false) { Impact(io = StandardTestDispatcher()) }

    @Test
    fun impactLoadingDark() = shot("template-impact-loading", dark = true) { Impact(io = StandardTestDispatcher()) }

    @Test
    fun impactLoadingFs200() = shot("template-impact-loading", dark = false, fontScale = RV_FS200) {
        Impact(io = StandardTestDispatcher())
    }

    @Test
    fun impactDark() = shot("template-impact", dark = true) { Impact() }

    @Test
    @Config(qualifiers = WHOLE_IMPACT_FS200)
    fun impactFs200() = shot("template-impact", dark = false, fontScale = RV_FS200, whole = true) {
        Impact()
    }

    @Test
    @Config(qualifiers = WHOLE_IMPACT_EN)
    fun impactEnLight() = shot("template-impact-en", dark = false, whole = true) {
        Impact()
    }

    @Test
    @Config(qualifiers = WHOLE_EFFECTIVE)
    fun effectiveLight() = shot("effective-config", dark = false, whole = true) { Effective() }

    @Test
    @Config(qualifiers = WHOLE_EFFECTIVE)
    fun effectiveDark() = shot("effective-config", dark = true, whole = true) { Effective() }

    @Test
    @Config(qualifiers = WHOLE_EFFECTIVE_FS200)
    fun effectiveFs200() = shot("effective-config", dark = false, fontScale = RV_FS200, whole = true) { Effective() }

    @Test
    @Config(qualifiers = WHOLE_EFFECTIVE_EN)
    fun effectiveEnLight() = shot("effective-config-en", dark = false, whole = true) { Effective() }

    /** A read after the first failed: the banner with 重試 over the configuration last read (DS 4). */
    @Test
    @Config(qualifiers = WHOLE_EFFECTIVE_REREAD)
    fun effectiveRereadFailedLight() {
        val honk = PolicyHonkFixtures.rvSample()
        lateinit var vm: EffectiveConfigViewModel
        val reread = {
            honk.on("GET", "/api/v1/rules", 503, HonkFixtures.body("errors/snapshot-unavailable"))
            vm.retry()
        }
        shot("effective-config-reread-failed", dark = false, whole = true, then = reread) {
            Effective(honk) { vm = it }
        }
    }

    /** 複製 and 匯出 warn before they read honk's export; 取消 reads and copies nothing. */
    @Test
    fun copyAndExportWarnFirst() {
        val honk = PolicyHonkFixtures.rvSample().apply { on("GET", "/api/v1/x-honk/config/export", 200, RvSampleConfig.exported) }
        lateinit var vm: EffectiveConfigViewModel
        compose.rvContent(dark = false) { Effective(honk) { vm = it } }
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        fun exports() = honk.calls.count { "export" in it.path }
        fun row(id: Int) = compose.onNode(hasText(text(id)) and !hasAnyAncestor(isDialog())).performScrollTo().performClick()
        fun inSheet(id: Int) = compose.onNode(hasText(text(id)) and hasAnyAncestor(isDialog()), useUnmergedTree = true)

        for (action in listOf(R.string.rv_effective_copy, R.string.rv_effective_export)) {
            row(action)
            inSheet(R.string.rv_effective_share_body).assertExists()
            inSheet(R.string.rv_cancel).performClick()
            inSheet(R.string.rv_effective_share_body).assertDoesNotExist()
        }
        assertEquals(0, exports())
        assertNull(clipboard.primaryClip)

        row(R.string.rv_effective_copy)
        inSheet(R.string.rv_effective_copy).performClick()
        compose.waitForIdle()
        assertEquals(1, exports())
        assertEquals(RvSampleConfig.exported, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        row(R.string.rv_effective_export)
        assertEquals(1, exports())
        inSheet(R.string.rv_config_export_confirm).performClick()
        compose.waitForIdle()
        assertEquals(2, exports())
        assertEquals(RvSampleConfig.exported, vm.exported.value)
    }

    /** Choosing a template only marks it; 檢視變更 opens its review with the options as the configuration has them, or as switched. */
    @Test
    fun theButtonOpensTheChosenTemplatesReview() {
        val opened = mutableListOf<Pair<String, TemplateOptions>>()
        compose.rvContent(dark = false) { Templates(PolicyHonkFixtures.handWritten(), onReview = { id, options -> opened += id to options }) }
        val review = compose.onNodeWithText(text(R.string.rv_template_review))
        review.assertIsNotEnabled()
        compose.onNode(hasText(text(R.string.rv_template_cn_direct_line), substring = true)).performClick().assertIsSelected()
        assertEquals(emptyList<Any>(), opened)
        review.performClick()
        compose.onNodeWithText(text(R.string.rv_policy_block_quic)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        review.performClick()
        assertEquals(listOf(false, true).map { "cn-direct" to TemplateOptions(blockAds = true, blockQuic = it) }, opened)
    }

    /** 策略群組 shows the chosen template's groups: none while no template is chosen, and another's once it is picked. */
    @Test
    fun theGroupsFollowTheChosenTemplate() {
        compose.rvContent(dark = false) { Templates(PolicyHonkFixtures.handWritten()) }
        val title = compose.onNodeWithText(text(R.string.rv_policy_groups))
        fun group(name: String) = compose.onNode(hasText(name), useUnmergedTree = true)
        fun pick(line: Int) = compose.onNode(hasText(text(line), substring = true)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        title.assertDoesNotExist()
        pick(R.string.rv_template_cn_direct_line)
        title.assertExists()
        group("kr").assertExists()
        group("apple").assertDoesNotExist()
        pick(R.string.rv_template_by_service_line)
        group("apple").assertExists()
        group("kr").assertDoesNotExist()
    }

    @Test
    fun theTemplateInUseIsSelected() {
        compose.rvContent(dark = false) { Templates() }
        compose.onNodeWithText(text(R.string.rv_template_in_use), substring = true).assertIsSelected()
    }

    @Test
    fun retryReadsThePreviewWithoutWriting() {
        val honk = applying().apply { on("GET", "/api/v1/config", 503, HonkFixtures.body("errors/snapshot-unavailable")) }
        compose.rvContent(dark = false) { Impact(honk) }
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand"))
        compose.onNode(hasText(text(R.string.rv_retry)), useUnmergedTree = true).performClick()
        compose.onNode(hasText(text(R.string.rv_template_new_flows)), useUnmergedTree = true).assertExists()
        assertEquals(emptyList<String>(), puts(honk))
    }

    @Test
    fun aFlatDnsRefusalSaysTheTemplateCouldNotBeApplied() {
        compose.rvContent(dark = false) { Impact(PolicyHonkFixtures.flatDns(), options = TemplateOptions(blockAds = false, blockQuic = false)) }
        compose.onNode(hasText(text(R.string.rv_template_apply_failed)), useUnmergedTree = true).assertExists()
        compose.onNode(hasText(text(R.string.rv_reason_flat_dns)), useUnmergedTree = true).assertExists()
        compose.onNode(hasText(text(R.string.rv_template_read_failed)), useUnmergedTree = true).assertDoesNotExist()
    }

    /** honk's reason stands once, between the banner's 重試 and the off 套用. */
    @Test
    fun aRefusedCheckSaysWhyOverTheOffButton() {
        val why = "unknown outbound: hk"
        val refusal = """{"valid":false,"diagnostics":[{"level":"error","source_id":"candidate-0","line":3,"code":"invalid-config-value","message":"$why"}]}"""
        compose.rvContent(dark = false) { Impact(hand().apply { on("POST", "/api/v1/config/validate", 200, refusal) }) }
        compose.onNode(hasText(text(R.string.rv_template_apply_failed)), useUnmergedTree = true).assertExists()
        compose.onAllNodes(hasText(why), useUnmergedTree = true).assertCountEquals(1)
        val reason = compose.onNode(hasText(why), useUnmergedTree = true).getBoundsInRoot()
        assertTrue(reason.top >= compose.onNode(hasText(text(R.string.rv_retry)), useUnmergedTree = true).getBoundsInRoot().bottom)
        assertTrue(reason.bottom <= compose.onNode(hasText(text(R.string.rv_policy_apply)), useUnmergedTree = true).getBoundsInRoot().top)
        compose.onNodeWithText(text(R.string.rv_policy_apply)).assertIsNotEnabled()
    }

    @Test
    fun applyingSetsTheTemplateAndLeaves() {
        val honk = applying()
        val io = StandardTestDispatcher()
        var left = 0
        compose.rvContent(dark = false) { Impact(honk, io = io, onApplied = { left++ }) }
        io.scheduler.advanceUntilIdle()
        compose.waitForIdle()
        val apply = compose.onNodeWithText(text(R.string.rv_policy_apply))
        apply.performClick()
        apply.assertIsEnabled().performClick()
        io.scheduler.advanceUntilIdle()
        compose.waitForIdle()
        assertEquals(listOf("PUT /api/v1/config/sources/source-main"), puts(honk))
        assertEquals(1, left)
    }

    /**
     * Before honk's config is read 套用 does nothing and the line on new connections waits; once it is, the review shows
     * with that line, and 套用 writes the template.
     */
    @Test
    fun theReviewWaitsForTheCatalog() {
        val honk = applying()
        val io = StandardTestDispatcher()
        var left = 0
        compose.rvContent(dark = false) { Impact(honk, io = io, onApplied = { left++ }) }
        val apply = compose.onNode(hasText(text(R.string.rv_policy_apply)), useUnmergedTree = true)
        val footnote = compose.onNode(hasText(text(R.string.rv_template_new_flows)), useUnmergedTree = true)
        footnote.assertDoesNotExist()
        apply.performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), puts(honk))
        io.scheduler.advanceUntilIdle()
        compose.waitForIdle()
        footnote.assertExists()
        apply.performClick()
        io.scheduler.advanceUntilIdle()
        compose.waitForIdle()
        assertEquals(listOf("PUT /api/v1/config/sources/source-main"), puts(honk))
        assertEquals(1, left)
    }

    /** 範本 on honk serving [honk], reading on [io] (the test's thread unless given). */
    @Composable
    private fun Templates(honk: FakeHonk = PolicyHonkFixtures.rvSample(), onReview: (String, TemplateOptions) -> Unit = { _, _ -> }) {
        TemplateRoute(remember { TemplateViewModel(honk, io = Dispatchers.Unconfined) }, onBack = {}, onReview = onReview)
    }

    /** The review of cn-direct over the hand-written sample, reading on [io]. */
    @Composable
    private fun Impact(honk: FakeHonk = hand(), io: CoroutineDispatcher = Dispatchers.Unconfined, options: TemplateOptions = TemplateOptions(blockAds = true, blockQuic = false), onApplied: () -> Unit = {}) {
        TemplateImpactRoute(remember { TemplateImpactViewModel(honk, "cn-direct", options, io) }, onBack = {}, onApplied = onApplied)
    }

    /** The hand-written sample with honk's list of its groups. */
    private fun hand(): FakeHonk = PolicyHonkFixtures.handWritten().apply { on("GET", "/api/v1/groups", 200, PolicyHonkFixtures.handGroups()) }

    /** The hand-written sample, honk accepting a new file and reloading it. */
    private fun applying(): FakeHonk = hand().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    private fun puts(honk: FakeHonk) = honk.calls.filter { it.method == "PUT" }.map { "${it.method} ${it.path}" }

    /** The sample whose config honk cannot read. */
    private fun unreadable(): FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("GET", "/api/v1/config", 503, HonkFixtures.body("errors/snapshot-unavailable"))
    }

    /** The route on honk serving [honk], the mode the sample engine's, reading on the test's thread; [made] gets the view model. */
    @Composable
    private fun Effective(honk: FakeHonk = PolicyHonkFixtures.rvSample(), made: (EffectiveConfigViewModel) -> Unit = {}) {
        val vm = remember { EffectiveConfigViewModel(rvSampleEngine(), honk, io = Dispatchers.Unconfined).also(made) }
        EffectiveConfigRoute(vm, onBack = {}, onRules = {})
    }

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private fun shot(
        screen: String,
        dark: Boolean,
        fontScale: Float = 1f,
        whole: Boolean = false,
        then: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        compose.rvContent(dark, fontScale, content = content)
        then()
        compose.waitForIdle()
        if (whole) compose.assertWhole()
        compose.drawFully()
        val variant = when {
            fontScale != 1f -> "fs${(fontScale * PERCENT).toInt()}"
            dark -> "dark"
            else -> "light"
        }
        val name = "app-rv-$screen-$variant"
        compose.rvRowRules(name)
        compose.onRoot().captureToImage().asAndroidBitmap().captureRoboImage("$SHOTS/$name.png")
    }

    private companion object {
        val SHOTS: String = System.getProperty("doona.shots") ?: "src/test/screenshots"

        /** Taller than 生效設定 whole, as `proto-rv-effective-config-*`'s window (+h2278dp) and the app's longer rules need. */
        const val WHOLE_EFFECTIVE = "+h2600dp"
        const val WHOLE_EFFECTIVE_REREAD = "+h2600dp"

        /** The other pages' windows as tall as each page whole; measured by assertWhole. */
        const val WHOLE_TEMPLATE = "+h2000dp"
        const val WHOLE_TEMPLATE_FS200 = "+h2800dp"
        const val WHOLE_TEMPLATE_EN = "en-w412dp-h2120dp-notnight-xhdpi"
        const val WHOLE_IMPACT_FS200 = "+h4183dp"
        const val WHOLE_IMPACT_CREATE = "+h2796dp"
        const val WHOLE_IMPACT_EN = "en-w412dp-h2442dp-notnight-xhdpi"
        const val WHOLE_EFFECTIVE_FS200 = "+h3915dp"
        const val WHOLE_EFFECTIVE_EN = "en-w412dp-h2600dp-notnight-xhdpi"
        const val PERCENT = 100
    }
}
