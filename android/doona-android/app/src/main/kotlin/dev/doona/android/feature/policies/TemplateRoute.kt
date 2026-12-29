package dev.doona.android.feature.policies

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.app.nativeApi
import dev.doona.android.designsystem.rv.LocalRvUnder
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvHideFromRecents
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvSourceDiff
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.messageRes
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.feature.readMessageRes
import dev.doona.android.feature.rvAnswerHaptic

/**
 * 範本 on the app's [nativeApi]: doona's templates, the one honk's routing is marked and chosen at first, and the two
 * options as the configuration has them; 檢視變更 opens the review of the chosen one ([onReview], with the template's id
 * and the options), whose 套用 is the one confirmation. A failed read shows as the page's banner with 重試.
 */
@Composable
internal fun TemplateRoute(onBack: () -> Unit, onReview: (String, TemplateOptions) -> Unit) {
    TemplateRoute(viewModel(factory = TemplateViewModel.factory(nativeApi())), onBack, onReview)
}

/** 範本 on a given [viewModel], for a caller (a test) that makes its own. */
@Composable
internal fun TemplateRoute(viewModel: TemplateViewModel, onBack: () -> Unit, onReview: (String, TemplateOptions) -> Unit) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val current = (ui.source as? RvRuleSource.Template)?.template?.id
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var ads by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var quic by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val selected = picked ?: current
    val options = ui.options?.let { TemplateOptions(blockAds = ads ?: it.blockAds, blockQuic = quic ?: it.blockQuic) }
    val chosen = ui.templates?.find { it.id == selected && it.unsupported == null }
    val banner = ui.failure?.let {
        RvNotice(RvNoticeKind.Error, stringResource(R.string.rv_template_read_failed), stringResource(it.readMessageRes()), stringResource(R.string.rv_retry), viewModel::retry)
    }
    RvTemplatePage(
        ui.templates,
        current,
        selected,
        onSelect = { picked = it },
        options = options,
        onOptions = {
            ads = it.blockAds
            quic = it.blockQuic
        },
        onNext = options?.let { set -> chosen?.let { { onReview(it.id, set) } } },
        onBack = onBack,
        kinds = ui.groups[selected].orEmpty(),
        banner = banner,
    )
}

/**
 * The review before [templateId] replaces the rules, and its 套用, on the app's [nativeApi]: on success [onApplied] (back
 * to 策略); a failure shows as the page's banner with 重試, which applies again. A review honk's check refused shows why
 * over 套用, which is off; the banner says that it failed, and its 重試 reads and checks again. Until honk's config is
 * read the page waits as its skeleton.
 */
@Composable
internal fun TemplateImpactRoute(templateId: String, options: TemplateOptions, onBack: () -> Unit, onApplied: () -> Unit) {
    TemplateImpactRoute(viewModel(factory = TemplateImpactViewModel.factory(nativeApi(), templateId, options)), onBack, onApplied)
}

/** The template review on a given [viewModel], for a caller (a test) that makes its own. */
@Composable
internal fun TemplateImpactRoute(viewModel: TemplateImpactViewModel, onBack: () -> Unit, onApplied: () -> Unit) {
    if (!LocalRvUnder.current()) RvHideFromRecents()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val impact = ui.impact
    // 套用 is felt once honk took the template; a refused one rejects.
    val answered = rvAnswerHaptic()
    val apply = {
        viewModel.apply {
            answered(true)
            onApplied()
        }
    }
    RvRejectHaptic(ui.failure?.takeIf { ui.valid })
    val reason = ui.failure?.let { ui.failureMessage ?: stringResource(if (impact == null) it.readMessageRes() else it.messageRes()) }
    // honk's check refused a review that was read: why stands over 套用, so the banner does not say it again.
    val refused = impact != null && !ui.valid
    val banner = ui.failure?.let {
        // A flat table's refusal comes while the review is made, yet nothing failed to read.
        val title = if (impact == null && it != ErrorCode.FlatDns) R.string.rv_template_read_failed else R.string.rv_template_apply_failed
        RvNotice(RvNoticeKind.Error, stringResource(title), reason.takeUnless { refused }, stringResource(R.string.rv_retry), if (ui.valid) apply else viewModel::load)
    }
    RvTemplateImpactPage(impact, onBack, apply.takeIf { ui.writable }, banner, applying = ui.applying, hint = reason.takeIf { refused }) {
        if (ui.diffs.isNotEmpty()) RvGutter { ui.diffs.forEach { RvSourceDiff(it, onOpen = null) } }
    }
}
