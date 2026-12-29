package dev.doona.android.vpn

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.data.settings.PerAppSettings
import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.NetworkState
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.RebuildFailedException
import dev.doona.android.engine.Status
import dev.doona.android.feature.activity.ActivityData
import dev.doona.android.feature.activity.ActivityNodes
import dev.doona.android.feature.activity.ActivityTraffic
import dev.doona.android.feature.activity.RvActivityNotice
import dev.doona.android.feature.activity.activityCatalog
import dev.doona.android.feature.activity.activityModel
import dev.doona.android.honk.FakeHonk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** Hot per-app updates and rebuild failures on a running tunnel, as 依 App reads them. */
@RunWith(AndroidJUnit4::class)
class ServiceEngineRebuildTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val core = FakeCore()
    private val requested = CopyOnWriteArrayList<Long>()

    private val engine by lazy { engine(scope, Dispatchers.IO) }

    private fun engine(scope: CoroutineScope, io: CoroutineDispatcher, ipv6Off: suspend () -> Boolean = { false }): ServiceEngine {
        val opener = CoreOpener(core, { folder.root }, io, testHonkFiles())
        val perAppSettings = PerAppSettings(PerAppSettings.store(scope) { folder.root.resolve("per_app.preferences_pb") })
        val controller = TunnelController(core, opener, { perAppSettings.perApp.first() }, scope, killProcess = {}, endDebugCapture = {}, expireDebugCapture = { null }, ipv6Off = ipv6Off)
        return ServiceEngine(core, opener, controller, perAppSettings, MutableStateFlow(NetworkState()), { requested.add(it) }, { FakeHonk() }, { NoNotices }, io, scope, perAppRetryMs = 50, foreground = MutableStateFlow(false), hasConsent = { true })
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun aSaveWhoseHotPolicyHasNoInstalledAppsIsStoredAndReportsWhyWithTheTunnelStillUp() = runBlocking {
        start(engine, Dispatchers.IO.limitedParallelism(1))
        val saved = PerApp(AppPolicy.OnlyListed, setOf("gone"))
        val failure = engine.setPerApp(saved).exceptionOrNull() as RebuildFailedException
        assertEquals(FailureReason.NoAllowedApps, failure.failure.reason)
        assertEquals("the policy was stored all the same", saved, engine.settings.value.perApp)
        assertTrue(engine.status.value is Status.Running)
    }

    @Test
    fun aSaveOnAHeldTunnelWaitsForTheRebuildAndReportsItsFailure() = runBlocking {
        start(engine, Dispatchers.IO.limitedParallelism(1))
        core.startError = """{"kind":"config_invalid","diagnostics":[]}"""
        engine.controller.rebuild()
        withTimeout(5_000) { engine.status.first { it is Status.Failed && it.trafficHeld } }
        core.startError = null
        val failure = engine.setPerApp(PerApp(AppPolicy.OnlyListed, setOf("gone"))).exceptionOrNull() as RebuildFailedException
        assertEquals(Status.Failed(FailureReason.NoAllowedApps, trafficHeld = true, captureRequest = requested.single()), failure.failure)
        assertEquals(failure.failure, engine.status.value)
    }

    @Test
    fun aFailedHotSwapRebuildsBecauseHonkMayAlreadyRunTheNewPolicy() = runBlocking {
        start(engine, Dispatchers.IO.limitedParallelism(1))
        core.replacePolicyThrows = IllegalStateException()
        val failure = engine.setPerApp(PerApp(AppPolicy.ExceptListed)).exceptionOrNull() as RebuildFailedException
        assertEquals(Status.Failed(FailureReason.StartFailed, trafficHeld = true, captureRequest = requested.single()), failure.failure)
        assertEquals(failure.failure, engine.status.value)
        assertEquals("stop", core.events.last { it != "replaceAppRoutingPolicy" })

        core.replacePolicyThrows = null
        assertTrue(engine.setPerApp(PerApp(AppPolicy.ExceptListed)).isSuccess)
        assertTrue(engine.status.value is Status.Running)
    }

    @Test
    fun aRebuildHonkRefusesHoldsTrafficAndConnectRetriesWithoutStartingAService() = runBlocking {
        val refusal = """{"kind":"config_invalid","diagnostics":[]}"""
        start(engine, Dispatchers.IO.limitedParallelism(1))
        core.startError = refusal
        engine.controller.rebuild()
        val held = Status.Failed(FailureReason.StartFailed, trafficHeld = true, captureRequest = requested.single())
        withTimeout(5_000) { engine.status.first { it == held } }
        assertEquals(refusal, engine.controller.session.value.startError)

        core.startError = null
        engine.connect()
        withTimeout(5_000) { engine.status.first { it is Status.Running } }
        assertEquals(1, requested.size)
        assertEquals(
            listOf("replaceAppRoutingPolicy", "start", "stop", "replaceAppRoutingPolicy", "start", "replaceAppRoutingPolicy", "start"),
            core.events,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun onlyTheSystemStartKeepsConnectingAfterTheSameFailureAndDisconnectCancelsItsRetry() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        engine.launch(io)
        val catalog = activityCatalog(ActivityData(null, null, null, 0, 0f), ActivityNodes(emptyList(), false))
        fun screen() = activityModel(catalog, engine.status.value, ActivityTraffic(), false, ready = true, failure = null)
        core.startError = """{"kind":"tunnel_io"}"""
        engine.connect()
        assertTrue(engine.controller.start(fakeHost(), requested.single()))
        withTimeout(5_000) { engine.status.first { it is Status.Failed } }
        assertEquals(Status.Failed(FailureReason.StartFailed), screen().state.status)
        assertEquals(RvActivityNotice.StartFailed, screen().notice)
        assertTrue(engine.status.value.ended)
        assertFalse(engine.controller.session.value.recovering)

        engine.controller.startSystem(fakeHost())
        runCurrent()
        assertTrue(engine.controller.session.value.recovering)
        assertEquals(Status.Starting, screen().state.status)
        assertEquals(RvActivityNotice.StartFailed, screen().notice)
        assertFalse(engine.status.value.ended)
        engine.disconnect()
        runCurrent()
        assertEquals(Status.Stopped, engine.status.value)
        testScheduler.advanceTimeBy(RecoveryBackoff.FIRST_RECOVERY_DELAY_MS + 1)
        assertEquals(2, core.starts.size)
        assertEquals(Status.Stopped, engine.status.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTileDisconnectStillStopsTheSameRequestAfterARebuild() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        start(engine, io)
        val tap = engine.controller.sessionAction { if (it.active) engine.disconnect() }
        assertTrue(engine.controller.rebuild() != null)
        runCurrent()
        assertTrue(engine.status.value is Status.Running)
        tap.run()
        runCurrent()
        assertEquals(Status.Stopped, engine.status.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTileDisconnectLeavesAStartThatFailedAfterTheTapForItsRestore() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        engine.launch(io)
        core.startError = """{"kind":"unsupported_feature","setting":"global.x"}"""
        engine.connect()
        assertTrue(engine.controller.start(fakeHost(), requested.single()))
        val tap = engine.controller.sessionAction {
            assertEquals(Status.Starting, it)
            engine.disconnect()
        }
        withTimeout(5_000) { engine.status.first { it is Status.Failed } }
        tap.run()
        runCurrent()
        assertTrue(engine.status.value is Status.Failed)
        assertEquals(requested.single(), engine.controller.currentRequest)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTileDisconnectStillStopsTheRetryThatStartedAfterTheTap() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        engine.launch(io)
        val host = fakeHost()
        core.startError = """{"kind":"tunnel_io"}"""
        engine.controller.startSystem(host)
        withTimeout(5_000) { engine.status.first { it is Status.Failed } }
        val tap = engine.controller.sessionAction { if (it.active) engine.disconnect() }
        host.beforeEstablish = { tap.run() }
        testScheduler.advanceTimeBy(RecoveryBackoff.FIRST_RECOVERY_DELAY_MS + 1)
        assertEquals(Status.Stopped, engine.status.value)
        assertEquals(1, core.starts.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTileDisconnectTappedDuringTheRetryStillStopsItAfterItFails() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        engine.launch(io)
        val host = fakeHost()
        core.startError = """{"kind":"tunnel_io"}"""
        engine.controller.startSystem(host)
        withTimeout(5_000) { engine.status.first { it is Status.Failed } }
        lateinit var tap: Runnable
        host.beforeEstablish = {
            assertEquals(Status.Starting, engine.status.value)
            assertTrue(engine.controller.session.value.recovering)
            tap = engine.controller.sessionAction {
                assertEquals(Status.Starting, it)
                engine.disconnect()
            }
        }
        testScheduler.advanceTimeBy(RecoveryBackoff.FIRST_RECOVERY_DELAY_MS + 1)
        assertTrue((engine.status.value as? Status.Failed)?.retryPending == true)
        tap.run()
        runCurrent()
        assertEquals(Status.Stopped, engine.status.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTileDisconnectTappedWhileWaitingStillStopsTheRetryAfterItSucceeds() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        engine.launch(io)
        core.startError = """{"kind":"tunnel_io"}"""
        engine.controller.startSystem(fakeHost())
        withTimeout(5_000) { engine.status.first { it is Status.Failed && it.retryPending } }
        val tap = engine.controller.sessionAction {
            assertEquals(Status.Starting, it)
            engine.disconnect()
        }
        core.startError = null
        testScheduler.advanceTimeBy(RecoveryBackoff.FIRST_RECOVERY_DELAY_MS + 1)
        assertTrue(engine.status.value is Status.Running)
        tap.run()
        runCurrent()
        assertEquals(Status.Stopped, engine.status.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aTileDisconnectTappedWhileWaitingDoesNotStopANewSession() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        engine.launch(io)
        core.startError = """{"kind":"tunnel_io"}"""
        engine.controller.startSystem(fakeHost())
        withTimeout(5_000) { engine.status.first { it is Status.Failed && it.retryPending } }
        val tap = engine.controller.sessionAction { engine.disconnect() }
        engine.disconnect()
        runCurrent()
        assertEquals(Status.Stopped, engine.status.value)
        core.startError = null
        engine.controller.startSystem(fakeHost())
        val running = withTimeout(5_000) { engine.status.first { it is Status.Running } }
        tap.run()
        runCurrent()
        assertEquals(running, engine.status.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun stoppingBeforeHotSyncRunsDoesNotFailTheSave() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val engine = engine(backgroundScope, io)
        start(engine, io)
        engine.disconnect()
        runCurrent()
        assertEquals(Status.Stopped, engine.status.value)
        assertTrue(engine.setPerApp(PerApp(AppPolicy.ExceptListed, setOf("excluded"))).isSuccess)
    }

    private suspend fun start(engine: ServiceEngine, lane: CoroutineDispatcher) {
        engine.launch(lane)
        withTimeout(5_000) { engine.perAppLoaded.first { it } }
        engine.connect()
        assertTrue(engine.controller.start(fakeHost(), requested.single()))
        withTimeout(5_000) { engine.status.first { it is Status.Running } }
    }
}
