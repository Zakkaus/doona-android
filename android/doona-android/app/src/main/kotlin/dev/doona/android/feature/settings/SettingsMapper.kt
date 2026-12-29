package dev.doona.android.feature.settings

import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.PerApp
import dev.doona.android.feature.model.RvAppPolicy
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.feature.model.RvGeoData
import dev.doona.android.feature.model.RvPerApp
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** The page's per-app setting for the engine's [perApp]: with [installed] read, only the checked apps it holds. */
internal fun rvPerApp(perApp: PerApp, installed: Set<String>? = null) = RvPerApp(
    when (perApp.policy) {
        AppPolicy.All -> RvAppPolicy.All
        AppPolicy.OnlyListed -> RvAppPolicy.Only
        AppPolicy.ExceptListed -> RvAppPolicy.Except
    },
    installed?.let { perApp.packages intersect it } ?: perApp.packages,
)

/**
 * The GeoIP/GeoSite row for honk's [data], null while honk does not answer: honk's date, else the APK's own
 * ([shippedDate], no date at all when that is not a `YYYY-MM-DD` day, which the row shows as a dash rather than
 * ending 設定); without honk the row says 未連線, as an update needs it.
 */
internal fun rvGeoData(data: RvGeoData?, shippedDate: String) =
    data?.let { it.copy(date = it.date ?: releaseDate(shippedDate)) } ?: RvGeoData(releaseDate(shippedDate), connected = false)

/** The day of a `YYYY-MM-DD` release, kept a calendar day so no time zone moves it; null for any other text. */
private fun releaseDate(date: String): LocalDate? = try {
    LocalDate.parse(date)
} catch (_: DateTimeParseException) {
    null
}

internal fun rvDnsUpstream(address: String?): RvDnsUpstream? = RvDnsUpstream.entries.firstOrNull { it.endpoint == address }

/** Compare SemVer precedence; the Git tag may start with `v`. Build metadata does not affect precedence. */
internal fun rvUpdate(current: String, latest: String?): RvUpdate {
    if (latest == null) return RvUpdate.Latest
    val tag = latest.trim().removePrefix("v")
    val have = semVer(current.trim().removePrefix("v")) ?: return RvUpdate.Failed
    val newest = semVer(tag) ?: return RvUpdate.Failed
    return if (newest > have) RvUpdate.Available(tag) else RvUpdate.Latest
}

private const val NUMBER = "(?:0|[1-9][0-9]*)"
private const val PRE_ID = "(?:$NUMBER|[0-9]*[a-zA-Z-][0-9a-zA-Z-]*)"
private val SEM_VER = Regex("""($NUMBER\.$NUMBER\.$NUMBER)(?:-($PRE_ID(?:\.$PRE_ID)*))?(?:\+[0-9a-zA-Z-]+(?:\.[0-9a-zA-Z-]+)*)?""")

private fun semVer(value: String): SemVer? = SEM_VER.matchEntire(value)?.let {
    SemVer(it.groupValues[1].split('.'), it.groups[2]?.value?.split('.').orEmpty())
}

private class SemVer(val core: List<String>, val pre: List<String>) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        for (i in core.indices) {
            compareNumber(core[i], other.core[i]).takeIf { it != 0 }?.let { return it }
        }
        if (pre.isEmpty() || other.pre.isEmpty()) return pre.isEmpty().compareTo(other.pre.isEmpty())
        for (i in 0 until minOf(pre.size, other.pre.size)) {
            val a = pre[i]
            val b = other.pre[i]
            val numericA = a.all(Char::isDigit)
            val numericB = b.all(Char::isDigit)
            val order = when {
                numericA != numericB -> numericB.compareTo(numericA)
                numericA -> compareNumber(a, b)
                else -> a.compareTo(b)
            }
            if (order != 0) return order
        }
        return pre.size.compareTo(other.pre.size)
    }

    private fun compareNumber(a: String, b: String) = if (a.length == b.length) a.compareTo(b) else a.length.compareTo(b.length)
}
