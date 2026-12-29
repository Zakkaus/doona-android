@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.doona.android.feature.policies

import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.Mode
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.HonkRuntimeMode
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeResponse
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest

/** 策略 on honk serving the RV sample ([PolicyHonkFixtures.rvSample]), its mode included. */
class PoliciesViewModelTest {
    private val honk = PolicyHonkFixtures.rvSample().apply {
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        on("PUT", "/api/v1/groups/g-Proxy/selection", 200, HonkFixtures.SELECTED)
        on("POST", "/api/v1/probes", 202, HonkFixtures.body("probes/queued"))
        on("GET", "/api/v1/operations/op-01HZX4K8W9", 200, HonkFixtures.body("operations/probe-complete"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** `WhileSubscribed` only follows honk's mode while someone collects, as the screen does. */
    private fun TestScope.collected(onMode: (HonkRuntimeMode) -> Unit = {}) =
        PoliciesViewModel(honk, clock = { NOW }, io = UnconfinedTestDispatcher(testScheduler), onMode = onMode).also { vm ->
            vm.load()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            advanceUntilIdle()
        }

    private fun writes() = honk.calls.filter { it.method != "GET" }.map { "${it.method} ${it.path}" }

    private fun replaced(): String = Json.parseToJsonElement(honk.calls.last { it.method == "PUT" }.body!!).jsonObject.getValue("content").jsonPrimitive.content

    @Test
    fun refusedModeRollsBackAfterShowingThePendingChoice() = runTest {
        val vm = PoliciesViewModel(honk, io = StandardTestDispatcher(testScheduler))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.load()
        advanceUntilIdle()
        honk.on("PUT", HonkFixtures.MODE_PATH, 409, HonkFixtures.body("errors/stale-revision"))
        vm.onChange(vm.uiState.value.state.copy(mode = RvRouteMode.Direct))
        assertEquals(RvRouteMode.Direct, vm.uiState.value.state.mode)
        assertFalse(vm.uiState.value.state.modeWritable)
        advanceUntilIdle()
        assertEquals(RvRouteMode.Rule, vm.uiState.value.state.mode)
        assertEquals(PolicyAction.Mode, vm.uiState.value.failure?.action)
    }

    @Test
    fun `the profile is honk's groups, subscriptions, template and switches`() = runTest {
        val state = collected().uiState.value

        assertFalse(state.loading)
        assertNull(state.failure)
        assertEquals("g-Proxy", state.profile!!.main!!.id)
        assertEquals(7, state.profile.groups.size)
        assertEquals(listOf("Harbor Cloud", "Lantern Net"), state.profile.subscriptions.map { it.name })
        assertEquals("cn-direct", (state.profile.source as RvRuleSource.Template).template.id)
        assertEquals(RV_POLICY_CARD_RULES, state.profile.rules.size)
        assertTrue(state.state.blockAds)
        assertFalse(state.state.blockQuic)
    }

    @Test
    fun `the mode goes to honk, a Global pick pins it without selecting in a group, and shows what honk answers`() = runTest {
        val kept = mutableListOf<Mode?>()
        val vm = collected { kept += it.engineMode }
        val state = vm.uiState.value.state
        assertEquals(RvRouteMode.Rule, state.mode)
        assertTrue(state.modeWritable)

        vm.onChange(state.copy(mode = RvRouteMode.Rule))
        assertEquals(emptyList<String>(), writes())

        honk.on("PUT", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global"))
        vm.onChange(state.copy(mode = RvRouteMode.Global))
        vm.onChange(vm.uiState.value.state.copy(globalTarget = "g-JP"))
        val bodies = honk.calls.filter { it.method == "PUT" }.map { Json.parseToJsonElement(it.body!!) }
        assertEquals(listOf(Json.parseToJsonElement("""{"mode":"global","target":null}"""), Json.parseToJsonElement("""{"mode":"global","target":{"kind":"group","id":"g-JP"}}""")), bodies)
        assertEquals(listOf("PUT ${HonkFixtures.MODE_PATH}", "PUT ${HonkFixtures.MODE_PATH}"), writes())
        // honk's answer is shown, not the pick sent.
        assertEquals(RvRouteMode.Global, vm.uiState.value.state.mode)
        assertEquals("g-Proxy", vm.uiState.value.state.globalTarget)
        assertEquals(listOf(Mode.Global, Mode.Global), kept)
    }

    @Test
    fun `the mode is honk's, and none with no switch while honk publishes none`() = runTest {
        honk.on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global"))
        assertEquals(RvRouteMode.Global, collected().uiState.value.state.mode)

        honk.on("GET", HonkFixtures.MODE_PATH, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        val vm = collected()
        val state = vm.uiState.value.state
        assertNull(state.mode)
        assertFalse(state.modeWritable)
        vm.onChange(state.copy(mode = RvRouteMode.Global))
        vm.blockQuic(true)
        advanceUntilIdle()
        // The other change still goes to honk; the mode does not.
        assertEquals(listOf("PUT /api/v1/config/sources/source-main"), writes())
    }

    @Test
    fun `a mode honk does not take sends nothing`() = runTest {
        honk.on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rule").replace("\"writable\": true", "\"writable\": false"))
        val vm = collected()
        assertFalse(vm.uiState.value.state.modeWritable)
        vm.onChange(vm.uiState.value.state.copy(mode = RvRouteMode.Direct))
        assertEquals(emptyList<String>(), writes())
    }

    @Test
    fun `blocking QUIC puts its rule first in the routing file honk read, then reads again`() = runTest {
        val vm = collected()
        val reads = honk.calls.count { it.path == "/api/v1/config" }

        vm.blockQuic(true)
        advanceUntilIdle()

        assertEquals(listOf("PUT /api/v1/config/sources/source-main"), writes())
        val put = honk.calls.last { it.method == "PUT" }
        assertTrue(put.headers.getValue("If-Match").startsWith("\""))
        val routing = replaced().lines().dropWhile { it.trim() != "routing {" }
        assertEquals("l4proto(udp) && dport(443) -> block", routing[1].trim())
        assertEquals("one read for the write, one after it", reads + 2, honk.calls.count { it.path == "/api/v1/config" })
        assertNull(vm.uiState.value.failure)
    }

    @Test
    fun `turning QUIC off removes its inline rule without touching other rules`() = runTest {
        val quic = "l4proto(udp) && dport(443) -> block"
        val profile = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample")).jsonObject
        val main = profile.getValue("sources").jsonArray.single().jsonObject
        val text = main.getValue("content").jsonPrimitive.content.replaceFirst("routing {\n", "routing { $quic\n")
        val sha = main.getValue("content_sha256").jsonPrimitive.content
        val source = JsonObject(main + ("content" to JsonPrimitive(text)))
        honk.on("GET", "/api/v1/config", 200, JsonObject(profile + ("sources" to JsonArray(listOf(source)))).toString())
        val line = text.lineSequence().indexOfFirst { it.startsWith("routing { $quic") } + 1
        val rules = Json.parseToJsonElement(HonkFixtures.body("rules/rv-sample")).jsonObject
        val rule = Json.parseToJsonElement(
            """
            {"rule_id":"quic","index":0,"expression":"${quic.substringBefore(" -> ")}","outbound":"block",
             "must":false,"kind":"rule","upload_bytes":"0","download_bytes":"0",
             "source":{"file":"config.dae","source_id":"source-main","line":$line,"column":11,"content_sha256":"$sha",
                       "span":{"start_line":$line,"start_column":11,"end_line":$line,"end_column":${11 + quic.length}}}}
            """.trimIndent(),
        )
        honk.on("GET", "/api/v1/rules", 200, JsonObject(rules + ("rules" to JsonArray(listOf(rule) + rules.getValue("rules").jsonArray))).toString())

        val vm = collected()
        vm.blockQuic(false)
        advanceUntilIdle()

        assertEquals(text.replace(quic, ""), replaced())
    }

    @Test
    fun adsKeepAConcurrentSourceEdit() = runTest {
        val text = afterConcurrentWrite { it.blockAds(false) }
        assertFalse(text.contains("qname(geosite:category-ads-all) -> reject"))
    }

    @Test
    fun quicKeepsAConcurrentSourceEdit() = runTest {
        val text = afterConcurrentWrite { it.blockQuic(true) }
        val routing = text.lines().dropWhile { it.trim() != "routing {" }
        assertEquals("l4proto(udp) && dport(443) -> block", routing[1].trim())
    }

    @Test
    fun aSwitchWritesNothingWhenTheConfigurationCannotBeRead() = runTest {
        val vm = collected()
        honk.on("GET", "/api/v1/config", 503, HonkFixtures.body("errors/snapshot-unavailable"))

        vm.blockAds(false)
        advanceUntilIdle()

        assertEquals(emptyList<String>(), writes())
        assertNotNull(vm.uiState.value.failure)
    }

    /** What [switch] writes once another editor changed the file after the page read it. */
    private fun TestScope.afterConcurrentWrite(switch: (PoliciesViewModel) -> Unit): String {
        val profile = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample")).jsonObject
        val main = profile.getValue("sources").jsonArray.single().jsonObject
        val oldSha = main.getValue("content_sha256").jsonPrimitive.content
        val concurrentEdit = "# Updated by another editor\n"
        val text = main.getValue("content").jsonPrimitive.content + concurrentEdit
        val bytes = text.encodeToByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        val source = JsonObject(main + mapOf("content" to JsonPrimitive(text), "content_sha256" to JsonPrimitive(sha), "bytes" to JsonPrimitive(bytes.size)))
        val revised = JsonObject(profile + mapOf("sources" to JsonArray(listOf(source)), "revision" to JsonPrimitive("18")))
        val vm = collected()
        honk.on("GET", "/api/v1/config", 200, revised.toString())
        honk.on("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace(oldSha, sha))
        honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample").replace(oldSha, sha))

        switch(vm)
        advanceUntilIdle()
        assertEquals("\"$sha\"", honk.calls.single { it.method == "PUT" }.headers["If-Match"])
        assertNull(vm.uiState.value.failure)
        return replaced().also { assertTrue(it.endsWith(concurrentEdit)) }
    }

    @Test
    fun bothSwitchesLandWhenTheSecondIsTurnedBeforeTheFirstWriteEnds() = runTest {
        val vm = PoliciesViewModel(hashChecked(), clock = { NOW }, io = StandardTestDispatcher(testScheduler))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.load()
        advanceUntilIdle()

        vm.blockAds(false)
        vm.blockQuic(true)
        advanceUntilIdle()

        assertNull(vm.uiState.value.failure)
        assertEquals(2, writes().size)
        assertFalse(replaced().contains("qname(geosite:category-ads-all) -> reject"))
        val routing = replaced().lines().dropWhile { it.trim() != "routing {" }
        assertEquals("l4proto(udp) && dport(443) -> block", routing[1].trim())
    }

    /** [honk] taking a write only on its file's current hash, and giving the file as last written. */
    private fun hashChecked(): NativeApi = object : NativeApi by honk {
        private val profile = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample")).jsonObject
        private val main = profile.getValue("sources").jsonArray.single().jsonObject
        private val first = main.getValue("content_sha256").jsonPrimitive.content
        private var sha = first

        override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse {
            if (method == "PUT" && path == "/api/v1/config/sources/source-main") {
                if (headers["If-Match"] == "\"$sha\"") {
                    val text = Json.parseToJsonElement(body!!).jsonObject.getValue("content")
                    sha = MessageDigest.getInstance("SHA-256").digest(text.jsonPrimitive.content.encodeToByteArray()).toHexString()
                    val source = JsonObject(main + mapOf("content" to text, "content_sha256" to JsonPrimitive(sha)))
                    honk.on("GET", "/api/v1/config", 200, JsonObject(profile + ("sources" to JsonArray(listOf(source)))).toString())
                    honk.on("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace(first, sha))
                    honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample").replace(first, sha))
                } else {
                    honk.on(method, path, 412, HonkFixtures.body("errors/stale-revision"))
                }
            }
            return honk.call(method, path, body, headers)
        }
    }

    @Test
    fun `the order stays on the page`() = runTest {
        val vm = collected()

        vm.onChange(vm.uiState.value.state.copy(nodeSort = RvNodeSort.Name))

        assertEquals(emptyList<String>(), writes())
        assertEquals(RvNodeSort.Name, vm.uiState.value.state.nodeSort)
    }

    @Test
    fun `choosing the main node selects it in the main group on both networks`() = runTest {
        val vm = collected()
        val main = vm.uiState.value.profile!!.main!!
        val other = main.members.first { it.id != main.selectedId }.id

        vm.onChange(vm.uiState.value.state.choose(main.id, main.selectedId))
        assertEquals(emptyList<String>(), writes())

        vm.onChange(vm.uiState.value.state.choose(main.id, other))
        advanceUntilIdle()

        assertEquals(listOf("PUT /api/v1/groups/g-Proxy/selection"), writes())
        val body = Json.parseToJsonElement(honk.calls.last { it.method == "PUT" }.body!!).jsonObject
        assertEquals(other, body.getValue("member_id").jsonPrimitive.content)
        assertEquals("both", body.getValue("network").jsonPrimitive.content)
    }

    @Test
    fun `testing probes the group that holds every node and reads again`() = runTest {
        val vm = collected()

        vm.testAll()
        advanceUntilIdle()

        assertEquals(1, writes().count { it == "POST /api/v1/probes" })
        val first = Json.parseToJsonElement(honk.calls.first { it.method == "POST" }.body!!).jsonObject
        assertEquals("g-Proxy", first.getValue("target").jsonObject.getValue("group_id").jsonPrimitive.content)
        assertNull(vm.uiState.value.failure)
    }

    @Test
    fun `updating refreshes every subscription in order and shows the first failure`() = runTest {
        val vm = collected()
        honk.on("POST", "/api/v1/providers/s1/refresh", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        honk.on("POST", "/api/v1/providers/s2/refresh", 503, HonkFixtures.body("errors/snapshot-unavailable"))

        vm.updateSubscriptions()
        advanceUntilIdle()

        assertEquals(listOf("POST /api/v1/providers/s1/refresh", "POST /api/v1/providers/s2/refresh"), writes())
        assertEquals(PolicyFailure(PolicyAction.Update, ErrorCode.Busy), vm.uiState.value.failure)
    }

    @Test
    fun `a test and an update show as running until honk has answered them`() = runTest {
        val vm = PoliciesViewModel(honk, clock = { NOW }, io = StandardTestDispatcher(testScheduler))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.load()
        advanceUntilIdle()

        vm.testAll()
        vm.testAll()
        vm.updateSubscriptions()
        assertEquals(setOf(PolicyAction.TestAll, PolicyAction.Update), vm.uiState.value.running)

        advanceUntilIdle()
        assertEquals(emptySet<PolicyAction>(), vm.uiState.value.running)
        assertEquals("the second tap tests nothing", 1, writes().count { it == "POST /api/v1/probes" })
    }

    @Test
    fun `a failed first read shows its failure, and 重試 reads again`() = runTest {
        honk.on("GET", "/api/v1/rules", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        val vm = collected()

        assertFalse(vm.uiState.value.loading)
        assertNull(vm.uiState.value.profile)
        assertEquals(PolicyFailure(PolicyAction.Read, ErrorCode.ReadFailed), vm.uiState.value.failure)

        honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample"))
        vm.retry()
        advanceUntilIdle()

        assertNull(vm.uiState.value.failure)
        assertEquals("g-Proxy", vm.uiState.value.profile!!.main!!.id)
    }

    @Test
    fun `manual groups and rules are not hidden without a subscription`() = runTest {
        honk.on("GET", "/api/v1/providers", 200, """{"providers": [], "next_cursor": null}""")

        assertFalse(collected().uiState.value.empty)
    }

    @Test
    fun `a blank configuration, honk's direct and block alone, offers a subscription`() = runTest {
        val sample = Json.parseToJsonElement(HonkFixtures.body("nodes/list")).jsonObject.getValue("nodes").jsonArray.first().jsonObject
        val builtin = listOf("direct", "block").map {
            JsonObject(sample + mapOf("id" to JsonPrimitive(it), "name" to JsonPrimitive(it), "protocol" to JsonPrimitive(it), "subscription_tag" to JsonNull, "provider_id" to JsonNull, "group_ids" to JsonArray(emptyList())))
        }
        honk.on("GET", "/api/v1/providers", 200, """{"providers": [], "next_cursor": null}""")
        honk.on("GET", "/api/v1/groups", 200, "[]")
        honk.on("GET", "/api/v1/nodes", 200, """{"nodes": ${JsonArray(builtin)}, "next_cursor": null}""")
        honk.on("GET", "/api/v1/rules", 200, """{"generation_id": "generation-1", "rules": [], "fallback": {"outbound": "direct", "source": null}}""")

        assertTrue(collected().uiState.value.empty)
    }

    private companion object {
        const val NOW = 1_780_000_000_000L
    }
}
