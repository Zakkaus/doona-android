package dev.doona.android.honk

/**
 * The group block honk declares at [span] of its configuration [text] (`groups.md`: `name { ... }` in `group { ... }`),
 * from the line that opens it to the one that closes it; null for one written on a single line.
 */
internal fun daeGroup(text: String, span: HonkSpan): DaeGroup? =
    if (span.endLine > span.startLine) DaeGroup(text.split("\n"), span.startLine..span.endLine - 2) else null

/** [text] with each group declared at a span of [joins] taking the node names listed for it, a `filter: name('…')` line each. */
internal fun daeJoined(text: String, joins: List<Pair<HonkSpan, List<String>>>): String =
    // From the bottom up: each adds lines, which would move the spans below it.
    joins.sortedByDescending { it.first.startLine }.fold(text) { current, (span, names) -> daeGroup(current, span)?.withNodes(names) ?: current }

/**
 * The first group of [text] with a `subtag(…)` filter, negated or not, that names a subscription [name] but not one
 * named [renamed]; null for none.
 */
internal fun daeSubtagUser(text: String, name: String, renamed: String): String? {
    // Each brace ends its line, so that a block written on a single line reads as any other.
    val lines = text.lines().flatMap { line ->
        val code = daeCode(line)
        val braces = daeBraces(code)
        code.indices.joinToString("") {
            if (braces[it] == '{') {
                "{\n"
            } else if (braces[it] == '}') {
                "\n}\n"
            } else {
                code[it].toString()
            }
        }.lines()
    }
    return daeChildren(lines.joinToString("\n"), "group").firstOrNull { (_, at) ->
        lines.slice(at).flatMap { SUBTAG.findAll(daeCode(it)) }.any { filter -> filter.groupValues[1].let { it.takes(name) && !it.takes(renamed) } }
    }?.first?.unquoted()
}

/** Whether one of these `subtag` arguments takes [name]: the name itself, a `keyword:` in it or a `regex:` found in it. */
private fun String.takes(name: String): Boolean = SUBTAG_ARGUMENT.findAll(this).any { argument ->
    val (kind, written) = argument.destructured
    val value = written.trim().unquoted()
    when (kind) {
        "keyword:" -> value in name
        "regex:" -> runCatching { Regex(value).containsMatchIn(name) }.getOrDefault(false)
        else -> value == name
    }
}

private val SUBTAG = Regex("""\bsubtag\(((?:'[^']*'|"[^"]*"|[^'")])*)\)""")
private val SUBTAG_ARGUMENT = Regex("""\s*(keyword:|regex:)?\s*('[^']*'|"[^"]*"|[^,'"\s][^,'"]*)""")

/** One group's block: its body's [lines][body], between the line that opens it and the one that closes it. */
internal class DaeGroup internal constructor(private val lines: List<String>, private val body: IntRange) {
    private val filters = body.filter { daeCode(lines[it]).let { code -> code.startsWith("filter") && code.drop(FILTER.length).trimStart().startsWith(":") } }

    /**
     * Whether the group takes every node: one with neither node filters nor nested groups does (`groups.md`, Filter
     * resolution, rule 5), so a name filter would shrink it to that one node.
     */
    val takesEvery: Boolean get() = filters.isEmpty()

    /** The whole text with a `filter: name('…')` line for each of [names] after the group's last filter. */
    fun withNodes(names: List<String>): String {
        val after = filters.lastOrNull() ?: (body.first - 1)
        val like = filters.lastOrNull() ?: body.firstOrNull { daeCode(lines[it]).isNotEmpty() }
        val indent = like?.let { lines[it].takeWhile(Char::isWhitespace) } ?: (lines[body.first - 1].takeWhile(Char::isWhitespace) + "    ")
        val added = names.map { "${indent}filter: name(${it.daeQuoted()})" }
        return (lines.take(after + 1) + added + lines.drop(after + 1)).joinToString("\n")
    }

    private companion object {
        const val FILTER = "filter"
    }
}
