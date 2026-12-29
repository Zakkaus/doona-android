package dev.doona.android.feature.policies

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvRuleMatch
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 新增服務規則 on honk serving the RV sample ([PolicyHonkFixtures.rvSample]). */
@OptIn(ExperimentalCoroutinesApi::class)
class ServiceRulesViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the new rules go to the main group, and a service with a GeoSite rule already has it`() {
        val vm = ServiceRulesViewModel(PolicyHonkFixtures.rvSample(), io = Dispatchers.Unconfined)
        val ui = vm.uiState.value
        assertEquals(RvLabel.Text("Proxy"), ui.main?.name)
        assertEquals(setOf("google"), ui.rules.keys)
        assertEquals("google", (ui.rules.getValue("google").match as RvRuleMatch.GeoSite).category)
    }

    @Test
    fun `ticks are the page's own, and a failed read says why`() {
        val honk = PolicyHonkFixtures.rvSample().apply { on("GET", "/api/v1/rules", 503, HonkFixtures.body("errors/snapshot-unavailable")) }
        val vm = ServiceRulesViewModel(honk, io = Dispatchers.Unconfined)
        vm.toggle("steam")
        vm.toggle("youtube")
        vm.toggle("steam")
        assertEquals(setOf("youtube"), vm.uiState.value.selected)
        assertEquals(ErrorCode.ReadFailed, vm.uiState.value.failure)
        honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample"))
        vm.load()
        assertEquals(null, vm.uiState.value.failure)
        assertEquals(setOf("google"), vm.uiState.value.rules.keys)
    }

    @Test
    fun `加入並套用 writes a GeoSite rule to the main group for each ticked service, Telegram's addresses too, before the first regional rule`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(io)
        val honk = PolicyHonkFixtures.handWritten().apply {
            on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample-hand").replace("geosite:youtube", "geosite:YouTube").replace("\"outbound\": \"proxy\"", "\"outbound\": \"Proxy\""))
            on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
            on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        }
        val before = content(HonkFixtures.body("config/rv-sample-hand"))
        val vm = ServiceRulesViewModel(honk, io = io)
        vm.toggle("steam")
        vm.toggle("youtube")
        vm.toggle("telegram")
        vm.apply()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.done)
        val written = content(checkNotNull(honk.calls.single { it.method == "PUT" }.body))
        // Above `# Mainland China.`, which describes the regional rule.
        assertEquals(before.take(63), written.take(63))
        assertEquals(
            listOf("    domain(geosite:steam) -> Proxy", "    domain(geosite:telegram) -> Proxy", "    dip(geoip:telegram) -> Proxy"),
            written.subList(63, 66),
        )
        assertEquals(before.drop(63), written.drop(66))
    }

    @Test
    fun `a service's rules go above the first regional rule, and a single game's above 全部遊戲's`() = runTest {
        val written = applied(
            routed("dip(geoip:private) -> direct", "# Games.", "domain(geosite:category-games) -> direct", "# Not mainland.", "l4proto(tcp) && !dip('geoip:!cn') -> direct", "domain(geosite:cn) -> direct", "fallback: direct"),
            "bilibili",
            "steam",
        )
        assertEquals(
            listOf(
                "routing {",
                "    dip(geoip:private) -> direct",
                "    domain(geosite:steam) -> proxy",
                "    # Games.",
                "    domain(geosite:category-games) -> direct",
                "    domain(geosite:bilibili) -> proxy",
                "    # Not mainland.",
                "    l4proto(tcp) && !dip('geoip:!cn') -> direct",
                "    domain(geosite:cn) -> direct",
                "    fallback: direct",
                "}",
            ),
            written,
        )
    }

    @Test
    fun `a paused rule above the regional rule's comment stays above the new rule, and the fallback's comment does not move`() = runTest {
        val paused = "# doona:paused domain(suffix: a.example) -> block"
        val regional = applied(routed(paused, "# Mainland.", "domain(geosite:cn) -> direct", "fallback: direct"), "bilibili")
        assertEquals(listOf("routing {", "    $paused", "    domain(geosite:bilibili) -> proxy", "    # Mainland.", "    domain(geosite:cn) -> direct", "    fallback: direct", "}"), regional)
        val fallback = applied(routed("# The rest.", "fallback: direct"), "bilibili")
        assertEquals(listOf("routing {", "    # The rest.", "    domain(geosite:bilibili) -> proxy", "    fallback: direct", "}"), fallback)
    }

    @Test
    fun `a single game goes above 全部遊戲's rule with no regional one, and 全部遊戲 is written after the single games`() = runTest {
        val above = applied(routed("domain(geosite:category-games) -> direct", "fallback: proxy"), "steam")
        assertEquals(listOf("routing {", "    domain(geosite:steam) -> proxy", "    domain(geosite:category-games) -> direct", "    fallback: proxy", "}"), above)
        val after = applied(routed("domain(suffix: a.example) -> direct", "fallback: proxy"), "category-games", "steam")
        assertEquals(
            listOf("routing {", "    domain(suffix: a.example) -> direct", "    domain(geosite:steam) -> proxy", "    domain(geosite:category-games) -> proxy", "    fallback: proxy", "}"),
            after,
        )
    }

    @Test
    fun `a quoted argument is a service's rule too, and Telegram's GeoIP rule is Telegram's`() {
        val honk = routed("domain('geosite:steam') -> proxy", "domain(suffix: a.example, 'geosite:xbox') -> direct", "dip(geoip:telegram) -> proxy", "fallback: proxy")
        assertEquals(setOf("steam", "xbox", "telegram"), ServiceRulesViewModel(honk, io = Dispatchers.Unconfined).uiState.value.rules.keys)
    }

    @Test
    fun `a fallback naming no group sends to proxy, and with no such group there is no target`() {
        val proxy = ServiceRulesViewModel(routed("fallback: direct"), io = Dispatchers.Unconfined).uiState.value
        assertEquals(RvLabel.Text("proxy"), proxy.main?.name)
        assertEquals(false, proxy.noTarget)
        val none = ServiceRulesViewModel(routed("fallback: direct", group = "other"), io = Dispatchers.Unconfined).uiState.value
        assertEquals(null, none.main)
        assertEquals(true, none.noTarget)
    }

    /** The configuration's lines once [codes] are ticked on [honk] and applied. */
    private fun TestScope.applied(honk: FakeHonk, vararg codes: String): List<String> {
        val io = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(io)
        val vm = ServiceRulesViewModel(honk, io = io)
        codes.forEach(vm::toggle)
        vm.apply()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.done)
        return content(checkNotNull(honk.calls.single { it.method == "PUT" }.body)).dropLastWhile(String::isEmpty)
    }

    /** honk running [routing], the lines of its `routing` block, with one group, [group]. */
    private fun routed(vararg routing: String, group: String = "proxy"): FakeHonk = PolicyHonkFixtures.handWritten().apply {
        val lines = listOf("routing {") + routing.map { "    $it" } + "}"
        fun at(line: Int) =
            """{"file":"config.dae","source_id":"source-main","line":$line,"column":5,"span":{"start_line":$line,"start_column":5,"end_line":$line,"end_column":${lines[line - 1].length + 1}},"content_sha256":"sha"}"""
        // Comment lines are no rule of honk's, though they take a line.
        val rules = routing.withIndex().filterNot { it.value.startsWith("#") }.mapIndexed { index, (row, text) ->
            val fallback = text.startsWith("fallback: ")
            val expression = if (fallback) text else text.substringBefore(" -> ")
            val outbound = if (fallback) text.substringAfter(' ') else text.substringAfter(" -> ")
            val kind = if (fallback) "fallback" else "rule"
            """{"rule_id":"traffic:$index","index":$index,"expression":"$expression","outbound":"$outbound","must":false,"source":${at(row + 2)},"kind":"$kind","upload_bytes":"0","download_bytes":"0"}"""
        }
        val content = JsonPrimitive(lines.joinToString("\n", postfix = "\n"))
        val source = """{"id":"source-main","path":"config.dae","kind":"main","content_sha256":"sha","content":$content,"writable":true,"loaded_at":"2026-08-15T09:30:00Z","line_count":${lines.size}}"""
        on("GET", "/api/v1/config", 200, """{"generation_id":"generation-42","sources":[$source]}""")
        val fallback = """{"outbound":"${routing.last().substringAfter(' ')}","source":${at(routing.size + 1)}}"""
        on("GET", "/api/v1/rules", 200, """{"generation_id":"generation-42","rules":[${rules.joinToString(",")}],"fallback":$fallback}""")
        on("GET", "/api/v1/groups", 200, "[${named(Json.parseToJsonElement(HonkFixtures.body("groups/rv-sample")).jsonArray.first().jsonObject, group)}]")
        on("GET", "/api/v1/groups/g-Proxy", 200, named(Json.parseToJsonElement(HonkFixtures.body("groups/rv-sample-g-Proxy")).jsonObject, group))
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    private fun named(group: JsonObject, name: String): String = JsonObject(group + ("name" to JsonPrimitive(name))).toString()

    private fun content(json: String): List<String> {
        val root = Json.parseToJsonElement(json).jsonObject
        val source = root["sources"]?.jsonArray?.get(0)?.jsonObject ?: root
        return source.getValue("content").jsonPrimitive.content.lines()
    }
}
