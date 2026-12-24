@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.doona.android.feature.policies

import dev.doona.android.R
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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

/**
 * Group moves use the declared spans supplied by [serveGroupConfig]. A block sharing a line or moving across files is
 * refused; comments immediately above a block move with it. A removal is honk's own delete.
 */
class GroupOrderViewModelTest {
    private val honk = PolicyHonkFixtures.rvSample().apply {
        serveGroupConfig(PolicyHonkFixtures.namedGroups())
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a group dropped below the one it passed is written after it, its lines whole`() = runTest {
        val vm = loaded()
        vm.moveGroup("g-HK", "g-JP")
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertEquals(listOf("Proxy", "Auto", "Streaming", "AI", "TW", "JP", "HK", "sg", "US", "kr"), order(replaced()!!))
        assertEquals("only the order changed", content().lines().sorted(), replaced()!!.lines().sorted())
    }

    @Test
    fun `a group dropped above the one it passed is written before it`() = runTest {
        val vm = loaded()
        vm.moveGroup("g-US", "g-HK")
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertEquals(listOf("Proxy", "Auto", "Streaming", "AI", "US", "HK", "TW", "JP", "sg", "kr"), order(replaced()!!))
    }

    @Test
    fun `a group is removed by honk, and no file is written`() = runTest {
        honk.on("DELETE", "/api/v1/groups/g-US", 200, """{"deleted":1}""")
        val vm = loaded()
        fun shown() = vm.uiState.value.profile!!.groups.map { (it.name as RvLabel.Text).text }
        assertTrue("US" in shown())
        val left = Json.parseToJsonElement(HonkFixtures.body("groups/rv-sample")).jsonArray.filterNot { it.jsonObject.getValue("id").jsonPrimitive.content == "g-US" }
        honk.on("GET", "/api/v1/groups", 200, JsonArray(left).toString())
        vm.removeGroup("g-US")
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertFalse("US" in shown())
        assertEquals(listOf("/api/v1/groups/g-US"), honk.calls.filter { it.method == "DELETE" }.map { it.path })
        assertNull("nothing was written", replaced())
    }

    @Test
    fun `a group only rules use is refused with their number`() = runTest {
        refuse("g-JP", """{"routing_fallback":false,"routing_rules":[3]}""")
        honk.on("DELETE", "/api/v1/groups/g-HK", 200, """{"deleted":1}""")
        val vm = loaded()
        vm.removeGroup("g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.RemoveGroup, ErrorCode.Internal, null, GroupUsers("JP", rules = 1)), vm.uiState.value.failure)
        vm.removeGroup("g-HK")
        advanceUntilIdle()
        assertNull("the next change clears it", vm.uiState.value.failure)
    }

    @Test
    fun `everything that uses a group is named as the pages name it`() = runTest {
        refuse("g-JP", """{"routing_fallback":true,"routing_rules":[1,3],"dns_upstreams":["alidns"],"groups":["g-Proxy"],"download_routes":["assets.route","geodata.download"],"providers":["s1"]}""")
        val vm = loaded()
        vm.removeGroup("g-JP")
        advanceUntilIdle()
        val users = GroupUsers("JP", rules = 2, fallback = true, groups = listOf("Proxy"), dnsServers = listOf("alidns"), subscriptions = listOf("Harbor Cloud"), downloads = true, geodata = true)
        assertEquals(PolicyFailure(PolicyAction.RemoveGroup, ErrorCode.Internal, null, users), vm.uiState.value.failure)
    }

    @Test
    fun `the Geo data page's download route is kept apart from the file's`() = runTest {
        refuse("g-JP", """{"routing_fallback":false,"download_routes":["geodata.download"]}""")
        val vm = loaded()
        vm.removeGroup("g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.RemoveGroup, ErrorCode.Internal, null, GroupUsers("JP", geodata = true)), vm.uiState.value.failure)
    }

    @Test
    fun `a group declared more than once is refused, not busy`() = runTest {
        refuse("g-JP", """{"reason":"declared_more_than_once","sources":["source-main"]}""")
        val vm = loaded()
        vm.removeGroup("g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.RemoveGroup, ErrorCode.Internal, R.string.rv_group_declared_twice), vm.uiState.value.failure)
    }

    @Test
    fun `a conflict that names nothing is busy`() = runTest {
        honk.on("DELETE", "/api/v1/groups/g-JP", 409, """{"error":{"code":"state_conflict","message":"m"},"request_id":"r1"}""")
        val vm = loaded()
        vm.removeGroup("g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.RemoveGroup, ErrorCode.Busy), vm.uiState.value.failure)
    }

    @Test
    fun `a group closing on the line another opens is not moved, nor moved past`() = runTest {
        serve(PolicyHonkFixtures.namedGroups({ it.replace("        policy: score\n    }\n    TW {", "        policy: score\n    } TW {") }))
        val vm = loaded()
        vm.moveGroup("g-HK", "g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.MoveGroup, ErrorCode.Internal, R.string.rv_group_shared_line), vm.uiState.value.failure)
        vm.moveGroup("g-US", "g-HK")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.MoveGroup, ErrorCode.Internal, R.string.rv_group_shared_line), vm.uiState.value.failure)
        assertNull("nothing was written", replaced())
    }

    @Test
    fun `a group is not moved past one in another file`() = runTest {
        val us = Regex("""    US \{.*?\n    }\n""", RegexOption.DOT_MATCHES_ALL)
        serve(PolicyHonkFixtures.namedGroups({ us.replace(it, "") }, include = "group {\n    US {\n        policy: score\n    }\n}\n"))
        val vm = loaded()
        vm.moveGroup("g-US", "g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.MoveGroup, ErrorCode.Internal, R.string.rv_group_other_file), vm.uiState.value.failure)
        assertNull("nothing was written", replaced())
    }

    @Test
    fun `a changed source hash refuses a move without writing`() = runTest {
        val vm = loaded()
        val config = PolicyHonkFixtures.namedGroups()
        val hash = NativeConfig(honk).config().main.sha256
        honk.on("GET", "/api/v1/config", 200, config.replace(hash, "0".repeat(64)))
        vm.moveGroup("g-HK", "g-JP")
        advanceUntilIdle()
        assertEquals(PolicyFailure(PolicyAction.MoveGroup, ErrorCode.Busy), vm.uiState.value.failure)
        assertNull(replaced())
    }

    @Test
    fun `the comment lines directly above a group move with it`() = runTest {
        serve(PolicyHonkFixtures.namedGroups({ it.replace("    # Streaming services.\n", "    # Streaming services.\n    # Video and music.\n") }))
        val vm = loaded()
        vm.moveGroup("g-Streaming", "g-HK")
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        val moved = listOf("# AI services.", "AI {", "# Regions, by node name.", "HK {", "# Streaming services.", "# Video and music.", "Streaming {", "TW {")
        assertEquals(moved, outline(replaced()!!).drop(4).take(8))
    }

    @Test
    fun `a CRLF file keeps its line endings when a group moves`() = runTest {
        val crlf = content().replace("\n", "\r\n")
        serve(PolicyHonkFixtures.namedGroups({ it.replace("\n", "\r\n") }))
        val vm = loaded()
        vm.moveGroup("g-HK", "g-JP")
        advanceUntilIdle()
        assertEquals("only the order changed", crlf.split('\n').sorted(), replaced()!!.split('\n').sorted())
        assertEquals("no bare LF", replaced()!!.count { it == '\n' }, replaced()!!.windowed(2).count { it == "\r\n" })
    }

    /** The view model after its first read, collected as the screen collects it. */
    private fun TestScope.loaded() = PoliciesViewModel(honk, clock = { NOW }, io = UnconfinedTestDispatcher(testScheduler)).also { vm ->
        vm.load()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()
        assertNull("the first read", vm.uiState.value.failure)
    }

    /** honk refuses to delete group [id] for what [details] name. */
    private fun refuse(id: String, details: String) =
        honk.on("DELETE", "/api/v1/groups/$id", 409, """{"error":{"code":"state_conflict","message":"m","details":$details},"request_id":"r1"}""")

    private fun serve(config: String) = honk.serveGroupConfig(config)

    /** The entry file's text as honk serves it. */
    private fun content(): String = Json.parseToJsonElement(PolicyHonkFixtures.namedGroups()).jsonObject.getValue("sources").jsonArray.first().jsonObject.getValue("content").jsonPrimitive.content

    /** The text of the entry file honk was last sent, or null when nothing was. */
    private fun replaced(): String? = honk.calls.lastOrNull { it.method == "PUT" }?.body?.let { Json.parseToJsonElement(it).jsonObject.getValue("content").jsonPrimitive.content }

    /** The groups [text] writes in its `group { }` block, in its order. */
    private fun order(text: String): List<String> =
        Regex("""^ {4}(\w+) \{""", RegexOption.MULTILINE).findAll(text.substringAfter("group {\n").substringBefore("\n}\n")).map { it.groupValues[1] }.toList()

    /** The comment lines and group headers of [text]'s `group { }` block, in its order. */
    private fun outline(text: String): List<String> =
        Regex("""^ {4}(#.*|\w+ \{)$""", RegexOption.MULTILINE).findAll(text.substringAfter("group {\n").substringBefore("\n}\n")).map { it.groupValues[1] }.toList()

    private companion object {
        const val NOW = 1_780_000_000_000L
    }
}

/** Serves the declared group spans for the variants of the RV test config. */
internal fun FakeHonk.serveGroupConfig(config: String) {
    on("GET", "/api/v1/config", 200, config)
    val files = Json.parseToJsonElement(config).jsonObject.getValue("sources").jsonArray
    for (summary in Json.parseToJsonElement(HonkFixtures.body("groups/rv-sample")).jsonArray) {
        val id = summary.jsonObject.getValue("id").jsonPrimitive.content
        val name = summary.jsonObject.getValue("name").jsonPrimitive.content
        for (file in files) {
            val source = file.jsonObject
            val text = source.getValue("content").jsonPrimitive.content
            val span = Regex("""\b${Regex.escape(name)}\h*\{[^}]*}""").find(text)?.range ?: continue
            val start = text.substring(0, span.first)
            val end = text.substring(0, span.last + 1)
            val at = """{"source_id":${source.getValue("id")},"content_sha256":${source.getValue("content_sha256")},"span":{
                "start_line":${start.count { it == '\n' } + 1},"start_column":${start.substringAfterLast('\n').encodeToByteArray().size + 1},
                "end_line":${end.count { it == '\n' } + 1},"end_column":${end.substringAfterLast('\n').encodeToByteArray().size + 1}}}"""
            val group = Json.parseToJsonElement(HonkFixtures.body("groups/rv-sample-$id")).jsonObject
            on("GET", "/api/v1/groups/$id", 200, JsonObject(group + ("source" to Json.parseToJsonElement(at))).toString())
            break
        }
    }
}
