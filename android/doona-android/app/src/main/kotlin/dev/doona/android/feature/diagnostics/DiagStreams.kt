package dev.doona.android.feature.diagnostics

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeEvent
import dev.doona.android.honk.StreamCursor
import dev.doona.android.honk.epochMs
import dev.doona.android.honk.events
import dev.doona.android.honk.nativeJson
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** What a stream page shows: its [items], newest first, and [failure] when honk refused the stream (null: it did not). */
internal data class DiagStreamState<T>(val items: List<T> = emptyList(), val failure: ErrorCode? = null)

/**
 * A stream page's items, held by its entry: it follows honk's stream at [path] while the page is in sight ([shown] to
 * [hidden]) and keeps the newest [limit] of what [item] makes of each event, or of the gap (null). Back in sight, the
 * stream resumes after the last event read.
 */
internal class DiagStreamModel<T>(private val api: NativeApi, private val path: String, private val limit: Int, private val item: (NativeEvent?) -> T?) : ViewModel() {
    private val cursor = StreamCursor()
    private val state = MutableStateFlow(DiagStreamState<T>())
    val uiState: StateFlow<DiagStreamState<T>> = state.asStateFlow()
    private var job: Job? = null

    fun shown() {
        if (job == null) follow()
    }

    fun hidden() {
        job?.cancel()
        job = null
    }

    /** 重試 after honk refused the stream. */
    fun retry() {
        hidden()
        follow()
    }

    private fun follow() {
        state.update { it.copy(failure = null) }
        job = viewModelScope.launch {
            api.events(path, cursor)
                .catch { e -> state.update { it.copy(failure = e.errorCode()) } }
                .collect { event -> item(event)?.let { new -> state.update { it.copy(items = (listOf(new) + it.items).take(limit)) } } }
        }
    }

    companion object {
        fun <T> factory(api: NativeApi, path: String, limit: Int, item: (NativeEvent?) -> T?): ViewModelProvider.Factory =
            viewModelFactory { initializer { DiagStreamModel(api, path, limit, item) } }
    }
}

/** 日誌檢視's stream: info and above, as its chip says. */
internal const val LOGS_PATH = "/api/v1/logs?level=info"

/** 事件's stream: every kind; [rvEvent] leaves out 運作狀態更新, as its chip says. */
internal const val EVENTS_PATH = "/api/v1/events"

/** The records 日誌檢視 keeps, newest first. */
internal const val LOG_LIMIT = 200

/** A `log` event as a record, or the gap as its marker; null for anything else, such as `stream.ready`. */
internal fun rvLogRecord(event: NativeEvent?, now: Long = System.currentTimeMillis()): RvLogRecord? {
    if (event == null) return RvLogRecord(now, RvLevel.Info, null, "", gap = true)
    if (event.event != "log") return null
    val data = fields(event) ?: return null
    val level = RvLevel.entries.firstOrNull { it.name.equals(data.text("level"), ignoreCase = true) } ?: return null
    return RvLogRecord(data.time() ?: return null, level, data.text("target"), data.text("message") ?: return null, data["fields"] as? JsonObject)
}

/** An event as 事件 shows it, or the gap as its marker; null for 運作狀態更新 and for what doona does not know. */
internal fun rvEvent(event: NativeEvent?, now: Long = System.currentTimeMillis()): RvEvent? {
    if (event == null) return RvEvent(RvLabel.Res(R.string.rv_diag_events), RvLabel.Res(R.string.rv_diag_events_lost_from_the_disconnection), now)
    val data = fields(event) ?: return null
    fun format(@StringRes id: Int, vararg keys: String) = RvLabel.Format(id, keys.map { data.text(it) ?: RV_NO_VALUE })
    val (kind, summary) = when (event.event) {
        "stream.ready" -> R.string.rv_diag_event_stream_ready to RvLabel.Text(data.text("instance_id") ?: return null)
        "flow.updated" -> R.string.rv_diag_event_flow_updated to format(R.string.rv_diag_event_flow_revision, "resource_id", "revision")
        "flow.gap" -> R.string.rv_diag_event_flow_gap to format(R.string.rv_diag_event_flow_gap_summary, "reason", "dropped_records")
        "operation.updated" -> R.string.rv_diag_event_operation_updated to format(R.string.rv_diag_event_operation_status, "resource_id", "status")
        "generation.changed" -> R.string.rv_diag_configuration_active to format(R.string.rv_diag_event_generation, "previous_generation_id", "generation_id")
        else -> return null
    }
    return RvEvent(RvLabel.Res(kind), summary, data.time() ?: return null)
}

private fun fields(event: NativeEvent): JsonObject? = runCatching { nativeJson.parseToJsonElement(event.data).jsonObject }.getOrNull()

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

/** When honk observed it: `observed_at` for events, `ts` for log records. */
private fun JsonObject.time(): Long? = (text("observed_at") ?: text("ts"))?.let { runCatching { epochMs(it) }.getOrNull() }
