package dev.doona.android.feature.policies

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkDnsTableRule
import dev.doona.android.honk.HonkDnsUpstreams
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.daeBlock
import dev.doona.android.honk.daeCode
import dev.doona.android.honk.daeDepth
import dev.doona.android.honk.daeQuoted
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.net.URI

internal suspend fun readDns(api: NativeApi, config: HonkConfig = NativeConfig(api).config()): HonkUpstream? = coroutineScope {
    val routing = NativeRouting(api)
    val servers = async { routing.dnsUpstreams() }
    val dns = routing.dnsRules()
    if (config.generationId != dns.generationId) throw EngineException(ErrorCode.Busy)
    val upstreams = servers.await()
    if (config.generationId != upstreams.generationId) throw EngineException(ErrorCode.Busy)
    fallbackUpstream(honkUpstreams(config, upstreams), dns)
}

/**
 * A DNS server a honk file declares as `name: 'address' [-> via]`, or with `outbound:` in place of `->`. honk always
 * sends its queries through [via], a group or node, or directly for `direct`; with no [via] that traffic follows the
 * traffic routing rules. The declaration is characters [start] to [end] of [source].
 */
internal class HonkUpstream(val name: String, val address: String, val via: String?, val source: HonkSource, val start: Int, val end: Int)

/** The DNS servers honk lists as declared, each with what [config]'s file writes for it ([honkUpstreams]). */
internal fun readUpstreams(api: NativeApi, config: HonkConfig): List<HonkUpstream> = honkUpstreams(config, NativeRouting(api).dnsUpstreams())

/**
 * The declared servers of [read] in file order: honk leaves their addresses out, so each is read from [config] at its
 * span, whose file must be the bytes honk read ([ErrorCode.Busy] else). honk's built-in server, which no file declares,
 * is not one.
 */
internal fun honkUpstreams(config: HonkConfig, read: HonkDnsUpstreams): List<HonkUpstream> = read.upstreams.mapNotNull { upstream ->
    val at = upstream.source ?: return@mapNotNull null
    val source = config.spanned(at.sourceId, at.sha256)
    val (start, end) = at.span.chars(source.content)
    DECLARATION.matchEntire(daeCode(source.content.substring(start, end)))?.let { match ->
        val address = match.groups[2]?.value ?: match.groupValues[3]
        val via = match.groups[5]?.value ?: match.groups[6]?.value
        HonkUpstream(upstream.name, address, via, source, start, end)
    }
}.sortedWith(compareBy<HonkUpstream> { config.sources.indexOf(it.source) }.thenBy { it.start })

/** The declared server most queries go to: the one the running request fallback names ([fallbackName]). */
internal fun fallbackUpstream(upstreams: List<HonkUpstream>, dns: HonkDnsRules): HonkUpstream? {
    val name = fallbackName(dns)
    return upstreams.firstOrNull { it.name == name }
}

/** Whether the request fallback goes to honk's built-in server, which honk lists and no file declares. */
internal fun fallbackBuiltIn(api: NativeApi): Boolean {
    val routing = NativeRouting(api)
    val name = fallbackName(routing.dnsRules())
    return routing.dnsUpstreams().upstreams.any { it.name == name && it.source == null }
}

/** The server or named resolver the running request fallback sends to; null when it sends to none, as `reject` does. */
internal fun fallbackName(dns: HonkDnsRules): String? {
    val flat = dns.routing.lastOrNull { it.isFallback }
    return if (flat != null) flat.stages.firstNotNullOfOrNull(::stageTarget) else dns.request.lastOrNull { it.isFallback }?.upstream
}

/** What the rule does as its file writes it: the stages after its condition, or after `fallback:`. */
internal val HonkDnsTableRule.stages: List<String>
    get() {
        val parts = topLevel(expression, "->").flatMap { topLevel(it, "|>") }
        return if (isFallback) listOf(parts.first().substringAfter(':').trim()) + parts.drop(1) else parts.drop(1)
    }

/** The server or resolver [stage] sends to, lower-cased as honk names it; null for any other stage. */
internal fun stageTarget(stage: String): String? =
    STAGE_TARGET.matchEntire(stage)?.groupValues?.get(1)?.lowercase()?.takeUnless { it in DNS_ACTIONS || it in STAGE_WORDS }

/** A server's address as the pages show it: its URI's host and port, else the address as written. */
internal fun dnsShown(address: String): String = runCatching { URI(address).authority }.getOrNull() ?: address

/** How many of the running DNS rules, fallbacks included, send to the server named [name]. */
internal fun dnsRulesNaming(dns: HonkDnsRules, name: String): Int = (dns.request + dns.response).count { it.upstream == name }

/** [upstream]'s file with the server at [address] and sent by [via] instead, its name and comment kept. */
internal fun upstreamReaddressed(upstream: HonkUpstream, address: String, via: String? = upstream.via): String = redeclared(upstream, upstream.name, address, via)

/**
 * Whether [config]'s files hold [upstream]'s name anywhere but in its declaration, in any case as honk reads names. A flat
 * table without a fallback goes to `default` unwritten, so that name always counts.
 */
internal fun upstreamMentioned(config: HonkConfig, upstream: HonkUpstream): Boolean {
    val name = Regex("""(?<![\w.-])${Regex.escape(upstream.name)}(?![\w.-])""", RegexOption.IGNORE_CASE)
    return upstream.name == DEFAULT_UPSTREAM || upstreamFiles(config).any { file ->
        val text = if (file.id == upstream.source.id) file.content.removeRange(upstream.start, upstream.end) else file.content
        text.lineSequence().any { name.containsMatchIn(daeCode(it)) }
    }
}

private fun redeclared(upstream: HonkUpstream, name: String, address: String, via: String? = upstream.via) =
    upstream.source.content.replaceRange(upstream.start, upstream.end, upstreamLine(name, address, via))

/**
 * [upstream]'s file with the server at [address] under [name] (or [name] and a number when another server of [names] has
 * it), and the DNS rules of that file that send to it or test it following; null when another file's DNS rules name it,
 * since one write changes one file, or when a rule written another way, such as a block on one line, still would.
 */
internal fun upstreamRenamed(config: HonkConfig, names: Set<String>, upstream: HonkUpstream, name: String, address: String): String? {
    val old = upstream.name
    val elsewhere = upstreamFiles(config).filter { it.id != upstream.source.id }
    if (elsewhere.any { file -> dnsRoutingLines(file.content).any { (_, line) -> renamedReference(line, old, "$old-") != line } }) return null
    val taken = names - old
    val unique = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name$it" }.first { it !in taken }
    val renamed = redeclared(upstream, unique, address)
    val lines = renamed.lines().toMutableList()
    dnsRoutingLines(renamed).forEach { (index, line) -> lines[index] = renamedReference(line, old, unique) }
    val written = lines.joinToString("\n")
    return written.takeUnless { text -> namesServer(text, old) || elsewhere.any { namesServer(it.content, old) } }
}

/** Whether a line of [text] sends to a server [name] or tests it, in whatever block; a policy group of that name counts too. */
private fun namesServer(text: String, name: String): Boolean {
    val reference = Regex("""(?:->|\b(?:fallback|default)\s*:|\bupstream\s*\((?:[^)]*[,\s])?)\s*['"]?(?i:${Regex.escape(name)})(?![\w.-])""")
    return text.lineSequence().any { reference.containsMatchIn(daeCode(it)) }
}

/** The lines of [text]'s `dns.routing` block, with their 0-based indices. */
private fun dnsRoutingLines(text: String): List<Pair<Int, String>> {
    val lines = text.lines()
    return daeBlock(text, "dns", "routing")?.map { it to lines[it] }.orEmpty()
}

/**
 * A DNS rule [line] with the server [old] it sends to (`-> old`, `fallback: old`, `default: old`) or tests
 * (`upstream(old)`) named [new]. As honk reads them, [old] may be quoted and in any case.
 */
private fun renamedReference(line: String, old: String, new: String): String {
    val code = daeCode(line).ifEmpty { return line }
    val at = line.indexOf(code)
    // The opening quote, or nothing, then the name; the pattern closes it with the same.
    val name = """(['"]?)(?i:${Regex.escape(old)})"""
    val renamed = code
        .replace(Regex("""(->\s*)$name\2$""")) { "${it.groupValues[1]}${it.groupValues[2]}$new${it.groupValues[2]}" }
        .replace(Regex("""^((?:fallback|default)\s*:\s*)$name\2$""")) { "${it.groupValues[1]}${it.groupValues[2]}$new${it.groupValues[2]}" }
        // A quoted value is matched first and kept: a pattern in it may hold the same words.
        .replace(Regex("""'[^']*'|"[^"]*"|\bupstream\s*\([^)]*\)""")) { call ->
            if (call.value.first() in "'\"") return@replace call.value
            call.value.replace(Regex("""(?<=[(,\s])$name\1(?=\s*[,)])""")) { "${it.groupValues[1]}$new${it.groupValues[1]}" }
        }
    return line.replaceRange(at, at + code.length, renamed)
}

/** [upstream]'s file without its declaration. */
internal fun upstreamRemoved(upstream: HonkUpstream): String = HonkStatementAt(upstream.source, upstream.start, upstream.end).removed().second

/**
 * The file and its new text with a server [name] at [address], sent by [via] (with none, as the traffic routing rules
 * say), added last to the last `dns.upstream` block of [config]'s files (the block made when none has one). The first
 * block keeps `default` if the fallback is implicit or a reference would survive the edit; otherwise `default`
 * references in the edited file become [name]. A [flat] configuration's references are never renamed: its first block
 * keeps `default`.
 */
internal fun upstreamAdded(config: HonkConfig, name: String, address: String, flat: Boolean = false, via: String? = null): Pair<HonkSource, String> {
    val firstBlock = hasImplicitDefaultUpstream(config)
    val server = upstreamLine(name, address, via)
    val (source, inserted) = insertStatements(config, null, listOf(server), "dns", "upstream")
    if (!firstBlock || name == DEFAULT_UPSTREAM) return source to inserted
    val withBuiltIn = { insertStatements(config, null, listOf(BUILT_IN_UPSTREAM, server), "dns", "upstream") }
    if (flat) return withBuiltIn()
    val lines = inserted.lines().toMutableList()
    dnsRoutingLines(inserted).forEach { (index, line) -> lines[index] = renamedReference(line, DEFAULT_UPSTREAM, name) }
    val renamed = lines.joinToString("\n")
    val files = upstreamFiles(config)
    if (files.none { hasRequestFallback(it.content) } || files.any { referencesDefaultUpstream(if (it == source) renamed else it.content) }) {
        return withBuiltIn()
    }
    return source to renamed
}

private fun hasRequestFallback(text: String): Boolean {
    val body = daeBlock(text, "dns", "routing", "request") ?: daeBlock(text, "dns", "routing") ?: return false
    val lines = text.lines()
    var depth = 0
    return body.any { index ->
        val code = daeCode(lines[index])
        val found = depth == 0 && DNS_FALLBACK.containsMatchIn(code)
        depth += daeDepth(code)
        found
    }
}

/** A reference to the built-in server that remains in the DNS rules or a named resolver. */
internal fun referencesDefaultUpstream(text: String): Boolean {
    if (dnsRoutingLines(text).any { (_, line) -> DEFAULT_NAME.containsMatchIn(daeCode(line).replaceFirst(DEFAULT_KEY, "")) }) return true
    val resolver = daeBlock(text, "dns", "resolver") ?: return false
    val lines = text.lines()
    return resolver.any { DEFAULT_NAME.containsMatchIn(daeCode(lines[it])) }
}

/** Whether a rule can send to a server of this [name]: honk lower-cases a rule's target, and takes its actions' names for actions. */
internal fun upstreamNameValid(name: String): Boolean = UPSTREAM_NAME.matches(name) && name !in DNS_ACTIONS

/** Whether no file declares a `dns.upstream` block yet, so honk uses its implicit `default` upstream. */
internal fun hasImplicitDefaultUpstream(config: HonkConfig): Boolean = upstreamFiles(config).none { file ->
    val text = file.content.lineSequence().joinToString("\n") { if (INLINE_UPSTREAM.matches(daeCode(it))) "upstream {\n}" else it }
    daeBlock(text, "dns", "upstream") != null
}

private fun upstreamFiles(config: HonkConfig) = config.sources.filter { it.kind == "main" || it.kind == "include" }

private fun upstreamLine(name: String, address: String, via: String?): String {
    val route = via?.let { " -> " + if (it.any(Char::isWhitespace)) it.daeQuoted() else it }.orEmpty()
    return "$name: ${address.daeQuoted()}$route"
}

internal const val DEFAULT_UPSTREAM = "default"
internal const val BUILT_IN_UPSTREAM = "$DEFAULT_UPSTREAM: 'udp://223.5.5.5:53'"

private val DNS_FALLBACK = Regex("""^(?:fallback|default):\s*\S""")
private val DEFAULT_KEY = Regex("""^$DEFAULT_UPSTREAM\s*:""", RegexOption.IGNORE_CASE)
private val DEFAULT_NAME = Regex("""(?<![\w-])$DEFAULT_UPSTREAM(?![\w-])""", RegexOption.IGNORE_CASE)
private val INLINE_UPSTREAM = Regex("""upstream\s*\{.*\}""")

/** `name` or `forward(name)`, quoted or not, and the bare words that are stages of their own. */
private val STAGE_TARGET = Regex("""(?:forward\(\s*)?['"]?([\w.-]+)['"]?\s*\)?""")
private val STAGE_WORDS = setOf("hosts", "response")

private val UPSTREAM_NAME = Regex("[a-z0-9_-]+")

private val DECLARATION = Regex("""^[^:\s]+\s*:\s*(?:(['"])(.*?)\1|(\S+))(?:\s*(?:->|outbound:)\s*(?:(['"])(.*?)\4|(\S+)))?$""")
