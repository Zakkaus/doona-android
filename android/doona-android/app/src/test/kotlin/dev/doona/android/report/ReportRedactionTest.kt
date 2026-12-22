package dev.doona.android.report

import dev.doona.android.vpn.VpnStartBlock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder

@OptIn(ExperimentalCoroutinesApi::class)
class ReportRedactionTest : ExportFixture() {
    @Test
    fun `defaults and individual switches disclose only the selected values`() = runTest {
        val engine = fixtureEngine()
        val ip = InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, 84))
        val reports = export(engine, ownAddresses = { listOf(ip) })
        val defaults = RedactionOptions()
        val cases = listOf(
            defaults to listOf(PACKAGE),
            defaults.copy(showNodeEndpoints = true) to listOf(ENDPOINT, PACKAGE),
            defaults.copy(showOwnAddresses = true) to listOf(OWN_IP, PACKAGE),
            defaults.copy(showVisitedDomains = true) to listOf(VISITED, PACKAGE),
            defaults.copy(showAppNames = false) to emptyList(),
        )
        val values = listOf(ENDPOINT, OWN_IP, VISITED, PACKAGE)
        for ((option, expected) in cases) {
            AppEvents.clear()
            AppEvents.record(AppEventLevel.Warn, ACTION, visitedDomain = VISITED, appPackage = PACKAGE)
            val result = reports.build(option)!!
            val report = entries(result.file).getValue(ReportExport.REPORT_ENTRY)
            assertEquals("ZIP ($option)", expected, values.filter { it in report })
            val event = Json.parseToJsonElement(report).jsonObject.getValue("events").jsonArray.single().jsonObject
            assertEquals(ACTION, event.getValue("text").jsonPrimitive.content)
            val fields = buildSet {
                addAll(listOf("atEpochMs", "level", "text"))
                if (VISITED in expected) add("domain")
                if (PACKAGE in expected) add("appName")
            }
            assertEquals("ZIP event keys ($option)", fields, event.keys)

            val draft = draft(result)
            assertFalse("draft action ($option)", ACTION in draft)
            assertTrue("draft ($option)", values.none { it in draft })
        }
    }

    @Test
    fun `fixed failure warnings remain readable without admitting exception messages`() = runTest {
        val safe = listOf(
            "per-app policy unreadable: IOException",
            "package changed: per-app policy unreadable (IOException)",
            "revisions unreadable: EngineException",
            "restore failed: EngineException",
            "restart after restore threw IllegalStateException",
            "setPerApp threw IOException",
            "replaceAppRoutingPolicy failed: IllegalArgumentException",
            "networkChanged failed: IllegalStateException",
            "startForeground threw SecurityException",
            "tun: self package vanished",
            "refresh: service not started (IllegalStateException)",
            "tile connect refused: IllegalStateException",
            "open: Failed",
            "open: Recovery",
            "performance mode unreadable: IOException",
            "open threw IOException",
            "state threw IllegalStateException",
            "resolvers threw IllegalArgumentException",
            "mode threw EngineException",
            "main node unreadable (EngineException)",
            "session mark: IOException",
            "drop notification: settings read failed (IOException)",
            "subscription reminders: settings failed (IOException)",
            "subscription reminders: subscriptions unreadable (EngineException)",
            "permissions: notification dialog not opened (ActivityNotFoundException)",
            "permissions: consent dialog not opened (ActivityNotFoundException)",
            "permissions: settings failed (IOException)",
            "background: prompt not saved (IOException)",
            "settings: page not opened (ActivityNotFoundException)",
            "qr: camera not available (IllegalStateException)",
            "qr: camera not bound (IllegalArgumentException)",
            "qr: camera not bound (IllegalStateException)",
            "background: screen not found (ActivityNotFoundException)",
            "background: screen refused (SecurityException)",
        ) + VpnStartBlock.entries.map { "command=start phase=complete outcome=failed code=${it.name}" }
        val unsafe = listOf(
            "restore failed: IOException: password=secret",
            "revisions unreadable: https://example.test/key",
            "restart after restore threw My Node",
            "networkChanged failed: 192.0.2.84",
            "package changed: per-app policy unreadable (org.example.browser)",
            "main node unreadable (Private.example)",
            "session mark: /data/private",
            "tun: self package vanished org.example.browser",
            "open: Ready",
            "open: PrivateNode",
            "resolvers threw privatehost",
            "PrivateNode threw IOException",
            "qr: camera not bound (IllegalArgumentException: My Camera)",
            "init failed: IOException",
            "snapshot threw IOException",
            "snapshot unreadable: IllegalStateException",
            "start threw IOException",
            "open reply unreadable: IOException",
            "subscription-refresh: settings read failed (IOException)",
            "subscription-refresh: schedule write failed (SQLiteException)",
            "subscription-refresh: update failed (FetchFailed)",
        )
        (safe + unsafe).forEach { AppEvents.record(AppEventLevel.Warn, it) }
        val report = entries(export(fixtureEngine()).build()!!.file).getValue(ReportExport.REPORT_ENTRY)
        val texts = Json.parseToJsonElement(report).jsonObject.getValue("events").jsonArray.map { it.jsonObject.getValue("text").jsonPrimitive.content }
        assertEquals(safe + unsafe.map { REDACTED }, texts)
    }

    @Test
    fun `all switches leave untrusted ZIP text and unknown fields private`() = runTest {
        val fake = fixtureEngine()
        val crashName = "1795300140000.txt"
        val appCrash = "1795300150000.txt"
        val sub = "https://sub.provider-example.net/api/v1/client/subscribe?token=tk_9f8e7d6c5b4a"
        val credential = "test-user:test-pass"
        val token = "fixture-token-8842"
        val raw = "$sub $credential $token"
        val addressHost = "fixture-address-token"
        val addressBytes = ByteArray(16).apply {
            this[0] = 0x20
            this[1] = 1
            this[15] = 3
        }
        val address = Inet6Address.getByAddress(addressHost, addressBytes, 42)
        crashDir.mkdirs()
        crashDir.resolve(crashName).writeText(
            "source: core\natEpochMs: 1795300140000\nmessage: $raw\n\nbacktrace:\n0 libdoonacore.so 0x1f2e\n1 $credential 0x1f3e\n",
        )
        val appText = crashText("java.lang.IllegalStateException", null, true, app.crashVersion, 1_795_300_150_000)
        crashDir.resolve(appCrash).writeText(appText + "message: app-crash-token $raw\n  at $credential\n")
        AppEvents.record(AppEventLevel.Warn, "token=$token")
        AppEvents.record(AppEventLevel.Warn, "GET $sub")
        AppEvents.record(AppEventLevel.Warn, ACTION, visitedDomain = sub, appPackage = credential)
        AppEvents.record(AppEventLevel.Warn, ACTION, visitedDomain = token, appPackage = token)
        val honk = ReportHonk.secrets().apply {
            on(
                "GET",
                "/api/v1/version",
                200,
                """{"api":{"name":"daeuniverse/native","major":1,"status":"draft"},"engine":{"name":"$credential","version":"$token"},""" +
                    """"build":{"revision":"$sub","target":"$credential","built_at":null}}""",
            )
        }
        val result = export(fake, ownAddresses = { listOf(address) }, honk = honk).build(SHOW_ALL)!!
        val files = entries(result.file)
        val report = files.getValue(ReportExport.REPORT_ENTRY)
        val crash = files.getValue("crash/$crashName")
        assertTrue("0 libdoonacore.so 0x1f2e" in crash)
        assertTrue(address.hostAddress!!.substringBefore('%') in report)
        assertTrue(appText.trimEnd() in files.getValue("crash/$appCrash"))
        val draft = draft(result)
        assertFalse(ACTION in draft)
        // 節點位址 shows each node's server as its own field; names and ids that hold one stay private.
        val zipText = files.values.joinToString("\n").replace(Regex("\"server\": \"[^\"]*\""), "")
        val planted = secrets + listOf(sub, credential, token, addressHost, "%42", "app-crash-token")
        assertEquals("exported planted secrets", emptyList<String>(), planted.filter { it in zipText || it in draft })
    }

    private fun draft(result: ReportZip): String = URLDecoder.decode(URI(result.issueLink).rawQuery, Charsets.UTF_8.name())

    companion object {
        private const val ACTION = "command=start phase=complete outcome=failed code=Internal"
        private const val ENDPOINT = "\"server\": \"hk1.edge-example.org\""
        private const val OWN_IP = "192.0.2.84"
        private const val VISITED = "visited.example"
        private const val PACKAGE = "org.example.browser"
        private val SHOW_ALL = RedactionOptions(showNodeEndpoints = true, showOwnAddresses = true, showVisitedDomains = true, showAppNames = true)
    }
}
