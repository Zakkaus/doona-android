package dev.doona.android.feature.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.RvRecording
import dev.doona.android.feature.model.RvRecordingWrite
import dev.doona.android.honk.NativeSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What 記錄設定 has read, as [DiagReadState] says it, the write under way, and the write honk did not take. */
internal data class RecordingState(
    val value: RvRecording? = null,
    val failure: ErrorCode? = null,
    val answered: Boolean = false,
    val writeFailure: Pair<RvRecordingWrite, ErrorCode>? = null,
    val writing: RvRecordingWrite? = null,
)

private const val REFRESH_MS = 5_000L

/** 記錄設定 over honk's runtime settings: a write goes to honk, one at a time, and the page shows what honk replied. */
internal class RecordingViewModel(private val honk: NativeSettings, private val io: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    private val state = MutableStateFlow(RecordingState())
    val uiState: StateFlow<RecordingState> = state.asStateFlow()
    private var reading: Job? = null
    private var writing: Job? = null

    fun load() {
        // The write's reply is newer than anything a read started now would give.
        if (writing?.isActive == true) return
        reading?.cancel()
        reading = viewModelScope.launch {
            val answer = withContext(io) { runCatching { honk.recording() } }
            state.update { s ->
                val (shown, code) = diagAnswer(s.value?.let { Result.success(it) to s.failure }, answer)
                s.copy(value = shown.getOrNull(), failure = code ?: shown.exceptionOrNull()?.errorCode(), answered = true)
            }
        }
    }

    /**
     * [load] now and every few seconds, while the page is in front: honk stops an automatic recorder on its own about a
     * minute after its last reader. Reading the settings is no such reader.
     */
    suspend fun watch() {
        while (true) {
            if (reading?.isActive != true) load()
            delay(REFRESH_MS)
        }
    }

    /** [load], for a refused write that a new read settles. */
    fun reread() {
        state.update { it.copy(writeFailure = null) }
        load()
    }

    fun write(write: RvRecordingWrite) {
        if (writing?.isActive == true) return
        reading?.cancel()
        state.update { it.copy(writeFailure = null, writing = write) }
        writing = viewModelScope.launch {
            val answer = withContext(io) { runCatching { honk.setRecording(write) } }
            state.update { s -> answer.fold({ RecordingState(it, answered = true) }, { s.copy(writeFailure = write to it.errorCode(), writing = null) }) }
        }
    }

    companion object {
        fun factory(honk: NativeSettings): ViewModelProvider.Factory = viewModelFactory { initializer { RecordingViewModel(honk) } }
    }
}
