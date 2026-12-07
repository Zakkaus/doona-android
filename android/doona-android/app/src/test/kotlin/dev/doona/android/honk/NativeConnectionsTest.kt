package dev.doona.android.honk

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

/** [NativeConnections] against the examples of honk's `/connections` contract. */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeConnectionsTest {
    private val honk = HonkFake()
    private val connections = NativeConnections(honk)

    @Test
    fun listJoinsTcpAndUdpNewestFirst() {
        val example = HonkExamples.fixture("connections/connections-example.json")
        honk.get(LIST_PATH, example)
        honk.get(LIST_PATH, example.replace("\"2026-08-15T09:59:55Z\"", "null"))

        val (udp, tcp) = connections.list().rows

        assertEquals(
            HonkConnection(
                id = "udp-01HZX4K8W6",
                udp = true,
                host = "8.8.8.8",
                port = 53,
                hasDomain = false,
                process = null,
                ownerUid = null,
                outbound = "direct",
                chain = emptyList(),
                ruleId = null,
                ruleExpression = null,
                startedAtEpochMs = Instant.parse("2026-08-15T09:59:55Z").toEpochMilli(),
                upBytes = null,
                downBytes = null,
            ),
            udp,
        )
        assertEquals("example.com", tcp.host)
        assertEquals(443, tcp.port)
        assertEquals("curl", tcp.process)
        assertEquals(10_042L, tcp.ownerUid)
        assertEquals(listOf("group-proxy", "node-hk-01"), tcp.chain)
        assertEquals(20_480uL to 1_048_576uL, tcp.upBytes to tcp.downBytes)
        assertEquals(listOf(tcp, udp.copy(startedAtEpochMs = null)), connections.list().rows)
    }

    @Test
    fun anIpv6DestinationLosesItsBrackets() {
        val body = HonkExamples.fixture("connections/connections-example.json").replace("\"8.8.8.8:53\"", "\"[2001:db8::1]:53\"")
        honk.get(LIST_PATH, body)

        assertEquals("2001:db8::1" to 53, connections.list().rows.first().let { it.host to it.port })
    }

    @Test
    fun closeDeletesTheIdAndMapsAGoneOneToNotFound() {
        honk.on("DELETE", "/api/v1/connections/tcp-01HZX4K8W5", 204, "")
        honk.on("DELETE", "/api/v1/connections/gone", 404, HonkExamples.fixture("connections/close-gone-example.json"))
        honk.on("DELETE", "/api/v1/connections/kernel", 409, "")

        connections.close("tcp-01HZX4K8W5")
        assertEquals(ErrorCode.NotFound, assertThrows(EngineException::class.java) { connections.close("gone") }.code)
        assertEquals(ErrorCode.InvalidArgument, assertThrows(EngineException::class.java) { connections.close("kernel") }.code)
    }

    @Test
    fun theFlowRecorderIsRenewedEveryHalfMinuteOnlyWhileTheTunnelRuns() = runTest {
        honk.on("GET", FLOWS_PATH, 503, HonkExamples.UNAVAILABLE)
        val running = MutableStateFlow(false)
        val keeping = launch { connections.keepFlowsRecordedWhile(running, StandardTestDispatcher(testScheduler)) }
        val renewals = { honk.calls.count { it.path == FLOWS_PATH } }
        runCurrent()
        assertEquals(0, renewals())

        running.value = true
        runCurrent()
        assertEquals(1, renewals())
        advanceTimeBy(NativeConnections.FLOWS_RENEW_MS)
        runCurrent()
        assertEquals(2, renewals())

        running.value = false
        advanceTimeBy(2 * NativeConnections.FLOWS_RENEW_MS)
        runCurrent()
        assertEquals(2, renewals())
        keeping.cancel()
    }

    private companion object {
        const val LIST_PATH = "/api/v1/connections?limit=1000&detail=full"
        const val FLOWS_PATH = "/api/v1/flows?limit=1"
    }
}
