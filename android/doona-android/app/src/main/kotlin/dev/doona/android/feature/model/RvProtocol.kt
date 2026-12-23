package dev.doona.android.feature.model

/** A protocol as the pages name it (VLESS, Shadowsocks); an id not listed is shown as sent. */
internal fun protocolName(id: String): String = PROTOCOLS[id.lowercase()] ?: id

private val PROTOCOLS = mapOf(
    "vless" to "VLESS",
    "vmess" to "VMess",
    "trojan" to "Trojan",
    "ss" to "Shadowsocks",
    "shadowsocks" to "Shadowsocks",
    "hysteria2" to "Hysteria2",
    "hy2" to "Hysteria2",
    "tuic" to "TUIC",
    "socks5" to "SOCKS5",
    "http" to "HTTP",
    "wireguard" to "WireGuard",
    "wg" to "WireGuard",
)
