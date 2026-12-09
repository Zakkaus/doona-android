package dev.doona.android.vpn

import dev.doona.android.data.network.BootstrapDns
import java.io.Closeable

/** A tun descriptor the controller lends to honk and closes once `startTunnel` returns. */
internal interface Tun : Closeable {
    val fd: Int
}

/** What [TunnelController] needs from Android to build a tunnel; [DoonaVpnService] implements it. */
internal interface TunHost {
    val selfPackage: String

    /** The tun's MTU, which honk's start repeats; only a debug build may set another than the default. */
    val mtu: Int get() = TunRoutes.MTU

    /** The subset of [packages] installed for this user and visible to doona. */
    fun installed(packages: Set<String>): Set<String>

    /** The default network and its resolvers as honk reads them, read before [establish]. */
    fun bootstrapDns(): BootstrapDns

    /**
     * Keeps honk's own sockets off the tun; the controller hands it to honk with the tun. doona also leaves itself out of
     * the tun ([AppRouting]), and Android exempts the VPN's own app from lockdown, so honk's sockets and the app's own
     * downloads reach the network under "Block connections without VPN", in a tunnel or not.
     */
    val protector: SocketProtector

    /** The app behind each of the tunnel's connections; the controller hands it to honk with the tun. */
    val owners: ConnectionOwners

    /**
     * Null when the service is not in the foreground or VPN consent is missing; [ipv6Off] is 設定's 關閉 IPv6 at this start,
     * and [nat64] the route the network's own NAT64 prefix needs ([TunRoutes.nat64Route]).
     */
    fun establish(routing: AppRouting, ipv6Off: Boolean, mtu: Int, nat64: Ipv6Prefix?): Tun?
}
