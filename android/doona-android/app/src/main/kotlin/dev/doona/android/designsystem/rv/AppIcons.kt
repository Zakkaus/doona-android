package dev.doona.android.designsystem.rv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Icons by package and pixel size. The cache holds at most [MAX_BYTES] of bitmaps and drops the least recently used
 * first. A read that failed is not kept: the package may be installed, or its icon readable, the next time a row asks.
 */
internal object AppIcons {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val BYTES_PER_PIXEL = 4

    private class Icon(val bitmap: ImageBitmap, val updated: Long?)

    private val cache = object : LruCache<String, Icon>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Icon) = value.bitmap.width * value.bitmap.height * BYTES_PER_PIXEL
    }

    private fun key(packageName: String, px: Int) = "$px:$packageName"

    fun cached(packageName: String, px: Int): ImageBitmap? = cache.get(key(packageName, px))?.bitmap

    /** The icon of an app, or null when it could not be read. A kept one is read again once the app has been updated. */
    suspend fun load(context: Context, packageName: String, px: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = key(packageName, px)
        val updated = lastUpdate(context, packageName)
        val kept = cache.get(key)
        // An app that can no longer be asked about keeps the icon it had.
        if (kept != null && (updated == null || updated == kept.updated)) return@withContext kept.bitmap
        read(context, packageName, px)?.also { cache.put(key, Icon(it, updated)) }
    }

    private fun lastUpdate(context: Context, packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    } catch (_: Exception) {
        null
    }

    /** Draws the icon into a square of [px], which is what the box shows; any failure of the package manager is a miss. */
    private fun read(context: Context, packageName: String, px: Int): ImageBitmap? = try {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, px, px)
        drawable.draw(Canvas(bitmap))
        bitmap.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}
