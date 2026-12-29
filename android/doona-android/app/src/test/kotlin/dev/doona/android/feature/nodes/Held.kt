package dev.doona.android.feature.nodes

import kotlinx.coroutines.CoroutineDispatcher
import kotlin.coroutines.CoroutineContext

/** A dispatcher that holds what it is given until [release]: the first read waits, as before honk answers. */
internal class Held : CoroutineDispatcher() {
    private val held = mutableListOf<Runnable>()
    private var open = false

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (open) block.run() else held += block
    }

    fun release() {
        open = true
        held.toList().also { held.clear() }.forEach { it.run() }
    }
}
