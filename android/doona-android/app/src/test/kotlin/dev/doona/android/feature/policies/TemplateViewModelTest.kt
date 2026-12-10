@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.doona.android.feature.policies

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.feature.model.rvTemplate
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeResponse
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** 範本 and its review on honk serving the RV sample ([PolicyHonkFixtures]). */
class TemplateViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `範本 lists doona's templates, marks the one honk runs, and a failed read says so until 重試`() = runTest {
        val honk = PolicyHonkFixtures.rvSample().apply { on("GET", "/api/v1/config", 503, HonkFixtures.body("errors/snapshot-unavailable")) }
        val vm = TemplateViewModel(honk, io = UnconfinedTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertEquals(ErrorCode.ReadFailed, vm.uiState.value.failure)
        assertNull(vm.uiState.value.templates)

        honk.on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample"))
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.uiState.value.failure)
        assertEquals(RvRuleSource.Template(rvTemplate("cn-direct")), vm.uiState.value.source)
        assertEquals(HonkTemplates.ids.map { rvTemplate(it) }, vm.uiState.value.templates)
    }

    @Test
    fun `without a GeoSite file honk loaded, every template that reads GeoSite needs one`() = runTest {
        val honk = PolicyHonkFixtures.handWritten().apply { on("GET", "/api/v1/geodata", 404, """{"error":{"code":"capability_not_supported","message":"Unavailable"},"request_id":"geo"}""") }
        val vm = TemplateViewModel(honk, io = UnconfinedTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertEquals(RvRuleSource.File, vm.uiState.value.source)
        assertEquals(HonkTemplates.ids.map { rvTemplate(it, needsGeosite = true) }, vm.uiState.value.templates)
    }

    @Test
    fun `套用 writes the template into the routing's file, waits for honk, then leaves, and a stale file stays failed until 套用 succeeds`() = runTest {
        val honk = PolicyHonkFixtures.handWritten().apply {
            val profile = Json.parseToJsonElement(HonkFixtures.body("config/rv-sample-hand")).jsonObject
            val main = profile.getValue("sources").jsonArray.single().jsonObject
            val content = main.getValue("content").jsonPrimitive.content + "\ninclude { apple.dae }\n"
            val include = Json.parseToJsonElement(
                """{"id":"source-apple","path":"apple.dae","kind":"include","content_sha256":"962e34f9477c7cbca6c8c164dcebc5c5902061c8c2a52f5b1c9cfab8876105a9","writable":true,"loaded_at":"2026-08-15T09:30:00Z","content":"group { apple { policy: fixed(0) } }\n","line_count":1}""",
            )
            val sources = JsonArray(listOf(JsonObject(main + ("content" to JsonPrimitive(content))), include))
            on("GET", "/api/v1/config", 200, JsonObject(profile + ("sources" to sources)).toString())
            on("GET", "/api/v1/groups", 200, PolicyHonkFixtures.handGroups("apple"))
            on("PUT", "/api/v1/config/sources/source-main", 412, HonkFixtures.body("errors/stale-revision"))
            on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        }
        val vm = TemplateImpactViewModel(honk, "services", io = UnconfinedTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertEquals(RvRuleSource.File, vm.uiState.value.impact?.from)
        val reads = honk.calls.count { it.path == "/api/v1/config" }
        var left = 0
        vm.apply { left++ }
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
        assertEquals(0, left)

        honk.on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        assertEquals(reads, honk.calls.count { it.path == "/api/v1/config" })
        vm.apply { left++ }
        advanceUntilIdle()
        assertEquals(2, honk.calls.count { it.method == "PUT" })
        assertNull(vm.uiState.value.failure)
        assertEquals(1, left)
        val put = honk.calls.last { it.method == "PUT" }
        assertEquals("\"${config(honk).main.sha256}\"", put.headers["If-Match"])
        val written = Json.parseToJsonElement(put.body!!).jsonObject.getValue("content").jsonPrimitive.content
        assertEquals(false, written.lines().any { it.trim() == "apple {" })
        assertEquals(true, written.lines().any { it.trim() == "telegram {" })
    }

    @Test
    fun `a failed validation request invalidates the previous review until a successful check`() = runTest {
        val honk = PolicyHonkFixtures.handWritten().apply {
            on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
            on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        }
        val vm = TemplateImpactViewModel(honk, "services", io = UnconfinedTestDispatcher(testScheduler))
        honk.on("POST", "/api/v1/config/validate", 503, HonkFixtures.body("errors/temporarily-unavailable"))
        vm.load()
        advanceUntilIdle()
        var applied = 0
        vm.apply { applied++ }
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
        assertEquals(0, honk.calls.count { it.method == "PUT" })
        assertEquals(0, applied)

        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/rv-sample-hand"))
        vm.load()
        advanceUntilIdle()
        vm.apply { applied++ }
        advanceUntilIdle()
        assertEquals(1, honk.calls.count { it.method == "PUT" })
        assertEquals(1, applied)
    }

    @Test
    fun `an older successful validation cannot supersede a failed retry`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val honk = PolicyHonkFixtures.handWritten()
        val validate = "/api/v1/config/validate"
        lateinit var vm: TemplateImpactViewModel
        val api = object : NativeApi by honk {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse {
                val response = honk.call(method, path, body, headers)
                if (method == "POST" && path == validate && response.status == 200) {
                    honk.on("POST", validate, 503, HonkFixtures.body("errors/temporarily-unavailable"))
                    vm.load()
                    runCurrent()
                    assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
                }
                return response
            }
        }
        vm = TemplateImpactViewModel(api, "services", io = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
        assertEquals(false, vm.uiState.value.valid)
    }

    @Test
    fun `套用 writes nothing honk's check refuses, and a second file refused puts the first back`() = runTest {
        val ads = "qname(geosite:category-ads-all) -> reject"
        val honk = PolicyHonkFixtures.rvSample().apply {
            on("GET", "/api/v1/config", 200, PolicyHonkFixtures.namedGroups(include = ads))
            on(
                "GET",
                "/api/v1/dns/rules",
                200,
                """{"generation_id":"generation-42","request":[{"rule_id":"dns_request:0","index":0,"expression":"$ads","action":"reject","upstream":null,"source":{"file":"extra.dae","source_id":"source-extra","line":1,"column":1},"kind":"rule"}],"response":[]}""",
            )
            on("POST", "/api/v1/config/validate", 200, """{"valid":false,"diagnostics":[]}""")
            on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
            on("PUT", "/api/v1/config/sources/source-extra", 412, HonkFixtures.body("errors/stale-revision"))
            on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        }
        val vm = TemplateImpactViewModel(honk, "services", io = UnconfinedTestDispatcher(testScheduler), options = TemplateOptions(blockAds = false, blockQuic = false))
        advanceUntilIdle()
        vm.apply {}
        advanceUntilIdle()
        assertEquals(ErrorCode.InvalidArgument, vm.uiState.value.failure)
        assertEquals(0, honk.calls.count { it.method == "PUT" })

        honk.on("POST", "/api/v1/config/validate", 200, HonkFixtures.body("config-validate/rv-sample-hand"))
        vm.load()
        advanceUntilIdle()
        val (main, written) = vm.uiState.value.edits.first()
        // honk holds the first file's new text when the second is refused.
        honk.on("GET", "/api/v1/config", 200, PolicyHonkFixtures.namedGroups(edit = { written }, include = ads))
        vm.apply {}
        advanceUntilIdle()
        assertEquals(ErrorCode.Busy, vm.uiState.value.failure)
        val puts = honk.calls.filter { it.method == "PUT" }
        assertEquals(listOf("source-main", "source-extra", "source-main"), puts.map { it.path.substringAfterLast('/') })
        assertEquals(main.content, Json.parseToJsonElement(puts.last().body!!).jsonObject.getValue("content").jsonPrimitive.content)
    }

    @Test
    fun `套用 does nothing before the review is read`() = runTest {
        val honk = PolicyHonkFixtures.handWritten()
        honk.on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        honk.on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
        val vm = TemplateImpactViewModel(honk, "services", io = StandardTestDispatcher(testScheduler))
        vm.apply {}
        assertEquals(emptyList<String>(), honk.calls.filter { it.method == "PUT" }.map { it.path })
        assertNull(vm.uiState.value.impact)
        advanceUntilIdle()
        vm.apply {}
        assertEquals(true, vm.uiState.value.applying)
        vm.apply {}
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.applying)
        assertNull(vm.uiState.value.failure)
        assertEquals(1, honk.calls.count { it.method == "PUT" })
    }

    private fun config(honk: FakeHonk) = NativeConfig(honk).config()
}
