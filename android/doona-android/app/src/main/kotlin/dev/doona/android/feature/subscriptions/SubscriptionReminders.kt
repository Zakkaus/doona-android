package dev.doona.android.feature.subscriptions

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import dev.doona.android.R
import dev.doona.android.app.MainActivity
import dev.doona.android.data.settings.AppSettings
import dev.doona.android.data.settings.LanguageSettings
import dev.doona.android.designsystem.rv.RvFormat
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.ProviderKind
import dev.doona.android.honk.providerRefreshes
import dev.doona.android.vpn.VpnLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import java.io.IOException
import java.math.BigInteger
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/** What a subscription is reminded of: its end date close or past, or its data nearly used up. */
internal enum class ReminderKind { Expiry, Quota }

/** A condition [sub] meets now. */
internal data class DueReminder(val sub: RvSubscription, val kind: ReminderKind) {
    /** One notification per subscription and condition. */
    val tag: String get() = "${sub.id}|${kind.name}"

    /** [tag] with the end date or the quota, so a renewed subscription or another plan is told of again. */
    val key: String get() = "$tag|${if (kind == ReminderKind.Expiry) sub.expiresAtEpochMs else sub.totalBytes}"
}

/** The conditions [subs] meet at [nowEpochMs]: an end within 3 days or past, and at least 90 % of the quota used. */
internal fun dueReminders(subs: List<RvSubscription>, nowEpochMs: Long): List<DueReminder> = subs.flatMap { sub ->
    listOfNotNull(
        DueReminder(sub, ReminderKind.Expiry).takeIf { sub.expiresAtEpochMs != null && sub.expiresAtEpochMs - nowEpochMs <= EXPIRY_AHEAD.inWholeMilliseconds },
        DueReminder(sub, ReminderKind.Quota).takeIf { usedPercent(sub)?.let { it >= QUOTA_PERCENT.toBigInteger() } == true },
    )
}

/** The used share of the quota in whole percent, rounded down; null when honk knows no use or no quota. */
private fun usedPercent(sub: RvSubscription): BigInteger? {
    val total = sub.totalBytes?.takeIf { it.signum() > 0 } ?: return null
    return sub.usedBytes?.multiply(100.toBigInteger())?.divide(total)
}

/**
 * Posts 訂閱提醒 once per subscription and condition, until the condition ends or the subscription changes. With the
 * setting off or notifications not allowed nothing is posted or recorded, and it asks for no permission.
 */
internal class SubscriptionReminders(
    private val context: Context,
    private val api: NativeApi,
    private val settings: AppSettings,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /**
     * Checks once honk answers ([ready]), after each fetch the app makes, when the setting is turned, and every hour,
     * which covers honk's own scheduled fetches and an end date coming closer.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun keepChecking(ready: StateFlow<Boolean>) {
        val hourly = flow {
            while (true) {
                emit(Unit)
                delay(1.hours)
            }
        }
        ready.flatMapLatest { if (it) merge(hourly, providerRefreshes, settings.subscriptionReminders.drop(1).map {}) else emptyFlow() }
            .collect { check() }
    }

    suspend fun check() {
        try {
            if (!settings.subscriptionReminders.first()) return
            val localized = LanguageSettings.localized(context)
            val name = localized.getString(R.string.sub_reminder_channel)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_LOW))
            if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return
            val subs = read() ?: return
            val now = clock()
            val due = dueReminders(subs, now)
            val told = settings.reminded()
            due.filter { it.key !in told }.forEach { manager.notify(it.tag, ID, notice(localized, it, now)) }
            settings.setReminded(due.mapTo(mutableSetOf()) { it.key })
        } catch (e: IOException) {
            VpnLog.warn("subscription reminders: settings failed (${e.javaClass.simpleName})")
        }
    }

    /** honk's subscriptions; null when honk cannot be read, which keeps what was told. */
    private suspend fun read(): List<RvSubscription>? = withContext(io) {
        try {
            NativeCatalog(api).providers().filter { it.kind == ProviderKind.Subscription }.map(::rvSubscription)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VpnLog.warn("subscription reminders: subscriptions unreadable (${e.javaClass.simpleName})")
            null
        }
    }

    private fun notice(localized: Context, due: DueReminder, nowEpochMs: Long): Notification {
        val sub = due.sub
        val body = when (due.kind) {
            ReminderKind.Expiry -> {
                val end = checkNotNull(sub.expiresAtEpochMs)
                if (end <= nowEpochMs) {
                    localized.getString(R.string.sub_reminder_expired)
                } else {
                    val format = RvFormat(localized.resources.configuration.locales[0])
                    localized.getString(R.string.rv_expires, format.expiry(end, nowEpochMs))
                }
            }

            ReminderKind.Quota -> localized.getString(R.string.sub_reminder_quota, checkNotNull(usedPercent(sub)).toString())
        }
        val open = PendingIntent.getActivity(context, 0, MainActivity.subscriptionIntent(context, sub.id), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(localized, CHANNEL)
            .setSmallIcon(R.drawable.ic_duck)
            .setContentTitle(sub.name)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    }

    private companion object {
        const val CHANNEL = "subscription-reminders"
        const val ID = 3
    }
}

private val EXPIRY_AHEAD = 3.days
private const val QUOTA_PERCENT = 90
