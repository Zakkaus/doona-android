package dev.doona.android.feature.diagnostics

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardHeader
import dev.doona.android.designsystem.rv.RvControlLine
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvNavEnd
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSegmented
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetBody
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.rememberRvLast
import dev.doona.android.designsystem.rv.rvRowPress
import dev.doona.android.feature.model.RvRecorder
import dev.doona.android.feature.model.RvRecorderKind
import dev.doona.android.feature.model.RvRecording
import dev.doona.android.feature.model.RvRecordingLimit
import dev.doona.android.feature.model.RvRecordingMode
import dev.doona.android.feature.model.RvRecordingWrite
import dev.doona.android.feature.settings.RvLogLevel
import java.util.Locale

/**
 * 記錄設定: a card for each of honk's recorders, with whether it records now, its mode and its limits. A limit's row opens
 * the sheet of its choices. A recorder the configuration refuses cannot be turned on, and its limits cannot be changed.
 * While a change is under way ([writing]) every mode, limit and choice waits, and each card says it is being applied.
 */
@Composable
internal fun RvRecordingScreen(
    recording: RvRecording,
    logLevel: RvLogLevel,
    onBack: () -> Unit,
    onWrite: (RvRecordingWrite) -> Unit,
    onLogLevel: () -> Unit,
    banner: RvNotice? = null,
    writing: RvRecordingWrite? = null,
) {
    var picking by rememberSaveable { mutableStateOf<RvRecordingLimit?>(null) }
    val title = stringResource(R.string.rv_diag_recording_settings)
    val help = stringResource(R.string.rv_diag_recording_help)
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    RvScrollPage(title, insets, onBack = onBack) { titleBlock ->
        RvPageHeader(title, titleBlock, insets, caption = { RvCaption(help) })
        RvGutter(banner = banner) {
            val busy = writing != null
            Recorder(RvRecorderKind.Flows, recording.flows, busy, onWrite) {
                Limit(RvRecordingLimit.FlowRecords, recording, recording.flows.allowed && writing == null) { picking = it }
                Limit(RvRecordingLimit.Retention, recording, recording.flows.allowed && writing == null) { picking = it }
            }
            Recorder(RvRecorderKind.Logs, recording.logs, busy, onWrite) {
                Limit(RvRecordingLimit.LogRecords, recording, recording.logs.allowed && writing == null) { picking = it }
                RvSettingsRow(stringResource(R.string.rv_settings_log_level), Modifier.rvRowPress(Role.Button, onLogLevel)) {
                    RvNavEnd(value = stringResource(logLevel.label))
                }
            }
            Recorder(RvRecorderKind.Dns, recording.dns, busy, onWrite) {
                Limit(RvRecordingLimit.DnsRecords, recording, recording.dns.allowed && writing == null) { picking = it }
            }
        }
    }
    // The sheet falls with the choices it had.
    val shown = rememberRvLast(picking)
    if (shown != null) {
        RvSheet(picking != null, { picking = null }, RvSheetHead(stringResource(shown.title))) {
            // Over the choices, where the sheet's clip cannot hide it; not while the sheet falls from a pick.
            val reason = if (picking != null && writing != null) stringResource(R.string.rv_diag_recording_applying) else null
            RvSheetBody(reason, block = {
                RvSettingsRadioCard {
                    shown.choices.forEach { choice ->
                        RvRadioRow(null, shown.text(choice), choice == recording.value(shown), enabled = writing == null) {
                            onWrite(RvRecordingWrite.Limit(shown, choice))
                            picking = null
                        }
                    }
                }
            })
        }
    }
}

@Composable
private fun Recorder(kind: RvRecorderKind, recorder: RvRecorder, busy: Boolean, onWrite: (RvRecordingWrite) -> Unit, limits: @Composable ColumnScope.() -> Unit) {
    val (title, denied) = when (kind) {
        RvRecorderKind.Flows -> R.string.rv_diag_flows to R.string.rv_diag_recording_denied_flows
        RvRecorderKind.Logs -> R.string.rv_diag_logs to R.string.rv_diag_recording_denied_logs
        RvRecorderKind.Dns -> R.string.rv_diag_dns_log to R.string.rv_diag_recording_denied_dns
    }
    RvCard {
        RvCardHeader(stringResource(title), tag = stringResource(if (recorder.active) R.string.rv_diag_recording_active else R.string.rv_diag_recording_idle))
        RvSegmented(
            listOf(stringResource(R.string.rv_diag_automatic), stringResource(R.string.ui_on), stringResource(R.string.ui_off)),
            recorder.mode.ordinal,
            { onWrite(RvRecordingWrite.Mode(kind, RvRecordingMode.entries[it])) },
            Modifier.padding(horizontal = RvSpace.rowPadding),
            disabledIndex = if (recorder.allowed) -1 else RvRecordingMode.On.ordinal,
            enabled = !busy,
        )
        val reason = if (busy) R.string.rv_diag_recording_applying else denied.takeUnless { recorder.allowed }
        if (reason != null) RvControlLine(stringResource(reason), Modifier.padding(horizontal = RvSpace.rowPadding))
        limits()
    }
}

/** A limit's row: its value, then the chevron of the sheet it opens. */
@Composable
private fun Limit(limit: RvRecordingLimit, recording: RvRecording, enabled: Boolean, onPick: (RvRecordingLimit) -> Unit) {
    val press = if (enabled) Modifier.rvRowPress(Role.Button, { onPick(limit) }) else Modifier
    RvSettingsRow(stringResource(limit.title), press, enabled = enabled) { RvNavEnd(value = limit.text(recording.value(limit))) }
}

private val RvRecordingLimit.title: Int
    get() = if (this == RvRecordingLimit.Retention) R.string.rv_diag_recording_retention else R.string.rv_diag_recording_records

private fun RvRecording.value(limit: RvRecordingLimit): Int = when (limit) {
    RvRecordingLimit.FlowRecords -> flows.records
    RvRecordingLimit.Retention -> retentionSeconds
    RvRecordingLimit.LogRecords -> logs.records
    RvRecordingLimit.DnsRecords -> dns.records
}

@Composable
private fun RvRecordingLimit.text(value: Int): String =
    if (this == RvRecordingLimit.Retention) stringResource(R.string.rv_diag_seconds, value.toString()) else String.format(Locale.ROOT, "%,d", value)
