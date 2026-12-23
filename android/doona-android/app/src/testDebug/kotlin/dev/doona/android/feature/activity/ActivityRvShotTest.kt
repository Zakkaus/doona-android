package dev.doona.android.feature.activity

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_OWN_LINE_SCALE
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.engine.fake.rvSampleEngine
import dev.doona.android.honk.ActivityHonkFixtures
import dev.doona.android.honk.ActivityHonkFixtures.allUnavailable
import dev.doona.android.honk.ActivityHonkFixtures.empty
import dev.doona.android.honk.ActivityHonkFixtures.idle
import dev.doona.android.honk.ActivityHonkFixtures.refusingProbes
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkExamples
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.prototype.rv.RV_EN
import dev.doona.android.prototype.rv.RV_FS200
import dev.doona.android.prototype.rv.RvActivityScreenSample
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.assertWhole
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.rvAnimatorScale
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvRowRules
import dev.doona.android.prototype.rv.rvSampleActivity
import dev.doona.android.prototype.rv.rvShot
import dev.doona.android.prototype.rv.rvText
import dev.doona.android.testing.drawFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/**
 * 活動 as the app draws it: the RV sample as honk serves it ([ActivityHonkFixtures.sample]), with [rvSampleEngine]'s
 * tunnel and mode, through [ActivityViewModel] to the page ([ActivityPage]), at the sample's
 * 10:24 UTC. Goldens `app-rv-activity-*`, beside the prototype's `proto-rv-activity-*`: connected in light, dark, fs200
 * and English, idle, Global mode and loading in light and dark, and each notice the engine can raise, starting and
 * stopping in light, and 更多's sheet in light, dark, fs200 and English. A notice's engine is disconnected,
 * with no traffic, as the prototype's notices are.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class ActivityRvShotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @After
    fun restoreScale() = rvAnimatorScale(1f)

    @Test fun activityLight() = shot("activity")

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    fun activitySimplified() = shot("activity-zh-cn")

    @Test fun activityDark() = shot("activity", dark = true)

    @Test fun activityFs200() = shot("activity", fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun activityEn() = shot("activity-en")

    @Test
    @Config(qualifiers = FULL_PAGE)
    fun activityFullLight() = shot("activity-full", whole = true)

    @Test
    @Config(qualifiers = FULL_PAGE)
    fun activityFullDark() = shot("activity-full", dark = true, whole = true)

    @Test
    @Config(qualifiers = FULL_PAGE_FS200)
    fun activityFullFs200() = shot("activity-full", fontScale = RV_FS200, whole = true)

    /** The smallest font scale whose rows set their values on a line of their own. */
    @Test
    @Config(qualifiers = FULL_PAGE_FS150)
    fun activityFullFs150() = shot("activity-full", fontScale = RV_OWN_LINE_SCALE, whole = true)

    @Test
    @Config(qualifiers = FULL_PAGE_EN)
    fun activityFullEn() = shot("activity-full-en", whole = true)

    /** The prototype's whole page in English, which `proto-rv-activity-full-*` lacks: the approved side of the en panel. */
    @Test
    @Config(qualifiers = FULL_PAGE_EN)
    fun prototypeFullEn() = compose.rvShot("activity-full-en", dark = false, before = { assertWhole() }) {
        RvActivityScreenSample(rvSampleActivity(), onAction = {}, onConnect = {})
    }

    @Test fun idleLight() = shot("activity-idle") { stop(Status.Stopped) }

    @Test fun idleDark() = shot("activity-idle", dark = true) { stop(Status.Stopped) }

    @Test fun globalLight() = shot("activity-global", honk = { on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global")) })

    @Test fun globalDark() = shot("activity-global", dark = true, honk = { on("GET", HonkFixtures.MODE_PATH, 200, HonkFixtures.body("runtime-mode/rv-sample-global")) })

    /** honk publishes no mode: 「—」 for the mode and the main node, the page laid out as in 規則 (w-mode). */
    @Test fun noModeLight() = shot("activity-no-mode", honk = { on("GET", HonkFixtures.MODE_PATH, 503, HonkExamples.UNAVAILABLE) })

    /** Connected, and honk could not tell the public address: 「—」 for it. */
    @Test fun noExitLight() = shot("activity-no-exit", honk = { on("POST", ActivityHonkFixtures.EXIT_IP_PATH, 503, HonkExamples.UNAVAILABLE) })

    /** A node with only IPv6: its longer address. */
    @Test fun exitIpv6Light() = shot("activity-exit-ipv6", honk = { exitIpv6() })

    @Test
    @Config(qualifiers = FULL_PAGE_IPV6)
    fun exitIpv6Fs200() = shot("activity-exit-ipv6", fontScale = RV_FS200, whole = true, honk = { exitIpv6() })

    private fun FakeHonk.exitIpv6() = on("POST", ActivityHonkFixtures.EXIT_IP_PATH, 200, ActivityHonkFixtures.exitIp(ipv4 = null, ipv6 = "2001:db8:85a3:1b2c:8d3e:4f5a:6b7c:8d9e"))

    /** Before the engine is ready the page waits under its skeleton, disconnected as `proto-rv-activity-loading-*` is. */
    @Test fun loadingLight() = shot("activity-loading") { loading() }

    @Test fun loadingDark() = shot("activity-loading", dark = true) { loading() }

    @Test fun startingLight() = shot("activity-starting") { stop(Status.Starting) }

    @Test fun stoppingLight() = shot("activity-stopping") { stop(Status.Stopping) }

    @Test fun failedStartLight() = shot("activity-failed-start") { stop(Status.Failed(FailureReason.StartFailed)) }

    @Test fun heldLight() = held()

    @Test fun heldDark() = held(dark = true)

    @Test fun heldFs200() = held(fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun heldEn() = held("activity-held-en")

    private fun held(screen: String = "activity-held", dark: Boolean = false, fontScale: Float = 1f) =
        shot(screen, dark, fontScale) { stop(Status.Failed(FailureReason.StartFailed, trafficHeld = true, captureRequest = 1)) }

    @Test fun failedNoAppsLight() = shot("activity-failed-no-apps") { stop(Status.Failed(FailureReason.NoAllowedApps)) }

    @Test fun failedIncompatibleLight() = shot("activity-failed-incompatible") { stop(Status.Failed(FailureReason.IncompatibleCore)) }

    @Test fun failedNoNodesLight() = shot("activity-failed-no-nodes") { stop(Status.Failed(FailureReason.StartFailed, ErrorCode.NoNodes)) }

    @Test fun coreStoppedLight() = shot("activity-core-stopped") { stop(Status.Failed(FailureReason.CoreStopped)) }

    @Test fun vpnTakenLight() = shot("activity-vpn-taken") { stop(Status.Failed(FailureReason.Revoked)) }

    @Test fun crashLight() = shot("activity-crash", crash = true) { stop(Status.Stopped) }

    @Test fun offlineLight() = shot("activity-offline", signals = ActivitySignals(online = false)) { stop(Status.Stopped) }

    @Test fun consentDeniedLight() = shot("activity-consent-denied", signals = ActivitySignals(vpnRefused = true)) { stop(Status.Stopped) }

    @Test fun hintPortalLight() = shot("hint-portal", signals = ActivitySignals(signIn = true)) { stop(Status.Stopped) }

    @Test fun notifyDeniedLight() = shot("activity-notify-denied", signals = ActivitySignals(notifyRefused = true)) { stop(Status.Stopped) }

    @Test fun systemStoppedLight() = shot("activity-system-stopped", signals = ActivitySignals(systemStopped = true)) { stop(Status.Stopped) }

    /** A latency test the engine refused: its banner (無法測試延遲, 重試) stands where the notice would. */
    @Test fun failedTestLight() = shot("activity-failed-test", failTest = true)

    @Test fun noNodeLight() = shot("activity-no-node", honk = { allUnavailable() }) { stop(Status.Stopped) }

    @Test fun emptyLight() = emptyActivity()

    @Test fun emptyDark() = emptyActivity(dark = true)

    @Test
    @Config(qualifiers = "+h1120dp")
    fun emptyFs200() = emptyActivity(fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun emptyEn() = emptyActivity("activity-empty-en")

    /** A window with no room for the empty state under the header: it follows the header and the page scrolls. */
    @Test
    @Config(qualifiers = "+w360dp-h640dp")
    fun emptySmall() = emptyActivity("activity-empty-small")

    private fun emptyActivity(screen: String = "activity-empty", dark: Boolean = false, fontScale: Float = 1f) =
        shot(screen, dark, fontScale, honk = { empty() }) { stop(Status.Stopped) }

    /** Connected with no node in honk's catalogue: the state line says so in place of the mode. */
    @Test fun connectedNoNodesLight() = shot("activity-connected-no-nodes", honk = { empty() })

    @Test fun connectedNoNodesDark() = shot("activity-connected-no-nodes", dark = true, honk = { empty() })

    @Test
    @Config(qualifiers = RV_EN)
    fun connectedNoNodesEn() = shot("activity-connected-no-nodes-en", honk = { empty() })

    /** 延遲 tapped while not connected: the page says to connect first, in the notice's place. */
    @Test fun latencyConnectFirstLight() = shot("activity-latency-connect-first", before = { tapLatency() }) { stop(Status.Stopped) }

    @Test fun latencyConnectFirstDark() = shot("activity-latency-connect-first", dark = true, before = { tapLatency() }) { stop(Status.Stopped) }

    /** 延遲 tapped with no node at all. */
    @Test fun latencyAddNodeLight() = shot("activity-latency-add-node", honk = { empty() }, before = { tapLatency() })

    private fun tapLatency() = compose.onAllNodes(hasText(rvText(R.string.rv_action_latency)) and hasClickAction()).onFirst().performClick()

    /** 出站模式's menu over the action, 規則 checked. */
    @Test
    fun modeMenuLight() {
        val model = ActivityViewModel(rvSampleEngine(), ActivityHonkFixtures.sample(), MutableStateFlow(false), Dispatchers.Unconfined, { RvData.nowEpochMs }, { ZoneOffset.UTC }, io = Dispatchers.Unconfined)
        model.load()
        compose.rvShot("activity-mode-menu", dark = false, prefix = "app-rv", windows = true, before = {
            onAllNodes(hasText(rvText(R.string.rv_action_mode)) and hasClickAction()).onFirst().performClick()
        }) {
            ActivityPage(model, crash = null, onConnect = {}, routes = activityTestRoutes())
        }
    }

    @Test fun moreLight() = more()

    @Test fun moreDark() = more(dark = true)

    @Test fun moreFs200() = more(fontScale = RV_FS200)

    @Test
    @Config(qualifiers = RV_EN)
    fun moreEn() = more(english = true)

    /** 更多's menu at the action, a window of its own: it reads the font scale from the configuration, as on a phone. */
    private fun more(dark: Boolean = false, fontScale: Float = 1f, english: Boolean = false) {
        if (fontScale != 1f) RuntimeEnvironment.setFontScale(fontScale)
        val model = ActivityViewModel(rvSampleEngine(), ActivityHonkFixtures.sample(), MutableStateFlow(false), Dispatchers.Unconfined, { RvData.nowEpochMs }, { ZoneOffset.UTC }, io = Dispatchers.Unconfined)
        model.load()
        compose.rvShot("activity-more", dark, fontScale = fontScale, prefix = "app-rv", english = english, windows = true, before = {
            onAllNodes(hasText(rvText(R.string.rv_more)) and hasClickAction()).onFirst().performClick()
        }) {
            ActivityPage(model, crash = null, onConnect = {}, routes = activityTestRoutes())
        }
    }

    /** The engine before it is ready, disconnected. */
    private fun FakeEngine.loading() {
        stop(Status.Stopped)
        ready.value = false
    }

    /** The tunnel at [status]; not running, honk has no traffic ([ActivityHonkFixtures.idle]). */
    private fun FakeEngine.stop(status: Status) {
        this.status.value = status
    }

    private fun shot(
        screen: String,
        dark: Boolean = false,
        fontScale: Float = 1f,
        crash: Boolean = false,
        whole: Boolean = false,
        failTest: Boolean = false,
        signals: ActivitySignals = ActivitySignals(),
        honk: FakeHonk.() -> Unit = {},
        before: () -> Unit = {},
        change: FakeEngine.() -> Unit = {},
    ) {
        val engine = rvSampleEngine().apply(change)
        val api = ActivityHonkFixtures.sample().apply(honk)
        if (engine.status.value !is Status.Running) api.idle()
        if (failTest) api.refusingProbes()
        // The busy bar rests half full at animator scale 0, as in the prototype's starting and stopping goldens.
        if (engine.status.value == Status.Starting || engine.status.value == Status.Stopping) rvAnimatorScale(0f)
        val refusals = ConnectRefusals(flowOf(signals.systemStopped)).apply {
            vpn.value = signals.vpnRefused
            notifications.value = signals.notifyRefused
        }
        val model = ActivityViewModel(engine, api, MutableStateFlow(crash), Dispatchers.Unconfined, { RvData.nowEpochMs }, { ZoneOffset.UTC }, flowOf(signals.online), refusals, io = Dispatchers.Unconfined, signIn = flowOf(signals.signIn))
        model.load()
        if (failTest) model.onAction(ActivityAction.TestLatency)
        compose.rvContent(dark, fontScale) { ActivityPage(model, crash = null, onConnect = {}, routes = activityTestRoutes()) }
        compose.drawFully()
        before()
        compose.drawFully()
        if (whole) compose.assertWhole()
        val variant = when {
            fontScale != 1f -> "fs${(fontScale * PERCENT).toInt()}"
            dark -> "dark"
            else -> "light"
        }
        val name = "app-rv-$screen-$variant"
        compose.rvRowRules(name)
        compose.onRoot().captureToImage().asAndroidBitmap().captureRoboImage("$SHOTS/$name.png")
    }

    private companion object {
        const val PERCENT = 100

        /** Screens as tall as the whole 活動 page, as the prototype's `activity-full` captures use. */
        const val FULL_PAGE = "+h2106dp"
        const val FULL_PAGE_FS150 = "+h2649dp"
        const val FULL_PAGE_FS200 = "+h3091dp"

        /** [FULL_PAGE_FS200] with the longest address, whose end goes under it. */
        const val FULL_PAGE_IPV6 = "+h3173dp"

        /** [RV_EN] as tall as the English page, whose longer words wrap to more lines than the Chinese ones. */
        const val FULL_PAGE_EN = "en-w412dp-h2253dp-notnight-xhdpi"
        val SHOTS: String = System.getProperty("doona.shots") ?: "src/test/screenshots"
    }
}
