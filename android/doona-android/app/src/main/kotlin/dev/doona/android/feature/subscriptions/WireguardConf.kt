package dev.doona.android.feature.subscriptions

import java.net.URLEncoder

/**
 * The `wireguard://` share link honk reads for the WireGuard .conf [text], filed under [name]; null unless [text] is a
 * whole .conf: one [Interface] with PrivateKey and Address and a [Peer] with PublicKey and Endpoint, and no line of
 * anything else. honk takes one peer and no AmneziaWG: more peers and those keys go into the link, so that honk refuses
 * it with its own reason. [text] holds private keys.
 */
internal fun wireguardLink(text: String, name: String? = null): String? {
    val own = HashMap<String, MutableList<String>>()
    val peer = HashMap<String, MutableList<String>>()
    var section: MutableMap<String, MutableList<String>>? = null
    var interfaces = 0
    var peers = 0
    for (raw in text.removePrefix(BOM).lineSequence()) {
        val line = confLine(raw)
        if (line.isEmpty()) continue
        if (line.startsWith('[')) {
            section = when (sectionName(line)) {
                "interface" -> if (++interfaces == 1) own else return null

                // Only the first peer is read; the others are counted.
                "peer" -> if (++peers == 1) peer else HashMap()

                else -> return null
            }
            continue
        }
        val key = line.substringBefore('=').trim().lowercase()
        if (section == null || '=' !in line || !CONF_KEY.matches(key)) return null
        section.getOrPut(key) { mutableListOf() } += line.substringAfter('=').trim()
    }

    fun Map<String, List<String>>.value(key: String) = this[key]?.lastOrNull()?.ifEmpty { null }
    fun Map<String, List<String>>.list(key: String) = this[key].orEmpty().flatMap { it.split(',') }.map(String::trim).filter(String::isNotEmpty)
        .joinToString(",", transform = ::encoded).ifEmpty { null }

    val privateKey = own.value("privatekey") ?: return null
    val address = own.list("address") ?: return null
    val publicKey = peer.value("publickey") ?: return null
    val (host, port) = ENDPOINT.matchEntire(peer.value("endpoint") ?: return null)?.destructured ?: return null
    if (port.toInt() !in 1..65535) return null
    val query = buildList {
        add("publickey" to encoded(publicKey))
        peer.value("presharedkey")?.let { add("presharedkey" to encoded(it)) }
        add("address" to address)
        peer.list("allowedips")?.let { add("allowedips" to it) }
        own.value("mtu")?.let { add("mtu" to encoded(it)) }
        peer.value("persistentkeepalive")?.takeIf { !it.equals("off", ignoreCase = true) }?.let { add("keepalive" to encoded(it)) }
        // Cloudflare WARP's client id, three bytes in every packet.
        (peer.value("reserved") ?: own.value("reserved"))?.let { add("reserved" to encoded(it.filterNot(Char::isWhitespace))) }
        AMNEZIA_KEYS.forEach { key -> own[key]?.lastOrNull()?.let { add(key to encoded(it)) } }
        if (peers > 1) add("peers" to peers.toString())
    }.joinToString("&") { (key, value) -> "$key=$value" }
    val fragment = name?.takeIf { it.isNotBlank() }?.let { "#" + encoded(it) }.orEmpty()
    return "wireguard://${encoded(privateKey)}@$host:$port?$query$fragment"
}

/**
 * [text] with every whole WireGuard .conf in it as its link ([wireguardLink]). A .conf runs from its [Interface] line to
 * the next one, the next share link or the end; its link takes the first of its lines and the others are left blank, so
 * every line after it keeps its number. A .conf that is not whole and all other lines stay as they are.
 */
internal fun linkedConfs(text: String): String {
    val lines = text.lines()
    if (lines.none(::opensInterface)) return text
    val linked = mutableListOf<String>()
    var at = 0
    while (at < lines.size) {
        if (!opensInterface(lines[at])) {
            linked += lines[at++]
            continue
        }
        var end = at + 1
        while (end < lines.size && !opensInterface(lines[end]) && !isNodeLink(lines[end].trim())) end++
        val block = lines.subList(at, end)
        val link = wireguardLink(block.joinToString("\n"))
        linked += if (link == null) block else listOf(link) + List(block.size - 1) { "" }
        at = end
    }
    return linked.joinToString("\n")
}

internal fun opensInterface(line: String): Boolean = sectionName(confLine(line.removePrefix(BOM))) == "interface"

/** A .conf line without its comment. */
private fun confLine(raw: String): String = raw.substringBefore('#').substringBefore(';').trim()

/** The name of the section [line] opens, in lower case; null when it opens none. */
private fun sectionName(line: String): String? =
    if (line.startsWith('[') && line.endsWith(']')) line.substring(1, line.length - 1).trim().lowercase() else null

/** [value] percent-encoded; a space is `%20`, as `+` stays a plus outside a form. */
private fun encoded(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private const val BOM = "\uFEFF"

private val CONF_KEY = Regex("[a-z0-9]+")

/** `host:port`, an IPv6 host in brackets. */
private val ENDPOINT = Regex("""(\[[0-9A-Fa-f:.%]+]|[^\s:\[\]/?#@]+):([0-9]{1,5})""")

private val AMNEZIA_KEYS = listOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5", "headerprotectionkey")
