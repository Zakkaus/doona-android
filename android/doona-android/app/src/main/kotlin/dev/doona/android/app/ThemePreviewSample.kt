package dev.doona.android.app

import dev.doona.android.engine.Status
import dev.doona.android.feature.activity.RvActivityCards
import dev.doona.android.feature.activity.RvActivityState
import dev.doona.android.feature.activity.RvExit
import dev.doona.android.feature.activity.RvMainNode
import dev.doona.android.feature.connections.RvConnection
import dev.doona.android.feature.connections.RvConnectionGroup
import dev.doona.android.feature.connections.RvConnectionNode
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.RV_DEFAULT_APPEARANCE
import dev.doona.android.feature.model.RvAppPolicy
import dev.doona.android.feature.model.RvDay
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.feature.model.RvGeoInterval
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvLanguage
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvPerApp
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.model.RvPolicyRule
import dev.doona.android.feature.model.RvRuleMatch
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.feature.model.RvSettingsState
import dev.doona.android.feature.model.rvNode
import dev.doona.android.feature.model.rvTemplate
import dev.doona.android.feature.policies.RvPolicyProfile
import dev.doona.android.feature.subscriptions.rvSubscription
import dev.doona.android.honk.NodeList
import dev.doona.android.honk.ProviderList
import dev.doona.android.honk.nativeJson
import kotlin.math.sin

/**
 * What 主題's carousel draws: the four tabs connected, on a small honk sample (one subscription of three nodes, as honk's
 * `GET /api/v1/providers` and `GET /api/v1/nodes` answer) mapped to the pages' models as honk's own replies are, with a
 * minute of traffic, two groups, a few rules and three connections. Only the preview uses it; the sandbox's samples stay
 * debug-only.
 */
internal object ThemePreviewSample {
    private val providers = nativeJson.decodeFromString(ProviderList.serializer(), PROVIDERS).providers
    private val byId = providers.associateBy { it.id }

    val nodes: List<RvNode> = nativeJson.decodeFromString(NodeList.serializer(), NODES).nodes.map { rvNode(it, byId, CoreNodePlaces) }
    val subscriptions = providers.map { rvSubscription(it) }

    private val main = nodes.first()

    val state = RvActivityState(
        status = Status.Running(sinceEpochMs = NOW - 2 * HOUR_MS),
        node = RvMainNode(main.id, main.name, main.history.lastOrNull(), failed = false),
        downRate = 2_400_000u,
        upRate = 310_000u,
        downHistory = List(SAMPLES) { (1_600_000 + 900_000 * sin(it / 5.0)).toFloat() },
        upHistory = List(SAMPLES) { (240_000 + 90_000 * sin(it / 4.0 + 1)).toFloat() },
        exit = RvExit("203.0.113.7", NOW - 2 * HOUR_MS),
    )

    val cards = RvActivityCards(
        today = RvDay(down = List(HOURS) { 180_000_000L + 40_000_000L * (it % 5) }, up = List(HOURS) { 22_000_000L + 6_000_000L * (it % 3) }, connections = null),
        nowHour = HOURS.toFloat(),
        yesterdayByNow = 1_900_000_000L,
        nowEpochMs = NOW,
        ruleCount = 14,
        mainNodeId = main.id,
        node = { id -> nodes.firstOrNull { it.id == id } },
        groupKind = { null },
    )

    private val proxy = group("Proxy", RvGroupKind.Select)
    private val auto = group("Auto", RvGroupKind.Auto)

    val profile = RvPolicyProfile(
        main = proxy,
        groups = listOf(auto),
        rules = listOf(
            RvPolicyRule(RvRuleMatch.Domains("youtube.com", 3), auto, bytes = null),
            RvPolicyRule(RvRuleMatch.GeoIp("CN"), group = null, bytes = null),
            RvPolicyRule(RvRuleMatch.Lan, group = null, bytes = null),
            RvPolicyRule(RvRuleMatch.Rest, proxy, bytes = null),
        ),
        ruleCount = 14,
        nodes = nodes,
        subscriptions = subscriptions,
        nowEpochMs = NOW,
        source = RvRuleSource.Template(rvTemplate("cn-direct")),
    )

    val connections = listOf(
        connection("www.youtube.com", "Browser", down = 48_200_000u, up = 1_100_000u, minutes = 3),
        connection("api.github.com", "Code", down = 2_300_000u, up = 420_000u, minutes = 8),
        connection("imap.example.com", "Mail", down = 640_000u, up = 90_000u, minutes = 21),
    )

    val settings = RvSettingsState(
        notifyOnDrop = true,
        perApp = RvPerApp(RvAppPolicy.All, emptySet()),
        appearance = RV_DEFAULT_APPEARANCE,
        dns = RvDnsUpstream.Cloudflare,
        language = RvLanguage.System,
        geoInterval = RvGeoInterval.Weekly,
    )

    private fun group(name: String, kind: RvGroupKind) = RvPolicyGroup("g-$name", RvLabel.Text(name), kind, nodes, main.id)

    private fun connection(host: String, app: String, down: ULong, up: ULong, minutes: Int) = RvConnection(
        id = host,
        host = host,
        port = 443,
        hasDomain = true,
        app = app,
        packageName = "preview.${app.lowercase()}",
        udp = false,
        downBytes = down,
        upBytes = up,
        startedAtEpochMs = NOW - minutes * MINUTE_MS,
        rule = RvRuleMatch.Domains(host, 1),
        ruleIndex = 1,
        group = RvConnectionGroup("Proxy", RvGroupKind.Select),
        node = RvConnectionNode(main.name, main.protocol, main.place),
        end = null,
    )
}

private const val NOW = 1_795_300_000_000L
private const val HOUR_MS = 3_600_000L
private const val MINUTE_MS = 60_000L
private const val SAMPLES = 60
private const val HOURS = 14

private const val PROVIDERS = """
{"providers":[{"id":"s1","name":"Preview","kind":"subscription","url_redacted":null,"node_count":3,
"updated_at":"2026-11-22T09:00:00Z","expires_at":null,"traffic":null,"status":"ok","last_error":null}],"next_cursor":null}
"""

private const val NODES = """
{"observed_at":"2026-11-22T10:00:00Z","nodes":[
{"id":"n-1","name":"Hong Kong 01","protocol":"trojan","stream_transport":"tcp","subscription_tag":"s1","provider_id":"s1",
"group_ids":["g-Proxy"],"health":[{"transport":"tcp","warmth":"cold","state":"healthy","latency_ms":38,"observed_at":"2026-11-22T10:00:00Z","error":null}]},
{"id":"n-2","name":"Tokyo 02","protocol":"vless","stream_transport":"ws","subscription_tag":"s1","provider_id":"s1",
"group_ids":["g-Proxy"],"health":[{"transport":"tcp","warmth":"cold","state":"healthy","latency_ms":64,"observed_at":"2026-11-22T10:00:00Z","error":null}]},
{"id":"n-3","name":"Singapore 03","protocol":"shadowsocks","stream_transport":null,"subscription_tag":"s1","provider_id":"s1",
"group_ids":["g-Proxy"],"health":[]}],"next_cursor":null}
"""
