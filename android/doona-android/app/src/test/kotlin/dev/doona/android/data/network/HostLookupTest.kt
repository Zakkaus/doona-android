package dev.doona.android.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HostLookupTest {
    private val addresses = arrayOf(InetAddress.getByName("2001:db8::1"), InetAddress.getByName("192.0.2.1"))
    private val expected = addresses.map { it.address }.toTypedArray()

    @Test
    fun keepsBothAddressFamiliesInNetworkOrder() {
        assertTrue(expected.contentDeepEquals(boundedHostLookup { addresses }))
    }

    @Test(timeout = 5_000)
    fun anUninterruptibleLookupTimesOutBeforeHonkAndLeavesRoomForTheNextLookup() {
        val entered = CountDownLatch(1)
        val blocked = CompletableFuture<Array<InetAddress>>()
        try {
            val start = System.nanoTime()
            val result = boundedHostLookup {
                entered.countDown()
                blocked.join() // Like a stuck platform lookup, ignores cancellation interrupts.
            }
            val elapsed = System.nanoTime() - start
            assertEquals(0L, entered.count)
            assertNull(result)
            assertTrue(elapsed < TimeUnit.SECONDS.toNanos(3))
            assertTrue(expected.contentDeepEquals(boundedHostLookup { addresses }))
        } finally {
            blocked.complete(emptyArray())
        }
    }
}
