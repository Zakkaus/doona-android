package dev.doona.android.feature.localnetwork

import dev.doona.android.honk.HealthState
import dev.doona.android.honk.HonkSocketError
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeProbes
import dev.doona.android.honk.Node
import dev.doona.android.honk.ProbeResultItem
import dev.doona.android.honk.SocketOsError
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Whether [address] is one Android counts as on the local network, as the core judged the addresses it dialled:
 * private, link-local, shared (100.64.0.0/10), multicast or broadcast IPv4; unique local, link-local or multicast IPv6.
 */
internal fun localAddress(address: InetAddress): Boolean {
    if (address.isLinkLocalAddress || address.isMulticastAddress) return true
    val bytes = address.address.map { it.toInt() and 0xff }
    return if (address is Inet4Address) {
        address.isSiteLocalAddress || (bytes[0] == 100 && (bytes[1] and 0xc0) == 64) || bytes.all { it == 0xff }
    } else {
        (bytes[0] and 0xfe) == 0xfc
    }
}

/**
 * Whether [host] is on the local network ([localAddress]). An address literal is parsed, never looked up; a name is
 * judged by the addresses [resolve] gives for it now, one local address being enough, and a name that does not resolve
 * is not. doona is outside its own tunnel, so the system resolver answers as the network the core dials on does.
 * Blocking for a name: run it on `Dispatchers.IO`.
 */
internal fun localHost(host: String, resolve: (String) -> Array<InetAddress> = InetAddress::getAllByName): Boolean {
    val bare = host.removeSurrounding("[", "]")
    if (bare.isEmpty()) return false
    val literal = ':' in bare || bare.all { it.isDigit() || it == '.' }
    val addresses = runCatching { if (literal) arrayOf(InetAddress.getByName(bare)) else resolve(bare) }.getOrNull() ?: return false
    return addresses.any(::localAddress)
}

/** Whether the failure honk reports for its dial is Android's refusal: permission denied, to an address on the local network. */
internal fun HonkSocketError.refused(): Boolean = osError == SocketOsError.PermissionDenied && localHost(dialedIp) { emptyArray() }

/** The server a connection through this node dials first: its own, or the first hop's of a chain. */
internal fun Node.entry(byName: Map<String, Node>): String? = server ?: hops?.firstOrNull()?.let { byName[it]?.server }

/** A test's [results], and whether some failed for Android's refusal, which the user did not lift. */
internal class Probed(val results: List<ProbeResultItem>, val refused: Boolean)

/**
 * Judges test [results] on Android's local network refusal (ARCH D26), while access is not allowed, for the nodes with
 * no healthy result. A result's [ProbeResultItem.socketError] decides it ([refused]). Without one: Android drops a
 * refused TCP connection without an answer, so honk sees the probe fail or time out and does not say where it dialled;
 * such a node counts as refused when its first server ([entry]) is on the local network ([localHost]). When any does, asks ([LocalNetworkAccess.allowed]); allowed, those nodes alone are tested again,
 * one by one, and their results replace the failed ones; otherwise the results stand, [Probed.refused].
 */
internal suspend fun LocalNetworkAccess.retested(results: List<ProbeResultItem>, catalog: NativeCatalog, probes: NativeProbes, io: CoroutineDispatcher): Probed {
    if (isAllowed()) return Probed(results, refused = false)
    val refused = withContext(io) { catalog.refusedNodes(results) }
    if (refused.isEmpty()) return Probed(results, refused = false)
    if (!allowed()) return Probed(results, refused = true)
    val again = withContext(io) { refused.flatMap { probes.node(it) } }
    return Probed(results.filterNot { (it.leafNodeId ?: it.memberId) in refused } + again, refused = false)
}

/** The nodes of [results] whose failure is a refused connection to the local network; names are looked up together. */
private suspend fun NativeCatalog.refusedNodes(results: List<ProbeResultItem>): Set<String> {
    val failed = results.groupBy { it.leafNodeId ?: it.memberId }.filterValues { items -> items.none { it.state == HealthState.Healthy } }
    val reported = failed.filterValues { items -> items.any { it.socketError?.refused() == true } }.keys
    val silent = failed.filterValues { items -> items.any { it.socketError == null && it.error in UNANSWERED } }.keys - reported
    if (silent.isEmpty()) return reported
    val nodes = nodes()
    val byName = nodes.associateBy { it.name }
    val local = coroutineScope { nodes.filter { it.id in silent }.map { node -> async { node.id.takeIf { node.entry(byName)?.let { localHost(it) } == true } } }.awaitAll() }
    return reported + local.filterNotNull()
}

/** A probe's errors for a dial that got no answer, or none in time: what a refused connection looks like. */
private val UNANSWERED = setOf("probe_failed", "deadline")
