package dev.doona.android.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvBusySlot
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvInputSheet
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvSettingsCard
import dev.doona.android.designsystem.rv.RvSettingsColumn
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsPage
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSettingsSection
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.rvRowPress
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.messageRes
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.feature.readMessageRes
import dev.doona.android.honk.NativeApi

/**
 * The page 進階 → DNS opens, in 主題's language: the large title, then one titled card of servers, each its name over
 * its address with a radio, and 自訂 last, which opens [RvDnsCustomSheet]; a footer says the query goes out through the
 * main node (rule-mode decision 10). A [selected] null leaves every preset's radio empty; a [custom] address (the server
 * no preset names) shows 自訂 selected with that address. Under 設定檔,
 * DNS 規則 opens the config's DNS lists ([onRules]) and DNS 伺服器 the servers it declares ([onServers]; owner 2026-11-26
 * 13:53, q-dns-servers: the servers page sits beside DNS rules). While honk has not answered yet ([loading]) the title
 * stands alone, and the cards fade in under it once it has.
 */
@Composable
internal fun RvDnsScreen(
    selected: RvDnsUpstream?,
    onSelect: (RvDnsUpstream) -> Unit,
    onBack: () -> Unit,
    onCustom: () -> Unit,
    onServers: () -> Unit,
    onRules: () -> Unit,
    banner: RvNotice? = null,
    loading: Boolean = false,
    editable: Boolean = true,
    saving: Boolean = false,
    custom: String? = null,
    reason: String? = null,
) {
    val title = stringResource(R.string.rv_settings_dns)
    RvSettingsPage(title, onBack) {
        RvBannerSlot(banner, RvSpace.none)
        RvBusySlot(saving)
        RvSkeletonFade(loading, {}) { DnsCards(banner == null, selected, custom, editable, reason, onSelect, onCustom, onServers, onRules) }
    }
}

/**
 * The servers' card under its title ([first] under the page's header), the footer, or in its place the [reason] the
 * picker is off, and 設定檔's card.
 */
@Composable
private fun DnsCards(first: Boolean, selected: RvDnsUpstream?, custom: String?, editable: Boolean, reason: String?, onSelect: (RvDnsUpstream) -> Unit, onCustom: () -> Unit, onServers: () -> Unit, onRules: () -> Unit) {
    RvSettingsColumn {
        RvSettingsSection(stringResource(R.string.rv_settings_dns_server), first = first)
        RvSettingsCard {
            RvDnsUpstream.entries.forEach { RvRadioRow(null, stringResource(it.label), it == selected, it.address, enabled = editable, subtitleKeepWords = false, onSelect = { onSelect(it) }) }
            // No glyph, so its text lines up with the servers above it. A server no preset names is this row, selected, with its address.
            if (custom != null) {
                RvRadioRow(null, stringResource(R.string.rv_settings_dns_custom), true, custom, enabled = editable, subtitleKeepWords = false, onSelect = onCustom)
            } else {
                val press = if (editable) Modifier.rvRowPress(Role.Button, onCustom) else Modifier
                RvSettingsRow(stringResource(R.string.rv_settings_dns_custom), press, subtitle = stringResource(R.string.rv_settings_dns_custom_sub), enabled = editable) {
                    RvChevron()
                }
            }
        }
        RvFootnote(reason ?: stringResource(R.string.rv_settings_dns_footer))
        RvSettingsSection(stringResource(R.string.rv_config_title))
        RvSettingsCard {
            RvSettingsNavRow(stringResource(R.string.rv_dns_rules_title), R.drawable.rv_sym_rule, onRules)
            RvSettingsNavRow(stringResource(R.string.rv_config_dns_servers), R.drawable.rv_sym_dns, onServers)
        }
    }
}

/**
 * DNS in the app: honk's server, a tap on a preset saves it, 自訂 opens the sheet that saves a typed one. With no failure
 * to show, a Private DNS provider named in the system ([privateDns]) is said, with [onNetworkSettings]: the phone then
 * resolves names out of doona's sight, and rules by domain may match nothing.
 */
@Composable
internal fun DnsRoute(api: NativeApi, onBack: () -> Unit, onServers: () -> Unit, onRules: () -> Unit, privateDns: Boolean = false, onNetworkSettings: () -> Unit = {}) {
    val viewModel: DnsViewModel = viewModel(factory = DnsViewModel.factory(api))
    // On start, as the page comes in: it resumes only once its push has ended.
    LifecycleStartEffect(viewModel) {
        val read = viewModel.refresh()
        onStopOrDispose { read.cancel() }
    }
    // One page from the first wait on: the title alone until honk answers, then the cards fade in under it.
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    // A preset ticked as its row was picked; 自訂's 儲存 confirmed on the tap. Either felt again only when honk refuses.
    RvRejectHaptic(state?.presetFailure)
    RvRejectHaptic(state?.customError)
    val banner = state?.readFailure?.let { readBanner(it, onRetry = { viewModel.refresh() }) }
        ?: state?.presetFailure?.let { (choice, code) -> changeBanner(stringResource(R.string.rv_save_failed), code) { viewModel.select(choice) } }
        ?: privateDnsNotice(onNetworkSettings).takeIf { privateDns && state != null }
    val address = state?.upstream?.address
    val custom = address?.takeIf { state?.pending == null && rvDnsUpstream(it) == null }?.let(DnsViewModel::typed)
    val reason = if (state?.builtIn == true && state.readFailure == null) stringResource(R.string.rv_settings_dns_built_in) else null
    RvDnsScreen(state?.pending ?: rvDnsUpstream(address), viewModel::select, onBack, onCustom = viewModel::openCustom, onServers = onServers, onRules = onRules, banner = banner, loading = state == null, editable = state?.writable != null && !state.saving, saving = state?.pending != null, custom = custom, reason = reason)
    if (state != null) RvDnsCustomSheet(state, viewModel::editCustom, viewModel::saveCustom, viewModel::dismissCustom)
}

/** Nothing is broken, so an info: the system's choice, and where it is made. */
@Composable
private fun privateDnsNotice(onNetworkSettings: () -> Unit) =
    RvNotice(RvNoticeKind.Info, stringResource(R.string.rv_private_dns), stringResource(R.string.rv_private_dns_reason), stringResource(R.string.rv_network_settings), onNetworkSettings)

/**
 * 自訂: a sheet titled by what it sets, one field for one server address (honk names one upstream), with a preset's as
 * its placeholder, and 儲存 and 取消. A save the core refuses keeps the sheet open with why under the field. With no
 * server it can write, 儲存 is off and a line over the buttons says why.
 */
@Composable
internal fun RvDnsCustomSheet(state: DnsUiState, onText: (String) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    val (title, hint, error) = dnsCustomWords(state)
    val held = if (state.savingCustom) stringResource(R.string.rv_settings_dns_custom_saving) else null
    val off = when {
        state.writable != null -> null
        state.readFailure != null -> stringResource(state.readFailure.readMessageRes())
        state.builtIn -> stringResource(R.string.rv_settings_dns_built_in)
        else -> stringResource(R.string.rv_settings_dns_custom_no_server)
    }
    val enabled = off == null && DnsViewModel.honkAddress(state.customText.trim()) != null
    RvInputSheet(state.customOpen, title, state.customText, onText, onSave, onDismiss, DNS_PLACEHOLDER, hint, error, KeyboardType.Uri, saving = state.savingCustom, saveEnabled = enabled, heldReason = held, saveReason = off)
}

/** 自訂's title, hint and, for a typed address honk would refuse or once a save failed, why. */
@Composable
internal fun dnsCustomWords(state: DnsUiState): Triple<String, String, String?> = Triple(
    stringResource(R.string.rv_settings_dns_custom_title),
    stringResource(R.string.rv_settings_dns_custom_hint),
    when {
        state.customError != null -> stringResource(if (state.customError == ErrorCode.InvalidArgument) R.string.rv_settings_dns_custom_invalid else state.customError.messageRes())
        state.customText.isNotBlank() && DnsViewModel.honkAddress(state.customText.trim()) == null -> stringResource(R.string.rv_settings_dns_custom_invalid)
        else -> null
    },
)

/** 自訂's placeholder: a preset's address, the form the field takes. */
internal val DNS_PLACEHOLDER = RvDnsUpstream.Cloudflare.address
