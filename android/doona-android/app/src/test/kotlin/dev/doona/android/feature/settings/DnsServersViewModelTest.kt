package dev.doona.android.feature.settings

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvDnsServer
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** DNS 伺服器 lists honk's declared servers, adds a line for a new one and deletes the line of one no rule names. */
@OptIn(ExperimentalCoroutinesApi::class)
class DnsServersViewModelTest {
    private val io = UnconfinedTestDispatcher()
    private val honk: FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(io)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun upstreamBlock(): List<String> {
        val text = Json.parseToJsonElement(checkNotNull(honk.calls.last { it.method == "PUT" }.body)).jsonObject.getValue("content").jsonPrimitive.content
        return text.lines().dropWhile { it.trim() != "upstream {" }.drop(1).takeWhile { it.trim() != "}" }
    }

    @Test
    fun `the servers are honk's, in file order`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        assertEquals(listOf(RvDnsServer("cloudflare", "udp://1.1.1.1:53", "Proxy"), RvDnsServer("alidns", "udp://8.8.8.8:53", "Proxy")), vm.uiState.value.servers)
    }

    @Test
    fun `the groups are honk's in its order, and a new server sent through one is written with its tag`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        assertEquals(listOf("Proxy", "Auto", "Streaming", "AI", "HK", "TW", "JP", "US"), vm.uiState.value.groups)
        vm.create(RvDnsServer("google", "tls://dns.google:853", "HK"))
        advanceUntilIdle()
        assertEquals("        google: 'tls://dns.google:853' -> HK", upstreamBlock().last())
    }

    @Test
    fun `a save of the tag alone writes it, and none takes it out`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        val listed = RvDnsServer("alidns", "udp://8.8.8.8:53", "Proxy")
        vm.editing(listed)
        for ((via, line) in listOf("direct" to "alidns: 'udp://8.8.8.8:53' -> direct", null to "alidns: 'udp://8.8.8.8:53'")) {
            vm.save(listed.copy(via = via))
            advanceUntilIdle()
            assertEquals(listOf("        cloudflare: 'udp://1.1.1.1:53' -> Proxy", "        $line"), upstreamBlock())
            assertEquals(null, vm.uiState.value.failure)
        }
    }

    @Test
    fun `a tag changed elsewhere since the form opened is not written over`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        val listed = RvDnsServer("alidns", "udp://8.8.8.8:53", "Proxy")
        vm.editing(listed)
        val config = HonkFixtures.body("config/rv-sample")
        val line = "'udp://8.8.8.8:53' -> Proxy"
        check(line in config)
        // As long as Proxy, so honk's span still holds the whole declaration.
        honk.on("GET", "/api/v1/config", 200, config.replace(line, "'udp://8.8.8.8:53' -> media"))
        val server = listed.copy(via = "HK")
        vm.save(server)
        advanceUntilIdle()
        assertEquals(DnsServersFailure.Save(server, ErrorCode.Busy), vm.uiState.value.failure)
        assertEquals(0, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `a new server is the block's last line, going direct`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        vm.create(RvDnsServer("google", "tls://dns.google:853"))
        advanceUntilIdle()
        assertEquals(
            listOf("        cloudflare: 'udp://1.1.1.1:53' -> Proxy", "        alidns: 'udp://8.8.8.8:53' -> Proxy", "        google: 'tls://dns.google:853'"),
            upstreamBlock(),
        )
        assertEquals(null, vm.uiState.value.failure)
    }

    @Test
    fun `a saved address replaces the server's own, its name, route and comment kept`() = runTest {
        val config = HonkFixtures.body("config/rv-sample")
        val line = "'udp://8.8.8.8:53' -> Proxy"
        check(line in config)
        honk.on("GET", "/api/v1/config", 200, config.replace(line, "$line # backup"))
        val vm = DnsServersViewModel(honk, io)
        vm.editing(RvDnsServer("alidns", "udp://8.8.8.8:53", "Proxy"))
        vm.editing(RvDnsServer("alidns", "tls://dns.google:853", "Proxy"))
        vm.save(RvDnsServer("alidns", "tls://dns.google:853", "Proxy"))
        advanceUntilIdle()
        assertEquals(listOf("        cloudflare: 'udp://1.1.1.1:53' -> Proxy", "        alidns: 'tls://dns.google:853' -> Proxy # backup"), upstreamBlock())
        assertEquals(null, vm.uiState.value.failure)
    }

    @Test
    fun `an address changed elsewhere since the form opened is not written over`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        vm.editing(RvDnsServer("alidns", "udp://8.8.8.8:53", "Proxy"))
        val config = HonkFixtures.body("config/rv-sample")
        honk.on("GET", "/api/v1/config", 200, config.replace("udp://8.8.8.8:53", "udp://9.9.9.9:53"))
        val server = RvDnsServer("alidns", "tls://dns.google:853", "Proxy")
        vm.save(server)
        advanceUntilIdle()
        assertEquals(DnsServersFailure.Save(server, ErrorCode.Busy), vm.uiState.value.failure)
        assertEquals(0, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `a server whose file cannot be written is marked and not saved`() = runTest {
        val config = HonkFixtures.body("config/rv-sample")
        check(Regex("\"writable\"\\s*:\\s*true") in config)
        honk.on("GET", "/api/v1/config", 200, config.replace(Regex("\"writable\"\\s*:\\s*true"), "\"writable\": false"))
        val vm = DnsServersViewModel(honk, io)
        assertEquals(setOf("cloudflare", "alidns"), vm.uiState.value.readOnly)

        val server = RvDnsServer("alidns", "udp://9.9.9.9:53")
        vm.save(server)
        advanceUntilIdle()
        assertEquals(DnsServersFailure.Save(server, ErrorCode.NonNativeSource), vm.uiState.value.failure)
        assertEquals(0, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `a server a DNS rule names stays, and one no rule names goes`() = runTest {
        honk.on("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace("-> alidns", "-> cloudflare").replace("\"upstream\": \"alidns\"", "\"upstream\": \"cloudflare\""))
        val vm = DnsServersViewModel(honk, io)
        vm.remove("cloudflare")
        advanceUntilIdle()
        assertEquals(DnsServersFailure.Refused("cloudflare", 2), vm.uiState.value.failure)
        assertEquals(0, honk.calls.count { it.method == "PUT" })

        vm.remove("alidns")

        advanceUntilIdle()
        assertEquals(listOf("        cloudflare: 'udp://1.1.1.1:53' -> Proxy"), upstreamBlock())
    }

    @Test
    fun `a name honk does not take is refused and nothing is written`() = runTest {
        val vm = DnsServersViewModel(honk, io)
        for (name in listOf("a b", "Backup", "reject")) {
            val server = RvDnsServer(name, "udp://9.9.9.11:53")
            vm.create(server)
            advanceUntilIdle()
            assertEquals(DnsServersFailure.Create(server, ErrorCode.InvalidArgument), vm.uiState.value.failure)
        }
        assertEquals(0, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `a change honk refuses says why and keeps the list`() = runTest {
        honk.on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete").replace("\"succeeded\"", "\"failed\""))
        val vm = DnsServersViewModel(honk, io)
        vm.create(RvDnsServer("google", "tls://dns.google:853"))
        advanceUntilIdle()
        assertEquals(DnsServersFailure.Create(RvDnsServer("google", "tls://dns.google:853"), ErrorCode.InvalidArgument), vm.uiState.value.failure)
        assertEquals(2, vm.uiState.value.servers?.size)
    }

    @Test
    fun `a server a flat table names stays in any case, and one nothing names goes`() = runTest {
        val honk = PolicyHonkFixtures.flatDns()
        // Only the routing table's AliDNS names alidns: the resolver's lower-case reference goes.
        val config = HonkFixtures.body("config/flat-dns")
        check("rcode(nxdomain) -> alidns" in config)
        honk.on("GET", "/api/v1/config", 200, config.replace("rcode(nxdomain) -> alidns", "rcode(nxdomain) -> accept"))
        val vm = DnsServersViewModel(honk, io)
        // A rule writes AliDNS, the node-host table local, and only a resolver's own line cloudflare.
        for (name in listOf("alidns", "local", "cloudflare")) {
            vm.remove(name)
            advanceUntilIdle()
            assertEquals(DnsServersFailure.Refused(name, null), vm.uiState.value.failure)
        }
        assertEquals(0, honk.calls.count { it.method == "PUT" })

        vm.remove("spare")

        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.failure)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `a flat table's first server is written after the built-in one, the fallback unchanged`() = runTest {
        val honk = PolicyHonkFixtures.flatDns()
        val config = Json.parseToJsonElement(HonkFixtures.body("config/flat-dns")).jsonObject
        val main = config.getValue("sources").jsonArray.single().jsonObject
        val content = "dns {\n    routing {\n        fallback: default\n    }\n}\n"
        honk.on("GET", "/api/v1/config", 200, JsonObject(config + ("sources" to JsonArray(listOf(JsonObject(main + ("content" to JsonPrimitive(content))))))).toString())
        val vm = DnsServersViewModel(honk, io)
        vm.create(RvDnsServer("quad9", "udp://9.9.9.9:53"))
        advanceUntilIdle()
        val put = Json.parseToJsonElement(checkNotNull(honk.calls.single { it.method == "PUT" }.body)).jsonObject
        assertEquals(
            content.removeSuffix("}\n") + "    upstream {\n        default: 'udp://223.5.5.5:53'\n        quad9: 'udp://9.9.9.9:53'\n    }\n}\n",
            put.getValue("content").jsonPrimitive.content,
        )
    }
}
