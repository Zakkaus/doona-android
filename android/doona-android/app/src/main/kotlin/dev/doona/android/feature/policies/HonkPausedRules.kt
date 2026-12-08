package dev.doona.android.feature.policies

import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkRule
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.HonkSourceAt
import dev.doona.android.honk.HonkSpan
import dev.doona.android.honk.daeCode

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
    val found = mutableListOf<HonkPausedRule>()
    var depth = 0
    var routing = false
    source.content.lines().forEachIndexed { i, line ->
        val code = daeCode(line)
        if (routing && depth == 1 && code.isEmpty()) {
            val raw = line.trim()
            if (raw.startsWith(PAUSED)) found += HonkPausedRule(pausedAt(source, i + 1, line), raw.substring(PAUSED.length))
        }
        if (depth == 0 && ROUTING_OPEN.matches(code)) routing = true
        depth += braces(code)
        if (depth <= 0) {
            depth = 0
            routing = false
        }
    }
    found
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

/** How much [code] opens braces, outside quotes. */
private fun braces(code: String): Int {
    var quote: Char? = null
    var count = 0
    code.forEach {
        when {
            quote != null -> if (it == quote) quote = null
            it == '\'' || it == '"' -> quote = it
            it == '{' -> count++
            it == '}' -> count--
        }
    }
    return count
}

private val ROUTING_OPEN = Regex("""routing\s*\{""")
