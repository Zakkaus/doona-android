package dev.doona.android.vpn

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.net.VpnService
import android.os.Looper
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.data.settings.AppSettings
import dev.doona.android.report.VpnDeaths
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

@RunWith(AndroidJUnit4::class)
@Config(application = TestVpnApplication::class, shadows = [UpdateReceiverTest.CountingPrepare::class])
class UpdateReceiverTest {
    private val app = ApplicationProvider.getApplicationContext<TestVpnApplication>()
    private val notifications = VpnNotifications(app)

    @Before
    fun reset() {
        VpnDeaths.last.value = null
        CountingPrepare.consent = null
        CountingPrepare.calls = 0
    }

    @After
    fun stopEngine() = runBlocking {
        VpnDeaths.last.value = null
        app.scope.coroutineContext.job.cancelAndJoin()
    }

    @Test
    fun anUpdateDuringASessionStartsTheServiceAsAfterAProcessDeath() {
        notifications.markSession(open = true)
        update()
        val started = shadowOf(app).nextStartedService
        assertEquals(DoonaVpnService::class.java.name, started?.component?.className)
        assertNull(started?.action)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun anUpdateAfterTheSessionWasStoppedStartsNothing() {
        notifications.markSession(open = true)
        notifications.markSession(open = false)
        update()
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun anUpdateAfterTheUserStoppedDoonaFromOutsideStartsNothing() = startsNothingAfter("[STOP APP] by user request")

    @Test
    fun anUpdateAfterAForceStopStartsNothing() = startsNothingAfter("[FORCE STOP] from pid 1234")

    private fun startsNothingAfter(description: String) {
        val exit = ApplicationExitInfoBuilder.newBuilder().setPid(Process.myPid()).setProcessName(app.packageName)
            .setReason(ApplicationExitInfo.REASON_USER_REQUESTED).setDescription(description).setTimestamp(1).build()
        shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit)
        notifications.markSession(open = true)
        update()
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun anUpdateWhileAnotherVpnIsUpLeavesItAlone() {
        val manager = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        val other = ShadowNetwork.newInstance(200)
        @Suppress("DEPRECATION") // Robolectric adds a network with its legacy info.
        manager.addNetwork(other, ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_VPN, 0, true, true))
        manager.setNetworkCapabilities(other, ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addTransportType(NetworkCapabilities.TRANSPORT_VPN) })
        notifications.markSession(open = true)
        update()
        assertNull(shadowOf(app).nextStartedService)
        assertEquals("prepare would disconnect the other VPN", 0, CountingPrepare.calls)
    }

    @Test
    fun anUpdateWithoutConsentStartsNothing() {
        CountingPrepare.consent = Intent("dev.doona.test.CONSENT")
        notifications.markSession(open = true)
        update()
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun anUpdateWithASessionAlreadyOpenStartsNothing() {
        notifications.markSession(open = true)
        (app.container.engine as ServiceEngine).controller.requestStart()
        update()
        assertNull(shadowOf(app).nextStartedService)
    }

    /** The new process's start, which takes the mark, then Android's broadcast to it. */
    private fun update() {
        val looper = shadowOf(Looper.getMainLooper())
        notifications.afterProcessStart({ AppSettings.get(app) }) { false }
        app.sendBroadcast(Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(app.packageName))
        looper.idle()
        // The receiver waits on the marks' lane: once that is drained, its answer is queued on the main looper.
        runBlocking { VpnNotifications.previousDeath() }
        looper.idle()
    }

    @Implements(VpnService::class)
    class CountingPrepare {
        companion object {
            var consent: Intent? = null
            var calls = 0

            @JvmStatic
            @Implementation
            fun prepare(context: Context): Intent? {
                calls++
                return consent
            }
        }
    }
}
