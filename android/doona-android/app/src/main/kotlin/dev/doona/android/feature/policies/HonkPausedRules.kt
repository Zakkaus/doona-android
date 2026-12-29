package dev.doona.android.feature.policies

import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRule
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkRule
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.HonkSourceAt
import dev.doona.android.honk.HonkSpan
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.daeBraces
import dev.doona.android.honk.daeCode
import dev.doona.android.honk.unquoted

/**
 * A rule paused on 全部規則: its original text follows [PAUSED] in a top-level `routing` block,
 * which honk does not load, so its `GET /rules` does not list it (owner, q-rule-paused 2026-11-26).
 */
internal class HonkPausedRule(val source: HonkSourceAt, val expression: String) {
    val outbound: String
        get() {
            val target = topLevel(daeCode(expression), "->", limit = 2).getOrNull(1).orEmpty()
            return if (target.substringBefore('(').trimEnd() == RV_DIRECT) RV_DIRECT else target.removeSuffix("(must)").trimEnd()
        }
}

/** One row of 全部規則: a rule honk runs, or one paused in its file. */
internal sealed interface HonkRuleEntry {
    val at: HonkSourceAt?

    class Loaded(val rule: HonkRule) : HonkRuleEntry {
        override val at: HonkSourceAt? get() = rule.source
    }

    class Paused(val rule: HonkPausedRule) : HonkRuleEntry {
        override val at: HonkSourceAt get() = rule.source
    }
}

/** The comment that marks a paused rule; plain comments, examples included, are never rules. */
internal const val PAUSED = "# doona:paused "

/**
 * Every paused rule in [config]'s files, file by file in line order: a [PAUSED] line directly inside a top-level
 * `routing { }`.
 */
internal fun pausedRules(config: HonkConfig): List<HonkPausedRule> = config.files.flatMap { source ->
    val lines = source.content.lines()
    codelessLines(lines, "routing").mapNotNull { i ->
        val raw = lines[i].trim()
        if (raw.startsWith(PAUSED)) HonkPausedRule(pausedAt(source, i + 1, lines[i]), raw.substring(PAUSED.length)) else null
    }
}

/**
 * Writes [name] in every paused routing rule of honk's files that sends to one of [former], the names a group had
 * before: honk renames the rules it runs, not the comments. One write per file that changes, nothing else in it.
 */
internal suspend fun NativeConfig.renamePaused(former: Set<String>, name: String) {
    val config = config()
    pausedRules(config).groupBy { it.source.sourceId }.forEach { (id, rules) ->
        val source = config.files.first { it.id == id }
        val lines = source.content.split('\n').toMutableList()
        rules.forEach { lines[it.source.line - 1] = lines[it.source.line - 1].retargeted(former, name) }
        val content = lines.joinToString("\n")
        if (content != source.content) replace(source, content)
    }
}

/** This paused line with [name] for its target where that is one of [former]; quotes, `(must)` and comments stay. */
private fun String.retargeted(former: Set<String>, name: String): String {
    val from = indexOf(PAUSED) + PAUSED.length
    val code = daeCode(substring(from))
    val target = topLevel(code, "->", limit = 2).getOrNull(1) ?: return this
    // Only `(must)` may follow a name: `proxy(EU)` is another group's.
    val written = target.removeSuffix("(must)").trimEnd()
    if (written.unquoted() !in former) return this
    val start = indexOf(code, from) + code.length - target.length
    return replaceRange(start, start + written.length, written.replace(written.unquoted(), name))
}

/**
 * The 0-based indices of the [lines] without code, comments among them, directly inside a block at [path], by the braces
 * honk reads: a block may share its opening line with a statement, and its closing line with another block.
 */
private fun codelessLines(lines: List<String>, vararg path: String): List<Int> = buildList {
    val open = mutableListOf<String>()
    lines.forEachIndexed { index, line ->
        val code = daeCode(line)
        if (code.isEmpty() && open == path.toList()) add(index)
        var start = 0
        daeBraces(code).forEachIndexed { at, brace ->
            if (brace == '{') open += code.substring(start, at).trim()
            if (brace == '}') open.removeLastOrNull()
            if (brace != ' ') start = at + 1
        }
    }
}

/**
 * [rules] (honk's order, the fallback last) with [paused] put back where they are written: before the first rule of
 * the same file below it, else after the last one above it, else before the fallback.
 */
internal fun withPaused(rules: List<HonkRule>, paused: List<HonkPausedRule>): List<HonkRuleEntry> {
    val entries = rules.map<HonkRule, HonkRuleEntry> { HonkRuleEntry.Loaded(it) }.toMutableList()
    fun isFallback(entry: HonkRuleEntry) = entry is HonkRuleEntry.Loaded && entry.rule.isFallback
    paused.forEach { rule ->
        val same = entries.indices.filter { !isFallback(entries[it]) && entries[it].at?.sourceId == rule.source.sourceId }
        val below = same.firstOrNull { entries[it].at!!.line > rule.source.line }
        val above = same.lastOrNull { entries[it].at!!.line < rule.source.line }
        val fallback = entries.indexOfFirst(::isFallback).takeIf { it >= 0 } ?: entries.size
        entries.add(below ?: above?.plus(1) ?: fallback, HonkRuleEntry.Paused(rule))
    }
    return entries
}

/** Where [line], line [number] of [source], writes its comment, as honk places a statement: byte columns. */
private fun pausedAt(source: HonkSource, number: Int, line: String): HonkSourceAt {
    val start = line.takeWhile(Char::isWhitespace).encodeToByteArray().size + 1
    val span = HonkSpan(number, start, number, line.trimEnd().encodeToByteArray().size + 1)
    return HonkSourceAt(source.path, source.id, number, null, span, source.sha256)
}

private const val PAUSED_DNS_ID = "paused:"
internal val DNS_ACTIONS = setOf("reject", "accept", "asis")
private val DNS_LISTS = listOf("request", "response")

/** A comment line of a DNS list that holds a paused rule ([PAUSED]). */
private val PAUSED_DNS = Regex("""^#\s*doona:paused\s+(\S.*)$""")

/** Whether this DNS rule is a [pausedDnsRules] one: a comment in its file, which honk does not run. */
internal val HonkDnsRule.isPaused: Boolean get() = id.startsWith(PAUSED_DNS_ID)

/**
 * [this] with the rules paused in [config]'s `dns.routing` lists put back where they are written, as [withPaused] does
 * for routing rules. A paused rule has the id `paused:<source>:<line>`, [isPaused], and no honk index.
 */
internal fun HonkDnsRules.withPaused(config: HonkConfig): HonkDnsRules {
    val (request, response) = DNS_LISTS.map { list -> pausedDnsRules(config, list) }
    return HonkDnsRules(generationId, pausedDnsPlaced(this.request, request), pausedDnsPlaced(this.response, response), requestFallbackAnchor, responseFallbackAnchor, routing, nodeHost, resolvers)
}

private fun pausedDnsPlaced(rules: List<HonkDnsRule>, paused: List<HonkDnsRule>): List<HonkDnsRule> {
    val entries = rules.toMutableList()
    paused.forEach { rule ->
        val at = checkNotNull(rule.source)
        val same = entries.indices.filter { !entries[it].isFallback && entries[it].source?.sourceId == at.sourceId }
        val below = same.firstOrNull { entries[it].source!!.line > at.line }
        val above = same.lastOrNull { entries[it].source!!.line < at.line }
        val fallback = entries.indexOfFirst { it.isFallback }.takeIf { it >= 0 } ?: entries.size
        entries.add(below ?: above?.plus(1) ?: fallback, rule)
    }
    return entries
}

internal fun pausedDnsRules(config: HonkConfig, list: String): List<HonkDnsRule> = config.files.flatMap { source ->
    val lines = source.content.lines()
    codelessLines(lines, "dns", "routing", list).mapNotNull { i ->
        val raw = lines[i].trim()
        val expression = PAUSED_DNS.matchEntire(raw)?.groupValues?.get(1)?.let(::daeCode) ?: return@mapNotNull null
        // As honk names a running rule's server: without the quotes the file may write.
        val target = expression.substringAfterLast("->").trim().unquoted()
        val action = target.takeIf { it in DNS_ACTIONS } ?: "upstream"
        HonkDnsRule("$PAUSED_DNS_ID${source.id}:${i + 1}", -1, expression, action, target.takeIf { action == "upstream" }, pausedAt(source, i + 1, lines[i]), "rule")
    }
}
