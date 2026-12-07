package dev.doona.android.feature.policies

import dev.doona.android.R
import dev.doona.android.feature.model.RV_BLOCK
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.model.RvChange
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvImpact
import dev.doona.android.feature.model.RvImpactGroup
import dev.doona.android.feature.model.RvImpactRule
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.model.RvRuleMatch
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.feature.model.rvTemplate
import dev.doona.android.honk.daeBlock
import dev.doona.android.honk.daeChildren
import dev.doona.android.honk.daeCode
import dev.doona.android.honk.daeEntries

/**
 * The review of moving [from] to the template [templateId], read from the routing file's text before ([current]) and as
 * 套用 would write it ([candidate]); [existing] are honk's group names. Rules are compared by what they match: one that
 * sends elsewhere is changed, and 套用 leaves the file's groups as they are, so a group is only added or kept. Without
 * the two texts (no one file holds the routing) the review counts and lists nothing.
 */
internal fun rvTemplateImpact(
    from: RvRuleSource,
    templateId: String,
    current: String? = null,
    candidate: String? = null,
    existing: Set<String> = emptySet(),
): RvImpact {
    val to = rvTemplate(templateId)
    if (current == null || candidate == null) return RvImpact(from, to, null, null, null, null, emptyList(), emptyList())
    val template = HonkTemplates.text(templateId)
    val kinds = groupKinds(current) + groupKinds(template)
    val groups = daeChildren(template, GROUP).map { (name, _) ->
        RvImpactGroup(RvLabel.Text(name), kinds[name] ?: RvGroupKind.Select, null, if (name in existing) RvChange.Keep else RvChange.Add)
    }
    val diff = ruleDiff(routingRules(current), routingRules(candidate))
    return RvImpact(
        from = from,
        to = to,
        added = diff.added.size,
        changed = diff.changed.size,
        removed = diff.removed.size,
        kept = diff.kept,
        groups = groups,
        rules = diff.added.map { impactRule(it, RvChange.Add, null, kinds) } +
            diff.changed.map { (rule, was) -> impactRule(rule, RvChange.Change, was, kinds) } +
            diff.removed.map { impactRule(it, RvChange.Remove, null, kinds) },
    )
}

/** A routing statement: what it matches ([condition], null for the fallback) and where it sends. */
internal data class ImpactStatement(val condition: String?, val target: String)

/** [changed] pairs the new statement with where the old one sent. */
internal class RuleDiff(val added: List<ImpactStatement>, val changed: List<Pair<ImpactStatement, String>>, val removed: List<ImpactStatement>, val kept: Int)

internal fun ruleDiff(before: List<ImpactStatement>, after: List<ImpactStatement>): RuleDiff {
    val old = before.toMutableList()
    val fresh = after.filterNot { old.remove(it) }
    val added = mutableListOf<ImpactStatement>()
    val changed = mutableListOf<Pair<ImpactStatement, String>>()
    fresh.forEach { rule ->
        val at = old.indexOfFirst { it.condition == rule.condition }
        if (at < 0) added += rule else changed += rule to old.removeAt(at).target
    }
    return RuleDiff(added, changed, old, after.size - fresh.size)
}

/** The statements of [text]'s routing block, in order. */
internal fun routingRules(text: String): List<ImpactStatement> {
    val body = daeBlock(text, ROUTING) ?: return emptyList()
    return daeEntries(text.lines().slice(body)).map { entry ->
        if (entry.startsWith(FALLBACK)) {
            ImpactStatement(null, entry.substringAfter(':').trim())
        } else {
            ImpactStatement(ruleCondition(entry).trim(), entry.substringAfterLast(ARROW, "").trim())
        }
    }
}

/** Each group of [text] with how it picks. */
private fun groupKinds(text: String): Map<String, RvGroupKind> {
    val lines = text.lines()
    return daeChildren(text, GROUP).associate { (name, range) ->
        val policy = lines.slice(range).map(::daeCode).firstOrNull { it.startsWith(POLICY) }?.substringAfter(':')?.trim().orEmpty()
        name to when {
            policy == "score" -> RvGroupKind.Score
            policy == "random" || policy.startsWith("min") || policy.startsWith("url") -> RvGroupKind.Auto
            policy.startsWith("load") || policy.startsWith("round") -> RvGroupKind.LoadBalance
            policy.startsWith("fallback") -> RvGroupKind.Fallback
            else -> RvGroupKind.Select
        }
    }
}

private fun impactRule(statement: ImpactStatement, change: RvChange, was: String?, kinds: Map<String, RvGroupKind>): RvImpactRule {
    val match = statement.condition?.let(::rvRuleMatch) ?: RvRuleMatch.Rest
    val target = statement.target
    val group = if (target == RV_DIRECT || target == RV_BLOCK) null else RvPolicyGroup(target, RvLabel.Text(target), kinds[target] ?: RvGroupKind.Select, emptyList(), "")
    val rule = rvPolicyRule(match, target, listOfNotNull(group).associateBy { it.id }, null)
    return RvImpactRule(rule, change, was?.let(::targetLabel))
}

private fun targetLabel(target: String): RvLabel = when (target) {
    RV_DIRECT -> RvLabel.Res(R.string.mode_direct)
    RV_BLOCK -> RvLabel.Res(R.string.rv_policy_reject)
    else -> RvLabel.Text(target)
}

private const val ROUTING = "routing"
private const val GROUP = "group"
private const val POLICY = "policy"
private const val FALLBACK = "fallback"
private const val ARROW = "->"
