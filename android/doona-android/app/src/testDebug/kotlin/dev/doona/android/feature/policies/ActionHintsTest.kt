package dev.doona.android.feature.policies

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.doona.android.R
import dev.doona.android.honk.HonkGroupConfig
import dev.doona.android.honk.HonkGroupOptions
import dev.doona.android.prototype.rv.policy.RV_NEW_GROUP
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvCount
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A button that is off for a reason the person can mend says it over the button; a typed port out of range, under its field. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class ActionHintsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aPortOutOfRangeSaysSoInTheField() {
        compose.rvContent(dark = false) { RvRouteTracePage(RvTraceQuery("example.com", "70000"), {}, {}) }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_trace_port_bad)))
        compose.onNodeWithText(rvText(R.string.rv_trace_run)).assertIsNotEnabled()
    }

    @Test
    fun portOutOfRangeLight() = compose.rvShot("trace-port-bad", dark = false) { RvRouteTracePage(RvTraceQuery("example.com", "70000"), {}, {}) }

    @Test
    fun aPortInRangeSaysNothing() {
        compose.rvContent(dark = false) { RvRouteTracePage(RvTraceQuery("example.com", "443"), {}, {}) }
        assertEquals(0, compose.rvCount(rvText(R.string.rv_trace_port_bad)))
    }

    @Test
    fun aGroupWithItsMembersAllRemovedSaysAMemberIsNeeded() {
        val read: HonkGroupConfig = RV_NEW_GROUP.copy(revision = "r1", config = HonkGroupOptions(null, null, memberIds = listOf("g-Proxy")))
        val draft = read.copy(config = read.config.copy(memberIds = emptyList()))
        compose.rvContent(dark = false) {
            RvGroupEditPage("travel", emptyList(), read, draft, {}, {}, {}, {}, {}, onName = {}, onMembers = {}, creating = false)
        }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_group_needs_member)))
    }

    @Test
    fun serviceRulesWithNothingTickedSayWhatToDo() {
        compose.rvContent(dark = false) { RvServiceRulesPage(null, emptyMap(), emptySet(), onBack = {}, onApply = {}) }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_service_needs)))
        compose.onNodeWithText(rvText(R.string.rv_service_apply)).assertIsNotEnabled()
    }

    @Test
    fun serviceRulesWithNowhereToSendSayWhy() {
        compose.rvContent(dark = false) { RvServiceRulesPage(null, emptyMap(), setOf("steam"), onBack = {}, onApply = {}, noTarget = true) }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_service_no_group)))
        compose.onNodeWithText(rvText(R.string.rv_service_apply)).assertIsNotEnabled()
    }

    @Test
    fun aTemplatePageWithNoTemplateChosenSaysWhatToDo() {
        compose.rvContent(dark = false) {
            RvTemplatePage(emptyList(), null, null, {}, TemplateOptions(blockAds = false, blockQuic = false), {}, onNext = null, onBack = {}, kinds = emptyMap())
        }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_template_needs)))
    }
}
