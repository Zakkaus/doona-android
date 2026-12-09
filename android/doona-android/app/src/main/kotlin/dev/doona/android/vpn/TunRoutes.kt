package dev.doona.android.vpn

import java.net.InetAddress

/** An IPv4 prefix; [base] is its first address as an unsigned 32-bit value, host bits clear. */
internal data class Ipv4Prefix(val base: Long, val length: Int) {
    init {
        require(length in 0..32 && base and mask(length).inv() and ALL == 0L) { "not a prefix: $base/$length" }
    }

    val address: String get() = (3 downTo 0).joinToString(".") { ((base shr (8 * it)) and 0xFF).toString() }

    val inetAddress: InetAddress get() = ipv4(base)

    operator fun contains(address: Long): Boolean = address and mask(length) == base

    operator fun contains(other: Ipv4Prefix): Boolean = other.length >= length && other.base in this

    /** The two prefixes one bit longer; only for [length] below 32. */
    fun halves(): List<Ipv4Prefix> = listOf(Ipv4Prefix(base, length + 1), Ipv4Prefix(base or (1L shl (31 - length)), length + 1))

    override fun toString() = "$address/$length"

    companion object {
        private const val ALL = 0xFFFF_FFFFL

        private fun mask(length: Int): Long = (ALL shl (32 - length)) and ALL

        fun parseAddress(address: String): Long {
            val octets = address.split('.').map(String::toInt)
            require(octets.size == 4 && octets.all { it in 0..255 }) { "not an IPv4 address: $address" }
            return octets.fold(0L) { acc, octet -> (acc shl 8) or octet.toLong() }
        }

        /** The prefix of [length] bits that holds [address]. */
        fun of(address: String, length: Int) = Ipv4Prefix(parseAddress(address) and mask(length), length)

        fun parse(cidr: String): Ipv4Prefix {
            val (address, length) = cidr.split('/')
            return Ipv4Prefix(parseAddress(address), length.toInt())
        }
    }
}

private fun ipv4(address: Long): InetAddress = InetAddress.getByAddress(ByteArray(4) { (address shr (8 * (3 - it))).toByte() })

/**
 * [address] parsed here, never by a resolver. The builder's String overloads parse with a libcore-only method that a
 * JVM test cannot run.
 */
internal fun ipv4(address: String): InetAddress = ipv4(Ipv4Prefix.parseAddress(address))

/** [address] parsed here, as [ipv4] does. */
internal fun ipv6(address: String): InetAddress = InetAddress.getByAddress(requireNotNull(Ipv6Prefix.parseAddress(address)) { "not an IPv6 address: $address" })

/** An IPv6 prefix; [bytes] is its first address, host bits clear. Parsed here for the same reason as [ipv4]. */
internal class Ipv6Prefix(private val bytes: ByteArray, val length: Int) {
    init {
        require(bytes.size == 16 && length in 0..128 && (0 until 128).none { it >= length && bit(bytes, it) }) { "not a prefix" }
    }

    val inetAddress: InetAddress get() = InetAddress.getByAddress(bytes.copyOf())

    operator fun contains(address: ByteArray): Boolean = (0 until length).all { bit(address, it) == bit(bytes, it) }

    operator fun contains(other: Ipv6Prefix): Boolean = other.length >= length && other.bytes in this

    override fun equals(other: Any?) = other is Ipv6Prefix && other.length == length && other.bytes.contentEquals(bytes)

    override fun hashCode() = 31 * bytes.contentHashCode() + length

    override fun toString() = "${inetAddress.hostAddress}/$length"

    companion object {
        private fun bit(address: ByteArray, index: Int) = (address[index / 8].toInt() shr (7 - index % 8)) and 1 == 1

        private fun isGroup(group: String) = group.length in 1..4 && group.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }

        /** The 16 bytes of [address] in hex groups with at most one `::`; null for any other form. */
        fun parseAddress(address: String): ByteArray? {
            val halves = address.split("::")
            if (halves.size > 2) return null
            val groups = halves.map { half ->
                if (half.isEmpty()) emptyList() else half.split(':').map { group -> group.takeIf(::isGroup)?.toInt(16) ?: return null }
            }
            val missing = 8 - groups.sumOf { it.size }
            if (if (halves.size == 2) missing < 1 else missing != 0) return null
            val all = groups.first() + List(if (halves.size == 2) missing else 0) { 0 } + groups.drop(1).flatten()
            return ByteArray(16) { (all[it / 2] shr (if (it % 2 == 0) 8 else 0)).toByte() }
        }

        /** The prefix of `address/length` after clearing [address]'s host bits. */
        fun parse(cidr: String): Ipv6Prefix {
            val (address, length) = cidr.split('/')
            val bytes = ipv6(address).address
            val bits = length.toInt()
            return Ipv6Prefix(ByteArray(16) { i -> (bytes[i].toInt() and (0xFF shl (8 - (bits - 8 * i).coerceIn(0, 8)))).toByte() }, bits)
        }
    }
}

/**
 * What the tun routes. Android 17 gives an app targeting SDK 37 no local-network access without the runtime
 * permission ACCESS_LOCAL_NETWORK, so LAN traffic re-originated by the core from doona's process would be blocked.
 * These prefixes stay outside the tunnel instead, and each app reaches them under its own permission.
 */
internal object TunRoutes {
    /** The tun's MTU unless a debug build sets another; honk takes the same value at start. */
    const val MTU = 65535
    const val ADDRESS = "172.19.0.1"
    const val PREFIX = 30

    /** The tun's DNS server, the address the system resolver sends its queries to. */
    const val DNS = "172.19.0.2"

    val EXCLUDED: List<Ipv4Prefix> = listOf(
        "0.0.0.0/8", // "this network"
        "10.0.0.0/8",
        "127.0.0.0/8",
        "169.254.0.0/16", // link-local
        "172.16.0.0/12",
        "192.168.0.0/16",
        "224.0.0.0/3", // multicast, reserved and broadcast
    ).map(Ipv4Prefix::parse)

    /** The tun's own /30 lies inside 172.16.0.0/12; routing it keeps the DNS address reachable on any device. */
    val TUN: Ipv4Prefix = Ipv4Prefix.of(ADDRESS, PREFIX)

    /**
     * The fewest prefixes that cover 0.0.0.0/0 minus [EXCLUDED], plus [TUN]. `excludeRoute` needs API 33 and minSdk is
     * 31, so every level routes the complement with `addRoute`.
     */
    val IPV4: List<Ipv4Prefix> = complement(Ipv4Prefix(0, 0), EXCLUDED).let { routes ->
        if (routes.any { TUN in it }) routes else routes + TUN
    }

    /** The tun's IPv6 address, in a unique local prefix of its own; the system resolver still queries [DNS]. */
    const val ADDRESS6 = "fdfe:dcba:9876::1"
    const val PREFIX6 = 126

    /**
     * What the tun routes of IPv6: global unicast, the well-known and the local-use NAT64 prefixes (RFC 6052, RFC 8215)
     * an IPv6-only network maps IPv4 into, and the tun's own prefix. Unique local, link-local, loopback and multicast stay outside, as the LAN does for IPv4.
     * Without an IPv6 address or route on the tun Android blocks IPv6 for the apps it captures (`allowFamily`).
     */
    val IPV6: List<Ipv6Prefix> = listOf("2000::/3", "64:ff9b::/96", "64:ff9b:1::/48", "$ADDRESS6/$PREFIX6").map(Ipv6Prefix::parse)

    /** The route a network's own NAT64 prefix [cidr] needs beside [IPV6]; null with no prefix, or one [IPV6] covers. */
    fun nat64Route(cidr: String?): Ipv6Prefix? = cidr?.let(Ipv6Prefix::parse)?.takeUnless { prefix -> IPV6.any { prefix in it } }

    /** Splits [prefix] only where it overlaps [excluded], so every kept prefix is as short as it can be. */
    private fun complement(prefix: Ipv4Prefix, excluded: List<Ipv4Prefix>): List<Ipv4Prefix> = when {
        excluded.any { prefix in it } -> emptyList()
        excluded.none { it in prefix } -> listOf(prefix)
        else -> prefix.halves().flatMap { complement(it, excluded) }
    }
}

/**
 * Whether the tun carries [host] when it is an address: IPv4 outside the LAN prefixes it leaves out, IPv6 inside
 * [TunRoutes.IPV6]. Null when [host] is not an address; an IPv6 form this parser does not read (a zone, an embedded
 * IPv4 tail) counts as an address the tun does not carry.
 */
internal fun tunCarries(host: String): Boolean? = if (':' in host) {
    Ipv6Prefix.parseAddress(host)?.let { ip -> TunRoutes.IPV6.any { ip in it } } ?: false
} else {
    runCatching { Ipv4Prefix.parseAddress(host) }.getOrNull()?.let { ip -> TunRoutes.IPV4.any { ip in it } }
}
