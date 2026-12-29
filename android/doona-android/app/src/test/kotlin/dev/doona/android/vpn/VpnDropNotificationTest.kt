package dev.doona.android.vpn

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.data.settings.AppSettings
import dev.doona.android.data.settings.LanguageSettings
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import dev.doona.android.engine.Traffic
import dev.doona.android.engine.TunnelExit
import dev.doona.android.engine.TunnelExitCode
import dev.doona.android.feature.activity.MainOutbound
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.honk.RestoreOffer
import dev.doona.android.honk.startFailureText
import dev.doona.android.report.AppEvents
import dev.doona.android.report.ExitCause
import dev.doona.android.report.VpnDeath
import dev.doona.android.report.VpnDeaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder
import org.robolectric.shadows.ShadowProcess

@RunWith(AndroidJUnit4::class)
class VpnDropNotificationTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settings by lazy { AppSettings(AppSettings.store(scope) { folder.root.resolve("settings.preferences_pb") }) }
    private val notifications = VpnNotifications(context)

    @Before
    fun allowNotifications() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.createChannel()
        ShadowProcess.setPid(1234)
    }

    @After
    fun closeSettings() = scope.cancel()

    @Test
    @Config(sdk = [31], qualifiers = "en")
    @OptIn(ExperimentalCoroutinesApi::class)
    fun languageChangesReplaceTheSameOngoingNotification() = runTest {
        // Below API 33 the receiver of the notification's visibility needs the permission androidx.core declares.
        shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        var subscriptions = 0
        backgroundScope.launch { notifications.keepCurrent(MutableStateFlow(Session(1, Status.Starting, request = 1)), flowOf(null).onStart { subscriptions++ }) }
        for ((tags, title, action) in listOf(Triple("", "Connecting…", "Disconnect"), Triple("zh-TW", "連線中…", "中斷連線"), Triple("", "Connecting…", "Disconnect"))) {
            LanguageSettings.setLanguageTags(context, tags)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            testScheduler.advanceTimeBy(2_000)
            testScheduler.runCurrent()
            val posted = manager.activeNotifications.single()
            assertEquals(VpnNotifications.ID, posted.id)
            assertEquals(title, posted.notification.extras.getString(Notification.EXTRA_TITLE))
            assertEquals(action, posted.notification.actions.single().title)
            assertEquals(LanguageSettings.localized(context).getString(R.string.vpn_channel_name), manager.getNotificationChannel(posted.notification.channelId).name)
            assertEquals(LanguageSettings.localized(context).getString(R.string.vpn_drop_channel_name), manager.getNotificationChannel("vpn-drop").name)
        }
        assertEquals(1, subscriptions)
    }

    @Test
    @Config(qualifiers = "en")
    fun ratesAreWrittenAsTheAppWritesALiveRate() {
        val text = notifications.text(Status.Running(sinceEpochMs = 0), Traffic(upRate = 0, downRate = 1_234_567))
        assertEquals("Up 0.0 kB/s, down 1.2 MB/s", text?.body)
    }

    @Test
    @Config(qualifiers = "en")
    fun theRunningTitleNamesTheModeAndTheMainNode() {
        fun title(status: Status, outbound: MainOutbound?) = notifications.text(status, null, outbound)?.title
        val running = Status.Running(sinceEpochMs = 0)
        assertEquals("Rule / Hong Kong 02", title(running, MainOutbound(RvRouteMode.Rule, "Hong Kong 02")))
        assertEquals("Direct", title(running, MainOutbound(RvRouteMode.Direct, null)))
        assertEquals("Connected", title(running, MainOutbound(null, null)))
        assertEquals("Connecting…", title(Status.Starting, MainOutbound(RvRouteMode.Rule, "Hong Kong 02")))
    }

    @Test
    @Config(qualifiers = "en")
    fun aHeldTunnelShowsFailureAndDisconnectWithoutRates() {
        val status = Status.Failed(FailureReason.StartFailed, trafficHeld = true)
        val note = notifications.ongoing(checkNotNull(notifications.text(status, Traffic(50, 100))), request = 1)
        assertEquals("Connection failed", note.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Traffic routed through the VPN is paused.", note.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("Disconnect", note.actions.single().title)
        assertTrue(note.actions.single().isAuthenticationRequired)
        assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun losingRouteCoverageReplacesThePausedNotificationWithoutWaitingForRates() = runTest {
        val paused = Status.Failed(FailureReason.StartFailed, trafficHeld = true)
        val session = MutableStateFlow(Session(1, paused, request = 1))
        backgroundScope.launch { notifications.keepCurrent(session, flowOf(null), flowOf(null)) }
        testScheduler.runCurrent()

        fun body() = manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TEXT)

        assertEquals(context.getString(R.string.vpn_failure_traffic_held), body())

        session.value = session.value.copy(status = paused.copy(routesCovered = false))
        testScheduler.runCurrent()
        assertEquals(context.getString(R.string.vpn_failure_start_failed), body())
    }

    @Test
    fun theOngoingNotificationShowsConnectingWhileWaitingToRecover() = runTest {
        val session = MutableStateFlow(Session(1, Status.Running(0), request = 1))
        backgroundScope.launch { notifications.keepCurrent(session, flowOf(null), flowOf(null)) }
        testScheduler.runCurrent()
        fun posted() = manager.activeNotifications.single { it.id == VpnNotifications.ID }.notification

        assertEquals(context.getString(R.string.vpn_status_running), posted().extras.getString(Notification.EXTRA_TITLE))

        session.value = Session(2, Status.Failed(FailureReason.CoreStopped), recovering = true, request = 1)
        testScheduler.runCurrent()

        assertEquals(context.getString(R.string.vpn_status_starting), posted().extras.getString(Notification.EXTRA_TITLE))
        assertTrue(posted().flags and Notification.FLAG_ONGOING_EVENT != 0)

        val held = Status.Failed(FailureReason.CoreStopped, trafficHeld = true, tunnelExit = TunnelExit(TunnelExitCode.WorkerPanic, null))
        session.value = Session(3, held, recovering = true, request = 1)
        testScheduler.runCurrent()
        assertEquals(context.getString(R.string.vpn_status_starting), posted().extras.getString(Notification.EXTRA_TITLE))
        assertNull(posted().extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun disconnectNamesTheSessionThatEndsOnceItsRequestIsGone() = runTest {
        val session = MutableStateFlow(Session(1, Status.Running(0), request = 1))
        backgroundScope.launch { notifications.keepCurrent(session, flowOf(null), flowOf(null)) { 1 } }
        testScheduler.runCurrent()
        session.value = Session(2, Status.Stopping, request = 0)
        testScheduler.runCurrent()

        val posted = manager.activeNotifications.single().notification
        assertEquals(context.getString(R.string.vpn_status_stopping), posted.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(shadowOf(posted.actions.single().actionIntent).savedIntent.filterEquals(DoonaVpnService.stopIntent(context, 1)))
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun noOngoingNotificationIsPostedAfterTheSessionsNotificationWasCancelled() = runTest {
        val session = MutableStateFlow(Session(1, Status.Running(sinceEpochMs = 0), request = 1))
        backgroundScope.launch { notifications.keepCurrent(session, flowOf(null), flowOf(null)) }
        testScheduler.runCurrent()
        assertEquals(1, manager.activeNotifications.size)

        // The service ended: a late update of the Stopping status must not bring the notification back.
        notifications.cancel()
        session.value = session.value.copy(status = Status.Stopping)
        testScheduler.runCurrent()
        assertTrue(manager.activeNotifications.isEmpty())

        // A new foreground start posts again and updates follow.
        notifications.resume()
        manager.notify(VpnNotifications.ID, notifications.ongoing(Status.Starting, request = 2))
        session.value = Session(2, Status.Running(sinceEpochMs = 1), request = 2)
        testScheduler.runCurrent()
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test
    fun theOngoingNotificationIsReportedMissingUntilItIsPosted() {
        assertFalse(notifications.posted())
        manager.notify(VpnNotifications.ID, notifications.ongoing(Status.Running(sinceEpochMs = 0), request = 1))
        assertTrue(notifications.posted())
    }

    @Test
    fun theRefreshGoesToTheVpnService() {
        DoonaVpnService.refreshNotification(context)
        assertEquals(DoonaVpnService::class.java.name, shadowOf(context).nextStartedService?.component?.className)
    }

    @Test
    fun unexpectedFailureIsDismissibleAndKeepsTheFailureReason() = runBlocking {
        notifications.showDrop(Session(1, Status.Failed(FailureReason.CoreStopped)), settings, { null }) { true }
        val posted = manager.activeNotifications.single()
        assertNotEquals(VpnNotifications.ID, posted.id)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, manager.getNotificationChannel(posted.notification.channelId).importance)
        assertEquals(context.getString(R.string.vpn_failure_core_stopped), posted.notification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(posted.notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    @Test
    fun aProcessStartTakesAwayTheOngoingNotificationAKilledProcessLeft() {
        manager.notify(VpnNotifications.ID, notifications.ongoing(Status.Running(sinceEpochMs = 0), request = 1))
        notifications.afterProcessStart({ settings }) { true }
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun aProcessStartStopsTheForegroundServiceAKilledProcessLeftButNotAPendingStart() {
        leaveService(pendingStart = true)
        notifications.afterProcessStart({ settings }) { true }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNull(shadowOf(context).nextStoppedService)

        leaveService(pendingStart = false)
        notifications.afterProcessStart({ settings }) { true }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(DoonaVpnService::class.java.name, shadowOf(context).nextStoppedService?.component?.className)
    }

    @Test
    fun aSessionItsProcessDiedInIsToldOnceAtTheNextStart() = runBlocking {
        val died = context.getString(R.string.vpn_failure_core_stopped)
        notifications.markSession(open = true)
        notifications.markSession(open = false)
        notifications.showDeath({ settings }) { true }
        assertTrue(manager.activeNotifications.isEmpty())

        notifications.markSession(open = true)
        notifications.showDeath({ settings }) { false }
        notifications.showDeath({ settings }) { true }
        assertTrue("a session that started meanwhile took the mark", manager.activeNotifications.isEmpty())

        // Another process's exit is not its end: only the relaunch time is known.
        exit(ApplicationExitInfo.REASON_USER_REQUESTED, at = 0, pid = Process.myPid() + 1)
        notifications.markSession(open = true)
        val relaunch = System.currentTimeMillis()
        notifications.showDeath({ settings }) { true }
        assertEquals(died, manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(checkNotNull(VpnDeaths.last.value).atEpochMs >= relaunch)
        manager.cancelAll()
        notifications.showDeath({ settings }) { true }
        assertTrue(manager.activeNotifications.isEmpty())

        val forceStop = System.currentTimeMillis() + 60_000
        exit(ApplicationExitInfo.REASON_USER_REQUESTED, forceStop, "[FORCE STOP] from pid 1234")
        notifications.markSession(open = true)
        notifications.showDeath({ settings }) { true }
        val stopped = context.getString(R.string.vpn_drop_force_stopped)
        assertEquals(stopped, manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(VpnDeath(forceStop, ExitCause.ForceStopped), VpnDeaths.last.value)
        assertEquals("session: ended with its process (cause=ForceStopped)" to forceStop, AppEvents.snapshot().last().let { it.text to it.atEpochMs })
        manager.cancelAll()

        settings.setNotifyOnDrop(false)
        exit(ApplicationExitInfo.REASON_SIGNALED, forceStop + 1)
        notifications.markSession(open = true)
        notifications.showDeath({ settings }) { true }
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals("事件 has the drop the notice setting kept quiet", VpnDeath(forceStop + 1, ExitCause.Killed), VpnDeaths.last.value)
    }

    @Test
    fun aClockSetBackDuringTheSessionDoesNotHideItsExit() = runBlocking {
        notifications.markSession(open = true)
        val died = System.currentTimeMillis() - 60_000
        exit(ApplicationExitInfo.REASON_LOW_MEMORY, died)
        exit(ApplicationExitInfo.REASON_CRASH, died + 120_000, pid = Process.myPid() + 1)
        notifications.showDeath({ settings }) { true }
        assertEquals(VpnDeath(died, ExitCause.LowMemory), VpnDeaths.last.value)
    }

    @Test
    fun eachExitReasonHasItsWords() {
        val cases = listOf(
            Triple(ApplicationExitInfo.REASON_USER_REQUESTED, "[FORCE STOP] from pid 1234", ExitCause.ForceStopped),
            Triple(ApplicationExitInfo.REASON_USER_REQUESTED, "[STOP APP] by user request", ExitCause.UserRequested),
            Triple(ApplicationExitInfo.REASON_USER_REQUESTED, null, ExitCause.UserRequested),
            Triple(ApplicationExitInfo.REASON_SIGNALED, null, ExitCause.Killed),
            Triple(ApplicationExitInfo.REASON_LOW_MEMORY, null, ExitCause.LowMemory),
            Triple(ApplicationExitInfo.REASON_CRASH, null, ExitCause.Crashed),
            Triple(ApplicationExitInfo.REASON_CRASH_NATIVE, null, ExitCause.Crashed),
            Triple(ApplicationExitInfo.REASON_ANR, null, ExitCause.Anr),
            Triple(ApplicationExitInfo.REASON_USER_STOPPED, null, ExitCause.Unknown),
            Triple(ApplicationExitInfo.REASON_OTHER, null, ExitCause.Unknown),
            Triple(null, null, ExitCause.Unknown),
        )
        for ((reason, description, cause) in cases) assertEquals(cause, ExitCause.of(reason, description))
    }

    /** Android's record of this app's process ending with [reason] [at] a time. */
    private fun exit(reason: Int, at: Long, description: String = "", pid: Int = Process.myPid()) {
        val info = ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(context.applicationInfo.processName)
            .setPid(pid)
            .setReason(reason)
            .setTimestamp(at)
            .setDescription(description)
            .build()
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(info)
    }

    @Test
    fun explicitStopAndSupersededDropAreSilentButRevocationAlerts() = runBlocking {
        notifications.showDrop(Session(1, Status.Stopped), settings, { null }) { true }
        val revoked = Session(2, Status.Failed(FailureReason.Revoked))
        notifications.showDrop(revoked, settings, { null }) { false }
        assertTrue(manager.activeNotifications.isEmpty())
        notifications.showDrop(revoked, settings, { null }) { true }
        assertEquals(
            context.getString(R.string.vpn_drop_revoked),
            manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TEXT),
        )
    }

    @Test
    fun turningOffThePreferenceSuppressesUnexpectedDrops() = runBlocking {
        settings.setNotifyOnDrop(false)
        val failure = Session(1, Status.Failed(FailureReason.CoreStopped))
        notifications.showDrop(failure, settings, { null }) { true }
        assertTrue(manager.activeNotifications.isEmpty())

        settings.setNotifyOnDrop(true)
        notifications.showDrop(failure, settings, { null }) { true }
        assertEquals(context.getString(R.string.vpn_failed_title), manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun anUnreadablePreferenceDoesNotOptTheUserIn() = runBlocking {
        folder.newFolder("settings.preferences_pb")
        notifications.showDrop(Session(1, Status.Failed(FailureReason.CoreStopped)), settings, { null }) { true }
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    @Config(qualifiers = "en")
    fun aConfigurationHonkRefusedSaysWhyWhateverTheDropSettingAndOffersTheRestoreOnlyWithAnEarlierRevision() = runBlocking {
        settings.setNotifyOnDrop(false)
        val refused = Session(5, Status.Failed(FailureReason.StartFailed), startError = """{"kind":"unsupported_feature","setting":"global.x"}""", request = 4)
        notifications.showDrop(refused, settings, { null }) { true }
        val plain = manager.activeNotifications.single().notification
        assertEquals(context.getString(R.string.vpn_config_unusable_title), plain.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(context.getString(R.string.vpn_config_unsupported_at, "global.x"), plain.extras.getString(Notification.EXTRA_TEXT))
        assertNull(plain.actions)

        notifications.showDrop(refused, settings, { RestoreOffer(head = 3, target = 2) }) { true }
        val action = manager.activeNotifications.single().notification.actions.single()
        assertTrue(action.isAuthenticationRequired)
        assertEquals(context.getString(R.string.vpn_action_restore), action.title)
        val sent = shadowOf(action.actionIntent).savedIntent
        assertTrue(sent.filterEquals(DoonaVpnService.restoreIntent(context, RestoreOffer(3, 2), 4)))
        assertEquals(mapOf("head" to 3L, "target" to 2L, "request" to 4L), sent.extras!!.keySet().associateWith { sent.extras!!.getLong(it) })
    }

    @Test
    @Config(qualifiers = "en")
    fun aRefusalForAPassingReasonIsAnOrdinaryDropWithNoRestore() = runBlocking {
        settings.setNotifyOnDrop(false)
        val refused = Session(5, Status.Failed(FailureReason.StartFailed), startError = """{"kind":"resource_budget","message":"/data/x"}""", request = 4)
        notifications.showDrop(refused, settings, { RestoreOffer(head = 3, target = 2) }) { true }
        assertTrue(manager.activeNotifications.isEmpty())

        settings.setNotifyOnDrop(true)
        notifications.showDrop(refused, settings, { RestoreOffer(head = 3, target = 2) }) { true }
        val shown = manager.activeNotifications.single().notification
        assertEquals(context.getString(R.string.vpn_failed_title), shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(context.getString(R.string.vpn_config_over_memory), shown.extras.getString(Notification.EXTRA_TEXT))
        assertNull(shown.actions)
    }

    @Test
    @Config(qualifiers = "en")
    fun eachKindOfRefusalHasItsOwnWordsAndNoneQuotesHonksMessage() {
        val cases = mapOf(
            """{"kind":"config_invalid","diagnostics":[{"file":"config.dae","line":12}]}""" to context.getString(R.string.vpn_config_unusable_at, "config.dae", 12L),
            """{"kind":"unsupported_feature","setting":"global.tproxy_port"}""" to context.getString(R.string.vpn_config_unsupported_at, "global.tproxy_port"),
            """{"kind":"unsupported_feature"}""" to context.getString(R.string.vpn_config_unsupported),
            """{"kind":"resource_budget"}""" to context.getString(R.string.vpn_config_over_memory),
            """{"kind":"tunnel_io","message":"secret"}""" to context.getString(R.string.vpn_failure_tunnel_io),
            """{"kind":"internal"}""" to context.getString(R.string.vpn_failure_internal),
            """{"kind":"from_a_newer_honk"}""" to context.getString(R.string.vpn_config_unusable_generic),
            "not json" to context.getString(R.string.vpn_config_unusable_generic),
        )
        for ((error, text) in cases) assertEquals(error, text, context.startFailureText(error))
    }

    @Test
    fun recoveryAtOpenOffersTheRestoreForNoStartOfTheUsers() {
        notifications.showRecovery(RestoreOffer(head = 3, target = 2))
        val sent = shadowOf(manager.activeNotifications.single().notification.actions.single().actionIntent).savedIntent
        assertEquals(VpnNotifications.NO_REQUEST, sent.getLongExtra("request", -1))
        manager.cancelAll()
        notifications.showRecovery(null)
        assertNull(manager.activeNotifications.single().notification.actions)
    }

    @Test
    fun restoreIdentityRejectsReplacedExtrasAndDropsAnEarlierProcessesRequest() {
        val offer = RestoreOffer(5, 3)
        val intent = DoonaVpnService.restoreIntent(context, offer, 2)
        assertEquals(offer to 2L, DoonaVpnService.restoreRequest(intent))
        assertFalse(intent.filterEquals(DoonaVpnService.restoreIntent(context, RestoreOffer(5, 2), 2)))
        assertNull(DoonaVpnService.restoreRequest(Intent(intent).putExtra("request", 3L)))
        assertNull(DoonaVpnService.restoreRequest(Intent(intent).putExtra("target", 2L)))
        assertEquals(offer to VpnNotifications.NO_REQUEST, DoonaVpnService.restoreRequest(Intent(intent).setIdentifier("another-process:5:3:2")))
        assertNull(DoonaVpnService.restoreRequest(Intent(intent).setIdentifier("another-process:5:3:3")))
    }

    @Test
    fun aRestoreThatRanTakesTheNotificationAway() {
        notifications.showRecovery(RestoreOffer(head = 3, target = 2))
        notifications.dismissUnusable()
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    @Config(qualifiers = "en")
    fun aForegroundStartRefusedAfterARestoreAsksTheUserToConnect() {
        notifications.showStartRefused()
        val shown = manager.activeNotifications.single().notification
        assertEquals(context.getString(R.string.vpn_start_blocked_title), shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(context.getString(R.string.vpn_failure_foreground_refused), shown.extras.getString(Notification.EXTRA_TEXT))
    }

    /**
     * The service the last process ran, left in the foreground with its notification. Android lists it only as a start
     * waiting to run ([pendingStart]); with no process and nothing to run it is left out.
     */
    private fun leaveService(pendingStart: Boolean) {
        val ongoing = notifications.ongoing(Status.Running(sinceEpochMs = 0), request = 1)
        ongoing.flags = ongoing.flags or Notification.FLAG_FOREGROUND_SERVICE
        manager.notify(VpnNotifications.ID, ongoing)
        val service = ActivityManager.RunningServiceInfo().apply {
            this.service = ComponentName(context, DoonaVpnService::class.java)
            started = true
            foreground = true
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setServices(if (pendingStart) listOf(service) else emptyList())
    }
}
