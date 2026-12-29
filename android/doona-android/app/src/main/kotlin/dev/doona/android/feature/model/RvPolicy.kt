package dev.doona.android.feature.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dev.doona.android.R

/**
 * A policy group: its id, its name as the profile gives it, how it picks, its node members, the groups among its members
 * ([groups]) and the member it uses now ([selectedId], a node or a group; [udpId] for UDP, empty without one). honk lets a group list nodes and groups in any
 * mix, or nothing at all, so [selected] is the node its traffic goes through: the chosen node, the node the chosen group
 * ends on, or null when the choice leads to no node. [latencyMs] is what the group's row shows for it: honk's measurement
 * of that node over TCP for this group, null without one; the hand-built samples take the node's last test. [compared]
 * is a Score group's coverage as honk gives it for the whole group, `evaluated/candidates`; null for another group or
 * without it. [states] is each Score member's own coverage state by member id, over both networks; [switches] its automatic
 * switches, over both too. [empty] is [RvMemberGroup.empty] for this group.
 */
@Immutable
internal class RvPolicyGroup(
    val id: String,
    val name: RvLabel,
    val kind: RvGroupKind,
    val members: List<RvNode>,
    val selectedId: String,
    val groups: List<RvMemberGroup> = emptyList(),
    val udpId: String = selectedId,
    val tcpLeaf: RvNode? = null,
    val udpLeaf: RvNode? = null,
    val latencyMs: Int? = selectedNode(members, groups, selectedId)?.latencyMs,
    val compared: String? = null,
    val states: Map<String, RvMemberState> = emptyMap(),
    val switches: RvScoreSwitches? = null,
    val empty: Boolean = false,
) {
    val selected: RvNode? = selectedNode(members, groups, selectedId)

    /** This group as a member row, for a card that offers it without another group listing it. */
    fun asMember() = RvMemberGroup(id, name, kind, tcpLeaf ?: selected, latencyMs, udpLeaf != null && udpLeaf.id != tcpLeaf?.id, empty)

    /** The node members fastest first by their last test; a node whose last test timed out comes last. */
    val byLatency: List<RvNode> = members.sortedWith(compareBy(nullsLast()) { it.latencyMs })

    /** The node [memberId] stands for: a node member itself, or the node a member group ends on. */
    fun nodeOf(memberId: String): RvNode? = members.firstOrNull { it.id == memberId } ?: groups.firstOrNull { it.id == memberId }?.node

    /** The group once [memberId] is chosen here, before honk measured it there. */
    fun choosing(memberId: String) = RvPolicyGroup(id, name, kind, members, memberId, groups, latencyMs = null)

    /**
     * The nodes a member carries, so that selecting that member picks them: the node members and each member group's node.
     * A member group whose TCP and UDP choices end on two nodes ([RvMemberGroup.apart]) carries neither: it is chosen as
     * itself, so one leaf never stands for both networks (as [dev.doona.android.feature.policies.memberFor] selects).
     */
    val carried: Set<String> get() = members.mapTo(HashSet()) { it.id } + groups.filter { !it.apart }.mapNotNull { it.node?.id }

    /** Whether TCP and UDP end on nodes in two known places, so no one flag stands for the group. */
    val splitPlaces: Boolean get() = tcpLeaf?.place?.mapped == true && udpLeaf?.place?.mapped == true && tcpLeaf.place != udpLeaf.place
}

/** Score's last automatic switch, at [lastAt] for [reason], and how many trial switches it [reversed]; null where honk gives none. */
@Immutable
internal class RvScoreSwitches(val lastAt: Long?, @StringRes val reason: Int?, val reversed: String?)

/** How far Score's comparison got with one member, as honk reports it. */
internal enum class RvMemberState(@StringRes val label: Int) {
    Compared(R.string.rv_score_member_compared),
    Pending(R.string.rv_score_evaluating),
    Uncompared(R.string.rv_score_member_uncompared),
    Excluded(R.string.rv_score_member_excluded),
}

private fun selectedNode(members: List<RvNode>, groups: List<RvMemberGroup>, selectedId: String): RvNode? =
    members.firstOrNull { it.id == selectedId } ?: groups.firstOrNull { it.id == selectedId }?.node

/**
 * A group listed as another group's member: its id, its name, how it picks, the node its own TCP choice ends on (null
 * for none), that node's latency as [RvPolicyGroup.latencyMs] has it, whether its UDP choice ends on another node ([apart])
 * and whether it has no node to send through, in itself or in any group it lists ([empty]): chosen, it would carry nothing.
 */
@Immutable
internal data class RvMemberGroup(
    val id: String,
    val name: RvLabel,
    val kind: RvGroupKind,
    val node: RvNode?,
    val latencyMs: Int? = node?.latencyMs,
    val apart: Boolean = false,
    val empty: Boolean = false,
)

/** What a rule matches. */
internal sealed interface RvRuleMatch {
    /** A set of domains, by the first of them and how many there are; the set is one rule. */
    class Domains(val first: String, val count: Int) : RvRuleMatch

    /** The addresses a GeoIP database places in the country [code]. */
    class GeoIp(val code: String) : RvRuleMatch

    /** The private address ranges. */
    data object Lan : RvRuleMatch

    /** The last rule: whatever no rule above matched. */
    data object Rest : RvRuleMatch

    /** One value of a kind a rule can be written in: a full domain, a suffix, a keyword or an IP range. */
    class Value(val kind: RvMatchKind?, val value: String) : RvRuleMatch

    /** A GeoSite category: the core has no GeoSite data yet, so such a rule is skipped and counted (D34). */
    class GeoSite(val category: String) : RvRuleMatch
}

/** The ways a rule can match, as the rule page offers them. */
internal enum class RvMatchKind(@StringRes val label: Int) {
    Full(R.string.rv_policy_match_full),
    Suffix(R.string.rv_policy_match_suffix),
    Keyword(R.string.rv_policy_match_keyword),
    Cidr(R.string.rv_policy_match_cidr),
    GeoIpCn(R.string.rv_policy_match_geoip_cn),
    Private(R.string.rv_policy_lan_kind),
}

/** Whether a rule routes: in use, turned off by the user, or skipped because the core cannot match it yet (D34). */
internal enum class RvRuleState { On, Off, Skipped }

/**
 * Where a rule's flows end when it names no group of the profile: sent out directly (直連), refused (拒絕, honk's REJECT),
 * or sent to a group the profile does not have, which the page names as missing rather than as 直連.
 */
internal enum class RvRuleEnd { Direct, Reject, Missing }

/**
 * A rule as the 策略 page lists it: what it matches, the group it sends to, and its bytes today, null where they are not
 * counted (honk keeps no bytes per rule, so its rows show 「—」: owner, 2026-11-27, keep-1127). With no [group], [end]
 * says where its flows end.
 */
@Immutable
internal class RvPolicyRule(
    val match: RvRuleMatch,
    val group: RvPolicyGroup?,
    val bytes: Long?,
    val state: RvRuleState = RvRuleState.On,
    val end: RvRuleEnd = RvRuleEnd.Direct,
)

/**
 * The page's own state: the mode (null while honk publishes none), whether honk takes a mode switch now ([modeWritable]), the group or node 全域 is pinned
 * to ([globalTarget], by id; null leaves 全域's list on the main group's choice), the two switches, whether 封鎖廣告 can be
 * switched ([adsWritable]; not in a flat DNS table), each selector's choice where the user changed it, and the order of 全域's node list, kept here so the tab shows its last choice when the user
 * comes back.
 */
@Immutable
internal data class RvPolicyState(
    val mode: RvRouteMode? = RvRouteMode.Rule,
    val blockAds: Boolean = true,
    val blockQuic: Boolean = false,
    val choices: Map<String, String> = emptyMap(),
    val nodeSort: RvNodeSort = RvNodeSort.Latency,
    val globalTarget: String? = null,
    val modeWritable: Boolean = true,
    val adsWritable: Boolean = true,
) {
    fun group(group: RvPolicyGroup): RvPolicyGroup = choices[group.id]?.let(group::choosing) ?: group

    fun choose(groupId: String, nodeId: String) = copy(choices = choices + (groupId to nodeId))
}

/** The id a rule targets to send its traffic out directly, as a group's id names the group. */
internal const val RV_DIRECT = "direct"

/** A native honk rule's `block` target, as [RV_DIRECT] is its `direct`. */
internal const val RV_BLOCK = "block"

/**
 * A DNS server the config declares in `dns.upstream`: its [name], which rules send to, its [address] as written and its
 * tag [via] (a group, a node or `direct`), null without one.
 */
@Immutable
internal data class RvDnsServer(val name: String, val address: String, val via: String? = null)
