package dev.doona.android.feature.model

import androidx.compose.runtime.Immutable
import dev.doona.android.honk.HonkUsage
import java.math.BigInteger
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One day by the hour from midnight, oldest first; the last hour is the current one, still filling. The lists are
 * copied on construction, so a caller's mutable list cannot change the day afterwards, and two days with the same
 * hours are equal.
 */
@ConsistentCopyVisibility
@Immutable
internal data class RvDay private constructor(val down: List<Long>, val up: List<Long>, val connections: List<Long>?) {
    val downTotal = down.sum()
    val upTotal = up.sum()
    val total = downTotal + upTotal

    /** Both directions together, hour by hour. */
    val hours: List<Long> = down.zip(up) { d, u -> d + u }

    val quiet = total == 0L

    companion object {
        operator fun invoke(down: List<Long>, up: List<Long>, connections: List<Long>?) = RvDay(down.toList(), up.toList(), connections?.toList())
    }
}

/**
 * honk's hour buckets ([usage]) as local days in [zone], each of [HOURS_PER_DAY] hours. A bucket goes wholly to the local
 * date and hour its start falls in, so a UTC hour that straddles a local half hour (+05:30) is not split, and the hour a
 * DST change repeats holds both. Hours honk stored before it counted connections read zero: those with bytes ahead of the
 * first count are not zeros, so a day holding one has no connections.
 */
internal fun rvUsageDays(usage: HonkUsage, zone: ZoneId): Map<LocalDate, RvDay> {
    val days = HashMap<LocalDate, Triple<LongArray, LongArray, LongArray>>()
    val uncounted = HashSet<LocalDate>()
    // The buckets are oldest first; once one has a count, a later zero is an hour that opened no connection.
    var counting = false
    for (bucket in usage.buckets) {
        val start = OffsetDateTime.parse(bucket.bucketStart).atZoneSameInstant(zone)
        val date = start.toLocalDate()
        val (down, up, connections) = days.getOrPut(date) { Triple(LongArray(HOURS_PER_DAY), LongArray(HOURS_PER_DAY), LongArray(HOURS_PER_DAY)) }
        val received = bucket.downloadBytes.toLong()
        val sent = bucket.uploadBytes.toLong()
        down[start.hour] += received
        up[start.hour] += sent
        connections[start.hour] += bucket.connections
        counting = counting || bucket.connections > 0
        if (!counting && (received > 0 || sent > 0)) uncounted += date
    }
    return days.mapValues { (date, day) -> RvDay(day.first.asList(), day.second.asList(), day.third.asList().takeUnless { date in uncounted }) }
}

/** [now]'s day of [days] from midnight through its current hour, which is still filling; zero where honk stored nothing. */
internal fun rvUsageToday(days: Map<LocalDate, RvDay>, now: ZonedDateTime): RvDay {
    val day = days[now.toLocalDate()]
    val hours = now.hour + 1
    val none = List(hours) { 0L }
    return RvDay(day?.down?.take(hours) ?: none, day?.up?.take(hours) ?: none, if (day == null) none else day.connections?.take(hours))
}

/**
 * The connection running now: when it started, its bytes each way in each hour of the day it spans (zero before it
 * started), its fastest second each way, and its last minute, one rate per second. The lists are copied on
 * construction, so a caller's mutable list cannot change the session afterwards.
 */
@ConsistentCopyVisibility
@Immutable
internal data class RvSession private constructor(
    val startEpochMs: Long,
    val nowEpochMs: Long,
    val downByHour: List<Long>,
    val upByHour: List<Long>,
    val peakDown: Float,
    val peakUp: Float,
    val minuteDown: List<Float>,
    val minuteUp: List<Float>,
) {
    val seconds = (nowEpochMs - startEpochMs) / MS_PER_SECOND

    /** The averages divide by at least one second, so a session that has just started has no infinite rate. */
    private val perSecond = seconds.coerceAtLeast(1L).toDouble()
    val downTotal = downByHour.sum()
    val upTotal = upByHour.sum()
    val averageDown = downTotal / perSecond
    val averageUp = upTotal / perSecond

    companion object {
        operator fun invoke(
            startEpochMs: Long,
            nowEpochMs: Long,
            downByHour: List<Long>,
            upByHour: List<Long>,
            peakDown: Float,
            peakUp: Float,
            minuteDown: List<Float>,
            minuteUp: List<Float>,
        ) = RvSession(startEpochMs, nowEpochMs, downByHour.toList(), upByHour.toList(), peakDown, peakUp, minuteDown.toList(), minuteUp.toList())
    }
}

/** Today's bytes that left through a proxy and directly, for the 分流比例 card; together they are the day's total. */
@Immutable
internal data class RvSplit(val proxyBytes: BigInteger, val directBytes: BigInteger) {
    val proxyShare = if (proxyBytes.signum() == 0) 0f else (proxyBytes.toDouble() / (proxyBytes + directBytes).toDouble()).toFloat()
}

private const val MS_PER_SECOND = 1_000L
private const val HOURS_PER_DAY = 24
