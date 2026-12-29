package dev.doona.android.feature.stats

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.feature.localnetwork.LocalNetworkPrompt
import dev.doona.android.honk.ActivityHonkFixtures
import dev.doona.android.honk.ActivityHonkFixtures.empty
import dev.doona.android.honk.ActivityHonkFixtures.refusingProbes
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkExamples
import dev.doona.android.honk.HonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** 統計 over [honk], its profile read once and its page collected, as the route shows it. */
    private fun TestScope.shown(
        honk: FakeHonk = ActivityHonkFixtures.sample(),
        io: kotlinx.coroutines.CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
        access: LocalNetworkAccess = LocalNetworkAccess { true },
    ): StatsViewModel {
        val work = UnconfinedTestDispatcher(testScheduler)
        val vm = StatsViewModel(honk, clock = { SAMPLE_NOW }, zone = { ZoneOffset.UTC }, work = work, io = io, localNetwork = access)
        vm.start()
        backgroundScope.launch(work) { vm.uiState.collect {} }
        return vm
    }

    private fun FakeHonk.reads(path: String) = calls.count { it.method == "GET" && it.path == path }

    private fun FakeHonk.posts(path: String) = calls.count { it.method == "POST" && it.path == path }

    @Test
    fun `shows honk's profile once read, and while shown reads only the usage again`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        val vm = shown(honk)
        assertEquals(2, vm.uiState.value.subscriptions.size)
        assertEquals(48, vm.uiState.value.nodes.size)
        advanceTimeBy(60_000 + 1)
        assertEquals(1, honk.reads("/api/v1/providers"))
        assertEquals(1 + 12, honk.reads(ActivityHonkFixtures.USAGE_TODAY_PATH))
    }

    @Test
    fun `the split follows a download while shown`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        honk.on("GET", HonkExamples.OUTBOUNDS_PATH, UNAVAILABLE, HonkExamples.UNAVAILABLE)
        val vm = shown(honk)
        assertNull(vm.uiState.value.split)
        honk.on("GET", HonkExamples.OUTBOUNDS_PATH, OK, HonkExamples.fixture("runtime/outbounds-sample.json"))
        advanceTimeBy(StatsViewModel.USAGE_MS + 1)
        assertNotNull(vm.uiState.value.split)
    }

    @Test
    fun `refresh polling stops with the page and resumes when it starts`() = runTest {
        val path = "/api/v1/providers"
        val honk = ActivityHonkFixtures.sample().apply {
            on("GET", path, OK, HonkFixtures.body("providers/rv-sample").replace("\"refreshing\": false", "\"refreshing\": true"))
        }
        val vm = shown(honk)
        advanceTimeBy(1_001)
        assertEquals(2, honk.reads(path))

        vm.stop()
        advanceTimeBy(3_000)
        assertEquals(2, honk.reads(path))

        vm.start()
        advanceTimeBy(1_001)
        assertEquals(4, honk.reads(path))
        vm.stop()
    }

    @Test
    fun `a failed read keeps the last answer`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        val vm = shown(honk)
        honk.on("GET", "/api/v1/providers", UNAVAILABLE, HonkExamples.UNAVAILABLE)
        vm.load()
        assertEquals(2, honk.reads("/api/v1/providers"))
        assertEquals(2, vm.uiState.value.subscriptions.size)
    }

    @Test
    fun `a refused test shows until the test next succeeds, which probes every node once and reads the profile again`() = runTest {
        val honk = ActivityHonkFixtures.sample().refusingProbes()
        val vm = shown(honk, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        testScheduler.runCurrent()
        vm.testAll()
        testScheduler.runCurrent()
        assertEquals(StatsFailure(StatsTool.TestAll, ErrorCode.Busy), vm.failure.value)
        honk.on("POST", ActivityHonkFixtures.PROBES_PATH, ACCEPTED, HonkFixtures.body("probes/queued"))
        honk.on("GET", "/api/v1/operations/op-01HZX4K8W9", OK, HonkFixtures.body("operations/probe-complete"))
        val probes = honk.posts(ActivityHonkFixtures.PROBES_PATH)
        vm.retry()
        vm.testAll()
        testScheduler.runCurrent()
        assertNull(vm.failure.value)
        assertEquals(1, honk.posts(ActivityHonkFixtures.PROBES_PATH) - probes)
        assertEquals(3, honk.reads("/api/v1/providers"))
    }

    @Test
    fun `a test Android refused on the local network asks for access, and says so when declined`() = runTest {
        val result = """{"member_id":"n-1","resolved_leaf_node_id":"n-1","kind":"http","transport":"tcp","state":"unavailable","latency_ms":null,"observed_at":"2026-11-22T10:20:00Z","error":"probe_failed","socket_error":{"dialed_ip":"192.168.1.20","os_error":"permission_denied"}}"""
        val honk = ActivityHonkFixtures.sample().apply {
            on("POST", ActivityHonkFixtures.PROBES_PATH, ACCEPTED, HonkFixtures.body("probes/queued"))
            on("GET", "/api/v1/operations/op-01HZX4K8W9", OK, """{"operation_id":"op-01HZX4K8W9","kind":"probe","status":"succeeded","result":{"results":[$result]},"error":null}""")
        }
        val access = LocalNetworkAccess { false }
        val vm = shown(honk, access = access)
        vm.testAll()
        advanceTimeBy(2_001)
        assertEquals(LocalNetworkPrompt.Ask, access.prompt.value)
        access.declined()
        advanceTimeBy(1)
        assertEquals(ErrorCode.LocalNetwork, vm.failure.value?.code)
    }

    @Test
    fun `a failed update names the provider that failed, and the others still refresh`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        honk.on("POST", "/api/v1/providers/s1/refresh", ACCEPTED, HonkFixtures.body("operations/provider-refresh-accepted"))
        honk.on("GET", "/api/v1/operations/op-refresh", OK, HonkFixtures.body("operations/provider-refresh-s1"))
        honk.on("POST", "/api/v1/providers/s2/refresh", CONFLICT, """{"error":{"code":"state_conflict","message":"A refresh for this provider is already in flight.","details":null}}""")
        val vm = shown(honk, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        testScheduler.runCurrent()
        vm.updateAll()
        vm.updateAll()
        testScheduler.runCurrent()
        assertEquals(StatsFailure(StatsTool.UpdateAll, ErrorCode.Busy, "Lantern Net"), vm.failure.value)
        assertEquals(1, honk.reads("/api/v1/operations/op-refresh"))
        assertEquals(0, honk.posts("/api/v1/providers/inline/refresh"))
        assertEquals(listOf("s1", "s2"), vm.uiState.value.subscriptions.map { it.id })
        assertEquals(2, honk.reads("/api/v1/providers"))
    }

    @Test
    fun `a tool that succeeds leaves the other tool's failure`() = runTest {
        val honk = ActivityHonkFixtures.sample().refusingProbes()
        val vm = shown(honk)
        vm.testAll()
        // No provider to refresh: the update succeeds at once.
        honk.empty()
        vm.load()
        vm.updateAll()
        assertEquals(StatsTool.TestAll, vm.failure.value?.tool)
    }

    @Test
    fun `the chips' picks reach the page`() = runTest {
        val vm = shown()
        vm.pickRange(RvStatsRange.Week)
        vm.pickSubscription("s2")
        assertEquals(RvStatsRange.Week, vm.uiState.value.range)
        assertEquals("s2", vm.uiState.value.subscriptionId)
    }

    @Test
    fun `widening the range immediately fetches the larger usage window without waiting five seconds`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        val vm = shown(honk)
        assertEquals(1, honk.reads(ActivityHonkFixtures.USAGE_TODAY_PATH))
        assertEquals(0, honk.reads(ActivityHonkFixtures.USAGE_WEEK_PATH))
        assertEquals(0, honk.reads(ActivityHonkFixtures.USAGE_MONTH_PATH))

        vm.pickRange(RvStatsRange.Week)
        assertEquals(1, honk.reads(ActivityHonkFixtures.USAGE_WEEK_PATH))

        vm.pickRange(RvStatsRange.Today)
        assertEquals("narrowing back does not re-fetch immediately", 1, honk.reads(ActivityHonkFixtures.USAGE_TODAY_PATH))

        vm.pickRange(RvStatsRange.Month)
        assertEquals(1, honk.reads(ActivityHonkFixtures.USAGE_MONTH_PATH))
    }

    @Test
    fun `a range waits for an answer that covers it, and only its usage figures do`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        honk.on("GET", ActivityHonkFixtures.USAGE_MONTH_PATH, UNAVAILABLE, HonkExamples.UNAVAILABLE)
        val vm = shown(honk)
        vm.pickRange(RvStatsRange.Month)
        assertNull(vm.uiState.value.today)
        assertNull(vm.uiState.value.period?.days)
        assertFalse(vm.uiState.value.waiting)
        assertEquals(2, vm.uiState.value.subscriptions.size)
        honk.on("GET", ActivityHonkFixtures.USAGE_MONTH_PATH, OK, HonkFixtures.body("usage/hour-sample"))
        advanceTimeBy(StatsViewModel.USAGE_MS + 1)
        assertNotNull(vm.uiState.value.period?.days)
    }

    @Test
    fun `narrowing draws the newest answer, not an older narrow one`() = runTest {
        val honk = ActivityHonkFixtures.sample()
        honk.on("GET", ActivityHonkFixtures.USAGE_MONTH_PATH, OK, HonkFixtures.body("usage/hour-sample").replace("142318604", "242318604"))
        val vm = shown(honk)
        val first = vm.uiState.value.today!!.downTotal
        vm.pickRange(RvStatsRange.Month)
        vm.pickRange(RvStatsRange.Today)
        assertEquals(first + 100_000_000, vm.uiState.value.today?.downTotal)
    }

    private companion object {
        const val OK = 200
        const val ACCEPTED = 202
        const val CONFLICT = 409
        const val UNAVAILABLE = 503
    }
}
