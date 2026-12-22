package dev.doona.android.feature.config

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.fake.RvSampleConfig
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
    fun aRefusedReviewSaysItCouldNotApplyAndAFailedReadThatItCouldNotRead() {
        val refused = """{"valid":false,"diagnostics":[{"level":"error","source_id":"candidate-0","span":null,"code":"x","message":"no"}]}"""
        honk.on("POST", "/api/v1/config/validate", 200, refused)
        val vm = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined)
        show { ConfigSourceRoute(vm, {}, {}, {}) }
        compose.runOnIdle { vm.review() }
        compose.onNodeWithText(string(R.string.rv_config_apply_failed)).assertExists()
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
        compose.runOnIdle { vm.retryWrite() }
        compose.waitForIdle()
        assertEquals(1, honk.calls.count { it.method == "PUT" })
        assertEquals(null, vm.writeFailure.value)
    }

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
        const val SOURCES = "/api/v1/config/sources"
        const val ERROR = """{"error":{"code":"state_conflict","message":"no"},"request_id":"r1"}"""
        const val UNCONFIRMED = """{"error":{"code":"unavailable","details":{"committed":true}}}"""
        const val TIMEOUT_MS = 5_000L
    }
}
