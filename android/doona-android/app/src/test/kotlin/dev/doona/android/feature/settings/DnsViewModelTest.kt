package dev.doona.android.feature.settings

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.honk.UPSTREAMS_PATH
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** DNS reads the server honk's request fallback names and writes a preset or 自訂 as that server's address. */
@OptIn(ExperimentalCoroutinesApi::class)
class DnsViewModelTest {
    private val io = UnconfinedTestDispatcher()
    private val honk: FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(io)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun page() = DnsViewModel(honk, io).apply { refresh() }

    private val DnsViewModel.state: DnsUiState get() = checkNotNull(uiState.value) { "honk has not answered" }

    /** The lines of the file honk was last handed, trimmed. */
    private fun writtenLines(): List<String> = Json.parseToJsonElement(checkNotNull(honk.calls.last { it.method == "PUT" }.body)).jsonObject
        .getValue("content").jsonPrimitive.content.lines().map(String::trim)

    /** The server line of the file honk was last handed. */
    private fun written(name: String): String = writtenLines().single { it.startsWith("$name:") }

    @Test
    fun `the page shows the fallback's server, and a preset becomes its address and name`() = runTest {
        val vm = page()
        assertEquals("udp://1.1.1.1:53", vm.state.upstream?.address)
        assertNull(rvDnsUpstream(vm.state.upstream?.address))

        vm.select(RvDnsUpstream.Quad9)

        advanceUntilIdle()
        assertEquals("quad9: 'https://9.9.9.9/dns-query?tls_server_name=dns.quad9.net' -> Proxy", written("quad9"))
        assertEquals("the routing fallback stays", listOf("fallback: proxy", "fallback: quad9"), writtenLines().filter { it.startsWith("fallback:") })
        assertEquals("\"${honkSha()}\"", honk.calls.last { it.method == "PUT" }.headers["If-Match"])
    }

    @Test
    fun `under a flat table a preset changes the fallback server's address and keeps its name`() = runTest {
        val flat = PolicyHonkFixtures.flatDns()
        for ((path, body) in listOf("/api/v1/config" to "config/flat-dns", "/api/v1/dns/rules" to "dns-rules/flat-dns")) {
            flat.on("GET", path, 200, HonkFixtures.body(body).replace("fallback: checked", "fallback: AliDNS"))
        }
        val vm = DnsViewModel(flat, io).apply { refresh() }
        assertEquals("alidns", vm.state.upstream?.name)

        vm.select(RvDnsUpstream.Quad9)

        advanceUntilIdle()
        val text = Json.parseToJsonElement(checkNotNull(flat.calls.single { it.method == "PUT" }.body)).jsonObject.getValue("content").jsonPrimitive.content
        assertTrue("alidns: 'https://9.9.9.9/dns-query?tls_server_name=dns.quad9.net' -> Proxy" in text)
        assertTrue("fallback: AliDNS -> prefer(ipv4)" in text)
    }

    @Test
    fun `a preset whose name another server has takes a number, and that server's rules stay`() = runTest {
        val vm = page()

        vm.select(RvDnsUpstream.AliDns)

        advanceUntilIdle()
        assertEquals("alidns2: 'https://223.5.5.5/dns-query?tls_server_name=dns.alidns.com' -> Proxy", written("alidns2"))
        assertEquals("alidns: 'udp://8.8.8.8:53' -> Proxy", written("alidns"))
        assertTrue("qname(geosite:cn) -> alidns" in writtenLines())
        assertEquals("the routing fallback stays", listOf("fallback: proxy", "fallback: alidns2"), writtenLines().filter { it.startsWith("fallback:") })
    }

    @Test
    fun `a preset keeps the name an unwritten request fallback goes to`() = runTest {
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("cloudflare: '", "default   : '"))
        val rules = Json.parseToJsonElement(HonkFixtures.body("dns-rules/rv-sample")).jsonObject
        val request = rules.getValue("request").jsonArray
        val unwritten = JsonObject(request.last().jsonObject + mapOf("expression" to JsonPrimitive("fallback: default"), "upstream" to JsonPrimitive("default"), "source" to JsonNull))
        honk.on("GET", "/api/v1/dns/rules", 200, JsonObject(rules + ("request" to JsonArray(request.dropLast(1) + unwritten))).toString())
        val vm = page()

        vm.select(RvDnsUpstream.Quad9)

        advanceUntilIdle()
        // Not [written]: policy groups also have `default:` lines.
        assertTrue("default: 'https://9.9.9.9/dns-query?tls_server_name=dns.quad9.net' -> Proxy" in writtenLines())
    }

    @Test
    fun `a read that replaces the state while 自訂 saves keeps its sheet until the write answers`() = runTest {
        val vm = DnsViewModel(honk, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)).apply { refresh() }
        advanceUntilIdle()
        vm.openCustom()
        vm.editCustom("9.9.9.9")
        honk.on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-running"))
        vm.saveCustom()
        runCurrent()

        honk.on("GET", UPSTREAMS_PATH, 200, """{"generation_id":"generation-42","upstreams":[]}""")
        vm.refresh()
        runCurrent()

        assertNull(vm.state.upstream)
        assertTrue(vm.state.customOpen)
        assertEquals("9.9.9.9", vm.state.customText)
        assertTrue(vm.state.savingCustom)
        honk.on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        advanceUntilIdle()
        assertFalse(vm.state.customOpen)
        assertFalse(vm.state.savingCustom)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `while 自訂 saves no preset writes and the sheet stays`() = runTest {
        val vm = DnsViewModel(honk, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)).apply { refresh() }
        advanceUntilIdle()
        vm.openCustom()
        vm.editCustom("9.9.9.9")
        vm.saveCustom()

        vm.dismissCustom()
        vm.select(RvDnsUpstream.Quad9)

        assertTrue(vm.state.customOpen)
        assertNull(vm.state.pending)
        advanceUntilIdle()
        assertEquals(1, honk.calls.count { it.method == "PUT" })
        assertFalse(vm.state.customOpen)
    }

    @Test
    fun `a rejected preset retries against the newly read source`() = runTest {
        val vm = DnsViewModel(honk, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)).apply { refresh() }
        advanceUntilIdle()
        val source = "/api/v1/config/sources/source-main"
        val fresh = "b".repeat(64)
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace(honkSha(), fresh))
        honk.on("PUT", source, 412, HonkFixtures.body("errors/stale-revision"))
        vm.select(RvDnsUpstream.Quad9)
        assertEquals(RvDnsUpstream.Quad9, vm.state.pending)
        advanceUntilIdle()
        assertNull(vm.state.pending)
        val failure = checkNotNull(vm.state.presetFailure)
        assertEquals(RvDnsUpstream.Quad9 to ErrorCode.Busy, failure)
        honk.on("PUT", source, 202, HonkFixtures.body("config-replace/queued"))
        vm.select(failure.first)
        advanceUntilIdle()
        assertEquals(listOf("\"${honkSha()}\"", "\"$fresh\""), honk.calls.filter { it.method == "PUT" }.map { it.headers["If-Match"] })
        assertNull(vm.state.presetFailure)
    }

    @Test
    fun `自訂 opens on the server as typed and writes a typed address as plain DNS`() = runTest {
        val vm = DnsViewModel(honk, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)).apply { refresh() }
        advanceUntilIdle()
        vm.openCustom()
        assertTrue(vm.state.customOpen)
        assertEquals("1.1.1.1", vm.state.customText)

        vm.editCustom(" 2606:4700:4700::1111 ")
        vm.saveCustom()
        assertTrue(vm.state.savingCustom)
        vm.saveCustom()
        advanceUntilIdle()
        assertFalse(vm.state.savingCustom)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
        assertFalse(vm.state.customOpen)
        assertEquals("cloudflare: 'udp://[2606:4700:4700::1111]:53' -> Proxy", written("cloudflare"))

        vm.openCustom()
        vm.editCustom("tls://dns.google:853")
        vm.saveCustom()
        advanceUntilIdle()
        assertEquals("cloudflare: 'tls://dns.google:853' -> Proxy", written("cloudflare"))
    }

    @Test
    fun `自訂 refused over a changed file saves over the file read again`() = runTest {
        val vm = page()
        vm.openCustom()
        vm.editCustom("9.9.9.9")
        val source = "/api/v1/config/sources/source-main"
        val fresh = "b".repeat(64)
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace(honkSha(), fresh).replace("8.8.8.8", "10.0.0.1"))
        honk.on("PUT", source, 412, HonkFixtures.body("errors/stale-revision"))
        vm.saveCustom()
        advanceUntilIdle()
        assertTrue(vm.state.customOpen)
        assertEquals("9.9.9.9", vm.state.customText)
        assertEquals(ErrorCode.Busy, vm.state.customError)

        honk.on("PUT", source, 202, HonkFixtures.body("config-replace/queued"))
        vm.saveCustom()
        advanceUntilIdle()
        assertEquals(listOf("\"${honkSha()}\"", "\"$fresh\""), honk.calls.filter { it.method == "PUT" }.map { it.headers["If-Match"] })
        assertEquals("the other writer's change stays", "alidns: 'udp://10.0.0.1:53' -> Proxy", written("alidns"))
    }

    @Test
    fun `a draft stays through later reads when a failed write leaves no server to write`() = runTest {
        val vm = page()
        vm.openCustom()
        vm.editCustom("9.9.9.9")
        honk.on("PUT", "/api/v1/config/sources/source-main", 412, HonkFixtures.body("errors/stale-revision"))
        honk.on("GET", UPSTREAMS_PATH, 200, """{"generation_id":"generation-42","upstreams":[]}""")
        vm.saveCustom()
        advanceUntilIdle()

        vm.refresh()
        advanceUntilIdle()

        assertNull(vm.state.writable)
        assertTrue(vm.state.customOpen)
        assertEquals("9.9.9.9", vm.state.customText)
        assertEquals(ErrorCode.Busy, vm.state.customError)
    }

    @Test
    fun `a passing read failure keeps the server and the open 自訂 sheet`() = runTest {
        val vm = page()
        vm.openCustom()
        vm.editCustom("9.9.9.9")

        honk.on("GET", "/api/v1/config", 503, "{}")
        vm.refresh()
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.state.readFailure)
        assertEquals("udp://1.1.1.1:53", vm.state.upstream?.address)
        assertTrue(vm.state.customOpen)
        assertEquals("9.9.9.9", vm.state.customText)
    }

    @Test
    fun `a saved address whose read back fails leaves no older server to write over`() = runTest {
        val vm = page()
        vm.openCustom()
        vm.editCustom("9.9.9.9")
        honk.on("GET", "/api/v1/config", 503, "{}")
        vm.saveCustom()
        advanceUntilIdle()
        assertFalse(vm.state.customOpen)
        assertEquals(ErrorCode.Busy, vm.state.readFailure)
        assertNull(vm.state.upstream)

        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("1.1.1.1", "9.9.9.9"))
        vm.refresh()
        advanceUntilIdle()
        assertEquals("udp://9.9.9.9:53", vm.state.upstream?.address)
    }

    @Test
    fun `what is not one address keeps the sheet open with why, and typing clears it`() = runTest {
        val vm = page()
        vm.openCustom()
        for (typed in listOf("dns.example", "fe80::1", "1.1.1.1, 8.8.8.8", "300.1.1.1", "1.1.1.1:70000")) {
            vm.editCustom(typed)
            assertNull(vm.state.customError)
            vm.saveCustom()
            advanceUntilIdle()
            assertTrue(typed, vm.state.customOpen)
            assertEquals(typed, ErrorCode.InvalidArgument, vm.state.customError)
        }
        assertEquals(0, honk.calls.count { it.method == "PUT" })

        vm.dismissCustom()
        assertFalse(vm.state.customOpen)
    }

    @Test
    fun `typed addresses take honk's form`() {
        assertEquals("udp://1.1.1.1:53", DnsViewModel.honkAddress("1.1.1.1"))
        assertEquals("udp://1.1.1.1:5353", DnsViewModel.honkAddress("1.1.1.1:5353"))
        assertEquals("udp://[2001:4860:4860::8888]:5353", DnsViewModel.honkAddress("[2001:4860:4860::8888]:5353"))
        assertEquals("https://dns.example/dns-query", DnsViewModel.honkAddress("https://dns.example/dns-query"))
        assertNull(DnsViewModel.honkAddress("doh://dns.example"))
    }

    @Test
    fun `自訂 keeps the scheme where the short form is not an address`() {
        assertEquals("udp://dns.google:53", DnsViewModel.typed("udp://dns.google:53"))
        assertEquals("1.1.1.1:5353", DnsViewModel.typed("udp://1.1.1.1:5353"))
        assertEquals("2606:4700:4700::1111", DnsViewModel.typed("udp://[2606:4700:4700::1111]:53"))
    }

    @Test
    fun `新增伺服器 and 自訂 take what honk's endpoint parser takes`() {
        mapOf(
            "8.8.8.8" to "udp://8.8.8.8:53",
            "2606:4700:4700::1111" to "udp://[2606:4700:4700::1111]:53",
            "[2606:4700:4700::1111]" to "udp://[2606:4700:4700::1111]:53",
            "[2606:4700:4700::1111]:5353" to "udp://[2606:4700:4700::1111]:5353",
            "::ffff:1.1.1.1" to "udp://[::ffff:1.1.1.1]:53",
            "udp://[2606:4700:4700::1111]:53" to "udp://[2606:4700:4700::1111]:53",
            "https://[2606:4700:4700::1111]/dns-query" to "https://[2606:4700:4700::1111]/dns-query",
            "tls://[2001:4860:4860::8888]:853" to "tls://[2001:4860:4860::8888]:853",
            "quic://[2606:4700:4700::1111]" to "quic://[2606:4700:4700::1111]",
            "https://1.1.1.1/dns-query?tls_server_name=cloudflare-dns.com" to "https://1.1.1.1/dns-query?tls_server_name=cloudflare-dns.com",
            "tcp+udp://1.1.1.1:53" to "tcp+udp://1.1.1.1:53",
            "TLS://dns.google:853" to "tls://dns.google:853",
            "Https://dns.example/Dns-Query" to "https://dns.example/Dns-Query",
            "h3://dns.example" to "h3://dns.example",
            "http3://dns.example/dns-query" to "http3://dns.example/dns-query",
            "udp+tcp://1.1.1.1:53" to "udp+tcp://1.1.1.1:53",
        ).forEach { (typed, written) -> assertEquals(typed, written, DnsViewModel.honkAddress(typed)) }
        listOf(
            "fe80::1%wlan0",
            "[fe80::1%wlan0]:53",
            "udp://[fe80::1%wlan0]:53",
            "udp://[fe80::1]:53",
            "fe80::1",
            "169.254.1.1",
            "https://[2606::1/dns-query",
            "[2606::1",
            "[2606::1]:",
            "[1.1.1.1]:53",
            "1::2::3",
            "1:2:3:4:5:6:7:8:9",
            "12345::1",
            "300.1.1.1",
            "https://300.1.1.1/dns-query",
            "1.1.1.1:0",
            "1.1.1.1:70000",
            "udp://1.1.1.1:70000",
            "dns.google",
            "https://",
            "udp://1.1.1.1 :53",
            "doh://dns.example",
        ).forEach { assertNull(it, DnsViewModel.honkAddress(it)) }
    }

    private fun honkSha(): String = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample")).jsonObject.getValue("sources").let {
        (it as kotlinx.serialization.json.JsonArray)[0].jsonObject.getValue("content_sha256").jsonPrimitive.content
    }
}
