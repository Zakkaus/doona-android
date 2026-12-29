package dev.doona.android.feature.config

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.fake.RvSampleConfig
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class ConfigSourceViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val honk = PolicyHonkFixtures.configTree()

    @Test
    fun aLocatedIncludeOpensAtItsRequestedLine() {
        val value = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined, line = 3).uiState.value.value
        val start = value.text.lineSequence().take(2).sumOf { it.length + 1 }
        assertEquals(TextRange(start, start + value.text.lines()[2].length), value.selection)
    }

    @Test
    fun searchingAgainGoesToTheNextHitAndWrapsToTheFirst() {
        val text = "a direct\nb DIRECT\nc direct\n"
        val first = rvSourceFind(TextFieldValue(text), "direct")
        assertEquals(TextRange(2, 8), first)
        val second = rvSourceFind(TextFieldValue(text, first!!), "direct")
        assertEquals(TextRange(11, 17), second)
        assertEquals(first, rvSourceFind(TextFieldValue(text, TextRange(20, 26)), "direct"))
        assertNull(rvSourceFind(TextFieldValue(text), "reject"))
    }

    @Test
    fun aBareNumberSelectsThatLine() {
        val text = "first\nsecond\nthird"
        assertEquals(TextRange(6, 12), rvSourceFind(TextFieldValue(text), " 2 "))
        assertEquals(TextRange(13, 18), rvSourceFind(TextFieldValue(text), "3"))
        assertNull(rvSourceFind(TextFieldValue(text), "4"))
        assertNull(rvSourceFind(TextFieldValue(text), "0"))
    }

    private fun editor(reads: CoroutineDispatcher = Dispatchers.Unconfined) = ConfigSourceViewModel(honk, CN, reads).apply {
        onValueChange(TextFieldValue(RvSampleConfig.cn("media", wiki = true)))
    }

    @Test
    fun aCleanCheckLaysTheBufferOverTheFileAfterTheEntryAndShowsItsDiff() {
        val ui = editor().apply { review() }.uiState.value
        val diff = checkNotNull(ui.diff)
        assertEquals(RvSampleConfig.HEAD.toLong(), diff.baseRev)
        assertFalse(diff.stale)
        assertEquals(listOf(CN), checkNotNull(diff.files).map { it.source })
        val sent = Json.parseToJsonElement(honk.calls.single { it.path == "/api/v1/config/validate" }.body!!).jsonObject
        assertEquals("full", sent.getValue("mode").jsonPrimitive.content)
        assertEquals(listOf("config.dae", CN), sent.getValue("sources").jsonArray.map { it.jsonObject.getValue("path").jsonPrimitive.content })
        assertNull(ui.failure)
    }

    @Test
    fun anOlderCheckAnsweringLateLeavesTheNewerPreview() {
        val held = mutableListOf<Runnable>()
        val reads = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                held += block
            }
        }
        val vm = ConfigSourceViewModel(honk, CN, reads)
        held.removeAt(0).run()
        vm.onValueChange(TextFieldValue(RvSampleConfig.cn("media", wiki = false)))
        vm.review()
        vm.onValueChange(TextFieldValue(RvSampleConfig.cn("media", wiki = true)))
        vm.review()
        held.removeAt(1).run()
        val newer = checkNotNull(vm.uiState.value.diff)
        held.removeAt(0).run()
        assertTrue(vm.uiState.value.diff === newer)
        assertEquals(RvSampleConfig.cn("media", wiki = true), vm.uiState.value.draft?.text)
    }

    @Test
    fun aGroupHonkDoesNotKnowMarksItsSpanAndShowsNoDiff() {
        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/unknown-target"))
        val vm = editor()
        vm.onValueChange(TextFieldValue(RvSampleConfig.cn("stream", wiki = true)))
        vm.review()
        assertNull(vm.uiState.value.diff)
        assertEquals("stream", vm.uiState.value.draft?.diagnostic?.name)
    }

    @Test
    fun anyOtherErrorMarksItsSpanAndAnUnlocatedOneBlocksTheDiff() {
        val unclosed = HonkFixtures.body("config-validate/unknown-target").replace("unknown-routing-target", "unclosed_block")
        honk.on("POST", "/api/v1/config/validate", 200, unclosed)
        val vm = editor().apply { review() }
        assertNull(vm.uiState.value.diff)
        assertNull(checkNotNull(vm.uiState.value.draft?.diagnostic).name)
        honk.on("POST", "/api/v1/config/validate", 200, unclosed.replace("candidate-1", "candidate-0"))
        vm.review()
        assertNull(vm.uiState.value.diff)
        assertEquals(ErrorCode.InvalidArgument, vm.uiState.value.failure)
    }

    @Test
    fun reviewSurfacesRemovedDatapathBackendMessage() {
        val message = "replace datapath.backend with datapath { tun {} }"
        val located = """{"valid":false,"diagnostics":[{"level":"error","source_id":"candidate-1","line":1,"column":1,"span":{"start_line":1,"start_column":1,"end_line":1,"end_column":8},"code":"removed-datapath-setting","message":"$message"}]}"""
        honk.on("POST", "/api/v1/config/validate", 200, located)
        val vm = editor().apply { review() }
        val diagnostic = checkNotNull(vm.uiState.value.draft?.diagnostic)
        assertNull(diagnostic.name)
        assertEquals(message, diagnostic.message)

        val unlocated = """{"valid":false,"diagnostics":[{"level":"error","source_id":"candidate-0","line":1,"column":1,"span":null,"code":"removed-datapath-setting","message":"$message"}]}"""
        honk.on("POST", "/api/v1/config/validate", 200, unlocated)
        vm.review()
        assertEquals(ErrorCode.InvalidArgument, vm.uiState.value.failure)
        assertEquals(message, vm.uiState.value.failureMessage)
    }

    @Test
    fun applyReplacesTheFileWithTheHashItWasReadAt() = runTest {
        val vm = editor(UnconfinedTestDispatcher(testScheduler)).apply { review() }
        vm.apply()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.applied)
        val put = honk.calls.single { it.method == "PUT" }
        assertEquals("/api/v1/config/sources/source-f4", put.path)
        assertEquals(RvSampleConfig.cn("media", wiki = true), Json.parseToJsonElement(put.body!!).jsonObject.getValue("content").jsonPrimitive.content)
        val read = Json.parseToJsonElement(HonkFixtures.body("config/rv-config")).jsonObject.getValue("sources").jsonArray
            .single { it.jsonObject.getValue("path").jsonPrimitive.content == CN }.jsonObject.getValue("content_sha256").jsonPrimitive.content
        assertEquals("\"$read\"", put.headers["If-Match"])
    }

    @Test
    fun backNeverWrites() {
        editor().apply { review() }.closeDiff()
        assertTrue(honk.calls.none { it.method == "PUT" })
    }

    @Test
    fun aReviewOfTheTextAsReadHasNoChangedFile() {
        val vm = ConfigSourceViewModel(honk, CN, Dispatchers.Unconfined).apply { review() }
        assertEquals(emptyList<Any>(), checkNotNull(vm.uiState.value.diff).files)
    }

    @Test
    fun aWriteThatLandedFirstTurnsTheDiffStaleAtReviewAndAtApply() {
        val vm = editor()
        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-config-landed"))
        vm.review()
        assertEquals(RvSampleConfig.HEAD + 1L, vm.uiState.value.diff?.headRev)
        honk.on("PUT", "/api/v1/config/sources/source-f4", 412, HonkFixtures.body("errors/stale-revision"))
        vm.apply()
        assertFalse(vm.uiState.value.applied)
        assertTrue(checkNotNull(vm.uiState.value.diff).stale)
        assertNull(vm.uiState.value.failure)
    }

    @Test
    fun aConflictOverAnUnchangedFileKeepsTheDiffForARetry() {
        val vm = editor().apply { review() }
        honk.on("PUT", "/api/v1/config/sources/source-f4", 409, HonkFixtures.body("errors/stale-revision").replace("stale_revision", "state_conflict"))
        vm.apply()
        assertFalse(checkNotNull(vm.uiState.value.diff).stale)
        assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
    }

    @Test
    fun aRefusedWriteWhoseReadBackFailsSaysWhyTheReadFailed() {
        val vm = editor().apply { review() }
        honk.on("PUT", "/api/v1/config/sources/source-f4", 412, HonkFixtures.body("errors/stale-revision"))
        honk.on("GET", "/api/v1/config", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.apply()
        assertEquals(ErrorCode.ReadFailed, vm.uiState.value.failure)
    }

    @Test
    fun aWriteWhoseOutcomeIsLostIsReadBackAsSaved() {
        val vm = editor().apply { review() }
        honk.on("PUT", "/api/v1/config/sources/source-f4", 503, """{"error":{"code":"unavailable","details":{"committed":true}}}""")
        honk.on("GET", "/api/v1/config", 200, landed(RvSampleConfig.cn("media", wiki = true), "c".repeat(64)))
        vm.apply()
        assertTrue(vm.uiState.value.applied)
        assertNull(vm.uiState.value.failure)
    }

    @Test
    fun aRetryOfAnUnconfirmedSaveWritesOnlyOnceTheFirstWriteEndedWithoutLanding() {
        val vm = editor().apply { review() }
        val writes = { honk.calls.count { it.method == "PUT" } }
        // The poll is lost and the file is still the old one.
        honk.on("GET", OPERATION, 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.apply()
        assertEquals(ErrorCode.Unconfirmed, vm.uiState.value.failure)

        honk.on("GET", OPERATION, 200, HonkFixtures.body("operations/reload-running"))
        vm.apply()
        assertEquals(ErrorCode.Unconfirmed, vm.uiState.value.failure)
        assertEquals(1, writes())

        // honk forgot the operation and the file never changed: this retry writes, and loses its poll again.
        honk.on("GET", OPERATION, 404, """{"error":{"code":"resource_not_found"}}""")
        vm.apply()
        assertEquals(2, writes())

        honk.on("GET", OPERATION, 200, HonkFixtures.body("operations/reload-complete"))
        honk.on("GET", "/api/v1/config", 200, landed(RvSampleConfig.cn("media", wiki = true), "c".repeat(64)))
        vm.apply()
        assertTrue(vm.uiState.value.applied)
        assertEquals(2, writes())
    }

    @Test
    fun aRefusedWriteKeepsTheDiffWithItsReason() {
        val vm = editor().apply { review() }
        honk.on("PUT", "/api/v1/config/sources/source-f4", 422, HonkFixtures.body("errors/snapshot-unavailable").replace("503", "422"))
        vm.apply()
        assertFalse(vm.uiState.value.applied)
        assertEquals(ErrorCode.InvalidArgument, vm.uiState.value.failure)
        vm.closeDiff()
        assertNull(vm.uiState.value.failure)
        assertEquals(RvSampleConfig.cn("media", wiki = true), vm.uiState.value.value.text)
    }

    @Test
    fun closingThePreviewBeforeARefusalKeepsTheEditorFreeOfWriteErrors() = runTest {
        val vm = editor(StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.onValueChange(TextFieldValue(RvSampleConfig.cn("media", wiki = true)))
        vm.review()
        advanceUntilIdle()
        honk.on("PUT", "/api/v1/config/sources/source-f4", 422, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.apply()
        vm.closeDiff()
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertFalse(vm.uiState.value.applied)
    }

    @Test
    fun closingThePreviewBeforeTheWriteLandsLeavesTheEditorOverTheSavedFile() = runTest {
        val vm = editor(StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        val text = RvSampleConfig.cn("media", wiki = true)
        vm.onValueChange(TextFieldValue(text))
        vm.review()
        advanceUntilIdle()
        val saved = "c".repeat(64)
        honk.on("GET", "/api/v1/config", 200, configWith(text, saved))
        vm.apply()
        vm.closeDiff()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.applied)
        assertFalse(vm.uiState.value.edited)
        assertEquals(text, vm.uiState.value.value.text)

        vm.onValueChange(TextFieldValue("$text# more\n"))
        vm.review()
        advanceUntilIdle()
        vm.apply()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.applied)
        assertEquals("\"$saved\"", honk.calls.last { it.method == "PUT" }.headers["If-Match"])
    }

    @Test
    fun aPreviewReviewedBeforeALateSaveIsNotSentWithTheSavedFilesHash() {
        val held = mutableListOf<Runnable>()
        val reads = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                held += block
            }
        }
        val vm = ConfigSourceViewModel(honk, CN, reads)
        held.removeAt(0).run()
        val text = RvSampleConfig.cn("media", wiki = true)
        vm.onValueChange(TextFieldValue(text))
        vm.review()
        held.removeAt(0).run()
        vm.apply()
        vm.closeDiff()
        val later = "$text# more\n"
        vm.onValueChange(TextFieldValue(later))
        vm.review()
        held.removeAt(1).run()
        val preview = checkNotNull(vm.uiState.value.diff)
        assertFalse(preview.stale)

        honk.on("GET", "/api/v1/config", 200, landed(text, "c".repeat(64)))
        held.removeAt(0).run()
        assertTrue(vm.uiState.value.diff === preview)
        assertTrue(vm.uiState.value.edited)
        assertEquals(RvSampleConfig.HEAD + 1L, vm.uiState.value.draft?.baseRev)

        honk.on("PUT", "/api/v1/config/sources/source-f4", 412, HonkFixtures.body("errors/stale-revision"))
        vm.apply()
        held.removeAt(0).run()
        val puts = honk.calls.filter { it.method == "PUT" }
        assertEquals(2, puts.size)
        assertEquals(text, Json.parseToJsonElement(puts[0].body!!).jsonObject.getValue("content").jsonPrimitive.content)
        assertEquals(puts[0].headers["If-Match"], puts[1].headers["If-Match"])
        assertTrue(checkNotNull(vm.uiState.value.diff).stale)
        assertFalse(vm.uiState.value.applied)
        assertEquals(later, vm.uiState.value.value.text)
    }

    @Test
    fun aSaveWhoseReadBackFailsIsNoConflictAtTheNextReview() = runTest {
        val vm = editor(StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        val text = RvSampleConfig.cn("media", wiki = true)
        vm.onValueChange(TextFieldValue(text))
        vm.review()
        advanceUntilIdle()
        honk.on("GET", "/api/v1/config", 503, HonkFixtures.body("errors/snapshot-unavailable"))
        vm.apply()
        vm.closeDiff()
        val later = "$text# more\n"
        vm.onValueChange(TextFieldValue(later))
        advanceUntilIdle()
        assertEquals(later, vm.uiState.value.value.text)
        assertTrue(vm.uiState.value.edited)
        assertNull(vm.uiState.value.failure)
        vm.onValueChange(TextFieldValue(text))
        assertFalse(vm.uiState.value.edited)

        val saved = "c".repeat(64)
        honk.on("GET", "/api/v1/config", 200, landed(text, saved))
        vm.onValueChange(TextFieldValue(later))
        vm.review()
        advanceUntilIdle()
        val diff = checkNotNull(vm.uiState.value.diff)
        assertFalse(diff.stale)
        assertEquals(RvSampleConfig.HEAD + 1L, diff.baseRev)
        assertEquals(later, vm.uiState.value.value.text)
        vm.apply()
        advanceUntilIdle()
        assertEquals("\"$saved\"", honk.calls.last { it.method == "PUT" }.headers["If-Match"])
    }

    @Test
    fun aReloadOvertakenByAnEditOrAReviewReplacesNeither() = runTest {
        val vm = editor(StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        val typed = RvSampleConfig.cn("media", wiki = true)
        vm.reload()
        vm.onValueChange(TextFieldValue(typed))
        advanceUntilIdle()
        assertEquals(typed, vm.uiState.value.value.text)
        assertTrue(vm.uiState.value.edited)

        vm.reload()
        vm.review()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.diff)
        assertEquals(typed, vm.uiState.value.value.text)
    }

    @Test
    fun aDiffIsOnlyEverOfTheTextInTheEditor() = runTest {
        val vm = editor(StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        val text = RvSampleConfig.cn("media", wiki = true)
        val later = "$text# more\n"
        vm.onValueChange(TextFieldValue(text))
        vm.review()
        vm.onValueChange(TextFieldValue(later))
        advanceUntilIdle()
        assertNull(vm.uiState.value.diff)
        assertFalse(vm.uiState.value.working)
        assertEquals(later, vm.uiState.value.value.text)

        vm.review()
        advanceUntilIdle()
        assertEquals(later, vm.uiState.value.draft?.text)
        vm.onValueChange(TextFieldValue(later, TextRange(1)))
        assertNotNull(vm.uiState.value.diff)
        vm.onValueChange(TextFieldValue(text))
        assertNull(vm.uiState.value.diff)
    }

    @Test
    fun aSecondApplyWhileOneRunsOrOnceItLandedWritesNothing() = runTest {
        val vm = editor(StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.onValueChange(TextFieldValue(RvSampleConfig.cn("media", wiki = true)))
        vm.review()
        advanceUntilIdle()
        vm.apply()
        vm.apply()
        advanceUntilIdle()
        vm.apply()
        advanceUntilIdle()
        assertEquals(1, honk.calls.count { it.method == "PUT" })
        assertTrue(vm.uiState.value.applied)
        assertFalse(checkNotNull(vm.uiState.value.diff).stale)
    }

    /** [configWith] one revision on. */
    private fun landed(text: String, sha256: String) = configWith(text, sha256).replace("\"revision\":${RvSampleConfig.HEAD}", "\"revision\":${RvSampleConfig.HEAD + 1}")

    /** `GET /config` with [CN] holding [text] under the hash [sha256]. */
    private fun configWith(text: String, sha256: String): String {
        val config = Json.parseToJsonElement(HonkFixtures.body("config/rv-config")).jsonObject
        val sources = config.getValue("sources").jsonArray.map { source ->
            val fields = source.jsonObject
            if (fields.getValue("path").jsonPrimitive.content != CN) return@map fields
            JsonObject(fields + mapOf("content" to JsonPrimitive(text), "content_sha256" to JsonPrimitive(sha256)))
        }
        return JsonObject(config + ("sources" to JsonArray(sources))).toString()
    }

    private companion object {
        const val CN = "rules/cn.dae"
        const val OPERATION = "/api/v1/operations/op-config-01"
    }
}
