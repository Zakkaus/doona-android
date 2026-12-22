package dev.doona.android.feature

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

/** Opens the system's file picker with [input]; false on a device that has none. */
internal fun <I> ActivityResultLauncher<I>.opened(input: I): Boolean = try {
    launch(input)
    true
} catch (_: ActivityNotFoundException) {
    false
}
