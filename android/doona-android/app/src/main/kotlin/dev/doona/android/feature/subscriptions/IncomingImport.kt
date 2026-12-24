package dev.doona.android.feature.subscriptions

import java.net.URI
import java.net.URLDecoder

/**
 * What a text from outside the app opens: a link another app shared or opened, a shared text file, a QR code scanned.
 * Nothing is added from it: the sheet it opens waits for the user's own button.
 */
internal sealed interface IncomingImport {
    sealed interface Text : IncomingImport

    data class SharedFileTooLarge(val limitKiB: Int) : IncomingImport

    /** 新增訂閱 with [url] in its link field, and [name] in its name field when the link gave one. */
    data class Subscription(val url: String, val name: String? = null) : Text

    /** 新增節點 with [text] in its field, one share link a line. */
    data class Nodes(val text: String) : Text

    /** Neither sheet takes it: 新增訂閱 shows [text] in its link field, under which it says the link is not valid. */
    data class Invalid(val text: String) : Text
}

/**
 * Sorts [raw] by the rules the add sheets apply to what they are given: one link alone is a subscription when it is an
 * http(s) URL ([urlProblem]), or Clash's `clash://install-config?url=…&name=…` or sing-box's
 * `sing-box://import-remote-profile?url=…#name`, which name a subscription to fetch; otherwise every line that is a
 * share link goes to 新增節點, leaving surrounding prose out. A WireGuard .conf counts as its link ([linkedConfs]); a
 * text with a .conf that cannot become one goes to 新增節點 as it is. The add form applies its own batch limit. Null for
 * a blank text.
 */
internal fun classifyIncoming(raw: String): IncomingImport.Text? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val lines = linkedConfs(text).lines()
    if (lines.any(::opensInterface)) return IncomingImport.Nodes(text)
    val links = lines.map(String::trim).filter(::isNodeLink)
    links.singleOrNull()?.let { link ->
        remoteProfile(link)?.let { return it }
        if (urlProblem(link) == null) return IncomingImport.Subscription(link)
    }
    if (links.isNotEmpty() && links.none(::isRemoteProfile)) return IncomingImport.Nodes(links.joinToString("\n"))
    return IncomingImport.Invalid(text.lineSequence().first().trim().take(INVALID_SHOWN))
}

/** The subscription a Clash or sing-box import link names, or [IncomingImport.Invalid] when it names no http(s) URL. */
private fun remoteProfile(link: String): IncomingImport.Text? {
    if (!isRemoteProfile(link)) return null
    val uri = runCatching { URI(link) }.getOrNull() ?: return IncomingImport.Invalid(link.take(INVALID_SHOWN))
    val params = uri.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to decode(it.substringAfter('=', "")) }
    val url = params["url"]?.trim().orEmpty()
    if (urlProblem(url) != null) return IncomingImport.Invalid(link.take(INVALID_SHOWN))
    val name = if (link.startsWith(CLASH, ignoreCase = true)) params["name"] else uri.fragment
    return IncomingImport.Subscription(url, name?.trim()?.ifEmpty { null })
}

private fun isRemoteProfile(link: String) = link.startsWith(CLASH, ignoreCase = true) || link.startsWith(SING_BOX, ignoreCase = true)

private fun decode(text: String): String = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)

private const val CLASH = "clash://install-config"
private const val SING_BOX = "sing-box://import-remote-profile"

/** How much of a text no sheet takes the link field shows: enough to recognise it, not a whole file. */
private const val INVALID_SHOWN = 512
