package dev.doona.android.feature.onboarding

import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.feature.onboarding.FirstRunPage.Activity
import dev.doona.android.feature.onboarding.FirstRunPage.Loading
import dev.doona.android.feature.onboarding.FirstRunPage.Welcome
import dev.doona.android.feature.subscriptions.ImportState
import dev.doona.android.feature.subscriptions.rvSubscription
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FirstRunGateTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val imports = MutableStateFlow(ImportState())

    /** [engine]'s first run over a honk that lists [providers] (a fixture) and holds [nodes] (honk-shaped node bodies). */
    private fun TestScope.firstRun(engine: FakeEngine, nodes: String = "", providers: String = "providers/empty") = FirstRunViewModel(
        engine,
        honk(providers, nodes),
        imports,
        flowOf(false),
        UnconfinedTestDispatcher(testScheduler),
    )

    private fun honk(providers: String, nodes: String = "") = FakeHonk().apply {
        on("GET", "/api/v1/providers", 200, HonkFixtures.body(providers))
        on("GET", "/api/v1/nodes", 200, """{"nodes":[$nodes],"next_cursor":null}""")
    }

    @Test
    fun `the tab stays loading until settings and honk answer`() = runTest {
        val engine = FakeEngine().apply { ready.value = false }
        val dismissed = MutableStateFlow<Boolean?>(null)
        val builtIns = listOf("direct", "block").joinToString { """{"id":"$it","name":"$it","protocol":"$it","subscription_tag":null,"provider_id":null,"group_ids":[],"health":[]}""" }
        val vm = FirstRunViewModel(engine, honk("providers/empty", builtIns), imports, dismissed.filterNotNull(), StandardTestDispatcher(testScheduler))
        val seen = mutableListOf<FirstRunPage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect { seen += it } }
        engine.ready.value = true
        assertEquals(listOf(Loading), seen)
        dismissed.value = false
        assertEquals(listOf(Loading), seen)
        runCurrent()
        assertEquals(listOf(Loading, Welcome), seen)
    }

    @Test
    fun `honk's subscriptions decide, not the engine's`() = runTest {
        val saved = firstRun(FakeEngine(), providers = "providers/list")
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { saved.page.collect {} }
        assertEquals(Activity, saved.page.value)

        val none = firstRun(FakeEngine())
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { none.page.collect {} }
        assertEquals("the engine's subscriptions are not read", Welcome, none.page.value)
    }

    @Test
    fun `the first subscription an import adds to honk ends the first run`() = runTest {
        val honk = honk("providers/empty")
        val vm = FirstRunViewModel(FakeEngine(), honk, imports, flowOf(false), UnconfinedTestDispatcher(testScheduler))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
        assertEquals(Welcome, vm.page.value)
        honk.on("GET", "/api/v1/providers", 200, HonkFixtures.body("providers/list"))
        imports.value = ImportState(added = rvSubscription(NativeCatalog(honk).providers().single { it.kind == ProviderKind.Subscription }))
        assertEquals(Activity, vm.page.value)
    }

    @Test
    fun `coming back after the last subscription was removed brings the welcome page`() = runTest {
        val honk = honk("providers/list")
        val vm = FirstRunViewModel(FakeEngine(), honk, imports, flowOf(false), UnconfinedTestDispatcher(testScheduler))
        val activity = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
        assertEquals(Activity, vm.page.value)
        activity.cancel()
        honk.on("GET", "/api/v1/providers", 200, HonkFixtures.body("providers/empty"))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
        assertEquals("活動 collects again and reads honk", Welcome, vm.page.value)
    }

    @Test
    fun `a failed honk read shows Activity so it can offer a retry`() = runTest {
        val vm = FirstRunViewModel(FakeEngine(), FakeHonk(), imports, flowOf(false), UnconfinedTestDispatcher(testScheduler))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
        assertEquals(Activity, vm.page.value)
    }

    @Test
    fun `nodes written into the configuration keep 活動 with no subscription`() = runTest {
        val static = """{"id":"n-1","name":"home","protocol":"vless","subscription_tag":null,"provider_id":"inline","group_ids":[],"health":[]}"""
        val vm = firstRun(FakeEngine(), static)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
        assertEquals(Activity, vm.page.value)
    }

    @Test
    fun `a saved dismissal keeps Activity until the app data is cleared`() = runTest {
        val dismissed = MutableStateFlow(false)
        fun openTab(): FirstRunViewModel {
            val vm = FirstRunViewModel(FakeEngine(), honk("providers/empty"), imports, dismissed, UnconfinedTestDispatcher(testScheduler))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
            return vm
        }
        val first = openTab()
        assertEquals(Welcome, first.page.value)
        dismissed.value = true
        assertEquals(Activity, first.page.value)
        assertEquals(Activity, openTab().page.value)
        dismissed.value = false
        assertEquals(Welcome, openTab().page.value)
    }

    @Test
    fun `a live tunnel keeps Activity available even with an empty catalog`() = runTest {
        val engine = FakeEngine()
        val vm = firstRun(engine)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.page.collect {} }
        for (status in listOf(Status.Running(0), Status.Starting, Status.Stopping, Status.Failed(FailureReason.StartFailed, trafficHeld = true))) {
            engine.status.value = status
            assertEquals(Activity, vm.page.value)
        }
        engine.status.value = Status.Failed(FailureReason.StartFailed)
        assertEquals(Welcome, vm.page.value)
    }
}
