package dev.doona.android.honk

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** honk's probes through its native API. Blocking: run on `Dispatchers.IO`. */
internal class NativeProbes(private val api: NativeApi) {
    /**
     * Tests the nodes of each of [groups], then each user node of [nodes] in none of them on its own, by HTTP over TCP,
     * from cold, and waits until every admitted probe ends. Groups with one check URL measure a node alike, so one of
     * them tests it for all. A member group is not tested: its own nodes are, when it is one of [groups]. Targets go four
     * at a time (honk runs at most four probe jobs). A target or a list that fails does not stop the others, but a busy
     * honk stops everything after its batch, or after the list it refused; the first failure is thrown at the end.
     * Returns every result.
     */
    suspend fun groups(groups: Collection<Group>, nodes: List<Node> = emptyList()): List<ProbeResultItem> {
        val results = mutableListOf<ProbeResultItem>()
        val keep = { items: List<ProbeResultItem> -> synchronized(results) { results += items } }
        val groupTests = groups.groupBy { it.config?.checkUrl }.values.flatMap { alike ->
            val taken = mutableSetOf<String>()
            alike.sortedByDescending { it.nodeIds().size }.mapNotNull { group ->
                val ids = group.nodeIds().filter(taken::add)
                if (ids.isEmpty()) null else suspend { probeGroup(group, ids, alike, keep) }
            }
        }
        val grouped = groups.flatMapTo(mutableSetOf()) { it.nodeIds() }
        val single = nodes.filter { it.providerId != null && it.id !in grouped }.distinctBy { it.id }
        val nodeTests = single.map { target -> suspend { attempt { keep(node(target.id)) } } }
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

    /**
     * Probes nodes [ids] of [group], a list at a time, for every group of [alike]; returns the first failure, or a
     * refusal at once when honk is busy. A list whose slow nodes used up its time leaves others unmeasured: those go
     * again in lists honk starts whole.
     */
    private suspend fun probeGroup(group: Group, ids: List<String>, alike: List<Group>, keep: (List<ProbeResultItem>) -> Unit): EngineException? {
        var failed: EngineException? = null
        val lists = ArrayDeque(ids.chunked(MAX_MEMBERS))
        while (lists.isNotEmpty()) {
            val members = lists.removeFirst()
            val error = attempt {
                val probed = probe(body(group.id, members))
                val items = if (members.size > STARTED_AT_ONCE) probed else probed.unanswered()
                val unmeasured = items.groupBy { it.memberId }.filterValues { rows -> rows.all { it.state == HealthState.Unknown } && rows.any { it.error == DEADLINE } }.keys
                val measured = items.filter { it.memberId !in unmeasured }
                alike.forEach { ColdSamples.recordGroup(it.id, measured) }
                ColdSamples.recordNodes(measured)
                keep(measured)
                lists += unmeasured.chunked(STARTED_AT_ONCE)
            }
            if (error?.code == ErrorCode.Busy) return error
            failed = failed ?: error
        }
        return failed
    }

    private fun Group.nodeIds() = members.filter { it.kind == MemberKind.Node }.map { it.id }

    /** These results of a probe that started every check at once: one that ran out of time is a node that did not answer. */
    private fun List<ProbeResultItem>.unanswered() = map { if (it.error == DEADLINE) it.copy(state = HealthState.Unavailable) else it }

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
        return probe(body).unanswered().also(ColdSamples::recordNodes)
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

    /** Runs one probe; while honk has no room for it (429, thirty a minute), waits as long as honk says. */
    private suspend fun probe(body: String): List<ProbeResultItem> {
        var response = api.call("POST", PROBES, body)
        while (response.status == 429) {
            delay(response.retryAfterSeconds.coerceAtLeast(1) * 1_000L)
            response = api.call("POST", PROBES, body)
        }
        val accepted = nativeJson.decodeFromString(OperationAccepted.serializer(), response.expectOk("POST", PROBES))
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

    private fun body(groupId: String, members: List<String>) = buildJsonObject {
        putJsonObject("target") {
            put("type", "group")
            put("group_id", groupId)
        }
        put("kind", "http")
        putJsonArray("transport") { add("tcp") }
        put("ip_version", "any")
        putJsonArray("members") { members.forEach { add(it) } }
        put("warmth", "cold")
    }.toString()

    private companion object {
        const val PROBES = "/api/v1/probes"

        /** honk's limit on one list. */
        const val MAX_MEMBERS = 64

        /** The nodes whose IPv4 and IPv6 checks honk runs together, ten at a time. */
        const val STARTED_AT_ONCE = 5

        /** honk's error for a check its job's 30 seconds ended, or never reached. */
        const val DEADLINE = "deadline"
    }
}
