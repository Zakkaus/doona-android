package dev.doona.android.feature.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvFootnoted
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSettingsCard
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvSwitchRow
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.text

/**
 * 日誌檢視 (doona web's 日誌, `GET /logs`): the chips pick the lowest level shown and a target, each
 * shown while the records have a choice. 日誌時間分布 gives the stream's state, the [level] honk records from (日誌等級)
 * and the web's level map in figures: the records of each level and the busiest minute. Each record is its level's glyph, its message (with
 * its typed fields), and its time, level and target under it; a gap in the stream is a row of its own. With no record
 * yet, a caption says the stream waits for one. 暫停, 匯出, 清空 and 記錄設定 stay disabled. Without [records] (null)
 * the stream is not connected and a caption says so; [banner] says why.
 */
@Composable
internal fun RvLogsScreen(records: List<RvLogRecord>?, onBack: () -> Unit, onRecording: () -> Unit, banner: RvNotice? = null, level: RvLevel = RvLevel.Info, unrecorded: Boolean = false) {
    val format = rememberRvFormat()
    val levelName = stringResource(level.label)
    var lowest by rememberSaveable { mutableStateOf<RvLevel?>(null) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    val held = records.orEmpty().filter { !it.gap && it.level <= level }
    val present = held.map { it.level }.distinct().sorted()
    // A picked value stays listed once no record has it, so its chip keeps its name.
    val levels = (present + listOfNotNull(lowest)).distinct().sorted().filter { it != level }.map { it to stringResource(R.string.rv_diag_level_and_above, stringResource(it.label)) }
    val targets = (held.mapNotNull { it.target } + listOfNotNull(target)).distinct().sorted().map { it to it }
    val threshold = minOf(lowest ?: level, level)
    RvDiagPage(
        stringResource(R.string.rv_diag_logs),
        onBack,
        control = rvDiagChips(
            rvDiagPick(stringResource(R.string.rv_diag_level_and_above, levelName), levels, lowest, R.drawable.rv_sym_info, shown = present.size > 1 || lowest != null) { lowest = it },
            rvDiagPick(stringResource(R.string.rv_diag_all_targets), targets, target, R.drawable.rv_sym_account_tree) { target = it },
        ),
    ) {
        RvBannerSlot(banner)
        if (records == null) {
            RvGutter {
                RvStreamOff()
                LogActions(onRecording)
            }
            return@RvDiagPage
        }
        val visible = records.filter { it.gap || (it.level <= threshold && (target == null || it.target == target)) }
        val logged = visible.filterNot { it.gap }
        val counts = logged.groupingBy { it.level }.eachCount()
        val peak = logged.groupingBy { it.atEpochMs / MINUTE_MS }.eachCount().entries
            .maxWithOrNull(compareBy<Map.Entry<Long, Int>> { it.value }.thenByDescending { it.key })?.key
        RvDiagSection(stringResource(R.string.rv_diag_log_activity), first = true)
        RvGutter {
            RvCard {
                RvStatRow(stringResource(R.string.rv_diag_state), stringResource(if (unrecorded) R.string.rv_diag_recording_idle else R.string.rv_diag_streaming))
                RvStatRow(stringResource(R.string.rv_settings_log_level), stringResource(R.string.rv_diag_level_and_above, levelName))
                RvLevel.entries.filter { it <= threshold }.forEach { shown ->
                    val n = counts[shown] ?: 0
                    RvStatRow(stringResource(shown.label), pluralStringResource(R.plurals.rv_diag_n_records, n, n))
                }
                RvStatRow(stringResource(R.string.rv_diag_busiest), peak?.let { "${format.time(it * MINUTE_MS)}–${format.time((it + 1) * MINUTE_MS)}" } ?: RV_NO_VALUE)
            }
        }
        RvDiagSection(stringResource(R.string.rv_diag_records))
        RvGutter {
            if (visible.isEmpty() && held.isNotEmpty()) {
                RvNoMatches()
            } else if (held.isEmpty() && unrecorded) {
                RvUnrecorded(R.string.rv_diag_logs_unrecorded)
            } else if (visible.isEmpty()) {
                RvEmptyCaption(stringResource(R.string.rv_diag_no_new_records), stringResource(R.string.rv_diag_no_new_records_caption, levelName))
            } else {
                RvCard {
                    visible.forEach { r ->
                        if (r.gap) {
                            RvRow({ RvIconDisc(R.drawable.rv_sym_wifi_off) }, stringResource(R.string.rv_diag_logs_lost_records_from_the_disconnection), null)
                        } else {
                            RvRow(
                                { RvIconDisc(r.level.glyph) },
                                buildString {
                                    // honk-gap:log-bodies: honk sends a placeholder for a message it has not audited
                                    append(r.message)
                                    r.fields?.forEach { (key, value) -> append(" $key=$value") }
                                },
                                listOfNotNull(format.clock(r.atEpochMs), stringResource(r.level.label), r.target).joinToString(SEPARATOR),
                                titleKeepWords = false,
                                subtitleKeepWords = false,
                            )
                        }
                    }
                }
            }
            LogActions(onRecording)
        }
    }
}

/** 日誌's actions: those on the records, which doona cannot run yet, and 記錄設定. */
@Composable
private fun LogActions(onRecording: () -> Unit) = RvSettingsCard {
    RvSwitchRow(R.drawable.rv_sym_schedule, stringResource(R.string.rv_diag_pause), false, onChange = null)
    RvDiagNavRow(R.drawable.rv_sym_download, stringResource(R.string.rv_config_export_confirm), stringResource(R.string.rv_diag_export_unavailable), onClick = null)
    RvDiagNavRow(R.drawable.rv_sym_delete, stringResource(R.string.rv_diag_clear), onClick = null)
    RvDiagNavRow(R.drawable.rv_sym_settings, stringResource(R.string.rv_diag_recording_settings), onClick = onRecording)
}

/**
 * 事件 (doona web's 事件, `GET /events`): the chip picks one kind (by default all but 運作狀態更新), shown while the
 * events have two. Each event is its summary over its kind, with its time; neighbouring losses of flow records for one
 * reason are one row with their count. Under the list a footnote says how many events the page keeps, whether the VPN is [connected] (else [off]) and
 * that the stream can resume. 匯出 JSON stays disabled and says why. Without [events] (null) the stream is not connected and a caption
 * says so; [banner] says why.
 */
@Composable
internal fun RvEventsScreen(events: List<RvEvent>?, connected: Boolean, onBack: () -> Unit, banner: RvNotice? = null, off: Int = R.string.status_stopped) {
    val format = rememberRvFormat()
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val kinds = (events.orEmpty().mapNotNull { (it.kind as? RvLabel.Res)?.id } + listOfNotNull(picked)).distinct().map { it to stringResource(it) }
    RvDiagPage(
        stringResource(R.string.rv_diag_events),
        onBack,
        control = rvDiagChips(rvDiagPick(stringResource(R.string.rv_diag_without_runtime_updates), kinds, picked, R.drawable.rv_sym_info) { picked = it }),
    ) {
        RvGutter(banner = banner) {
            if (events != null) {
                val state = stringResource(if (connected) R.string.backend_connected else off)
                RvFootnoted(stringResource(R.string.rv_diag_events_caption, EVENT_LIMIT, state)) {
                    val shown = rvCollapsed(events.filter { picked == null || (it.kind as? RvLabel.Res)?.id == picked })
                    when {
                        shown.isNotEmpty() -> RvCard {
                            shown.forEach { e ->
                                val kind = if (e.repeats > 1) stringResource(R.string.rv_diag_event_repeats, e.kind.text(), e.repeats) else e.kind.text()
                                RvRow(null, e.summary.text(), kind + SEPARATOR + format.clock(e.atEpochMs), titleKeepWords = false, subtitleKeepWords = false)
                            }
                        }

                        events.isNotEmpty() -> RvNoMatches()

                        else -> RvNoRecords()
                    }
                }
            } else {
                RvStreamOff()
            }
            RvCard { RvDiagNavRow(R.drawable.rv_sym_download, stringResource(R.string.rv_diag_export_json), stringResource(R.string.rv_diag_export_unavailable), onClick = null) }
        }
    }
}

/** The events the page keeps, newest first, as doona web keeps them. */
internal const val EVENT_LIMIT = 50

private const val MINUTE_MS = 60_000L
