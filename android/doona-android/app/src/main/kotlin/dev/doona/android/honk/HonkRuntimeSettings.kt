package dev.doona.android.honk

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * honk's `RuntimeSettings` (`GET /api/v1/runtime/settings`), the part the app reads: [geodata] is there when honk's
 * geodata sources are configurable, [subscriptions] when honk has its state database. Fields the app has no use for are skipped.
 */
@Serializable
internal class RuntimeSettings(
    val geodata: GeoDataSettings? = null,
    val subscriptions: SubscriptionSettings? = null,
    val log: LogSettings? = null,
    @SerialName("dns_log") val dnsLog: DnsLogSettings? = null,
    val flows: FlowSettings? = null,
    val recording: RecordingStates? = null,
)

/** How many queries honk's DNS log keeps. */
@Serializable
internal class DnsLogSettings(@SerialName("max_records") val maxRecords: Int)

/** How many flows honk keeps, and for how long after one ends. */
@Serializable
internal class FlowSettings(@SerialName("max_flows") val maxFlows: Int, @SerialName("retention_seconds") val retentionSeconds: Int)

@Serializable
internal class RecordingStates(val flows: RecorderState, val logs: RecorderState, @SerialName("dns_log") val dnsLog: RecorderState)

/** A recorder's `mode` (`auto`, `on`, `off`), whether the configuration allows it, and whether it records now. */
@Serializable
internal class RecorderState(val allowed: Boolean, val mode: String, val active: Boolean)

/**
 * honk's log level; [levelVersion] names the override a `PATCH` set, which `If-Match` can require, and is null while the
 * level is the configuration's own.
 */
@Serializable
internal class LogSettings(
    val level: String? = null,
    @SerialName("level_version") val levelVersion: String? = null,
    @SerialName("buffered_records") val bufferedRecords: Int? = null,
)

/** honk's `HonkSubscriptionSettings`: whether honk fetches subscriptions on their intervals. */
@Serializable
internal class SubscriptionSettings(@SerialName("auto_update") val autoUpdate: Boolean)

/**
 * honk's `GeoDataSettings`, the part the app reads: where the URL lists come from ([source]: `config`, `override`,
 * `default`), each file's [geosite] and [geoip] URLs in fallback order, the [autoUpdate] schedule and the [download]
 * route. Read-only: a patch cannot set [source].
 */
@Serializable
internal class GeoDataSettings(
    val source: String? = null,
    val geosite: GeoDataSources? = null,
    val geoip: GeoDataSources? = null,
    @SerialName("auto_update") val autoUpdate: GeoDataAutoUpdate? = null,
    val download: GeoDataDownload? = null,
)

/** honk's `GeoDataSources`: the download URLs of one file, in the order honk tries them. */
@Serializable
internal class GeoDataSources(val urls: List<String>)

/** honk's `GeoDataDownload`: how downloads leave the phone (`routing`, `group`, `direct`), and the group's id for `group`. */
@Serializable
internal class GeoDataDownload(val route: String, @SerialName("group_id") val groupId: String? = null)

/** honk's `GeoDataAutoUpdate`: whether honk updates on a schedule, and every how many hours. */
@Serializable
internal class GeoDataAutoUpdate(val enabled: Boolean, @SerialName("interval_hours") val intervalHours: Int = 0, val cron: String? = null)
