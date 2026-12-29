package dev.doona.android.feature.nodes

import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.SelectionNetwork
import kotlinx.coroutines.CoroutineDispatcher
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Picks over 活動 while honk runs in Global mode, on the RV sample. */
@OptIn(ExperimentalCoroutinesApi::class)
class NodesGlobalPickTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.collected(api: FakeHonk, io: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler)) =
        NodesViewModel(api, io, CoreNodePlaces, clock = { 0L }).also { vm ->
            vm.load()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ui.collect {} }
        }

    @Test
    fun aPickOver活動InGlobalModePinsGlobalAndLeavesTheMainGroupsChoice() = runTest {
        val global = HonkFixtures.body("runtime-mode/rv-sample-global")
        val api = HonkFixtures.rvSample().apply {
            on("GET", HonkFixtures.MODE_PATH, 200, global)
            on("PUT", HonkFixtures.MODE_PATH, 200, global)
        }
        val vm = collected(api)
        var picked = 0
        vm.pickInMode(TOKYO, SelectionNetwork.Both) { picked++ }
        val put = api.calls.single { it.method == "PUT" }
        assertEquals(HonkFixtures.MODE_PATH, put.path)
        assertEquals("""{"mode":"global","target":{"kind":"node","id":"$TOKYO"}}""", put.body)
        assertEquals(1, picked)
    }

    @Test
    fun aPickOver活動WritesNothingWhileTheModeIsUnread() = runTest {
        val api = HonkFixtures.rvSample().apply {
            on("GET", HonkFixtures.MODE_PATH, 503, ERROR)
            on("PUT", "/api/v1/groups/g-Proxy/selection", 200, HonkFixtures.SELECTED)
        }
        val vm = collected(api)
        vm.pickInMode(TOKYO, SelectionNetwork.Both) {}
        assertTrue(api.calls.none { it.method == "PUT" })
        assertEquals(NodesAction.Read, vm.ui.value.failure?.action)
    }

    @Test
    fun aRetriedGlobalPickDoesNotSwitchHonkBackToGlobal() = runTest {
        val api = HonkFixtures.rvSample().apply {
            on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global"))
            on("PUT", HonkFixtures.MODE_PATH, 409, ERROR)
        }
        val vm = collected(api)
        var picked = 0
        vm.pickInMode(TOKYO, SelectionNetwork.Both) { picked++ }
        api.on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rule"))
        vm.retry(onPicked = { picked++ })
        assertEquals("the first attempt's alone", 1, api.calls.count { it.method == "PUT" })
        assertEquals(0, picked)
    }

    @Test
    fun oneGlobalPickIsWrittenAtATimeAndNoneForTheCurrentPin() = runTest {
        val global = HonkFixtures.body("runtime-mode/rv-sample-global")
        val api = HonkFixtures.rvSample().apply {
            on("GET", HonkFixtures.MODE_PATH, 200, global)
            on("PUT", HonkFixtures.MODE_PATH, 200, global)
        }
        val vm = collected(api, io = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        var picked = 0
        vm.pickInMode("g-Proxy", SelectionNetwork.Both) { picked++ }
        advanceUntilIdle()
        assertTrue("already the pin", api.calls.none { it.method == "PUT" })
        assertEquals(1, picked)
        vm.pickInMode(TOKYO, SelectionNetwork.Both) {}
        vm.pickInMode(HK2, SelectionNetwork.Both) {}
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it.method == "PUT" })
    }

    @Test
    fun aGlobalPickWrittenAfterItsPickerClosedRunsNoCallbackOfIt() = runTest {
        val global = HonkFixtures.body("runtime-mode/rv-sample-global")
        val api = HonkFixtures.rvSample().apply {
            on("GET", HonkFixtures.MODE_PATH, 200, global)
            on("PUT", HonkFixtures.MODE_PATH, 200, global)
        }
        val vm = collected(api, io = StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        var picked = 0
        vm.pickInMode(TOKYO, SelectionNetwork.Both) { picked++ }
        vm.endGlobalPick()
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it.method == "PUT" })
        assertEquals(0, picked)
    }

    @Test
    fun aPinToAGroupOutsideTheMainOneMarksTheNodeItResolvesTo() = runTest {
        val api = HonkFixtures.rvSample().apply {
            on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global"))
            // A fallback that goes direct: no main group, so the pinned one is outside it.
            on("GET", "/api/v1/rules", 200, """{"generation_id":"1","rules":[],"fallback":{"outbound":"direct","source":null}}""")
        }
        assertEquals(setOf(HK2), collected(api).ui.value.state.picking.current)
    }

    private companion object {
        const val HK2 = "n-0001938f00000000"
        const val TOKYO = "n-00019bab00000000"
        const val ERROR = """{"error":{"code":"conflict","message":"The request conflicts with the current state."},"request_id":"request-1"}"""
    }
}
