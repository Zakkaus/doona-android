package dev.doona.android.feature.settings

import dev.doona.android.R
import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.Engine
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.Status
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.engine.fake.FakeInstalledApps
import dev.doona.android.feature.model.RvAppPolicy
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.feature.model.RvGeoData
import dev.doona.android.feature.model.RvGeoInterval
import dev.doona.android.feature.model.RvGeoUpdate
import dev.doona.android.feature.model.RvLanguage
import dev.doona.android.feature.model.RvPerApp
import dev.doona.android.feature.model.RvSettingsState
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeSettings
import dev.doona.android.honk.SettingsHonk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.collected(vm: SettingsViewModel): SettingsViewModel {
        vm.onResume()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        return vm
    }

/** A collected [SettingsViewModel] over [honk], which runs on the test's clock, as every other argument the page's defaults. */
    private fun TestScope.vm(
        engine: Engine = FakeEngine(Status.Running(0)),
        store: SettingsStore = FakeSettingsStore(),
        releases: ReleaseCheck = ReleaseCheck { Result.success(null) },
        levels: LogLevels? = null,
        honk: SettingsHonk = SettingsHonk.running(),
        poll: Duration = 1.seconds,
        followFor: Duration = 10.minutes,
    ): SettingsViewModel {
        val io = UnconfinedTestDispatcher(testScheduler)
        val native = NativeSettings(honk) { ZoneId.of("UTC") }
        val vm = if (levels == null) {
            SettingsViewModel(engine, native, store, releases, poll = poll, followFor = followFor, io = io)
        } else {
            SettingsViewModel(engine, native, store, releases, levels, poll, followFor, io)
        }
        return collected(vm)
    }

    @Test
    fun openingSettingsReadsTheRuntimeSettingsOnce() = runTest {
        val honk = SettingsHonk.running()
        vm(honk = honk)
        assertEquals(1, honk.calls.count { it.path == "/api/v1/runtime/settings" })
    }

    @Test
    fun `a refused notification preference keeps its stored value until retry succeeds`() = runTest {
        val fake = FakeSettingsStore(notifyOnDrop = true)
        var first = true
        val store = object : SettingsStore by fake {
            override fun setNotifyOnDrop(enabled: Boolean, saved: (Boolean) -> Unit) {
                if (first) saved(false) else fake.setNotifyOnDrop(enabled, saved)
                first = false
            }
        }
        val page = vm(store = store)
        page.onChange(page.settings, page.settings.copy(notifyOnDrop = false))
        assertTrue(page.settings.notifyOnDrop)
        page.setNotification(checkNotNull(page.failedNotification.value))
        assertFalse(page.settings.notifyOnDrop)
        assertNull(page.failedNotification.value)
    }

    @Test
    fun `honk is read again each time the engine turns ready, as after a restore`() = runTest {
        val engine = FakeEngine()
        engine.ready.value = false
        val honk = SettingsHonk.running()
        vm(engine = engine, honk = honk)
        fun geoReads() = honk.calls.count { it.method == "GET" && it.path == "/api/v1/geodata" }
        assertEquals(1, geoReads())
        engine.ready.value = true
        assertEquals(2, geoReads())
        engine.ready.value = false
        engine.ready.value = true
        assertEquals(3, geoReads())
    }

    /** The page's state once the store has answered. */
    private val SettingsViewModel.settings: RvSettingsState get() = checkNotNull(uiState.value.settings) { "the store has not answered" }

    @Test
    fun `the page has no settings until the store answers, then the store's`() = runTest {
        val answered = MutableSharedFlow<Boolean>()
        val fake = FakeSettingsStore(notifyOnDrop = false)
        val store = object : SettingsStore by fake {
            override val notifyOnDrop: Flow<Boolean> = answered
        }
        val vm = vm(FakeEngine(), store)
        assertNull("no switch or interval before the store answers", vm.uiState.value.settings)
        answered.emit(false)
        assertFalse(vm.settings.notifyOnDrop)
    }

    @Test
    fun `the first settings the page draws hold the tile store's answer, so no row comes in later`() = runTest {
        val tile = MutableSharedFlow<Boolean>()
        val fake = FakeSettingsStore(tileAdded = true)
        val store = object : SettingsStore by fake {
            override val tileAdded: Flow<Boolean> = tile
        }
        val vm = vm(FakeEngine(), store)
        assertNull("nothing drawn before the tile store answers", vm.uiState.value.settings)
        tile.emit(false)
        assertFalse("the first drawn state offers the tile row", vm.settings.tileAdded)
    }

    @Test
    fun `a second tap on the same switch from the same drawing writes the same value`() = runTest {
        val store = FakeSettingsStore()
        val vm = vm(FakeEngine(), store)
        val drawn = vm.settings
        // Two taps on 中斷連線時通知 before the page shows the first: both say off, so it stays off.
        vm.onChange(drawn, drawn.copy(notifyOnDrop = false))
        vm.onChange(drawn, drawn.copy(notifyOnDrop = false))
        assertFalse(store.notifyOnDrop.value)
        assertFalse(vm.settings.notifyOnDrop)
        // A tap on the page that shows it off turns it on again.
        val next = vm.settings
        vm.onChange(next, next.copy(notifyOnDrop = true))
        assertTrue(store.notifyOnDrop.value)
    }

    @Test
    fun `the DNS row reads the servers the core reports, and again when the page shows again`() = runTest {
        val config = HonkFixtures.body("config/rv-sample").replace("udp://1.1.1.1:53", RvDnsUpstream.Cloudflare.endpoint)
        val honk = SettingsHonk.running().now("GET", "/api/v1/config", 200, config)
            .now("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample"))
        val vm = vm(honk = honk)
        assertTrue(vm.uiState.value.dnsLoaded)
        assertEquals(RvDnsUpstream.Cloudflare, vm.settings.dns)

        honk.now("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample").replace("cloudflare", "alidns"))
        assertEquals(RvDnsUpstream.Cloudflare, vm.settings.dns)
        vm.onResume()
        assertNull("plain DNS at Google's address is custom", vm.settings.dns)

        honk.now("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample").replace("8.8.8.8", "10.0.0.1"))
        vm.onResume()
        assertNull("servers no preset names are 自訂", vm.settings.dns)
        assertTrue(vm.uiState.value.dnsLoaded)

        val rules = HonkFixtures.body("dns-rules/rv-sample")
        honk.now("GET", "/api/v1/dns/rules", 200, rules.replace("generation-42", "generation-43"))
        vm.onResume()
        assertTrue("a passing failure keeps the server read before", vm.uiState.value.dnsLoaded)
        honk.now("GET", "/api/v1/dns/rules", 200, rules.replace("fallback: cloudflare", "fallback: asis").replace("\"upstream\": \"cloudflare\"", "\"upstream\": null").replace("\"action\": \"upstream\",\n      \"upstream\": null", "\"action\": \"asis\",\n      \"upstream\": null"))
        vm.onResume()
        assertFalse(vm.uiState.value.dnsLoaded)
    }

    @Test
    fun `the DNS row has no value until the core's servers are read`() = runTest {
        val vm = vm(honk = SettingsHonk())
        assertFalse(vm.uiState.value.dnsLoaded)
    }

    @Test
    fun `a DNS preset requires its complete endpoint`() {
        val endpoint = "https://1.1.1.1/dns-query?tls_server_name=cloudflare-dns.com"
        assertEquals(RvDnsUpstream.Cloudflare, rvDnsUpstream(endpoint))
        for (address in listOf("udp://1.1.1.1:53", endpoint.replace("1.1.1.1", "1.1.1.1:8443"), endpoint.replace("dns-query", "dns"), endpoint.substringBefore('?'), endpoint.replace("cloudflare-dns.com", "example.org"))) {
            assertNull(address, rvDnsUpstream(address))
        }
        assertNull(rvDnsUpstream(null))
    }

    @Test
    fun `依 App's row carries the engine's policy, and none before the policy is read`() = runTest {
        val engine = FakeEngine()
        val vm = vm(engine, FakeSettingsStore())
        assertEquals(RvPerApp(RvAppPolicy.All, emptySet()), vm.settings.perApp)
        assertTrue(vm.uiState.value.perAppLoaded)

        engine.setPerApp(PerApp(AppPolicy.OnlyListed, setOf("a", "b", "c")))
        assertEquals(RvPerApp(RvAppPolicy.Only, setOf("a", "b", "c")), vm.settings.perApp)
        engine.setPerApp(PerApp(AppPolicy.ExceptListed, setOf("a")))
        assertEquals(RvPerApp(RvAppPolicy.Except, setOf("a")), vm.settings.perApp)

        engine.perAppLoaded.value = false
        assertFalse(vm.uiState.value.perAppLoaded)
    }

    @Test
    fun `a tunnel kept without the IPv6 choice is said on the page, and no other rebuild failure`() = runTest {
        val failure = Status.Failed(FailureReason.VpnNotEstablished, captureRequest = 1)
        val engine = FakeEngine(Status.Running(0))
        val page = vm(engine)
        page.setIpv6Off(true)
        engine.status.value = Status.Running(0, failure)
        assertNull(page.uiState.value.rebuildFailure)
        assertFalse(page.settings.ipv6Unapplied)

        engine.status.value = Status.Running(0, failure, ipv6Unapplied = true)
        // A page opened later reads it from the service too.
        val reopened = vm(engine)
        assertEquals(failure, reopened.uiState.value.rebuildFailure)
        assertTrue(reopened.settings.ipv6Unapplied)
    }

    @Test
    fun `依 App's row counts no checked app that is no longer installed`() = runTest {
        val engine = FakeEngine()
        engine.setPerApp(PerApp(AppPolicy.OnlyListed, setOf("gone.app")))
        val native = NativeSettings(SettingsHonk.running()) { ZoneId.of("UTC") }
        val vm = collected(SettingsViewModel(engine, native, FakeSettingsStore(), io = UnconfinedTestDispatcher(testScheduler), apps = FakeInstalledApps()))
        assertEquals(RvPerApp(RvAppPolicy.Only, emptySet()), vm.settings.perApp)
        assertTrue(vm.uiState.value.perAppLoaded)
    }

    @Test
    fun `the update check finds a newer release by its version number`() {
        assertEquals(RvUpdate.Available("0.2.0"), rvUpdate("0.1.0", "v0.2.0"))
        assertEquals(RvUpdate.Available("0.1.10"), rvUpdate("0.1.9", "0.1.10"))
        assertEquals(RvUpdate.Available("0.1.0"), rvUpdate("0.1.0-alpha.1", "v0.1.0"))
        val ordered = listOf("alpha", "alpha.1", "alpha.2", "alpha.10", "alpha.beta", "beta", "rc.1")
        for ((a, b) in ordered.zipWithNext()) {
            assertEquals(RvUpdate.Available("0.1.0-$b"), rvUpdate("0.1.0-$a", "v0.1.0-$b"))
            assertEquals(RvUpdate.Latest, rvUpdate("0.1.0-$b", "v0.1.0-$a"))
        }
        assertEquals(RvUpdate.Latest, rvUpdate("0.1.0-alpha+local", "v0.1.0-alpha+ci"))
        assertEquals(RvUpdate.Failed, rvUpdate("0.1.0", "v1.0.0-alpha.01"))
        assertEquals(RvUpdate.Latest, rvUpdate("0.2.0", "v0.2.0"))
        assertEquals(RvUpdate.Failed, rvUpdate("0.2.0", "v0.2"))
        assertEquals("an older release on GitHub", RvUpdate.Latest, rvUpdate("0.3.0", "v0.2.9"))
        assertEquals("nothing published yet", RvUpdate.Latest, rvUpdate("0.1.0", null))
        assertEquals("a tag with no version", RvUpdate.Failed, rvUpdate("0.1.0", "nightly"))
        assertEquals("an app with no version name", RvUpdate.Failed, rvUpdate("", "v0.2.0"))
    }

    @Test
    fun `a development build still offers the next prerelease`() {
        assertEquals(RvUpdate.Available("1.2.3-alpha.2"), rvUpdate("1.2.3-alpha.1+dev.30.g123abcd", "v1.2.3-alpha.2"))
    }

    @Test
    fun `the update check shows Checking while it asks, then the answer, and a retry asks again`() = runTest {
        val answer = CompletableDeferred<Result<String?>>()
        var asked = 0
        val releases = ReleaseCheck {
            asked++
            if (asked == 1) answer.await() else Result.success("v0.2.0")
        }
        val vm = vm(FakeEngine(), FakeSettingsStore(), releases)
        assertEquals(RvUpdate.Idle, vm.uiState.value.update)

        vm.checkUpdate("0.1.0")
        assertEquals(RvUpdate.Checking, vm.uiState.value.update)
        vm.checkUpdate("0.1.0")
        assertEquals("a tap while it asks is the same check", 1, asked)
        answer.complete(Result.failure(java.io.IOException("offline")))
        runCurrent()
        assertEquals(RvUpdate.Failed, vm.uiState.value.update)
        vm.checkUpdate("0.1.0")
        runCurrent()
        assertEquals(RvUpdate.Available("0.2.0"), vm.uiState.value.update)
        assertEquals(2, asked)
    }

    @Test
    fun `nothing newer on GitHub is Latest`() = runTest {
        val vm = vm(FakeEngine(), FakeSettingsStore(), ReleaseCheck { Result.success("v0.1.0") })
        vm.checkUpdate("0.1.0")
        runCurrent()
        assertEquals(RvUpdate.Latest, vm.uiState.value.update)
    }

    @Test
    fun cancelledGeoUpdateDoesNotPublishAFailure() = runTest {
        val cancelUpdate = object : dev.doona.android.honk.NativeApi {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>): Nothing = throw CancellationException("update cancelled")
        }
        val honk = SettingsHonk(cancelUpdate).now("GET", "/api/v1/geodata", 200, SettingsHonk.GEODATA)
            .now("GET", "/api/v1/runtime/settings", 200, SettingsHonk.RUNTIME_SETTINGS)
        val page = vm(honk = honk)
        page.updateGeo()
        assertTrue(honk.calls.any { it.method == "POST" && it.path == "/api/v1/geodata/update" })
        assertEquals(RvGeoUpdate.Idle, page.uiState.value.geoData.update)
    }

    @Test
    fun `without honk the row shows the APK date and no schedule`() = runTest {
        val vm = vm(honk = SettingsHonk())
        assertEquals("the VPN runs, so no 未連線", RvGeoData(LocalDate.of(2026, 11, 23), connected = false, away = null), vm.uiState.value.geoData)
        assertNull(vm.settings.geoInterval)
    }

    @Test
    fun `the row shows honk's date and schedule, read again when the page shows again`() = runTest {
        val honk = SettingsHonk.running()
        val vm = vm(honk = honk)
        assertEquals(RvGeoData(LocalDate.of(2026, 8, 14)), vm.uiState.value.geoData)
        assertEquals("the contract's 24 hours", RvGeoInterval.Daily, vm.settings.geoInterval)

        honk.now("GET", "/api/v1/runtime/settings", 200, SettingsHonk.runtimeSettings(enabled = false))
            .now("GET", "/api/v1/geodata", 200, SettingsHonk.geoData(error = SettingsHonk.GEODATA_ERROR))
        vm.onResume()
        assertEquals(RvGeoInterval.Off, vm.settings.geoInterval)
        assertEquals(RvGeoUpdate.Failed, vm.uiState.value.geoData.update)
        assertEquals("download_failed", vm.uiState.value.geoData.reason)
    }

    @Test
    fun `a passing read failure keeps the values the page knows`() = runTest {
        val honk = SettingsHonk.running().now("GET", "/api/v1/config", 200, HonkFixtures.body("config/rv-sample"))
            .now("GET", "/api/v1/dns/rules", 200, HonkFixtures.body("dns-rules/rv-sample"))
        val vm = vm(honk = honk)
        val known = vm.uiState.value
        assertTrue(known.dnsLoaded)
        for (path in listOf("config", "geodata", "runtime/settings")) honk.now("GET", "/api/v1/$path", 503, "{}")
        vm.onResume()
        // The values stay; only the note that the switch's last read failed is new.
        assertEquals(known.copy(settings = known.settings?.copy(subscriptionAutoUpdateUnread = true)), vm.uiState.value)
    }

    @Test
    fun `with the VPN off honk's data shows and the update waits for the connection`() = runTest {
        val vm = vm(engine = FakeEngine())
        assertEquals(RvGeoData(LocalDate.of(2026, 8, 14), connected = false), vm.uiState.value.geoData)
    }

    @Test
    fun `with traffic held the row says the header's word, not 未連線`() = runTest {
        val vm = vm(engine = FakeEngine(Status.Failed(FailureReason.StartFailed, trafficHeld = true)))
        assertEquals(RvGeoData(LocalDate.of(2026, 8, 14), connected = false, away = R.string.vpn_status_failed), vm.uiState.value.geoData)
    }

    @Test
    fun `an update shows Updating at once and follows honk's operation until it ends`() = runTest {
        val replaced = SettingsHonk.geoData(checked = "2026-08-15T10:00:09Z", updated = "2026-08-15T10:00:08Z", modified = "2026-08-15T10:00:08Z").replace("3f5a9c1e", "0a1b2c3d")
        val honk = SettingsHonk.running().now("GET", SettingsHonk.GEODATA_OPERATION, 200, SettingsHonk.geoUpdate(status = "running"))
            .on("GET", SettingsHonk.GEODATA_OPERATION, 200, SettingsHonk.geoUpdate(replaced))
        val vm = vm(honk = honk, poll = 1.seconds)
        assertEquals(RvGeoUpdate.Idle, vm.uiState.value.geoData.update)

        vm.updateGeo()
        assertEquals(RvGeoUpdate.Updating, vm.uiState.value.geoData.update)
        assertEquals(1, honk.calls.count { it.path == SettingsHonk.GEODATA_OPERATION })
        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(RvGeoData(LocalDate.of(2026, 8, 15), RvGeoUpdate.Updated), vm.uiState.value.geoData)
        val reads = honk.calls.size
        advanceTimeBy(5.seconds)
        runCurrent()
        assertEquals("no read after the update ended", reads, honk.calls.size)
    }

    @Test
    fun `an update honk refuses shows the failure on the row, and 重試 asks again`() = runTest {
        val honk = SettingsHonk.running().now("POST", "/api/v1/geodata/update", 500, "").on("POST", "/api/v1/geodata/update", 202, SettingsHonk.GEODATA_QUEUED)
        val vm = vm(honk = honk)
        vm.updateGeo()
        assertEquals(RvGeoUpdate.Failed, vm.uiState.value.geoData.update)

        vm.updateGeo()
        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(RvGeoUpdate.Latest, vm.uiState.value.geoData.update)
    }

    @Test
    fun `an update honk never reports stops being followed and shows the failure`() = runTest {
        val honk = SettingsHonk.running().now("GET", SettingsHonk.GEODATA_OPERATION, 200, SettingsHonk.geoUpdate(status = "running"))
        val vm = vm(honk = honk, poll = 1.seconds, followFor = 1.minutes)
        vm.updateGeo()
        advanceTimeBy(59.seconds)
        runCurrent()
        assertEquals(RvGeoUpdate.Updating, vm.uiState.value.geoData.update)
        advanceTimeBy(2.seconds)
        runCurrent()
        assertEquals(RvGeoUpdate.Failed, vm.uiState.value.geoData.update)
        val reads = honk.calls.size
        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals("no read after it gave up", reads, honk.calls.size)
    }

    @Test
    fun `自動更新 opens on honk's schedule and sends each choice, then reads it again`() = runTest {
        val honk = SettingsHonk.running()
        val vm = GeoIntervalViewModel(NativeSettings(honk), UnconfinedTestDispatcher(testScheduler))
        assertEquals(GeoIntervalState(RvGeoInterval.Daily), vm.state.value)

        honk.now("GET", "/api/v1/runtime/settings", 200, SettingsHonk.runtimeSettings(hours = 168))
        vm.select(RvGeoInterval.Weekly)
        assertEquals(GeoIntervalState(RvGeoInterval.Weekly), vm.state.value)
        assertEquals("PATCH", honk.calls[honk.calls.lastIndex - 1].method)
    }

    @Test
    fun `a schedule honk did not confirm shows what honk reads then, or the one shown when that read fails, with the failure`() = runTest {
        val honk = SettingsHonk.running().now("PATCH", "/api/v1/runtime/settings", 503, UNCONFIRMED)
        val vm = GeoIntervalViewModel(NativeSettings(honk), UnconfinedTestDispatcher(testScheduler))
        honk.now("GET", "/api/v1/runtime/settings", 200, SettingsHonk.runtimeSettings(hours = 168))
        vm.select(RvGeoInterval.Weekly)
        assertEquals(GeoIntervalState(RvGeoInterval.Weekly, RvGeoInterval.Weekly to ErrorCode.Unconfirmed), vm.state.value)

        honk.now("GET", "/api/v1/runtime/settings", 503, "{}")
        vm.select(RvGeoInterval.Daily)
        assertEquals(GeoIntervalState(RvGeoInterval.Weekly, RvGeoInterval.Daily to ErrorCode.Unconfirmed, ErrorCode.Busy), vm.state.value)
    }

    @Test
    fun `自動更新 read again keeps the schedule shown over a passing failure and shows no choice over any other`() = runTest {
        val honk = SettingsHonk.running()
        val vm = GeoIntervalViewModel(NativeSettings(honk), UnconfinedTestDispatcher(testScheduler))
        honk.now("GET", "/api/v1/runtime/settings", 503, "{}")
        vm.load()
        assertEquals(GeoIntervalState(RvGeoInterval.Daily, readFailure = ErrorCode.Busy), vm.state.value)

        honk.now("GET", "/api/v1/runtime/settings", 200, SettingsHonk.runtimeSettings(hours = 168))
        vm.load()
        assertEquals(GeoIntervalState(RvGeoInterval.Weekly), vm.state.value)

        honk.now("GET", "/api/v1/runtime/settings", 404, """{"error":{"code":"resource_not_found","message":"m","details":null},"request_id":"r1"}""")
        vm.load()
        assertEquals(GeoIntervalState(null), vm.state.value)
    }

    @Test
    fun `an auto update switch honk did not confirm shows what honk reads then, or a dash`() = runTest {
        fun auto(on: Boolean) = """{"subscriptions":{"auto_update":$on}}"""
        val honk = SettingsHonk.running().now("GET", "/api/v1/runtime/settings", 200, auto(true)).now("PATCH", "/api/v1/runtime/settings", 503, UNCONFIRMED)
        val vm = vm(honk = honk)
        val drawn = vm.settings
        honk.now("GET", "/api/v1/runtime/settings", 200, auto(false))
        vm.onChange(drawn, drawn.copy(subscriptionAutoUpdate = false))
        assertEquals(false, vm.settings.subscriptionAutoUpdate)

        honk.now("GET", "/api/v1/runtime/settings", 503, "{}")
        vm.onChange(drawn, drawn.copy(subscriptionAutoUpdate = false))
        assertNull(vm.settings.subscriptionAutoUpdate)
        assertTrue("the row says honk could not be read", vm.settings.subscriptionAutoUpdateUnread)
        honk.now("GET", "/api/v1/runtime/settings", 200, auto(false))
        vm.onResume()
        assertNull("a fresh read shows the turn", vm.failedSubscriptionAutoUpdate.value)
        val patches = honk.calls.count { it.method == "PATCH" }
        vm.setSubscriptionAutoUpdate(false, retry = true)
        assertEquals("a retry reads first", patches, honk.calls.count { it.method == "PATCH" })
    }

    @Test
    fun quickAutoUpdateTapsWriteInOrderAndAnOlderRefusalDoesNotUndoTheLatestTap() = runTest {
        val queued = ArrayDeque<Runnable>()
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                queued.addLast(block)
            }
        }
        val path = "/api/v1/runtime/settings"
        fun body(on: Boolean) = """{"subscriptions":{"auto_update":$on}}"""
        val honk = SettingsHonk.running().now("GET", path, 200, body(false)).now("PATCH", path, 503, "{}").on("PATCH", path, 200, "{}")
        val vm = collected(SettingsViewModel(FakeEngine(), NativeSettings(honk), FakeSettingsStore(), io = io))
        while (queued.isNotEmpty()) queued.removeFirst().run()
        for (on in listOf(true, false, true)) {
            val drawn = vm.settings
            vm.onChange(drawn, drawn.copy(subscriptionAutoUpdate = on))
        }
        queued.removeFirst().run()
        val shownAfterFirstRefusal = vm.settings.subscriptionAutoUpdate
        while (queued.isNotEmpty()) queued.removeLast().run()

        assertEquals(listOf(body(true), body(false), body(true)), honk.calls.filter { it.method == "PATCH" }.map { it.body })
        assertEquals(true, shownAfterFirstRefusal)
        assertEquals(true, vm.settings.subscriptionAutoUpdate)
        assertNull(vm.failedSubscriptionAutoUpdate.value)
        honk.now("GET", path, 200, body(true)).now("PATCH", path, 503, "{}")
        vm.settings.let { drawn -> vm.onChange(drawn, drawn.copy(subscriptionAutoUpdate = false)) }
        while (queued.isNotEmpty()) queued.removeFirst().run()
        assertEquals(true, vm.settings.subscriptionAutoUpdate)
        assertEquals(false to ErrorCode.Busy, vm.failedSubscriptionAutoUpdate.value)
        vm.setSubscriptionAutoUpdate(false, retry = true)
        assertEquals("a retry turns nothing before honk answers", true, vm.settings.subscriptionAutoUpdate)
    }

    @Test
    fun aReadStartedBeforeATapDoesNotUndoTheAutoUpdateSwitch() = runTest {
        val queued = ArrayDeque<Runnable>()
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                queued.addLast(block)
            }
        }
        val path = "/api/v1/runtime/settings"
        val honk = SettingsHonk.running().now("GET", path, 200, """{"subscriptions":{"auto_update":false}}""").now("PATCH", path, 200, "{}")
        val vm = collected(SettingsViewModel(FakeEngine(), NativeSettings(honk), FakeSettingsStore(), io = io))
        while (queued.isNotEmpty()) queued.removeFirst().run()

        vm.onResume()
        val drawn = vm.settings
        vm.onChange(drawn, drawn.copy(subscriptionAutoUpdate = true))
        while (queued.isNotEmpty()) queued.removeFirst().run()

        assertEquals(true, vm.settings.subscriptionAutoUpdate)
    }

    @Test
    fun `自動更新 shows no choice and 未連線 while honk does not answer`() = runTest {
        val vm = GeoIntervalViewModel(NativeSettings(SettingsHonk()), UnconfinedTestDispatcher(testScheduler))
        assertEquals(GeoIntervalState(null), vm.state.value)
        val settings = kotlinx.serialization.json.Json.parseToJsonElement(SettingsHonk.RUNTIME_SETTINGS) as kotlinx.serialization.json.JsonObject
        val unsupported = SettingsHonk().on("GET", "/api/v1/runtime/settings", 200, kotlinx.serialization.json.JsonObject(settings - "geodata").toString())
        assertEquals(GeoIntervalState(RvGeoInterval.Unavailable), GeoIntervalViewModel(NativeSettings(unsupported), UnconfinedTestDispatcher(testScheduler)).state.value)
    }

    @Test
    fun `日誌等級's row names the core's level, 資訊 at first, and follows it`() = runTest {
        val core = MutableStateFlow(RvLogLevel.Info)
        val levels = object : LogLevels {
            override val level: StateFlow<RvLogLevel> = core

            override suspend fun set(level: RvLogLevel): Result<Unit> = Result.success(Unit).also { core.value = level }
        }
        val vm = SettingsViewModel(FakeEngine(), NativeSettings(SettingsHonk()), FakeSettingsStore(), levels = levels, io = UnconfinedTestDispatcher(testScheduler))
        assertEquals("before the page collects", RvLogLevel.Info, vm.uiState.value.logLevel)
        collected(vm)
        core.value = RvLogLevel.Debug
        assertEquals(RvLogLevel.Debug, vm.uiState.value.logLevel)
        // 除錯's hour ends: the controller returns to 資訊 by itself.
        core.value = RvLogLevel.Info
        assertEquals(RvLogLevel.Info, vm.uiState.value.logLevel)
        core.value = RvLogLevel.Warn
        assertEquals(RvLogLevel.Warn, vm.uiState.value.logLevel)
    }

    @Test
    fun `a failed tile request opens the sheet, which the page closes`() = runTest {
        val vm = vm(FakeEngine(), FakeSettingsStore(tileAdded = false))
        vm.tileAnswer(TileAnswer.Kept)
        assertFalse(vm.settings.tileSheet)
        vm.tileAnswer(TileAnswer.Failed)
        assertTrue(vm.settings.tileSheet)
        val drawn = vm.settings
        vm.onChange(drawn, drawn.copy(tileSheet = false))
        assertFalse(vm.settings.tileSheet)
    }

    @Test
    fun `the language is read again when the page shows again`() = runTest {
        val store = FakeSettingsStore(languages = "")
        val vm = vm(FakeEngine(), store)
        assertEquals(RvLanguage.System, vm.settings.language)
        store.languages = "en-AU"
        assertEquals(RvLanguage.System, vm.settings.language)
        vm.onResume()
        assertEquals(RvLanguage.English, vm.settings.language)
    }
}

/** honk's answer to a change it may have made anyway: it could not confirm it. */
private const val UNCONFIRMED = """{"error":{"code":"unavailable","details":{"committed":true}}}"""
