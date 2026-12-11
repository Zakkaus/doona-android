package dev.doona.android.honk

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** honk's probes through its native API. Blocking: run on `Dispatchers.IO`. */
internal class NativeProbes(private val api: NativeApi) {
    /**
     * Tests the direct members of each of [groups], then each user node of [nodes] on its own, by HTTP over TCP, from
     * cold, and waits until every admitted probe ends. honk keeps a group probe's results for that group only, and the
     * node rows read a node's own health, so every node is also probed as a node, after the groups: two probes of one
     * node never run at once. Targets go four at a time (honk runs at most four probe jobs); a group over honk's
     * 64-member limit is sent in lists of 64 member ids, one after another. A target or a list that fails does not stop
     * the others, but a busy honk stops everything after its batch, or after the list it refused; the first failure is
     * thrown at the end. Returns every result.
     */
    suspend fun groups(groups: List<Group>, nodes: List<Node> = emptyList()): List<ProbeResultItem> {
        val results = mutableListOf<ProbeResultItem>()
        val keep = { items: List<ProbeResultItem> -> synchronized(results) { results += items } }
        val groupTests = groups.map { group -> suspend { probeGroup(group, keep) } }
        val nodeTests = nodes.filter { it.providerId != null }.distinctBy { it.id }.map { target -> suspend { attempt { keep(node(target.id)) } } }
        var failure: EngineException? = null
        for (batch in groupTests.chunked(4) + nodeTests.chunked(4)) {
            val errors = coroutineScope { batch.map { async { it() } }.awaitAll() }
            if (failure == null) failure = errors.firstOrNull { it != null }
            val busy = errors.firstOrNull { it?.code == ErrorCode.Busy }
            if (busy != null) throw failure ?: busy
        }
        failure?.let { throw it }
        return results
    }

    /** Probes [group]'s members, in lists of 64 over honk's limit; returns the first failure, or a refusal at once when honk is busy. */
    private suspend fun probeGroup(group: Group, keep: (List<ProbeResultItem>) -> Unit): EngineException? {
        var failed: EngineException? = null
        for (members in if (group.members.size <= 64) listOf(null) else group.members.chunked(64)) {
            val error = attempt {
                val items = probe(body(group.id, members))
                ColdSamples.recordGroup(group.id, items)
                ColdSamples.recordNodes(items)
                keep(items)
            }
            if (error?.code == ErrorCode.Busy) return error
            failed = failed ?: error
        }
        return failed
    }

    private suspend fun attempt(call: suspend () -> Unit): EngineException? = try {
        call()
        null
    } catch (error: EngineException) {
        error
    }

    /** Tests node [nodeId] the same way and waits until its probe ends, for its results; a probe honk could not run fails with its error. */
    suspend fun node(nodeId: String): List<ProbeResultItem> {
        val body = buildJsonObject {
            putJsonObject("target") {
                put("type", "node")
                put("node_id", nodeId)
            }
            put("kind", "http")
            putJsonArray("transport") { add("tcp") }
            put("ip_version", "any")
            put("warmth", "cold")
        }.toString()
        return probe(body).also(ColdSamples::recordNodes)
    }

    /**
     * The public address node [nodeId]'s traffic leaves by, over IPv4 or else IPv6 (`POST /x-honk/exit-ip`): honk asks a
     * fixed Cloudflare server through the node, for 8 seconds at most, and changes no health or selection.
     */
    fun nodeExitIp(nodeId: String): HonkExitIp = exitIp {
        put("type", "node")
        put("node_id", nodeId)
    }

    /** [nodeExitIp] of the node group [groupId] goes through now. */
    fun groupExitIp(groupId: String): HonkExitIp = exitIp {
        put("type", "group")
        put("group_id", groupId)
    }

    private fun exitIp(target: JsonObjectBuilder.() -> Unit): HonkExitIp {
        val body = buildJsonObject {
            putJsonObject("target", target)
            put("ip_version", "auto")
        }.toString()
        return api.read("POST", "/api/v1/x-honk/exit-ip", HonkExitIp.serializer(), body)
    }

    private suspend fun probe(body: String): List<ProbeResultItem> {
        val accepted = api.read("POST", "/api/v1/probes", OperationAccepted.serializer(), body)
        val operation = api.finished(accepted.href)
        if (operation.status == OperationStatus.Failed) {
            throw EngineException(
                when (operation.error?.code) {
                    "probe_cancelled", "probe_deadline", "engine_unavailable", "probe_interrupted", "probe_cleanup_failed" -> ErrorCode.ProbeIncomplete
                    else -> operation.error?.errorCode() ?: ErrorCode.Internal
                },
            )
        }
        return operation.result?.let { nativeJson.decodeFromJsonElement(ProbeResult.serializer(), it).results }.orEmpty()
    }

    private fun body(groupId: String, members: List<GroupMember>?) = buildJsonObject {
        putJsonObject("target") {
            put("type", "group")
            put("group_id", groupId)
        }
        put("kind", "http")
        putJsonArray("transport") { add("tcp") }
        put("ip_version", "any")
        if (members == null) put("members", "direct") else putJsonArray("members") { members.forEach { add(it.id) } }
        put("warmth", "cold")
    }.toString()
}
