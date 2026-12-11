package dev.doona.android.honk

import dev.doona.android.engine.Mode
import kotlinx.serialization.Serializable

/** honk's mode, kept for its next start. [pin] is Global's target: a node's id, or a group's name, as honk gives groups new ids at each start. */
@Serializable
internal data class SavedMode(val mode: Mode, val kind: String? = null, val pin: String? = null)

/**
 * This mode as [SavedMode] keeps it; null for a mode the app does not know, and for the one honk starts in, so a mode it
 * could not take at its start stays saved.
 */
internal fun HonkRuntimeMode.saved(): SavedMode? = engineMode?.takeIf { revision > 0 }?.let { mode ->
    val pinned = target.takeIf { mode == Mode.Global }
    SavedMode(mode, pinned?.kind, if (pinned?.kind == "group") pinned.name else pinned?.id)
}

/** Sends [saved] to a honk that just started, in rule mode. A pinned group it no longer has leaves that mode; a pinned node it no longer has, honk refuses. */
internal fun NativeApi.restoreMode(saved: SavedMode) {
    if (saved.mode == Mode.Rule) return
    val id = if (saved.kind == "group") NativeCatalog(this).summaries().find { it.name == saved.pin }?.id ?: return else saved.pin
    NativeRuntime(this).setMode(saved.mode, id?.let { HonkModePin(checkNotNull(saved.kind), it) })
}
