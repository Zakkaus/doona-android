package dev.doona.android.app

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import androidx.core.content.IntentCompat
import dev.doona.android.feature.subscriptions.IncomingImport
import dev.doona.android.feature.subscriptions.classifyIncoming
import java.io.IOException
import java.io.InputStream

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

/** The pages a new activity starts with: 活動, or 偽裝圖示 over 設定 when [LauncherIcon] started it for a new icon. */
internal fun startPages(intent: Intent): List<AppKey> {
    val reopened = try {
        intent.getBooleanExtra(LauncherIcon.EXTRA_REOPEN, false)
    } catch (_: RuntimeException) { // Any app can start this activity, with extras that cannot be read.
        false
    }
    return if (reopened) listOf(ActivityKey, SettingsKey, DisguiseKey) else listOf(ActivityKey)
}

/**
 * Classifies a link or shared text. Reads only granted `content://` streams, off the main thread. Null when the other
 * app's extras or provider fail: they can throw any [RuntimeException].
 */
internal fun incomingImport(intent: Intent, resolver: ContentResolver): IncomingImport? = try {
    readIncoming(intent, resolver)
} catch (_: RuntimeException) {
    null
}

private fun readIncoming(intent: Intent, resolver: ContentResolver): IncomingImport? = when (intent.action) {
    Intent.ACTION_VIEW -> intent.dataString?.let(::classifyIncoming)

    Intent.ACTION_SEND -> {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        if (text != null) {
            classifyIncoming(text.toString())
        } else {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
                ?.let { readShared(resolver, it) }
        }
    }

    else -> null
}

private fun readShared(resolver: ContentResolver, uri: Uri): IncomingImport? {
    val text = try {
        val input = resolver.openInputStream(uri) ?: return null
        input.use(::readSharedText)
    } catch (_: IOException) {
        return null
    } ?: return IncomingImport.SharedFileTooLarge(SHARED_FILE_LIMIT_KIB)
    return classifyIncoming(text)
}

/** Null means the stream exceeds the size limit, not that it was empty. */
private fun readSharedText(input: InputStream): String? {
    // InputStream.readNBytes is API 33; the app runs from 31.
    val buffer = ByteArray(SHARED_FILE_LIMIT_KIB * 1024)
    var read = 0
    while (read < buffer.size) {
        val n = input.read(buffer, read, buffer.size - read)
        if (n < 0) return String(buffer, 0, read, Charsets.UTF_8)
        read += n
    }
    return if (input.read() == -1) String(buffer, Charsets.UTF_8) else null
}

private const val SHARED_FILE_LIMIT_KIB = 256
