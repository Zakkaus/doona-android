package dev.doona.android.feature.policies

import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.daeBlock
import dev.doona.android.honk.daeCode
import java.net.URI

internal fun readDns(api: NativeApi, config: HonkConfig = NativeConfig(api).config()): HonkUpstream? {
    val dns = NativeRouting(api).dnsRules()
    return if (config.generationId == dns.generationId) fallbackUpstream(honkUpstreams(config), dns) else null
}

/**
 * A DNS server a honk file declares in `dns { upstream { name: 'address' [-> via] } }`; with no [via] it goes direct.
 * It is written on [line] (0-based) of [source].
 */
internal class HonkUpstream(val name: String, val address: String, val via: String?, val source: HonkSource, val line: Int)

/** The DNS servers [config]'s main and included files declare, in file order. */
internal fun honkUpstreams(config: HonkConfig): List<HonkUpstream> = upstreamFiles(config).flatMap { source ->
    val lines = source.content.lines()
    daeBlock(source.content, "dns", "upstream")?.mapNotNull { index ->
        UPSTREAM.matchEntire(daeCode(lines[index]))?.let { HonkUpstream(it.groupValues[1], it.groupValues[3], it.groupValues[4].ifEmpty { null }, source, index) }
    }.orEmpty()
}

/** The server most queries go to: the one the running request fallback names. */
internal fun fallbackUpstream(upstreams: List<HonkUpstream>, dns: HonkDnsRules): HonkUpstream? =
    dns.request.lastOrNull { it.isFallback }?.upstream?.let { name -> upstreams.firstOrNull { it.name == name } }

/** A server's address as the pages show it: its URI's host and port, else the address as written. */
internal fun dnsShown(address: String): String = runCatching { URI(address).authority }.getOrNull() ?: address

/** How many of the running DNS rules, fallbacks included, send to the server named [name]. */
internal fun dnsRulesNaming(dns: HonkDnsRules, name: String): Int = (dns.request + dns.response).count { it.upstream == name }

/** [upstream]'s file with the server at [address] instead, its name, route and indentation kept. */
internal fun upstreamReaddressed(upstream: HonkUpstream, address: String): String = upstream.source.content.lines().toMutableList().apply {
    val line = this[upstream.line]
    val indent = line.takeWhile(Char::isWhitespace)
    this[upstream.line] = indent + upstreamLine(upstream.name, address, upstream.via)
}.joinToString("\n")

/**
 * [upstream]'s file with the server at [address] under [name] (or [name] and a number when another server has it), and
 * the DNS rules of that file that send to it or test it following; null when another file's DNS rules name it, since one
 * write changes one file.
 */
internal fun upstreamRenamed(config: HonkConfig, upstream: HonkUpstream, name: String, address: String): String? {
    val old = upstream.name
    val elsewhere = upstreamFiles(config).filter { it.id != upstream.source.id }
    if (elsewhere.any { file -> dnsRoutingLines(file.content).any { (_, line) -> renamedReference(line, old, "$old-") != line } }) return null
    val taken = honkUpstreams(config).map { it.name }.toSet() - old
    val unique = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name$it" }.first { it !in taken }
    val lines = upstream.source.content.lines().toMutableList()
    lines[upstream.line] = lines[upstream.line].takeWhile(Char::isWhitespace) + upstreamLine(unique, address, upstream.via)
    dnsRoutingLines(upstream.source.content).forEach { (index, line) -> lines[index] = renamedReference(line, old, unique) }
    return lines.joinToString("\n")
}

/** The lines of [text]'s `dns.routing` block, with their 0-based indices. */
private fun dnsRoutingLines(text: String): List<Pair<Int, String>> {
    val lines = text.lines()
    return daeBlock(text, "dns", "routing")?.map { it to lines[it] }.orEmpty()
}

/** A DNS rule [line] with the server [old] it sends to (`-> old`, `fallback: old`) or tests (`upstream(old)`) named [new]. */
private fun renamedReference(line: String, old: String, new: String): String {
    val code = daeCode(line).ifEmpty { return line }
    val at = line.indexOf(code)
    val name = Regex.escape(old)
    val renamed = code
        .replace(Regex("""(->\s*)$name$"""), "$1$new")
        .replace(Regex("""^(fallback\s*:\s*)$name$"""), "$1$new")
        .replace(Regex("""\bupstream\s*\(([^)]*)\)""")) { call ->
            call.value.replace(Regex("""(?<=[(,\s])$name(?=\s*[,)])"""), new)
        }
    return line.replaceRange(at, at + code.length, renamed)
}

/** [upstream]'s file without the line that declares it. */
internal fun upstreamRemoved(upstream: HonkUpstream): String =
    upstream.source.content.lines().filterIndexed { index, _ -> index != upstream.line }.joinToString("\n")

/**
 * The file and its new text with a server [name] at [address], going direct, added last to the last `dns.upstream`
 * block of [config]'s files (the block made when none has one). The first block keeps honk's built-in server too.
 */
internal fun upstreamAdded(config: HonkConfig, name: String, address: String): Pair<HonkSource, String> {
    val kept = builtInUpstream(config)?.takeIf { it.first != name }?.let { upstreamLine(it.first, it.second, null) }
    return insertStatements(config, null, listOfNotNull(kept, upstreamLine(name, address, null)), "dns", "upstream")
}

/** honk's built-in server (name, address), which it asks while no file has a `dns.upstream` block, else null. */
internal fun builtInUpstream(config: HonkConfig): Pair<String, String>? =
    ("default" to "udp://223.5.5.5:53").takeIf { upstreamFiles(config).none { daeBlock(it.content, "dns", "upstream") != null } }

private fun upstreamFiles(config: HonkConfig) = config.sources.filter { it.kind == "main" || it.kind == "include" }

private fun upstreamLine(name: String, address: String, via: String?) = "$name: '$address'" + (via?.let { " -> $it" } ?: "")

private val UPSTREAM = Regex("""^([^:\s]+)\s*:\s*(['"])(.*)\2\s*(?:->\s*(\S+))?$""")
