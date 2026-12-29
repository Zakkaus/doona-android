package dev.doona.android.feature.config

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.app.ConfigDiffKey
import dev.doona.android.app.ConfigSourceKey
import dev.doona.android.app.DoonaApplication
import dev.doona.android.app.RvNavHost
import dev.doona.android.app.configEntries
import dev.doona.android.app.pop
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.fake.RvSampleConfig
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the configuration pages' banners are titled, and what their actions do to the draft and to honk. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h3000dp")
class ConfigBannerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val honk = PolicyHonkFixtures.configTree()
    private val edit = RvSampleConfig.cn("media", wiki = true)

    private fun editor() = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined).apply {
        onValueChange(TextFieldValue(edit))
        review()
    }

    @Test
    fun aFailedApplyIsMadeAgainWithTheDraftKept() {
        honk.on("PUT", PUT_CN, 422, ERROR)
        val vm = editor()
        show { ConfigDiffRoute(vm, {}, {}) }
        compose.runOnIdle { vm.apply() }
        click(R.string.rv_retry)
        compose.waitForIdle()
        assertEquals(2, honk.calls.count { it.method == "PUT" })
        assertEquals(edit, vm.uiState.value.value.text)
    }

    @Test
    fun reloadOverAStaleDiffAsksBeforeItDropsTheDraft() {
        honk.on("PUT", PUT_CN, 412, ERROR)
        val vm = editor()
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config-landed"))
        show { ConfigDiffRoute(vm, {}, {}) }
        compose.runOnIdle { vm.apply() }
        click(R.string.rv_config_reload)
        compose.onNodeWithText(string(R.string.rv_config_discard_title)).assertExists()
        click(R.string.rv_cancel)
        compose.waitForIdle()
        assertEquals(edit, vm.uiState.value.value.text)
        click(R.string.rv_config_reload)
        click(R.string.rv_config_discard)
        compose.waitForIdle()
        assertFalse(vm.uiState.value.edited)
    }

    @Test
    fun aReloadThatCannotReadTheFileSaysSoOverTheStaleDiffAndKeepsTheDraft() {
        honk.on("PUT", PUT_CN, 412, ERROR)
        val vm = editor()
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config-landed"))
        show { ConfigDiffRoute(vm, {}, {}) }
        compose.runOnIdle { vm.apply() }
        compose.waitForIdle()
        honk.on("GET", "/api/v1/config", 500, ERROR)
        click(R.string.rv_config_reload)
        click(R.string.rv_config_discard)
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.rv_config_read_failed)).assertExists()
        compose.onNodeWithText(string(R.string.rv_retry)).assertExists()
        assertEquals(edit, vm.uiState.value.value.text)
        // The draft was given up for the reload already: its retry only reads.
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config-landed"))
        click(R.string.rv_retry)
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.rv_config_discard_title)).assertDoesNotExist()
        assertFalse(vm.uiState.value.edited)
    }

    @Test
    fun retryInTheEditorReadsAgainAfterAFailedReloadAndAnEditTakesTheRetryAway() {
        val vm = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined)
        show { ConfigSourceRoute(vm, {}, {}, {}) }
        compose.runOnIdle { vm.onValueChange(TextFieldValue(edit)) }
        honk.on("GET", "/api/v1/config", 500, ERROR)
        compose.runOnIdle { vm.reload() }
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config"))
        click(R.string.rv_retry)
        compose.waitForIdle()
        assertFalse(vm.uiState.value.edited)
        assertTrue(honk.calls.none { it.path == "/api/v1/config/validate" })

        honk.on("GET", "/api/v1/config", 500, ERROR)
        compose.runOnIdle { vm.reload() }
        compose.onNodeWithText(string(R.string.rv_retry)).assertExists()
        compose.runOnIdle { vm.onValueChange(TextFieldValue(edit)) }
        compose.onNodeWithText(string(R.string.rv_retry)).assertDoesNotExist()
    }

    @Test
    fun aSettingThatNeedsARestartHoldsApplyAndSaysSoBeforeIt() {
        val warned = """{"valid":true,"diagnostics":[{"level":"warning","source_id":"candidate-0","line":null,"column":null,"span":null,"code":"restart-required","field":"global.check_interval","message":"m"}],"generation_id":"g","validated_at":"2026-08-15T10:00:00Z"}"""
        honk.on("POST", "/api/v1/config/validate", 200, warned)
        val vm = editor()
        show { ConfigDiffRoute(vm, {}, {}) }
        // The banner, and the reason over the button.
        compose.onAllNodesWithText(context.getString(R.string.rv_config_restart_needed, "global.check_interval")).assertCountEquals(2)
        compose.onNodeWithText(string(R.string.rv_config_apply_failed)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.rv_config_edit_source)).assertExists()
        compose.onNodeWithText(string(R.string.rv_policy_apply)).assertIsNotEnabled()
        compose.runOnIdle { vm.apply() }
        assertTrue(honk.calls.none { it.method == "PUT" })
    }

    @Test
    fun aRestartRefusalHoldsApplyUntilTheDraftIsReviewedAgain() {
        honk.on("PUT", PUT_CN, 422, """{"error":{"code":"invalid","details":{"diagnostics":[{"level":"error","code":"restart-required","field":"global.check_interval"}]}}}""")
        val vm = editor()
        show { ConfigDiffRoute(vm, {}, {}) }
        compose.runOnIdle { vm.apply() }
        compose.onNodeWithText(context.getString(R.string.rv_config_restart_setting, "global.check_interval")).assertExists()
        compose.onNodeWithText(string(R.string.rv_policy_apply)).assertIsNotEnabled()
        compose.runOnIdle { vm.apply() }
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun aRefusedReviewSaysItCouldNotApplyAndAFailedReadThatItCouldNotRead() {
        val refused = """{"valid":false,"diagnostics":[{"level":"error","source_id":"candidate-0","line":1,"column":1,"span":null,"code":"x","message":"no such group"}],"generation_id":"g","validated_at":"2026-08-15T10:00:00Z"}"""
        honk.on("POST", "/api/v1/config/validate", 200, refused)
        val vm = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined)
        show { ConfigSourceRoute(vm, {}, {}, {}) }
        compose.runOnIdle { vm.review() }
        compose.onNodeWithText(string(R.string.rv_config_apply_failed)).assertExists()
        compose.onNodeWithText("no such group").assertExists()
        honk.on("GET", "/api/v1/config", 500, ERROR)
        compose.runOnIdle { vm.reload() }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.rv_config_read_failed)).assertExists()
        compose.onNodeWithText(string(R.string.rv_config_apply_failed)).assertDoesNotExist()
    }

    @Test
    fun retryMakesAFailedNewFileAgain() {
        honk.on("POST", SOURCES, 500, ERROR)
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined)
        show { ConfigOverviewRoute(vm, {}, ConfigRoutes()) }
        compose.runOnIdle { vm.createFile("rules/new.dae") }
        click(R.string.rv_retry)
        compose.waitForIdle()
        assertEquals(2, posts())
    }

    @Test
    fun retryMakesAFailedRemovalAgain() {
        honk.on("PUT", "/api/v1/config/sources/source-f1", 500, ERROR)
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined)
        show {}
        compose.runOnIdle { vm.retry() }
        compose.runOnIdle { vm.removeFile(CN) }
        compose.runOnIdle { vm.retryWrite() }
        compose.waitForIdle()
        assertEquals(2, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun retryAfterAConflictMakesTheNewFileAgain() {
        val capabilities = HonkFixtures.body("capabilities/db-store").replaceFirst("\"create\": true,", "\"create\": true, \"x-honk\": {\"create_include_in\": true},")
        honk.on("GET", "/api/v1/capabilities", 200, capabilities)
        honk.on("POST", SOURCES, 409, ERROR)
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined)
        show {}
        compose.runOnIdle { vm.createFile("rules/new.dae") }
        assertEquals(ErrorCode.Conflict, vm.writeFailure.value)
        val written = posts()
        assertTrue(written > 0)
        compose.runOnIdle { vm.retryWrite() }
        compose.waitForIdle()
        assertTrue(posts() > written)
    }

    @Test
    fun retryOnlyReadsAfterARemovalThatMayHaveLanded() {
        honk.on("PUT", "/api/v1/config/sources/source-f1", 503, UNCONFIRMED)
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined)
        show {}
        compose.runOnIdle { vm.retry() }
        compose.runOnIdle { vm.removeFile(CN) }
        assertEquals(ErrorCode.Unconfirmed, vm.writeFailure.value)
        val read = reads(honk)
        compose.runOnIdle { vm.retryWrite() }
        compose.waitForIdle()
        assertTrue(reads(honk) > read)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
        assertEquals(null, vm.writeFailure.value)
    }

    @Test
    fun backWhileTheSaveRunsLeavesTheEditorOpen() {
        val api = ApplicationProvider.getApplicationContext<DoonaApplication>().container.nativeApi as FakeHonk
        api.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config"))
        api.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/valid"))
        api.on("PUT", PUT_CN, 202, HonkFixtures.body("config-replace/queued"))
        api.on("GET", OPERATION, 200, HonkFixtures.body("operations/reload-running"))
        val stack = mutableStateListOf<NavKey>(ConfigSourceKey("config.dae"), ConfigSourceKey(CN))
        show { RvNavHost(stack) { configEntries(stack) } }
        val editor = hasContentDescription(CN) and hasSetTextAction()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(editor).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(editor).performTextInput("# change\n")
        click(R.string.rv_template_review)
        click(R.string.rv_policy_apply)
        compose.waitUntil(TIMEOUT_MS) { api.calls.any { it.path == OPERATION } }

        // The save lands while the diff page is still leaving.
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { stack.pop(ConfigDiffKey(CN)) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val read = reads(api)
        api.on("GET", OPERATION, 200, HonkFixtures.body("operations/reload-complete"))
        // Only a save whose diff was closed reads the file again.
        compose.waitUntil(TIMEOUT_MS) { reads(api) > read }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(ConfigSourceKey(CN), stack.last())
        compose.onNode(editor).assertExists()
    }

    @Test
    fun aSaveSeenAsBackLeavesTheDiffKeepsTheEditor() {
        val vm = storedEditor()
        val diff = ConfigDiffKey(CN)
        val stack = mutableStateListOf<NavKey>(ConfigSourceKey("config.dae"), ConfigSourceKey(CN), diff)
        val entries = entryProvider<NavKey> { configEntries(stack) }
        show {
            val ui by vm.uiState.collectAsState()
            // Back in the frame that shows the save landed: before the page's own effects run, and so before closeDiff().
            if (ui.applied) SideEffect { stack.pop(diff) }
            entries(diff).Content()
        }
        compose.runOnIdle {
            vm.apply()
            assertTrue(vm.uiState.value.applied)
        }
        compose.waitForIdle()
        assertEquals(ConfigSourceKey(CN), stack.last())
        assertFalse(vm.uiState.value.applied)
    }

    @Test
    fun aReviewUnderAnotherFileOpensItsDiffOnlyOnceBackOnTop() {
        storedEditor()
        val source = ConfigSourceKey(CN)
        val other = ConfigSourceKey("config.dae")
        val stack = mutableStateListOf<NavKey>(source, other)
        val entries = entryProvider<NavKey> { configEntries(stack) }
        show { entries(source).Content() }
        compose.waitForIdle()
        assertEquals(other, stack.last())
        compose.runOnIdle { stack.pop(other) }
        compose.waitForIdle()
        assertEquals(ConfigDiffKey(CN), stack.last())
    }

    @Test
    fun editsLostWithTheProcessAreSaidUntilTheNextEdit() {
        val page = RestoredEditor()
        page.edit(edit)
        page.restore(newProcess = true)
        lostNotice().assertExists()
        page.restore(newProcess = false)
        lostNotice().assertExists()
        page.edit(edit)
        lostNotice().assertDoesNotExist()
        page.edit(checkNotNull(page.vm.uiState.value.saved))
        page.restore(newProcess = true)
        lostNotice().assertDoesNotExist()
    }

    @Test
    fun aNoticeOfLostEditsIsNotSaidAgainAfterASecondProcessDeath() {
        val page = RestoredEditor()
        page.edit(edit)
        page.restore(newProcess = true)
        lostNotice().assertExists()
        page.restore(newProcess = true)
        lostNotice().assertDoesNotExist()
    }

    @Test
    fun aFailedReviewTakesThePlaceOfTheNoticeOfLostEdits() {
        val page = RestoredEditor()
        page.edit(edit)
        page.restore(newProcess = true)
        honk.on("POST", "/api/v1/config/validate", 500, ERROR)
        compose.runOnIdle { page.vm.review() }
        compose.onNodeWithText(string(R.string.rv_config_apply_failed)).assertExists()
        lostNotice().assertDoesNotExist()
    }

    @Test
    fun editsLostUnderTheDiffAreSaidOnceTheEditorIsBackOnTop() {
        val page = RestoredEditor()
        page.edit(edit)
        compose.runOnIdle { page.onTop = false }
        page.restore(newProcess = true)
        lostNotice().assertDoesNotExist()
        compose.runOnIdle { page.onTop = true }
        lostNotice().assertExists()
    }

    @Test
    fun editsAppliedWhileTheEditorIsUnderAnotherPageAreNotSaidToBeLost() {
        val page = RestoredEditor()
        page.edit(edit)
        compose.runOnIdle { page.onTop = false }
        compose.waitForIdle()
        compose.runOnIdle {
            page.vm.review()
            page.vm.apply()
            assertTrue(page.vm.uiState.value.applied)
        }
        page.restore(newProcess = true)
        compose.runOnIdle { page.onTop = true }
        lostNotice().assertDoesNotExist()
    }

    @Test
    fun editsKeptAppliedOrReloadedAreNotSaidToBeLost() {
        val page = RestoredEditor()
        page.edit(edit)
        page.restore(newProcess = false)
        lostNotice().assertDoesNotExist()
        compose.runOnIdle {
            page.vm.review()
            page.vm.apply()
            assertTrue(page.vm.uiState.value.applied)
        }
        page.restore(newProcess = true)
        lostNotice().assertDoesNotExist()
        page.edit("$edit# more\n")
        compose.runOnIdle { page.vm.reload() }
        page.restore(newProcess = true)
        lostNotice().assertDoesNotExist()
    }

    @Test
    fun anEditorOpenedAgainAfterDiscardSaysNothingOfLostEdits() {
        val api = ApplicationProvider.getApplicationContext<DoonaApplication>().container.nativeApi as FakeHonk
        api.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config"))
        val stack = mutableStateListOf<NavKey>(ConfigSourceKey("config.dae"), ConfigSourceKey(CN))
        show { RvNavHost(stack) { configEntries(stack) } }
        val editor = hasContentDescription(CN) and hasSetTextAction()
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(editor).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(editor).performTextInput("# change\n")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        click(R.string.rv_config_discard)
        compose.waitForIdle()
        assertEquals(ConfigSourceKey("config.dae"), stack.last())
        compose.runOnIdle { stack.add(ConfigSourceKey(CN)) }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(editor).fetchSemanticsNodes().isNotEmpty() }
        lostNotice().assertDoesNotExist()
    }

    /** The editor's page over a ViewModel that [restore] keeps, as a rotation does, or makes anew, as a new process does. */
    private inner class RestoredEditor {
        var vm = source()
        var onTop by mutableStateOf(true)
        private val restoration = StateRestorationTester(compose)

        init {
            restoration.setContent {
                // The host stops the lifecycle of a page under another.
                val owner = rememberLifecycleOwner(if (onTop) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    RvTheme(rvSystemScheme(false), false) { ConfigSourceRoute(vm, {}, {}, {}, onTop) }
                }
            }
        }

        fun edit(text: String) {
            compose.runOnIdle { vm.onValueChange(TextFieldValue(text)) }
            compose.waitForIdle()
        }

        fun restore(newProcess: Boolean) {
            compose.waitForIdle()
            if (newProcess) vm = source()
            restoration.emulateSavedInstanceStateRestore()
            compose.waitForIdle()
        }

        private fun source() = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined)
    }

    private fun lostNotice() = compose.onNodeWithText(string(R.string.rv_config_lost_title))

    /** [editor] where the entries of [CN] shown without a nav host find it: in the activity's store. */
    private fun storedEditor() = ViewModelProvider(compose.activity, viewModelFactory { initializer { editor() } })[CN, ConfigSourceViewModel::class.java]

    private fun reads(api: FakeHonk) = api.calls.count { it.method == "GET" && it.path == "/api/v1/config" }

    private fun posts() = honk.calls.count { it.method == "POST" && it.path == SOURCES }

    private fun show(page: @Composable () -> Unit) = compose.setContent { RvTheme(rvSystemScheme(false), false, page) }

    private fun string(id: Int) = context.getString(id)

    private fun click(id: Int) {
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(string(id)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(string(id)).performClick()
    }

    private companion object {
        const val CN = "rules/cn.dae"
        const val PUT_CN = "/api/v1/config/sources/source-f4"
        const val OPERATION = "/api/v1/operations/op-config-01"
        const val SOURCES = "/api/v1/config/sources"
        const val ERROR = """{"error":{"code":"state_conflict","message":"no"},"request_id":"r1"}"""
        const val UNCONFIRMED = """{"error":{"code":"unavailable","details":{"committed":true}}}"""
        const val TIMEOUT_MS = 5_000L
    }
}
