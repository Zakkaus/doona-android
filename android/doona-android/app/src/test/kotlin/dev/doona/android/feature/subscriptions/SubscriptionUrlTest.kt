package dev.doona.android.feature.subscriptions

import dev.doona.android.feature.localnetwork.localHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class SubscriptionUrlTest {
    @Test
    fun `an http or https address with a host passes`() {
        listOf("https://example.invalid/sub", "http://example.invalid", "HTTPS://Example.invalid/a?token=1", "https://10.0.0.1:8443/x")
            .forEach { assertNull(it, urlProblem(it)) }
    }

    @Test
    fun `a name with characters beyond ASCII is left to the core`() {
        listOf("https://bücher.example/sub", "https://例え.jp/a?t=1", "http://xn--bcher-kva.example/").forEach { assertNull(it, urlProblem(it)) }
    }

    @Test
    fun `a pasted trailing space or newline is ignored`() {
        assertNull(urlProblem("  https://example.invalid/sub\n"))
    }

    @Test
    fun `cleartext needs consent except for local literals and local names`() {
        listOf(
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.1",
            "169.254.1.2",
            "127.42.0.1",
            "LOCALHOST.",
            "nas.LOCAL.",
            "bücher.local:8080",
            "[::1]",
            "[fe80::a]",
            "user@[fdff::1]:8080",
            "[::ffff:192.168.1.1]",
        ).forEach { assertFalse(it, needsHttpConsent("http://$it/sub")) }
        listOf(
            "example.invalid",
            "bücher.example",
            "192.168.1.1.example",
            "nas.local.example",
            "localhost@sub.example",
            "172.15.0.1",
            "172.32.0.1",
            "100.64.0.1",
            "010.0.0.1",
            "[2001:db8::1]",
        ).forEach { assertTrue(it, needsHttpConsent("HTTP://$it/sub")) }
        assertFalse(needsHttpConsent("https://example.invalid/sub"))
    }

    @Test
    fun `nothing or only blanks is empty`() {
        assertEquals(UrlProblem.Empty, urlProblem(""))
        assertEquals(UrlProblem.Empty, urlProblem("   \n"))
    }

    @Test
    fun `another scheme, no scheme or no host is invalid`() {
        listOf("ftp://example.invalid/sub", "example.invalid/sub", "vmess://abc", "https://", "https:///path", "not a url", "https://exa mple.invalid")
            .forEach { assertEquals(it, UrlProblem.Invalid, urlProblem(it)) }
    }

    @Test
    fun `the host is shown for an internationalized name too, without user info or port`() {
        assertEquals("bücher.example", subscriptionHost("https://bücher.example/sub"))
        assertEquals("例え.jp", subscriptionHost("https://user:token@例え.jp:8443/a?t=1"))
        assertEquals("xn--bcher-kva.example", subscriptionHost("http://xn--bcher-kva.example/"))
        assertEquals("example.invalid", subscriptionHost(" HTTPS://example.invalid:443/a\n"))
        assertEquals("[2001:db8::1]", subscriptionHost("https://[2001:db8::1]:8443/x"))
        assertEquals("", subscriptionHost("not a url"))
        assertEquals("a redacted query leaves the host", "192.168.1.20", subscriptionHost("http://192.168.1.20/sub?token=<redacted>#<redacted>"))
        assertTrue(onLocalNetwork("http://<redacted>@[fd00::1]:8080/sub?k=<redacted>"))
    }

    @Test
    fun `a name is on the local network by the addresses it resolves to, and a literal is never looked up`() {
        val lookups = mutableListOf<String>()
        val resolve = { name: String ->
            lookups += name
            when (name) {
                "nas.lan" -> arrayOf(InetAddress.getByName("203.0.113.5"), InetAddress.getByName("192.168.1.20"))
                "sub.example" -> arrayOf(InetAddress.getByName("203.0.113.5"))
                else -> throw UnknownHostException(name)
            }
        }
        assertTrue(localHost("nas.lan", resolve))
        assertFalse(localHost("sub.example", resolve))
        assertFalse("a name that does not resolve is not", localHost("gone.invalid", resolve))
        assertTrue(localHost("[fd00::1]", resolve))
        assertFalse(localHost("8.8.8.8", resolve))
        assertEquals(listOf("nas.lan", "sub.example", "gone.invalid"), lookups)
    }

    @Test
    fun `a link from another app opens the sheet that takes it`() {
        assertEquals(IncomingImport.Subscription("https://example.invalid/sub?t=1"), classifyIncoming(" https://example.invalid/sub?t=1\n"))
        assertEquals("a title line around one link", IncomingImport.Subscription("https://example.invalid/sub"), classifyIncoming("My provider\nhttps://example.invalid/sub"))
        assertEquals(IncomingImport.Nodes("vless://a@h:443#one"), classifyIncoming("vless://a@h:443#one"))
        assertEquals("share links only, the message around them left out", IncomingImport.Nodes("ss://YWVz@h:8388#a\ntrojan://p@h:443#b"), classifyIncoming("two nodes:\nss://YWVz@h:8388#a\n\ntrojan://p@h:443#b"))
        assertEquals("several web addresses are http nodes", IncomingImport.Nodes("http://h:8080\nhttps://h:8443"), classifyIncoming("http://h:8080\nhttps://h:8443"))
        assertNull(classifyIncoming(" \n"))
    }

    @Test
    fun `Clash and sing-box import links name the subscription and its name`() {
        assertEquals(
            IncomingImport.Subscription("https://example.invalid/sub?t=1&flag=clash", "My sub"),
            classifyIncoming("clash://install-config?url=https%3A%2F%2Fexample.invalid%2Fsub%3Ft%3D1%26flag%3Dclash&name=My%20sub"),
        )
        assertEquals(IncomingImport.Subscription("https://example.invalid/sub"), classifyIncoming("clash://install-config?url=https%3A%2F%2Fexample.invalid%2Fsub"))
        assertEquals(IncomingImport.Subscription("https://example.invalid/s", "Home"), classifyIncoming("sing-box://import-remote-profile?url=https%3A%2F%2Fexample.invalid%2Fs#Home"))
        assertEquals("no http(s) URL in it", IncomingImport.Invalid("clash://install-config?url=ftp%3A%2F%2Fh"), classifyIncoming("clash://install-config?url=ftp%3A%2F%2Fh"))
    }

    @Test
    fun `text neither sheet takes shows its first line in the link field`() {
        assertEquals(IncomingImport.Invalid("hello there"), classifyIncoming("hello there\nsecond line"))
        assertEquals(IncomingImport.Invalid("example.invalid/sub"), classifyIncoming("example.invalid/sub"))
        assertEquals(512, (classifyIncoming("x".repeat(2000)) as IncomingImport.Invalid).text.length)
    }
}
