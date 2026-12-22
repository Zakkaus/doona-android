package dev.doona.android.honk

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The running generation's traffic and DNS rules through honk's native API, each list complete and in evaluation order,
 * ending with its fallback. Rule ids hold within one [HonkRules.generationId] only. Blocking: run on `Dispatchers.IO`.
 */
internal class NativeRouting(private val api: NativeApi) {
    fun rules(): HonkRules = api.read("GET", "/api/v1/rules", HonkRules.serializer())

    fun fallbackOutbound(): String = api.read("GET", "/api/v1/rules", FallbackOnly.serializer()).fallback.outbound

    fun dnsRules(): HonkDnsRules = api.read("GET", "/api/v1/dns/rules", HonkDnsRules.serializer())

    fun dnsUpstreams(): HonkDnsUpstreams = api.read("GET", "/api/v1/x-honk/dns/upstreams", HonkDnsUpstreams.serializer())

    /** How the running generation would route [input], simulated without dialing or resolving (`resolve: none`). */
    fun trace(input: HonkTraceInput): HonkTrace =
        api.read("POST", "/api/v1/routing/trace", HonkTrace.serializer(), nativeJson.encodeToString(HonkTraceRequest.serializer(), HonkTraceRequest(input)))

    /**
     * Whether honk's last reload left its files unloaded: they did not pass admission, so honk still runs the generation
     * before them, and the rules read are not the ones on disk.
     */
    fun sourcesRejected(): Boolean = api.read("GET", "/api/v1/runtime", HonkRuntimeReload.serializer()).lastReload?.rejected == true
}

/** The part of `GET /runtime` the rule pages read. */
@Serializable
internal class HonkRuntimeReload(@SerialName("last_reload") val lastReload: HonkLastReload?)

/** A reload that failed with nothing committed ([HonkReloadDetails.committed] false) kept the generation before it. */
@Serializable
internal class HonkLastReload(val status: String, val error: HonkReloadError?) {
    val rejected: Boolean get() = status == "failed" && error?.details?.committed == false
}

@Serializable
internal class HonkReloadError(val details: HonkReloadDetails? = null)

@Serializable
internal class HonkReloadDetails(val committed: Boolean? = null, val diagnostics: List<HonkDiagnostic> = emptyList())

@Serializable
internal class HonkRules(
    @SerialName("generation_id") val generationId: String,
    val rules: List<HonkRule>,
    val fallback: HonkRuleFallback,
    @SerialName("fallback_anchor") val fallbackAnchor: HonkFallbackAnchor? = null,
)

@Serializable
private class FallbackOnly(val fallback: HonkRuleFallback)

/** [expression] displays the condition, or the whole fallback. It is not the rule's write format. */
@Serializable
internal class HonkRule(
    @SerialName("rule_id") val id: String,
    val index: Int,
    val expression: String,
    val outbound: String,
    val must: Boolean,
    val source: HonkSourceAt?,
    val kind: String,
    /** The bytes honk tracked under this rule in this generation. */
    @SerialName("upload_bytes") val uploadBytes: String,
    @SerialName("download_bytes") val downloadBytes: String,
) {
    val isFallback: Boolean get() = kind == FALLBACK

    /** Both ways' bytes, [Long.MAX_VALUE] once they pass it. */
    val bytes: Long get() = (uploadBytes.toBigInteger() + downloadBytes.toBigInteger()).min(Long.MAX_VALUE.toBigInteger()).toLong()
}

@Serializable
internal class HonkRuleFallback(val outbound: String, val source: HonkSourceAt?)

/**
 * Where a rule is written: the source by its id from `GET /config`, at a 1-based [line] and byte [column]; [span] covers
 * the statement in the bytes [sha256] hashes.
 */
@Serializable
internal class HonkSourceAt(
    val file: String,
    @SerialName("source_id") val sourceId: String,
    val line: Int,
    val column: Int?,
    val span: HonkSpan? = null,
    @SerialName("content_sha256") val sha256: String? = null,
)

/** Where a section takes a new rule before its fallback: [insertAt] is a zero-width span before its closing brace. */
@Serializable
internal class HonkFallbackAnchor(
    @SerialName("source_id") val sourceId: String,
    @SerialName("content_sha256") val sha256: String,
    @SerialName("section_span") val sectionSpan: HonkSpan,
    @SerialName("insert_at") val insertAt: HonkSpan,
)

/**
 * honk's DNS rules in one of its two forms: the [request] and [response] lists, or, when [flat], the [routing] table, and
 * those lists then hold honk's defaults only. Either form can have a [nodeHost] table and named [resolvers].
 */
@Serializable
internal class HonkDnsRules(
    @SerialName("generation_id") val generationId: String,
    val request: List<HonkDnsRule>,
    val response: List<HonkDnsRule>,
    @SerialName("request_fallback_anchor") val requestFallbackAnchor: HonkFallbackAnchor? = null,
    @SerialName("response_fallback_anchor") val responseFallbackAnchor: HonkFallbackAnchor? = null,
    val routing: List<HonkDnsTableRule> = emptyList(),
    @SerialName("node_host") val nodeHost: List<HonkDnsTableRule> = emptyList(),
    val resolvers: List<HonkDnsResolver> = emptyList(),
) {
    /** Whether the configuration has the flat form, which honk refuses to mix with `request` and `response` blocks. */
    val flat: Boolean get() = routing.isNotEmpty()

    /** Whether something but [request] and [response] can name a DNS server. */
    val namesElsewhere: Boolean get() = flat || nodeHost.isNotEmpty() || resolvers.isNotEmpty()
}

/** A named resolver and its [response] rules, none when it has no such table. */
@Serializable
internal class HonkDnsResolver(val resolver: String, val response: List<HonkDnsTableRule>)

/** A rule of a flat table. Without a [source], [expression] is honk's JSON for it, not the text of a file. */
@Serializable
internal class HonkDnsTableRule(val expression: String, val source: HonkSourceAt?, val kind: String) {
    val isFallback: Boolean get() = kind == FALLBACK
}

/** [action] is `upstream`, `reject`, `accept` or `requery`; [upstream] names the upstream the first and last go to. */
@Serializable
internal class HonkDnsRule(
    @SerialName("rule_id") val id: String,
    val index: Int,
    val expression: String,
    val action: String,
    val upstream: String?,
    val source: HonkSourceAt?,
    val kind: String,
) {
    val isFallback: Boolean get() = kind == FALLBACK
}

/** `GET /x-honk/dns/upstreams`: the running generation's DNS upstreams. */
@Serializable
internal class HonkDnsUpstreams(@SerialName("generation_id") val generationId: String, val upstreams: List<HonkDnsUpstream>)

/** [scheme] is `udp`, `tcp`, `tls`, `https`, `h3` or `quic`; the path itself is left out, [pathPresent] says there is one. */
@Serializable
internal class HonkDnsUpstream(
    val name: String,
    val scheme: String,
    val host: String?,
    val port: Int?,
    @SerialName("path_present") val pathPresent: Boolean,
    val source: HonkDeclarationSource?,
)

/** A destination to trace: [domain] or [dstIp] (at least one), its port and transport. */
@Serializable
internal class HonkTraceInput(
    val network: Transport,
    @SerialName("dst_port") val dstPort: Int,
    val domain: String? = null,
    @SerialName("dst_ip") val dstIp: String? = null,
)

@Serializable
private class HonkTraceRequest(val input: HonkTraceInput)

@Serializable
internal class HonkTrace(@SerialName("generation_id") val generationId: String, val evaluations: List<HonkEvaluation>)

/**
 * One destination address's verdict: [outbound] is null when [decision] is `indeterminate`, as a rule before the winner
 * needs an input the trace lacks. [rules] are in evaluation order, each `matched`, `not_matched`, `indeterminate` or
 * `skipped` (not reached).
 */
@Serializable
internal class HonkEvaluation(val decision: String, val outbound: String?, @SerialName("missing_inputs") val missingInputs: List<String>, val rules: List<HonkRuleEvaluation>)

@Serializable
internal class HonkRuleEvaluation(@SerialName("rule_id") val ruleId: String, val result: String, @SerialName("missing_inputs") val missingInputs: List<String> = emptyList())

private const val FALLBACK = "fallback"
