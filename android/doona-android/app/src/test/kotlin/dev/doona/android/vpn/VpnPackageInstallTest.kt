package dev.doona.android.vpn

import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.net.VpnService
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.Status
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowVpnService
import java.util.concurrent.CountDownLatch

@RunWith(AndroidJUnit4::class)
@Config(application = TestVpnApplication::class, shadows = [TestVpnPolicy::class, TestVpnBuilder::class, VpnPackageInstallTest.UninstallAwarePackageManager::class])
class VpnPackageInstallTest {
    private val app = ApplicationProvider.getApplicationContext<TestVpnApplication>()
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
    fun enablingLockdownRestartsHonkOnTheSameTunWithTheSavedExclusions() = withService { service ->
        install(LISTED, 10201)
        savePolicy(AppPolicy.ExceptListed, setOf(LISTED))
        val start = Intent(VpnService.SERVICE_INTERFACE)
        service.onStartCommand(start, 0, 1)
        awaitSession { it.status is Status.Running }

        Shadow.extract<TestVpnPolicy>(service).lockdown = true
        service.onStartCommand(start, 0, 2)
        awaitSession { it.status is Status.Running }
        assertEquals(listOf("replaceAppRoutingPolicy", "start", "stop", "replaceAppRoutingPolicy", "start"), app.core.events)
        assertEquals(1, app.establishCalls)
        assertEquals(FakeCore.AppPolicyCall(ResolvedAppPolicy.MODE_BYPASS_LISTED, listOf(10201)), app.core.appPolicies.last())
    }

    @Test
    @Config(shadows = [DoonaVpnServiceGatesTest.FromFdParcelFileDescriptor::class])
    fun connectingWithLockdownAlreadyOnRefusesAppDirect() = withService { service ->
        install(LISTED, 10201)
        savePolicy(AppPolicy.OnlyListed, setOf(LISTED))
        app.underlyingRef.set(ShadowNetwork.newInstance(77))
        val policy = Shadow.extract<TestVpnPolicy>(service).apply {
            alwaysOn = true
            lockdown = true
        }
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        awaitSession { it.status is Status.Running }
        assertEquals(FakeCore.AppPolicyCall(ResolvedAppPolicy.MODE_PROXY_ONLY_LISTED, listOf(1051, 1073, 10201)), app.core.appPolicies.last())
        assertFalse(service.protector.protectFor(42, SocketProtector.PURPOSE_APP_DIRECT))

        policy.lockdown = false
        notifyLockdown()
        assertTrue(service.protector.protectFor(42, SocketProtector.PURPOSE_APP_DIRECT))
    }

    @Test
    @Config(shadows = [DoonaVpnServiceGatesTest.FromFdParcelFileDescriptor::class])
    fun lockdownWhileStoppingAfterCoreDeathRefusesAppDirectOnRecovery() = withService { service ->
        install(LISTED, 10201)
        savePolicy(AppPolicy.ExceptListed, setOf(LISTED))
        app.underlyingRef.set(ShadowNetwork.newInstance(77))
        val policy = Shadow.extract<TestVpnPolicy>(service).apply { alwaysOn = true }
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        awaitSession { it.status is Status.Running }
        assertTrue(service.protector.protectFor(42, SocketProtector.PURPOSE_APP_DIRECT))

        val release = CountDownLatch(1)
        app.core.stopGate = release
        try {
            app.core.failure.complete("""{"epoch":1}""")
            awaitSession { it.status == Status.Stopping }
            policy.lockdown = true
            notifyLockdown()
        } finally {
            release.countDown()
        }
        awaitSession { it.status is Status.Running }
        assertEquals(1, app.establishCalls)
        assertFalse(service.protector.protectFor(42, SocketProtector.PURPOSE_APP_DIRECT))
    }

    @Test
    fun lockdownNotificationsRebuildOnceOnEntryAndOnlySyncOnExit() = withService { service ->
        val policy = Shadow.extract<TestVpnPolicy>(service).apply { alwaysOn = true }
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        val initial = awaitSession { it.status is Status.Running }

        policy.lockdown = true
        notifyLockdown()
        val locked = awaitSession { it.status is Status.Running && it.generation > initial.generation }
        notifyLockdown()
        policy.lockdown = false
        notifyLockdown()
        awaitPolicies(3)
        notifyLockdown()
        // The save waits behind all queued swaps: one on exit, none for duplicate notifications.
        savePolicy(AppPolicy.All, emptySet())
        assertEquals(initial.generation + 1, locked.generation)
        assertEquals(locked, engine.controller.session.value)
        assertEquals(2, app.core.starts.size)
        assertEquals(4, app.core.appPolicies.size)
        assertEquals(1, app.establishCalls)
    }

    @Test
    fun theEngineTellsLockdownOnlyWhileTheSessionRuns() = withService { service ->
        val policy = Shadow.extract<TestVpnPolicy>(service).apply { alwaysOn = true }
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        val initial = awaitSession { it.status is Status.Running }
        assertFalse(engine.lockdown.value)

        policy.lockdown = true
        notifyLockdown()
        awaitSession { it.status is Status.Running && it.generation > initial.generation }
        assertTrue(engine.lockdown.value)
        policy.lockdown = false
        notifyLockdown()
        assertFalse(engine.lockdown.value)

        policy.lockdown = true
        notifyLockdown()
        assertTrue(engine.lockdown.value)
        engine.disconnect()
        awaitSession { it.status == Status.Stopped }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(engine.lockdown.value)
    }

    @Test
    fun perAppSaveBeforeLockdownNotificationRebuildsWithTheNewExclusion() = withService { service ->
        install(LISTED, 10201)
        val policy = Shadow.extract<TestVpnPolicy>(service).apply { alwaysOn = true }
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        awaitSession { it.status is Status.Running }

        policy.lockdown = true
        savePolicy(AppPolicy.ExceptListed, setOf(LISTED))
        val locked = engine.controller.session.value
        assertEquals(2, app.core.starts.size)
        assertEquals(FakeCore.AppPolicyCall(ResolvedAppPolicy.MODE_BYPASS_LISTED, listOf(10201)), app.core.appPolicies.last())
        notifyLockdown()
        assertEquals(locked, engine.controller.session.value)
    }

    private fun notifyLockdown() {
        app.contentResolver.notifyChange(Settings.Secure.getUriFor("always_on_vpn_lockdown"), null, 0)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun installingAListedPackageHotSwapsAllowListPolicyWithoutRebuildingTun() = assertHotSyncOnInstall(AppPolicy.OnlyListed, ResolvedAppPolicy.MODE_PROXY_ONLY_LISTED)

    @Test
    fun installingAListedPackageHotSwapsExcludeListPolicyWithoutRebuildingTun() = assertHotSyncOnInstall(AppPolicy.ExceptListed, ResolvedAppPolicy.MODE_BYPASS_LISTED)

    @Test
    fun installingAPreviouslyListedPackageDoesNothingInAllAppsMode() = withService { service ->
        savePolicy(AppPolicy.All, setOf(LISTED))
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        val running = awaitSession { it.status is Status.Running }
        val policiesBefore = app.core.appPolicies.size
        install(LISTED, 10201)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, LISTED)
        assertEquals(running, engine.controller.session.value)
        assertEquals(1, app.establishCalls)
        assertEquals(policiesBefore, app.core.appPolicies.size)
    }

    @Test
    fun uninstallingLastAllowedPackageFailsClosedWithNoAllowedApps() = withService { service ->
        install(LISTED, 10201)
        savePolicy(AppPolicy.OnlyListed, setOf(LISTED))
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        awaitSession { it.status is Status.Running }
        shadowOf(app.packageManager).removePackage(LISTED)
        packageEvent(Intent.ACTION_PACKAGE_REMOVED, LISTED)
        assertEquals(Status.Failed(FailureReason.NoAllowedApps), awaitSession { it.status is Status.Failed }.status)
        assertEquals(1, app.establishCalls)
    }

    private fun assertHotSyncOnInstall(policy: AppPolicy, expectedMode: Int) = withService { service ->
        val existing = "com.example.existing"
        val existingUids = if (policy == AppPolicy.OnlyListed) listOf(1051, 1073, 10101) else listOf(10101)
        val unlisted = "com.example.unlisted"
        install(existing, 10101)
        savePolicy(policy, setOf(existing, LISTED))
        service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1)
        val running = awaitSession { it.status is Status.Running }
        val beforePolicies = app.core.appPolicies.size

        packageEvent(Intent.ACTION_PACKAGE_ADDED, existing, replacing = true)
        install(unlisted, 10102)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, unlisted)
        assertEquals(beforePolicies, app.core.appPolicies.size)

        install(LISTED, 10201)
        packageEvent(Intent.ACTION_PACKAGE_ADDED, LISTED)
        awaitPolicies(beforePolicies + 1)
        assertEquals("no TUN rebuild on package install", 1, app.establishCalls)
        assertEquals(running.generation, engine.controller.session.value.generation)
        assertEquals(FakeCore.AppPolicyCall(expectedMode, existingUids + 10201), app.core.appPolicies.last())

        // Removing one of two listed packages hot-updates UIDs without rebuilding TUN.
        shadowOf(app.packageManager).removePackage(LISTED)
        packageEvent(Intent.ACTION_PACKAGE_REMOVED, LISTED)
        awaitPolicies(beforePolicies + 2)
        assertEquals(1, app.establishCalls)
        assertEquals(FakeCore.AppPolicyCall(expectedMode, existingUids), app.core.appPolicies.last())
    }

    private fun install(name: String, uid: Int) {
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    this.uid = uid
                }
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

    private fun awaitPolicies(count: Int) = runBlocking {
        withTimeout(5_000) { while (app.core.appPolicies.size < count) delay(10) }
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

    @Implements(className = "android.app.ApplicationPackageManager")
    class UninstallAwarePackageManager : ShadowApplicationPackageManager() {
        @Implementation
        override fun getPackageUid(packageName: String, flags: Int): Int = getApplicationInfo(packageName, flags).uid
    }
}
