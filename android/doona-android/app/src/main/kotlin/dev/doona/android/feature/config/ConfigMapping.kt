package dev.doona.android.feature.config

import dev.doona.android.designsystem.rv.RvDiffFile
import dev.doona.android.feature.model.RV_BLOCK
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.policies.HonkPolicyRead
import dev.doona.android.feature.policies.honkUpstreams
import dev.doona.android.feature.policies.pausedRules
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkRevision
import dev.doona.android.honk.HonkRevisionFile
import dev.doona.android.honk.Node
import dev.doona.android.honk.epochMs

/** The text of the UTF-8 bytes `[start, end)` of [text]. */
internal fun rvSpanText(text: String, start: Int, end: Int): String = text.encodeToByteArray().decodeToString(start, end)

/** honk's files as the pages list them: the entry, then the includes in load order, each under the file that names it. */
internal fun rvConfigFiles(config: HonkConfig): List<RvConfigFile> {
    val paths = config.sources.associate { it.id to it.path }
    return config.files.map { RvConfigFile(it.path, it.parentId?.let(paths::get), it.lineCount) }
}

/** [nodes] without the `direct` and `block` honk lists as nodes of its own: the nodes the user has. */
internal fun userNodes(nodes: List<Node>): List<Node> = nodes.filterNot { it.providerId == null && (it.name == RV_DIRECT || it.name == RV_BLOCK) }

/**
 * The overview of honk's accepted [config], loaded when its entry was: its files, what honk runs ([policies], the DNS
 * servers of the files, the DNS rules [dns]), and the omissions honk explicitly reports: DNS rules, node and
 * subscription entries, group filters and unknown statements, each in its file even when honk gives no line. Nodes
 * are the user's ([userNodes]); rules count as 策略 counts them: every rule honk runs, the fallback too, and the paused.
 */
internal fun rvConfigState(config: HonkConfig, policies: HonkPolicyRead, dns: HonkDnsRules, nowEpochMs: Long): RvConfigState = RvConfigState(
    rev = config.revision,
    appliedAtEpochMs = epochMs(config.main.loadedAt),
    files = rvConfigFiles(config),
    summary = RvConfigSummary(
        subscriptions = policies.subscriptions.size,
        nodes = userNodes(policies.nodes).size,
        groups = policies.groups.size,
        trafficRules = policies.rules.rules.size + pausedRules(config).size,
        dnsUpstreams = honkUpstreams(config).size,
        dnsRequestRules = dns.request.size,
        dnsResponseRules = dns.response.size,
    ),
    skipped = config.files.let { files ->
        config.diagnostics.mapNotNull { diagnostic ->
            val reason = when (diagnostic.code) {
                "unsupported-dns-condition" -> RvSkipReason.DnsCondition
                "invalid-dns-rule", "invalid-dns-network", "incomplete-dns-rule", "invalid-qtype", "trailing-matcher-text" -> RvSkipReason.InvalidDnsRule
                "invalid-node-entry", "trailing-entry-text" -> RvSkipReason.InvalidEntry
                "unknown-statement", "unknown-block", "unknown-key" -> RvSkipReason.UnknownStatement
                "legacy-config-warning" -> if (diagnostic.message in GROUP_FILTER_IGNORED) RvSkipReason.GroupFilter else return@mapNotNull null
                else -> return@mapNotNull null
            }
            val source = files.firstOrNull { it.id == diagnostic.sourceId }
            val line = diagnostic.line?.takeIf { source != null && it in 1L..source.lineCount.toLong() }?.toInt()
            val text = line?.let { source?.content?.splitToSequence("\r\n", "\n")?.elementAtOrNull(it - 1) }
            RvSkipped(text.orEmpty(), source?.path, line?.takeIf { text != null }, listOf(reason))
        }
    },
    nowEpochMs = nowEpochMs,
)

/** honk's messages for a group filter it ignores (`legacy-config-warning` on `groups.filter`). */
private val GROUP_FILTER_IGNORED = setOf(
    "group(...) is unterminated; ignored",
    "group(...) must be the whole filter line; ignored",
    "honk could not parse this filter; ignored",
)

/** A revision of honk's configuration db: `import`, `activate` (a restore) or `write` (an edit), and its name. */
internal fun rvRevision(revision: HonkRevision): RvRevision = RvRevision(
    rev = revision.revision,
    appliedAtEpochMs = epochMs(revision.createdAt),
    origin = when (revision.origin) {
        "import" -> RvRevisionOrigin.Import
        "activate" -> RvRevisionOrigin.Restore
        else -> RvRevisionOrigin.Edit
    },
    name = revision.name,
)

/**
 * [revisions] as 版本紀錄 lists them. honk does not record which revision a restore activated: a restore names the
 * source [restores] noted when doona made it, else the one older revision with its content hash, and none when several
 * have it.
 */
internal fun rvRevisions(revisions: List<HonkRevision>, restores: Map<Long, Long>): List<RvRevision> = revisions.map { revision ->
    val row = rvRevision(revision)
    if (row.origin != RvRevisionOrigin.Restore) return@map row
    val older = revisions.filter { it.revision < revision.revision }
    // A noted source honk still holds has the restore's content; one honk dropped since is taken as noted.
    val noted = restores[revision.revision]?.takeIf { source -> source < revision.revision && older.none { it.revision == source && it.sha256 != revision.sha256 } }
    // honk-gap:rev-restored-from
    row.copy(restored = noted ?: older.singleOrNull { it.sha256 == revision.sha256 }?.revision)
}

/**
 * What restoring [target] changes against the [head]'s stored files, one diff per file that differs, the head's files
 * first; a file one side lacks is empty there. Null when a file is past the preview budget.
 */
internal fun rvRestoreDiff(head: List<HonkRevisionFile>, target: List<HonkRevisionFile>): List<RvDiffFile>? {
    val before = head.associate { it.path to it.content }
    val after = target.associate { it.path to it.content }
    return (before.keys + after.keys).flatMap { path -> rvLineDiff(path, before[path].orEmpty(), after[path].orEmpty()) ?: return null }
}
