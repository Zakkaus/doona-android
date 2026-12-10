package dev.doona.android.vpn

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.data.settings.PerAppSettings
import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.NetworkState
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.RebuildFailedException
import dev.doona.android.engine.Status
import dev.doona.android.honk.FakeHonk
import dev.doona.android.vpn.ServiceEngineTest.StartHost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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

/** A per-app save over a running tunnel whose rebuild then fails: what the save answers, as 依 App reads it. */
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
    fun aSaveWhoseRebuildGetsNoTunIsStoredAndReportsWhyWithTheTunnelStillUp() = runBlocking {
        val saved = PerApp(AppPolicy.OnlyListed, setOf("gone"))
        val failure = savedOverARunningTunnel(saved)
        assertEquals(FailureReason.NoAllowedApps, failure.failure.reason)
        assertEquals("the policy was stored all the same", saved, engine.settings.value.perApp)
        assertTrue(engine.status.value is Status.Running)
    }

    @Test
    fun aRebuildHonkRefusesHoldsTrafficAndConnectRetriesWithoutStartingAService() = runBlocking {
        val refusal = """{"kind":"config_invalid","diagnostics":[]}"""
        val failure = savedOverARunningTunnel(PerApp(AppPolicy.ExceptListed, setOf("a"))) { core.startError = refusal }
        assertEquals(Status.Failed(FailureReason.StartFailed, trafficHeld = true, captureRequest = requested.single()), failure.failure)
        assertEquals(failure.failure, engine.status.value)
        assertEquals(refusal, engine.controller.session.value.startError)

        core.startError = null
        engine.connect()
        withTimeout(5_000) { engine.status.first { it is Status.Running } }
        assertEquals(1, requested.size)
        assertEquals(listOf("start", "stop", "start", "start"), core.events)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aSaveWaitsForAndReportsTheFailureOfAReplacementRebuild() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        var gate: CompletableDeferred<Unit>? = null
        val engine = engine(backgroundScope, io) {
            gate?.await()
            false
        }
        start(engine, io)

        val blocked = CompletableDeferred<Unit>()
        gate = blocked
        val first = async { engine.setPerApp(PerApp(AppPolicy.ExceptListed, setOf("excluded"))) }
        runCurrent()
        val rebuild = engine.controller.session.value
        assertEquals(Status.Starting, rebuild.status)
        val second = async { engine.setPerApp(PerApp(AppPolicy.OnlyListed, setOf("gone"))) }
        runCurrent()
        assertEquals(rebuild.generation + 1, engine.controller.session.value.generation)
        assertFalse("the replacement has not applied its policy", first.isCompleted)

        blocked.complete(Unit)
        for (save in listOf(first, second)) {
            assertEquals(FailureReason.NoAllowedApps, (save.await().exceptionOrNull() as RebuildFailedException).failure.reason)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun stoppingDuringARebuildDoesNotFailTheSave() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        var gate: CompletableDeferred<Unit>? = null
        val engine = engine(backgroundScope, io) {
            gate?.await()
            false
        }
        start(engine, io)

        val blocked = CompletableDeferred<Unit>()
        gate = blocked
        val save = async { engine.setPerApp(PerApp(AppPolicy.ExceptListed, setOf("excluded"))) }
        runCurrent()
        assertEquals(Status.Starting, engine.status.value)
        engine.disconnect()
        assertTrue(save.await().isSuccess)
        blocked.complete(Unit)
        assertEquals(Status.Stopped, engine.status.first { it == Status.Stopped })
    }

    /** What the save of [perApp] answers on a running tunnel whose rebuild with it fails. */
    private suspend fun savedOverARunningTunnel(perApp: PerApp, beforeSave: () -> Unit = {}): RebuildFailedException {
        start(engine, Dispatchers.IO.limitedParallelism(1))
        beforeSave()
        val failure = engine.setPerApp(perApp).exceptionOrNull() as RebuildFailedException
        // The save answers from the session, which the controller publishes just before the status.
        withTimeout(5_000) { engine.status.first { it != Status.Starting } }
        return failure
    }

    private suspend fun start(engine: ServiceEngine, lane: CoroutineDispatcher) {
        engine.launch(lane)
        withTimeout(5_000) { engine.perAppLoaded.first { it } }
        engine.connect()
        assertTrue(engine.controller.start(StartHost(installed = emptySet()), requested.single()))
        withTimeout(5_000) { engine.status.first { it is Status.Running } }
    }
}
