package dev.doona.android.feature.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvListEdit
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.feature.model.RvDnsServer
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The custom row of 更新間隔 and DNS, and the name field of 新增伺服器, as the phone shows them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h891dp-notnight-xxhdpi")
class SettingsRowsTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a custom update interval is the selected 自訂 row with its hours`() {
        compose.setContent { Themed { RvIntervalScreen(5, SUBSCRIPTION_INTERVAL_HOURS, {}, {}) } }
        val hours = context.resources.getQuantityString(R.plurals.rv_interval_hours, 5, 5)
        compose.onNode(isSelected() and hasText(context.getString(R.string.rv_settings_dns_custom), substring = true)).assertIsDisplayed()
        compose.onNode(hasText(hours, substring = true)).assertIsDisplayed()
    }

    @Test
    fun `a preset interval leaves 自訂 unselected`() {
        compose.setContent { Themed { RvIntervalScreen(6, SUBSCRIPTION_INTERVAL_HOURS, {}, {}) } }
        compose.onAllNodes(isSelected() and hasText(context.getString(R.string.rv_settings_dns_custom), substring = true)).assertCountEquals(0)
    }

    @Test
    fun `a custom DNS upstream is the selected 自訂 row with its address`() {
        compose.setContent { Themed { RvDnsScreen(null, {}, {}, {}, {}, {}, custom = "2001:4860:4860::8888") } }
        compose.onNode(isSelected() and hasText("2001:4860:4860::8888", substring = true)).assertIsDisplayed()
    }

    @Test
    fun `a server name honk does not take is refused under the name field`() {
        compose.setContent {
            Themed { RvDnsServersPage(emptyList(), {}, edit = RvListEdit({}, {}), adding = RvDnsServer("a b", "9.9.9.11")) }
        }
        compose.onNodeWithText(context.getString(R.string.rv_dns_server_name_bad)).assertIsDisplayed()
    }

    @Test
    fun `a plain server name raises no error`() {
        compose.setContent {
            Themed { RvDnsServersPage(emptyList(), {}, edit = RvListEdit({}, {}), adding = RvDnsServer("a-b_1", "9.9.9.11")) }
        }
        compose.onAllNodesWithText(context.getString(R.string.rv_dns_server_name_bad)).assertCountEquals(0)
    }

    @Composable
    private fun Themed(content: @Composable () -> Unit) = RvTheme(rvSystemScheme(false), false, content)
}
