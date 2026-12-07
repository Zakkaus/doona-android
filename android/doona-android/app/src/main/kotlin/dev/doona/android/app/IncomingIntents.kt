package dev.doona.android.app

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import androidx.core.content.IntentCompat
import dev.doona.android.vpn.VpnLog
import java.io.IOException

/** Whether [intent] brings a text from another app: a link opened (VIEW) or a text or text file shared (SEND). */
internal fun isIncoming(intent: Intent): Boolean = intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_SEND

/**
 * The page [intent] asks for: a long press on the Quick Settings tile opens 節點, and a subscription's reminder its
 * 訂閱詳情.
 */
internal fun requestedPage(intent: Intent): AppKey? = when (intent.action) {
    TileService.ACTION_QS_TILE_PREFERENCES -> NodesKey
    MainActivity.ACTION_OPEN_SUBSCRIPTION -> intent.identifier?.let(::SubDetailKey)
    else -> null
}

/**
 * The text [intent] brings: a link opened, a text shared, or a shared text file, read through [resolver] up to
 * [INCOMING_MAX_BYTES] (as many share links as 新增節點 reads, with room to spare). Reads a file, so it runs off the main
 * thread. Null when the intent brings none or the file cannot be read. Only a `content://` stream is read, through the
 * read grant its sender gives with it: a `file://` one is refused unread, as it would be the app's own private files
 * or a path the sender could not hand over (Android has made handing a `file://` URI to another app an error since 7).
 */
internal fun incomingText(intent: Intent, resolver: ContentResolver): String? = when (intent.action) {
    Intent.ACTION_VIEW -> intent.dataString
    Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }?.let { readShared(resolver, it) }
    else -> null
}

private fun readShared(resolver: ContentResolver, uri: Uri): String? = try {
    resolver.openInputStream(uri)?.use { input ->
        // InputStream.readNBytes is API 33; the app runs from 31.
        val buffer = ByteArray(INCOMING_MAX_BYTES)
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) break
            read += n
        }
        String(buffer, 0, read, Charsets.UTF_8)
    }
} catch (e: IOException) {
    VpnLog.warn("import: shared file not read (${e.javaClass.simpleName})")
    null
} catch (e: SecurityException) {
    VpnLog.warn("import: shared file not read (${e.javaClass.simpleName})")
    null
}

private const val INCOMING_MAX_BYTES = 256 * 1024
