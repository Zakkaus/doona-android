package dev.doona.android.report

import android.net.InetAddresses
import android.os.Process
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.net.InetAddress
import java.net.InetSocketAddress

@RunWith(AndroidJUnit4::class)
@Config(shadows = [FlowOwnerTest.NumericAddresses::class])
class FlowOwnerTest {
    @Test
    fun passesResolvedAppSideEndpointsToTheOwnerLookup() {
        for ((protocol, expectedUid) in listOf(OsConstants.IPPROTO_TCP to 10123, OsConstants.IPPROTO_UDP to Process.INVALID_UID)) {
            val uid = connectionOwnerUid(protocol, "172.19.0.1:41001", "192.0.2.1:443") { transport, local, remote ->
                assertEquals(protocol, transport)
                assertFalse(local.isUnresolved)
                assertFalse(remote.isUnresolved)
                assertEquals("172.19.0.1", local.address.hostAddress)
                assertEquals(41001, local.port)
                assertEquals("192.0.2.1", remote.address.hostAddress)
                assertEquals(443, remote.port)
                expectedUid
            }
            assertEquals(expectedUid, uid)
        }
    }

    @Test
    fun passesBracketedIpv6EndpointsToTheOwnerLookup() {
        val uid = connectionOwnerUid(OsConstants.IPPROTO_TCP, "[fd00::1]:41001", "[2001:db8::2]:443") { _, local, remote ->
            assertEquals(InetSocketAddress(InetAddresses.parseNumericAddress("fd00::1"), 41001), local)
            assertEquals(InetSocketAddress(InetAddresses.parseNumericAddress("2001:db8::2"), 443), remote)
            10123
        }
        assertEquals(10123, uid)
    }

    @Test
    fun anEndpointThatDoesNotParseHasNoOwner() {
        val endpoints = listOf(
            "172.19.0.1" to "192.0.2.1:443",
            "172.19.0.1:41001" to "192.0.2.1:",
            "172.19.0.1:70000" to "192.0.2.1:443",
            "[fd00::1]:41001" to "[2001:db8::g]:443",
            "[fd00::1]:41001" to "[localhost]:443",
        )
        for ((local, remote) in endpoints) {
            val uid = connectionOwnerUid(OsConstants.IPPROTO_TCP, local, remote) { _, _, _ -> error("looked up $local -> $remote") }
            assertEquals(Process.INVALID_UID, uid)
        }
    }

    // Robolectric normally delegates to getByName, which accepts brackets and resolves host names.
    @Implements(InetAddresses::class)
    class NumericAddresses {
        companion object {
            @JvmStatic
            @Implementation
            fun parseNumericAddress(address: String): InetAddress = com.google.common.net.InetAddresses.forString(address)
        }
    }
}
