package dev.doona.android.feature.subscriptions

import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

/** Why a subscription URL is not sent: the form says so under the field. */
enum class UrlProblem { Empty, Invalid }

/**
 * A subscription is fetched over http or https, so anything else, and a URL with nothing after the scheme's `//`, is
 * refused here and not after the core's round trip. The host itself is the core's to judge: [URI.getHost] is null for
 * an internationalized name such as `bücher.example`, which is a good address. The text is trimmed first: a pasted
 * link often carries a trailing space or newline.
 */
fun urlProblem(text: String): UrlProblem? {
    val url = text.trim()
    if (url.isEmpty()) return UrlProblem.Empty
    val uri = runCatching { URI(url) }.getOrNull() ?: return UrlProblem.Invalid
    val http = uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)
    return if (http && !uri.rawAuthority.isNullOrEmpty()) null else UrlProblem.Invalid
}

/** Whether a validated subscription URL needs consent before its first download. Never resolve hostnames here. */
internal fun needsHttpConsent(url: String): Boolean {
    if (!url.startsWith("http://", ignoreCase = true)) return false
    val uri = URI(url)
    val host = (uri.host ?: subscriptionHost(url)).removeSuffix(".")
    if (host.equals("localhost", ignoreCase = true) || host.endsWith(".local", ignoreCase = true)) return false

    val literal = uri.host ?: return true
    val address = if (literal.startsWith('[')) {
        literal.removeSurrounding("[", "]").substringBefore('%')
    } else {
        // Only canonical dotted decimal: a leading zero can select octal in URL parsers.
        if (!DOTTED_DECIMAL.matches(literal)) return true
        literal
    }
    val ip = try {
        InetAddress.getByName(address)
    } catch (_: UnknownHostException) {
        return true
    }
    if (ip.isLoopbackAddress || ip.isLinkLocalAddress) return false
    return if (ip is Inet4Address) !ip.isSiteLocalAddress else ip.address[0] != 0xfd.toByte()
}

private val DOTTED_DECIMAL = Regex("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}")
