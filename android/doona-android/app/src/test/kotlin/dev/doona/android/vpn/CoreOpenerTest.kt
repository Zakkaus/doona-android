package dev.doona.android.vpn

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.data.geo.GeoAssets
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Mode
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors

/** What the opener writes and hands honk's `open`, once per process (plan D2, D3, D4, D10). */
@RunWith(AndroidJUnit4::class)
class CoreOpenerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val core = FakeCore()

    private fun opener(files: HonkFiles = testHonkFiles(), performanceMode: suspend () -> Boolean = { false }) =
        CoreOpener(core, { folder.root }, Dispatchers.IO, files, performanceMode)

    @Test
    fun `honk opens on its data and crash directories with initial dae beside its store`() {
        val opener = opener()
        assertNull(opener.state.value)
        assertEquals(CoreState.Ready, runBlocking { opener.open() })
        val data = folder.root.resolve("honk")
        assertEquals(listOf(FakeCore.Open(data.path, folder.root.resolve("crash").path, data.resolve("initial.dae").path, 2)), core.opens)
        assertEquals(CoreState.Ready, opener.state.value)
    }

    @Test
    fun `initial dae is the head with the data directory in it and then the template, with no temporary file left`() {
        runBlocking { opener().open() }
        val data = folder.root.resolve("honk")
        assertEquals("global { data_dir: '${data.path}' }\nrouting { fallback: direct }", data.resolve("initial.dae").readText())
        assertEquals(listOf("initial.dae"), data.list()!!.toList())
    }

    @Test
    fun `the shipped head sniffs domains so connections and domain rules see host names`() {
        val files = HonkFiles(GeoAssets { throw FileNotFoundException(it) }, template = { "" })
        val head = runBlocking { files.prepare(folder.root) }.readText()
        assertTrue(head, head.contains("\n    dial_mode: domain\n"))
        assertTrue(head, head.contains("data_dir: '${folder.root.path}'"))
    }

    @Test
    fun `each open writes initial dae again`() {
        val data = folder.root.resolve("honk").apply { mkdirs() }
        data.resolve("initial.dae").writeText("left by an older build")
        data.resolve("initial.dae.tmp").writeText("cut short")
        runBlocking { opener().open() }
        assertEquals("global { data_dir: '${data.path}' }\nrouting { fallback: direct }", data.resolve("initial.dae").readText())
        assertFalse(data.resolve("initial.dae.tmp").exists())
    }

    @Test
    fun `performance mode gives honk four worker threads and an unreadable one two`() {
        val enabled = opener { true }
        runBlocking { enabled.open() }
        assertEquals(true, enabled.appliedPerformanceMode.value)
        assertEquals(4, core.opens.single().workerThreads)
        core.opens.clear()
        val unreadable = opener { throw IOException("corrupt") }
        runBlocking { unreadable.open() }
        assertEquals(false, unreadable.appliedPerformanceMode.value)
        assertEquals(2, core.opens.single().workerThreads)
    }

    @Test
    fun `honk opens once and a later call returns the first outcome`() {
        val opener = opener()
        runBlocking {
            opener.open()
            core.openError = """{"kind":"internal"}"""
            assertEquals(CoreState.Ready, opener.open())
        }
        assertEquals(1, core.opens.size)
    }

    @Test
    fun `honk's refusal fails the open with its JSON and a missing library fails it with none`() {
        core.openError = """{"kind":"config_invalid","diagnostics":[]}"""
        assertEquals(CoreState.Failed("""{"kind":"config_invalid","diagnostics":[]}"""), runBlocking { opener().open() })
        core.openError = null
        core.openThrows = UnsatisfiedLinkError("open")
        val opener = opener()
        assertEquals(CoreState.Failed(null, incompatible = true), runBlocking { opener.open() })
        core.openThrows = null
        assertEquals(CoreState.Failed(null, incompatible = true), runBlocking { opener.open() })
    }

    @Test
    fun aTransientFailureCanOpenAgainButAnApiLinkageErrorDisablesTheCore() = runBlocking {
        val opener = opener()
        core.openThrows = IOException("unavailable")
        assertEquals(CoreState.Failed(null), opener.open())
        core.openThrows = null
        var calls = 0
        val api = OpenedNativeApi(opener) {
            calls++
            throw UnsatisfiedLinkError("missing api")
        }
        repeat(2) { assertThrows(IllegalStateException::class.java) { api.call("GET", "/api/v1/config", null) } }
        assertEquals(1, calls)
        assertEquals(2, core.opens.size)
        assertEquals(CoreState.Failed(null, incompatible = true), opener.state.value)
    }

    @Test
    fun `honk in recovery opens as recovery and a refresh after the restore makes it ready`() {
        core.state = HonkState.RECOVERY
        val opener = opener()
        assertEquals(CoreState.Recovery, runBlocking { opener.open() })
        runBlocking { opener.refresh() }
        assertEquals(CoreState.Recovery, opener.state.value)
        core.state = HonkState.STANDBY
        runBlocking { opener.refresh() }
        assertEquals(CoreState.Ready, opener.state.value)
    }

    @Test
    fun `the mode is restored before honk counts as ready and a failure leaves it ready to try again`() {
        val seen = mutableListOf<CoreState?>()
        var refused = true
        lateinit var opener: CoreOpener
        opener = CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), restoreMode = {
            seen += opener.state.value
            if (refused) throw IOException("no such node")
        })
        assertEquals(CoreState.Ready, runBlocking { opener.open() })
        assertEquals(listOf<CoreState?>(null), seen)
        assertFalse(runBlocking { opener.modeRestored() })
        refused = false
        repeat(2) { assertTrue(runBlocking { opener.modeRestored() }) }
        assertEquals(listOf(null, CoreState.Ready, CoreState.Ready), seen)
    }

    @Test
    fun `honk's refusal of the saved node is told from a passing failure and a picked mode ends it`() = runBlocking {
        var failure: Exception = EngineException(ErrorCode.InvalidArgument)
        val opener = CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), restoreMode = { throw failure })
        opener.open()
        for ((thrown, reason) in listOf(
            failure to FailureReason.SavedNodeGone,
            EngineException(ErrorCode.Busy) to FailureReason.StartFailed,
            failure to FailureReason.SavedNodeGone,
            IOException("no answer") to FailureReason.StartFailed,
        )) {
            failure = thrown
            assertFalse(opener.modeRestored())
            assertEquals(reason, opener.modeFailure)
        }
        // The mode honk runs already, picked again.
        val honk = FakeHonk().apply { on("PUT", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rule")) }
        NativeRuntime(OpenedNativeApi(opener) { honk }).setMode(Mode.Rule)
        assertTrue(opener.modeRestored())
    }

    @Test
    fun `a mode the user picks is written after the restoration under way and ends the wait for the saved one`() = runBlocking {
        val honk = FakeHonk().apply { on("PUT", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rule")) }
        val restoring = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var restores = 0
        val opener = CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), restoreMode = {
            if (++restores == 2) {
                restoring.complete(Unit)
                release.await()
                honk.call("PUT", HonkFixtures.MODE_PATH, "saved")
            }
            throw IOException("no answer")
        })
        opener.open()
        val starting = launch(Dispatchers.IO) { opener.modeRestored() }
        restoring.await()
        // The instance every page writes through.
        val picking = launch(Dispatchers.IO) { NativeRuntime(OpenedNativeApi(opener) { honk }).setMode(Mode.Direct) }
        delay(200)
        assertTrue("the pick waits", honk.calls.isEmpty())
        release.complete(Unit)
        starting.join()
        picking.join()
        assertEquals(2, honk.calls.size)
        assertEquals("the pick comes last", "saved", honk.calls.first().body)
        assertTrue(opener.modeRestored())
        assertEquals(2, restores)
    }

    @Test
    fun `honk gets the network's resolvers as it opens, and a refused open gets none`() {
        val resolvers = { "192.168.8.1:53" }
        runBlocking { CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), resolvers = resolvers).open() }
        assertEquals(listOf("192.168.8.1:53"), core.networks)
        core.openError = """{"kind":"internal"}"""
        runBlocking { CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), resolvers = resolvers).open() }
        runBlocking { CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), resolvers = { null }).open() }
        assertEquals(1, core.networks.size)
    }

    @Test
    fun `honk in recovery gets its mode and recovery callback once restored`() {
        core.state = HonkState.RECOVERY
        var restored = 0
        var recovered = 0
        val opener = CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), restoreMode = { restored++ }, onRecovered = { recovered++ })
        runBlocking { opener.open() }
        assertEquals(0, restored)
        assertEquals(0, recovered)
        runBlocking { opener.refresh() }
        assertEquals(0, recovered)
        core.state = HonkState.STANDBY
        runBlocking { opener.refresh() }
        assertEquals(1, restored)
        assertEquals(1, recovered)
    }

    @Test
    fun `honk gets the underlying host resolver at open`() {
        val resolver = HostResolver { null }
        val opener = CoreOpener(core, { folder.root }, Dispatchers.IO, testHonkFiles(), resolver = resolver)
        assertEquals(CoreState.Ready, runBlocking { opener.open() })
        assertSame(resolver, core.openResolver)
    }

    @Test
    fun `the data directory is asked for on the IO dispatcher`() {
        var ioThread: Thread? = null
        val io = Executors.newSingleThreadExecutor { Thread(it).also { thread -> ioThread = thread } }
        try {
            var askedOn: Thread? = null
            val opener = CoreOpener(core, { folder.root.also { askedOn = Thread.currentThread() } }, io.asCoroutineDispatcher(), testHonkFiles())
            runBlocking { opener.open() }
            assertSame(ioThread, askedOn)
        } finally {
            io.shutdown()
        }
    }
}
