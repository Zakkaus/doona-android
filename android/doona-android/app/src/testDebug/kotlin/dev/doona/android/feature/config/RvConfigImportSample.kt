package dev.doona.android.feature.config

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.rvConfigLine
import dev.doona.android.designsystem.rv.rvKeepRuns
import dev.doona.android.designsystem.rv.rvKeepTail

@Immutable
internal data class RvImportState(
    val name: String,
    val headRev: Long?,
    val refusedAtLimit: Boolean = false,
    val files: List<RvConfigFile> = emptyList(),
    val escapeLine: Int = 0,
    val escapePath: String = "",
)

internal object RvConfigImportData {
    private const val PICKED = "router.dae"
    const val FILES = 32
    const val SIZE = "8 MiB"

    val limit = RvImportState(PICKED, RvConfigData.REV.toLong(), refusedAtLimit = true)
    val escape = RvImportState(
        PICKED,
        RvConfigData.REV.toLong(),
        files = listOf(RvConfigFile(PICKED, null, 40), RvConfigFile(RvConfigData.NODES, PICKED, 12)),
        escapeLine = 4,
        escapePath = "/etc/honk/rules.d/*.dae",
    )
}

/** Sample import refused at the budget or staged with an include outside the picked file's directory. */
@Composable
internal fun RvConfigImportPage(
    state: RvImportState,
    onBack: () -> Unit,
    onPickAgain: () -> Unit = {},
    onEditSource: () -> Unit = {},
    onFile: (String) -> Unit = {},
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_config_import)
    val review: (@Composable () -> Unit)? = if (state.refusedAtLimit) null else ({ RvPrimaryButton(stringResource(R.string.rv_template_review), {}, enabled = false) })
    RvScrollPage(title, insets, onBack = onBack, bottomAction = review) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        if (state.refusedAtLimit) {
            val refused = RvNotice(
                RvNoticeKind.Error,
                stringResource(R.string.rv_config_import_refused),
                rvKeepTail(
                    rvKeepRuns(pluralStringResource(R.plurals.rv_config_import_limit, RvConfigImportData.FILES, RvConfigImportData.FILES, RvConfigImportData.SIZE, state.headRev ?: RV_NO_VALUE)),
                ),
                stringResource(R.string.rv_config_pick_again),
                onPickAgain,
            )
            RvGutter(banner = refused) { RvCard { RvStatRow(stringResource(R.string.rv_config_file), state.name, valueKeepWords = false) } }
        } else {
            RvBannerSlot(
                RvNotice(
                    RvNoticeKind.Error,
                    rvKeepTail(stringResource(R.string.rv_config_escape_title)),
                    stringResource(R.string.rv_source_line, state.escapeLine, state.escapePath),
                    stringResource(R.string.rv_config_edit_source),
                    onEditSource,
                    reasonKeepWords = false,
                ),
                gapBelow = RvSpace.none,
            )
            RvConfigSection(R.string.rv_config_files) {
                RvCard {
                    state.files.forEach { file ->
                        val origin = file.parent?.let { stringResource(R.string.rv_config_included_by, it) } ?: stringResource(R.string.rv_config_entry)
                        val lines = pluralStringResource(R.plurals.rv_config_lines, file.lines, file.lines)
                        RvSettingsNavRow(file.path, null, { onFile(file.path) }, subtitle = rvConfigLine(listOf(origin, lines)), titleKeepWords = false)
                    }
                }
            }
        }
    }
}
