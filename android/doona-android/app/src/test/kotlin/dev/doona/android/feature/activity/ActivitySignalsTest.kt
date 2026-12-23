package dev.doona.android.feature.activity

import dev.doona.android.report.ExitCause
import dev.doona.android.report.VpnDeath
import dev.doona.android.report.VpnDeaths
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** [steadyOnline]: 活動 says the network is down only once it stays down; and which deaths of the VPN it tells. */
@OptIn(ExperimentalCoroutinesApi::class)
class ActivitySignalsTest {
    @Test
    fun `a network down for less than the grace never reads offline, one down longer does`() = runTest {
        // The source starts offline until Android first answers.
        val source = MutableStateFlow(false)
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { steadyOnline(source).collect { seen += it } }
        advanceTimeBy(OFFLINE_GRACE_MS / 2)
        source.value = true
        advanceTimeBy(OFFLINE_GRACE_MS * 2)
        assertEquals(listOf(true), seen)
        // A handover: down for a moment, then up again.
        source.value = false
        advanceTimeBy(OFFLINE_GRACE_MS - 1)
        source.value = true
        assertEquals(listOf(true), seen)
        source.value = false
        advanceTimeBy(OFFLINE_GRACE_MS + 1)
        assertEquals(listOf(true, false), seen)
        source.value = true
        assertEquals(listOf(true, false, true), seen)
    }

    @Test
    fun `a sign-in page is told only once it has stayed for the grace`() = runTest {
        val source = MutableStateFlow(false)
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { steadySignIn(source).collect { seen += it } }
        source.value = true
        advanceTimeBy(OFFLINE_GRACE_MS - 1)
        source.value = false
        assertEquals(listOf(false), seen)
        source.value = true
        advanceTimeBy(OFFLINE_GRACE_MS + 1)
        source.value = false
        assertEquals(listOf(false, true, false), seen)
    }

    @Test
    fun `only a VPN the system stopped is told, until its notice is answered`() = runTest {
        val refusals = ConnectRefusals(VpnDeaths.bySystem)
        assertFalse(refusals.systemStopped.first())
        val told = ExitCause.entries.filter { cause ->
            VpnDeaths.last.value = VpnDeath(0, cause)
            refusals.systemStopped.first()
        }
        assertEquals(listOf(ExitCause.Killed, ExitCause.LowMemory), told)
        VpnDeaths.last.value = VpnDeath(0, ExitCause.Killed)
        refusals.stopAnswered.value = true
        assertFalse(refusals.systemStopped.first())
        VpnDeaths.last.value = null
    }
}
