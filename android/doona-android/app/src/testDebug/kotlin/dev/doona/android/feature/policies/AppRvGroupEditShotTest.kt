package dev.doona.android.feature.policies

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.doona.android.R
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.policy.RV_NEW_GROUP
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvRowRules
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.testing.drawFully
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The group editor as the app draws it (goldens `app-rv-group-edit-*`): the RV sample's 串流 group (g-Streaming, a
 * selector with 全部不可用時 直連) over honk's native API: 名稱 and 成員 opening the file, 策略's five policies, and
 * 選項; 全部不可用時 opens its picker.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class AppRvGroupEditShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    @Config(qualifiers = TALL)
    fun editLight() = shot("group-edit", dark = false) { Page() }

    @Test
    @Config(qualifiers = TALL)
    fun editDark() = shot("group-edit", dark = true) { Page() }

    /** Where honk takes the name, the members and the exit, they change in place. */
    @Test
    @Config(qualifiers = TALL)
    fun writableLight() = shot("group-edit-writable", dark = false) { Page(writable = true) }

    @Test
    fun finalPickerLight() = shot("group-edit-final", dark = false, then = {
        compose.onNode(hasText(text(R.string.rv_group_edit_final)), useUnmergedTree = true).performClick()
    }) { Page() }

    @Test fun noMemberLight() = compose.rvShot("group-new-no-member", dark = false) { New() }

    @Test fun noMemberDark() = compose.rvShot("group-new-no-member", dark = true) { New() }

    @Test fun noMemberFs200() = compose.rvShot("group-new-no-member", dark = false, fontScale = RV_FS200) { New() }

    /** 新增群組 says over 新增 that a member is missing once the name is typed, until one is added. */
    @Test
    fun aNamedGroupWithNoMemberSaysWhatIsMissing() {
        var name by mutableStateOf("")
        var members by mutableStateOf(emptyList<RvGroupMember>())
        compose.rvContent(dark = false) { New(name, members) }
        val hint = hasText(text(R.string.rv_group_needs_member))
        compose.onNode(hint).assertDoesNotExist()
        name = "travel"
        compose.onNode(hint).assertIsDisplayed()
        members = listOf(RvGroupMember("g-Proxy", "Proxy", group = true))
        compose.onNode(hint).assertDoesNotExist()
    }

    @Test
    fun addMemberSearchWindowsRowsAndExcludesAnExistingIdAfterARename() {
        val available = List(1_000) { i ->
            val id = "n-0001${(0x938e + i).toString(16)}00000000"
            RvGroupMember(id, "Harbor HK $i", group = false, flag = "HK")
        }
        val member = available.first().copy(name = "Harbor HK before rename")
        var picked = emptyList<String>()
        compose.rvContent(dark = false) { RvGroupMembersPage(available, listOf(member), { picked = it }, onBack = {}) }
        val composed = compose.onAllNodesWithText("Harbor HK ", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("only the rows near the viewport are composed: $composed", composed in 1 until available.size / 2)
        compose.onNodeWithText(available.first().name).assertDoesNotExist()

        val last = available.last()
        compose.onNode(hasSetTextAction()).performTextInput(last.name)
        compose.onNode(hasText(last.name) and !hasSetTextAction()).performClick()
        assertEquals(listOf(member.id, last.id), picked)
    }

    /** Source editing stays available when the group name cannot be changed inline. */
    @Test
    fun editSourceOpensTheGroupsFile() {
        val opened = mutableListOf<String>()
        compose.rvContent(dark = false) { Page(onOpenSource = { opened += it }) }
        compose.onNode(hasText(text(R.string.rv_config_edit_source))).performClick()
        compose.waitForIdle()
        assertEquals(listOf("config.dae"), opened)
    }

    /** honk takes no group with a node's name. */
    @Test
    fun aNodesNameIsTaken() {
        val nodes = HonkFixtures.body("nodes/rv-sample").replace("\"Taipei 01\"", "\"taipei-01\"")
        compose.rvContent(dark = false) { Page(writable = true, nodes = nodes) }
        compose.onNode(hasSetTextAction()).performTextReplacement("taipei-01")
        compose.onNodeWithText(text(R.string.rv_group_name_node_taken), useUnmergedTree = true).assertExists()
    }

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private fun shot(screen: String, dark: Boolean, then: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.rvContent(dark, content = content)
        then()
        compose.waitForIdle()
        compose.drawFully()
        val name = "app-rv-$screen-${if (dark) "dark" else "light"}"
        compose.rvRowRules(name)
        compose.onRoot().captureToImage().asAndroidBitmap().captureRoboImage("$SHOTS/$name.png")
    }

    @Composable
    private fun New(name: String = "travel", members: List<RvGroupMember> = emptyList()) =
        RvGroupEditPage(name, members, RV_NEW_GROUP, RV_NEW_GROUP, {}, {}, {}, {}, {}, onName = {}, available = listOf(RvGroupMember("g-Proxy", "Proxy", group = true)), onMembers = {}, creating = true, canCreate = true)

    @Composable
    private fun Page(onOpenSource: (String) -> Unit = {}, writable: Boolean = false, nodes: String = HonkFixtures.body("nodes/rv-sample")) {
        val vm = remember {
            var group = HonkFixtures.body("groups/rv-sample-g-Streaming").replace("\"final_outbound\": null", "\"final_outbound\": \"direct\"")
            if (writable) group = group.replace("\"mutable_config\": [", "\"mutable_config\": [\"name\", \"member_ids\", \"exit\", ")
            val honk = PolicyHonkFixtures.rvSample().apply {
                on("GET", "/api/v1/groups/g-Streaming", 200, group)
                on("GET", "/api/v1/nodes", 200, nodes)
            }
            GroupEditViewModel(honk, "g-Streaming", io = Dispatchers.Unconfined)
        }
        // A picker is a page of its own over the editor, as the app pushes it.
        var picking by remember { mutableStateOf<RvGroupOption?>(null) }
        picking?.let { GroupOptionRoute(vm, null, it, onBack = { picking = null }) }
            ?: GroupEditRoute(vm, onBack = {}, onOpenSource = onOpenSource, onPick = { picking = it })
    }

    private companion object {
        val SHOTS: String = System.getProperty("doona.shots") ?: "src/test/screenshots"
        const val TALL = "+h1600dp"
    }
}
