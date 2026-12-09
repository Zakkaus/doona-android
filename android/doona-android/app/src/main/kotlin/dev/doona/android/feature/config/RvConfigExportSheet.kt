package dev.doona.android.feature.config

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvConfirmContent
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetHead

/**
 * 匯出設定檔's sheet (config-plan row 16): the credential warning (either kind is one `.dae` file holding node
 * credentials and subscription URLs), then the two kinds as a radio list, 完整封存 (honk's listener secrets kept too)
 * and 可攜 (those left out), then 匯出, which stages [kind] ([onExport]).
 */
@Composable
internal fun RvConfigExportSheet(visible: Boolean, kind: ExportKind, onKind: (ExportKind) -> Unit, onExport: (ExportKind) -> Unit, onDismiss: () -> Unit) {
    RvSheet(visible, onDismiss, RvSheetHead(stringResource(R.string.rv_config_export_title))) { RvConfigExportContent(kind, onKind, { onExport(kind) }, onDismiss) }
}

/** What [RvConfigExportSheet] shows under its head. */
@Composable
internal fun ColumnScope.RvConfigExportContent(kind: ExportKind, onKind: (ExportKind) -> Unit, onExport: () -> Unit, onDismiss: () -> Unit) {
    RvConfirmContent(
        body = stringResource(R.string.rv_config_export_body),
        confirm = stringResource(R.string.rv_config_export_confirm),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = onExport,
        onDismiss = onDismiss,
    ) {
        RvSettingsRadioCard {
            ExportKind.entries.forEach { each ->
                val (title, line) = when (each) {
                    ExportKind.Archive -> R.string.rv_config_export_archive to R.string.rv_config_export_archive_line
                    ExportKind.Portable -> R.string.rv_config_export_portable to R.string.rv_config_export_portable_line
                }
                RvRadioRow(null, stringResource(title), each == kind, stringResource(line), onSelect = { onKind(each) })
            }
        }
    }
}
