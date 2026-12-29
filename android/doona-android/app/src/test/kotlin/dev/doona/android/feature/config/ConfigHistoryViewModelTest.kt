package dev.doona.android.feature.config

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.fake.RvSampleConfig
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.Node
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.honk.revisionNameAccepted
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
import kotlin.coroutines.CoroutineContext

/** 版本紀錄, a revision's page and 設定檔 over honk's configuration db and accepted files. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfigHistoryViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val honk = PolicyHonkFixtures.configTree()

    @Test
    fun theHistoryIsHonksRevisionsNewestFirstWithTheirOrigins() {
        val vm = ConfigHistoryViewModel(honk, now = { RvSampleConfig.NOW }, reads = Dispatchers.Unconfined)
        vm.retry()
        val history = checkNotNull(vm.uiState.value.value)
        assertEquals(RvSampleConfig.HEAD.toLong(), history.headRev)
        assertEquals((RvSampleConfig.HEAD.toLong() downTo 1).toList(), history.revisions.map { it.rev })
        assertEquals(RvSampleConfig.appliedTimes, history.revisions.map { it.appliedAtEpochMs })
        assertEquals(RvRevisionOrigin.Restore, history.revisions[1].origin)
        assertEquals(6L, history.revisions[1].restored)
        assertEquals(RvRevisionOrigin.Import, history.revisions.last().origin)
    }

    @Test
    fun anExportHandsHonksInlinedFilesToThePicker() {
        val vm = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined)
        vm.export()
        assertEquals(honk.call("GET", "/api/v1/x-honk/config/export", null, emptyMap()).body, vm.exported.value)
        assertNull(vm.exportNotice.value.value)
        val out = java.io.ByteArrayOutputStream()
        vm.exportHandled { out }
        assertEquals(honk.call("GET", "/api/v1/x-honk/config/export", null, emptyMap()).body, out.toString("UTF-8"))
        assertNull(vm.exported.value)
        assertEquals(Unit, vm.exportNotice.value.value)
        vm.export()
        vm.exportHandled(null)
        assertEquals(ConfigRead<Unit>(), vm.exportNotice.value)
    }

    @Test
    fun anExportWaitsForTheOneBeforeItToReachItsPicker() {
        val vm = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined)
        vm.export()
        val portable = vm.exported.value
        vm.export(ExportKind.Archive)
        assertEquals(portable, vm.exported.value)
        assertEquals(1, honk.calls.count { "export" in it.path })
        vm.exportHandled(null)
        vm.export(ExportKind.Archive)
        assertEquals(2, honk.calls.count { "export" in it.path })
    }

    @Test
    fun anExportStaysLockedUntilThePickedFileIsWritten() {
        val held = mutableListOf<Runnable>()
        val reads = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                held += block
            }
        }
        val vm = ConfigHistoryViewModel(honk, reads = reads)
        vm.export()
        held.removeAt(0).run()
        vm.exportHandled { java.io.ByteArrayOutputStream() }
        assertTrue(vm.exporting.value)
        held.removeAt(0).run()
        assertFalse(vm.exporting.value)
        assertEquals(Unit, vm.exportNotice.value.value)
    }

    @Test
    fun aProviderThatFailsOnCloseDoesNotCompleteTheExport() {
        val vm = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined)
        vm.retry()
        vm.export()
        vm.exportHandled {
            object : java.io.ByteArrayOutputStream() {
                override fun close() = throw java.io.IOException()
            }
        }
        assertEquals(ErrorCode.WriteFailed, vm.exportNotice.value.failure)
        assertNull(vm.uiState.value.failure)
        assertEquals(RvSampleConfig.HEAD.toLong(), vm.uiState.value.value?.headRev)
        assertNull(vm.exported.value)
    }

    @Test
    fun aRevisionWithoutSourceTextCanStillBeRestored() = runTest {
        val path = "/api/v1/x-honk/config/revisions"
        val rows = honk.call("GET", path, null).body.replace(Regex("""("(?:active|revision|parent)"\s*:\s*)(\d+)""")) { it.groupValues[1] + (2147483640L + it.groupValues[2].toLong()) }
        honk.on("GET", path, 200, rows)
        val history = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined).also { it.retry() }
        val selected = checkNotNull(history.uiState.value.value).revisions[1].rev
        honk.on("POST", "$path/2147483648/activate", 202, dev.doona.android.honk.HonkFixtures.body("config-replace/queued"))
        val vm = ConfigRevisionViewModel(honk, selected, reads = UnconfinedTestDispatcher(testScheduler))
        val view = checkNotNull(vm.uiState.value.value)
        assertEquals(RvRevisionOrigin.Restore, view.revision.origin)
        assertNull(view.files)
        assertEquals(2147483649L, view.headRev)
        vm.restore()
        advanceUntilIdle()
        assertTrue(vm.restored.value)
        assertEquals("$path/2147483648/activate", honk.calls.last { it.method == "POST" }.path)
    }

    @Test
    fun fileModeCanExportButTemporaryUnavailabilityIsAReadFailure() {
        val path = "/api/v1/x-honk/config/revisions"
        honk.on("GET", path, 404, """{"error":{"code":"capability_not_supported","message":"Configuration sources are unavailable","details":null},"request_id":"r1"}""")
        val vm = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined).also { it.retry() }
        val history = checkNotNull(vm.uiState.value.value)
        assertNull(history.headRev)
        assertTrue(history.revisions.isEmpty())
        vm.export()
        assertEquals(RvSampleConfig.exported, vm.exported.value)
        honk.on("GET", path, 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        vm.retry()
        assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
    }

    @Test
    fun aRevisionHonkNoLongerHoldsIsNotFound() {
        assertEquals(ErrorCode.NotFound, ConfigRevisionViewModel(honk, 42, reads = Dispatchers.Unconfined).uiState.value.failure)
    }

    @Test
    fun theOverviewListsHonksFilesUnderTheEntryAndSkipsNothing() {
        val vm = ConfigOverviewViewModel(honk, now = { RvSampleConfig.NOW }, reads = Dispatchers.Unconfined)
        vm.retry()
        val state = checkNotNull(vm.uiState.value.value)
        assertEquals(RvSampleConfig.HEAD.toLong(), state.rev)
        assertEquals(listOf("config.dae", "nodes.dae", "nodes/office.dae", "rules/cn.dae", "rules/lan.dae", "dns.dae"), state.files.map { it.path })
        assertEquals(listOf(null, "config.dae", "nodes.dae", "config.dae", "config.dae", "config.dae"), state.files.map { it.parent })
        assertTrue(state.canCreate)
        assertEquals(RvSampleConfig.appliedTimes.first(), state.appliedAtEpochMs)
        assertEquals(emptyList<RvSkipped>(), state.skipped)
        assertEquals("honk's counts are of settings, not of the skipped list", 2 to 1, state.unapplied to state.partlyApplied)
    }

    @Test
    fun theOverviewNamesTheSettingsHonkIgnoresOrLimitsAndSaysWhenTheListIsCut() {
        val body = honk.call("GET", "/api/v1/config", null, emptyMap()).body
        val source = Json.parseToJsonElement(body).jsonObject.getValue("sources").jsonArray.first().jsonObject.getValue("id").jsonPrimitive.content
        val items = listOf(Triple("skipped", 2, "no-runtime-consumer"), Triple("partially_applied", 100_000, "c")).joinToString { (effect, line, code) ->
            """{"setting":"global.mptcp","effect":"$effect","code":"$code","message":"m","requires_restart_to_change":null,"source_id":"$source","line":$line,"column":1,"span":null}"""
        }
        val cut = body.replace(Regex(""""truncated"\s*:\s*false,(\s*"max_items"\s*:\s*128,\s*"by_source"\s*:\s*\[],\s*"items"\s*:\s*\[)""")) { "\"truncated\":true,${it.groupValues[1]}$items" }
        honk.on("GET", "/api/v1/config", 200, cut)
        val vm = ConfigOverviewViewModel(honk, now = { RvSampleConfig.NOW }, reads = Dispatchers.Unconfined)
        vm.retry()
        val state = checkNotNull(vm.uiState.value.value)
        assertEquals(listOf(RvSetting("global.mptcp", false, "m", "config.dae", 2, RvSettingReason.NoRuntimeConsumer), RvSetting("global.mptcp", true, "m", "config.dae", null)), state.settings)
        assertEquals(3, state.settingsTotal)
    }

    @Test
    fun theOverviewKeepsOmissionsInTheirFilesAndIgnoresNormalizations() {
        val content = "dns {\n routing {\n request {\n# first\rsecond\nsub(x) -> reject\r\nunknown(x) -> reject\nsip(bad) -> reject\nsip(192.0.2.17/24) -> reject\n }\n }\n}"
        val sha256 = "3cdac8bdc59f08338c62c05ff02a41b3cd892bb3ab9eb6dda22cdcac9673f867"
        val source = """{"id":"source-1","kind":"main","path":"dns.dae","content":${kotlinx.serialization.json.JsonPrimitive(content)},"bytes":${content.length},"line_count":11,"content_sha256":"$sha256","loaded_at":"2026-11-22T08:24:00Z","writable":true}"""
        for (firstLine in listOf(5, null)) {
            val diagnostics = listOf("unsupported-dns-condition", "invalid-dns-rule", "invalid-dns-network", "dns-network-host-bits").mapIndexed { index, code ->
                val line = if (index == 0) firstLine else 5 + index
                val message = if (index == 3) "DNS network host bits are truncated to the network prefix" else "invalid or unsupported DNS condition; whole rule omitted"
                """{"level":"warning","source_id":"source-1","line":$line,"column":${line?.let { 1 }},"span":null,"code":"$code","message":"$message"}"""
            } + listOf(
                "invalid-node-entry" to "node entry could not be parsed; ignored",
                "unknown-statement" to "unknown scalar statement ignored",
                "legacy-config-warning" to "honk could not parse this filter; ignored",
                "legacy-config-warning" to "duration is unsupported by honk; using fallback 0s",
            ).map { (code, message) -> """{"level":"warning","source_id":"source-1","line":null,"span":null,"code":"$code","message":"$message"}""" }
            honk.on("GET", "/api/v1/config", 200, """{"generation_id":"generation-1","revision":"1","sources":[$source],"diagnostics":[${diagnostics.joinToString()}],"secrets_redacted":false}""")
            val vm = ConfigOverviewViewModel(honk, now = { RvSampleConfig.NOW }, reads = Dispatchers.Unconfined)
            vm.retry()
            val skipped = checkNotNull(vm.uiState.value.value).skipped
            assertEquals(listOf(firstLine, 6, 7, null, null, null), skipped.map { it.line })
            assertEquals(
                listOf(RvSkipReason.DnsCondition, RvSkipReason.InvalidDnsRule, RvSkipReason.InvalidDnsRule, RvSkipReason.InvalidEntry, RvSkipReason.UnknownStatement, RvSkipReason.GroupFilter),
                skipped.flatMap { it.reasons },
            )
            // A record honk places in a file keeps that file without a line; only a line opens it there.
            assertEquals(List(6) { "dns.dae" }, skipped.map { it.source })
            assertEquals(if (firstLine == null) "" else "sub(x) -> reject", skipped.first().text)
        }
    }

    @Test
    fun aRevisionShowsWhatRestoringItChangesAndIsNamedOnlyWithANameHonkTakes() = runTest {
        val vm = ConfigRevisionViewModel(honk, 8, reads = UnconfinedTestDispatcher(testScheduler))
        val view = checkNotNull(vm.uiState.value.value)
        assertTrue(view.canRename)
        val file = checkNotNull(view.files).single()
        assertEquals("config.dae", file.source)
        val changed = file.hunks.flatten().filter { it.kind != dev.doona.android.designsystem.rv.RvDiffKind.Same }
        assertEquals(listOf("    filter: name(keyword: 'JP')", "    filter: name(keyword: 'US')"), changed.map { it.text })
        honk.on("PATCH", "/api/v1/x-honk/config/revisions/8", 200, "{}")
        vm.rename(8, "回家前")
        vm.rename(8, null)
        advanceUntilIdle()
        assertEquals(listOf("""{"name":"回家前"}""", """{"name":null}"""), honk.calls.filter { it.method == "PATCH" }.map { it.body })
        assertNull(vm.renameFailure.value)
        assertTrue(revisionNameAccepted("回".repeat(128)))
        assertTrue(!revisionNameAccepted("回".repeat(129)) && !revisionNameAccepted("a\u0085b") && !revisionNameAccepted(""))
    }

    @Test
    fun anArchiveHonkKeepsFromTheAppSaysSoAndExportsNothingElse() {
        val vm = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined)
        vm.export(ExportKind.Archive)
        assertEquals(RvSampleConfig.exported, vm.exported.value)
        vm.exportHandled(null)
        honk.on("GET", "/api/v1/x-honk/config/export?kind=archive", 403, """{"error":{"code":"permission_denied","message":"Permission denied."},"request_id":"r1"}""")
        vm.export(ExportKind.Archive)
        assertEquals(ErrorCode.SecretInContent, vm.exportNotice.value.failure)
        assertNull(vm.exported.value)
        assertEquals(listOf("/api/v1/x-honk/config/export?kind=archive", "/api/v1/x-honk/config/export?kind=archive"), honk.calls.filter { "export" in it.path }.map { it.path })
    }

    @Test
    fun removingAnInlineIncludeKeepsItsNeighborsAndAllowsAnEmptyBlock() = runTest {
        val original = "include {\n  nodes.dae\n  rules/cn.dae\n  rules/lan.dae\n  dns.dae\n}"
        val siblings = "include { nodes.dae rules/lan.dae dns.dae }"
        val cases = listOf(
            """include { nodes.dae "rules/cn.dae" rules/lan.dae dns.dae } # keep""" to
                "include { nodes.dae rules/lan.dae dns.dae } # keep",
            "include { rules/cn.dae }\n$siblings" to "include { }\n$siblings",
            original to original.replace("  rules/cn.dae\n", ""),
        )
        val fixture = HonkFixtures.body("config/rv-config")
        val entry = Json.parseToJsonElement(fixture).jsonObject.getValue("sources").jsonArray.first().jsonObject.getValue("content").jsonPrimitive.content
        for ((source, expected) in cases) {
            val api = PolicyHonkFixtures.configTree()
            val config = fixture.replace(JsonPrimitive(entry).toString(), JsonPrimitive(entry.replace(original, source)).toString())
            api.on("GET", "/api/v1/config", 200, config)
            api.on("PUT", "/api/v1/config/sources/source-f1", 202, HonkFixtures.body("config-replace/queued"))
            val vm = ConfigOverviewViewModel(api, reads = UnconfinedTestDispatcher(testScheduler))
            vm.retry()
            vm.removeFile("rules/cn.dae")
            advanceUntilIdle()

            assertNull(vm.writeFailure.value)
            val put = api.calls.single { it.method == "PUT" && it.path == "/api/v1/config/sources/source-f1" }
            val content = Json.parseToJsonElement(checkNotNull(put.body)).jsonObject.getValue("content").jsonPrimitive.content
            assertEquals(entry.replace(original, expected), content)
        }
    }

    @Test
    fun aNewFileWaitsForHonksReloadAndAFileNoIncludeLoadsIsRefused() = runTest {
        val vm = ConfigOverviewViewModel(honk, reads = UnconfinedTestDispatcher(testScheduler))
        vm.retry()
        vm.createFile("rules/new.dae")
        advanceUntilIdle()
        assertEquals("""{"path":"rules/new.dae","content":""}""", honk.calls.single { it.method == "POST" && it.path == "/api/v1/config/sources" }.body)
        assertTrue(honk.calls.any { it.path == "/api/v1/operations/op-config-01" })
        assertNull(vm.writeFailure.value)
        honk.on("POST", "/api/v1/config/sources", 422, """{"error":{"code":"unsupported_value","message":"Source is not included.","details":null},"request_id":"r1"}""")
        vm.createFile("other/new.dae")
        advanceUntilIdle()
        assertEquals("other/new.dae", vm.notIncluded.value)
        assertNull(vm.writeFailure.value)
        vm.notIncludedSeen()
        assertNull(vm.notIncluded.value)

        // honk that adds the include line: the entry is named in the call, and a conflict is tried once more.
        val capabilities = dev.doona.android.honk.HonkFixtures.body("capabilities/db-store").replace(""""create": true,""", """"create": true, "x-honk": {"create_include_in": true},""")
        honk.on("GET", "/api/v1/capabilities", 200, capabilities)
        honk.on("POST", "/api/v1/config/sources", 412, """{"error":{"code":"stale_revision","message":"m","details":null},"request_id":"r1"}""")
        val before = honk.calls.count { it.method == "POST" }
        vm.createFile("other/new.dae")
        advanceUntilIdle()
        val posts = honk.calls.filter { it.method == "POST" }.drop(before)
        assertEquals(2, posts.size)
        assertTrue(posts.all { """"include_in":{"source_id":""" in checkNotNull(it.body) })
        assertEquals(ErrorCode.Conflict, vm.writeFailure.value)
        // A file that is there already stays so: it is asked for once.
        honk.on("POST", "/api/v1/config/sources", 409, """{"error":{"code":"state_conflict","message":"m","details":{"reason":"already_exists"}},"request_id":"r1"}""")
        vm.createFile("other/new.dae")
        advanceUntilIdle()
        assertEquals(before + 3, honk.calls.count { it.method == "POST" })
        assertEquals(ErrorCode.FileExists, vm.writeFailure.value)
        // So does honk that adds no include line.
        honk.on("GET", "/api/v1/capabilities", 200, dev.doona.android.honk.HonkFixtures.body("capabilities/db-store"))
        vm.createFile("other/new.dae")
        advanceUntilIdle()
        assertEquals(ErrorCode.FileExists, vm.writeFailure.value)
        honk.on("GET", "/api/v1/capabilities", 200, capabilities)
        // The file written without the entry's line is not written again, and its include is asked for.
        honk.on("POST", "/api/v1/config/sources", 503, """{"error":{"code":"temporarily_unavailable","message":"m","details":{"stage":"partial_replace","written":true,"committed":false}},"request_id":"r1"}""")
        vm.createFile("other/new.dae")
        advanceUntilIdle()
        assertEquals(before + 5, honk.calls.count { it.method == "POST" })
        assertEquals("other/new.dae", vm.notIncluded.value)
        assertNull(vm.writeFailure.value)
    }

    @Test
    fun theNodeCountLeavesOutTheDirectAndBlockHonkListsAsNodes() {
        fun node(name: String, provider: String?) = Node(name + provider, name, null, subscriptionTag = provider, providerId = provider, groupIds = emptyList(), health = emptyList())
        val nodes = listOf(node("hk", "s1"), node("direct", null), node("block", null), node("direct", "s1"), node("office", null))
        assertEquals(listOf("hks1", "directs1", "officenull"), userNodes(nodes).map { it.id })
    }

    @Test
    fun anUnreadablePickedFileLeavesTheConfigurationUntouched() {
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined)
        vm.import { null }
        assertEquals(RvConfigImport.Failed(null), vm.imported.value)
        assertTrue(honk.calls.none { it.method != "GET" })
    }

    @Test
    fun aRefusedImportKeepsTheLineOfAnErrorInThePickedText() {
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined, httpOrigins = { emptyList() })
        for ((source, line, kept) in listOf(Triple("candidate-0", "12", 12L), Triple("source-other", "12", null), Triple("candidate-0", "null", null))) {
            honk.on(
                "POST",
                "/api/v1/config/validate",
                200,
                """{"valid":false,"diagnostics":[{"level":"warning","source_id":"candidate-0","line":3,"code":"w","message":"first"},""" +
                    """{"level":"error","source_id":"$source","line":$line,"code":"e","message":"broken"}]}""",
            )
            vm.import { "global {}".byteInputStream() }
            assertEquals(RvConfigImport.Rejected("broken", kept), vm.imported.value)
        }
    }

    @Test
    fun malformedUtf8IsUnreadableAndNeverSentToHonk() {
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined, httpOrigins = { emptyList() })
        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/valid"))
        honk.on("PUT", "/api/v1/config/sources/source-f1", 202, HonkFixtures.body("config-replace/queued"))
        vm.import { ("global {}\n# ".encodeToByteArray() + 0xc3.toByte()).inputStream() }
        assertEquals(RvConfigImport.Failed(null), vm.imported.value)
        assertTrue(honk.calls.none { it.method != "GET" })
    }

    @Test
    fun aUtf8BomIsPreservedInTheImportedText() {
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined, httpOrigins = { emptyList() })
        val text = "\uFEFFglobal {}"
        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/valid"))
        honk.on("PUT", "/api/v1/config/sources/source-f1", 202, HonkFixtures.body("config-replace/queued"))
        vm.import { text.byteInputStream() }
        assertEquals(RvConfigImport.Done, vm.imported.value)
        val write = honk.calls.single { it.method == "PUT" }
        assertEquals(text, Json.parseToJsonElement(write.body!!).jsonObject.getValue("content").jsonPrimitive.content)
    }

    @Test
    fun importEnforcesSourceAndEncodedRequestLimitsBeforeReplacingTheEntry() = runTest {
        val vm = ConfigOverviewViewModel(honk, reads = UnconfinedTestDispatcher(testScheduler), httpOrigins = { emptyList() })
        val caps = HonkFixtures.body("capabilities/db-store").replace("\"max_bytes\": 61440", "\"max_bytes\": 128")
        honk.on("GET", "/api/v1/capabilities", 200, caps)
        vm.import { "é".repeat(65).byteInputStream() }
        assertEquals(RvConfigImport.Failed(ErrorCode.SourceLimit), vm.imported.value)
        assertTrue(honk.calls.none { it.method != "GET" })

        honk.on("GET", "/api/v1/capabilities", 200, caps.replace("\"max_json_body_bytes\": 65536", "\"max_json_body_bytes\": 160"))
        val before = honk.calls.count { it.method != "GET" }
        vm.import { "\"".repeat(100).byteInputStream() }
        assertEquals(RvConfigImport.Failed(ErrorCode.RequestTooLarge), vm.imported.value)
        assertEquals(before, honk.calls.count { it.method != "GET" })

        honk.on("GET", "/api/v1/capabilities", 200, caps)
        honk.on("POST", "/api/v1/config/validate", 200, """{"valid":false,"diagnostics":[]}""")
        vm.import { "global {}".byteInputStream() }
        assertEquals(RvConfigImport.Rejected(null), vm.imported.value)
        assertTrue(honk.calls.none { it.method == "PUT" })

        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/valid"))
        honk.on("PUT", "/api/v1/config/sources/source-f1", 202, HonkFixtures.body("config-replace/queued"))
        vm.import { ("global {}\n# " + "é".repeat(58)).byteInputStream() }
        advanceUntilIdle()
        assertEquals(RvConfigImport.Done, vm.imported.value)
        assertEquals("/api/v1/config/sources/source-f1", honk.calls.single { it.method == "PUT" }.path)
    }

    @Test
    fun aSupersededPickCannotWriteOrReplaceTheFileAwaitingConsent() = runTest {
        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/valid"))
        honk.on("PUT", "/api/v1/config/sources/source-f1", 202, HonkFixtures.body("config-replace/queued"))
        val latest = "subscription { feed: 'http://feed.example/sub' }"
        val vm = ConfigOverviewViewModel(honk, reads = StandardTestDispatcher(testScheduler), httpOrigins = {
            if (it == latest) listOf("http://feed.example") else emptyList()
        })
        vm.import {
            vm.import { latest.byteInputStream() }
            "global {}".byteInputStream()
        }
        advanceUntilIdle()
        val pending = vm.imported.value as RvConfigImport.AwaitingHttpConsent
        assertTrue(honk.calls.none { it.method == "PUT" })
        vm.confirmHttpImport(pending)
        advanceUntilIdle()
        assertEquals(RvConfigImport.Done, vm.imported.value)
        assertTrue(honk.calls.single { it.method == "PUT" }.body.orEmpty().contains(latest))
    }

    @Test
    fun aFileThatCouldNotBeCheckedAsksBeforeItIsImported() {
        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/valid"))
        honk.on("PUT", "/api/v1/config/sources/source-f1", 202, HonkFixtures.body("config-replace/queued"))
        val vm = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined, httpOrigins = { null })
        vm.import { "global {}".byteInputStream() }
        val pending = vm.imported.value as RvConfigImport.AwaitingHttpConsent
        assertTrue(pending.unchecked)
        assertTrue(honk.calls.none { it.method != "GET" })
        vm.confirmHttpImport(pending)
        assertEquals(RvConfigImport.Done, vm.imported.value)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    @Test
    fun aLateCancelledReadCannotPublishItsValueOrFailure() = runTest {
        val queued = ArrayDeque<Runnable>()
        val reads = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                queued.addLast(block)
            }
        }
        for (failure in listOf(null, ErrorCode.NotFound)) {
            var loads = 0
            val vm = object : ConfigReadViewModel<String>(reads) {
                override suspend fun load(): String {
                    if (++loads == 2) return "newer"
                    retry()
                    queued.removeFirst().run()
                    assertEquals(ConfigRead("newer"), uiState.value)
                    if (failure != null) throw EngineException(failure)
                    return "older"
                }
            }
            vm.retry()
            queued.removeFirst().run()
            assertEquals(ConfigRead("newer"), vm.uiState.value)
        }
    }

    /**
     * A read again that fails for a passing reason (503) keeps the list read before, with the failure for the page's note;
     * one honk answers with NotFound leaves nothing, so the page is the failure page, as is any failure before a first read.
     */
    @Test
    fun aPassingReadFailureKeepsTheListAndNotFoundOrNothingReadLeavesTheFailurePage() {
        val path = "/api/v1/x-honk/config/revisions"
        val vm = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined).also { it.retry() }
        val read = checkNotNull(vm.uiState.value.value)
        honk.on("GET", path, 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        vm.retry()
        assertEquals(ConfigRead(read, ErrorCode.Busy), vm.uiState.value)
        honk.on("GET", path, 404, NOT_FOUND)
        vm.retry()
        assertEquals(ConfigRead<RvHistory>(failure = ErrorCode.NotFound), vm.uiState.value)
        honk.on("GET", path, 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        val fresh = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined).also { it.retry() }
        assertEquals(ConfigRead<RvHistory>(failure = ErrorCode.Busy), fresh.uiState.value)
    }

    /** 設定檔 and a revision's page read the same way: a passing failure keeps the page, NotFound takes it away. */
    @Test
    fun theOverviewAndARevisionKeepTheirPageOnlyOverAPassingFailure() {
        val config = "/api/v1/config"
        val overview = ConfigOverviewViewModel(honk, reads = Dispatchers.Unconfined).also { it.retry() }
        val revision = ConfigRevisionViewModel(honk, RvSampleConfig.HEAD.toLong(), reads = Dispatchers.Unconfined)
        val read = checkNotNull(overview.uiState.value.value)
        val view = checkNotNull(revision.uiState.value.value)
        honk.on("GET", config, 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        honk.on("GET", "/api/v1/x-honk/config/revisions", 500, """{"error":{"code":"internal","message":"m","details":null},"request_id":"r1"}""")
        overview.retry()
        revision.retry()
        assertEquals(ConfigRead(read, ErrorCode.Busy), overview.uiState.value)
        assertEquals(ConfigRead(view, ErrorCode.Internal), revision.uiState.value)
        honk.on("GET", config, 404, NOT_FOUND)
        honk.on("GET", "/api/v1/x-honk/config/revisions", 404, NOT_FOUND)
        overview.retry()
        revision.retry()
        assertEquals(ConfigRead<RvConfigState>(failure = ErrorCode.NotFound), overview.uiState.value)
        assertEquals(ConfigRead<RvRevisionView>(failure = ErrorCode.NotFound), revision.uiState.value)
    }

    @Test
    fun restoringAfterTheHeadChangedShowsAConflict() {
        val path = "/api/v1/x-honk/config/revisions/8/activate"
        val vm = ConfigRevisionViewModel(honk, 8, reads = Dispatchers.Unconfined)
        val view = checkNotNull(vm.uiState.value.value)
        honk.on("POST", path, 412, HonkFixtures.body("errors/stale-revision"))

        vm.restore()

        assertEquals("\"${RvSampleConfig.HEAD}\"", honk.calls.single { it.method == "POST" && it.path == path }.headers["If-Match"])
        assertEquals(ErrorCode.Conflict, vm.restoreFailure.value)
        assertEquals(false, vm.restored.value)
        assertEquals(ConfigRead(view), vm.uiState.value)
    }

    /**
     * A revision's 還原 that failed and its page's read that failed keep their own failure: the restore's for 還原失敗 and
     * its action, the read's for the note and 重試, so a read failing after 還原's 重試 is not 還原失敗.
     */
    @Test
    fun aFailedRestoreAndAFailedReadOfARevisionKeepTheirOwnFailure() {
        val path = "/api/v1/x-honk/config/revisions"
        val vm = ConfigRevisionViewModel(honk, 8, reads = Dispatchers.Unconfined)
        val view = checkNotNull(vm.uiState.value.value)
        honk.on("POST", "$path/8/activate", 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        vm.restore()
        assertEquals(ErrorCode.Busy, vm.restoreFailure.value)
        assertEquals(ConfigRead(view), vm.uiState.value)
        vm.restoreSeen()
        honk.on("GET", path, 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        vm.retry()
        assertNull(vm.restoreFailure.value)
        assertEquals(ConfigRead(view, ErrorCode.Busy), vm.uiState.value)
    }

    /** A rename honk took whose read again failed is the read's failure, over the page read before, not the rename's. */
    @Test
    fun aRenameThatLandedAndARereadThatFailedIsAReadFailure() {
        val path = "/api/v1/x-honk/config/revisions"
        val history = ConfigHistoryViewModel(honk, reads = Dispatchers.Unconfined).also { it.retry() }
        val revision = ConfigRevisionViewModel(honk, 8, reads = Dispatchers.Unconfined)
        val list = checkNotNull(history.uiState.value.value)
        val view = checkNotNull(revision.uiState.value.value)
        honk.on("PATCH", "$path/8", 200, "{}")
        honk.on("GET", path, 503, dev.doona.android.honk.HonkFixtures.body("errors/temporarily-unavailable"))
        history.rename(8, "回家前")
        revision.rename(8, "回家前")
        assertNull(history.renameFailure.value)
        assertNull(revision.renameFailure.value)
        assertEquals(ConfigRead(list, ErrorCode.Busy), history.uiState.value)
        assertEquals(ConfigRead(view, ErrorCode.Busy), revision.uiState.value)
    }

    private companion object {
        const val NOT_FOUND = """{"error":{"code":"resource_not_found","message":"m","details":null},"request_id":"r1"}"""
    }
}
