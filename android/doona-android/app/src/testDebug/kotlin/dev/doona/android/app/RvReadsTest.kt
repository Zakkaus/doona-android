package dev.doona.android.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import dev.doona.android.engine.fake.FakeInstalledApps
import dev.doona.android.feature.connections.ConnectionsRoute
import dev.doona.android.feature.connections.ConnectionsViewModel
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.policies.RvReadOnReturn
import dev.doona.android.feature.settings.DnsRoute
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import dev.doona.android.prototype.rv.rvChange
import dev.doona.android.prototype.rv.rvContent
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * When a page in the app's host reads honk: once as it comes in, before its push has ended, and once each time it shows
 * again, from a page over it or from another app; while either hides it, it polls nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvReadsTest {
    @get:Rule
    val compose = createComposeRule()

    /** The app's own lifecycle, which the test moves as another app coming over it would. */
    private val app = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private lateinit var stack: MutableList<NavKey>
    private val honk: FakeHonk = PolicyHonkFixtures.rvSample().apply { on("GET", CONNECTIONS, 200, HonkFixtures.body("connections/connections-sample")) }
    private val connections = ConnectionsViewModel(honk, FakeInstalledApps(), CoreNodePlaces, { NOW }, io = Dispatchers.Unconfined)
    private var returns = 0

    private fun start() = compose.rvContent(dark = false) {
        CompositionLocalProvider(LocalLifecycleOwner provides app) {
            val backStack = rememberNavBackStack(ActivityKey)
            stack = backStack
            RvNavHost(backStack, Modifier.fillMaxSize()) {
                entry<ActivityKey> { BasicText("activity") }
                entry<DnsKey> { DnsRoute(honk, onBack = {}, onServers = {}, onRules = {}) }
                entry<ConnectionsKey> { ConnectionsRoute(connections, NOW, onOpen = {}, onTab = {}) }
                entry<RulesKey> { RvReadOnReturn { returns++ } }
                entry<GroupKey> { BasicText("group") }
            }
        }
    }

    private fun onUi(block: () -> Unit) {
        compose.runOnIdle(block)
        compose.waitForIdle()
    }

    private fun move(to: Lifecycle.State) = onUi { app.lifecycle.currentState = to }

    private fun reads(path: String) = honk.calls.count { it.path == path }

    private fun waitForReads(n: Int) {
        compose.waitUntil(WAIT_MS) { reads(DNS) >= n }
        compose.waitForIdle()
        assertEquals("reads", n, reads(DNS))
    }

    @Test
    fun aPageReadsOnceDuringItsPushAndAgainOnEachReturn() {
        start()
        compose.mainClock.autoAdvance = false
        compose.rvChange { stack.push(DnsKey) }
        compose.mainClock.advanceTimeBy(EARLY_MS)
        compose.waitUntil(WAIT_MS) { reads(DNS) == 1 }
        compose.mainClock.autoAdvance = true
        waitForReads(1)

        onUi { stack.push(GroupKey("g")) }
        assertEquals("covered, it reads nothing", 1, reads(DNS))
        onUi { stack.removeAt(stack.lastIndex) }
        waitForReads(2)

        move(Lifecycle.State.CREATED)
        assertEquals("behind another app, it reads nothing", 2, reads(DNS))
        move(Lifecycle.State.RESUMED)
        waitForReads(3)
    }

    @Test
    fun aPageThatReadsOnReturnDoesSoOncePerReturn() {
        start()
        onUi { stack.push(RulesKey) }
        assertEquals("not on its first visit", 0, returns)
        onUi { stack.push(GroupKey("g")) }
        onUi { stack.removeAt(stack.lastIndex) }
        assertEquals("from the page over it", 1, returns)
        onUi {
            stack.push(GroupKey("g"))
            stack.push(DnsKey)
        }
        onUi { stack.removeAt(stack.lastIndex) }
        assertEquals("not while one is still over it", 1, returns)
        onUi { stack.removeAt(stack.lastIndex) }
        assertEquals("from two pages up", 2, returns)
        move(Lifecycle.State.CREATED)
        move(Lifecycle.State.RESUMED)
        assertEquals("from another app", 3, returns)
    }

    @Test
    fun thePollStopsWhileThePageIsCoveredOrTheAppIsAway() {
        start()
        onUi { stack.push(ConnectionsKey) }
        assertTrue("shown, it polls", polls())
        onUi { stack.push(GroupKey("g")) }
        assertTrue("covered, it does not", !polls())
        onUi { stack.removeAt(stack.lastIndex) }
        assertTrue("shown again, it does", polls())
        move(Lifecycle.State.CREATED)
        assertTrue("behind another app, it does not", !polls())
    }

    /** Whether a read asked of 連線 is made. */
    private fun polls(): Boolean {
        val before = reads(CONNECTIONS)
        onUi { connections.refresh.trySend(Unit) }
        return reads(CONNECTIONS) > before
    }

    private companion object {
        const val DNS = "/api/v1/dns/rules"
        const val CONNECTIONS = "/api/v1/connections?limit=1000&detail=full"
        const val NOW = 1_700_000_000_000L

        /** Well before a push ends ([dev.doona.android.designsystem.rv.RvMotion]'s is about 440 ms). */
        const val EARLY_MS = 100L
        const val WAIT_MS = 5_000L
    }
}
