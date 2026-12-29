package dev.doona.android.feature.settings

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvMatchKind
import dev.doona.android.feature.policies.RvRuleDraft
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeResponse
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A DNS rule's page on the sample (config/rv-sample, dns-rules/rv-sample): it reads a statement and writes its line. */
@OptIn(ExperimentalCoroutinesApi::class)
class DnsRuleEditViewModelTest {
    private val io = UnconfinedTestDispatcher()
    private val honk: FakeHonk = PolicyHonkFixtures.rvSample().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }
    private val before = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample")).jsonObject.getValue("sources").jsonArray[0]
        .jsonObject.getValue("content").jsonPrimitive.content.lines()

    @Before
    fun setUp() = Dispatchers.setMain(io)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun rules(generation: Int) = HonkFixtures.body("dns-rules/rv-sample")
        .replace("generation-42", "generation-$generation").replace("\"dns_", "\"instance:$generation:dns_")

    @Test
    fun `a statement opens with its action, server and line, and 套用 rewrites the line`() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", io)
        val ui = vm.uiState.value
        val draft = checkNotNull(ui.draft)
        assertEquals(RvDnsAction.Upstream to "alidns", draft.action to draft.upstream)
        assertEquals(listOf("cloudflare", "alidns"), ui.upstreams.map { it.name })
        assertEquals(80, checkNotNull(checkNotNull(ui.at).statement).hunks.single().single().line)
        vm.change(draft.copy(action = RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it[79] = "            qname(geosite:cn) -> reject" }, written())
        assertTrue(vm.uiState.value.done)
    }

    @Test
    fun `套用 writes nothing for a server the list does not hold`() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(upstream = "gone"))
        vm.apply()
        advanceUntilIdle()
        assertTrue(honk.calls.none { it.method == "PUT" })
    }

    @Test
    fun `a neighbour in another file is said to be there`() = runTest {
        val body = HonkFixtures.body("dns-rules/rv-sample")
        val second = body.indexOf("qname(geosite:cn)")
        honk.on("GET", "/api/v1/dns/rules", 200, body.substring(0, second) + body.substring(second).replaceFirst("source-main", "source-extra"))
        val at = checkNotNull(DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:0", io).uiState.value.at)
        assertEquals(false to true, at.aboveElsewhere to at.belowElsewhere)
    }

    @Test
    fun `a new query goes before the fallback`() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, null, io)
        vm.change(RvDnsRuleDraft(RvDnsList.Query, RvRuleDraft(RvMatchKind.Suffix, "corp.example", ""), RvDnsAction.Upstream, "cloudflare"))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.take(80) + "            qname(suffix: corp.example) -> cloudflare" + before.drop(80), written())
    }

    @Test
    fun `下移 moves each line's comment with its statement, and 套用 keeps the line's comment`() = runTest {
        val ads = "            qname(geosite:category-ads-all) -> reject  # ads"
        val cn = "            qname(geosite:cn) -> alidns  # mainland"
        val config = HonkFixtures.body("config/rv-sample")
            .replace("-> reject\\n", "-> reject  # ads\\n")
            .replace("-> alidns\\n", "-> alidns  # mainland\\n")
        honk.on("GET", "/api/v1/config", 200, config)
        val commented = before.toMutableList().also {
            it[77] = ads
            it[79] = cn
        }
        honk.on("GET", "/api/v1/dns/rules", 200, rules(42))
        DnsRuleEditViewModel(honk, RvDnsList.Query, "instance:42:dns_request:0", io).move(2)
        advanceUntilIdle()
        assertEquals(commented.take(76) + commented.slice(78..79) + commented.slice(76..77) + commented.drop(80), written())

        honk.calls.clear()
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "instance:42:dns_request:1", io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        assertEquals(commented.toMutableList().also { it[79] = "            qname(geosite:cn) -> reject  # mainland" }, written())
    }

    @Test
    fun `a new response, with no response list written, opens one in dns routing`() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Response, null, io)
        vm.change(RvDnsRuleDraft(RvDnsList.Response, RvRuleDraft(RvMatchKind.Private, "", ""), RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        val text = written()
        val at = text.indexOf("        response {")
        assertTrue(at > 74)
        assertEquals(listOf("        response {", "            ip(geoip: private) -> reject", "        }"), text.subList(at, at + 3))
        assertEquals(before.size + 3, text.size)
    }

    @Test
    fun `retry applies edits made before the first refusal arrived`() = runTest {
        val path = "/api/v1/config/sources/source-main"
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        honk.on("PUT", path, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.apply()
        vm.change(checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject))
        advanceUntilIdle()
        honk.calls.clear()
        honk.on("PUT", path, 202, HonkFixtures.body("config-replace/queued"))
        checkNotNull(vm.uiState.value.writeFailure).second()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it[79] = "            qname(geosite:cn) -> reject" }, written())
    }

    @Test
    fun `retry a refused delete removes the statement instead of saving the draft`() = runTest {
        val path = "/api/v1/config/sources/source-main"
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject))
        honk.on("PUT", path, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.delete()
        advanceUntilIdle()
        val retry = checkNotNull(vm.uiState.value.writeFailure).second
        honk.calls.clear()
        honk.on("PUT", path, 202, HonkFixtures.body("config-replace/queued"))
        retry()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it.removeAt(79) }, written())
        assertTrue(vm.uiState.value.done)
    }

    @Test
    fun retryRecognisesANewQueryAfterTheOperationAnswerWasLost() = runTest {
        honk.on("GET", "/api/v1/dns/rules", 200, rules(42))
        honk.on("GET", "/api/v1/operations/op-config-01", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, null, io)
        vm.change(RvDnsRuleDraft(RvDnsList.Query, RvRuleDraft(RvMatchKind.Suffix, "corp.example", ""), RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        val failure = checkNotNull(vm.uiState.value.writeFailure)
        assertEquals(ErrorCode.Unconfirmed, failure.first)
        val line = "            qname(suffix: corp.example) -> reject"
        assertEquals(before.take(80) + line + before.drop(80), written())
        val landed = HonkFixtures.body("config/rv-sample").replace("generation-42", "generation-43").replace(before[80], "$line\\n${before[80]}")
        honk.on("GET", "/api/v1/config", 200, landed)
        failure.second()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.done)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun applyingAgainRecognisesOrEditsTheUnconfirmedQuery() = runTest {
        val config = HonkFixtures.body("config/rv-sample")
        val operation = "/api/v1/operations/op-config-01"
        val line = "            qname(suffix: new.example) -> reject"
        for (changed in listOf(false, true)) {
            honk.on("GET", "/api/v1/config", 200, config)
            honk.on("GET", operation, 503, HonkFixtures.body("errors/snapshot-unavailable"))
            honk.calls.clear()
            val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, null, io)
            val draft = RvDnsRuleDraft(RvDnsList.Query, RvRuleDraft(RvMatchKind.Suffix, "new.example", ""), RvDnsAction.Reject)
            vm.change(draft)
            vm.apply()
            advanceUntilIdle()
            assertEquals(ErrorCode.Unconfirmed, vm.uiState.value.writeFailure?.first)
            assertEquals(before.take(80) + line + before.drop(80), written())

            val landed = config.replace("generation-42", "generation-43").replace(before[80], "$line\\n${before[80]}")
            honk.on("GET", "/api/v1/config", 200, landed)
            honk.on("GET", operation, 200, HonkFixtures.body("operations/reload-complete"))
            honk.calls.clear()
            if (changed) vm.change(draft.copy(match = draft.match.copy(enabled = false)))
            vm.apply()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.done)
            if (changed) {
                assertEquals(before.take(80) + "            # doona:paused ${line.trimStart()}" + before.drop(80), written())
            } else {
                assertTrue(honk.calls.none { it.method == "PUT" })
            }
        }
    }

    @Test
    fun retryKeepsTheEditedQueryAndAppliesItWithTheNewId() = runTest {
        honk.on("GET", "/api/v1/dns/rules", 200, rules(42))
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "instance:42:dns_request:1", io)
        val draft = checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject)
        vm.change(draft)
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("generation-42", "generation-43"))
        honk.on("GET", "/api/v1/dns/rules", 200, rules(43))
        vm.apply()
        advanceUntilIdle()
        val failure = checkNotNull(vm.uiState.value.writeFailure)
        assertEquals(ErrorCode.Busy, failure.first)
        failure.second()
        advanceUntilIdle()
        assertEquals(draft, vm.uiState.value.draft)
        assertEquals(2, vm.uiState.value.at?.index)
        assertTrue(honk.calls.none { it.method == "PUT" })
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it[79] = "            qname(geosite:cn) -> reject" }, written())
    }

    @Test
    fun reloadPrefersTheOldPlaceButDoesNotGuessBetweenDuplicatesElsewhere() = runTest {
        honk.on("GET", "/api/v1/dns/rules", 200, rules(42))
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "instance:42:dns_request:0", io)
        val duplicate = "            # doona:paused ${before[77].trim()}"
        val config = HonkFixtures.body("config/rv-sample").replace(before[78], duplicate)
        honk.on("GET", "/api/v1/config", 200, config.replace("generation-42", "generation-43"))
        honk.on("GET", "/api/v1/dns/rules", 200, rules(43))
        vm.retry()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.at?.index)
        assertEquals(true, vm.uiState.value.draft?.match?.enabled)

        val other = "            # doona:paused qname(suffix: other.example) -> reject"
        honk.on("GET", "/api/v1/config", 200, config.replace(before[76], other).replace("generation-42", "generation-44"))
        honk.on("GET", "/api/v1/dns/rules", 200, rules(44))
        vm.retry()
        advanceUntilIdle()
        assertEquals(ErrorCode.NotFound, vm.uiState.value.readFailure)
        assertEquals(null, vm.uiState.value.draft)
    }

    @Test
    fun reloadKeepsANewRuleDraft() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, null, io)
        val draft = RvDnsRuleDraft(RvDnsList.Query, RvRuleDraft(RvMatchKind.Suffix, "corp.example", ""), RvDnsAction.Reject)
        vm.change(draft)
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("generation-42", "generation-43"))
        vm.apply()
        advanceUntilIdle()
        honk.on("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace("generation-42", "generation-43"))
        checkNotNull(vm.uiState.value.writeFailure).second()
        advanceUntilIdle()
        assertEquals(draft, vm.uiState.value.draft)
        vm.apply()
        advanceUntilIdle()
        assertTrue(written().any { "corp.example" in it })
    }

    /** 重試 that fails for a passing reason keeps the draft being edited and its place; NotFound takes the rule away. */
    @Test
    fun aPassingReadFailureKeepsTheEditedDraftAndNotFoundLeavesTheFailurePage() = runTest {
        val path = "/api/v1/dns/rules"
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", io)
        val edited = checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject)
        vm.change(edited)
        val at = vm.uiState.value.at
        honk.on("GET", path, 503, HonkFixtures.body("errors/temporarily-unavailable"))
        vm.retry()
        advanceUntilIdle()
        assertEquals(DnsRuleEditUiState(edited, at, vm.uiState.value.upstreams, readFailure = dev.doona.android.engine.ErrorCode.Busy), vm.uiState.value)
        honk.on("GET", path, 404, """{"error":{"code":"resource_not_found","message":"m","details":null},"request_id":"r1"}""")
        vm.retry()
        advanceUntilIdle()
        assertEquals(DnsRuleEditUiState(upstreams = vm.uiState.value.upstreams, readFailure = dev.doona.android.engine.ErrorCode.NotFound), vm.uiState.value)
    }

    /** honk's ids belong to one reading of its config: after 上移 the page is on the rule at its new place, not on a stale id. */
    @Test
    fun `上移 leaves the page on the moved rule when honk names the statements anew`() = runTest {
        honk.on("GET", "/api/v1/dns/rules", 200, rules(42))
        val dns = Json.parseToJsonElement(rules(43)).jsonObject
        val rows = dns.getValue("request").jsonArray
        fun moved(from: Int, to: Int) = rows[from].toString().replace("dns_request:$from", "dns_request:$to")
            .replace("\"index\":$from", "\"index\":$to").replace("line\":${78 + 2 * from}", "line\":${78 + 2 * to}")
        val reordered = dns.toString().replace(rows.toString(), "[${moved(1, 0)},${moved(0, 1)},${rows[2]}]")
        val lines = before.take(76) + before.slice(78..79) + before.slice(76..77) + before.drop(80)
        val config = HonkFixtures.body("config/rv-sample").replace("generation-42", "generation-43")
            .replace(before.slice(76..79).joinToString("\\n"), lines.slice(76..79).joinToString("\\n"))
        val api = object : NativeApi by honk {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse {
                val response = honk.call(method, path, body, headers)
                if (path == "/api/v1/operations/op-config-01") {
                    honk.on("GET", "/api/v1/dns/rules", 200, reordered)
                    honk.on("GET", "/api/v1/config", 200, config)
                }
                return response
            }
        }
        val vm = DnsRuleEditViewModel(api, RvDnsList.Query, "instance:42:dns_request:1", io)
        val draft = checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject)
        vm.change(draft)
        vm.move(1)
        advanceUntilIdle()
        assertEquals(lines, written())
        val ui = vm.uiState.value
        assertEquals(null, ui.readFailure)
        assertEquals(1, checkNotNull(ui.at).index)
        assertEquals(draft, ui.draft)
    }

    /** 啟用 off and 套用: the rule is written as a paused comment; honk's next read lists it again, and it can be turned on. */
    @Test
    fun `套用 with 啟用 off pauses the rule, and a paused rule opens off and turns on again`() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", io)
        val draft = checkNotNull(vm.uiState.value.draft)
        vm.change(draft.copy(match = draft.match.copy(enabled = false)))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it[79] = "            # doona:paused qname(geosite:cn) -> alidns" }, written())

        honk.calls.clear()
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("fallback: cloudflare\\n", "# doona:paused qname(suffix: x.example) -> reject\\n            fallback: cloudflare\\n"))
        val paused = DnsRuleEditViewModel(honk, RvDnsList.Query, "paused:source-main:81", io)
        val open = checkNotNull(paused.uiState.value.draft)
        assertEquals(false, open.match.enabled)
        assertEquals(RvDnsAction.Reject, open.action)
        paused.change(open.copy(match = open.match.copy(enabled = true)))
        paused.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it.add(80, "            qname(suffix: x.example) -> reject") }, written())
    }

    @Test
    fun `a paused rule with a quoted server opens on that server and turns on`() = runTest {
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("fallback: cloudflare\\n", "# doona:paused qname(suffix: x.example) -> 'cloudflare'\\n            fallback: cloudflare\\n"))
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "paused:source-main:81", io)
        val open = checkNotNull(vm.uiState.value.draft)
        assertEquals("cloudflare", open.upstream)
        vm.change(open.copy(match = open.match.copy(enabled = true)))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it.add(80, "            qname(suffix: x.example) -> cloudflare") }, written())
    }

    @Test
    fun implicitDefaultCanBeSelectedWithoutDeclaringAnUpstream() = runTest {
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/editable"))
        honk.on("GET", "/api/v1/dns/rules", 200, """{"generation_id":"generation-42","request":[{"rule_id":"i:42:dns_request:fallback","index":0,"kind":"fallback","expression":"fallback: default","action":"upstream","upstream":"default","source":null}],"response":[{"rule_id":"i:42:dns_response:fallback","index":0,"kind":"fallback","expression":"fallback: accept","action":"accept","upstream":null,"source":null}]}""")
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, null, io)
        val name = vm.uiState.value.upstreams.single().name
        vm.change(RvDnsRuleDraft(RvDnsList.Query, RvRuleDraft(RvMatchKind.Suffix, "corp.example", ""), RvDnsAction.Upstream, name))
        vm.apply()
        advanceUntilIdle()
        assertEquals("routing {\n  fallback: direct\n}\ndns {\n    routing {\n        request {\n            qname(suffix: corp.example) -> default\n        }\n    }\n}\n", written().joinToString("\n"))
    }

    @Test
    fun `a written fallback is replaced in its place, with another server or with reject`() = runTest {
        val at = before.indexOfFirst { it.trim() == "fallback: cloudflare" }
        for ((action, upstream, line) in listOf(Triple(RvDnsAction.Upstream, "alidns", "fallback: alidns"), Triple(RvDnsAction.Reject, "cloudflare", "fallback: reject"))) {
            honk.calls.clear()
            val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, DNS_FALLBACK_ID, io)
            val draft = checkNotNull(vm.uiState.value.draft)
            assertEquals(RvDnsAction.Upstream to "cloudflare", draft.action to draft.upstream)
            assertEquals(null, vm.uiState.value.at)
            vm.change(draft.copy(action = action, upstream = upstream))
            vm.apply()
            advanceUntilIdle()
            assertEquals(before.toMutableList().also { it[at] = "            $line" }, written())
            assertTrue(vm.uiState.value.done)
        }
    }

    @Test
    fun `an unwritten fallback is added last in its block`() = runTest {
        // honk then names no line for it, and its anchor is the block's closing brace, one line up without the fallback.
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("            fallback: cloudflare\\n", ""))
        val rules = Json.parseToJsonElement(HonkFixtures.body("dns-rules/rv-sample").replace("\"start_line\": 82", "\"start_line\": 81").replace("\"end_line\": 82", "\"end_line\": 81")).jsonObject
        val request = rules.getValue("request").jsonArray
        val unwritten = JsonObject(request.last().jsonObject + ("source" to JsonNull))
        honk.on("GET", "/api/v1/dns/rules", 200, JsonObject(rules + ("request" to JsonArray(request.dropLast(1) + unwritten))).toString())
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, DNS_FALLBACK_ID, io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.AsIs))
        vm.apply()
        advanceUntilIdle()
        val at = before.indexOfFirst { it.trim() == "fallback: cloudflare" }
        assertEquals(before.toMutableList().also { it[at] = "            fallback: asis" }, written())
    }

    @Test
    fun `a response fallback is added in a block made for it`() = runTest {
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Response, DNS_FALLBACK_ID, io)
        val draft = checkNotNull(vm.uiState.value.draft)
        assertEquals(RvDnsAction.Accept, draft.action)
        vm.change(draft.copy(action = RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        val text = written()
        val at = text.indexOf("        response {")
        assertEquals(listOf("        response {", "            fallback: reject", "        }"), text.subList(at, at + 3))
        assertEquals(before, text.subList(0, at) + text.drop(at + 3))
    }

    @Test
    fun `a flat configuration gets no fallback either`() = runTest {
        val flat = PolicyHonkFixtures.flatDns()
        val vm = DnsRuleEditViewModel(flat, RvDnsList.Query, DNS_FALLBACK_ID, io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(action = RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        assertEquals(ErrorCode.FlatDns, vm.uiState.value.writeFailure?.first)
        assertEquals(0, flat.calls.count { it.method == "PUT" })
    }

    private fun written(): List<String> = Json.parseToJsonElement(checkNotNull(honk.calls.single { it.method == "PUT" }.body)).jsonObject
        .getValue("content").jsonPrimitive.content.lines()

    @Test
    fun theApplyButtonIsBusyWhileTheRuleIsWritten() = runTest {
        val queue = StandardTestDispatcher(testScheduler)
        val vm = DnsRuleEditViewModel(honk, RvDnsList.Query, "dns_request:1", queue)
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.writing)
        vm.apply()
        assertEquals(true, vm.uiState.value.writing)
        vm.apply()
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.writing)
        assertTrue(vm.uiState.value.done)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun `a flat configuration gets no request or response rule`() = runTest {
        val flat = PolicyHonkFixtures.flatDns()
        val vm = DnsRuleEditViewModel(flat, RvDnsList.Query, null, io)
        vm.change(RvDnsRuleDraft(RvDnsList.Query, RvRuleDraft(RvMatchKind.Suffix, "corp.example", ""), RvDnsAction.Reject))
        vm.apply()
        advanceUntilIdle()
        assertEquals(ErrorCode.FlatDns, vm.uiState.value.writeFailure?.first)
        assertEquals(0, flat.calls.count { it.method == "PUT" })
    }
}
