package dev.doona.android.feature.policies

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvActionHint
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.designsystem.rv.RvSkeletonCard
import dev.doona.android.designsystem.rv.RvSkeletonEnd
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSkeletonRow
import dev.doona.android.designsystem.rv.RvSkeletonSection
import dev.doona.android.designsystem.rv.RvSkeletonStatRow
import dev.doona.android.designsystem.rv.RvSkeletonText
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvSwitchRow
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.designsystem.rv.rvConfigPhrase
import dev.doona.android.designsystem.rv.rvSkeletonRowsToFill
import dev.doona.android.feature.model.RvChange
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvImpact
import dev.doona.android.feature.model.RvImpactGroup
import dev.doona.android.feature.model.RvImpactRule
import dev.doona.android.feature.model.RvTemplate
import dev.doona.android.feature.model.text

/**
 * 範本, from 策略 and 設定檔: one card of doona's templates ([templates]), each its glyph, its name over one line on what
 * it does, and a radio; the one in use ([current], null when the rules come from no template) says so after its line,
 * and one that cannot be chosen is dimmed, with the reason after its line when the core gives one. A tap only chooses
 * ([selected], [onSelect]). Under it are the two [options] every template writes and the groups the selected one declares
 * ([kinds], each with how it picks, drawn by [groups]; with none the section is not shown), and 檢視變更 ([onNext]) opens the review. Until the templates are read (null) the page is its title alone and the rest
 * fades in once they come; a failed read shows as [banner] above it.
 */
@Composable
internal fun RvTemplatePage(
    templates: List<RvTemplate>?,
    current: String?,
    selected: String?,
    onSelect: (String) -> Unit,
    options: TemplateOptions?,
    onOptions: (TemplateOptions) -> Unit,
    onNext: (() -> Unit)?,
    onBack: () -> Unit,
    kinds: Map<String, RvGroupKind>,
    banner: RvNotice? = null,
    groups: @Composable () -> Unit = { TemplateGroups(kinds) },
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_policy_template)
    RvScrollPage(title, insets, onBack = onBack, bottomAction = {
        RvActionHint(if (templates != null && options != null && onNext == null) stringResource(R.string.rv_template_needs) else null)
        RvPrimaryButton(stringResource(R.string.rv_template_review), onNext ?: {}, enabled = onNext != null)
    }) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvBannerSlot(banner)
        // Until the templates are read nothing stands under the title; the cards then fade in rather than appearing.
        RvSkeletonFade(templates == null && banner == null, {}) {
            if (templates != null && options != null) {
                Column(Modifier.fillMaxWidth()) {
                    RvGutter {
                        RvSettingsRadioCard {
                            templates.forEach { template ->
                                TemplateRow(template, template.id == selected, template.id == current) { onSelect(template.id) }
                            }
                        }
                    }
                    RvSectionTitle(stringResource(R.string.rv_template_options), Modifier.padding(horizontal = RvSpace.gutter))
                    RvGutter {
                        RvCard {
                            RvSwitchRow(R.drawable.rv_sym_ad_off, stringResource(R.string.rv_policy_block_ads), options.blockAds) { onOptions(options.copy(blockAds = it)) }
                            RvSwitchRow(R.drawable.rv_sym_block, stringResource(R.string.rv_policy_block_quic), options.blockQuic) { onOptions(options.copy(blockQuic = it)) }
                        }
                    }
                    if (kinds.isNotEmpty()) {
                        RvSectionTitle(stringResource(R.string.rv_policy_groups), Modifier.padding(horizontal = RvSpace.gutter))
                        RvGutter { groups() }
                        if (RvGroupKind.Score in kinds.values) {
                            RvFootnote(rvConfigPhrase(listOf(stringResource(R.string.rv_config_kind_note, stringResource(R.string.policy_kind_score), stringResource(R.string.group_policy_score_hint)))), whole = true)
                        }
                    }
                }
            }
        }
    }
}

/** One template; after its line, why it cannot be chosen, or that it is in use. */
@Composable
private fun TemplateRow(template: RvTemplate, selected: Boolean, inUse: Boolean, onSelect: () -> Unit) {
    val reason = template.unsupported
    val state = reason?.let { stringResource(it) } ?: stringResource(R.string.rv_template_in_use).takeIf { inUse }
    val line = rvConfigPhrase(listOfNotNull(template.line?.let { stringResource(it) }, state))
    RvRadioRow(template.glyph, rvConfigPhrase(listOf(template.name.text())), selected, line, enabled = reason == null, onSelect = onSelect)
}

/** The groups a template declares: each its kind's glyph and its name over how it picks. */
@Composable
private fun TemplateGroups(kinds: Map<String, RvGroupKind>) {
    RvCard { kinds.forEach { (name, kind) -> RvRow({ RvIconDisc(kind.glyph) }, name, stringResource(kind.label)) } }
}

/**
 * The review before a template replaces the rules (doona web's impact dialog), in node detail's grammar: what changes
 * as key stats (the source and the template, rules added, changed, removed and kept, groups added);
 * the groups and rules it changes, with a dash where the preview has no data; and 套用
 * floating at the bottom. A failed 套用, or that honk's check refuses the template, shows as [banner] above the stats; why
 * it refuses stands over 套用 as [hint]. Before the rules are read ([impact] null: a
 * back stack restored after the process died) the page's skeleton stands in ([ImpactSkeleton]), 套用 is off and the line
 * under the rules waits for them; the page fades in over the skeleton. A first read that failed shows its [banner] alone.
 */
@Composable
internal fun RvTemplateImpactPage(
    impact: RvImpact?,
    onBack: () -> Unit,
    onApply: (() -> Unit)?,
    banner: RvNotice? = null,
    applying: Boolean = false,
    hint: String? = null,
    source: @Composable () -> Unit = {},
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_template_review)
    RvScrollPage(
        title,
        insets,
        onBack = onBack,
        bottomAction = {
            RvActionHint(hint)
            RvPrimaryButton(stringResource(R.string.rv_policy_apply), onApply ?: {}, enabled = impact != null && onApply != null, busy = applying)
        },
    ) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvBannerSlot(banner)
        // The skeleton only while the rules are still coming: a failed first read leaves the banner alone.
        RvSkeletonFade(impact == null && banner == null, { Column(Modifier.fillMaxWidth()) { ImpactSkeleton() } }) {
            Column(Modifier.fillMaxWidth()) {
                impact?.let {
                    ImpactBody(it)
                    source()
                }
            }
        }
    }
}

/** The review's stats, the groups and rules it changes, and the line saying only new connections follow it. */
@Composable
private fun ImpactBody(impact: RvImpact) {
    RvGutter { SummaryCard(impact) }
    RvSectionTitle(stringResource(R.string.rv_policy_groups), Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter {
        RvCard { if (impact.groups.isEmpty()) RvRow(null, RV_NO_VALUE, null) else impact.groups.forEach { ImpactGroupRow(it) } }
    }
    RvSectionTitle(stringResource(R.string.rv_policy_rules), Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter {
        RvCard { if (impact.rules.isEmpty()) RvRow(null, RV_NO_VALUE, null) else impact.rules.forEach { ImpactRuleRow(it) } }
    }
    RvFootnote(stringResource(R.string.rv_template_new_flows))
}

/**
 * The review before its rules are read, shaped as the page: the stats card's rows under their labels, then 策略群組 and
 * 分流規則, each a card of rows as the page draws a group and a rule; the rules run past the window's foot, as 全部規則's
 * skeleton does. The line under the rules is not drawn, as it says what the rules do.
 */
@Composable
private fun ImpactSkeleton() {
    val template = stringResource(R.string.rv_policy_template)
    val stats = listOf(R.string.rv_template_added, R.string.rv_template_changed, R.string.rv_template_removed, R.string.rv_template_kept, R.string.rv_template_groups_added)
    RvGutter {
        RvSkeletonCard(description = template) {
            RvSkeletonStatRow(template, RvSkeletonText.Change)
            stats.forEach { RvSkeletonStatRow(stringResource(it)) }
        }
    }
    val groups = stringResource(R.string.rv_policy_groups)
    RvSkeletonSection(groups, Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter { RvSkeletonCard(description = groups) { repeat(SKELETON_GROUPS) { RvSkeletonRow(it, RvSkeletonText.Mixed) } } }
    val rules = stringResource(R.string.rv_policy_rules)
    val rows = rvSkeletonRowsToFill()
    RvSkeletonSection(rules, Modifier.padding(horizontal = RvSpace.gutter))
    RvGutter { RvSkeletonCard(description = rules) { repeat(rows) { RvSkeletonRow(it, RvSkeletonText.Words, RvSkeletonEnd.Node) } } }
}

/** Group rows in the skeleton: the count is not known before the read, so the page draws as many as a sample template brings. */
private const val SKELETON_GROUPS = 4

@Composable
private fun SummaryCard(impact: RvImpact) {
    RvCard {
        RvStatRow(stringResource(R.string.rv_policy_template), stringResource(R.string.rv_template_from_to, impact.from.text(), impact.to.name.text()))
        RvStatRow(stringResource(R.string.rv_template_added), rules(impact.added))
        RvStatRow(stringResource(R.string.rv_template_changed), rules(impact.changed))
        RvStatRow(stringResource(R.string.rv_template_removed), rules(impact.removed))
        RvStatRow(stringResource(R.string.rv_template_kept), rules(impact.kept))
        val groups = impact.added?.let { impact.groups.count { group -> group.change == RvChange.Add } }
        RvStatRow(stringResource(R.string.rv_template_groups_added), groups?.let { pluralStringResource(R.plurals.rv_template_groups_count, it, it) } ?: RV_NO_VALUE)
    }
}

@Composable
private fun rules(n: Int?) = if (n == null) RV_NO_VALUE else pluralStringResource(R.plurals.rv_rules_count, n, n)

/** A group the template brings or keeps: its kind's glyph, its name over what happens, how it picks and its size. */
@Composable
private fun ImpactGroupRow(group: RvImpactGroup) {
    val count = group.nodes?.let { pluralStringResource(R.plurals.rv_policy_node_count, it, it) }
    val line = listOfNotNull(stringResource(group.change.label), stringResource(group.kind.label), count).joinToString(SEPARATOR)
    RvRow({ RvIconDisc(group.kind.glyph) }, group.name.text(), line)
}

/** A rule the template adds or changes: as the rules card draws it, with what happens in place of its bytes. */
@Composable
private fun ImpactRuleRow(rule: RvImpactRule) {
    val end = rule.was?.let { stringResource(rule.change.label) + SEPARATOR + stringResource(R.string.rv_template_was, it.text()) } ?: stringResource(rule.change.label)
    RvRuleRow(rule.rule, end = end)
}
