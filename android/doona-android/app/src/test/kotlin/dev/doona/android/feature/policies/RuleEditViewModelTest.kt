package dev.doona.android.feature.policies

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RV_BLOCK
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.model.RvMatchKind
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeResponse
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.coroutines.CoroutineContext

/**
 * A rule's page on the hand-written sample (config/rv-sample-hand, its rules rules/rv-sample-hand): it reads the rule
 * into the form, and 套用, 刪除規則 and 上移 write the rule's line of config.dae.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RuleEditViewModelTest {
    private val io = UnconfinedTestDispatcher()
    private val honk: FakeHonk = PolicyHonkFixtures.handWritten().apply {
        on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample-hand"))
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }
    private val before = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample-hand")).jsonObject.getValue("sources").jsonArray[0]
        .jsonObject.getValue("content").jsonPrimitive.content.lines()

    @Before
    fun setUp() = Dispatchers.setMain(io)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `retrying delete cannot apply the form`() = runTest {
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        honk.on("PUT", "/api/v1/config/sources/source-main", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.delete()
        assertNotNull(vm.uiState.value.writeFailure)
        honk.calls.clear()
        honk.on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        vm.retryWrite()
        assertEquals(before.filterIndexed { i, _ -> i != 66 }, written())
    }

    @Test
    fun `retry after deleting the first of two identical rules leaves the second in place`() = runTest {
        val config = HonkFixtures.body("config/rv-sample-hand")
        val row = before[66] + "\\n"
        honk.on("GET", "/api/v1/config", 200, config.replace(row, row + row))
        honk.on("GET", "/api/v1/operations/op-config-01", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        vm.delete()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.writeFailure)
        assertEquals(before, written())
        honk.on("GET", "/api/v1/config", 200, config)
        vm.retryWrite()
        assertTrue(vm.uiState.value.done)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun changingTheDraftClearsTheFailedWriteAndItsRetry() = runTest {
        val path = "/api/v1/config/sources/source-main"
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        honk.on("PUT", path, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.apply()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.writeFailure)

        vm.change(checkNotNull(vm.uiState.value.draft).copy(value = "edited.example"))
        assertNull(vm.uiState.value.writeFailure)
        honk.calls.clear()
        honk.on("PUT", path, 202, HonkFixtures.body("config-replace/queued"))
        vm.retryWrite()
        advanceUntilIdle()
        assertTrue(honk.calls.none { it.method == "PUT" })
        vm.apply()
        advanceUntilIdle()
        assertEquals("    domain(suffix: edited.example) -> direct", written()[66])
    }

    @Test
    fun aDraftChangedWhileAnApplyRunsIsRefused() = runTest {
        val path = "/api/v1/config/sources/source-main"
        lateinit var vm: RuleEditViewModel
        var edit = false
        val api = object : NativeApi {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse {
                if (method == "PUT" && edit) {
                    edit = false
                    vm.change(checkNotNull(vm.uiState.value.draft).copy(value = "later.example"))
                }
                return honk.call(method, path, body, headers)
            }
        }
        honk.on("PUT", path, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm = RuleEditViewModel(api, "traffic:4", io = io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(value = "first.example"))
        edit = true
        vm.apply()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.writeFailure)

        honk.calls.clear()
        honk.on("PUT", path, 202, HonkFixtures.body("config-replace/queued"))
        vm.retryWrite()
        advanceUntilIdle()
        assertEquals("    domain(suffix: first.example) -> direct", written()[66])
    }

    @Test
    fun aDraftEditedAfterAnUnconfirmedSaveThatLandedIsKeptAndApplied() = runTest {
        // corp.example is the rule as first read: a draft changed back to it is an edit too.
        for (later in listOf("later.example", "corp.example")) {
            honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand"))
            honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample-hand"))
            val operation = "/api/v1/operations/op-config-01"
            honk.on("GET", operation, 503, HonkFixtures.body("errors/snapshot-unavailable"))
            val vm = RuleEditViewModel(honk, "traffic:4", io = io)
            vm.change(checkNotNull(vm.uiState.value.draft).copy(value = "land.example"))
            vm.apply()
            advanceUntilIdle()
            assertEquals(ErrorCode.Unconfirmed, vm.uiState.value.writeFailure)
            vm.change(checkNotNull(vm.uiState.value.draft).copy(value = later))

            honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace("generation-42", "generation-43").replace("corp.example", "land.example"))
            honk.on("GET", "/api/v1/rules", 200, rules(43).replace("corp.example", "land.example"))
            honk.on("GET", operation, 200, HonkFixtures.body("operations/reload-complete"))
            honk.calls.clear()
            vm.apply()
            advanceUntilIdle()
            assertEquals(ErrorCode.Busy, vm.uiState.value.writeFailure)
            vm.retryWrite()
            advanceUntilIdle()
            assertNull(vm.uiState.value.readFailure)
            assertEquals(later, vm.uiState.value.draft?.value)
            vm.apply()
            advanceUntilIdle()
            assertEquals("    domain(suffix: $later) -> direct", written()[66])
        }
    }

    private fun rules(generation: Int) = HonkFixtures.body("rules/rv-sample-hand")
        .replace("generation-42", "generation-$generation").replace("traffic:", "instance:$generation:rule:")

    @Test
    fun nodePlacementRunsOnTheReadDispatcher() {
        var reading = false
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                reading = true
                block.run()
                reading = false
            }
        }
        val placements = mutableSetOf<Boolean>()
        val places = NodePlaces {
            placements += reading
            CoreNodePlaces.of(it)
        }
        honk.on("GET", "/api/v1/rules", 200, rules(42))
        RuleEditViewModel(honk, null, places, dispatcher)
        assertEquals(setOf(true), placements)
    }

    @Test
    fun staleGenerationCannotInsertAtTheOldFallback() {
        honk.on("GET", "/api/v1/rules", 200, rules(42))
        val vm = RuleEditViewModel(honk, null, io = io, destination = "example.org")
        val draft = checkNotNull(vm.uiState.value.draft).copy(value = "edited.example")
        vm.change(draft)
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace("generation-42", "generation-43"))
        vm.apply()
        assertEquals(ErrorCode.Busy, vm.uiState.value.writeFailure)
        assertTrue(honk.calls.none { it.method == "PUT" })
        honk.on("GET", "/api/v1/rules", 200, rules(43))
        vm.retryWrite()
        assertNull(vm.uiState.value.writeFailure)
        assertEquals(draft, vm.uiState.value.draft)
        assertTrue(honk.calls.none { it.method == "PUT" })
    }

    @Test
    fun connectionDestinationPrefillsTheNewRule() {
        for ((destination, kind) in listOf("example.org" to RvMatchKind.Full, "192.0.2.1/32" to RvMatchKind.Cidr, "2001:db8::1/128" to RvMatchKind.Cidr)) {
            val draft = RuleEditViewModel(honk, null, io = io, destination = destination).uiState.value.draft
            assertEquals(kind, draft?.kind)
            assertEquals(destination, draft?.value)
            assertNull(checkNotNull(draft).problem)
            assertEquals(kind to destination, formMatch(matchText(kind, destination)))
        }
    }

    @Test
    fun `a rule the form holds opens as its match, target and place, and 套用 rewrites its line`() = runTest {
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        val ui = vm.uiState.value
        assertEquals(RvRuleDraft(RvMatchKind.Suffix, "corp.example", RV_DIRECT), ui.draft)
        assertEquals(RvNativeRuleAt(5, 5), ui.at)
        vm.change(checkNotNull(ui.draft).copy(kind = RvMatchKind.Full, value = "vpn.corp.example", targetId = "g-Streaming", must = true))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it[66] = "    domain(full: vpn.corp.example) -> Streaming(must)" }, written())
        assertTrue(vm.uiState.value.done)
    }

    @Test
    fun editingTheMatchKeepsTheStatementsMarkWithOrWithoutMust() = runTest {
        for (must in listOf(false, true)) {
            val target = if (must) "direct(must, mark: 0x10)" else "direct(mark: 0x10)"
            val line = "    domain(suffix: corp.example) -> $target"
            val rules = Json.parseToJsonElement(rules(42)).jsonObject
            val row = rules.getValue("rules").jsonArray[4].toString()
            val marked = row.replace("\"end_column\":43", "\"end_column\":${line.length + 1}").replace("\"must\":false", "\"must\":$must")
            honk.on("GET", "/api/v1/rules", 200, rules.toString().replace(row, marked))
            honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace(before[66], line))
            honk.calls.clear()
            val vm = RuleEditViewModel(honk, "instance:42:rule:4", io = io)
            val draft = checkNotNull(vm.uiState.value.draft)
            assertEquals(must, draft.must)
            vm.change(draft.copy(value = "edited.example"))
            vm.apply()
            advanceUntilIdle()
            assertEquals(before.toMutableList().also { it[66] = "    domain(suffix: edited.example) -> $target" }, written())
        }
    }

    @Test
    fun togglingMustKeepsTheDirectMark() = runTest {
        val targets = listOf("direct(mark: 0x10)", "direct(must, mark: 0x10)")
        for ((i, target) in targets.withIndex()) {
            val line = "    domain(suffix: corp.example) -> $target"
            val rules = Json.parseToJsonElement(rules(42)).jsonObject
            val row = rules.getValue("rules").jsonArray[4].toString()
            val marked = row.replace("\"end_column\":43", "\"end_column\":${line.length + 1}").replace("\"must\":false", "\"must\":${i == 1}")
            honk.on("GET", "/api/v1/rules", 200, rules.toString().replace(row, marked))
            honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace(before[66], line))
            honk.calls.clear()
            val vm = RuleEditViewModel(honk, "instance:42:rule:4", io = io)
            val draft = checkNotNull(vm.uiState.value.draft)
            vm.change(draft.copy(must = !draft.must))
            vm.apply()
            advanceUntilIdle()
            assertEquals(before.toMutableList().also { it[66] = "    domain(suffix: corp.example) -> ${targets[1 - i]}" }, written())
        }
    }

    @Test
    fun `a match the form cannot hold shows its line and keeps its condition`() = runTest {
        val vm = RuleEditViewModel(honk, "traffic:1", io = io)
        val at = checkNotNull(vm.uiState.value.at)
        assertEquals(2, at.index)
        assertEquals(63 to "domain(geosite:openai, geosite:anthropic) -> ai", checkNotNull(at.statement).hunks.single().single().let { it.line to it.text })
        vm.change(checkNotNull(vm.uiState.value.draft).copy(targetId = RV_DIRECT))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.toMutableList().also { it[62] = "    domain(geosite:openai, geosite:anthropic) -> direct" }, written())
    }

    @Test
    fun `a new rule goes before the fallback, and one turned off stays as a comment`() = runTest {
        val vm = RuleEditViewModel(honk, null, io = io)
        assertNull(vm.uiState.value.at)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(value = "example.org", enabled = false))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.take(67) + "    # doona:paused domain(suffix: example.org) -> direct" + before.drop(67), written())
    }

    @Test
    fun applyingAgainRecognisesOrEditsTheUnconfirmedInsert() = runTest {
        val config = HonkFixtures.body("config/rv-sample-hand")
        val operation = "/api/v1/operations/op-config-01"
        val line = "    domain(suffix: new.example) -> direct"
        for (changed in listOf(false, true)) {
            honk.on("GET", "/api/v1/config", 200, config)
            honk.on("GET", operation, 503, HonkFixtures.body("errors/snapshot-unavailable"))
            honk.calls.clear()
            val vm = RuleEditViewModel(honk, null, io = io)
            val draft = checkNotNull(vm.uiState.value.draft).copy(value = "new.example")
            vm.change(draft)
            vm.apply()
            advanceUntilIdle()
            assertEquals(ErrorCode.Unconfirmed, vm.uiState.value.writeFailure)
            assertEquals(before.take(67) + line + before.drop(67), written())

            val landed = config.replace("generation-42", "generation-43").replace(before[67], "$line\\n${before[67]}")
            honk.on("GET", "/api/v1/config", 200, landed)
            honk.on("GET", operation, 200, HonkFixtures.body("operations/reload-complete"))
            honk.calls.clear()
            if (changed) vm.change(draft.copy(value = "edited.example"))
            vm.apply()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.done)
            if (changed) {
                assertEquals(before.take(67) + line.replace("new.example", "edited.example") + before.drop(67), written())
            } else {
                assertTrue(honk.calls.none { it.method == "PUT" })
            }
        }
    }

    @Test
    fun `刪除規則 deletes the line, 上移 swaps it with the rule above`() = runTest {
        RuleEditViewModel(honk, "traffic:4", io = io).delete()
        advanceUntilIdle()
        assertEquals(before.filterIndexed { i, _ -> i != 66 }, written())

        honk.calls.clear()
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        vm.move(4)
        advanceUntilIdle()
        assertEquals(
            before.toMutableList().also {
                it[65] = before[66]
                it[66] = before[65]
            },
            written(),
        )
    }

    @Test
    fun `上移 moves each line's comment with its rule, and 套用 keeps the line's comment`() = runTest {
        val dip = "    dip(geoip:cn) -> direct  # mainland"
        val corp = "    domain(suffix: corp.example) -> direct  # work VPN"
        val config = HonkFixtures.body("config/rv-sample-hand")
            .replace("dip(geoip:cn) -> direct\\n", "dip(geoip:cn) -> direct  # mainland\\n")
            .replace("corp.example) -> direct\\n", "corp.example) -> direct  # work VPN\\n")
        honk.on("GET", "/api/v1/config", 200, config)
        val commented = before.toMutableList().also {
            it[65] = dip
            it[66] = corp
        }
        RuleEditViewModel(honk, "traffic:4", io = io).move(4)
        advanceUntilIdle()
        assertEquals(
            commented.toMutableList().also {
                it[65] = corp
                it[66] = dip
            },
            written(),
        )

        honk.calls.clear()
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(value = "vpn.corp.example"))
        vm.apply()
        advanceUntilIdle()
        assertEquals(commented.toMutableList().also { it[66] = "    domain(suffix: vpn.corp.example) -> direct  # work VPN" }, written())
    }

    @Test
    fun movingInlineStatementsSwapsOnlyTheirSpans() {
        val first = "domain(a) -> direct"
        val second = "domain(b) -> block"
        for (separator in listOf("\n    ", " ")) {
            val content = "routing { $first$separator$second\n}\n"
            val source = HonkSource("main", "config.dae", "main", "", content, true, content.lines().size, "")
            val a = HonkStatementAt(source, content.indexOf(first), content.indexOf(first) + first.length)
            val b = HonkStatementAt(source, content.indexOf(second), content.indexOf(second) + second.length)
            val expected = "routing { $second$separator$first\n}\n"
            assertEquals(expected, a.movedPast(b, setOf(1, 2)).second)
            assertEquals(expected, b.movedPast(a, setOf(1, 2)).second)
        }
    }

    @Test
    fun movingUpTakesTheCommentAboveTheRuleButNotAPausedRule() = runTest {
        val paused = "    # doona:paused domain(suffix: paused.example) -> direct"
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace("${before[61]}\\n${before[62]}", "$paused\\n${before[62]}"))
        honk.on("GET", "/api/v1/rules", 200, rules(42))
        RuleEditViewModel(honk, "instance:42:rule:2", io = io).move(2)
        advanceUntilIdle()
        assertEquals(before.take(61) + paused + before.slice(63..64) + before[62] + before.drop(65), written())
    }

    private fun corpMovedUp() {
        val first = "dip(geoip:cn)"
        val second = "domain(suffix: corp.example)"
        val movedRules = rules(43)
            .replace(Regex("${Regex.escape(first)}|${Regex.escape(second)}")) { if (it.value == first) second else first }
            .replace(Regex("\"end_column\": (28|43)")) { if (it.value.endsWith("28")) "\"end_column\": 43" else "\"end_column\": 28" }
        val movedConfig = HonkFixtures.body("config/rv-sample-hand").replace("generation-42", "generation-43")
            .replace("${before[65]}\\n${before[66]}", "${before[66]}\\n${before[65]}")
        honk.on("GET", "/api/v1/rules", 200, movedRules)
        honk.on("GET", "/api/v1/config", 200, movedConfig)
    }

    @Test
    fun retryFindsTheOnlyMatchingExpressionAndAppliesTheDraftAtItsNewPlace() = runTest {
        honk.on("GET", "/api/v1/rules", 200, rules(42))
        val vm = RuleEditViewModel(honk, "instance:42:rule:4", io = io)
        val draft = checkNotNull(vm.uiState.value.draft).copy(value = "edited.example")
        vm.change(draft)
        corpMovedUp()
        vm.apply()
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.uiState.value.writeFailure)
        vm.retryWrite()
        advanceUntilIdle()
        assertNull(vm.uiState.value.readFailure)
        assertEquals(4, vm.uiState.value.at?.index)
        assertEquals(draft, vm.uiState.value.draft)
        assertTrue(honk.calls.none { it.method == "PUT" })
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.take(65) + "    domain(suffix: edited.example) -> direct" + before[65] + before.drop(67), written())
    }

    @Test
    fun reloadAfterMoveChecksTheNewPlaceBeforeTakingIt() {
        assertEquals("moved", listOf("moved", "other").reloadedRule(2, RvNativeRuleAt(1, 2)) { it == "moved" })
        val failure = runCatching {
            listOf("moved", "other", "moved").reloadedRule(2, RvNativeRuleAt(1, 3)) { it == "moved" }
        }.exceptionOrNull() as? EngineException
        assertEquals(ErrorCode.NotFound, failure?.code)
    }

    @Test
    fun reloadDistinguishesDuplicateExpressionsByOutboundAndMust() = runTest {
        val expression = "domain(suffix: corp.example)"
        val original = rules(42)
        val reloaded = Json.parseToJsonElement(rules(43)).jsonObject
        val row = reloaded.getValue("rules").jsonArray[4].toString()
        val duplicates = reloaded.toString().replace("dip(geoip:cn)", expression)
        for (different in listOf(row.replace("\"direct\"", "\"block\""), row.replace("\"must\":false", "\"must\":true"))) {
            honk.on("GET", "/api/v1/rules", 200, original)
            honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand"))
            val vm = RuleEditViewModel(honk, "instance:42:rule:4", io = io)
            val draft = checkNotNull(vm.uiState.value.draft)

            honk.on("GET", "/api/v1/rules", 200, duplicates.replace(row, different))
            honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace("generation-42", "generation-43"))
            vm.retry()
            advanceUntilIdle()
            assertNull(vm.uiState.value.readFailure)
            assertEquals(4, vm.uiState.value.at?.index)
            assertEquals(draft, vm.uiState.value.draft)
        }
    }

    @Test
    fun moveReloadsTheRuleAtItsNewPlaceWhenHonkChangesIds() = runTest {
        honk.on("GET", "/api/v1/rules", 200, rules(42))
        val api = object : NativeApi by honk {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse {
                val response = honk.call(method, path, body, headers)
                if (method == "GET" && path == "/api/v1/operations/op-config-01") corpMovedUp()
                return response
            }
        }
        val vm = RuleEditViewModel(api, "instance:42:rule:4", io = io)
        val draft = checkNotNull(vm.uiState.value.draft).copy(must = true)
        vm.change(draft)
        vm.move(4)
        advanceUntilIdle()
        assertNull(vm.uiState.value.readFailure)
        assertEquals(before[66], written()[65])
        assertEquals(draft, vm.uiState.value.draft)
        assertEquals(4, vm.uiState.value.at?.index)
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.uiState.value.readFailure)
        assertEquals(draft, vm.uiState.value.draft)
    }

    @Test
    fun `a rule written over several lines opens as its lines and writes nothing`() = runTest {
        val config = HonkFixtures.body("config/rv-sample-hand")
            .replace("    # AI services.\\n    domain(geosite:openai, geosite:anthropic) -> ai", "    domain(geosite:openai,\\n        geosite:anthropic) -> ai")
        honk.on("GET", "/api/v1/config", 200, config)
        val rules = HonkFixtures.body("rules/rv-sample-hand").replace("\"line\": 63", "\"line\": 62")
            .replace("\"start_line\": 63", "\"start_line\": 62").replace("\"end_column\": 52", "\"end_column\": 33")
        honk.on("GET", "/api/v1/rules", 200, rules)
        val vm = RuleEditViewModel(honk, "traffic:1", io = io)
        val at = checkNotNull(vm.uiState.value.at)
        assertTrue(at.sourceOnly)
        assertEquals(listOf(62 to "domain(geosite:openai,", 63 to "    geosite:anthropic) -> ai"), checkNotNull(at.statement).hunks.single().map { it.line to it.text })
        vm.apply()
        vm.delete()
        vm.move(1)
        advanceUntilIdle()
        assertTrue(honk.calls.none { it.method == "PUT" })
    }

    @Test
    fun `a file changed since honk read the rule is busy and nothing is written`() = runTest {
        honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample-hand").replace("\"content_sha256\": \"2", "\"content_sha256\": \"3"))
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        vm.apply()
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.uiState.value.writeFailure)
        assertTrue(honk.calls.none { it.method == "PUT" })
        assertNotNull(vm.uiState.value.draft)
    }

    @Test
    fun `a passing re-read failure keeps the rule being edited, and NotFound or nothing read leaves the failure page`() = runTest {
        val vm = RuleEditViewModel(honk, "traffic:4", io = io)
        val edited = checkNotNull(vm.uiState.value.draft).copy(value = "edited.example")
        vm.change(edited)
        val at = vm.uiState.value.at
        honk.on("GET", "/api/v1/rules", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        vm.retry()
        advanceUntilIdle()
        assertEquals(RuleEditUiState(edited, at, vm.uiState.value.targets, readFailure = ErrorCode.Busy), vm.uiState.value)
        honk.on("GET", "/api/v1/rules", 404, HonkFixtures.body("errors/group-not-found"))
        vm.retry()
        advanceUntilIdle()
        assertEquals(RuleEditUiState(targets = vm.uiState.value.targets, readFailure = ErrorCode.NotFound), vm.uiState.value)
        honk.on("GET", "/api/v1/rules", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        val fresh = RuleEditViewModel(honk, "traffic:4", io = io)
        advanceUntilIdle()
        assertEquals(RuleEditUiState(readFailure = ErrorCode.Busy), fresh.uiState.value)
    }

    @Test
    fun `the fallback opens as its target alone, and 套用 rewrites its statement, what honk reads after the name kept`() = runTest {
        assertEquals("    fallback: Streaming  # rest", fallbackApplied("fallback: proxy", "proxy", false, "g-Streaming"))
        assertEquals("    default: block(must)  # rest", fallbackApplied("default: proxy(must)", "proxy", true, RV_BLOCK))
        assertEquals("    fallback: direct(mark: 0x10)  # rest", fallbackApplied("fallback: direct(mark: 0x10)", "direct", false, RV_DIRECT))
        assertEquals("    fallback: Streaming(must)  # rest", fallbackApplied("fallback: direct(must, mark: 0x10)", "direct", true, "g-Streaming"))
    }

    @Test
    fun `套用 adds an unwritten fallback last in routing`() = runTest {
        // Neither fallback entry has a source, and without its line the anchor before the closing brace is a line higher.
        val rules = HonkFixtures.body("rules/rv-sample-hand").replace(Regex("\"source\": \\{[^}]*\"line\": 68,[^}]*\\}[^}]*\\}"), "\"source\": null")
        honk.on("GET", "/api/v1/rules", 200, rules.replace("_line\": 69", "_line\": 68"))
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace("${before[67]}\\n", ""))
        val vm = RuleEditViewModel(honk, TRAFFIC_FALLBACK_ID, io = io)
        vm.change(checkNotNull(vm.uiState.value.draft).copy(targetId = RV_BLOCK))
        vm.apply()
        advanceUntilIdle()
        assertEquals(before.take(67) + "    fallback: block" + before.drop(68), written())
    }

    @Test
    fun `上移 and 下移 are off toward a rule of another file`() = runTest {
        val fourth = Regex("(\"rule_id\": \"traffic:3\"[\\s\\S]*?\"source_id\": \")source-main")
        honk.on("GET", "/api/v1/rules", 200, HonkFixtures.body("rules/rv-sample-hand").replace(fourth, "$1source-other"))
        assertEquals(RvNativeRuleAt(5, 5, aboveElsewhere = true), RuleEditViewModel(honk, "traffic:4", io = io).uiState.value.at)
        val neighbour = checkNotNull(RuleEditViewModel(honk, "traffic:2", io = io).uiState.value.at)
        assertEquals(false to true, neighbour.aboveElsewhere to neighbour.belowElsewhere)
    }

    /** The line 套用 with [target] writes for a fallback [statement] honk reads as [outbound] and [must], a comment after it. */
    private fun TestScope.fallbackApplied(statement: String, outbound: String, must: Boolean, target: String): String {
        val rules = HonkFixtures.body("rules/rv-sample-hand")
            .replace("\"end_column\": 20", "\"end_column\": ${statement.length + 5}")
            .replace("\"outbound\": \"proxy\"", "\"outbound\": \"$outbound\"")
            .replace(Regex("(\"expression\": \"fallback: proxy\",\\s*\"outbound\": \"$outbound\",\\s*\"must\": )false"), "$1$must")
        honk.on("GET", "/api/v1/rules", 200, rules)
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample-hand").replace(before[67], "    $statement  # rest"))
        honk.calls.clear()
        val vm = RuleEditViewModel(honk, TRAFFIC_FALLBACK_ID, io = io)
        val ui = vm.uiState.value
        assertNull(ui.at)
        vm.change(checkNotNull(ui.draft).copy(targetId = target))
        vm.apply()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.done)
        val lines = written()
        assertEquals(before.take(67) + before.drop(68), lines.take(67) + lines.drop(68))
        return lines[67]
    }

    /** The text of config.dae the one PUT wrote, by line. */
    private fun written(): List<String> = Json.parseToJsonElement(checkNotNull(honk.calls.single { it.method == "PUT" }.body)).jsonObject
        .getValue("content").jsonPrimitive.content.lines()
}
