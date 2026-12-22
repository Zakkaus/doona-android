package dev.doona.android.feature.diagnostics

import dev.doona.android.R
import dev.doona.android.designsystem.rv.SEPARATOR
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.policies.isFallbackRule
import dev.doona.android.honk.epochMs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// A step of a flow's trace in words (FlowStep in honk's API). Only the fields a user can use give a row: honk's ids, nulls
// and empty values give none, and a value doona has no word for stays as honk writes it.

/** [o] as the trace shows it; [udp] and [dst] are its flow's, which the input and dial mode steps need. */
internal fun flowStep(o: JsonObject, udp: Boolean, dst: String?, names: Map<String, String>): RvFlowStep {
    val stage = o.text("stage").orEmpty()
    val data = o.obj("data")
    val facts = Facts(data)
    when (stage) {
        "input" -> facts.input(udp)
        "route" -> facts.route()
        "datapath" -> facts.datapath()
        "dial_mode" -> facts.dialMode(dst)
        "dns" -> facts.dns()
        "dns_policy" -> facts.dnsPolicy()
        "reroute" -> facts.reroute()
        "outbound" -> facts.outbound(names)
        "connection" -> facts.connection()
        else -> facts.unknown()
    }
    val title = STAGES[stage]?.let(RvLabel::Res) ?: RvLabel.Text(stage)
    return RvFlowStep(title, o.text("observed_at")?.let(::epochMs), o.text("elapsed_us")?.toLongOrNull(), facts.rows)
}

/** The rows of one step's [data], in the order they are added; a null value adds none. */
private class Facts(val data: JsonObject) {
    val rows = mutableListOf<RvFact>()

    fun add(label: RvLabel, value: RvLabel?) {
        if (value != null) rows += RvFact(label, value)
    }

    fun add(label: Int, value: RvLabel?) = add(RvLabel.Res(label), value)

    fun plain(label: Int, value: String?) = add(label, value?.let(RvLabel::Text))

    /** The [field]'s value in words. */
    fun word(label: Int, field: String, from: JsonObject = data) = add(label, from.text(field)?.let { wordOf(field, it) })
}

private fun Facts.input(udp: Boolean) {
    val values = data.obj("values")
    plain(R.string.rv_report_device, values.text("src"))
    plain(R.string.rv_diag_step_target_address, values.text("dst"))
    plain(R.string.rv_policy_kind_domain, values.text("domain"))
    word(R.string.rv_diag_step_domain_source, "domain_source", values)
    plain(R.string.rv_nodes_protocol, if (udp) "UDP" else "TCP")
    add(RvLabel.Text("UID"), values.text("uid")?.let(RvLabel::Text))
}

private fun Facts.route() {
    word(R.string.rv_diag_step_chain, "chain")
    word(R.string.rv_diag_step_plane, "plane")
    val matched = data.objects("rules").firstOrNull { it.text("rule_id") == data.text("rule_id") }?.text("expression")
    add(R.string.rv_mode_rule, matched?.let { if (isFallbackRule(it)) RvLabel.Res(R.string.rv_policy_rest) else RvLabel.Text(it) })
    plain(R.string.rv_service_outbound, data.text("outbound"))
    add(RvLabel.Text("must"), data.text("must")?.let { wordOf("boolean", it) })
    word(R.string.rv_dns_action, "dns_action")
}

private fun Facts.datapath() {
    word(R.string.rv_diag_step_plane, "plane")
    word(R.string.rv_dns_action, "action")
    word(R.string.rv_diag_step_reason, "reason")
    word(R.string.rv_log_error, "error")
}

/** 撥號目標 reads `domain → name:port` or `ip → address:port`, the port the flow's own. */
private fun Facts.dialMode(dst: String?) {
    val target = when (val kind = data.text("effective_target")) {
        "domain" -> data.text("domain")?.let { domain -> RvLabel.Text(kind + ARROW + domain + dst?.let { ":" + it.substringAfterLast(':') }.orEmpty()) }
        "ip" -> dst?.let { RvLabel.Text(kind + ARROW + it) }
        else -> null
    }
    add(R.string.rv_diag_step_dial_target, target ?: data.text("effective_target")?.let { wordOf("effective_target", it) })
    word(R.string.rv_diag_step_verification, "verification")
}

private fun Facts.dns() {
    plain(R.string.rv_sub_name, data.text("name"))
    plain(R.string.rv_diag_type, data.text("qtype"))
    word(R.string.rv_diag_step_purpose, "purpose")
    answeredBy()
    val transport = data.text("upstream_transport")?.let { TRANSPORTS[it] ?: it }
    plain(R.string.rv_diag_upstream, listOfNotNull(data.text("upstream"), transport).joined())
    word(R.string.rv_diag_state, "status")
    val chosen = data.text("selected_ip")
    if (chosen != null) {
        plain(R.string.rv_diag_step_chosen_ip, chosen)
    } else {
        plain(R.string.rv_dns_server_address, data.strings("addresses").joined())
    }
    word(R.string.rv_log_error, "error")
}

/** honk names a source while still asking it, so the row needs an answer; a `servfail` is one. */
private fun Facts.answeredBy() {
    if (data.text("status") in UNANSWERED || data.text("error") !in setOf(null, "servfail")) return
    val stale = RvLabel.Res(R.string.rv_diag_step_stale_cache).takeIf { data.text("cache") == "stale" }
    add(R.string.rv_diag_step_answered_by, stale ?: data.text("source")?.let { wordOf("source", it) })
}

/** What decided comes from the last step that names it: the resolver that answered, a node host's target, or the cache. */
private fun Facts.dnsPolicy() {
    plain(R.string.rv_sub_name, data.text("name"))
    word(R.string.rv_diag_step_event, "event")
    val steps = data.objects("steps")
    fun last(step: String, field: String) = steps.lastOrNull { it.text("step") == step }?.obj("value")?.text(field)
    val resolver = last("response", "resolver")
    // One node_host step per record type, and a type without an address has a null target.
    val targets = steps.filter { it.text("step") == "node_host" }.mapNotNull { it.obj("value").text("target") }.distinct().joined()
    when {
        resolver != null -> plain(R.string.rv_diag_resolver, resolver)
        targets != null -> plain(R.string.rv_diag_step_decided_target, targets)
        steps.any { it.text("step") == "cache_hit" } -> add(R.string.rv_diag_step_answered_by, RvLabel.Res(R.string.rv_diag_cache))
    }
}

private fun Facts.reroute() {
    add(R.string.rv_diag_step_rerouted, data.text("performed")?.let { wordOf("boolean", it) })
    word(R.string.rv_diag_step_reason, "reason")
}

/** 出站 reads `outbound → node`; the path goes from the outbound through each group's pick to the node. */
private fun Facts.outbound(names: Map<String, String>) {
    val out = data.text("effective_outbound") ?: data.text("routed_outbound")
    val node = data.text("leaf_node_name") ?: data.text("leaf_node_id")?.let { names[it] ?: it }
    plain(R.string.rv_service_outbound, listOfNotNull(out, node.takeIf { it != out }).joinToString(ARROW).ifEmpty { null })
    val picks = data.objects("selection_path").mapNotNull { pick -> pick.text("member_name") ?: pick.text("member_id")?.let { names[it] ?: it } }
    if (picks.isNotEmpty()) plain(R.string.rv_diag_step_selection_path, (listOfNotNull(out) + picks).joinToString(ARROW))
    plain(R.string.rv_diag_step_decided_target, data.text("target"))
    word(R.string.rv_diag_state, "status")
    word(R.string.rv_log_error, "error")
}

/** The reason stands in for a milestone honk does not name, and says why a flow ended. */
private fun Facts.connection() {
    add(R.string.rv_diag_state, data.text("state")?.let(::connectionState))
    val milestone = data.text("milestone")?.takeIf { it != "unknown" }
    add(R.string.rv_diag_step_milestone, milestone?.let { wordOf("milestone", it) })
    if (milestone == null || milestone == "terminal") word(R.string.rv_diag_step_reason, "reason")
    word(R.string.rv_log_error, "error")
}

private fun connectionState(state: String): RvLabel =
    RvFlowState.entries.firstOrNull { it.name.equals(state, ignoreCase = true) }?.let { RvLabel.Res(it.label) } ?: RvLabel.Text(state)

/** A stage doona does not know: its plain fields and lists under honk's names, without ids. */
private fun Facts.unknown() = data.keys.filterNot { it.endsWith("_id") || it.endsWith("_ids") }.forEach { key ->
    add(RvLabel.Text(key), (data.text(key) ?: data.strings(key).joined())?.let(RvLabel::Text))
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }

private fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())

private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

private fun JsonObject.strings(key: String): List<String> = (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

private fun List<String>.joined(): String? = joinToString(SEPARATOR).ifEmpty { null }

private fun wordOf(field: String, value: String): RvLabel = WORDS[field]?.get(value)?.let(RvLabel::Res) ?: LITERALS[value]?.let(RvLabel::Text) ?: RvLabel.Text(value)

private const val ARROW = " → "

private val UNANSWERED = setOf("started", "joined", "cancelled")

private val STAGES = mapOf(
    "input" to R.string.rv_diag_step_input,
    "route" to R.string.rv_diag_step_route,
    "datapath" to R.string.rv_diag_datapath,
    "dial_mode" to R.string.rv_diag_step_dial_mode,
    "dns" to R.string.rv_diag_dns_query,
    "dns_policy" to R.string.rv_diag_step_dns_policy,
    "reroute" to R.string.rv_diag_step_reroute,
    "outbound" to R.string.rv_service_outbound,
    "connection" to R.string.rv_settings_group_connection,
)

/** Protocol names, the same in every language. */
private val LITERALS = mapOf("tls_sni" to "TLS SNI", "http_host" to "HTTP Host", "quic_sni" to "QUIC SNI", "traffic" to "routing")

private val TRANSPORTS = mapOf("udp" to "UDP", "tcp" to "TCP", "dot" to "DoT", "doh" to "DoH", "doq" to "DoQ", "doh3" to "DoH3")

/** honk's values in words, by the field that carries them. */
private val WORDS: Map<String, Map<String, Int>> = mapOf(
    "boolean" to mapOf("true" to R.string.rv_trace_yes, "false" to R.string.rv_trace_no),
    "domain_source" to mapOf(
        "dns_mapping" to R.string.rv_diag_step_dns_mapping,
        "explicit" to R.string.rv_diag_step_explicit,
        "unknown" to R.string.rv_diag_unknown,
    ),
    "chain" to mapOf(
        "dns_request" to R.string.rv_diag_step_dns_request,
        "dns_response" to R.string.rv_diag_step_dns_response,
        "dns_upstream" to R.string.rv_diag_step_dns_upstream,
    ),
    "plane" to mapOf("kernel" to R.string.rv_diag_step_kernel, "userspace" to R.string.rv_diag_userspace),
    "dns_action" to mapOf(
        "upstream" to R.string.rv_diag_upstream,
        "asis" to R.string.rv_diag_step_asis,
        "accept" to R.string.rv_diag_step_accept,
        "reject" to R.string.rv_diag_step_reject,
        "requery" to R.string.rv_diag_step_requery,
    ),
    "action" to mapOf(
        "pass" to R.string.rv_diag_step_pass,
        "redirect" to R.string.rv_diag_step_redirect,
        "hold" to R.string.rv_diag_step_hold,
        "drop" to R.string.rv_diag_step_drop,
        "activate_direct" to R.string.rv_diag_step_pass,
        "activate_proxy" to R.string.rv_diag_step_redirect,
    ),
    "effective_target" to mapOf("none" to R.string.rv_diag_step_none, "unknown" to R.string.rv_diag_unknown),
    "verification" to mapOf(
        "matched" to R.string.rv_diag_step_matched,
        "other_family_trusted" to R.string.rv_diag_step_other_family,
        "failed" to R.string.rv_score_trial_failed,
        "not_required" to R.string.rv_diag_step_not_required,
        "unavailable" to R.string.rv_diag_step_unverifiable,
    ),
    "purpose" to mapOf(
        "domain_verification" to R.string.rv_diag_step_domain_verification,
        "dial_target" to R.string.rv_diag_step_resolve_dial_target,
        "proxy_server" to R.string.rv_diag_step_proxy_server,
        "intercepted_query" to R.string.rv_diag_step_intercepted_query,
        "family_preference" to R.string.rv_diag_step_family_preference,
        "refresh" to R.string.rv_diag_step_refresh,
    ),
    // `hosts` stays as it is.
    "source" to mapOf(
        "cache" to R.string.rv_diag_cache,
        "upstream" to R.string.rv_diag_upstream,
        "coalesced" to R.string.rv_diag_step_coalesced,
        "unknown" to R.string.rv_diag_unknown,
    ),
    "status" to mapOf(
        "started" to R.string.rv_diag_step_started,
        "succeeded" to R.string.rv_diag_succeeded,
        "failed" to R.string.rv_score_trial_failed,
        "cancelled" to R.string.rv_diag_step_cancelled,
        "nodata" to R.string.rv_diag_step_nodata,
        "nxdomain" to R.string.rv_diag_no_such_name,
        "rejected" to R.string.rv_diag_step_rejected,
    ),
    "error" to mapOf(
        "cancelled" to R.string.rv_diag_step_cancelled,
        "upstream_failed" to R.string.rv_diag_step_upstream_failed,
        "invalid_response" to R.string.rv_diag_step_invalid_response,
        "overloaded" to R.string.rv_diag_step_overloaded,
        "query_or_policy_failed" to R.string.rv_diag_step_query_failed,
        "dial_failed" to R.string.rv_diag_step_dial_failed,
        "dial_timeout" to R.string.rv_diag_step_dial_timeout,
        "local_refusal" to R.string.rv_diag_step_local_refusal,
        "target_fault" to R.string.rv_diag_step_target_fault,
        "udp_prepare_failed" to R.string.rv_diag_step_udp_prepare_failed,
        "policy_block" to R.string.rv_diag_step_policy_block,
    ),
    "event" to mapOf(
        "query" to R.string.rv_diag_step_query,
        "node_host_claim" to R.string.rv_diag_step_host_claim,
        "node_host_result" to R.string.rv_diag_step_host_result,
        "node_host_alias" to R.string.rv_diag_step_host_alias,
        "node_host_failed" to R.string.rv_diag_step_host_failed,
    ),
    "milestone" to mapOf(
        "transport_ready" to R.string.rv_diag_step_transport_ready,
        "target_request_sent" to R.string.rv_diag_step_request_sent,
        "target_confirmed" to R.string.rv_diag_step_target_confirmed,
        "first_reply" to R.string.rv_diag_step_first_reply,
        "terminal" to R.string.rv_diag_step_terminal,
    ),
    "reason" to mapOf(
        "udp_decision" to R.string.rv_diag_step_udp_decision,
        "rx_queue_full" to R.string.rv_diag_step_queue_full,
        "not_required" to R.string.rv_diag_step_not_required,
        "sniffed_domain" to R.string.rv_diag_step_sniffed_domain,
        "sniff_routing_decision" to R.string.rv_diag_step_udp_decision,
        "selection_evaluated" to R.string.rv_diag_step_selection_evaluated,
        "application_send_accepted" to R.string.rv_diag_step_send_accepted,
        "mode_preserved" to R.string.rv_diag_step_mode_preserved,
        "mode_direct" to R.string.rv_diag_step_mode_direct,
        "mode_global" to R.string.rv_diag_step_mode_global,
        "forced_outbound" to R.string.rv_diag_step_forced_outbound,
        "relay_finished" to R.string.rv_diag_step_relay_finished,
        "cancelled" to R.string.rv_diag_step_cancelled,
        "policy_block" to R.string.rv_diag_step_policy_block,
        "dial_failed" to R.string.rv_diag_step_dial_failed,
    ),
)
