package dev.doona.android.feature.policies

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRule
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkDnsTableRule
import dev.doona.android.honk.HonkDnsUpstreams
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.HonkSourceAt
import dev.doona.android.honk.HonkSpan
import dev.doona.android.honk.daeBlock
import dev.doona.android.honk.daeChildren
import dev.doona.android.honk.daeEntries
import dev.doona.android.honk.declaredUpstreams
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HonkTemplatesTest {
    private val regionFilterCases = listOf(
        "香港 01" to "hk",
        "深港 1" to "hk",
        "香港" to "hk",
        "沪港 IEPL 01" to "hk",
        "滬港 IEPL 01" to "hk",
        "广港专线 1" to "hk",
        "廣港專線 1" to "hk",
        "京港 01" to "hk",
        "港 01" to "hk",
        "[专线] 港 02" to "hk",
        "中转-港01" to "hk",
        "杭港 IEPL" to "hk",
        "HKv6" to "hk",
        "HKBGP" to "hk",
        "HKT 01" to "hk",
        "HKBN 01" to "hk",
        "hk-01" to "hk",
        "hkg01" to "hk",
        "hong kong 01" to "hk",
        "🇭🇰 01" to "hk",
        "台湾 1" to "tw",
        "臺北 01" to "tw",
        "台湾" to "tw",
        "台北" to "tw",
        "深台 01" to "tw",
        "深臺 01" to "tw",
        "沪台 01" to "tw",
        "滬台 01" to "tw",
        "台 01" to "tw",
        "高级 台 03" to "tw",
        "台中 01" to "tw",
        "广台 01" to "tw",
        "TWN 01" to "tw",
        "tw-01" to "tw",
        "taiwan 01" to "tw",
        "🇹🇼 01" to "tw",
        "日本 IEPL" to "jp",
        "东京 2" to "jp",
        "沪日 01" to "jp",
        "滬日 01" to "jp",
        "日本" to "jp",
        "广日 01" to "jp",
        "廣日 01" to "jp",
        "深日 01" to "jp",
        "沪日专线" to "jp",
        "日 01" to "jp",
        "IEPL日-01" to "jp",
        "京日 01" to "jp",
        "JPIEPL" to "jp",
        "JP-Tokyo-1" to "jp",
        "jp-01" to "jp",
        "jpn01" to "jp",
        "🇯🇵 01" to "jp",
        "新加坡 01" to "sg",
        "狮城 1" to "sg",
        "sg-01" to "sg",
        "sgp01" to "sg",
        "singapore 01" to "sg",
        "🇸🇬 01" to "sg",
        "🇺🇸 US-01" to "us",
        "🇺🇸 01" to "us",
        "us-01" to "us",
        "us01" to "us",
        "usa_01" to "us",
        "united states 01" to "us",
        "美国 03" to "us",
        "美西 1" to "us",
        "美国" to "us",
        "沪美 01" to "us",
        "IPLC-美-02" to "us",
        "深美 01" to "us",
        "中美 CN2" to "us",
        "USv6" to "us",
        "us 01" to "us",
        "滬美 01" to "us",
        "广美 IPLC" to "us",
        "廣美 IPLC" to "us",
        "美 01" to "us",
        "US 01" to "us",
        "USA 01" to "us",
        "[US] 01" to "us",
        "韩国 2" to "kr",
        "韓 01" to "kr",
        "kr-01" to "kr",
        "kor01" to "kr",
        "korea 01" to "kr",
        "🇰🇷 01" to "kr",
        "SHK 01" to null,
        "TWO 01" to null,
        "XJP 01" to null,
        "XSG 01" to null,
        "AUS 01" to null,
        "RUS-1" to null,
        "Business 03" to null,
        "USAX 01" to null,
        "UKR 1" to null,
        "到期日 2027" to null,
        "距离下次重置剩余：3 日" to null,
        "请登录控制台查看用量" to null,
        "請登入後臺查看用量" to null,
        "续费价格：30 港币" to null,
        "续费价格：5 美元" to null,
        "剩余 30 港币" to null,
        "30 港幣" to null,
        "30 港元" to null,
        "10 日" to null,
        "到期 12月30日" to null,
        "到期日 2027-01-01" to null,
        "每日重置" to null,
        "100 美元" to null,
        "平台公告" to null,
        "后台" to null,
        "CNHK 01" to null,
        "USLA 01" to null,
        "Contact us: t.me/abc" to null,
        "Join us" to null,
        "Contact us 24/7" to null,
        "Join us - 5% off" to null,
        "每月 1 日 00:00 重置" to null,
        "1月1日 2027" to null,
        "请登录中台查看" to null,
        "Russia 01" to null,
        "Austria 01" to null,
        "Australia 01" to null,
        "Belarus 01" to null,
    )

    @Test
    fun aTemplateWrittenWholeIsThatTemplateWithOrWithoutQuic() {
        for (id in HonkTemplates.ids) {
            val routing = HonkRouting.of(config(HonkTemplates.text(id)))
            assertEquals(id, routing.template)
            assertFalse(routing.blockQuic)
            val quic = HonkRouting.of(config(routing.withBlockQuic()))
            assertEquals(id, quic.template)
            assertTrue(quic.blockQuic)
        }
    }

    @Test
    fun regionFiltersTakeNodeNamesNotEmbeddedCodesOrNotices() {
        val groups = listOf("hk", "tw", "jp", "sg", "us", "kr")
        val filter = Regex("""filter: name\(regex: '([^']+)'\)""")
        for (id in listOf("cn-direct", "regions")) {
            val text = HonkTemplates.text(id)
            val blocks = daeChildren(text, "group").toMap()
            val lines = text.lines()
            val patterns = groups.associateWith { group ->
                val entry = daeEntries(lines.slice(blocks.getValue(group))).single { it.startsWith("filter:") }
                val match = checkNotNull(filter.matchEntire(entry)) { "$id/$group: $entry" }
                Regex(match.groupValues[1])
            }
            for ((name, expected) in regionFilterCases) {
                val actual = patterns.filterValues { it.containsMatchIn(name) }.keys.toList()
                assertEquals("$id: $name", listOfNotNull(expected), actual)
            }
        }
    }

    @Test
    fun routingEditedByHandOrSplitOverFilesIsNoTemplate() {
        val edited = HonkTemplates.text("gfw").replace("fallback:", "domain(example.com) -> direct\n    fallback:")
        assertNull(HonkRouting.of(config(edited)).template)
        val split = HonkConfig(listOf(source("a", HonkTemplates.text("gfw")), source("b", "routing {\n    fallback: direct\n}\n", "include")), "g")
        assertNull(HonkRouting.of(split).template)
        assertNull(HonkRouting.of(config("global {\n    log_level: info\n}\n")).template)
    }

    @Test
    fun adsTakeUpThePausedRuleOfTheTemplates() {
        for (id in HonkTemplates.ids) {
            assertEquals(id, 1, HonkTemplates.text(id).lines().count { it == "            # doona:paused qname(geosite:category-ads-all) -> reject" })
        }
        val text = HonkTemplates.text("cn-direct")
        val paused = text.lines().indexOfFirst { it.trim().startsWith(PAUSED) }
        val fallback = text.lines().indexOfFirst { it.trim() == "fallback: cloudflare" } + 1
        val added = checkNotNull(adsEdit(config(text), dns(rule("fallback: cloudflare", fallback, "fallback")), on = true)).second
        assertEquals(text.lines().toMutableList().also { it[paused] = "            qname(geosite:category-ads-all) -> reject" }, added.lines())
    }

    @Test
    fun adsGoFirstIntoTheRequestsHonkRunsAndOutOfTheLineHonkReadThemFrom() {
        val text = HonkTemplates.text("cn-direct").lines().filterNot { it.trim().startsWith(PAUSED) }.joinToString("\n")
        val lines = text.lines()
        val fallback = lines.indexOfFirst { it.trim() == "fallback: cloudflare" } + 1
        val off = dns(rule("qname(geosite:cn) -> alidns", fallback - 1), rule("fallback: cloudflare", fallback, "fallback"))
        assertFalse(blocksAds(off))
        assertNull(adsEdit(config(text), off, on = false))
        val (source, added) = checkNotNull(adsEdit(config(text), off, on = true))
        assertEquals("main", source.id)
        val at = added.lines().indexOfFirst { it.trim() == "qname(geosite:category-ads-all) -> reject" }
        assertEquals(lines.indexOfFirst { it.trim() == "request {" } + 1, at)
        assertEquals(lines[at].takeWhile { it == ' ' }, added.lines()[at].takeWhile { it == ' ' })
        for (ads in listOf("qname(geosite:category-ads-all) -> reject", "qname(geosite: category-ads-all) -> reject", "qname( geosite:'category-ads-all' )->reject")) {
            val written = added.replace("qname(geosite:category-ads-all) -> reject", ads)
            val span = HonkSourceAt("main.dae", "main", at + 1, 13, HonkSpan(at + 1, 13, at + 1, 13 + ads.length), "0".repeat(64))
            val on = dns(HonkDnsRule("ads", 0, ads, "reject", null, span, "rule"), rule("fallback: cloudflare", fallback + 1, "fallback"))
            assertTrue(ads, blocksAds(on))
            assertNull(adsEdit(config(written), on, on = true))
            assertEquals(text, checkNotNull(adsEdit(config(written), on, on = false)).second)
        }
        for (other in listOf("qname(geosite : category-ads-all) -> reject", "qname(geosite:category-ads-all, geosite:cn) -> reject", "qname(geosite:category-ads-all) -> alidns", "qname(suffix: category-ads-all) -> reject")) {
            assertFalse(other, blocksAds(dns(rule(other, at + 1))))
        }
    }

    @Test
    fun aRulePausedInASecondBlockOfTheListIsFound() {
        val block = "        request {\n            # doona:paused qname(suffix: %s) -> reject\n        }\n"
        val text = "dns {\n    routing {\n${block.format("a.example")}${block.format("b.example")}    }\n}\n"
        // The second file closes both of its first blocks on one line.
        val closedTogether = "dns {\n    routing {\n${block.format("a.example").trimEnd()} }\n    routing {\n${block.format("b.example")}    }\n}\n"
        for ((file, line) in listOf(text to 7, closedTogether to 8)) {
            assertEquals(listOf("a.example" to 4, "b.example" to line), pausedDnsRules(config(file), "request").map { it.expression.substringAfter(": ").substringBefore(')') to it.source?.line })
        }
    }

    @Test
    fun adsWithOnlyAnImplicitFallbackGoInTheMainFilesRequestBlock() {
        val ads = "qname(geosite:category-ads-all) -> reject"
        val fallback = dns(HonkDnsRule("i:1:dns_request:fallback", 0, "fallback: default", "upstream", "default", null, "fallback"))
        val emptyRequest = "        request {\n        }\n"
        val include = source("i", "dns {\n    routing {\n$emptyRequest    }\n}\n", "include")
        val withAds = "        request {\n            $ads\n        }\n"
        val response = "        response {\n            fallback: accept\n        }\n"
        val mainWithDns = "dns {\n    routing {\n"
        val end = "    }\n}\n"
        for ((original, expected) in listOf(
            "# main\n" to "# main\n$mainWithDns$withAds$end",
            "dns {\n}\n" to "$mainWithDns$withAds$end",
            "$mainWithDns$response$end" to "$mainWithDns$response$withAds$end",
            "$mainWithDns$emptyRequest$response$end" to "$mainWithDns$withAds$response$end",
        )) {
            val main = source("main", original)
            val (file, written) = checkNotNull(adsEdit(HonkConfig(listOf(main, include), "g"), fallback, on = true))
            assertEquals(main, file)
            assertEquals(expected, written)
        }
    }

    @Test
    fun aTemplateTakesTheRoutingKeepsTheFilesGroupsAddsItsOwnAndKeepsQuic() {
        val hand = HonkTemplates.text("cn-direct").replace("    fallback: proxy\n", "    domain(suffix: corp.example) -> direct\n    fallback: proxy\n")
        val routing = HonkRouting.of(config(HonkRouting.of(config(hand)).withBlockQuic()))
        assertNull(routing.template)
        val written = routing.withTemplate(HonkTemplates.text("services"), daeChildren(hand, "group").map { it.first }.toSet()).single().second
        val after = HonkRouting.of(config(written))
        assertEquals("services", after.template)
        assertTrue(after.blockQuic)
        val groups = daeChildren(written, "group").map { it.first }
        val own = daeChildren(hand, "group").map { it.first }
        val theirs = daeChildren(HonkTemplates.text("services"), "group").map { it.first }
        assertEquals(own + theirs.filter { it !in own }, groups)
        assertEquals(daeBlock(hand, "dns")?.let { hand.lines().slice(it) }, daeBlock(written, "dns")?.let { written.lines().slice(it) })
    }

    @Test
    fun aFileWithNoGroupsGetsTheTemplatesGroupBlock() {
        val bare = "routing {\n    fallback: direct\n}\n"
        val written = HonkRouting.of(config(bare)).withTemplate(HonkTemplates.text("gfw"), setOf("proxy")).single().second
        assertEquals("gfw", HonkRouting.of(config(written)).template)
        assertEquals(daeChildren(HonkTemplates.text("gfw"), "group").map { it.first } - "proxy", daeChildren(written, "group").map { it.first })
    }

    @Test
    fun firstDeclarationWritesOnlyUserUpstreamAndUsesTheLastWritableBlock() {
        val empty = config("")
        fun declared(text: String) = daeEntries(text.lines().slice(daeBlock(text, "dns", "upstream")!!)).map { it.substringBefore(':') }
        assertEquals(listOf("default"), declared(upstreamAdded(empty, "default", "udp://2").second))
        assertEquals("dns {\n    upstream {\n        new: 'udp://1'\n    }\n}", upstreamAdded(config("dns {\n    upstream {\n    }\n}"), "new", "udp://1").second)
        for (name in listOf("request", "response")) {
            assertEquals("dns {\n    routing {\n        $name {\n            match -> reject\n        }\n    }\n}\n", insertStatements(empty, null, listOf("match -> reject"), "dns", "routing", name).second)
        }
        val main = source("main", "routing {\n}")
        val include = source("i", "routing {\r\n}\r\n", "include")
        val (file, text) = insertStatements(HonkConfig(listOf(main, include), "g"), null, listOf("domain(a) -> direct"), "routing")
        assertEquals(include, file)
        assertEquals("routing {\r\n    domain(a) -> direct\r\n}\r\n", text)
        assertEquals("routing {\n    domain(a) -> direct\n}\n", insertStatements(empty, null, listOf("domain(a) -> direct"), "routing").second)
        val locked = HonkSource("i", "i.dae", "include", "hash", "routing {\n}", false, 1, "now")
        assertThrows(EngineException::class.java) { insertStatements(HonkConfig(listOf(main, locked), "g"), null, listOf("domain(a) -> direct"), "routing") }
    }

    @Test
    fun addingFirstDnsUpstreamKeepsDefaultForImplicitAndIncludedFallbacks() {
        val request = "dns {\n    routing {\n        request {\n            fallback: default\n        }\n    }\n}\n"
        val include = source("i", "dns {\n}\n", "include")
        val (file, written) = upstreamAdded(HonkConfig(listOf(source("main", request), include), "g"), "cf", "udp://1.1.1.1:53")
        assertEquals(include, file)
        val expected = "dns {\n    upstream {\n        default: 'udp://223.5.5.5:53'\n        cf: 'udp://1.1.1.1:53'\n    }\n}\n"
        assertEquals(expected, written)
        assertEquals(expected, upstreamAdded(config(""), "cf", "udp://1.1.1.1:53").second)
        val responseOnly = config(request.replace("request {", "response {"))
        val template = templateDns(responseOnly, HonkTemplates.text("gfw"), HonkDnsUpstreams("g", emptyList()), ads = false)
        assertTrue(template.contains("default: 'udp://223.5.5.5:53'"))

        val pipeline = config("dns {\n    routing {\n        qname(example) -> DEFAULT > ttl(300)\n        fallback: reject\n    }\n}\n")
        val pipelineWritten = upstreamAdded(pipeline, "cf", "udp://1.1.1.1:53").second
        assertTrue(pipelineWritten.contains("default: 'udp://223.5.5.5:53'"))

        val inline = config("dns {\n    upstream { default: 'tls://my.server' }\n}\n")
        val inlineWritten = upstreamAdded(inline, "cf", "udp://1.1.1.1:53").second
        assertEquals("dns {\n    upstream { default: 'tls://my.server' }\n    upstream {\n        cf: 'udp://1.1.1.1:53'\n    }\n}\n", inlineWritten)
    }

    @Test
    fun aRenameFollowsReferencesQuotedInAnyCaseAndTheDefaultKey() {
        fun text(declared: String, first: String, second: String, fallback: String, tested: String, last: String) =
            "dns {\n    upstream {\n        $declared\n    }\n    routing {\n        request {\n            qname(a) -> $first\n" +
                "            qname(b) -> $second\n            default: $fallback\n        }\n        response {\n" +
                "            upstream($tested) -> accept\n            fallback: $last\n        }\n    }\n}\n"
        val declared = "Google: 'udp://8.8.8.8:53'"
        val cfg = config(text(declared, "'google'", "Google", "GOOGLE", "'Google'", "\"google\""))
        val source = cfg.sources.single()
        val start = source.content.indexOf(declared)
        val google = HonkUpstream("google", "udp://8.8.8.8:53", null, source, start, start + declared.length)

        val written = upstreamRenamed(cfg, setOf("google"), google, "quad9", "udp://9.9.9.9:53")

        assertEquals(text("quad9: 'udp://9.9.9.9:53'", "'quad9'", "quad9", "quad9", "'quad9'", "\"quad9\""), written)
    }

    @Test
    fun aServerNamedWhereTheRenameCannotFollowKeepsItsName() {
        val declared = "google: 'udp://8.8.8.8:53'"
        fun renamed(routing: String): String? {
            val cfg = config("dns {\n    upstream {\n        $declared\n    }\n    $routing\n}\n")
            val source = cfg.sources.single()
            val start = source.content.indexOf(declared)
            val google = HonkUpstream("google", "udp://8.8.8.8:53", null, source, start, start + declared.length)
            return upstreamRenamed(cfg, setOf("google"), google, "quad9", "udp://9.9.9.9:53")
        }

        assertNull(renamed("routing { request { default: 'GOOGLE' } }"))
        assertNull(renamed("routing { request { fallback: other } response { upstream(google) -> accept } }"))
        assertNull(renamed("routing {\n        request {\n            qname(regex: 'upstream(google)') -> other\n        }\n    }"))
        val kept = renamed("routing {\n        request {\n            qname(geosite:google) -> google\n        }\n    }")
        assertTrue(checkNotNull(kept).contains("qname(geosite:google) -> quad9"))
    }

    @Test
    fun aRuleOverTwoLinesIsEditedWhole() {
        val text = "routing {\n    domain(a.example) && # both\n        dport(443) -> proxy # web\n    fallback: direct\n}\n"
        val rule = statementAt(config(text), HonkSourceAt("main.dae", "main", 2, 5, HonkSpan(2, 5, 3, 28), "0".repeat(64)))
        assertEquals("domain(a.example) && dport(443) -> proxy", rule.code)
        assertEquals("routing {\n    dip(1.1.1.1) -> direct # web\n    fallback: direct\n}\n", rule.replaced("dip(1.1.1.1) -> direct").second)
        assertEquals("routing {\n    fallback: direct\n}\n", rule.removed().second)
        assertEquals("routing {\n    # both\n    $PAUSED${rule.code} # web\n    fallback: direct\n}\n", rule.commented(PAUSED).second)
    }

    @Test
    fun addingFirstDnsUpstreamNoAliDnsQuotesApostropheAndRewritesDefault() {
        val cfg = config("dns {\n    routing {\n        request {\n            fallback: default\n        }\n    }\n}\n")
        val written = upstreamAdded(cfg, "cf", "https://example.com/a'b").second
        assertFalse(written.contains("223.5.5.5"))
        assertTrue(written.contains("cf: \"https://example.com/a'b\""))
        assertTrue(written.contains("fallback: cf"))
        assertFalse(written.contains("fallback: default"))
    }

    /** A flat table keeps its own rules: a template adds no DNS to it, and 封鎖廣告 is shown from it but not switched. */
    @Test
    fun aFlatConfigurationTakesNoRequestRules() {
        val config = config("dns {\n    routing {\n        fallback: alidns\n    }\n}")
        fun flat(vararg rules: String) = HonkDnsRules("g", emptyList(), emptyList(), routing = rules.map { HonkDnsTableRule(it, null, "rule") })
        val ads = flat("qname(geosite:category-ads-all) -> reject")
        assertTrue(hasDnsRequests(ads))
        assertTrue(blocksAds(ads))
        assertNull(adsEdit(config, ads, on = true))
        for ((dns, on) in listOf(ads to false, flat("qtype(aaaa) -> reject") to true)) {
            assertEquals(ErrorCode.FlatDns, assertThrows(EngineException::class.java) { adsEdit(config, dns, on) }.code)
        }
    }

    @Test
    fun aServerDeclaredWithOutboundIsReadWithItsDetour() {
        val text = "dns {\n    upstream {\n        google: 'udp://8.8.8.8:53' outbound: proxy\n    }\n}\n"
        val body = """{"generation_id":"g","sources":[{"id":"main","content_sha256":"${"0".repeat(64)}","content":${JsonPrimitive(text)}}]}"""
        val server = honkUpstreams(config(text), Json.decodeFromString(HonkDnsUpstreams.serializer(), declaredUpstreams(body))).single()
        assertEquals("udp://8.8.8.8:53" to "proxy", server.address to server.via)
    }

    private fun config(text: String) = HonkConfig(listOf(source("main", text)), "g")

    private fun source(id: String, text: String, kind: String = "main") = HonkSource(id, "$id.dae", kind, "0".repeat(64), text, true, text.lines().size, "2026-08-15T09:30:00Z")

    private fun rule(expression: String, line: Int, kind: String = "rule") =
        HonkDnsRule("d$line", line, expression, "upstream", null, HonkSourceAt("main.dae", "main", line, 13), kind)

    private fun dns(vararg request: HonkDnsRule) = HonkDnsRules("generation-1", request.toList(), emptyList())
}
