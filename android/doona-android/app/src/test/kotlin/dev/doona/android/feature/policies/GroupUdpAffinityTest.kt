package dev.doona.android.feature.policies

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.GroupCapabilities
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.HonkGroupConfig
import dev.doona.android.honk.HonkGroupOptions
import dev.doona.android.honk.HonkGroupPolicy
import dev.doona.android.honk.NativeGroupConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/** The group editor's UDP 跟隨 TCP switch, as the user taps it, and what 套用 then sends honk. */
@RunWith(AndroidJUnit4::class)
class GroupUdpAffinityTest {
    @get:Rule
    val compose = createComposeRule()

    private val honk = FakeHonk().apply {
        on("PATCH", "/api/v1/groups/group-proxy/config", 202, HonkFixtures.body("group-config/patch-queued"))
        on("GET", "/api/v1/operations/op-01HZX4K8WA", 200, HonkFixtures.body("operations/reload-complete"))
    }
    private var read by mutableStateOf(config())
    private var draft by mutableStateOf(read)

    private fun config(kind: String = "urltest", affinity: Boolean? = null, writable: List<String> = listOf("tcp_udp_affinity")) = HonkGroupConfig(
        HonkGroupPolicy(kind, kind),
        HonkGroupOptions(null, null, tcpUdpAffinity = affinity),
        "17",
        "proxy",
        GroupCapabilities(canSelect = false, canOverride = false, mutableConfig = writable),
    )

    private fun show() = compose.setContent {
        RvTheme(rvSystemScheme(false), dark = false) {
            RvGroupEditPage("proxy", emptyList(), read, draft, { draft = it }, {}, {}, {}, {})
        }
    }

    private val title = RuntimeEnvironment.getApplication().getString(R.string.rv_group_edit_udp_affinity)

    private fun row() = compose.onNodeWithText(title)

    private fun tap() {
        row().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun apply() = runBlocking { NativeGroupConfig(honk).write("group-proxy", read, draft) }

    @Test
    fun offPatchesFalse() {
        show()
        row().assertIsOn()
        tap()
        row().assertIsOff()
        apply()
        val expected = """[{"op":"test","path":"/config/tcp_udp_affinity","value":null},{"op":"replace","path":"/config/tcp_udp_affinity","value":false}]"""
        assertEquals(expected, honk.calls.single { it.method == "PATCH" }.body)
    }

    @Test
    fun offThenOnLeavesWhatWasReadAndSendsNothing() {
        show()
        for (affinity in listOf(null, true)) {
            read = config(affinity = affinity)
            draft = read
            compose.waitForIdle()
            tap()
            tap()
            row().assertIsOn()
            assertEquals(read, draft)
            apply()
        }
        assertTrue(honk.calls.isEmpty())
    }

    @Test
    fun onOverAReadThatWasOffWritesTrue() {
        read = config(affinity = false)
        draft = read
        show()
        row().assertIsOff()
        tap()
        assertEquals(true, draft.config.tcpUdpAffinity)
    }

    @Test
    fun theRowIsShownOnlyWhereHonkTakesTheFieldAndThePolicyHeedsIt() {
        show()
        for (kind in listOf("urltest", "fallback", "score", "selector", "loadbalance")) {
            draft = config(kind)
            compose.waitForIdle()
            if (kind == "selector" || kind == "loadbalance") row().assertDoesNotExist() else row().assertExists()
        }
        read = config(writable = listOf("exit"))
        draft = read
        compose.waitForIdle()
        row().assertDoesNotExist()
    }
}
