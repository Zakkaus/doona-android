package dev.doona.android.feature.background

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvSettingsCard
import dev.doona.android.designsystem.rv.RvSettingsColumn
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsPage
import dev.doona.android.designsystem.rv.RvSettingsSection

/**
 * Background execution settings. The battery optimization row shows [BackgroundState.batteryUnrestricted] as its
 * subtitle once read. The phone maker's section names the [oem] in its row's subtitle and keeps the numbered steps in one untruncated footnote so the settings paths
 * stay readable. [routes] opens the battery, manufacturer, and always-on VPN settings.
 */
@Composable
internal fun RvBackgroundScreen(state: BackgroundState, oem: Oem, routes: BackgroundRoutes, onBack: () -> Unit) {
    val batterySubtitle = when (state.batteryUnrestricted) {
        null -> R.string.rv_bg_battery_sub
        true -> R.string.rv_bg_allowed
        false -> R.string.rv_bg_restricted
    }
    RvSettingsPage(stringResource(R.string.rv_bg_title), onBack) {
        RvSettingsColumn {
            RvSettingsSection(stringResource(R.string.rv_bg_group_battery), first = true)
            RvSettingsCard {
                RvSettingsNavRow(
                    stringResource(R.string.rv_bg_battery),
                    R.drawable.rv_sym_bolt,
                    routes.battery,
                    subtitle = stringResource(batterySubtitle),
                )
            }
            RvFootnote(stringResource(R.string.rv_bg_maker_footer))
            RvSettingsSection(stringResource(R.string.rv_bg_group_maker))
            RvSettingsCard {
                RvSettingsNavRow(stringResource(oem.open), R.drawable.rv_sym_settings, routes.maker, subtitle = stringResource(oem.system))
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
