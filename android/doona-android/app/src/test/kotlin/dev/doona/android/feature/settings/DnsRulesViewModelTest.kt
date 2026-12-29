package dev.doona.android.feature.settings

import dev.doona.android.engine.ErrorCode
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkDnsRule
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** DNS 規則 lists honk's two DNS lists and removes a statement by deleting the line honk names. */
@OptIn(ExperimentalCoroutinesApi::class)
class DnsRulesViewModelTest {
    private val io = UnconfinedTestDispatcher()
    private val honk: FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(io)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun DnsRulesViewModel.key(index: Int): String = checkNotNull(uiState.value.lists?.query?.get(index)?.key)

    @Test
    fun `each list is honk's in order, its fallback last`() = runTest {
        val vm = DnsRulesViewModel(honk, io)
        val query = listOf(
            RvDnsRow("qname(geosite:category-ads-all)", RvDnsAction.Reject),
            RvDnsRow("qname(geosite:cn)", RvDnsAction.Upstream, "alidns"),
            RvDnsRow(null, RvDnsAction.Upstream, "cloudflare"),
        )
        val lists = checkNotNull(vm.uiState.value.lists)
        assertEquals(RvDnsLists(query, listOf(RvDnsRow(null, RvDnsAction.Accept))), lists.copy(query = lists.query.map { it.copy(key = null) }, response = lists.response.map { it.copy(key = null) }))
    }

    @Test
    fun `a removal asked of an older read removes nothing`() = runTest {
        val vm = DnsRulesViewModel(honk, io)
        val asked = vm.key(1)
        honk.on("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace("generation-42", "generation-43"))
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("generation-42", "generation-43"))
        vm.retry()
        advanceUntilIdle()
        vm.remove(asked)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), honk.calls.filter { it.method == "PUT" }.map { it.path })
    }

    @Test
    fun `a rule paused in its file is listed as off, in its place`() = runTest {
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("fallback: cloudflare\\n", "# doona:paused qname(suffix: x.example) -> reject # was -> cloudflare\\n            fallback: cloudflare\\n"))
        val vm = DnsRulesViewModel(honk, io)
        val query = checkNotNull(vm.uiState.value.lists).query
        assertEquals(
            listOf("qname(geosite:category-ads-all)" to true, "qname(geosite:cn)" to true, "qname(suffix: x.example)" to false, null to true),
            query.map { it.source to it.enabled },
        )
        assertEquals(RvDnsAction.Reject, query[2].action)
    }

    @Test
    fun asIsActionDoesNotRequireAnUpstream() {
        val rule = HonkDnsRule("r", 0, "fallback: asis", "asis", null, null, "fallback")
        assertEquals(RvDnsRow(null, RvDnsAction.AsIs), rvDnsRow(rule, RvDnsList.Query))
    }

    @Test
    fun `a removal deletes the statement's line, and a file changed since is busy`() = runTest {
        val vm = DnsRulesViewModel(honk, io)
        vm.remove(vm.key(1))
        advanceUntilIdle()
        val text = Json.parseToJsonElement(checkNotNull(honk.calls.single { it.method == "PUT" }.body)).jsonObject.getValue("content").jsonPrimitive.content
        val sources = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample")).jsonObject.getValue("sources").jsonArray
        val before = sources[0].jsonObject.getValue("content").jsonPrimitive.content
        assertEquals(before.lines().filterIndexed { i, _ -> i != 79 }, text.lines())

        honk.on("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace("\"content_sha256\": \"4", "\"content_sha256\": \"5"))
        vm.retry()
        advanceUntilIdle()
        vm.remove(vm.key(1))
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.uiState.value.removeFailure?.second)
    }

    @Test
    fun retryResubmitsTheRefusedRemoval() = runTest {
        val path = "/api/v1/config/sources/source-main"
        val vm = DnsRulesViewModel(honk, io)
        honk.on("PUT", path, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.remove(vm.key(1))
        advanceUntilIdle()
        val refused = honk.calls.single { it.method == "PUT" }.body
        honk.calls.clear()
        honk.on("PUT", path, 202, HonkFixtures.body("config-replace/queued"))
        checkNotNull(vm.uiState.value.removeFailure).third()
        advanceUntilIdle()
        assertEquals(refused, honk.calls.single { it.method == "PUT" }.body)
    }

    @Test
    fun `a flat configuration's tables are listed in honk's order, each rule at its line`() = runTest {
        val tables = checkNotNull(DnsRulesViewModel(PolicyHonkFixtures.flatDns(), io).uiState.value.lists).tables
        val routing = listOf(
            RvDnsTableRow("qname(geosite:category-ads-all)", "config.dae" to 90, RvDnsAction.Reject),
            RvDnsTableRow("qtype(https)", "config.dae" to 91, stages = listOf("reject(nxdomain)")),
            RvDnsTableRow("qname(geosite:cn)", "config.dae" to 92, RvDnsAction.Upstream, "alidns", listOf("ttl(60)")),
            RvDnsTableRow(null, "config.dae" to 95, RvDnsAction.Upstream, "checked", listOf("prefer(ipv4)")),
        )
        val nodeHost = listOf(RvDnsTableRow("qname(suffix: harbor-cloud.example)", "config.dae" to 86, RvDnsAction.Upstream, "local"))
        val checked = listOf(
            RvDnsTableRow("rcode(nxdomain)", "config.dae" to 80, RvDnsAction.Upstream, "alidns"),
            RvDnsTableRow("resp_ip(geoip: private)", "config.dae" to 81, RvDnsAction.Reject),
            RvDnsTableRow(null, "config.dae" to 82, RvDnsAction.Accept),
        )
        assertEquals(
            listOf(RvDnsTable(RvDnsTableKind.Routing, routing), RvDnsTable(RvDnsTableKind.NodeHost, nodeHost), RvDnsTable(RvDnsTableKind.Resolver, checked, "checked")),
            tables,
        )
    }
}
