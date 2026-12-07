package dev.doona.android.feature.nodes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.doona.android.feature.model.RvNodeSort

/** A state the app keeps: a new value goes to [keep]; [restore] sets the kept one unless a pick came first. */
internal class RvStored<T>(initial: T, private val keep: (T) -> Unit) : MutableState<T> {
    private val state = mutableStateOf(initial)
    private var picked = false

    override var value: T
        get() = state.value
        set(next) {
            if (next == state.value) return
            picked = true
            state.value = next
            keep(next)
        }

    fun restore(kept: T) {
        if (!picked) state.value = kept
    }

    override fun component1(): T = value

    override fun component2(): (T) -> Unit = { value = it }
}

/** 排序 as the app keeps it ([NodesViewModel.sort]), one choice for every node list. */
internal val LocalRvNodeSort = staticCompositionLocalOf<MutableState<RvNodeSort>?> { null }

/** [LocalRvNodeSort], or the page's own beginning at [initial] where none is given, as in a sample. */
@Composable
internal fun rememberRvNodeSort(initial: RvNodeSort = RvNodeSort.Latency): MutableState<RvNodeSort> =
    LocalRvNodeSort.current ?: rememberSaveable { mutableStateOf(initial) }
