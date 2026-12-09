package dev.doona.android.feature.settings

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvSettingsColumn
import dev.doona.android.designsystem.rv.RvSettingsPage
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.feature.model.RvLanguage

/** The language the phone's own setting gives the app: its first locale, as [RvLanguage.of] reads it; never [RvLanguage.System]. */
internal fun rvSystemLanguage(): RvLanguage = RvLanguage.of(Resources.getSystem().configuration.locales.toLanguageTags()).let {
    if (it == RvLanguage.System) RvLanguage.English else it
}

/**
 * 語言, the page 外觀's 語言 row opens, in DNS's language: the large title, then one card of radio rows, 跟隨系統 over
 * the language the phone's setting gives ([system]) and each language in its own name. No section title: the page's
 * title names the list, as the licences page's does.
 */
@Composable
internal fun RvLanguageScreen(selected: RvLanguage, system: RvLanguage, onSelect: (RvLanguage) -> Unit, onBack: () -> Unit) {
    val title = stringResource(R.string.rv_settings_language)
    RvSettingsPage(title, onBack) {
        RvSettingsColumn {
            RvSettingsRadioCard {
                RvLanguage.entries.forEach {
                    val subtitle = if (it == RvLanguage.System) stringResource(system.label) else null
                    RvRadioRow(null, stringResource(it.label), it == selected, subtitle, onSelect = { onSelect(it) })
                }
            }
        }
    }
}
