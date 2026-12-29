package dev.doona.android.feature.config

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.designsystem.rv.RvDiffFile
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.passing
import dev.doona.android.feature.policies.HonkPolicyRead
import dev.doona.android.feature.subscriptions.needsHttpConsent
import dev.doona.android.honk.HonkImportLimits
import dev.doona.android.honk.HonkValidation
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeRevisions
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.daeCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import dev.doona.android.feature.attempt as readAttempt

/** A page of the configuration that reads once and again on 重試: its [value] once read, why the last read failed. */
@Immutable
internal data class ConfigRead<T>(val value: T? = null, val failure: ErrorCode? = null)

/**
 * Reads [load] on [reads] into [state] now and on every [retry], which cancels a read still running, so an older read
 * cannot land over a newer one; a read that failed for a passing reason ([ErrorCode.passing]) keeps what was read
 * before, any other leaves nothing.
 */
internal abstract class ConfigReadViewModel<T>(protected val reads: CoroutineDispatcher) : ViewModel() {
    protected val state = MutableStateFlow(ConfigRead<T>())
    val uiState: StateFlow<ConfigRead<T>> = state.asStateFlow()

    /** Blocking reads of honk. */
    protected abstract suspend fun load(): T

    private var reading: Job? = null

    fun retry() {
        reading?.cancel()
        // Published here and not on [reads]: a cancelled read's blocking calls still run to their end.
        reading = viewModelScope.launch {
            withContext(reads) { readAttempt { load() } }.fold(
                onSuccess = { state.value = ConfigRead(it) },
                onFailure = { error ->
                    val code = error.errorCode()
                    state.update { if (code.passing) it.copy(failure = code) else ConfigRead(failure = code) }
                },
            )
        }
    }

    /** Runs [block] on [reads]; by default a failure keeps the previously loaded value. */
    protected fun attempt(onFailure: (ErrorCode) -> Unit = { code -> state.update { it.copy(failure = code) } }, block: suspend () -> Unit): Job =
        viewModelScope.launch(reads) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onFailure(error.errorCode())
            }
        }
}

/** A 重新命名 honk did not take: why, and what was [tried], for the sheet to open on again. */
@Immutable
internal data class RvRenameFailure(val code: ErrorCode, val tried: RvRevisionRename)

/** 版本紀錄 and a revision's page: a [ConfigReadViewModel] that also names revisions. */
internal abstract class ConfigRenameViewModel<T>(protected val api: NativeApi, reads: CoroutineDispatcher) : ConfigReadViewModel<T>(reads) {
    private val _renameFailure = MutableStateFlow<RvRenameFailure?>(null)

    /** The last 重新命名 that did not land, until its banner is read. */
    val renameFailure: StateFlow<RvRenameFailure?> = _renameFailure.asStateFlow()

    /** 重新命名: names revision [rev] [name], or takes its name away for null; the page then reads again, a read of its own. */
    fun rename(rev: Long, name: String?) {
        _renameFailure.value = null
        attempt(onFailure = { _renameFailure.value = RvRenameFailure(it, RvRevisionRename(rev, name.orEmpty())) }) {
            NativeRevisions(api).rename(rev, name)
            retry()
        }
    }

    fun renameSeen() {
        _renameFailure.value = null
    }
}

/** 設定檔 and its 相容性 list: honk's accepted files (`GET /config`) and what it runs from them. */
internal class ConfigOverviewViewModel(
    private val api: NativeApi,
    private val now: () -> Long = System::currentTimeMillis,
    reads: CoroutineDispatcher = Dispatchers.IO,
    private val httpOrigins: (String) -> List<String>? = api::daeHttpOrigins,
) : ConfigReadViewModel<RvConfigState>(reads) {
    private val _imported = MutableStateFlow<RvConfigImport?>(null)
    private var importing: Job? = null

    /** The picked file awaiting consent, or the result of its import until its banner is read. */
    val imported: StateFlow<RvConfigImport?> = _imported.asStateFlow()

    override suspend fun load(): RvConfigState {
        val native = NativeConfig(api)
        val routing = NativeRouting(api)
        val read = rvConfigState(native.config(), HonkPolicyRead.read(api), routing.dnsRules(), routing.dnsUpstreams().upstreams.count { it.source != null }, now())
        val capabilities = native.capabilities()
        return read.copy(canCreate = capabilities.create, canInclude = capabilities.includeIn)
    }

    fun import(open: () -> InputStream?) = importAction { native ->
        val limits = native.importLimits()
        val text = open()?.use { readImport(it, limits.readBytes) } ?: return@importAction RvConfigImport.Failed(null)
        val origins = httpOrigins(text)
        if (origins == null || origins.any(::needsHttpConsent)) {
            RvConfigImport.AwaitingHttpConsent(text, limits, unchecked = origins == null)
        } else {
            importOutcome(native.importEntry(text, limits))
        }
    }

    fun confirmHttpImport(pending: RvConfigImport.AwaitingHttpConsent) {
        if (_imported.value !== pending) return
        importAction { importOutcome(it.importEntry(pending.text, pending.limits)) }
    }

    private fun importAction(action: suspend (NativeConfig) -> RvConfigImport) {
        importing?.cancel()
        _imported.value = null
        importing = viewModelScope.launch {
            val result = withContext(reads) {
                try {
                    action(NativeConfig(api))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    RvConfigImport.Failed(null)
                } catch (error: Exception) {
                    RvConfigImport.Failed(error.errorCode())
                }
            }
            _imported.value = result
            if (result == RvConfigImport.Done) retry()
        }
    }

    private fun importOutcome(check: HonkValidation): RvConfigImport {
        if (!check.valid) {
            val error = check.diagnostics.firstOrNull { it.level == "error" } ?: check.diagnostics.firstOrNull()
            // A line in another file is not a line of the picked one; only candidate-0 is that.
            return RvConfigImport.Rejected(error?.message, error?.takeIf { it.sourceId == "candidate-0" }?.line)
        }
        return RvConfigImport.Done
    }

    fun importSeen(result: RvConfigImport) {
        _imported.compareAndSet(result, null)
    }

    private val _writeFailure = MutableStateFlow<ErrorCode?>(null)

    /** Why the last removal or 新增檔案 did not land. */
    val writeFailure: StateFlow<ErrorCode?> = _writeFailure.asStateFlow()

    /** The write [writeFailure] is of, for 重試. */
    private var rewrite: () -> Unit = {}

    /** 重試 of [writeFailure]: makes the write again over the files as they are now, or only reads where it may have landed. */
    fun retryWrite() {
        val code = _writeFailure.value ?: return
        _writeFailure.value = null
        if (code == ErrorCode.Unconfirmed) retry() else rewrite()
    }

    fun removeFile(path: String) {
        val parent = state.value.value?.files?.firstOrNull { it.path == path }?.parent ?: return
        _writeFailure.value = null
        viewModelScope.launch(reads) {
            try {
                val native = NativeConfig(api)
                val source = native.config().files.firstOrNull { it.path == parent } ?: throw EngineException(ErrorCode.NotFound)
                val content = removeInclude(source.content, path) ?: throw EngineException(ErrorCode.NotFound)
                native.replace(source, content)
                retry()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                rewrite = { removeFile(path) }
                _writeFailure.value = error.errorCode()
            }
        }
    }

    private val _notIncluded = MutableStateFlow<String?>(null)

    /** The path the last 新增檔案 asked for that no include loads, until its banner is read. */
    val notIncluded: StateFlow<String?> = _notIncluded.asStateFlow()

    /**
     * 新增檔案: honk adds the empty file at [path] and, where it can, its include line to the entry in the same write,
     * then reloads; the page reads again. Where it cannot, it takes only a path an include already loads and refuses any
     * other as an invalid argument ([notIncluded]).
     */
    fun createFile(path: String) {
        _writeFailure.value = null
        _notIncluded.value = null
        viewModelScope.launch(reads) {
            val native = NativeConfig(api)
            var includes = false
            try {
                includes = native.capabilities().includeIn
                if (includes) createIncluded(native, path) else native.create(path, "")
                retry()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val code = error.errorCode()
                when {
                    !includes && code == ErrorCode.InvalidArgument -> _notIncluded.value = path

                    includes && code == ErrorCode.Unconfirmed -> unconfirmedCreate(native, path)

                    else -> {
                        rewrite = { createFile(path) }
                        _writeFailure.value = code
                    }
                }
            }
        }
    }

    /** The file and its include line in one write; an entry changed meanwhile is read again and the write tried once more. */
    private suspend fun createIncluded(native: NativeConfig, path: String) {
        try {
            native.create(path, "", native.config().main)
        } catch (error: EngineException) {
            if (error.code != ErrorCode.Conflict) throw error
            native.create(path, "", native.config().main)
        }
    }

    /**
     * honk may have written the file and not the entry's line, so it is not written again: a path the configuration does
     * not load is [notIncluded].
     */
    private fun unconfirmedCreate(native: NativeConfig, path: String) {
        try {
            if (native.config().files.none { it.path == path }) _notIncluded.value = path
            retry()
        } catch (_: Exception) {
            _writeFailure.value = ErrorCode.Unconfirmed
        }
    }

    fun notIncludedSeen() {
        _notIncluded.value = null
    }

    companion object {
        fun factory(api: NativeApi): ViewModelProvider.Factory = viewModelFactory { initializer { ConfigOverviewViewModel(api) } }
    }
}

private fun readImport(input: InputStream, limit: Int): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val n = input.read(buffer, 0, minOf(buffer.size, limit - bytes.size() + 1))
        if (n < 0) return bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
        if (bytes.size() + n > limit) throw EngineException(ErrorCode.SourceLimit)
        bytes.write(buffer, 0, n)
    }
}

/** [content] without [path] in its `include { }` block, or null when no block names it. */
private fun removeInclude(content: String, path: String): String? {
    val lines = content.lines().toMutableList()
    val named = { entry: String -> entry.trim('\'', '"', ',', ' ') == path }
    var inside = false
    for ((i, line) in lines.withIndex()) {
        val code = daeCode(line)
        val inline = INLINE_INCLUDE.matchEntire(code)?.groupValues?.get(1)
        when {
            inline != null -> {
                val entries = inline.split(Regex("""\s+"""))
                if (entries.any(named)) {
                    lines[i] = line.replace(inline, entries.filterNot(named).joinToString(" "))
                    return lines.joinToString("\n")
                }
            }

            !inside && INCLUDE_OPEN.matches(code) -> inside = true

            inside && code == "}" -> inside = false

            inside && named(code) -> return lines.filterIndexed { at, _ -> at != i }.joinToString("\n")
        }
    }
    return null
}

private val INCLUDE_OPEN = Regex("""include\s*\{""")
private val INLINE_INCLUDE = Regex("""include\s*\{(.*)\}""")

internal sealed interface RvConfigImport {
    /** [unchecked]: the text could not be checked, so it only may name a plain-HTTP subscription. */
    class AwaitingHttpConsent(val text: String, val limits: HonkImportLimits, val unchecked: Boolean) : RvConfigImport

    data object Done : RvConfigImport

    /** [line] counts in the picked text, null when honk does not place the error there. */
    data class Rejected(val message: String?, val line: Long? = null) : RvConfigImport

    data class Failed(val code: ErrorCode?) : RvConfigImport
}

/** 版本紀錄's content: the revisions newest first and the active one; [canRename], honk names revisions. */
@Immutable
internal data class RvHistory(val revisions: List<RvRevision>, val headRev: Long?, val nowEpochMs: Long, val canRename: Boolean = false)

/**
 * 版本紀錄: honk's configuration db (`GET /x-honk/config/revisions`). 匯出設定檔 hands honk's export of the accepted
 * files ([exported], one inlined document of the kind the sheet chose) on for the picker to write.
 */
internal class ConfigHistoryViewModel(
    api: NativeApi,
    private val now: () -> Long = System::currentTimeMillis,
    reads: CoroutineDispatcher = Dispatchers.IO,
) : ConfigRenameViewModel<RvHistory>(api, reads) {
    private val _exported = MutableStateFlow<String?>(null)
    val exported: StateFlow<String?> = _exported.asStateFlow()
    private val _exporting = MutableStateFlow(false)

    /** From [export] until honk refuses, the picker is cancelled or its file is written and noticed: one export at a time. */
    val exporting: StateFlow<Boolean> = _exporting.asStateFlow()
    private val _exportNotice = MutableStateFlow(ConfigRead<Unit>())

    /** The last export's end until its banner is read: a value once the file is written, or why it failed. */
    val exportNotice = _exportNotice.asStateFlow()

    override suspend fun load(): RvHistory {
        val history = try {
            NativeRevisions(api).revisions()
        } catch (error: EngineException) {
            if (error.code != ErrorCode.Unsupported) throw error
            return RvHistory(emptyList(), null, now())
        }
        return RvHistory(history.revisions.map(::rvRevision), history.active, now(), NativeConfig(api).capabilities().rename)
    }

    fun export(kind: ExportKind = ExportKind.Portable) {
        if (_exporting.value) return
        _exporting.value = true
        exportNoticeSeen()
        val failed = { code: ErrorCode ->
            _exporting.value = false
            _exportNotice.value = ConfigRead(failure = code)
        }
        attempt(onFailure = failed) { _exported.value = NativeConfig(api).export(kind == ExportKind.Archive) }
    }

    /** The export's banner was read. */
    fun exportNoticeSeen() {
        _exportNotice.value = ConfigRead()
    }

    fun exportHandled(open: (() -> java.io.OutputStream?)?) {
        val text = _exported.value
        _exported.value = null
        if (open == null) {
            _exporting.value = false
            return
        }
        attempt(onFailure = { _exportNotice.value = ConfigRead(failure = ErrorCode.WriteFailed) }) {
            checkNotNull(text)
            checkNotNull(open()).bufferedWriter().use { it.write(text) }
            _exportNotice.value = ConfigRead(Unit)
        }.invokeOnCompletion { _exporting.value = false }
    }

    companion object {
        fun factory(api: NativeApi): ViewModelProvider.Factory = viewModelFactory { initializer { ConfigHistoryViewModel(api) } }
    }
}

/**
 * One revision's page: the revision and the files restoring it changes against the active one, line by line (null when
 * honk could not hand their text over); [canRename], honk names revisions.
 */
@Immutable
internal data class RvRevisionView(val revision: RvRevision, val files: List<RvDiffFile>?, val nowEpochMs: Long, val headRev: Long?, val canRename: Boolean = false)

/**
 * honk lists revisions without their text; the page reads the stored files of this one and of the head when it opens,
 * and keeps only their diff. Restoring activates the revision as a new head.
 */
internal class ConfigRevisionViewModel(
    api: NativeApi,
    private val rev: Long,
    private val now: () -> Long = System::currentTimeMillis,
    reads: CoroutineDispatcher = Dispatchers.IO,
) : ConfigRenameViewModel<RvRevisionView>(api, reads) {
    private val _restored = MutableStateFlow(false)
    val restored: StateFlow<Boolean> = _restored.asStateFlow()

    init {
        retry()
    }

    override suspend fun load(): RvRevisionView {
        val native = NativeRevisions(api)
        val history = native.revisions()
        val revision = history.revisions.map(::rvRevision).firstOrNull { it.rev == rev } ?: throw EngineException(ErrorCode.NotFound)
        val head = history.active
        val files = when (head) {
            rev -> emptyList()

            null -> null

            // A diff honk cannot hand over leaves 「—」, and 還原 still works.
            else -> try {
                rvRestoreDiff(native.revision(head).files, native.revision(rev).files)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        return RvRevisionView(revision, files, now(), head, NativeConfig(api).capabilities().rename)
    }

    private val _restoreFailure = MutableStateFlow<ErrorCode?>(null)

    /** Why the last 還原 did not land, apart from the page's read ([uiState]'s failure), until its banner is read. */
    val restoreFailure: StateFlow<ErrorCode?> = _restoreFailure.asStateFlow()

    private val _restoring = MutableStateFlow(false)
    val restoring: StateFlow<Boolean> = _restoring.asStateFlow()

    /** 還原; a tap while one runs, or once it landed, does nothing. */
    fun restore() {
        if (_restoring.value || _restored.value) return
        val view = uiState.value.value ?: return
        _restoreFailure.value = null
        _restoring.value = true
        attempt(onFailure = { _restoreFailure.value = it }) {
            NativeRevisions(api).activate(rev, view.headRev)
            _restored.value = true
        }.invokeOnCompletion { _restoring.value = false }
    }

    fun restoreSeen() {
        _restoreFailure.value = null
    }

    companion object {
        fun factory(api: NativeApi, rev: Long): ViewModelProvider.Factory = viewModelFactory { initializer { ConfigRevisionViewModel(api, rev) } }
    }
}
