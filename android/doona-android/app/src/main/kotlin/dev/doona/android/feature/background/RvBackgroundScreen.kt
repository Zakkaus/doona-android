package dev.doona.android.feature.background

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvSettingsCard
import dev.doona.android.designsystem.rv.RvSettingsColumn
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsPage
import dev.doona.android.designsystem.rv.RvSettingsSection
import dev.doona.android.designsystem.rv.RvStatusChip

/**
 * 背景執行, a page of 設定 in the language of its neighbours: the large title, then 電池最佳化 with where it stands
 * ([BackgroundState.batteryUnrestricted], a chip once read) and a footnote that says why the page exists; the maker's
 * section for [oem], named by its system, with the row that opens its screen and the numbered steps under it as
 * one footnote, shown whole since a step names a path; and 永久連線 VPN. Rows lead to [routes]. Phone makers stop a
 * VPN that runs in the background on their own rules, so the page says what each system wants.
 */
@Composable
internal fun RvBackgroundScreen(state: BackgroundState, oem: Oem, routes: BackgroundRoutes, onBack: () -> Unit) {
    RvSettingsPage(stringResource(R.string.rv_bg_title), onBack) {
        RvSettingsColumn {
            RvSettingsSection(stringResource(R.string.rv_bg_group_battery), first = true)
            RvSettingsCard {
                RvSettingsNavRow(
                    stringResource(R.string.rv_bg_battery),
                    R.drawable.rv_sym_bolt,
                    routes.battery,
                    subtitle = stringResource(R.string.rv_bg_battery_sub),
                    mark = batteryMark(state.batteryUnrestricted),
                )
            }
            RvFootnote(stringResource(R.string.rv_bg_maker_footer))
            RvSettingsSection(stringResource(oem.system))
            RvSettingsCard {
                RvSettingsNavRow(stringResource(oem.open), R.drawable.rv_sym_settings, routes.maker)
            }
            // The steps are one footnote, a line each: a footnote stands under a card, not under another footnote.
            RvFootnote(oem.steps.mapIndexed { index, step -> stringResource(R.string.rv_bg_step, index + 1, stringResource(step)) }.joinToString("\n"), whole = true)
            RvSettingsSection(stringResource(R.string.rv_bg_group_always_on))
            RvSettingsCard {
                RvSettingsNavRow(stringResource(R.string.rv_settings_always_on), R.drawable.rv_sym_vpn_lock, routes.alwaysOn, subtitle = stringResource(R.string.rv_bg_always_on_sub))
            }
        }
    }
}

/** The battery row's chip: 已允許 once Android lets doona run unrestricted, 受限制 while it does not, none until it is read. */
@Composable
private fun batteryMark(unrestricted: Boolean?): (@Composable () -> Unit)? = when (unrestricted) {
    null -> null
    true -> ({ RvStatusChip(R.drawable.rv_nodes_ic_check_circle, stringResource(R.string.rv_bg_allowed), Rv.colors.positive) })
    false -> ({ RvStatusChip(R.drawable.rv_nodes_ic_warning, stringResource(R.string.rv_bg_restricted), Rv.colors.fair) })
}
