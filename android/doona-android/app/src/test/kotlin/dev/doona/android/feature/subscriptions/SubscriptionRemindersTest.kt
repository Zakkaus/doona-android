package dev.doona.android.feature.subscriptions

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.app.SubDetailKey
import dev.doona.android.app.SubscriptionReminders
import dev.doona.android.app.requestedPage
import dev.doona.android.data.settings.AppSettings
import dev.doona.android.data.settings.MemoryPreferences
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class SubscriptionRemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val settings = AppSettings(MemoryPreferences())

    // The sample's Lantern Net ends on 2026-12-31 at 12:00, and Harbor Cloud months later; neither is near its quota.
    private var now = Instant.parse("2026-12-29T00:00:00Z").toEpochMilli()
    private val reminders = SubscriptionReminders(context, PolicyHonkFixtures.rvSample(), settings, Dispatchers.Unconfined) { now }

    @Before
    fun allowNotifications() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun anEndWithin3DaysAndAtLeast90PercentUsedAreDue() {
        val day = 86_400_000L
        fun sub(id: String, used: Int, endsIn: Long?) = RvSubscription(id, id, 1, null, used.toBigInteger(), 100.toBigInteger(), endsIn?.let { now + it })
        val subs = listOf(sub("past", 0, -day), sub("soon", 89, 3 * day), sub("later", 90, 3 * day + 1), sub("open", 120, null))
        assertEquals(
            listOf("past|Expiry", "soon|Expiry", "later|Quota", "open|Quota"),
            dueReminders(subs, now).map { it.tag },
        )
    }

    @Test
    @Config(qualifiers = "en")
    fun aReminderIsPostedOnceAndOpensItsSubscription() = runBlocking {
        reminders.check()
        val posted = manager.activeNotifications.single()
        assertEquals("s2|Expiry", posted.tag)
        assertEquals("Lantern Net", posted.notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(posted.notification.channelId).importance)
        assertEquals(SubDetailKey("s2"), requestedPage(shadowOf(posted.notification.contentIntent).savedIntent))
        manager.cancelAll()
        reminders.check()
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun turnedOffOrNotAllowedNothingIsPostedOrRecorded() = runBlocking {
        settings.setSubscriptionReminders(false)
        reminders.check()
        settings.setSubscriptionReminders(true)
        shadowOf(manager).setNotificationsEnabled(false)
        reminders.check()
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(settings.reminded().isEmpty())
    }
}
