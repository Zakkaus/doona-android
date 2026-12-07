package dev.doona.android.feature.subscriptions

import dev.doona.android.feature.model.RvSubscription
import java.math.BigInteger
import kotlin.time.Duration.Companion.days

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
internal fun usedPercent(sub: RvSubscription): BigInteger? {
    val total = sub.totalBytes?.takeIf { it.signum() > 0 } ?: return null
    return sub.usedBytes?.multiply(100.toBigInteger())?.divide(total)
}

private val EXPIRY_AHEAD = 3.days
private const val QUOTA_PERCENT = 90
