package dev.doona.android.feature.subscriptions

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.localnetwork.LocalNetworkPrompt
import dev.doona.android.honk.HonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A subscription's update from its page when the local network's permission is in the way, on [SubDetailViewModelTest]'s profile. */
@OptIn(ExperimentalCoroutinesApi::class)
class SubDetailLocalNetworkTest {
    private val honk = HonkFixtures.rvSample().apply {
        on("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample"))
        on("PUT", "/api/v1/config/sources/source-main", 202, HonkFixtures.body("config-replace/queued"))
        on("GET", "/api/v1/operations/op-config-01", 200, HonkFixtures.body("operations/reload-complete"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an update of a subscription fetched straight from the local network waits for access, and runs once`() = runTest {
        honk.on("GET", "/api/v1/providers/s1", 200, lanProvider("direct"))
        honk.on("POST", "/api/v1/providers/s1/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-s1"))
        var granted = false
        val access = LocalNetworkAccess { granted }
        val vm = SubDetailViewModel(honk, "s1", io = UnconfinedTestDispatcher(testScheduler), localNetwork = access).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }
        vm.update()
        vm.update()
        assertEquals(LocalNetworkPrompt.Ask, access.prompt.value)
        assertTrue(vm.uiState.value.updating)
        access.requesting()
        granted = true
        access.answered(true)
        advanceUntilIdle()
        assertEquals("the second tap waited on the first", 1, refreshes())
        assertFalse(vm.uiState.value.updating)

        granted = false
        vm.update()
        access.requesting()
        access.answered(false)
        access.dismissed()
        advanceUntilIdle()
        assertEquals(RvSubDetailFailure.Update(ErrorCode.LocalNetwork), vm.uiState.value.sheet.failed)
        assertEquals("refused: honk is not asked", 1, refreshes())
    }

    @Test
    fun `an update whose connection to the local network got no answer asks, and only it runs again once allowed`() = runTest {
        val error = """{"code":"fetch_failed","message":"The subscription could not be fetched.","details":{"stage":"connection_failed","node":null,"group_id":null}}"""
        honk.on("GET", "/api/v1/providers/s1", 200, lanProvider("routing", error))
        honk.on("POST", "/api/v1/providers/s1/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
        var granted = false
        val access = LocalNetworkAccess { granted }
        val vm = SubDetailViewModel(honk, "s1", io = UnconfinedTestDispatcher(testScheduler), localNetwork = access).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }
        vm.update()
        advanceUntilIdle()
        assertEquals("a route honk chose is judged after the fetch", 1, refreshes())
        assertEquals(LocalNetworkPrompt.Ask, access.prompt.value)
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-s1"))
        access.requesting()
        granted = true
        access.answered(true)
        advanceUntilIdle()
        assertEquals(2, refreshes())
        assertNull(vm.uiState.value.sheet.failed)

        granted = false
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
        vm.update()
        advanceUntilIdle()
        assertEquals("the fetch failed before anything is asked", LocalNetworkPrompt.Ask, access.prompt.value)
        access.requesting()
        access.answered(false)
        access.dismissed()
        advanceUntilIdle()
        assertEquals(RvSubDetailFailure.Update(ErrorCode.LocalNetwork), vm.uiState.value.sheet.failed)
        assertEquals("refused: nothing runs again", 3, refreshes())
    }

    @Test
    fun `a failed fetch whose socket error honk reports is judged by it, not by the link's host`() = runTest {
        honk.on("POST", "/api/v1/providers/s1/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
        val access = LocalNetworkAccess { false }
        val vm = SubDetailViewModel(honk, "s1", io = UnconfinedTestDispatcher(testScheduler), localNetwork = access).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }
        for ((osError, prompt) in listOf("network_unreachable" to null, "permission_denied" to LocalNetworkPrompt.Ask)) {
            val details = """{"stage":"connection_failed","socket_error":{"dialed_ip":"192.168.1.20","os_error":"$osError"}}"""
            honk.on("GET", "/api/v1/providers/s1", 200, lanProvider("routing", """{"code":"fetch_failed","message":"The subscription could not be fetched.","details":$details}"""))
            vm.update()
            advanceUntilIdle()
            assertEquals(osError, prompt, access.prompt.value)
        }
    }

    @Test
    fun `a subscription fetched through a group is honk's to dial, with nothing asked`() = runTest {
        honk.on("GET", "/api/v1/providers/s1", 200, lanProvider("group"))
        honk.on("POST", "/api/v1/providers/s1/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
        honk.on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-s1"))
        val access = LocalNetworkAccess { false }
        val vm = SubDetailViewModel(honk, "s1", io = UnconfinedTestDispatcher(testScheduler), localNetwork = access)
        vm.update()
        advanceUntilIdle()
        assertNull(access.prompt.value)
        assertEquals(1, refreshes())
    }

    private fun refreshes() = honk.calls.count { it.method == "POST" && it.path == "/api/v1/providers/s1/refresh" }
}

/** Harbor Cloud on a LAN address, fetched by [route], with [lastError] from its last fetch. */
internal fun lanProvider(route: String, lastError: String = "null") = """{"id":"s1","name":"Harbor Cloud","kind":"subscription","url_redacted":"http://192.168.1.20/sub",""" +
    """"node_count":32,"updated_at":null,"expires_at":null,"traffic":null,"status":"ok","last_error":$lastError,""" +
    """"download":{"route":"$route","group_id":${if (route == "group") "\"g-Proxy\"" else "null"}},""" +
    """"source":${Json.parseToJsonElement(HonkFixtures.body("providers/rv-sample")).jsonObject.getValue("providers").jsonArray[1].jsonObject.getValue("source")}}"""
