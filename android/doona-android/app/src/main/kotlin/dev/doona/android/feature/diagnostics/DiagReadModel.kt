package dev.doona.android.feature.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.honk.NativeApi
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

/**
 * What a diagnostic page has read: [value], the value it shows, and [failure], why the last read failed (null: it did
 * not); neither until honk first answers. A read again that failed for a passing reason keeps [value] with its
 * [failure] ([diagAnswer]); any other failure leaves no value. [busy] while 載入較舊記錄 asks for more, and
 * [moreFailure] when it failed.
 */
internal data class DiagReadState<T>(
    val value: T? = null,
    val failure: ErrorCode? = null,
    val answered: Boolean = false,
    val busy: Boolean = false,
    val moreFailure: ErrorCode? = null,
)

/**
 * A diagnostic read held by its entry and shared by its steps. One-shot pages read when created and on return from
 * another page. DNS pages opt out of that first read and refresh through [watchDns] while in front.
 */
internal class DiagReadModel<T>(private val read: () -> T, startImmediately: Boolean, private val reads: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    private val state = MutableStateFlow(DiagReadState<T>())
    val uiState: StateFlow<DiagReadState<T>> = state.asStateFlow()
    private var job: Job? = null

    /** The DNS log snapshot the user opened a record from, held until the list resumes. */
    var stepValue: T? = null

    /** How many pages now show this read (a page and its step, while one comes and the other goes), and whether one has. */
    private var showing = 0
    private var shownOnce = false

    init {
        if (startImmediately) reload()
    }

    /**
     * A page showing this read came into composition or back into sight: back from another page, which covered it, it reads again; back
     * from its own step, which showed it until this page came back, it does not.
     */
    fun shown() {
        if (showing++ == 0 && shownOnce) reload()
        shownOnce = true
    }

    /** A page showing this read left the composition. */
    fun hidden() {
        showing--
    }

    fun reload() {
        job?.cancel()
        job = viewModelScope.launch {
            val answer = withContext(reads) { runCatching(read) }
            state.update { s ->
                val (shown, code) = diagAnswer(s.value?.let { Result.success<T>(it) to s.failure }, answer)
                DiagReadState(shown.getOrNull(), code ?: shown.exceptionOrNull()?.errorCode(), answered = true)
            }
        }
    }

    /** The route cancels this loop on pause. Returning from a record keeps its list until the next tick. */
    suspend fun watchDns(refresh: ((T?) -> T)?) {
        if (stepValue != null) {
            stepValue = null
            delay(DNS_REFRESH_MS)
        }
        while (true) {
            val reading = job
            val held = state.value.value
            if (reading?.isActive != true && !state.value.busy) {
                val answer = withContext(reads) { runCatching { if (refresh == null) read() else refresh(held) } }
                state.update { s ->
                    // A reload or a page appended while polling supersedes this snapshot.
                    if (job !== reading || s.busy || s.value !== held) {
                        s
                    } else {
                        answer.fold(
                            { s.copy(value = it, failure = null, answered = true) },
                            { s.copy(failure = it.errorCode(), answered = true) },
                        )
                    }
                }
            }
            delay(DNS_REFRESH_MS)
        }
    }

    /** Reads [next] and adds it to the value with [add], once at a time; a read again or a failure keeps what was read. */
    fun <R> more(next: () -> R, add: (T, R) -> T) {
        if (state.value.busy) return
        state.update { it.copy(busy = true) }
        val reading = job
        viewModelScope.launch {
            val answer = withContext(reads) { runCatching(next) }
            // A read again since this started replaced what this would add to.
            if (job !== reading) return@launch
            state.update { s ->
                val value = s.value
                if (value == null) s.copy(busy = false) else answer.fold({ s.copy(value = add(value, it), busy = false, moreFailure = null) }, { s.copy(busy = false, moreFailure = it.errorCode()) })
            }
        }
    }

    companion object {
        fun <T> factory(startImmediately: Boolean = true, read: () -> T): ViewModelProvider.Factory = viewModelFactory { initializer { DiagReadModel(read, startImmediately) } }
    }
}

/** 總覽's 重載, held by the page's entry: it stays busy, and is not sent again, while another page covers this one. */
internal class ReloadModel(private val api: NativeApi, private val calls: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    private val state = MutableStateFlow(ReloadState())
    val uiState: StateFlow<ReloadState> = state.asStateFlow()

    /** Reloads honk once at a time, and runs [done] when it has. */
    fun reload(done: () -> Unit) {
        if (state.value.busy) return
        state.value = ReloadState(busy = true)
        viewModelScope.launch {
            val failure = withContext(calls) { runCatching { api.reload() } }.exceptionOrNull()?.errorCode()
            state.value = ReloadState(failure = failure)
            if (failure == null) done()
        }
    }
}

internal data class ReloadState(val busy: Boolean = false, val failure: ErrorCode? = null)

/** DNS 查詢's query, held by the page's entry: its answer outlives a rotation, and one still running is not sent again. */
internal class DnsQueryModel(private val api: NativeApi, private val calls: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    private val state = MutableStateFlow(DnsQueryState())
    val uiState: StateFlow<DnsQueryState> = state.asStateFlow()

    /** The last [query] again, as it was asked. */
    fun retry() {
        state.value.asked?.let(::query)
    }

    fun query(question: DnsQuestion) {
        if (state.value.busy) return
        // Another question does not take the last one's failure along.
        state.update { it.copy(busy = true, failure = it.failure.takeIf { _ -> it.asked == question }, asked = question) }
        viewModelScope.launch {
            val answer = withContext(calls) { runCatching { api.dnsQuery(question.name, question.bypass, question.type, question.upstream) } }
            state.value = DnsQueryState(answer.getOrDefault(emptyList()), answer.exceptionOrNull()?.errorCode(), asked = question)
        }
    }
}

/** What DNS 查詢's form asks. */
internal data class DnsQuestion(val name: String, val bypass: Boolean, val type: String?, val upstream: String?)

internal data class DnsQueryState(val results: List<RvDnsResult> = emptyList(), val failure: ErrorCode? = null, val busy: Boolean = false, val asked: DnsQuestion? = null)

// honk renews automatic DNS recording for 60 seconds per successful log read.
private const val DNS_REFRESH_MS = 5_000L
