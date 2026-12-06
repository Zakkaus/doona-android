package dev.doona.android.honk

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.EmptyCoroutineContext

/** [events] over streams honk answers as scripted: each open takes the next script, and reads its items in order. */
class NativeEventsTest {
    private class Scripted(vararg scripts: List<NativeStreamItem?>) : NativeApi {
        private val scripts = ArrayDeque(scripts.toList())
        val opened = mutableListOf<String?>()
        var closed = 0

        override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse = error("unary")

        override fun stream(path: String, lastEventId: String?): NativeStream {
            opened += lastEventId
            val items = ArrayDeque(scripts.removeFirst())
            return object : NativeStream {
                override fun next() = items.removeFirstOrNull()

                override fun close() {
                    closed++
                }
            }
        }
    }

    /** A stream honk ended resumes after the last id; an expired cursor is one gap and a fresh start from the head. */
    @Test
    fun aDropResumesAndAnExpiredCursorIsAGap() = runBlocking {
        val api = Scripted(
            listOf(event("a"), event("b"), null),
            listOf(NativeResponse(409, refusal("event_cursor_expired"))),
            listOf(event("c")),
        )
        val cursor = StreamCursor()
        val read = api.events(PATH, cursor, EmptyCoroutineContext, retryMs = 0).take(4).toList()
        assertEquals(listOf("a", "b", null, "c"), read.map { it?.id })
        assertEquals(listOf(null, "b", null), api.opened)
        assertEquals(3 to "c", api.closed to cursor.id)
    }

    /** Any other refusal ends the flow with honk's error, the stream closed. */
    @Test
    fun aRefusalEndsTheFlow() = runBlocking {
        val api = Scripted(listOf(NativeResponse(404, refusal("capability_not_supported"))))
        val failure = runCatching { api.events(PATH, StreamCursor(), EmptyCoroutineContext).toList() }.exceptionOrNull()
        assertEquals(ErrorCode.Unsupported, (failure as EngineException).code)
        assertEquals(1, api.closed)
    }

    /** Cancelling the collection closes a stream whose read waits, which ends that read. */
    @Test(timeout = 5_000)
    fun aCancelClosesAWaitingRead() = runBlocking {
        val closed = CountDownLatch(1)
        val api = object : NativeApi {
            override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse = error("unary")

            override fun stream(path: String, lastEventId: String?): NativeStream = object : NativeStream {
                var read = false

                override fun next(): NativeStreamItem? {
                    if (!read) return event("a").also { read = true }
                    closed.await()
                    return null
                }

                override fun close() = closed.countDown()
            }
        }
        assertEquals("a", api.events(PATH, StreamCursor(), Dispatchers.IO).first()?.id)
        assertTrue(closed.count == 0L)
    }

    private fun event(id: String) = NativeEvent(id, "log", "{}")

    private fun refusal(code: String) = """{"error":{"code":"$code","message":"m","details":null},"request_id":"request-1"}"""

    private companion object {
        const val PATH = "/api/v1/logs?level=info"
    }
}
