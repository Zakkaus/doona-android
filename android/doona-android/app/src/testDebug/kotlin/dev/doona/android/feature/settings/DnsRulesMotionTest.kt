package dev.doona.android.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvListEdit
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.feature.policies.RvNativeRuleAt
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.policy.RvNativeSample
import dev.doona.android.prototype.rv.rvChange
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvCount
import dev.doona.android.prototype.rv.rvText
import dev.doona.android.prototype.rv.rvWaited
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * DNS 規則's and a DNS rule's transitions on a clock the test drives (m-20, m-31): the first read lands on the page that
 * waited for it, the statements and the form fading in under the same title; the servers an upstream picks from fold
 * in and out when 動作 changes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class DnsRulesMotionTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun theListsFadeInOnThePageThatWaited() {
        var lists by mutableStateOf<RvDnsLists?>(null)
        compose.rvContent(dark = false) { RvDnsRulesPage(lists, onBack = {}, edit = RvListEdit({}, {})) }
        val page = titleId(RULES_TITLE)
        val first = RvNativeSample.dnsLists.query.first().source!!
        assertEquals("the sections' titles stand before the read", 1, compose.rvCount(QUERIES))
        assertEquals("before the read no statement is drawn", 0, compose.rvCount(first))
        compose.rvWaited()
        compose.mainClock.autoAdvance = false
        compose.rvChange { lists = RvNativeSample.dnsLists }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(RvMotion.HERO_FADE_MS / 2L)
        assertTrue("half way the statements fade in", compose.rvCount(first) >= 1)
        compose.mainClock.advanceTimeBy(RvMotion.HERO_FADE_MS.toLong())
        assertEquals("on the page that waited", page, titleId(RULES_TITLE))
    }

    @Test
    fun theFormFadesInUnderTheTitleThatWaited() {
        var draft by mutableStateOf<RvDnsRuleDraft?>(null)
        compose.rvContent(dark = false) { RvDnsRuleEditPage(draft, { draft = it }, RvNativeSample.upstreams, RvNativeRuleAt(0, 0), {}, {}, {}, list = RvDnsList.Query) }
        val page = titleId(QUERY_TITLE)
        assertEquals("before the read there is no form", 0, compose.rvCount(ACTION))
        compose.rvWaited()
        compose.mainClock.autoAdvance = false
        compose.rvChange { draft = RvNativeSample.dnsAsIs }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(RvMotion.HERO_FADE_MS / 2L)
        assertEquals("half way the form fades in", 1, compose.rvCount(ACTION))
        compose.mainClock.advanceTimeBy(RvMotion.HERO_FADE_MS.toLong())
        assertEquals("under the title that waited", page, titleId(QUERY_TITLE))
    }

    @Test
    fun theServersFoldWithTheAction() {
        var draft by mutableStateOf<RvDnsRuleDraft?>(RvNativeSample.dnsQuery)
        compose.rvContent(dark = false) { RvDnsRuleEditPage(draft, { draft = it }, RvNativeSample.upstreams, RvNativeRuleAt(0, 0), {}, {}, {}) }
        val listed = compose.rvCount(SERVERS)
        compose.mainClock.autoAdvance = false
        compose.rvChange { draft = RvNativeSample.dnsQuery.copy(action = RvDnsAction.AsIs) }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals("the servers fold away rather than vanish", listed, compose.rvCount(SERVERS))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        // 動作's slider keeps its own DNS 伺服器.
        assertEquals("until they have gone", listed - 1, compose.rvCount(SERVERS))
    }

    @Test
    fun anUpstreamActionWithNoServerHoldsApplyBack() {
        val draft = RvNativeSample.dnsQuery.copy(action = RvDnsAction.Upstream, upstream = null)
        compose.rvContent(dark = false) { RvDnsRuleEditPage(draft, {}, emptyList(), RvNativeRuleAt(0, 0), {}, {}, {}) }
        compose.onNodeWithText(NO_SERVER).assertExists()
        compose.onNodeWithText(APPLY).assertIsNotEnabled()
    }

    @Test
    fun aServerThatIsGoneAsksForAChoiceAndHoldsApplyBack() {
        val draft = RvNativeSample.dnsQuery.copy(upstream = "gone")
        compose.rvContent(dark = false) { RvDnsRuleEditPage(draft, {}, RvNativeSample.upstreams, RvNativeRuleAt(0, 0), {}, {}, {}) }
        compose.onNodeWithText("請先選擇 DNS 伺服器").assertExists()
        compose.onNodeWithText(APPLY).assertIsNotEnabled()
    }

    @Test
    fun aRunningWriteTurnsTheWholeFormOffAndSaysWhy() {
        compose.rvContent(dark = false) { RvDnsRuleEditPage(RvNativeSample.dnsQuery, {}, RvNativeSample.upstreams, RvNativeRuleAt(1, 2), {}, {}, {}, busy = true) }
        compose.onNodeWithText(rvText(R.string.rv_reason_busy)).assertExists()
        // 依據's slider, 動作's, a server, 刪除規則 and 位置.
        val controls = listOf(
            rvText(R.string.rv_policy_match_keyword),
            rvText(rvDnsActionLabel(RvDnsList.Query, RvDnsAction.Reject)),
            RvNativeSample.upstreams.last().name,
            rvText(R.string.rv_rule_edit_delete),
            rvText(R.string.rv_rule_edit_move_down),
        )
        controls.forEach { name ->
            compose.onAllNodes(hasText(name)).onFirst().assertExists()
            compose.onAllNodes(hasText(name) and hasClickAction() and isEnabled()).assertCountEquals(0)
        }
    }

    private fun titleId(title: String) = compose.onAllNodesWithText(title)[0].fetchSemanticsNode().id

    private companion object {
        const val RULES_TITLE = "DNS 規則"
        const val QUERIES = "DNS 查詢規則"
        const val QUERY_TITLE = "編輯 DNS 查詢規則"
        const val ACTION = "動作"
        const val SERVERS = "DNS 伺服器"
        const val APPLY = "套用"
        const val NO_SERVER = "沒有可指定的 DNS 伺服器。請到 DNS 伺服器新增。"
    }
}
