package dev.doona.android.feature.settings

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import dev.doona.android.R
import dev.doona.android.feature.model.RvDnsServer
import dev.doona.android.feature.policies.readDns
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvCount
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 自訂 and 新增伺服器 say at once what honk would refuse, and take the keyboard's Done only while 儲存 or 新增 is on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class InputErrorsTest {
    @get:Rule
    val compose = createComposeRule()

    /** A server 自訂 can write, so only the typed address decides 儲存. */
    private val server = runBlocking { readDns(api = PolicyHonkFixtures.rvSample()) }

    @Test
    fun customSaysAtOnceThatAnAddressIsWrongAndSaveIsOff() {
        compose.rvContent(dark = false) { RvDnsCustomSheet(DnsUiState(server, customOpen = true, customText = "1.1.1"), {}, {}, {}) }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_settings_dns_custom_invalid)))
        compose.onNodeWithText(rvText(R.string.rv_save)).assertIsNotEnabled()
    }

    @Test
    fun customWrongAddressLight() = compose.rvShot("dns-custom-wrong", dark = false, windows = true) { RvDnsCustomSheet(DnsUiState(server, customOpen = true, customText = "1.1.1"), {}, {}, {}) }

    @Test
    fun customWithAGoodAddressSaysNothingAndSavesOn() {
        compose.rvContent(dark = false) { RvDnsCustomSheet(DnsUiState(server, customOpen = true, customText = "1.1.1.1"), {}, {}, {}) }
        assertEquals(0, compose.rvCount(rvText(R.string.rv_settings_dns_custom_invalid)))
        compose.onNodeWithText(rvText(R.string.rv_save)).assertIsEnabled()
    }

    @Test
    fun customWithNoServerToChangeSaysWhyAndKeepsCancel() {
        compose.rvContent(dark = false) { RvDnsCustomSheet(DnsUiState(null, customOpen = true, customText = "1.1.1.1"), {}, {}, {}) }
        compose.onNodeWithText(rvText(R.string.rv_save)).assertIsNotEnabled()
        compose.onNodeWithText(rvText(R.string.rv_cancel)).assertIsEnabled()
        assertEquals(1, compose.rvCount(rvText(R.string.rv_settings_dns_custom_no_server)))
    }

    @Test
    fun aSavingCustomSheetShowsCancelOffAndSaysWhy() {
        compose.rvContent(dark = false) { RvDnsCustomSheet(DnsUiState(server, customOpen = true, customText = "1.1.1.1", savingCustom = true), {}, {}, {}) }
        compose.onNodeWithText(rvText(R.string.rv_cancel)).assertIsNotEnabled()
        assertEquals(1, compose.rvCount(rvText(R.string.rv_settings_dns_custom_saving)))
    }

    @Test
    fun doneOnTheAddressCreatesTheServerWhenAddIsOn() {
        val created = mutableListOf<RvDnsServer>()
        compose.rvContent(dark = false) { RvDnsServersPage(emptyList(), onBack = {}, adding = RvDnsServer("office", "1.1.1.1"), onCreate = { created += it }) }
        compose.onNodeWithText(rvText(R.string.rv_list_add)).assertIsEnabled()
        compose.onNodeWithText("1.1.1.1").performImeAction()
        assertEquals(listOf(RvDnsServer("office", "udp://1.1.1.1:53")), created)
    }

    @Test
    fun doneOnAWrongAddressCreatesNothing() {
        val created = mutableListOf<RvDnsServer>()
        compose.rvContent(dark = false) { RvDnsServersPage(emptyList(), onBack = {}, adding = RvDnsServer("office", "1.1.1"), onCreate = { created += it }) }
        compose.onNodeWithText(rvText(R.string.rv_list_add)).assertIsNotEnabled()
        compose.onNodeWithText("1.1.1").performImeAction()
        assertEquals(emptyList<RvDnsServer>(), created)
    }
}
