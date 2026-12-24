package dev.doona.android.feature.subscriptions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireguardConfTest {
    private val conf = """
        [Interface]
        PrivateKey = $PRIVATE
        Address = 10.0.0.2/32
        DNS = 1.1.1.1
        MTU = 1420
        PostUp = iptables -A FORWARD -i %i -j ACCEPT

        [Peer]
        PublicKey = $PUBLIC
        PresharedKey = $SHARED
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = vpn.example.com:51820
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun anOrdinaryFileBecomesALink() {
        assertEquals(
            "wireguard://$PRIVATE_ENCODED@vpn.example.com:51820?publickey=$PUBLIC_ENCODED&presharedkey=$SHARED_ENCODED" +
                "&address=10.0.0.2%2F32&allowedips=0.0.0.0%2F0,%3A%3A%2F0&mtu=1420&keepalive=25#home%20lab",
            wireguardLink(conf, "home lab"),
        )
    }

    @Test
    fun anIpv6EndpointKeepsItsBracketsAndKeepaliveOffIsNone() {
        val link = wireguardLink(conf.replace("vpn.example.com", "[2001:db8::1]").replace("= 25", "= off"))!!
        assertTrue("@[2001:db8::1]:51820?" in link)
        assertTrue("keepalive" !in link)
    }

    @Test
    fun repeatedLinesAreJoined() {
        val link = wireguardLink(conf.replace("Address = 10.0.0.2/32", "Address = 10.0.0.2/32\nAddress = fd00::2/128"))!!
        assertTrue("&address=10.0.0.2%2F32,fd00%3A%3A2%2F128&" in link)
    }

    @Test
    fun commentsCrlfABomAndAnyCaseAreRead() {
        val messy = "\uFEFF# home\r\n; lab\r\n" + conf.replace("PrivateKey = ", "privatekey=").replace("[Peer]", "[PEER] # one").replace("\n", "\r\n")
        assertEquals(wireguardLink(conf), wireguardLink(messy))
    }

    @Test
    fun morePeersAndAmneziaKeysAreLeftForHonkToRefuse() {
        assertTrue(wireguardLink("$conf\n[Peer]\nPublicKey = $SHARED\nEndpoint = 192.0.2.1:1")!!.endsWith("&peers=2"))
        assertTrue("&jc=4&" in wireguardLink(conf.replace("MTU = 1420", "Jc = 4\nMTU = 1420")).orEmpty() + "&")
    }

    @Test
    fun reservedBytesStayInTheLinkFromEitherSection() {
        assertTrue(wireguardLink("$conf\nReserved = 1,2,3")!!.endsWith("&reserved=1%2C2%2C3"))
        assertTrue(wireguardLink(conf.replace("MTU = 1420", "Reserved = 1 , 2, 3"))!!.endsWith("&reserved=1%2C2%2C3"))
    }

    @Test
    fun anIncompleteFileOrAnyOtherTextIsNone() {
        assertNull(wireguardLink(conf.replace(Regex("Endpoint.*"), "")))
        assertNull(wireguardLink(conf.replace(":51820", "")))
        assertNull(wireguardLink("$conf\nvless://id@192.0.2.1:443?type=tcp"))
        assertNull(wireguardLink("$conf\n$conf"))
        assertNull(wireguardLink("hello"))
    }

    @Test
    fun confsAmongLinksBecomeLinksAndEveryOtherLineKeepsItsNumber() {
        val blank = "\n".repeat(conf.lines().size - 1)
        val link = wireguardLink(conf)
        assertEquals("$VLESS\n$link$blank\n$VLESS\nhello", linkedConfs("$VLESS\n$conf\n$VLESS\nhello"))
        assertEquals("$link$blank\n$link$blank", linkedConfs("$conf\n$conf"))
        assertEquals("$link$blank\n$VLESS", linkedConfs("$conf\n$VLESS".replace("\n", "\r\n")))
    }

    @Test
    fun linesAfterTheEndpointStayInTheLink() {
        val late = conf.replace("AllowedIPs = 0.0.0.0/0, ::/0\n", "") + "\n# all traffic\nAllowedIPs = 0.0.0.0/0, ::/0"
        assertEquals(wireguardLink(conf), linkedConfs(late).trimEnd())
    }

    @Test
    fun anIncompleteConfAndTextWithoutOneAreUnchanged() {
        val incomplete = conf.replace(Regex("Endpoint.*"), "") + "\n$VLESS"
        assertEquals(incomplete, linkedConfs(incomplete))
        assertEquals("$VLESS\r\nhello", linkedConfs("$VLESS\r\nhello"))
    }

    @Test
    fun aSharedConfOpensTheNodeSheet() {
        assertEquals(IncomingImport.Nodes(wireguardLink(conf)!!), classifyIncoming(conf))
        assertEquals(IncomingImport.Nodes(wireguardLink(conf)!!), classifyIncoming("my config:\n$conf"))
        val incomplete = conf.replace(Regex("Endpoint.*"), "").trim()
        assertEquals(IncomingImport.Nodes(incomplete), classifyIncoming(incomplete))
    }

    private companion object {
        const val VLESS = "vless://id@192.0.2.1:443?type=tcp"

        // 32 equal bytes each.
        const val PRIVATE = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
        const val PUBLIC = "AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI="
        const val SHARED = "+/v7+/v7+/v7+/v7+/v7+/v7+/v7+/v7+/v7+/v7+/s="
        const val PRIVATE_ENCODED = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE%3D"
        const val PUBLIC_ENCODED = "AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI%3D"
        const val SHARED_ENCODED = "%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fv7%2B%2Fs%3D"
    }
}
