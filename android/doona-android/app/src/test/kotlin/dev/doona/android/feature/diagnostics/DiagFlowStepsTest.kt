package dev.doona.android.feature.diagnostics

import dev.doona.android.R
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.honk.nativeJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Each stage of honk's `FlowStep` as the trace shows it: its title, and its facts in words without ids, nulls or JSON. */
class DiagFlowStepsTest {
    private fun step(stage: String, data: String, udp: Boolean = false): RvFlowStep {
        val json = """{"seq":1,"stage":"$stage","observed_at":null,"elapsed_us":5,"generation_id":"g","evidence":"observed","data":$data}"""
        return flowStep(nativeJson.decodeFromString<JsonObject>(json), udp, "192.0.2.7:443", mapOf("n-1" to "Tokyo 01"))
    }

    private fun rows(stage: String, data: String) = step(stage, data).facts.map { it.label to it.value }

    private fun res(id: Int) = RvLabel.Res(id)

    private fun text(value: String) = RvLabel.Text(value)

    private infix fun Int.says(value: String) = res(this) to text(value)

    private infix fun Int.word(value: Int) = res(this) to res(value)

    @Test
    fun inputShowsTheFlowsClientAndTarget() {
        val values = """{"src":"198.51.100.2:40000","dst":"192.0.2.7:443","domain":"a.example","domain_source":"tls_sni","pid":null,"uid":10001,""" +
            """"pname":null,"process_path":null,"src_mac":null,"ingress":null,"domain_rule_ids":["r-1"],"dscp":null,"mark":null}"""
        val read = step("input", """{"values":$values,"source":"sniffer"}""")
        assertEquals(res(R.string.rv_diag_step_input), read.stage)
        assertEquals(
            listOf(
                R.string.rv_report_device says "198.51.100.2:40000",
                R.string.rv_diag_step_target_address says "192.0.2.7:443",
                R.string.rv_policy_kind_domain says "a.example",
                R.string.rv_diag_step_domain_source says "TLS SNI",
                R.string.rv_nodes_protocol says "TCP",
                text("UID") to text("10001"),
            ),
            read.facts.map { it.label to it.value },
        )
    }

    @Test
    fun routeShowsTheRuleThatMatched() {
        val rules = """[{"rule_id":"r-0","expression":"dport(22)","result":"not_matched","missing_inputs":[],"conditions":[]},""" +
            """{"rule_id":"r-1","expression":"domain(suffix:example)","result":"matched","missing_inputs":[],"conditions":[]}]"""
        val data = """{"evaluation_id":"e-1","chain":"traffic","plane":"userspace","rule_id":"r-1","rules":$rules,"outbound":"proxy",""" +
            """"must":false,"mark":null,"input":null,"dns_action":null}"""
        assertEquals(
            listOf(
                R.string.rv_diag_step_chain says "routing",
                R.string.rv_diag_step_plane word R.string.rv_diag_userspace,
                R.string.rv_mode_rule says "domain(suffix:example)",
                R.string.rv_service_outbound says "proxy",
                text("must") to res(R.string.rv_trace_no),
            ),
            rows("route", data),
        )
        val rest = """[{"rule_id":"f","expression":"fallback: proxy","result":"matched","missing_inputs":[],"conditions":[]}]"""
        val fallback = """{"evaluation_id":"e-2","chain":"traffic","plane":"userspace","rule_id":"f","rules":$rest,"outbound":null,""" +
            """"must":null,"mark":null,"input":null,"dns_action":null}"""
        assertEquals(R.string.rv_mode_rule word R.string.rv_policy_rest, rows("route", fallback)[2])
    }

    @Test
    fun datapathDialModeAndRerouteAreWorded() {
        assertEquals(
            listOf(
                R.string.rv_diag_step_plane word R.string.rv_diag_step_kernel,
                R.string.rv_dns_action word R.string.rv_diag_step_redirect,
                R.string.rv_diag_step_reason word R.string.rv_diag_step_udp_decision,
            ),
            rows("datapath", """{"plane":"kernel","action":"redirect","reason":"udp_decision","error":null}"""),
        )
        val dialMode = """{"configured":"domain","effective_target":"domain","domain":"a.example","domain_source":"tls_sni",""" +
            """"verification":"not_required","reason":"sniffed_domain"}"""
        assertEquals(
            listOf(R.string.rv_diag_step_dial_target says "domain → a.example:443", R.string.rv_diag_step_verification word R.string.rv_diag_step_not_required),
            rows("dial_mode", dialMode),
        )
        val ipMode = """{"configured":"ip","effective_target":"ip","domain":null,"domain_source":null,"verification":"not_required",""" +
            """"reason":"dial_mode_applied"}"""
        assertEquals(listOf(R.string.rv_diag_step_dial_target says "ip → 192.0.2.7:443", R.string.rv_diag_step_verification word R.string.rv_diag_step_not_required), rows("dial_mode", ipMode))
        assertEquals(
            listOf(R.string.rv_diag_step_rerouted word R.string.rv_trace_yes, R.string.rv_diag_step_reason word R.string.rv_diag_step_sniffed_domain),
            rows("reroute", """{"performed":true,"reason":"sniffed_domain","from_evaluation_id":"e-1","to_evaluation_id":"e-2"}"""),
        )
    }

    private fun dns(status: String, addresses: String, selected: String?, error: String?, source: String = "upstream", cache: String = "miss") =
        """{"lookup_id":"l-1","parent_lookup_id":null,"attempt_id":"a-1","purpose":"dial_target","name":"a.example","qtype":"A","source":"$source",""" +
            """"upstream_transport":"doh","carrier_transport":"tcp","cache":"$cache","cache_entry_id":"c-1","upstream":"example-dns",""" +
            """"route_evaluation_ids":["e-3"],"status":"$status","addresses":$addresses,"selected_ip":${selected?.let { "\"$it\"" }},""" +
            """"error":${error?.let { "\"$it\"" }}}"""

    private val asked = listOf(
        R.string.rv_sub_name says "a.example",
        R.string.rv_diag_type says "A",
        R.string.rv_diag_step_purpose word R.string.rv_diag_step_resolve_dial_target,
        R.string.rv_diag_step_answered_by word R.string.rv_diag_upstream,
        R.string.rv_diag_upstream says "example-dns / DoH",
    )

    private val unanswered = asked.filterNot { it.first == res(R.string.rv_diag_step_answered_by) }

    @Test
    fun aDnsLookupShowsWhoAnsweredAndWhat() {
        val succeeded = R.string.rv_diag_state word R.string.rv_diag_succeeded
        assertEquals(
            asked + succeeded + (R.string.rv_dns_server_address says "192.0.2.7 / 192.0.2.8"),
            rows("dns", dns("succeeded", """["192.0.2.7","192.0.2.8"]""", null, null)),
        )
        assertEquals(
            asked + succeeded + (R.string.rv_diag_step_chosen_ip says "192.0.2.7"),
            rows("dns", dns("succeeded", """["192.0.2.7","192.0.2.8"]""", "192.0.2.7", null)),
        )
    }

    @Test
    fun aFailedDnsLookupShowsItsErrorAndNoAddresses() {
        assertEquals(
            unanswered + (R.string.rv_diag_state word R.string.rv_score_trial_failed) + (R.string.rv_log_error word R.string.rv_diag_step_upstream_failed),
            rows("dns", dns("failed", "[]", null, "upstream_failed")),
        )
    }

    @Test
    fun aStaleAnswerSaysSo() {
        val read = rows("dns", dns("succeeded", """["192.0.2.7"]""", null, null, source = "cache", cache = "stale"))
        assertEquals(R.string.rv_diag_step_answered_by word R.string.rv_diag_step_stale_cache, read[3])
    }

    @Test
    fun aDnsDecisionShowsWhatDecided() {
        val head = listOf(R.string.rv_sub_name says "a.example", R.string.rv_diag_step_event word R.string.rv_diag_step_query)
        fun policy(steps: String) = rows("dns_policy", """{"name":"a.example","lookup_id":"l-1","attempt_id":null,"event":"query","steps":$steps}""")
        val response = """{"step":"response","value":{"resolver":"example-dns","table":0,"rule":1,"target":null}}"""
        assertEquals(head + (R.string.rv_diag_resolver says "example-dns"), policy("""[{"step":"rule","value":0},$response]"""))
        assertEquals(head + (R.string.rv_diag_step_answered_by word R.string.rv_diag_cache), policy("""[{"step":"cache_hit"}]"""))
        fun host(qtype: Int, target: String?) = """{"step":"node_host","value":{"qtype":$qtype,"rule":0,"target":${target?.let { "\"$it\"" }}}}"""
        assertEquals(head + (R.string.rv_diag_step_decided_target says "example-dns"), policy("[${host(1, "example-dns")},${host(28, null)}]"))
        val both = "[${host(1, "example-dns")},${host(28, "other-dns")}]"
        assertEquals(head + (R.string.rv_diag_step_decided_target says "example-dns / other-dns"), policy(both))
        assertEquals(head, policy("""[{"step":"enter","value":{"group":0,"lane":0}},{"step":"leave"}]"""))
    }

    @Test
    fun outboundNamesTheNodeAndThePathWithoutIds() {
        val path = """[{"group_id":"g-1","member_id":"g-2","member_name":"auto","policy":"select","reason":"picked","selection":null},""" +
            """{"group_id":"g-2","member_id":"n-1","member_name":null,"policy":"min","reason":"picked","selection":null}]"""
        val data = """{"attempt_id":"a-1","parent_attempt_id":null,"kind":"leaf","evaluation_id":"e-1","routing_source":"evaluation",""" +
            """"routed_outbound":"proxy","effective_outbound":"proxy","selection_path":$path,"leaf_node_id":"n-1","leaf_node_name":null,""" +
            """"target":"a.example:443","target_kind":"domain","dial_ip":null,"server_addr":null,"resolution_location":"outbound_remote",""" +
            """"status":"succeeded","error":null}"""
        assertEquals(
            listOf(
                R.string.rv_service_outbound says "proxy → Tokyo 01",
                R.string.rv_diag_step_selection_path says "proxy → auto → Tokyo 01",
                R.string.rv_diag_step_decided_target says "a.example:443",
                R.string.rv_diag_state word R.string.rv_diag_succeeded,
            ),
            rows("outbound", data),
        )
    }

    @Test
    fun theSelectionPathStartsAtTheGroupThatPicked() {
        val path = """[{"group_id":"g-9","member_id":"n-1","member_name":null,"policy":"select","reason":"picked","selection":null}]"""
        val data = """{"attempt_id":"a-1","parent_attempt_id":null,"kind":"leaf","evaluation_id":null,"routing_source":"unknown",""" +
            """"routed_outbound":"proxy","effective_outbound":"global","selection_path":$path,"leaf_node_id":"n-1","leaf_node_name":null,""" +
            """"target":null,"target_kind":"unknown","dial_ip":null,"server_addr":null,"resolution_location":"unknown","status":"started","error":null}"""
        assertEquals(R.string.rv_diag_step_selection_path says "global → Tokyo 01", rows("outbound", data)[1])
    }

    @Test
    fun theKernelsUdpVerdictsAreWorded() {
        fun action(name: String) = rows("datapath", """{"plane":"kernel","action":"$name","reason":"udp_decision","error":null}""")[1]
        assertEquals(R.string.rv_dns_action word R.string.rv_diag_step_redirect, action("activate_proxy"))
        assertEquals(R.string.rv_dns_action word R.string.rv_diag_step_pass, action("activate_direct"))
    }

    @Test
    fun connectionShowsItsMilestoneOrElseItsReason() {
        fun connection(state: String, reason: String, milestone: String) =
            rows("connection", """{"state":"$state","reason":"$reason","milestone":"$milestone","attempt_id":"a-1","reply_received":null,"error":null}""")
        val active = R.string.rv_diag_state word R.string.rv_diag_active
        assertEquals(listOf(active, R.string.rv_diag_step_milestone word R.string.rv_diag_step_target_confirmed), connection("active", "target_confirmed", "target_confirmed"))
        assertEquals(listOf(active, R.string.rv_diag_step_reason word R.string.rv_diag_step_selection_evaluated), connection("active", "selection_evaluated", "unknown"))
        assertEquals(
            listOf(
                R.string.rv_diag_state word R.string.rv_diag_closed,
                R.string.rv_diag_step_milestone word R.string.rv_diag_step_terminal,
                R.string.rv_diag_step_reason word R.string.rv_diag_step_relay_finished,
            ),
            connection("closed", "relay_finished", "terminal"),
        )
    }

    @Test
    fun whatDoonaDoesNotKnowStaysAsHonkWritesIt() {
        assertEquals(
            listOf(R.string.rv_dns_action says "teleport", R.string.rv_diag_step_reason says "new_reason"),
            rows("datapath", """{"plane":"warp","action":"teleport","reason":"new_reason","error":null}""").drop(1),
        )
        val unknown = step("warp", """{"speed":"9","hops":["a","b"],"lookup_id":"l","ids":[],"empty":"","nothing":null,"nested":{"a":1}}""")
        assertEquals(text("warp"), unknown.stage)
        assertEquals(listOf(text("speed") to text("9"), text("hops") to text("a / b")), unknown.facts.map { it.label to it.value })
    }
}
