package dev.doona.android.honk

import dev.doona.android.engine.EngineException
import dev.doona.android.feature.model.RvRecorder
import dev.doona.android.feature.model.RvRecorderKind
import dev.doona.android.feature.model.RvRecording
import dev.doona.android.feature.model.RvRecordingLimit
import dev.doona.android.feature.model.RvRecordingMode
import dev.doona.android.feature.model.RvRecordingWrite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RecordingSettingsTest {
    private val api = SettingsHonk.running()
    private val honk = NativeSettings(api)

    @Test
    fun theRecordersAndTheirLimitsAreReadFromTheRuntimeSettings() {
        val idle = RvRecorder(allowed = true, mode = RvRecordingMode.Auto, active = false, records = 0)

        assertEquals(RvRecording(idle.copy(records = 10000), idle.copy(records = 4096), idle.copy(records = 2048), 300), honk.recording())
    }

    @Test
    fun aWriteSendsOnlyItsFieldAndReturnsWhatHonkReplies() {
        api.now("PATCH", SETTINGS, 200, SettingsHonk.RUNTIME_SETTINGS.replace("\"max_flows\": 10000", "\"max_flows\": 256"))
        val writes = listOf(
            RvRecordingWrite.Mode(RvRecorderKind.Flows, RvRecordingMode.On),
            RvRecordingWrite.Mode(RvRecorderKind.Logs, RvRecordingMode.Off),
            RvRecordingWrite.Mode(RvRecorderKind.Dns, RvRecordingMode.Auto),
            RvRecordingWrite.Limit(RvRecordingLimit.FlowRecords, 256),
            RvRecordingWrite.Limit(RvRecordingLimit.Retention, 60),
            RvRecordingWrite.Limit(RvRecordingLimit.LogRecords, 128),
            RvRecordingWrite.Limit(RvRecordingLimit.DnsRecords, 512),
        )

        val replies = writes.map(honk::setRecording)

        assertEquals(
            listOf(
                """{"record_flows":"on"}""",
                """{"record_logs":"off"}""",
                """{"record_dns_log":"auto"}""",
                """{"flows":{"max_flows":256}}""",
                """{"flows":{"retention_seconds":60}}""",
                """{"log":{"buffered_records":128}}""",
                """{"dns_log":{"max_records":512}}""",
            ),
            api.calls.map { it.body },
        )
        assertEquals(256, replies.first().flows.records)
    }

    @Test
    fun aRefusedWriteThrows() {
        api.now("PATCH", SETTINGS, 422, "")

        assertThrows(EngineException::class.java) { honk.setRecording(RvRecordingWrite.Mode(RvRecorderKind.Dns, RvRecordingMode.On)) }
    }

    private companion object {
        const val SETTINGS = "/api/v1/runtime/settings"
    }
}
