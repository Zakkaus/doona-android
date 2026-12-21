package dev.doona.android.feature.diagnostics

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** 總覽's 重載: honk is asked once and the page read again when it has; a failure says why and leaves the row usable. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagReloadTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val honk = FakeHonk().apply {
        on("GET", "/api/v1/runtime", 200, HonkFixtures.body("runtime/runtime-example"))
        on("GET", "/api/v1/version", 200, HonkFixtures.body("version/build"))
        on("GET", "/api/v1/capabilities", 200, HonkFixtures.body("capabilities/available"))
        on("GET", "/api/v1/x-honk/config/revisions", 200, HonkFixtures.body("revisions/list"))
        on("POST", RELOAD, 202, """{"operation_id":"op","kind":"reload","status":"queued","href":"$OPERATION"}""")
    }
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun tapReload() {
        compose.waitUntil(TIMEOUT_MS) { shown(R.string.rv_diag_reload) > 0 }
        compose.onNodeWithText(context.getString(R.string.rv_diag_reload)).performScrollTo().performClick()
    }

    private fun shown(id: Int) = compose.onAllNodesWithText(context.getString(id)).fetchSemanticsNodes().size

    private fun busy() = compose.onAllNodesWithContentDescription(context.getString(R.string.rv_a11y_busy)).fetchSemanticsNodes().isNotEmpty()

    private fun sent(path: String) = honk.calls.count { it.path == path }

    private fun start() = compose.setContent { RvTheme(rvSystemScheme(false), false) { DiagOverviewRoute(honk, onBack = {}, onPage = {}, onHistory = {}) } }

    @Test
    fun aReloadIsSentOnceAndThePageReadAgain() {
        honk.on("GET", OPERATION, 200, """{"status":"running"}""")
        start()
        tapReload()
        // A second poll: honk still runs the operation.
        compose.waitUntil(TIMEOUT_MS) { busy() && sent(OPERATION) >= 2 }
        tapReload()
        compose.waitForIdle()
        assertEquals(1, sent(RELOAD))
        assertEquals(1, sent("/api/v1/runtime"))
        honk.on("GET", "/api/v1/runtime", 503, """{"error":{"code":"unavailable","message":"m"}}""")
        honk.on("GET", OPERATION, 200, """{"status":"succeeded"}""")
        // The page is queried too: that runs the main looper, where the second read starts.
        compose.waitUntil(TIMEOUT_MS) { shown(R.string.rv_diag_read_failed) == 1 && !busy() }
        assertEquals(2, sent("/api/v1/runtime"))
        assertEquals(1, sent(RELOAD))
    }

    @Test
    fun aFailedReloadSaysWhyAndCanBeTappedAgain() {
        honk.on("GET", OPERATION, 200, """{"status":"failed","error":{"code":"reload_failed","message":"m"}}""")
        start()
        tapReload()
        compose.waitUntil(TIMEOUT_MS) { shown(R.string.rv_reason_activation_failed) == 1 }
        assertEquals(1, shown(R.string.rv_diag_reload_failed))
        tapReload()
        compose.waitUntil(TIMEOUT_MS) { sent(RELOAD) == 2 }
    }

    private companion object {
        const val RELOAD = "/api/v1/operations/reload"
        const val OPERATION = "/api/v1/operations/op"
        const val TIMEOUT_MS = 5_000L
    }
}
