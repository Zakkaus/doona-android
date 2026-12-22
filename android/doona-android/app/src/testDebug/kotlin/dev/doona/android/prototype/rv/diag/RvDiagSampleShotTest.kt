package dev.doona.android.prototype.rv.diag

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import dev.doona.android.R
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.diagnostics.RvDnsCacheScreen
import dev.doona.android.feature.diagnostics.RvEventsScreen
import dev.doona.android.feature.diagnostics.RvFlow
import dev.doona.android.feature.diagnostics.RvFlowMap
import dev.doona.android.feature.diagnostics.RvFlowMapScreen
import dev.doona.android.feature.diagnostics.RvFlowState
import dev.doona.android.feature.diagnostics.RvFlowStep
import dev.doona.android.feature.diagnostics.RvLevel
import dev.doona.android.feature.diagnostics.RvLogRecord
import dev.doona.android.feature.diagnostics.RvLogsScreen
import dev.doona.android.feature.diagnostics.failureNotice
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.data.RV_NOW
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvShot
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * The samples of the diagnostic pages (q-diag-pages), each a whole page: `proto-rv-diag-<screen>-<light|dark|en|fs200>`
 * for 流量記錄 (`flows`), a flow (`flow`), 流量路徑 (`flows-map`), DNS 查詢 (`dns-query`), DNS 快取 (`dns-cache`),
 * DNS 記錄 (`dns-log`), a DNS record (`dns-record`), DNS 統計 (`dns-stats`), 日誌檢視 (`logs`), 事件 (`events`) and
 * 總覽 (`overview`). Each
 * window is as tall as its page, so the golden holds all of it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvDiagSampleShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    @Config(qualifiers = "+h1581dp")
    fun flowsLight() = compose.rvShot("diag-flows", dark = false, before = { assertWhole() }) { RvFlowsSample() }

    @Test
    @Config(qualifiers = "+h1581dp")
    fun flowsDark() = compose.rvShot("diag-flows", dark = true, before = { assertWhole() }) { RvFlowsSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h1572dp-notnight-xhdpi")
    fun flowsEn() = compose.rvShot("diag-flows", dark = false, english = true, before = { assertWhole() }) { RvFlowsSample() }

    @Test
    @Config(qualifiers = "+h2607dp")
    fun flowsFs200() = compose.rvShot("diag-flows", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvFlowsSample() }

    @Test
    @Config(qualifiers = "+h2584dp")
    fun flowLight() = compose.rvShot("diag-flow", dark = false, before = { assertWhole() }) { RvFlowDetailSample() }

    @Test
    @Config(qualifiers = "+h2584dp")
    fun flowDark() = compose.rvShot("diag-flow", dark = true, before = { assertWhole() }) { RvFlowDetailSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h2631dp-notnight-xhdpi")
    fun flowEn() = compose.rvShot("diag-flow", dark = false, english = true, before = { assertWhole() }) { RvFlowDetailSample() }

    @Test
    @Config(qualifiers = "+h3682dp")
    fun flowFs200() = compose.rvShot("diag-flow", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvFlowDetailSample() }

    @Test
    @Config(qualifiers = "+h1790dp")
    fun flowsMapLight() = compose.rvShot("diag-flows-map", dark = false, before = { assertWhole() }) { RvFlowMapSample() }

    @Test
    @Config(qualifiers = "+h1790dp")
    fun flowsMapDark() = compose.rvShot("diag-flows-map", dark = true, before = { assertWhole() }) { RvFlowMapSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h1834dp-notnight-xhdpi")
    fun flowsMapEn() = compose.rvShot("diag-flows-map", dark = false, english = true, before = { assertWhole() }) { RvFlowMapSample() }

    @Test
    @Config(qualifiers = "+h2997dp")
    fun flowsMapFs200() = compose.rvShot("diag-flows-map", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvFlowMapSample() }

    @Test
    @Config(qualifiers = "+h2250dp")
    fun dnsQueryLight() = compose.rvShot("diag-dns-query", dark = false, before = { assertWhole() }) { RvDnsQuerySample() }

    @Test
    @Config(qualifiers = "+h2250dp")
    fun dnsQueryDark() = compose.rvShot("diag-dns-query", dark = true, before = { assertWhole() }) { RvDnsQuerySample() }

    @Test
    @Config(qualifiers = "en-w412dp-h2250dp-notnight-xhdpi")
    fun dnsQueryEn() = compose.rvShot("diag-dns-query", dark = false, english = true, before = { assertWhole() }) { RvDnsQuerySample() }

    @Test
    @Config(qualifiers = "+h2950dp")
    fun dnsQueryFs200() = compose.rvShot("diag-dns-query", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsQuerySample() }

    @Test
    @Config(qualifiers = "+h1063dp")
    fun dnsCacheLight() = compose.rvShot("diag-dns-cache", dark = false, before = { assertWhole() }) { RvDnsCacheSample() }

    @Test
    @Config(qualifiers = "+h1063dp")
    fun dnsCacheDark() = compose.rvShot("diag-dns-cache", dark = true, before = { assertWhole() }) { RvDnsCacheSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h1057dp-notnight-xhdpi")
    fun dnsCacheEn() = compose.rvShot("diag-dns-cache", dark = false, english = true, before = { assertWhole() }) { RvDnsCacheSample() }

    @Test
    @Config(qualifiers = "+h1986dp")
    fun dnsCacheFs200() = compose.rvShot("diag-dns-cache", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsCacheSample() }

    @Test
    @Config(qualifiers = "+h1165dp")
    fun dnsLogLight() = compose.rvShot("diag-dns-log", dark = false, before = { assertWhole() }) { RvDnsLogSample() }

    @Test
    @Config(qualifiers = "+h1165dp")
    fun dnsLogDark() = compose.rvShot("diag-dns-log", dark = true, before = { assertWhole() }) { RvDnsLogSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h1147dp-notnight-xhdpi")
    fun dnsLogEn() = compose.rvShot("diag-dns-log", dark = false, english = true, before = { assertWhole() }) { RvDnsLogSample() }

    /** DNS 記錄 read again while honk is busy: the records read before stay under the read's failure and 重試 (first screen). */
    @Test
    fun dnsLogReadFailedLight() =
        compose.rvShot("diag-dns-log-read-failed", dark = false) { RvDnsLogSample(banner = failureNotice(R.string.rv_diag_read_failed, ErrorCode.Busy, {})) }

    @Test
    fun dnsLogEmptyLight() = emptyDnsLog(dark = false)

    @Test
    fun dnsLogEmptyDark() = emptyDnsLog(dark = true)

    @Test
    @Config(qualifiers = "en-w412dp-h915dp-notnight-xhdpi")
    fun dnsLogEmptyEn() = emptyDnsLog(dark = false, english = true)

    @Test
    fun dnsLogEmptyFs200() = emptyDnsLog(dark = false, fontScale = RV_FS200)

    private fun emptyDnsLog(dark: Boolean, english: Boolean = false, fontScale: Float = 1f) =
        compose.rvShot("diag-dns-log-empty", dark, before = { assertWhole() }, english = english, fontScale = fontScale) { RvDnsLogSample(records = emptyList()) }

    @Test
    fun dnsLogUnrecordedLight() = compose.rvShot("diag-dns-log-unrecorded", dark = false, before = { assertWhole() }) { RvDnsLogUnrecordedSample() }

    @Test
    fun dnsLogUnrecordedDark() = compose.rvShot("diag-dns-log-unrecorded", dark = true, before = { assertWhole() }) { RvDnsLogUnrecordedSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp-notnight-xhdpi")
    fun dnsLogUnrecordedEn() = compose.rvShot("diag-dns-log-unrecorded", dark = false, english = true, before = { assertWhole() }) { RvDnsLogUnrecordedSample() }

    @Test
    fun dnsLogUnrecordedFs200() = compose.rvShot("diag-dns-log-unrecorded", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsLogUnrecordedSample() }

    @Test
    @Config(qualifiers = "+h1300dp")
    fun dnsStatsUnrecordedLight() =
        compose.rvShot("diag-dns-stats-unrecorded", dark = false, before = { assertWhole() }) { RvDnsStatsSample(records = emptyList(), unrecorded = true) }

    @Test
    @Config(qualifiers = "+h1300dp")
    fun dnsStatsUnrecordedDark() =
        compose.rvShot("diag-dns-stats-unrecorded", dark = true, before = { assertWhole() }) { RvDnsStatsSample(records = emptyList(), unrecorded = true) }

    @Test
    @Config(qualifiers = "en-w412dp-h1300dp-notnight-xhdpi")
    fun dnsStatsUnrecordedEn() =
        compose.rvShot("diag-dns-stats-unrecorded", dark = false, english = true, before = { assertWhole() }) { RvDnsStatsSample(records = emptyList(), unrecorded = true) }

    @Test
    @Config(qualifiers = "+h1760dp")
    fun dnsStatsUnrecordedFs200() =
        compose.rvShot("diag-dns-stats-unrecorded", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsStatsSample(records = emptyList(), unrecorded = true) }

    @Test
    @Config(qualifiers = "+h2085dp")
    fun dnsLogFs200() = compose.rvShot("diag-dns-log", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsLogSample() }

    @Test
    @Config(qualifiers = "+h1163dp")
    fun dnsRecordLight() = compose.rvShot("diag-dns-record", dark = false, before = {
        onNode(hasText("路由來源") and hasText("DNS 路由規則")).assertExists()
        onNode(hasText("路由規則") and hasText("—")).assertExists()
        assertWhole()
    }) { RvDnsRecordSample() }

    @Test
    @Config(qualifiers = "+h1163dp")
    fun dnsRecordDark() = compose.rvShot("diag-dns-record", dark = true, before = { assertWhole() }) { RvDnsRecordSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h1158dp-notnight-xhdpi")
    fun dnsRecordEn() = compose.rvShot("diag-dns-record", dark = false, english = true, before = { assertWhole() }) { RvDnsRecordSample() }

    @Test
    @Config(qualifiers = "+h1565dp")
    fun dnsRecordFs200() = compose.rvShot("diag-dns-record", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsRecordSample() }

    @Test
    @Config(qualifiers = "+h2293dp")
    fun dnsStatsLight() = compose.rvShot("diag-dns-stats", dark = false, before = { assertWhole() }) { RvDnsStatsSample() }

    @Test
    @Config(qualifiers = "+h2293dp")
    fun dnsStatsDark() = compose.rvShot("diag-dns-stats", dark = true, before = { assertWhole() }) { RvDnsStatsSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h2323dp-notnight-xhdpi")
    fun dnsStatsEn() = compose.rvShot("diag-dns-stats", dark = false, english = true, before = { assertWhole() }) { RvDnsStatsSample() }

    @Test
    @Config(qualifiers = "+h3190dp")
    fun dnsStatsFs200() = compose.rvShot("diag-dns-stats", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvDnsStatsSample() }

    @Test
    @Config(qualifiers = "+h1852dp")
    fun logsLight() = compose.rvShot("diag-logs", dark = false, before = { assertWhole() }) { RvLogsSample() }

    @Test
    fun busiestMinuteUsesLocalTime() {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+08:00")) // Utc restores the previous zone after the test.
        compose.rvContent(dark = false) { RvLogsSample() }
        compose.onNodeWithText("18:21–18:22", useUnmergedTree = true).assertExists()
    }

    @Test
    fun logRowsRenderTypedFields() {
        val info = RvLogRecord(RV_NOW, RvLevel.Info, "honk_core::control::runtime", "Publishing accepted subscription body", buildJsonObject { put("nodes", 48) })
        val debug = RvLogRecord(RV_NOW, RvLevel.Debug, null, "Debug-only record")
        compose.rvContent(dark = false) { RvLogsSample(RvDiagData.logs + info + debug) }
        compose.onNodeWithText(debug.message, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Publishing accepted subscription body nodes=48", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Standalone DNS listener started native_withheld_fields=true tcp=false udp=true", useUnmergedTree = true).assertExists()
    }

    @Test
    fun dnsStatisticsUseTheLoadedRecords() {
        compose.rvContent(dark = false) { RvDnsStatsSample() }
        compose.onNode(hasText("延遲與排行：8 / 8 筆記錄")).assertExists()
        compose.onNode(hasText("快取命中率") and hasText("62%")).assertExists()
        compose.onNode(hasText("P95") and hasText("5,000 毫秒")).assertExists()
    }

    @Test
    fun cacheHitsDoNotCountAsLatencySamples() {
        compose.rvContent(dark = false) { RvDnsStatsSample(records = RvDiagData.dnsLog.filter { it.cached }) }
        compose.onNode(hasText("快取命中率") and hasText("62%")).assertExists()
        compose.onNode(hasText("中位數") and hasText("—")).assertExists()
        compose.onNode(hasText("P95") and hasText("—")).assertExists()
        compose.onNodeWithText("DNS 日誌未包含上游查詢的延遲資料。", useUnmergedTree = true).assertExists()
    }

    @Test
    fun timeoutDoesNotReplaceAnotherQueryTypesAnswer() {
        compose.rvContent(dark = false) { RvDnsQuerySample() }
        compose.onNodeWithText("A / AAAA", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("142.250.196.206", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("www.youtube.com. AAAA", useUnmergedTree = true, ignoreCase = true).assertExists()
        compose.onAllNodesWithText("TIMEOUT", useUnmergedTree = true).onFirst().assertExists()
        compose.onAllNodes(hasText("路由來源") and hasText("DNS 路由規則")).assertCountEquals(2)
        compose.onAllNodes(hasText("路由規則") and hasText("—")).assertCountEquals(2)
        compose.onAllNodesWithText("新增規則", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("檢視快取", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun anEmptyFlowListSaysSo() = saysEmpty { RvFlowsSample(emptyList()) }

    @Test
    fun anEmptyFlowMapSaysSoWithNoSectionTitle() {
        saysEmpty { RvFlowMapScreen(RvFlowMap(emptyList(), emptyList(), emptyList(), emptyList()), 0, byDevice = false, onByDevice = {}, onBack = {}) }
        compose.onNodeWithText("出站", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun anEmptyEventListSaysSo() = saysEmpty { RvEventsSample(emptyList()) }

    @Test
    fun anEmptyDnsCacheSaysSo() = saysEmpty { RvDnsCacheScreen(emptyList(), 0, banner = null, clearing = false, onClear = {}, onBack = {}) }

    @Test
    fun aDnsCacheThatCouldNotBeReadIsNotCalledEmpty() {
        compose.rvContent(dark = false) { RvDnsCacheScreen(emptyList(), null, banner = null, clearing = false, onClear = {}, onBack = {}) }
        compose.onNodeWithText("尚無記錄", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun saysEmpty(page: @Composable () -> Unit) {
        compose.rvContent(dark = false, content = page)
        compose.onNodeWithText("尚無記錄", useUnmergedTree = true).assertExists()
    }

    @Test
    fun logsAndEventsSayTheSameWithoutTheirStream() {
        var logs by mutableStateOf(true)
        compose.rvContent(dark = false) { if (logs) RvLogsScreen(null, onBack = {}, onRecording = {}) else RvEventsScreen(null, connected = false, onBack = {}) }
        compose.onNodeWithText("即時串流尚未連線", useUnmergedTree = true).assertExists()
        logs = false
        compose.onNodeWithText("即時串流尚未連線", useUnmergedTree = true).assertExists()
    }

    @Test
    fun observedFlowListDoesNotInventARoute() {
        val flow = RvFlow("id", "example.org", 443, "Chrome", "com.android.chrome", false, null, null, RvFlowState.Observed, RV_NOW)
        compose.rvContent(dark = false) { RvFlowsSample(listOf(flow)) }
        compose.onNodeWithText("已觀測", useUnmergedTree = true).assertExists()
        // The subtitle is the app alone, with no outbound after it.
        compose.onNodeWithText("Chrome", useUnmergedTree = true).assertExists()
    }

    @Test
    fun observedFlowHasNoInventedNodeAndKeepsIndependentStepTimes() {
        val steps = listOf(0L to 48_306L, 0L to null, null to 0L).map { (at, elapsed) -> RvFlowStep(RvLabel.Text("Stage"), at, elapsed, emptyList()) }
        val flow = RvFlow("id", "example.org", 443, "Chrome", "com.android.chrome", false, null, null, RvFlowState.Observed, RV_NOW, steps = steps)
        compose.rvContent(dark = false) { RvFlowDetailSample(flow) }
        compose.onNodeWithText("已觀測", useUnmergedTree = true).assertExists()
        compose.onNode(hasText("節點") and hasText("—")).assertExists()
        compose.onNodeWithText("00:00:00 / 48,306 微秒", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("00:00:00 / —", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("— / 0 微秒", useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = "+h1852dp")
    fun logsDark() = compose.rvShot("diag-logs", dark = true, before = { assertWhole() }) { RvLogsSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h1848dp-notnight-xhdpi")
    fun logsEn() = compose.rvShot("diag-logs", dark = false, english = true, before = { assertWhole() }) { RvLogsSample() }

    @Test
    @Config(qualifiers = "+h2909dp")
    fun logsFs200() = compose.rvShot("diag-logs", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvLogsSample() }

    @Test
    @Config(qualifiers = "+h934dp")
    fun eventsLight() = compose.rvShot("diag-events", dark = false, before = { assertWhole() }) { RvEventsSample() }

    @Test
    @Config(qualifiers = "+h934dp")
    fun eventsDark() = compose.rvShot("diag-events", dark = true, before = { assertWhole() }) { RvEventsSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h955dp-notnight-xhdpi")
    fun eventsEn() = compose.rvShot("diag-events", dark = false, english = true, before = { assertWhole() }) { RvEventsSample() }

    @Test
    @Config(qualifiers = "+h1223dp")
    fun eventsFs200() = compose.rvShot("diag-events", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvEventsSample() }

    @Test
    @Config(qualifiers = "+h3785dp")
    fun overviewLight() = compose.rvShot("diag-overview", dark = false, before = { assertWhole() }) { RvOverviewSample() }

    @Test
    @Config(qualifiers = "+h3785dp")
    fun overviewDark() = compose.rvShot("diag-overview", dark = true, before = { assertWhole() }) { RvOverviewSample() }

    @Test
    @Config(qualifiers = "en-w412dp-h3781dp-notnight-xhdpi")
    fun overviewEn() = compose.rvShot("diag-overview", dark = false, english = true, before = { assertWhole() }) { RvOverviewSample() }

    @Test
    @Config(qualifiers = "+h4606dp")
    fun overviewFs200() = compose.rvShot("diag-overview", dark = false, fontScale = RV_FS200, before = { assertWhole() }) { RvOverviewSample() }

    /** 總覽 with 功能受限 first (`diag-overview-notices`). */
    @Test
    @Config(qualifiers = "+h4154dp")
    fun overviewNoticesLight() = overviewNotices(dark = false)

    @Test
    @Config(qualifiers = "+h4154dp")
    fun overviewNoticesDark() = overviewNotices(dark = true)

    @Test
    @Config(qualifiers = "en-w412dp-h4221dp-notnight-xhdpi")
    fun overviewNoticesEn() = overviewNotices(dark = false, english = true)

    @Test
    @Config(qualifiers = "+h5235dp")
    fun overviewNoticesFs200() = overviewNotices(dark = false, fontScale = RV_FS200)

    private fun overviewNotices(dark: Boolean, english: Boolean = false, fontScale: Float = 1f) =
        compose.rvShot("diag-overview-notices", dark, before = { assertWhole() }, english = english, fontScale = fontScale) {
            RvOverviewSample(RvDiagData.overviewWith(RvDiagData.degradations))
        }
}
