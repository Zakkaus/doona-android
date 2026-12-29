package dev.doona.android.feature.policies

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkFallbackAnchor
import dev.doona.android.honk.HonkRule
import dev.doona.android.honk.HonkRules
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.HonkSourceAt
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.daeBlock
import dev.doona.android.honk.daeCode

/**
 * A statement honk reports (a routing or DNS rule) at its span of its file, characters [start] to [end] over one line or
 * several: the edits the rule pages write, each the file and its new text, which honk checks before it takes it.
 */
internal class HonkStatementAt(val source: HonkSource, private val start: Int, private val end: Int) {
    private val content = source.content
    private val lineStart = content.lastIndexOf('\n', start - 1) + 1

    /** Where the statement's last line ends, before its `\n` or `\r\n`. */
    private val lineEnd = content.indexOf('\n', end).let { if (it < 0) content.length else it }.let { if (it > end && content[it - 1] == '\r') it - 1 else it }
    private val ending = if (content.startsWith("\r", lineEnd)) "\r" else ""
    private val indent = content.substring(lineStart, start).takeWhile(Char::isWhitespace)

    /** Whether the statement starts its first line, and whether only a comment follows it on its last. */
    private val leads = content.substring(lineStart, start).isBlank()
    private val trails = daeCode(content.substring(end, lineEnd)).isEmpty()

    /** The statement with the comment after it. */
    private val text = content.substring(start, if (trails) lineEnd else end)

    /** The statement as written, on one line, its comments dropped. */
    val code: String get() = content.substring(start, end).lines().map(::daeCode).filter(String::isNotEmpty).joinToString(" ")

    /** The indent of the statement on a line of its own: one level inside the line it shares with an opening brace. */
    private val ownIndent = if (leads) indent else "$indent    "

    /**
     * The file with [text] in place of the statement, the comment after it kept. A [text] that is a comment (a paused
     * rule) gets a line of its own, apart from a brace the statement shares its line with.
     */
    fun replaced(text: String): Pair<HonkSource, String> {
        val comment = text.startsWith("#")
        val before = if (comment && !leads) "$ending\n$ownIndent" else ""
        val after = if (comment && !trails) "$ending\n$indent" else ""
        return source to content.replaceRange(start, end, before + text + after)
    }

    /** The file with the statement as one [marker] comment line, the comments inside it on lines of their own above. */
    fun commented(marker: String): Pair<HonkSource, String> {
        val inner = content.substring(start, end).lines().mapNotNull { it.trim().removePrefix(daeCode(it)).trim().ifEmpty { null } }
        return replaced(inner.joinToString("") { "$it$ending\n$ownIndent" } + marker + code)
    }

    /** The file without the statement, its lines too when it has them to itself. */
    fun removed(): Pair<HonkSource, String> {
        if (!leads || !trails) return source to content.removeRange(start, end)
        val next = content.indexOf('\n', end)
        return source to if (next < 0) content.substring(0, (lineStart - 1).coerceAtLeast(0)) else content.removeRange(lineStart, next + 1)
    }

    /**
     * The file with each of [texts] on a line of its own before the statement, in order; [base] is the file, or the
     * file with statements already added below this one. With [above], the lines of the file's paused rules, they go
     * above the comment lines that describe the statement too, when it starts its line.
     */
    fun before(texts: List<String>, base: String = content, above: Set<Int>? = null): Pair<HonkSource, String> {
        // A zero-width span is a section's anchor, before its closing brace: the statements go one level inside it.
        val inner = if (start == end) "$indent    " else indent
        return source to if (leads) {
            val at = if (above == null) lineStart else content.lastIndexOf('\n', top(above)) + 1
            base.replaceRange(at, at, texts.joinToString("") { "$inner$it$ending\n" })
        } else {
            base.replaceRange(start, start, texts.joinToString("") { "$ending\n$inner$it" } + "$ending\n$indent")
        }
    }

    /**
     * The file with this statement and [other] (elsewhere in the same file) in each other's place, each with its
     * comment: a comment describes its statement.
     */
    fun swapped(other: HonkStatementAt): Pair<HonkSource, String> {
        if (other.source.id != source.id) throw EngineException(ErrorCode.InvalidArgument)
        val (first, second) = listOf(this, other).sortedBy { it.start }
        return source to content.substring(0, first.start) + second.text + content.substring(first.start + first.text.length, second.start) +
            first.text + content.substring(second.start + second.text.length)
    }

    fun movedPast(other: HonkStatementAt, rules: Set<Int>): Pair<HonkSource, String> =
        if (leads && trails && other.leads && other.trails) movedLinesPast(other, rules) else swapped(other)

    /**
     * The file with this statement moved past [other] (elsewhere in the same file): to just after it when it is below,
     * or just before it when above. Each goes with its comments ([withCommentsAbove]); [rules] are the 1-based first
     * lines of the file's rules, a paused rule's comment among them, which no other statement takes.
     */
    fun movedLinesPast(other: HonkStatementAt, rules: Set<Int>): Pair<HonkSource, String> {
        if (other.source.id != source.id) throw EngineException(ErrorCode.InvalidArgument)
        val lines = content.split('\n')
        return source to linesMoved(lines, withCommentsAbove(lines, rows, rules), withCommentsAbove(lines, other.rows, rules))
    }

    /**
     * [movedLinesPast] for statements that may share a line with a brace or another statement: only the statement's own
     * text moves then, to a line of its own, and what shares its line stays.
     */
    fun draggedPast(other: HonkStatementAt, rules: Set<Int>): Pair<HonkSource, String> {
        if (leads && trails && other.leads && other.trails) return movedLinesPast(other, rules)
        if (other.source.id != source.id) throw EngineException(ErrorCode.InvalidArgument)
        val from = top(rules)
        val until = start + text.length
        val moved = content.substring(from, until)
        val line = "$ending\n" + if (other.leads) other.indent else ownIndent
        val cut = if (leads && trails) content.lastIndexOf('\n', from) + 1 until content.indexOf('\n', end) + 1 else from until until
        return source to if (other.start > start) {
            val at = other.start + other.text.length
            content.replaceRange(at, at, line + moved + if (other.trails) "" else line).removeRange(cut)
        } else {
            val at = other.top(rules)
            content.removeRange(cut).replaceRange(at, at, (if (other.leads) "" else line) + moved + line)
        }
    }

    /** Where the statement starts, with the comment lines above it when it starts its line. */
    private fun top(rules: Set<Int>): Int {
        if (!leads) return start
        val lines = content.split('\n')
        val first = withCommentsAbove(lines, rows, rules).first
        return lines.take(first).sumOf { it.length + 1 } + lines[first].takeWhile(Char::isWhitespace).length
    }

    /** The 0-based lines the statement is written on. */
    private val rows: IntRange get() = content.take(start).count { it == '\n' }..content.take(end).count { it == '\n' }
}

internal class HonkRuleInsertion<D> {
    private var held: Candidate<D>? = null

    suspend fun write(native: NativeConfig, config: HonkConfig, generation: String, draft: D, insert: (D) -> Pair<HonkSource, String>): Boolean {
        val previous = held
        val landed = previous?.landed(config)
        if (landed == null && config.generationId != generation) return false
        val candidate = if (previous != null && landed != null) previous.revised(landed, draft) else Candidate(draft, insert, insert(draft))
        val (source, text) = candidate.file
        try {
            if (source.content != text) native.replace(source, text)
        } catch (error: EngineException) {
            if (error.code == ErrorCode.Unconfirmed) held = candidate
            throw error
        }
        held = null
        return true
    }

    private class Candidate<D>(val draft: D, val insert: (D) -> Pair<HonkSource, String>, val file: Pair<HonkSource, String>, val lastLanded: String? = null) {
        fun landed(config: HonkConfig): HonkSource? = config.sources.firstOrNull { it.id == file.first.id && (it.content == file.second || it.content == lastLanded) }

        fun revised(source: HonkSource, draft: D): Candidate<D> {
            // Rebuild from before the insert to keep the statement in the same place.
            val text = if (draft == this.draft) file.second else insert(draft).second
            return Candidate(draft, insert, source to text, source.content)
        }
    }
}

/**
 * [block] (0-based [lines]) with the comment lines directly above it, which describe it, so move and go with it: up to a
 * blank line or a line of [stops] (1-based).
 */
internal fun withCommentsAbove(lines: List<String>, block: IntRange, stops: Set<Int> = emptySet()): IntRange {
    var first = block.first
    while (first > 0 && lines[first - 1].isNotBlank() && daeCode(lines[first - 1]).isEmpty() && first !in stops) first--
    return first..block.last
}

/** [lines] joined, with those of [block] moved past [anchor]: to just after it when it is below, else just before it. */
internal fun linesMoved(lines: List<String>, block: IntRange, anchor: IntRange): String {
    val rest = lines.filterIndexed { i, _ -> i !in block }
    val insert = if (anchor.first > block.last) anchor.last + 1 - block.count() else anchor.first
    return (rest.take(insert) + lines.slice(block) + rest.drop(insert)).joinToString("\n")
}

/**
 * The statement [at] names in [config]. Its file must still be the bytes [at] was read from, else the file changed:
 * [ErrorCode.Busy].
 */
internal fun statementAt(config: HonkConfig, at: HonkSourceAt?): HonkStatementAt {
    val span = at?.span ?: throw EngineException(ErrorCode.InvalidArgument)
    val source = config.spanned(at.sourceId, at.sha256)
    val (start, end) = span.chars(source.content)
    return HonkStatementAt(source, start, end)
}

/**
 * The lines routing [rule] spans when written over several, as (line number, text). Null for a rule on one line, or when
 * its file changed since honk read it.
 */
internal fun statementLines(config: HonkConfig, rule: HonkRule): List<Pair<Int, String>>? {
    val at = rule.source ?: return null
    val span = at.span?.takeIf { it.endLine > it.startLine } ?: return null
    val lines = config.source(at.sourceId, at.sha256)?.content?.lines() ?: return null
    return (span.startLine..span.endLine).map { it to lines[it - 1].trimEnd() }
}

/** Where a new routing rule goes: before the explicit fallback, else at the section's anchor; null with no section. */
internal val HonkRules.fallbackPlace: HonkSourceAt? get() = rules.lastOrNull { it.isFallback }?.source ?: fallback.source ?: fallbackAnchor?.place

/** A section's [HonkFallbackAnchor] as the place [insertStatements] writes before. */
internal val HonkFallbackAnchor.place: HonkSourceAt get() = HonkSourceAt("", sourceId, insertAt.startLine, null, insertAt, sha256)

/**
 * The file with [texts] as new statements of the block at [path]: before [fallback] (the explicit fallback, or the
 * section's anchor), else last in the last file's block, made with whatever levels are missing at the end of the entry file when no file has one.
 */
internal fun insertStatements(config: HonkConfig, fallback: HonkSourceAt?, texts: List<String>, vararg path: String, above: Set<Int>? = null): Pair<HonkSource, String> {
    val (source, text) = if (fallback != null) statementAt(config, fallback).before(texts, above = above) else appended(config, texts, path)
    if (!source.writable) throw EngineException(ErrorCode.NonNativeSource)
    return source to text
}

private fun appended(config: HonkConfig, texts: List<String>, path: Array<out String>): Pair<HonkSource, String> {
    var lines = texts
    for (depth in path.size downTo 1) {
        val level = path.copyOfRange(0, depth)
        val file = config.files.lastOrNull { daeBlock(it.content, *level) != null }
        if (file == null) {
            lines = listOf("${path[depth - 1]} {") + lines.map { "    $it" } + "}"
            continue
        }
        val all = file.content.split('\n')
        val close = daeBlock(file.content, *level)!!.last + 1
        val ending = if (all[close].endsWith('\r')) "\r" else ""
        val indent = all[close].takeWhile(Char::isWhitespace) + "    "
        return file to (all.take(close) + lines.map { indent + it + ending } + all.drop(close)).joinToString("\n")
    }
    val main = config.main
    return main to main.content + (if (main.content.isEmpty() || main.content.endsWith('\n')) "" else "\n") + lines.joinToString("\n", postfix = "\n")
}
