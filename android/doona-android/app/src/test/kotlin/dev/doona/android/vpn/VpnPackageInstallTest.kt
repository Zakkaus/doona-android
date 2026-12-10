package dev.doona.android.vpn

import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.net.VpnService
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.Status
import dev.doona.android.engine.trafficHeld
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVpnService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(application = DoonaVpnServiceTest.LifecycleApplication::class, shadows = [DoonaVpnServiceTest.VpnPolicy::class, DoonaVpnServiceTest.VpnBuilder::class])
class VpnPackageInstallTest {
    private val app = ApplicationProvider.getApplicationContext<DoonaVpnServiceTest.LifecycleApplication>()
    private val engine get() = app.container.engine as ServiceEngine

    @Before
    fun grantVpnConsent() = ShadowVpnService.setPrepareResult(null)

    @After
    fun stopEngine() = runBlocking { app.scope.coroutineContext.job.cancelAndJoin() }

    @Test
    fun aSystemStartWithNoAppExtrasUsesTheSavedPerAppPolicy() = withService { service ->
        savePolicy(AppPolicy.OnlyListed, setOf(LISTED))
        assertEquals(Service.START_REDELIVER_INTENT, service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1))
        assertEquals(Status.Failed(FailureReason.NoAllowedApps), awaitSession { it.status is Status.Failed }.status)
        assertTrue(app.core.starts.isEmpty())
    }

    @Test
    fun installingAListedPackageRebuildsAnAllowListTunnel() = assertRebuildOnInstall(AppPolicy.OnlyListed)

    @Test
    fun installingAListedPackageRebuildsAnExcludeListTunnel() = assertRebuildOnInstall(AppPolicy.ExceptListed)

    @Test
    fun installingAPreviouslyListedPackageDoesNotRebuildInAllAppsMode() = withService { service ->
        savePolicy(AppPolicy.All, setOf(LISTED))
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        val running = awaitSession { it.status is Status.Running }
        install(LISTED)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, LISTED)
        assertEquals(running, engine.controller.session.value)
        assertEquals(1, app.establishCalls)
    }

    @Test
    fun reinstallingAListedPackageBuildsANewTun() = withService { service ->
        val running = runListed(service)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, LISTED)
        awaitSession { it.generation > running.generation && it.status is Status.Running }
        assertEquals(2, app.establishCalls)
    }

    @Test
    fun reinstallingAListedPackageWhileTheFailedCoreStopsBuildsANewTunOnTheRetry() = withService { service ->
        val running = runListed(service)
        val stopping = CountDownLatch(1)
        val release = CountDownLatch(1)
        app.core.beforeWatcherExit = {
            stopping.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
        }
        engine.controller.coreStopped(running)
        try {
            assertTrue(stopping.await(5, TimeUnit.SECONDS))
            packageEvent(Intent.ACTION_PACKAGE_ADDED, LISTED)
            assertEquals(Status.Stopping, engine.status.value)
        } finally {
            release.countDown()
        }
        awaitSession { it.status.trafficHeld }
        engine.connect()
        awaitSession { it.generation > running.generation && it.status is Status.Running }
        assertEquals(2, app.establishCalls)
    }

    private fun runListed(service: DoonaVpnService): Session {
        install(LISTED)
        savePolicy(AppPolicy.OnlyListed, setOf(LISTED))
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        return awaitSession { it.status is Status.Running }
    }

    private fun assertRebuildOnInstall(policy: AppPolicy) = withService { service ->
        val existing = "com.example.existing"
        val unlisted = "com.example.unlisted"
        install(existing)
        savePolicy(policy, setOf(existing, LISTED))
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        val running = awaitSession { it.status is Status.Running }

        packageEvent(Intent.ACTION_PACKAGE_ADDED, existing, replacing = true)
        assertEquals(running, engine.controller.session.value)
        install(unlisted)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, unlisted)
        assertEquals(running, engine.controller.session.value)
        packageEvent(Intent.ACTION_PACKAGE_REMOVED, existing)
        assertEquals(running, engine.controller.session.value)

        install(LISTED)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, LISTED)
        val rebuilt = awaitSession { it.generation > running.generation && it.status is Status.Running }
        assertEquals(running.request, rebuilt.request)
        assertEquals(2, app.establishCalls)
    }

    private fun install(name: String) {
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply { packageName = name }
            },
        )
    }

    private fun packageEvent(action: String, name: String, replacing: Boolean = false) {
        app.sendBroadcast(Intent(action, Uri.fromParts("package", name, null)).putExtra(Intent.EXTRA_REPLACING, replacing))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun savePolicy(policy: AppPolicy, packages: Set<String>) = runBlocking {
        engine.setPerApp(PerApp(policy, packages)).getOrThrow()
    }

    private fun awaitSession(ready: (Session) -> Boolean): Session = runBlocking {
        withTimeout(5_000) { engine.controller.session.first(ready) }
    }

    private inline fun withService(test: (DoonaVpnService) -> Unit) {
        val lifecycle = Robolectric.buildService(DoonaVpnService::class.java).create()
        try {
            test(lifecycle.get())
        } finally {
            lifecycle.destroy()
        }
    }

    private companion object {
        const val LISTED = "com.example.listed"
    }
}
