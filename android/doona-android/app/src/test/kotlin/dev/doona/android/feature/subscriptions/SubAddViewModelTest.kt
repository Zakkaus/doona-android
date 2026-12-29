package dev.doona.android.feature.subscriptions

import androidx.lifecycle.ViewModelStore
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.localnetwork.LocalNetworkPrompt
import dev.doona.android.honk.DAE_DEFAULT_INTERVAL
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 新增訂閱 adding to honk, which answers each add with the provider or with one of its refusals. */
@OptIn(ExperimentalCoroutinesApi::class)
class SubAddViewModelTest {
    private val honk = FakeHonk().apply {
        on("GET", "/api/v1/capabilities", 200, HonkFixtures.body("capabilities/available"))
        provide()
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** The clipboard: whether it may hold a link, and how often its content was read. */
    private class Clip(var hasLink: Boolean = true, val content: String? = LINK) : ClipboardLinks {
        var reads = 0

        override fun mayHoldLink() = hasLink

        override fun link(): String? {
            reads++
            return content
        }
    }

    /** A page over [imports], collected as the page collects it. */
    private fun TestScope.page(imports: SubscriptionImports = imports(), clip: ClipboardLinks = Clip()) =
        SubAddViewModel(honk, imports, clip, lanAsking = flowOf(false), io = UnconfinedTestDispatcher(testScheduler)).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    /**
     * The app's import holder, asking [access] before it adds a link on the local network; on a [slow] dispatcher an
     * add runs only once the test lets the clock run.
     */
    private fun TestScope.imports(slow: Boolean = false, access: LocalNetworkAccess = LocalNetworkAccess { true }) = SubscriptionImports(
        honk,
        access,
        CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler)),
        if (slow) StandardTestDispatcher(testScheduler) else UnconfinedTestDispatcher(testScheduler),
    )

    private fun SubAddViewModel.type(link: String = LINK) = edit(uiState.value.copy(link = link))

    private fun adds() = honk.calls.filter { it.method == "POST" && it.path == "/api/v1/providers" }

    /** The last add's request [field]. */
    private fun sent(field: String) = Json.parseToJsonElement(adds().last().body!!).jsonObject[field]?.jsonPrimitive?.content

    @Test
    fun `public HTTP waits for confirmation before adding`() = runTest {
        val url = "HTTP://sub.example/api?token=1"
        val vm = page()
        vm.type(url)
        vm.import()
        assertTrue(vm.uiState.value.confirmHttp)
        assertTrue(adds().isEmpty())

        vm.confirmHttp()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.confirmHttp)
        assertEquals(url, sent("url"))
        assertTrue(vm.uiState.value.phase is RvAddPhase.Done)
    }

    @Test
    fun `cancelling or replacing the link does not approve a public HTTP download`() = runTest {
        val vm = page()
        vm.type("http://sub.example/one")
        vm.import()
        vm.dismissHttp()
        assertFalse(vm.uiState.value.confirmHttp)
        vm.confirmHttp()
        assertTrue(adds().isEmpty())

        vm.import()
        vm.prefill(IncomingImport.Subscription("http://sub.example/two"))
        assertFalse(vm.uiState.value.confirmHttp)
        vm.confirmHttp()
        assertTrue(adds().isEmpty())
    }

    @Test
    fun `LAN HTTP and public HTTPS start without confirmation`() = runTest {
        for (url in listOf(LAN_LINK, LINK)) {
            honk.provide(url)
            val vm = page()
            vm.type(url)
            vm.import()
            advanceUntilIdle()
            assertFalse(url, vm.uiState.value.confirmHttp)
            assertEquals(url, sent("url"))
            assertTrue(url, vm.uiState.value.phase is RvAddPhase.Done)
        }
    }

    @Test
    fun `the chosen update interval is sent with the add, in place of the default`() = runTest {
        val vm = page()
        assertEquals(DAE_DEFAULT_INTERVAL, vm.uiState.value.defaultInterval)
        assertTrue(vm.uiState.value.intervalOffered)
        vm.type()
        vm.edit(vm.uiState.value.copy(interval = 21_600))
        vm.import()
        assertEquals("21600", sent("update_interval"))
    }

    @Test
    fun `an import outlives its page and the next page follows it with what was typed`() = runTest {
        val imports = imports(slow = true)
        page(imports).apply {
            type()
            edit(uiState.value.copy(name = "Harbor", userAgent = "clash.meta"))
            import()
            assertEquals(RvAddPhase.Importing(null, null), uiState.value.phase)
        }
        // The first page is gone; a new one opens while the add still runs.
        val again = page(imports)
        assertEquals(RvAddPhase.Importing(null, null), again.uiState.value.phase)
        assertEquals(Triple(LINK, "Harbor", "clash.meta"), again.uiState.value.let { Triple(it.link, it.name, it.userAgent) })
        again.import()
        advanceUntilIdle()
        assertEquals("a second import does not start while one runs", 1, adds().size)
        val done = again.uiState.value.phase as RvAddPhase.Done
        assertEquals("Harbor", done.sub.name)
        assertEquals(listOf("Harbor", "subscription", LINK, "clash.meta"), listOf("name", "kind", "url", "user_agent").map(::sent))
    }

    @Test
    fun `a link added with no name is named by its host, as honk requires a name`() = runTest {
        page().apply {
            type()
            import()
        }
        assertEquals("sub.example", sent("name"))
        assertEquals(null, sent("user_agent"))
    }

    @Test
    fun `an import that ended well while no page showed it leaves the next page empty`() = runTest {
        val imports = imports()
        page(imports).apply {
            type()
            import()
        }
        advanceUntilIdle()
        val again = page(imports)
        assertEquals(RvAddState(clipboardHasLink = true), again.uiState.value)
    }

    @Test
    fun `an import whose failure was seen leaves the next page empty and its subscription listed`() = runTest {
        honk.on("GET", "/api/v1/providers/s9", 200, honk.provide().toString())
        honk.on("POST", "/api/v1/providers/s9/refresh", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        val imports = imports()
        val failed = page(imports).apply {
            type()
            import()
        }
        advanceUntilIdle()
        assertTrue(failed.uiState.value.phase is RvAddPhase.Failed)
        assertEquals(LINK, failed.uiState.value.link)
        ViewModelStore().apply { put("page", failed) }.clear()

        val again = page(imports)
        assertEquals(RvAddState(clipboardHasLink = true), again.uiState.value)
        again.type("https://sub.other.example/sub")
        again.import()
        advanceUntilIdle()
        assertTrue(honk.calls.none { it.method == "DELETE" })
    }

    @Test
    fun `a link already added is the link's error, left behind once the link changes`() = runTest {
        honk.on("GET", "/api/v1/providers", 200, HonkFixtures.body("providers/rv-sample"))
        honk.on("POST", "/api/v1/providers", 422, CONFLICT)
        val vm = page()
        vm.type("https://sub.harbor-cloud.example/sub")
        vm.edit(vm.uiState.value.copy(name = "Other"))
        vm.import()
        advanceUntilIdle()
        assertTrue((vm.uiState.value.phase as RvAddPhase.Failed).linkTaken)
        vm.edit(vm.uiState.value.copy(link = "https://sub.other.example/sub"))
        assertEquals(RvAddPhase.Editing, vm.uiState.value.phase)
    }

    @Test
    fun `a name in use is the name's error, left behind once the name changes`() = runTest {
        honk.on("GET", "/api/v1/providers", 200, HonkFixtures.body("providers/rv-sample"))
        honk.on("POST", "/api/v1/providers", 409, CONFLICT)
        val vm = page()
        vm.type()
        vm.edit(vm.uiState.value.copy(name = "Harbor Cloud"))
        vm.import()
        advanceUntilIdle()
        assertTrue((vm.uiState.value.phase as RvAddPhase.Failed).nameTaken)
        vm.edit(vm.uiState.value.copy(name = "Harbor Cloud 2"))
        assertEquals(RvAddPhase.Editing, vm.uiState.value.phase)
    }

    @Test
    fun `retry with clash meta edits the failed provider and refreshes its new id`() = runTest {
        val url = "http://sub.example/api?token=secret"
        val created = honk.provide(url)
        val lastError = Json.parseToJsonElement("""{"code":"fetch_failed","message":"refused","details":{"stage":"http_status_rejected","http_status":403}}""")
        val failed = JsonObject(created + ("last_error" to lastError))
        honk.on("GET", "/api/v1/providers", 200, """{"providers":[$failed],"next_cursor":null}""")
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
        val vm = page()
        vm.edit(vm.uiState.value.copy(link = url, name = "Harbor", interval = 7_200))
        vm.import()
        vm.confirmHttp()
        advanceUntilIdle()
        assertEquals(RvAddPhase.Failed(RvAddFailure.Refused(403), "s9"), vm.uiState.value.phase)
        assertEquals(null, sent("user_agent"))
        val edited = JsonObject(created + mapOf("id" to JsonPrimitive("s10"), "user_agent" to JsonPrimitive("clash.meta")))
        honk.on("PATCH", "/api/v1/x-honk/providers/s9", 200, """{"provider":$edited,"nodes_cleared":false}""")
        val result = Json.parseToJsonElement(HonkFixtures.body("operations/provider-refresh-s1")).jsonObject
        honk.on("POST", "/api/v1/providers/s10/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
        honk.on("GET", "/api/v1/operations/op-refresh", 200, JsonObject(result + ("result" to edited)).toString())

        vm.retryWithClashMeta()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.phase is RvAddPhase.Done)
        assertFalse(vm.uiState.value.confirmHttp)
        assertEquals(1, adds().size)
        assertEquals("""{"user_agent":"clash.meta"}""", honk.calls.single { it.method == "PATCH" }.body)
        assertEquals("/api/v1/providers/s10/refresh", honk.calls.last { it.method == "POST" }.path)
        assertTrue(honk.calls.none { it.method == "DELETE" })
        assertEquals("clash.meta", vm.uiState.value.userAgent)
    }

    @Test
    fun `a corrected link another subscription has leaves the failed one in place`() = runTest {
        val taken = "https://sub.other.example/sub"
        val created = honk.provide()
        val other = JsonObject(created + mapOf("id" to JsonPrimitive("s1"), "name" to JsonPrimitive("Other"), "url_redacted" to JsonPrimitive(taken)))
        honk.on("GET", "/api/v1/providers", 200, """{"providers":[$created,$other],"next_cursor":null}""")
        honk.on("POST", "/api/v1/providers/s9/refresh", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        val vm = page()
        vm.edit(vm.uiState.value.copy(link = LINK, name = "Harbor"))
        vm.import()
        advanceUntilIdle()
        honk.on("POST", "/api/v1/providers", 422, CONFLICT)
        vm.type(taken)
        vm.import()
        advanceUntilIdle()
        assertEquals("honk itself is asked", taken, sent("url"))
        assertTrue(honk.calls.none { it.method == "DELETE" })
        assertTrue((vm.uiState.value.phase as RvAddPhase.Failed).linkTaken)
    }

    @Test
    fun `a failure goes once a field changes, and its retry with it`() = runTest {
        val created = honk.provide()
        val refused = Json.parseToJsonElement("""{"code":"fetch_failed","message":"refused","details":{"stage":"http_status_rejected","http_status":403}}""")
        honk.on("GET", "/api/v1/providers", 200, """{"providers":[${JsonObject(created + ("last_error" to refused))}],"next_cursor":null}""")
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
        val vm = page()
        vm.type()
        vm.import()
        advanceUntilIdle()
        val failed = vm.uiState.value.phase
        assertEquals(RvAddPhase.Failed(RvAddFailure.Refused(403), "s9"), failed)
        vm.type("https://sub.example/other")
        assertEquals(RvAddPhase.Editing, vm.uiState.value.phase)
        vm.retryWithClashMeta()
        advanceUntilIdle()
        assertTrue(adds().size == 1 && honk.calls.none { it.method == "PATCH" || it.method == "DELETE" })
        vm.type()
        assertEquals(failed, vm.uiState.value.phase)
    }

    @Test
    fun `the refusals honk gives an add show their reasons and keep what was typed`() = runTest {
        honk.on("GET", "/api/v1/providers", 200, """{"providers":[],"next_cursor":null}""")
        val answers = listOf(
            Triple(409, CONFLICT, RvAddFailure.NotSaved(ErrorCode.Conflict)),
            Triple(413, HonkFixtures.body("errors/request-too-large"), RvAddFailure.NotSaved(ErrorCode.RequestTooLarge)),
            Triple(422, """{"error":{"code":"unsupported_value","message":"Unsupported provider value."},"request_id":"r2"}""", RvAddFailure.NotSaved(ErrorCode.InvalidArgument)),
            Triple(202, "asset_too_large", RvAddFailure.TooLarge),
            Triple(202, "parse_failed", RvAddFailure.NotSubscription),
            Triple(202, "connection_failed", RvAddFailure.Unreachable),
        )
        for ((status, body, failure) in answers) {
            if (status == 202) {
                val created = honk.provide()
                honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
                val error = Json.parseToJsonElement("""{"code":"fetch_failed","message":"Provider loading or runtime publication did not complete successfully.","details":{"stage":"$body","node":null,"group_id":null}}""")
                val failed = JsonObject(created + mapOf("status" to JsonPrimitive("error"), "last_error" to error))
                honk.on("GET", "/api/v1/providers", 200, """{"providers":[$failed],"next_cursor":null}""")
                honk.on("GET", "/api/v1/nodes", 200, HonkFixtures.emptyNodes)
            } else {
                honk.on("POST", "/api/v1/providers", status, body)
            }
            val vm = page().apply {
                type()
                import()
            }
            advanceUntilIdle()
            assertEquals("$status", RvAddPhase.Failed(failure, "s9".takeIf { status == 202 }), vm.uiState.value.phase)
            assertEquals("the fields keep what was typed", LINK, vm.uiState.value.link)
            if (status == 202) {
                val created = adds().size
                honk.provide()
                vm.import()
                advanceUntilIdle()
                assertEquals(3, (vm.uiState.value.phase as RvAddPhase.Done).sub.nodes)
                assertEquals(created, adds().size)
            }
        }
    }

    @Test
    fun `retry recreates only after a missing provider`() = runTest {
        val imports = imports()
        val request = ImportRequest(LINK, null, null)
        honk.on("POST", "/api/v1/providers/s9/refresh", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        fun submit(next: ImportRequest) {
            imports.start(next)
            advanceUntilIdle()
        }
        submit(request)
        honk.on("GET", "/api/v1/providers/s9", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        submit(request.copy())
        assertEquals("a provider honk may still have is not added again", 1, adds().size)
        honk.on("GET", "/api/v1/providers/s9", 404, """{"error":{"code":"resource_not_found","message":"Provider was not found."},"request_id":"r1"}""")
        submit(request.copy())
        assertEquals(2, adds().size)
        honk.on("POST", "/api/v1/providers/s9/refresh", 404, """{"error":{"code":"resource_not_found","message":"Provider was not found."},"request_id":"r1"}""")
        submit(request)
        assertEquals(null, imports.state.value.providerId)
    }

    @Test
    fun `a corrected link can reuse the name of its failed provider`() = runTest {
        for (name in listOf(null, "Harbor")) {
            val catalog = ProvidersHonk()
            val writes = mutableListOf<String>()
            val api = object : NativeApi by catalog {
                override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse =
                    if (method == "GET" && path == "/api/v1/operations/op-p1") {
                        NativeResponse(200, HonkFixtures.body("operations/provider-refresh-failed").replace("op-refresh", "op-p1"))
                    } else {
                        if (method != "GET") writes += "$method $path"
                        catalog.call(method, path, body, headers)
                    }
            }
            val imports = SubscriptionImports(api, LocalNetworkAccess { true }, backgroundScope, StandardTestDispatcher(testScheduler))
            val request = ImportRequest(LINK, name, null)
            imports.start(request)
            testScheduler.runCurrent()
            assertEquals(ErrorCode.FetchFailed, imports.state.value.error)

            val corrected = "https://sub.example/fixed"
            imports.start(request.copy(url = corrected))
            testScheduler.runCurrent()
            assertEquals(name ?: "sub.example", imports.state.value.added?.name)
            assertEquals(JsonPrimitive(corrected), catalog.providers.values.single()["url_redacted"])
            assertEquals(
                "the failed one is deleted once honk has the new one",
                listOf("POST /api/v1/providers", "DELETE /api/v1/providers/p1", "PATCH /api/v1/x-honk/providers/p2", "POST /api/v1/providers/p2/refresh"),
                writes.drop(2),
            )
        }
    }

    @Test
    fun `a provider that fetched after its import failed is not removed, and the failure is forgotten`() = runTest {
        val imports = imports()
        honk.on("POST", "/api/v1/providers/s9/refresh", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        // honk lists s9 as fetched, as after 更新 on 訂閱.
        imports.start(ImportRequest(LINK, "Harbor", null))
        advanceUntilIdle()
        imports.start(ImportRequest(LINK, "Other", null))
        advanceUntilIdle()
        assertEquals(0, honk.calls.count { it.method == "DELETE" })
        assertEquals("s9", imports.state.value.providerId)
        val again = page(imports)
        advanceUntilIdle()
        assertEquals(RvAddState(clipboardHasLink = true), again.uiState.value)
        assertEquals(null, imports.state.value.providerId)
    }

    @Test
    fun `a first fetch honk published while degraded adds the subscription, which a changed link keeps`() = runTest {
        val imports = imports()
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-degraded"))
        val vm = page(imports).apply {
            type()
            import()
        }
        advanceUntilIdle()
        val done = vm.uiState.value.phase as RvAddPhase.Done
        assertTrue(done.degraded)
        assertEquals("the count is read again", 3, done.sub.nodes)
        honk.provide()
        imports.start(ImportRequest(LINK, "Other", null))
        advanceUntilIdle()
        assertEquals(0, honk.calls.count { it.method == "DELETE" })
    }

    @Test
    fun `a create whose answer was lost is found by its name, not sent again`() = runTest {
        val imports = imports()
        val request = ImportRequest(LINK, "Harbor", null)
        honk.on("POST", "/api/v1/providers", 202, HonkFixtures.body("operations/provider-create-accepted"))
        honk.on("GET", "/api/v1/operations/op-create", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        honk.on("GET", "/api/v1/providers", 200, """{"providers":[],"next_cursor":null}""")
        imports.start(request)
        advanceUntilIdle()
        assertEquals(ErrorCode.Unconfirmed, imports.state.value.error)
        honk.provide()
        imports.start(request.copy())
        advanceUntilIdle()
        assertEquals(1, adds().size)
        assertEquals("s9", imports.state.value.added?.id)
    }

    @Test
    fun `retry imports again and a success ends with what came in`() = runTest {
        honk.on("POST", "/api/v1/providers", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        val vm = page().apply {
            type()
            import()
        }
        assertEquals(RvAddPhase.Failed(RvAddFailure.NotSaved(ErrorCode.Busy)), vm.uiState.value.phase)
        honk.provide()
        vm.import()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.phase is RvAddPhase.Done)
        assertEquals(2, adds().size)
    }

    @Test
    fun `nothing is imported while the link, the name or the User-Agent is not valid`() = runTest {
        val vm = page()
        vm.type("ftp://x.example/s")
        vm.import()
        vm.type()
        vm.edit(vm.uiState.value.copy(name = "a".repeat(65)))
        vm.import()
        vm.edit(vm.uiState.value.copy(name = "", userAgent = "a\nb"))
        vm.import()
        assertEquals(0, adds().size)
    }

    @Test
    fun `the clipboard is read only when its row is tapped`() = runTest {
        val clip = Clip()
        val vm = page(clip = clip)
        vm.refreshClipboard()
        assertTrue(vm.uiState.value.clipboardHasLink)
        assertEquals(0, clip.reads)
        vm.paste()
        assertEquals(1, clip.reads)
        assertEquals(LINK, vm.uiState.value.link)
    }

    @Test
    fun `a clipboard without a link hides its row when tapped`() = runTest {
        val clip = Clip(content = null)
        val vm = page(clip = clip)
        vm.paste()
        assertEquals(RvAddState(clipboardHasLink = false), vm.uiState.value)
        clip.hasLink = false
        vm.refreshClipboard()
        assertEquals(false, vm.uiState.value.clipboardHasLink)
    }

    @Test
    fun `a link on the local network asks for access first and is added once it is allowed`() = runTest {
        var granted = false
        honk.provide(LAN_LINK)
        val access = LocalNetworkAccess { granted }
        val vm = page(imports(access = access)).apply {
            type(LAN_LINK)
            import()
        }
        assertEquals(LocalNetworkPrompt.Ask, access.prompt.value)
        assertEquals(0, adds().size)
        access.requesting()
        granted = true
        access.answered(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.phase is RvAddPhase.Done)
        assertEquals(listOf(LAN_LINK), adds().map { sent("url") })
    }

    @Test
    fun `denying local network access stops the import before any POST`() = runTest {
        val access = LocalNetworkAccess { false }
        val vm = page(imports(access = access)).apply {
            type(LAN_LINK)
            import()
        }
        access.requesting()
        access.answered(false)
        assertEquals(LocalNetworkPrompt.Denied, access.prompt.value)
        assertEquals("the import waits on the refusal", RvAddPhase.Importing(null, null), vm.uiState.value.phase)
        access.dismissed()
        assertEquals(RvAddPhase.Failed(RvAddFailure.NotSaved(ErrorCode.LocalNetwork)), vm.uiState.value.phase)
        assertEquals(0, adds().size)
    }

    @Test
    fun `only an address on the local network counts as one`() {
        val local = listOf(
            "http://192.168.1.20/sub.yaml",
            "http://10.0.0.2/s",
            "https://172.16.4.1:8443/s",
            "http://169.254.0.9/s",
            "http://100.64.1.1/s",
            "http://user@[fd00::2]:443/s",
            "http://[fe80::1]/s",
            "http://[::ffff:192.168.0.1]/s",
        )
        val elsewhere = listOf(LINK, "http://203.0.113.7/s", "http://127.0.0.1/s", "http://[2001:db8::1]/s", "http://172.32.0.1/s", "http://router.lan/s")
        local.forEach { assertTrue(it, onLocalNetwork(it)) }
        elsewhere.forEach { assertFalse(it, onLocalNetwork(it)) }
    }

    @Test
    fun `what came in is counted by protocol`() = runTest {
        assertEquals(
            listOf(RvProtocolCount("VLESS", 2), RvProtocolCount("Trojan", 1), RvProtocolCount("MyStErY", 1), RvProtocolCount("SOCKS5", 1)),
            rvProtocolCounts(listOf("trojan", "vless", "MyStErY", "vless", "socks5")),
        )
    }

    /**
     * The done card counts every node honk holds from the new provider, those no group lists included (a user's own
     * groups need not name them).
     */
    @Test
    fun `the done card counts the nodes honk holds of the new provider`() = runTest {
        val nodes = listOf(node("a", "s9", "vless"), node("b", "s1", "shadowsocks"), node("c", "s9", "trojan"), node("d", null, "shadowsocks"), node("e", "s9", "vless"))
        honk.on("GET", "/api/v1/nodes", 200, """{"observed_at":"2026-11-22T06:00:00Z","nodes":[${nodes.joinToString(",")}],"next_cursor":null}""")
        val vm = page()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.protocols.collect {} }
        vm.type()
        vm.import()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.phase is RvAddPhase.Done)
        assertEquals(listOf(RvProtocolCount("VLESS", 2), RvProtocolCount("Trojan", 1)), vm.protocols.value)
    }

    private companion object {
        const val LINK = "https://sub.example/api?token=1"
        const val LAN_LINK = "http://192.168.1.20/sub.yaml"
        const val CONFLICT = """{"error":{"code":"state_conflict","message":"The request conflicts with the current state."},"request_id":"r1"}"""

        fun FakeHonk.provide(url: String = LINK): JsonObject {
            val created = Json.parseToJsonElement("""{"id":"s9","name":"Harbor","kind":"subscription","url_redacted":"$url","node_count":0,"updated_at":null,"expires_at":null,"traffic":null,"status":"stale","last_error":null,"download":{"route":"direct","group_id":null}}""").jsonObject
            val result = JsonObject(created + mapOf("node_count" to JsonPrimitive(3), "status" to JsonPrimitive("ok"), "updated_at" to JsonPrimitive("2026-11-22T06:00:00Z")))
            val operation = Json.parseToJsonElement(HonkFixtures.body("operations/provider-refresh-s1")).jsonObject
            on("POST", "/api/v1/providers", 201, created.toString())
            on("POST", "/api/v1/providers/s9/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
            on("GET", "/api/v1/operations/op-refresh", 200, JsonObject(operation + ("result" to result)).toString())
            on("GET", "/api/v1/providers", 200, """{"providers":[$result],"next_cursor":null}""")
            val nodes = (1..3).joinToString(",") { node("n$it", "s9", "vless") }
            on("GET", "/api/v1/nodes", 200, """{"observed_at":"2026-11-22T06:00:00Z","nodes":[$nodes],"next_cursor":null}""")
            return created
        }

        fun node(id: String, provider: String?, protocol: String) =
            """{"id":"$id","name":"$id","protocol":"$protocol","stream_transport":"tcp","subscription_tag":null,"provider_id":${provider?.let { "\"$it\"" }},"group_ids":[],"health":[]}"""
    }
}
