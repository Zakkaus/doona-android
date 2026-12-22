package dev.doona.android.feature.config

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvWhole
import dev.doona.android.designsystem.rv.rvConfigLine
import dev.doona.android.designsystem.rv.rvConfigPhrase
import dev.doona.android.designsystem.rv.rvKeepRuns

/**
 * 相容性, from 設定檔's section of that name: what was skipped (config plan, "follow a skip to its reason";
 * `effectiveConfig`'s support records), one card per file in load order under the large title, then the count; each
 * record a plain navigation row: the declaration or rule as the file spells it, over its line and every reason. After
 * them, apart, the settings honk ignores and then the ones it applies in part, each over why, its line and its file. A
 * row opens the file at that line.
 * Before the first read ([state] null) the page is its title over the read's failure ([banner]); the cards fade in
 * under the same title once read, and a read again that failed is the [banner] above them.
 */
@Composable
internal fun RvConfigSkippedPage(state: RvConfigState?, onBack: () -> Unit, banner: RvNotice? = null, onOpen: (String, Int) -> Unit = { _, _ -> }) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_config_compat)
    RvScrollPage(title, insets, onBack = onBack) { titleBlock ->
        val count = state?.skipped?.size ?: 0
        RvLargeTitle(title, titleBlock, insets)
        RvBannerSlot(banner, RvSpace.none)
        RvSkeletonFade(state == null && banner == null, {}) {
            Column(Modifier.fillMaxWidth()) {
                val byFile = state?.skipped.orEmpty().groupBy { it.source }
                val settings = state?.settings.orEmpty().groupBy { it.partly }.toSortedMap()
                (state?.files.orEmpty().map { it.path } + listOf(null)).filter { it in byFile }.forEachIndexed { i, path ->
                    val records = byFile.getValue(path)
                    RvSectionTitle(path ?: RV_NO_VALUE, Modifier.padding(horizontal = RvSpace.gutter), first = i == 0 && banner == null)
                    RvGutter { RvCard { records.forEach { SkippedRow(it, onOpen) } } }
                }
                if (state != null && (count > 0 || settings.isEmpty())) RvFootnote(pluralStringResource(R.plurals.rv_config_items, count, count))
                settings.entries.forEachIndexed { i, (partly, listed) ->
                    val label = if (partly) R.string.rv_config_constrained else R.string.rv_config_unapplied
                    RvSectionTitle(stringResource(label), Modifier.padding(horizontal = RvSpace.gutter), first = i == 0 && count == 0 && banner == null)
                    RvGutter { RvCard { listed.forEach { SettingRow(it, onOpen) } } }
                }
                state?.settingsTotal?.let { RvFootnote(stringResource(R.string.rv_config_settings_shown, state.settings.size, it)) }
            }
        }
    }
}

@Composable
private fun SkippedRow(record: RvSkipped, onOpen: (String, Int) -> Unit) {
    val reasons = record.reasons.map { stringResource(it.label) }.joinToString(stringResource(R.string.rv_effective_list_separator))
    if (record.line == null) return RvSettingsRow(reasons, titleLines = Int.MAX_VALUE)
    val line = rvConfigLine(listOf(stringResource(R.string.rv_config_line, record.line), reasons))
    RvSettingsNavRow(record.text, null, { onOpen(checkNotNull(record.source), record.line) }, subtitle = line, code = true, titleLines = Int.MAX_VALUE, titleWhole = RvWhole.HonkText)
}

@Composable
private fun SettingRow(setting: RvSetting, onOpen: (String, Int) -> Unit) {
    val at = setting.line?.let { rvKeepRuns(stringResource(R.string.rv_config_line, it)) }
    val why = setting.reason?.let { stringResource(it.label) } ?: setting.message
    // The file comes last: a long path is then what the row's line limit cuts.
    val line = rvConfigPhrase(listOfNotNull(why, at, setting.source))
    if (setting.source == null || setting.line == null) return RvSettingsRow(setting.name, subtitle = line, code = true, titleKeepWords = false)
    RvSettingsNavRow(setting.name, null, { onOpen(setting.source, setting.line) }, subtitle = line, code = true, titleKeepWords = false)
}
