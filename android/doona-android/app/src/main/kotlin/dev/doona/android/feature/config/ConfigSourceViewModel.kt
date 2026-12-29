package dev.doona.android.feature.config

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.unconfirmed
import dev.doona.android.honk.underWay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * The source editor and its diff: [draft] is the text honk last checked (with its diagnostic), [value] the
 * editor's buffer, [edited] while that differs from the file as read, [diff] the check's diff once it passed (the diff
 * page shows while it is set), [applied] once 套用 made a new head, [working] while 檢視變更 or 套用 runs, [failure] why
 * the last command failed, [commandFailed] when it was 檢視變更 or 套用 and not a read of the file. [saved] is the text
 * honk holds, null before the first read; [source] the file as read, null once a save made it old, until it is read
 * again; [reviewed] the file [diff] was built against, whose hash its 套用 sends; [lost] while the page says that the
 * edits held when Android ended the process are gone.
 */
@Immutable
internal data class ConfigSourceUiState(
    val draft: RvSourceDraft? = null,
    val value: TextFieldValue = TextFieldValue(),
    val diff: RvConfigDiff? = null,
    val applied: Boolean = false,
    val failure: ErrorCode? = null,
    val failureMessage: String? = null,
    val restart: String? = null,
    val paths: List<String> = emptyList(),
    val edited: Boolean = false,
    val working: Boolean = false,
    val commandFailed: Boolean = false,
    val saved: String? = null,
    val source: HonkSource? = null,
    val reviewed: HonkSource? = null,
    val lost: Boolean = false,
) {
    /**
     * The setting honk cannot change while it runs, as a refused 套用 said or else the check of the diff shown warned;
     * 套用 waits while it is set.
     */
    val restartNeeded: String?
        get() = restart.takeIf { failure != null } ?: diff?.takeUnless { it.stale }?.restart
}

/**
 * 原始碼 of the file at [path] and 檢視變更, over honk's native API: the file's accepted text in the editor; 檢視變更
 * has honk check the buffer laid over the file (`POST /config/validate`, the entry first): a group honk does not know
 * in this file, or else its first error, marks its span; a check that failed elsewhere is a failure; otherwise the
 * diff of the file and today's revision, which makes the diff stale when the file changed since it was read, and which
 * names a changed setting honk warns it cannot change while it runs. Only the latest check publishes, and its diff only
 * over the text it checked: an edit meanwhile, or while the diff shows, drops the diff, so 套用 never sends other text
 * than the editor holds. 套用 replaces the file (`PUT /config/sources/{id}` with the hash read) and waits for honk's
 * reload; when the write is refused as changed or its outcome unknown, the file is read again: holding the text, the save
 * landed; changed otherwise, the diff turns stale, and 重新載入 starts over from honk's text, unless an edit or a check
 * came after it. A write left unconfirmed is settled before another: while its operation may still run, 套用 only
 * reports it unconfirmed again.
 */
internal class ConfigSourceViewModel(
    private val api: NativeApi,
    private val path: String,
    private val reads: CoroutineDispatcher = Dispatchers.IO,
    /** The 1-based line the editor opens at; 0 or 1 opens at the top. */
    val line: Int = 0,
) : ViewModel() {
    private val state = MutableStateFlow(ConfigSourceUiState())
    val uiState: StateFlow<ConfigSourceUiState> = state.asStateFlow()

    /** The latest 檢視變更 or 重新載入; an earlier check that answers after it is dropped. */
    private val checks = AtomicInteger()

    /** A 套用 runs, whether its diff still shows or not; [ConfigSourceUiState.working] also ends with a check. */
    @Volatile
    private var saving = false

    /** The operation of a write honk did not confirm, which may not have ended. */
    @Volatile
    private var unended: String? = null

    /** The editor has shown on this ViewModel, so edits it held since are here or were dropped by the user. */
    var shown = false
        private set

    init {
        reload()
    }

    /**
     * The editor shows; [held] is whether it held edits when its page's state was saved. The first time on this
     * ViewModel that means the process ended with them, as the ViewModel outlives anything less.
     */
    fun onShown(held: Boolean) {
        if (held && !shown) state.update { it.copy(lost = true) }
        shown = true
    }

    /** The notice of the lost edits was read. */
    fun lostSeen() = state.update { it.copy(lost = false) }

    fun onValueChange(value: TextFieldValue) {
        state.update {
            val next = it.copy(value = value, edited = it.saved != null && it.saved != value.text, lost = it.lost && it.value.text == value.text)
            when {
                it.value.text == value.text -> next

                // The editor still takes keys while it leaves under the diff.
                it.diff != null -> next.withoutDiff()

                it.commandFailed -> next

                // An edit overtakes a 重新載入 that failed, as one still running: its 重試 would drop what was typed since.
                else -> next.copy(failure = null, failureMessage = null)
            }
        }
    }

    /** The file's text as honk accepted it, in the editor; opened at a [line], that line selected, as a search hit is. */
    fun reload() {
        val before = state.value.value.text
        val request = checks.incrementAndGet()
        val current = { ui: ConfigSourceUiState -> request == checks.get() && (ui.saved == null || ui.value.text == before) }
        launchRead(current) {
            val config = NativeConfig(api).config()
            val source = config.files.firstOrNull { it.path == path } ?: throw EngineException(ErrorCode.NotFound)
            val text = source.content
            val at = if (line > 1) rvLineSelection(text, line) else TextRange.Zero
            val read = ConfigSourceUiState(RvSourceDraft(path, text, config.revision), TextFieldValue(text, at), paths = config.files.map { it.path }, saved = text, source = source)
            state.update { if (current(it)) read.copy(lost = it.lost) else it }
        }
    }

    /** 檢視變更: honk's check of the buffer, then the diff; the file is read again first when a save made it old. */
    fun review() {
        val ui = state.value
        val saved = ui.saved ?: return
        val text = ui.value.text
        val request = checks.incrementAndGet()
        val latest = { _: ConfigSourceUiState -> request == checks.get() }
        launchWork(latest) {
            val native = NativeConfig(api)
            val config = native.config()
            val source = ui.source ?: config.files.firstOrNull { it.path == path } ?: throw EngineException(ErrorCode.NotFound)
            val baseRev = if (ui.source == null) config.revision else ui.draft?.baseRev
            if (ui.source == null) adopt(source, baseRev, saved)
            val entry = config.main
            val candidates = if (entry.path == path) listOf(path to text) else listOf(entry.path to entry.content, path to text)
            val candidate = "candidate-${candidates.lastIndex}"
            val check = native.validate(candidates)
            val located = check.diagnostics.filter { it.sourceId == candidate && it.span != null }
            val mark = located.firstOrNull { it.code == UNKNOWN_TARGET } ?: located.firstOrNull { it.level == "error" }
            if (mark != null) {
                val (start, end) = checkNotNull(mark.span).bytes(text)
                val name = rvSpanText(text, start, end).takeIf { mark.code == UNKNOWN_TARGET }
                val message = mark.message.takeIf { name == null && it.isNotBlank() }
                state.update {
                    if (latest(it)) {
                        it.copy(draft = RvSourceDraft(path, text, it.draft?.baseRev, RvConfigDiagnostic(start, end, name, message)), diff = null, failure = null, failureMessage = null)
                    } else {
                        it
                    }
                }
                return@launchWork
            }
            if (!check.valid) {
                val message = check.diagnostics.firstOrNull { it.level == "error" }?.message?.takeIf { it.isNotBlank() }
                throw EngineException(ErrorCode.InvalidArgument, nativeMessage = message)
            }
            val files = rvLineDiff(path, source.content, text)
            val head = native.config()
            val stale = head.files.firstOrNull { it.path == path }?.sha256 != source.sha256
            val restart = check.diagnostics.firstOrNull { it.code == "restart-required" }?.field
            val diff = RvConfigDiff(files, baseRev, if (stale) head.revision else baseRev, stale, restart)
            state.update {
                if (latest(it) && it.value.text == text) {
                    it.copy(draft = RvSourceDraft(path, text, it.draft?.baseRev), diff = diff, reviewed = source, failure = null, failureMessage = null)
                } else {
                    it
                }
            }
        }
    }

    /**
     * 套用 of the diff shown, with the hash it was built against; a file changed since turns it stale against today's
     * revision. One runs at a time, and none once it landed.
     */
    fun apply() {
        if (saving) return
        val ui = state.value
        if (ui.applied || ui.restartNeeded != null) return
        val preview = ui.diff ?: return
        val source = ui.reviewed ?: return
        val text = ui.draft?.text ?: return
        saving = true
        val save = launchWork({ it.diff === preview }) {
            if (!write(source, preview, text)) return@launchWork
            // honk holds the text now, whatever the read below says; its hash and revision are not known before a read.
            val landed = state.updateAndGet {
                val shown = it.diff === preview
                it.copy(
                    draft = it.draft?.copy(baseRev = null),
                    applied = shown,
                    failure = it.failure.takeUnless { shown },
                    failureMessage = it.failureMessage.takeUnless { shown },
                    edited = it.value.text != text,
                    saved = text,
                    source = null,
                )
            }
            if (landed.applied) return@launchWork
            // Back closed the diff before honk answered: the editor goes on over the file as it is now.
            val config = NativeConfig(api).config()
            config.files.firstOrNull { it.path == path }?.let { adopt(it, config.revision, text) }
        }
        save.invokeOnCompletion { saving = false }
    }

    /**
     * Writes [text] over [source]: true once honk's file holds it, false as [heldAnyway]. A write honk did not confirm is
     * settled first by reads alone, so that no other is made while it may still land.
     */
    private suspend fun write(source: HonkSource, preview: RvConfigDiff, text: String): Boolean {
        val native = NativeConfig(api)
        unended?.let { href ->
            val head = unconfirmed { if (api.underWay(href)) null else native.config() } ?: throw EngineException(ErrorCode.Unconfirmed)
            unended = null
            if (head.files.firstOrNull { it.path == path }?.content == text) return true
        }
        var accepted: String? = null
        return try {
            native.replace(source, text) { accepted = it }
            true
        } catch (error: EngineException) {
            if (error.code == ErrorCode.Unconfirmed) unended = accepted
            heldAnyway(error, source, preview, text)
        }
    }

    /**
     * After a write refused over a change, or whose outcome is unknown: true when honk's file holds [text], so the save
     * landed and its answer was lost, at this try or an earlier one. False once a file changed meanwhile has turned
     * [preview] stale; otherwise [error] is thrown on. A file that cannot be read throws [error] on after an unknown
     * outcome, and the read's own failure after a refusal.
     */
    private suspend fun heldAnyway(error: EngineException, source: HonkSource, preview: RvConfigDiff, text: String): Boolean {
        if (error.code != ErrorCode.Busy && error.code != ErrorCode.Unconfirmed) throw error
        val head = try {
            NativeConfig(api).config()
        } catch (unread: EngineException) {
            throw if (error.code == ErrorCode.Unconfirmed) error else unread
        }
        val current = head.files.firstOrNull { it.path == path }
        if (current?.content == text) return true
        if (error.code != ErrorCode.Busy || current?.sha256 == source.sha256) throw error
        state.update { if (it.diff === preview) it.copy(diff = preview.copy(headRev = head.revision, stale = true), failure = null, failureMessage = null) else it }
        return false
    }

    /** Puts the editor over [source], read after the save of [saved], unless another read or save came first. */
    private fun adopt(source: HonkSource, revision: Long?, saved: String) = state.update {
        if (it.source == null && it.saved == saved) {
            it.copy(draft = it.draft?.copy(baseRev = revision), edited = it.value.text != source.content, saved = source.content, source = source)
        } else {
            it
        }
    }

    /** Back from the diff to the editor, the text kept; a save that landed meanwhile no longer closes the editor. */
    fun closeDiff() {
        state.update { it.withoutDiff() }
    }

    private fun ConfigSourceUiState.withoutDiff() = copy(diff = null, applied = false, failure = null, failureMessage = null)

    /** [launchRead], the page's button busy meanwhile. */
    private fun launchWork(shown: (ConfigSourceUiState) -> Boolean, block: suspend () -> Unit): Job {
        state.update { it.copy(working = true) }
        return launchRead(shown, command = true) {
            try {
                block()
            } finally {
                state.update { it.copy(working = false) }
            }
        }
    }

    /** Runs [block]; its failure shows while [shown] still holds of the page. */
    private fun launchRead(shown: (ConfigSourceUiState) -> Boolean = { true }, command: Boolean = false, block: suspend () -> Unit): Job =
        viewModelScope.launch(reads) {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val engineError = error as? EngineException
                state.update { if (shown(it)) it.copy(failure = error.errorCode(), failureMessage = engineError?.nativeMessage, restart = engineError?.restartSetting, commandFailed = command) else it }
            }
        }

    companion object {
        fun factory(api: NativeApi, path: String, line: Int): ViewModelProvider.Factory = viewModelFactory { initializer { ConfigSourceViewModel(api, path, line = line) } }
    }
}

/** The 1-based [line] of [text] selected, its line feed left out; past the last line, the first. */
internal fun rvLineSelection(text: String, line: Int): TextRange {
    val start = generateSequence(0) { offset -> text.indexOf('\n', offset).takeIf { it >= 0 }?.plus(1) }.elementAtOrNull(line - 1) ?: 0
    val end = text.indexOfAny(charArrayOf('\r', '\n'), start).let { if (it < 0) text.length else it }
    return TextRange(start, end)
}

/**
 * Where 搜尋檔案 goes for [query] in [value]: a bare number is that line, selected as opening at a line selects it, and
 * nothing past the last line; other text is its next hit, ignoring case, after the selection (so searching again goes
 * on to the next), from the top again past the last; null when there is none.
 */
internal fun rvSourceFind(value: TextFieldValue, query: String): TextRange? {
    val text = value.text
    val number = query.trim()
    if (number.isNotEmpty() && number.all { it in '0'..'9' }) {
        val line = number.toIntOrNull() ?: return null
        return rvLineSelection(text, line).takeIf { line in 1..text.count { it == '\n' } + 1 }
    }
    if (query.isEmpty()) return null
    val at = text.indexOf(query, value.selection.max, ignoreCase = true).takeIf { it >= 0 } ?: text.indexOf(query, ignoreCase = true)
    return if (at < 0) null else TextRange(at, at + query.length)
}

/** honk's code for a rule or setting naming a group or outbound it does not know. */
private const val UNKNOWN_TARGET = "unknown-routing-target"
