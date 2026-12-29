package dev.doona.android.feature.diagnostics

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.app.ActivityKey
import dev.doona.android.app.DiagPageKey
import dev.doona.android.app.DnsCacheEntryKey
import dev.doona.android.app.DnsRecordKey
import dev.doona.android.app.RvNavHost
import dev.doona.android.app.SettingsKey
import dev.doona.android.app.pop
import dev.doona.android.app.push
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * DNS 記錄's record as a step of the list (m-05): it reads only the pages the list holds, so back, or a back cancelled
 * half way, finds the list with every page it loaded and no read again; restored without them, it gives way to the
 * list. Then the page's read (m-22): a failure after an answer fades to the failure in the same page, which keeps its
 * back and 重試, and 重試 brings the list back.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagStepTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val honk = FakeHonk().apply {
        on("GET", FIRST, 200, page("c1", "a.example"))
        on("GET", "$FIRST&cursor=c1", 200, page(null, "b.example"))
    }
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var stack: MutableList<NavKey>
    private lateinit var back: OnBackPressedDispatcher

    private fun start(vararg keys: NavKey, api: NativeApi = honk) {
        val nav = DiagNav(onPage = {}, onFlow = {}, onFlowMap = {}, onRecording = {}, onDnsRecord = { stack.push(DnsRecordKey(it)) }, onDnsCacheEntry = { domain, type -> stack.push(DnsCacheEntryKey(domain, type)) }, onConnection = {}, onAddRule = {}, onDnsConfig = {})
        compose.setContent {
            RvTheme(rvSystemScheme(false), false) {
                val backStack = rememberNavBackStack(*keys)
                stack = backStack
                back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                RvNavHost(backStack, Modifier.fillMaxSize()) {
                    entry<ActivityKey> { BasicText("activity") }
                    entry<SettingsKey> { BasicText("settings") }
                    entry<DiagPageKey> { key -> DiagPageRoute(api, RvDiagPageKind.valueOf(key.page), nav, onBack = { backStack.pop(key) }) }
                    entry<DnsRecordKey> { key -> DnsRecordRoute(honk, key.index, nav, onBack = { backStack.pop(key) }) }
                    entry<DnsCacheEntryKey> { key -> DnsCacheEntryRoute(api, key.domain, key.type, onBack = { backStack.pop(key) }) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    /** Waits for honk's answer, which comes on another thread. */
    private fun await(text: String) = compose.waitUntil(TIMEOUT_MS) { shown(text) > 0 }

    private fun firstReads() = honk.calls.count { it.path == FIRST }

    private fun frames(n: Int) = repeat(n) {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    @Test
    fun backFromARecordEvenCancelledHalfWayKeepsTheListAndItsLoadedPages() {
        start(ActivityKey, LOG)
        await("a.example")
        compose.onNodeWithText(context.getString(R.string.rv_diag_load_older_records)).performScrollTo().performClick()
        await("b.example")
        compose.onNodeWithText("b.example").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ActivityKey, LOG, DnsRecordKey(1)), stack.toList())
        assertEquals("the record of the page loaded later opens", 1, shown(context.getString(R.string.rv_report_device)))

        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            back.dispatchOnBackStarted(BackEventCompat(EDGE_X, EDGE_Y, 0f, BackEventCompat.EDGE_LEFT))
            back.dispatchOnBackProgressed(BackEventCompat(EDGE_X * 2, EDGE_Y, HALF, BackEventCompat.EDGE_LEFT))
        }
        frames(PIPELINE_FRAMES + 2)
        assertEquals("the list under shows both pages while the finger is down", 1, shown("a.example"))
        compose.runOnIdle { back.dispatchOnBackCancelled() }
        frames(SETTLE_FRAMES)
        compose.mainClock.autoAdvance = true
        assertEquals("the cancelled back keeps the record", listOf(ActivityKey, LOG, DnsRecordKey(1)), stack.toList())
        assertEquals(1, shown(context.getString(R.string.rv_report_device)))

        compose.runOnIdle { back.onBackPressed() }
        compose.waitForIdle()
        assertEquals(listOf(ActivityKey, LOG), stack.toList())
        assertEquals("both pages are still there", 1, shown("a.example"))
        assertEquals(1, shown("b.example"))
        assertEquals("and the list did not read again", 1, firstReads())
    }

    @Test
    fun aRecordRestoredWithoutItsPagesGivesWayToTheList() {
        start(ActivityKey, LOG, DnsRecordKey(5))
        compose.waitUntil(TIMEOUT_MS) { stack.toList() == listOf(ActivityKey, LOG) }
        await("a.example")
        assertEquals(0, shown(context.getString(R.string.rv_report_device)))
    }

    @Test
    fun aFailureAfterAnAnswerFadesToItsNoticeInThePageAndRetryBringsTheListBack() {
        honk.on("GET", "$FIRST&cursor=c1", 410, """{"error":{"code":"snapshot_expired","message":"m"}}""")
        start(ActivityKey, LOG)
        await("a.example")
        compose.onNodeWithText(context.getString(R.string.rv_diag_load_older_records)).performScrollTo().performClick()
        // The cursor expired: 重試 reads the list again from the newest, which now fails for a reason that does not
        // pass (a passing one, such as 503, keeps the list under its notice: diagAnswer).
        await(context.getString(R.string.rv_retry))
        honk.on("GET", FIRST, 400, """{"error":{"code":"invalid_request","message":"m"}}""")
        compose.onNodeWithText(context.getString(R.string.rv_retry)).performClick()
        compose.waitUntil(TIMEOUT_MS) { shown("a.example") == 0 }
        assertEquals("the same page, with its notice and 重試", listOf(ActivityKey, LOG), stack.toList())
        assertEquals(1, shown(context.getString(R.string.rv_diag_read_failed)))

        honk.on("GET", FIRST, 200, page(null, "c.example"))
        compose.onNodeWithText(context.getString(R.string.rv_retry)).performClick()
        await("c.example")
        assertEquals(0, shown(context.getString(R.string.rv_diag_read_failed)))
    }

    /** c-01: a 重試 that reads the list again with fewer pages than it showed folds the later pages away. */
    @Test
    fun aRetryThatReadsFewerPagesFoldsTheLaterOnesAway() {
        honk.on("GET", "$FIRST&cursor=c1", 200, page("c2", "b.example"))
        honk.on("GET", "$FIRST&cursor=c2", 410, """{"error":{"code":"snapshot_expired","message":"m"}}""")
        start(ActivityKey, LOG)
        await("a.example")
        compose.onNodeWithText(context.getString(R.string.rv_diag_load_older_records)).performScrollTo().performClick()
        await("b.example")
        // The next cursor expired: 重試 reads the list again from the newest, one page where two stood.
        compose.onNodeWithText(context.getString(R.string.rv_diag_load_older_records)).performScrollTo().performClick()
        await(context.getString(R.string.rv_retry))
        honk.on("GET", FIRST, 200, page("c1", "c.example"))
        compose.onNodeWithText(context.getString(R.string.rv_retry)).performClick()
        await("c.example")
        compose.waitUntil(TIMEOUT_MS) { shown("b.example") == 0 }
        assertEquals(listOf(ActivityKey, LOG), stack.toList())
    }

    /** c-06: back from another page reads the list again, as a page coming back did; back from its own record does not. */
    @Test
    fun backFromAnotherPageReadsAgainButBackFromARecordDoesNot() {
        start(ActivityKey, LOG)
        await("a.example")
        compose.onNodeWithText("a.example").performClick()
        compose.waitForIdle()
        compose.runOnIdle { back.onBackPressed() }
        compose.waitForIdle()
        assertEquals("a record's back reads nothing", 1, firstReads())

        honk.on("GET", FIRST, 200, page(null, "d.example"))
        compose.runOnIdle { stack.push(SettingsKey) }
        compose.waitForIdle()
        compose.runOnIdle { back.onBackPressed() }
        await("d.example")
        assertEquals(listOf(ActivityKey, LOG), stack.toList())
        assertEquals("another page's back reads once", 2, firstReads())
    }

    @Test
    fun anEmptyLogUpdatesInFrontAndStopsInTheBackground() {
        honk.on("GET", FIRST, 200, """{"total":0,"records":[]}""")
        honk.on("GET", "/api/v1/runtime/settings", 200, """{"recording":{"dns_log":{"mode":"auto","active":true}}}""")
        start(ActivityKey, LOG)
        await(context.getString(R.string.rv_diag_dns_no_records))

        honk.on("GET", FIRST, 200, page(null, "new.example"))
        compose.mainClock.advanceTimeBy(REFRESH_WINDOW_MS)
        await("new.example")

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val reads = firstReads()
        honk.on("GET", FIRST, 200, page(null, "resumed.example"))
        compose.mainClock.advanceTimeBy(REFRESH_WINDOW_MS)
        assertEquals(reads, firstReads())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("resumed.example")
    }

    @Test
    fun statisticsPickUpQueriesRecordedAfterThePageOpens() {
        honk.on("GET", FIRST, 404, """{"error":{"code":"capability_not_supported","message":"DNS recording is disabled"}}""")
        honk.on("GET", "/api/v1/x-honk/dns/stats", 200, HonkFixtures.body("dns-stats/running"))
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsStats.name))
        await(context.getString(R.string.rv_diag_dns_unrecorded))
        await(context.getString(R.string.rv_diag_stats_no_latency))
        compose.onNode(hasText("P95") and hasText("—")).assertExists()
        assertEquals(1, shown(context.getString(R.string.rv_diag_outcomes)))

        honk.on("GET", FIRST, 200, page(null, "sample.example"))
        compose.mainClock.advanceTimeBy(REFRESH_WINDOW_MS)
        await("sample.example")
        compose.onNode(hasText("P95") and hasText(context.getString(R.string.rv_diag_ms, 38))).assertExists()
    }

    @Test
    fun aFailedRefreshOfTheStatisticsSaysSoOverTheNumbersKept() {
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsStats.name))
        await("a.example")
        honk.on("GET", FIRST, 503, """{"error":{"code":"unavailable","message":"m"}}""")
        compose.mainClock.advanceTimeBy(REFRESH_WINDOW_MS)
        await(context.getString(R.string.rv_diag_read_failed))
        assertEquals(1, shown("a.example"))
    }

    /** honk counts an outcome for a cache hit too, so the hits are no meter beside the outcomes, only the rate. */
    @Test
    fun cacheHitsAreNotCountedAgainAmongTheOutcomes() {
        honk.on("GET", "/api/v1/x-honk/dns/stats", 200, HonkFixtures.body("dns-stats/running"))
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsStats.name))
        await(context.getString(R.string.rv_diag_outcomes))
        assertEquals("the fixture's 1200 hits", 0, shown("1,200"))
    }

    /**
     * A cache entry's details are its name and type's alone, and one gone by now shows no old facts; a refused 刪除 says so
     * and stays, an accepted one goes back to the list read again.
     */
    @Test
    fun aCacheEntryShowsItsRecordsAndIsDeletedByNameAndType() {
        val list = "/api/v1/dns/cache?limit=1000&include_expired=true"
        val selector = "/api/v1/dns/cache?name=a.example.&type=A"
        honk.on("GET", "/api/v1/capabilities", 200, """{"resources":{"dns_cache":{"read":true,"delete_name":true}}}""")
        val detail = "$list&detail=full&name=a.example.&type=A"
        val empty = """{"coverage":{"positive":true,"negative":true,"persistent":false},"entries":[],"next_cursor":null}"""
        honk.on("GET", list, 200, cache(""))
        honk.on("GET", detail, 200, empty)
        // honk's list loses the entry only once a DELETE it accepts arrives.
        val api = object : NativeApi by honk {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>) =
                honk.call(method, path, body, headers).also { if (method == "DELETE" && it.status == 200) honk.on("GET", list, 200, empty) }
        }
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsCache.name), api = api)
        await("a.example")
        compose.onNodeWithText("a.example.").performClick()
        await(context.getString(R.string.rv_reason_not_found))
        val delete = context.getString(R.string.rv_diag_delete_cache_entry)
        assertEquals(0, shown(context.getString(R.string.rv_diag_expiry)) + shown(delete))
        compose.runOnIdle { back.onBackPressed() }
        compose.waitForIdle()

        honk.on("GET", detail, 200, cache(""","resolver":"alidns","answers":[{"name":"a.example.","type":"A","ttl":60,"data":"192.0.2.1"}]"""))
        honk.on("DELETE", selector, 503, """{"error":{"code":"unavailable","message":"m"}}""")
        compose.onNodeWithText("a.example.").performClick()
        await("192.0.2.1")
        assertEquals(1, shown("alidns"))

        compose.onNodeWithText(delete).performScrollTo().performClick()
        await(context.getString(R.string.rv_diag_flush_failed))
        assertEquals(DnsCacheEntryKey("a.example.", "A"), stack.last())

        honk.on("DELETE", selector, 200, """{"matched":1,"deleted":1}""")
        compose.onNodeWithText(delete).performScrollTo().performClick()
        // The answer comes back on the main looper, which only the semantics read idles, so it goes first.
        compose.waitUntil(TIMEOUT_MS) { shown("a.example") == 0 && stack.size == 2 }
        assertEquals(listOf(selector, selector), honk.calls.filter { it.method == "DELETE" }.map { it.path })
        assertEquals(emptyList<String>(), honk.calls.map { it.path }.filter { it.startsWith("/api/v1/dns/query") })
    }

    /** DNS 查詢 keeps the type and upstream picked in their sheets, and asks honk for them. */
    @Test
    fun theTypeAndUpstreamPickedInTheirSheetsAreAsked() {
        val upstream = """{"name":"alidns","scheme":"udp","host":"223.5.5.5","port":53,"path_present":false,"source":null}"""
        honk.on("GET", "/api/v1/capabilities", 200, """{"resources":{"dns_query":{"record_types":["A","MX"]}}}""")
        honk.on("GET", "/api/v1/x-honk/dns/upstreams", 200, """{"generation_id":"g","upstreams":[$upstream]}""")
        honk.on("POST", "/api/v1/dns/query?detail=full", 200, """{"results":[]}""")
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsQuery.name))
        val byRule = context.getString(R.string.rv_diag_by_rule)
        await(byRule)

        compose.onNodeWithText(context.getString(R.string.rv_diag_type)).performClick()
        compose.onNodeWithText("MX").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(byRule).performClick()
        compose.onNodeWithText("alidns").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.rv_rule_edit_domain)).performTextInput("a.example")
        compose.onNodeWithText(context.getString(R.string.rv_diag_query)).performClick()
        compose.waitUntil(TIMEOUT_MS) { honk.calls.any { it.method == "POST" } }
        assertEquals("""{"domain":"a.example","type":["MX"],"upstream":"alidns","cache_mode":"normal"}""", honk.calls.last { it.method == "POST" }.body)
    }

    /** A picked upstream honk lists no more stays on its row and is still the one asked. */
    @Test
    fun aPickedUpstreamNoLongerListedIsStillShownAndAsked() {
        honk.on("GET", UPSTREAMS, 200, upstreams("alidns"))
        honk.on("POST", QUERY, 200, """{"results":[]}""")
        val nav = DiagNav(onPage = {}, onFlow = {}, onFlowMap = {}, onRecording = {}, onDnsRecord = {}, onDnsCacheEntry = { _, _ -> }, onConnection = {}, onAddRule = {}, onDnsConfig = {})
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RvTheme(rvSystemScheme(false), false) { DiagPageRoute(honk, RvDiagPageKind.DnsQuery, nav, onBack = {}) }
        }
        val byRule = context.getString(R.string.rv_diag_by_rule)
        await(byRule)
        compose.onNodeWithText(byRule).performClick()
        compose.onNodeWithText("alidns").performClick()
        compose.waitForIdle()

        // A rotation keeps the pick and reads the choices again.
        honk.on("GET", UPSTREAMS, 200, upstreams())
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(TIMEOUT_MS) { honk.calls.count { it.path == UPSTREAMS } == 2 }
        assertEquals(1, shown("alidns"))
        ask("a.example")
        compose.waitUntil(TIMEOUT_MS) { honk.calls.any { it.method == "POST" } }
        assertEquals("""{"domain":"a.example","type":["A","AAAA"],"upstream":"alidns","cache_mode":"normal"}""", honk.calls.last { it.method == "POST" }.body)
    }

    /** The choices are read again as a query's outcome changes, and a read that fails keeps the lists shown. */
    @Test
    fun theChoicesAreReadAgainAsTheOutcomeChangesAndAFailedReadKeepsThem() {
        val down = """{"error":{"code":"unavailable","message":"m"}}"""
        honk.on("GET", UPSTREAMS, 503, down)
        honk.on("POST", QUERY, 200, answer("192.0.2.1"))
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsQuery.name))
        compose.waitUntil(TIMEOUT_MS) { honk.calls.any { it.path == UPSTREAMS } }

        honk.on("GET", UPSTREAMS, 200, upstreams("alidns"))
        ask("a.example")
        await(context.getString(R.string.rv_diag_by_rule))

        honk.on("GET", UPSTREAMS, 503, down)
        honk.on("POST", QUERY, 400, """{"error":{"code":"invalid_request","message":"m"}}""")
        val reads = honk.calls.count { it.path == UPSTREAMS }
        compose.onNodeWithText(context.getString(R.string.rv_diag_query)).performClick()
        await(context.getString(R.string.rv_diag_query_failed))
        compose.waitUntil(TIMEOUT_MS) { honk.calls.count { it.path == UPSTREAMS } > reads }
        compose.waitForIdle()
        assertEquals(1, shown(context.getString(R.string.rv_diag_by_rule)))
    }

    /** 重試 asks the failed query again; once the form asks something else, the failure and its 重試 are gone. */
    @Test
    fun aFailedQueryIsRetriedOnlyWhileTheFormStillAsksIt() {
        honk.on("POST", QUERY, 400, """{"error":{"code":"invalid_request","message":"m"}}""")
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsQuery.name))
        ask("a.example")
        await(context.getString(R.string.rv_diag_query_failed))
        compose.onNodeWithText(context.getString(R.string.rv_retry)).performClick()
        compose.waitUntil(TIMEOUT_MS) { honk.calls.count { it.method == "POST" } == 2 }
        val asked = honk.calls.filter { it.method == "POST" }.map { it.body }
        assertEquals(asked[0], asked[1])
        compose.onNodeWithText("a.example").performTextClearance()
        compose.waitForIdle()
        assertEquals(0, shown(context.getString(R.string.rv_diag_query_failed)))
    }

    /** A rotation keeps a query under way, which is not sent again, and then its answer. */
    @Test
    fun aRotationKeepsTheRunningQueryAndItsAnswer() {
        honk.on("POST", QUERY, 200, answer("192.0.2.1"))
        val release = CountDownLatch(1)
        val api = object : NativeApi by honk {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>) =
                honk.call(method, path, body, headers).also { if (method == "POST") release.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        }
        val nav = DiagNav(onPage = {}, onFlow = {}, onFlowMap = {}, onRecording = {}, onDnsRecord = {}, onDnsCacheEntry = { _, _ -> }, onConnection = {}, onAddRule = {}, onDnsConfig = {})
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RvTheme(rvSystemScheme(false), false) { DiagPageRoute(api, RvDiagPageKind.DnsQuery, nav, onBack = {}) }
        }
        ask("a.example")
        compose.waitUntil(TIMEOUT_MS) { honk.calls.any { it.method == "POST" } }

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(context.getString(R.string.rv_diag_query)).performClick()
        compose.waitForIdle()
        release.countDown()
        await("192.0.2.1")
        assertEquals(1, honk.calls.count { it.method == "POST" })

        restoration.emulateSavedInstanceStateRestore()
        assertEquals(1, shown("192.0.2.1"))
    }

    /** An answer's data, however long, is shown whole. */
    @Test
    fun aLongAnswerIsShownWhole() {
        val data = "v=DKIM1; k=rsa; p=" + "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8A".repeat(12)
        honk.on("POST", QUERY, 200, answer(data))
        start(ActivityKey, DiagPageKey(RvDiagPageKind.DnsQuery.name))
        ask("a.example")
        await(data)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(data, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
    }

    private fun ask(domain: String) {
        compose.onNodeWithText(context.getString(R.string.rv_rule_edit_domain)).performTextInput(domain)
        compose.onNodeWithText(context.getString(R.string.rv_diag_query)).performClick()
    }

    private fun upstreams(vararg names: String) = names.joinToString(",", """{"generation_id":"g","upstreams":[""", "]}") {
        """{"name":"$it","scheme":"udp","host":"223.5.5.5","port":53,"path_present":false,"source":null}"""
    }

    private fun answer(data: String) =
        """{"results":[{"type":"TXT","cached":false,"route":{"source":"dns.routing","rule":null},"status":"NOERROR","elapsed_ms":1,""" +
            """"question":{"name":"a.example.","type":"TXT"},"answers":[{"name":"a.example.","type":"TXT","ttl":60,"data":"$data"}]}]}"""

    private fun cache(details: String) =
        """{"coverage":{"positive":true,"negative":true,"persistent":false},"next_cursor":null,"entries":[{"domain":"a.example.","type":"A","status":"NOERROR",""" +
            """"expires_at":"2999-01-01T00:00:00Z","stale_until":null$details}]}"""

    private fun page(next: String?, name: String): String {
        val record = """{"id":"$name","observed_at":"2026-08-15T09:59:59Z","question":{"name":"$name","type":"A"},"status":"NOERROR",""" +
            """"cached":false,"upstream":"primary","route":{"source":"dns.routing","rule":null},"elapsed_ms":38,"answers":[]}"""
        return """{"observed_at":"2026-08-15T10:00:00Z","total":2,"next_cursor":${next?.let { "\"$it\"" } ?: "null"},"records":[$record]}"""
    }

    private companion object {
        const val FIRST = "/api/v1/dns/log?limit=200"
        const val UPSTREAMS = "/api/v1/x-honk/dns/upstreams"
        const val QUERY = "/api/v1/dns/query?detail=full"
        val LOG = DiagPageKey(RvDiagPageKind.DnsLog.name)
        const val TIMEOUT_MS = 5_000L
        const val REFRESH_WINDOW_MS = 6_000L

        // Frames before a move starts, and enough for any move to end; a swipe from the left edge, half way.
        const val PIPELINE_FRAMES = 3
        const val SETTLE_FRAMES = 30
        const val EDGE_X = 4f
        const val EDGE_Y = 800f
        const val HALF = 0.5f
    }
}
