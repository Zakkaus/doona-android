package dev.doona.android.feature.diagnostics

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.data.settings.LogLevelController
import dev.doona.android.data.settings.NativeLogLevel
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.engine.Status
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeSettings
import dev.doona.android.honk.NativeStream
import dev.doona.android.honk.NativeStreamItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/** 流量記錄 and 日誌檢視 with nothing to show say so when honk's recorder is off, not merely inactive. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "zh-rTW-w412dp-h891dp-notnight-xxhdpi")
class DiagUnrecordedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val nav = DiagNav(onPage = {}, onFlow = {}, onFlowMap = {}, onRecording = {}, onDnsRecord = {}, onDnsCacheEntry = { _, _ -> }, onConnection = {}, onAddRule = {}, onDnsConfig = {})

    @After
    fun stop() = scope.cancel()

    @Test
    fun flowsNotRecordedSaySo() {
        val honk = honk("off")
        show { DiagPageRoute(honk, RvDiagPageKind.Flows, nav, onBack = {}) }
        await(R.string.rv_diag_flows_unrecorded)
        assertEquals(0, shown(R.string.rv_diag_empty))
    }

    @Test
    fun automaticFlowRecordingNotActiveIsNotOff() {
        val honk = honk("auto")
        show { DiagPageRoute(honk, RvDiagPageKind.Flows, nav, onBack = {}) }
        await(R.string.rv_diag_empty)
        assertEquals(0, shown(R.string.rv_diag_flows_unrecorded))
    }

    @Test
    fun logsNotRecordedSaySo() {
        logs("off")
        await(R.string.rv_diag_logs_unrecorded)
        assertEquals(1, shown(R.string.rv_diag_recording_idle))
        assertEquals(0, shown(R.string.rv_diag_streaming))
    }

    /** Switching the recorder off ends the stream, which leaves a gap and no record. */
    @Test
    fun aGapAloneStillSaysLogsAreNotRecorded() {
        show { RvLogsScreen(listOf(RvLogRecord(0, RvLevel.Info, null, "", gap = true)), {}, {}, unrecorded = true) }
        assertEquals(1, shown(R.string.rv_diag_logs_unrecorded))
        assertEquals(0, shown(R.string.rv_diag_logs_lost_records_from_the_disconnection))
        // The disabled 匯出 row says why, and only of its own export.
        assertEquals(1, compose.onAllNodesWithText("doona 尚未支援這項匯出").fetchSemanticsNodes().size)
    }

    @Test
    fun automaticLogRecordingNotActiveIsNotOff() {
        val honk = logs("auto")
        compose.waitUntil(TIMEOUT_MS) { honk.calls.isNotEmpty() }
        await(R.string.rv_diag_no_new_records)
        assertEquals(1, shown(R.string.rv_diag_streaming))
        assertEquals(0, shown(R.string.rv_diag_logs_unrecorded))
    }

    /** An activated configuration may have changed the level behind the app. */
    @Test
    fun logsReadTheLevelOnEntryAndFollowIt() {
        val level = MutableStateFlow(RvLogLevel.Info)
        val paths = CopyOnWriteArrayList<String>()
        logs("auto", level, paths) { level.value = RvLogLevel.Debug }
        compose.waitUntil(TIMEOUT_MS) { "/api/v1/logs?level=debug" in paths }
    }

    /** `trace` has no name on the level page, and 日誌檢視 still asks honk for its records. */
    @Test
    fun logsAtTraceAskForTrace() {
        val engine = FakeHonk().apply { on("GET", "/api/v1/runtime/settings", 200, """{"log":{"level":"trace","level_version":null}}""") }
        val levels = LogLevelController(NativeLogLevel(NativeSettings(engine), Dispatchers.Unconfined), scope) { 0 }
        val paths = CopyOnWriteArrayList<String>()
        logs("auto", levels.level, paths, levels.traced) { levels.refresh() }
        compose.waitUntil(TIMEOUT_MS) { "/api/v1/logs?level=trace" in paths }
    }

    private fun logs(
        mode: String,
        level: StateFlow<RvLogLevel> = MutableStateFlow(RvLogLevel.Info),
        paths: MutableList<String> = mutableListOf(),
        traced: StateFlow<Boolean> = MutableStateFlow(false),
        refresh: () -> Unit = {},
    ): FakeHonk {
        val honk = honk(mode)
        // A log stream honk accepts and sends nothing on.
        val api = object : NativeApi by honk {
            override fun stream(path: String, lastEventId: String?): NativeStream = object : NativeStream {
                private val closed = CountDownLatch(1)

                init {
                    paths += path
                }

                override fun next(): NativeStreamItem? {
                    closed.await()
                    return null
                }

                override fun close() = closed.countDown()
            }
        }
        val streams = DiagStreams(api, scope, level, MutableStateFlow<Status>(Status.Running(0)), LocalNetworkAccess { true }, flowOf(null), refresh, traced)
        show { LogsRoute(api, streams, nav, onBack = {}) }
        return honk
    }

    /** honk with no flows, and both recorders in [mode], recording nothing now. */
    private fun honk(mode: String) = FakeHonk().apply {
        val recorder = """{"allowed":true,"mode":"$mode","active":false}"""
        on("GET", "/api/v1/runtime/settings", 200, """{"recording":{"flows":$recorder,"logs":$recorder}}""")
        on("GET", "/api/v1/flows?limit=1000&detail=full", 200, """{"flows":[],"coverage":{},"next_cursor":null}""")
        on("GET", "/api/v1/nodes", 200, """{"nodes":[]}""")
    }

    private fun show(page: @Composable () -> Unit) = compose.setContent { RvTheme(rvSystemScheme(false), false, page) }

    private fun shown(id: Int) = compose.onAllNodesWithText(context.getString(id)).fetchSemanticsNodes().size

    private fun await(id: Int) = compose.waitUntil(TIMEOUT_MS) { shown(id) > 0 }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
