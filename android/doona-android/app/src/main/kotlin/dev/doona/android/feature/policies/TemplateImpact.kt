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
import dev.doona.android.honk.HonkConfigDiff
import dev.doona.android.honk.HonkRuleChanges
import dev.doona.android.honk.daeBlock
import dev.doona.android.honk.daeChildren
import dev.doona.android.honk.daeCode
import dev.doona.android.honk.daeEntries

/**
 * The review of moving [from] to the template [templateId], as honk compares the file 套用 would write with the running
 * configuration ([diff]). honk names the groups that change but gives rules by position alone, so those rows are read
 * from the routing file's text before ([current]) and after ([candidate]). A rule removed and one added that match the
 * same thing are one rule changed, and so is a rule honk reorders; a group of the template among [existing], honk's group
 * names, is kept unless honk reports it. Without a [diff] (no one file holds the routing, or honk gave none) the review
 * counts and lists nothing.
 */
internal fun rvTemplateImpact(
    from: RvRuleSource,
    templateId: String,
    diff: HonkConfigDiff? = null,
    current: String = "",
    candidate: String = "",
    existing: Set<String> = emptySet(),
): RvImpact {
    val to = rvTemplate(templateId)
    if (diff == null) return RvImpact(from, to, null, null, null, null, emptyList(), emptyList())
    val template = HonkTemplates.text(templateId)
    val kinds = groupKinds(current) + groupKinds(template) + groupKinds(candidate)
    val reported = diff.groups.items.associate { it.name to groupChange(it.kind) }
    val templated = daeChildren(template, GROUP).map { it.first }
    val groups = (templated.filter { it in reported || it in existing } + (reported.keys - templated.toSet())).map {
        RvImpactGroup(RvLabel.Text(it), kinds[it] ?: RvGroupKind.Select, null, reported[it] ?: RvChange.Keep)
    }
    val rules = ruleDiff(diff.routing, routingRules(current), routingRules(candidate))
    return RvImpact(
        from = from,
        to = to,
        added = diff.routing.added.toInt() - rules.retargeted,
        changed = rules.changed.size,
        removed = diff.routing.removed.toInt() - rules.retargeted,
        kept = rules.kept,
        groups = groups,
        rules = rules.added.map { impactRule(it, RvChange.Add, null, kinds) } +
            rules.changed.map { (rule, was) -> impactRule(rule, RvChange.Change, was, kinds) } +
            rules.removed.map { impactRule(it, RvChange.Remove, null, kinds) },
    )
}

/** A routing statement: what it matches ([condition], null for the fallback) and where it sends. */
internal data class ImpactStatement(val condition: String?, val target: String)

/**
 * [changed] pairs the new statement with where the old one sent, null for one only moved; [retargeted] counts the rules
 * honk reports as one removed and one added.
 */
internal class RuleDiff(val added: List<ImpactStatement>, val changed: List<Pair<ImpactStatement, String?>>, val removed: List<ImpactStatement>, val retargeted: Int, val kept: Int)

/** honk's [changes] over the statements [before] and [after] it; its positions count the rules without the fallback. */
private fun ruleDiff(changes: HonkRuleChanges, before: List<ImpactStatement>, after: List<ImpactStatement>): RuleDiff {
    val old = before.filter { it.condition != null }
    val new = after.filter { it.condition != null }
    val removed = changes.items.filter { it.kind == REMOVED }.mapNotNull { it.before?.let(old::getOrNull) }.toMutableList()
    val added = mutableListOf<ImpactStatement>()
    val changed = mutableListOf<Pair<ImpactStatement, String?>>()
    var retargeted = 0
    var moved = 0
    changes.items.forEach { item ->
        val rule = item.after?.let(new::getOrNull) ?: return@forEach
        if (item.kind == ADDED) {
            val at = removed.indexOfFirst { it.condition == rule.condition }
            if (at < 0) {
                added += rule
            } else {
                changed += rule to removed.removeAt(at).target
                retargeted++
            }
        } else {
            changed += rule to null
            moved++
        }
    }
    val fallback = after.firstOrNull { it.condition == null }
    if (changes.fallbackChanged && fallback != null) changed += fallback to before.firstOrNull { it.condition == null }?.target
    val keptFallback = if (!changes.fallbackChanged && fallback != null) 1 else 0
    return RuleDiff(added, changed, removed, retargeted, new.size - changes.added.toInt() - moved + keptFallback)
}

private fun groupChange(kind: String): RvChange = when (kind) {
    ADDED -> RvChange.Add
    REMOVED -> RvChange.Remove
    else -> RvChange.Change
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
private const val ADDED = "added"
private const val REMOVED = "removed"
