package dev.doona.android.honk

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.CoroutineContext

/** Where a stream resumes: the id of the last event read, kept across collections of [events]. */
internal class StreamCursor {
    @Volatile
    var id: String? = null
}

/**
 * honk's SSE stream at [path] as a cold flow in [context]: collecting it opens the stream, and cancelling the collection
 * closes it. Each event's id goes to [cursor], and the stream opens after it, so a later collection resumes where this
 * one stopped. When honk ends the stream, it opens again after [retryMs]. When honk no longer keeps the cursor (409
 * `event_cursor_expired`), the flow emits null, the gap, and opens the stream from its head. Any other refusal ends
 * the flow with honk's [dev.doona.android.engine.EngineException].
 */
internal fun NativeApi.events(path: String, cursor: StreamCursor, context: CoroutineContext = Dispatchers.IO, retryMs: Long = STREAM_RETRY_MS): Flow<NativeEvent?> = flow {
    while (true) {
        val refusal = read(path, cursor) { emit(it) }
        if (refusal != null && cursorExpired(refusal)) {
            cursor.id = null
            emit(null)
        } else {
            refusal?.expectOk("GET", path)
            delay(retryMs)
        }
    }
}.flowOn(context)

/**
 * One connection of the stream at [path], each event to [onEvent] until it ends: honk's refusal, or null when honk or
 * its body ended it. The stream is closed when this returns or is cancelled; a cancel closes it from another
 * coroutine, as a blocked [NativeStream.next] sees no cancel. That coroutine starts at once, so a cancel before it
 * was dispatched still runs its close.
 */
private suspend fun NativeApi.read(path: String, cursor: StreamCursor, onEvent: suspend (NativeEvent) -> Unit): NativeResponse? {
    val stream = stream(path, cursor.id)
    return coroutineScope {
        val closer = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                stream.close()
            }
        }
        try {
            var item = stream.next()
            while (item is NativeEvent) {
                item.id?.let { cursor.id = it }
                onEvent(item)
                item = stream.next()
            }
            item as NativeResponse?
        } finally {
            closer.cancel()
        }
    }
}

private fun cursorExpired(refusal: NativeResponse): Boolean {
    if (refusal.status != 409) return false
    val code = runCatching { nativeJson.parseToJsonElement(refusal.body).jsonObject["error"]?.jsonObject?.get("code")?.jsonPrimitive?.content }
    return code.getOrNull() == "event_cursor_expired"
}

/** The pause before a stream honk ended opens again. */
private const val STREAM_RETRY_MS = 1_000L
