package dev.doona.android.honk

import java.util.concurrent.ConcurrentHashMap

/**
 * The latest cold end-to-end result of doona's own tests, kept in this process. A page that tests shows the results it
 * was handed; every other page reads honk's health rows, which are not a record of what doona tested. These results
 * stand for a node ([node]) and for a node in a group ([group]) on every page, until a newer cold result replaces
 * them; a node or group never tested has none. A node's result is its own probe's, a group's the one its own probe
 * measured through that group.
 */
internal object ColdSamples {
    private val nodes = ConcurrentHashMap<String, HealthObservation>()
    private val groups = ConcurrentHashMap<Pair<String, String>, HealthObservation>()

    /** Keeps the results of a node's own probe or a group's direct node members: those whose member is the node they ended on. */
    fun recordNodes(results: List<ProbeResultItem>) {
        for ((id, seen) in best(results.filter { it.memberId == it.leafNodeId })) keep(nodes, id, seen)
    }

    /** Keeps [results] of a probe of group [groupId], by the node each ended on. */
    fun recordGroup(groupId: String, results: List<ProbeResultItem>) {
        for ((leaf, seen) in best(results)) keep(groups, groupId to leaf, seen)
    }

    /** The last cold result of testing node [id] on its own. */
    fun node(id: String): HealthObservation? = nodes[id]

    /** The last cold latency of [leafId] measured through group [groupId]; null for a timeout or no test. */
    fun group(groupId: String, leafId: String): Double? = groups[groupId to leafId]?.takeIf { it.state == HealthState.Healthy }?.latencyMs

    /** Forgets every result, for tests that share this process. */
    fun clear() {
        nodes.clear()
        groups.clear()
    }

    /** Per node, the end-to-end TCP result that is healthy and fastest, else any that is not unknown; doona's probes ask for cold ones only. */
    private fun best(results: List<ProbeResultItem>): Map<String, HealthObservation> = results
        .filter { it.kind == "http" && it.transport == Transport.Tcp && it.state != HealthState.Unknown }
        .mapNotNull { item -> item.leafNodeId?.let { it to item } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, items) -> items.minWith(compareBy({ it.state != HealthState.Healthy }, { it.latencyMs ?: Double.MAX_VALUE })).observation() }

    private fun <K : Any> keep(into: ConcurrentHashMap<K, HealthObservation>, key: K, seen: HealthObservation) {
        into.merge(key, seen) { old, new -> if (epochMs(new.observedAt) >= epochMs(old.observedAt)) new else old }
    }
}
