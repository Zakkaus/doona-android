package dev.doona.android.feature.policies

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.designsystem.rv.RvDiffFile
import dev.doona.android.designsystem.rv.RvDiffKind
import dev.doona.android.designsystem.rv.RvDiffLine
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RV_BLOCK
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.model.RvMatchKind
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.passing
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkRule
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What a rule's page shows: the [draft] (null until read), the rule's place and, for a match the form cannot hold, its
 * line ([at]; none for a new rule), the groups it can send to; why a write or the read failed; [writing] while a write
 * runs and [done] once it landed.
 */
@Immutable
internal data class RuleEditUiState(
    val draft: RvRuleDraft? = null,
    val at: RvNativeRuleAt? = null,
    val targets: List<RvPolicyGroup> = emptyList(),
    val writeFailure: ErrorCode? = null,
    val readFailure: ErrorCode? = null,
    val done: Boolean = false,
    val writing: Boolean = false,
)

/**
 * The `ruleId` of the traffic fallback (其餘流量). honk's own ids hold within one generation only, so the fallback is
 * asked for by what it is; no honk id is this word alone.
 */
internal const val TRAFFIC_FALLBACK_ID = "fallback"

/**
 * A rule's page (全部規則 → a rule, or 新增規則 when [ruleId] is null) on honk's native API. It reads honk's groups, rules
 * and config on [io] at start and on 重試. 套用 writes the rule's line in the file honk names (a new rule goes on a line
 * before the fallback; a paused one stays as a comment), 刪除規則 deletes it, 上移 and 下移 swap it with its neighbour.
 * The fallback ([TRAFFIC_FALLBACK_ID]) has a target alone, which 套用 writes in its statement, or in a new one last in
 * `routing`. honk checks each file before it takes it; a line that no longer holds the rule is [ErrorCode.Busy].
 */
internal class RuleEditViewModel(
    private val api: NativeApi,
    private var ruleId: String?,
    private val places: NodePlaces = CoreNodePlaces,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val destination: String? = null,
) : ViewModel() {
    private val state = MutableStateFlow(RuleEditUiState())
    private var read: HonkPolicyRead? = null
    private var original: RvRuleDraft? = null
    private var failedWrite: (() -> Unit)? = null
    private val heldInsert = HonkRuleInsertion<RvRuleDraft>()
    private var movedTo: Int? = null

    /** Whether this is the fallback's page: a target alone, nothing to match, pause, move or delete. */
    val fallback: Boolean = ruleId == TRAFFIC_FALLBACK_ID

    /** The condition of a 套用 that failed: honk may have taken it, and the rule then reads so. */
    private var unconfirmed: String? = null

    val uiState: StateFlow<RuleEditUiState> = state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    fun retryWrite() {
        failedWrite?.invoke()
    }

    /** The form's change; refused while a write runs, which saves the draft shown. */
    fun change(draft: RvRuleDraft) {
        if (state.value.writing) return
        failedWrite = null
        state.update { it.copy(draft = draft, writeFailure = null) }
    }

    fun apply() {
        val draft = state.value.draft?.takeUnless { state.value.at?.sourceOnly == true } ?: return
        if (ruleId == null) return write(inserting = draft)
        if (fallback) return write(applying = draft) { config, read -> fallbackEdit(config, read, draft) }
        write(applying = draft) { config, read ->
            val rule = rule(read) ?: throw EngineException(ErrorCode.NotFound)
            val line = statementAt(config, rule.source)
            val code = line.code
            val match = ruleCondition(code)
            val condition = if (state.value.at?.statement != null) match else matchText(draft.kind, draft.value)
            val text = if (draft.targetId == original?.targetId) {
                val target = code.removePrefix(match)
                condition + if (draft.must == rule.must) target else target.withMust(rule.outbound, draft.must)
            } else {
                ruleText(draft, condition, read)
            }
            line.replaced(paused(draft, text))
        }
    }

    fun delete() {
        if (state.value.at?.sourceOnly == true) return
        if (ruleId == null) return state.update { it.copy(done = true) }
        write { config, read ->
            val rule = rule(read) ?: throw EngineException(ErrorCode.NotFound)
            statementAt(config, rule.source).removed()
        }
    }

    /** 上移 or 下移: the rule to 1-based place [index] among the rules, the page then on it there. */
    fun move(index: Int) {
        val read = read?.takeUnless { state.value.at?.sourceOnly == true } ?: return
        val other = read.rules.rules.filterNot { it.isFallback }.getOrNull(index - 1) ?: return
        write(moveTo = index) { config, current ->
            val rule = rule(current) ?: throw EngineException(ErrorCode.NotFound)
            val moved = statementAt(config, rule.source)
            val rows = withPaused(current.rules.rules, pausedRules(config))
            val rules = rows.mapNotNull { it.at?.takeIf { at -> at.sourceId == moved.source.id }?.line }.toSet()
            moved.movedPast(statementAt(config, other.source), rules)
        }
    }

    /** Writes [edit]'s file; once honk took it the page leaves, or reads the rule again at [moveTo]. */
    private fun write(moveTo: Int? = null, snapshot: HonkPolicyRead? = read, prepared: Pair<HonkSource, String>? = null, inserting: RvRuleDraft? = null, applying: RvRuleDraft? = null, edit: ((HonkConfig, HonkPolicyRead) -> Pair<HonkSource, String>)? = null) {
        snapshot ?: return
        if (state.value.writing) return
        failedWrite = null
        state.update { it.copy(writeFailure = null, writing = true) }
        viewModelScope.launch {
            var candidate = prepared
            try {
                val current = withContext(io) {
                    val native = NativeConfig(api)
                    val config = native.config()
                    if (inserting != null) {
                        return@withContext heldInsert.write(native, config, snapshot.rules.generationId, inserting) { draft ->
                            insertStatements(config, snapshot.rules.fallbackPlace, listOf(paused(draft, ruleText(draft, null, snapshot))), "routing")
                        }
                    }
                    if (prepared != null && config.sources.firstOrNull { it.id == prepared.first.id }?.content == prepared.second) return@withContext true
                    if (config.generationId != snapshot.rules.generationId) return@withContext false
                    val (source, text) = candidate ?: checkNotNull(edit)(config, snapshot).also { candidate = it }
                    native.replace(source, text)
                    true
                }
                if (!current) {
                    failedWrite = ::retry
                    state.update { it.copy(writeFailure = ErrorCode.Busy) }
                    return@launch
                }
                if (moveTo == null) {
                    state.update { it.copy(done = true) }
                } else {
                    movedTo = moveTo
                    load()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (applying != null) unconfirmed = matchText(applying.kind, applying.value)
                failedWrite = if (inserting != null || (applying != null && state.value.draft != applying)) {
                    ::apply
                } else {
                    { write(moveTo, snapshot, candidate, applying = applying, edit = edit) }
                }
                state.update { it.copy(writeFailure = error.errorCode()) }
            } finally {
                state.update { it.copy(writing = false) }
            }
        }
    }

    private suspend fun load() {
        try {
            val (read, config, groups) = withContext(io) {
                val current = HonkPolicyRead.read(api)
                val config = ruleId?.let { NativeConfig(api).config() }
                if (config != null && config.generationId != current.rules.generationId) throw EngineException(ErrorCode.Busy)
                Triple(current, config, current.policyGroups(current.nodes(places)))
            }
            failedWrite = null
            val main = read.mainGroupId?.let(groups::get)
            val targets = listOfNotNull(main) + groups.values.filter { it.id != main?.id }
            val rule = ruleId?.takeUnless { fallback }?.let { id ->
                val previous = this.read?.let(::rule)
                val rules = read.rules.rules.filterNot { it.isFallback }
                // A save that landed kept the number of rules; with another number the condition may be another rule's.
                val landed = unconfirmed?.takeIf { this.read?.rules?.rules?.size == read.rules.rules.size }
                val uniqueExpression = previous?.let { rule -> rules.count { it.expression == rule.expression } == 1 } == true
                rules.reloadedRule(movedTo, state.value.at) {
                    when {
                        previous == null -> it.id == id
                        ruleCondition(it.expression) == landed -> true
                        else -> it.expression == previous.expression && (uniqueExpression || (it.outbound == previous.outbound && it.must == previous.must))
                    }
                }
            }
            this.read = read
            if (!fallback) ruleId = rule?.id
            movedTo = null
            val edited = state.value.draft?.takeUnless { unconfirmed == null && it == original }
            unconfirmed = null
            original = openedDraft(rule, read, main?.id)
            state.update {
                it.copy(
                    draft = edited ?: original,
                    at = rule?.let { r -> ruleAt(r, read, config) },
                    targets = targets,
                    writeFailure = null,
                    readFailure = null,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val code = error.errorCode()
            if (code.passing && state.value.draft != null) return state.update { it.copy(writeFailure = null, readFailure = code) }
            read = null
            state.update { it.copy(draft = it.draft.takeIf { ruleId == null }, at = null, writeFailure = null, readFailure = code) }
        }
    }

    private fun rule(read: HonkPolicyRead): HonkRule? = read.rules.rules.firstOrNull { it.id == ruleId && !it.isFallback }

    /** The draft the page opens with: [rule]'s, the fallback's target, or a new rule's, which goes to [main]. */
    private fun openedDraft(rule: HonkRule?, read: HonkPolicyRead, main: String?): RvRuleDraft = when {
        rule != null -> ruleDraft(rule, read)

        fallback -> RvRuleDraft(RvMatchKind.Suffix, "", targetId(read.rules.fallback.outbound, read))

        else -> RvRuleDraft(
            when {
                destination == null -> RvMatchKind.Suffix
                '/' in destination -> RvMatchKind.Cidr
                else -> RvMatchKind.Full
            },
            destination.orEmpty(),
            main ?: RV_DIRECT,
        )
    }

    companion object {
        fun factory(api: NativeApi, ruleId: String?, destination: String?): ViewModelProvider.Factory = viewModelFactory {
            initializer { RuleEditViewModel(api, ruleId, destination = destination) }
        }
    }
}

internal fun <T> List<T>.reloadedRule(movedTo: Int?, at: RvNativeRuleAt?, matches: (T) -> Boolean): T {
    val index = movedTo ?: at?.index
    return index?.let { getOrNull(it - 1) }?.takeIf(matches) ?: singleOrNull(matches) ?: throw EngineException(ErrorCode.NotFound)
}

/** [rule] as the form edits it: its match (a match the form cannot hold keeps its text, for 刪除規則 to name), target, `must`. */
private fun ruleDraft(rule: HonkRule, read: HonkPolicyRead): RvRuleDraft {
    val condition = ruleCondition(rule.expression)
    val (kind, value) = formMatch(condition) ?: (RvMatchKind.Suffix to condition)
    return RvRuleDraft(kind, value, targetId(rule.outbound, read), enabled = true, must = rule.must)
}

/** The form's target for honk's [outbound]: a group's id, else the name as it is. */
private fun targetId(outbound: String, read: HonkPolicyRead): String = when (outbound) {
    RV_DIRECT, RV_BLOCK -> outbound
    else -> read.groups.firstOrNull { it.name == outbound }?.id ?: outbound
}

/** The name honk's config gives the form's target [id]. */
private fun outboundName(id: String, read: HonkPolicyRead): String = when (id) {
    RV_DIRECT, RV_BLOCK -> id
    else -> read.groups.firstOrNull { it.id == id }?.name ?: id
}

/** The traffic fallback sent to [draft]'s target: its statement rewritten where honk reads it, else a new one, last in `routing`. */
private fun fallbackEdit(config: HonkConfig, read: HonkPolicyRead, draft: RvRuleDraft): Pair<HonkSource, String> {
    val rule = read.rules.rules.lastOrNull { it.isFallback }
    val outbound = outboundName(draft.targetId, read)
    val at = rule?.source ?: read.rules.fallback.source
        ?: return insertStatements(config, read.rules.fallbackPlace, listOf("fallback: $outbound"), "routing")
    val line = statementAt(config, at)
    return line.replaced(retargeted(line.code, read.rules.fallback.outbound, rule?.must == true, outbound))
}

/**
 * The fallback's statement [code] sending to [outbound] instead of [written]: its key and what honk reads after the name
 * are kept (a `(must)` mark, direct's options while it stays direct).
 */
private fun retargeted(code: String, written: String, must: Boolean, outbound: String): String {
    // No other target takes direct's options, so only `must` goes with it.
    if (written == RV_DIRECT && outbound != RV_DIRECT) return "${code.substringBefore(':')}: $outbound${if (must) "(must)" else ""}"
    val name = code.indexOf(written, code.indexOf(':') + 1)
    if (name < 0) throw EngineException(ErrorCode.InvalidArgument)
    return code.replaceRange(name, name + written.length, outbound)
}

/**
 * [rule]'s place among the rules, and its line when the form cannot hold its match; a rule written over several lines
 * of [config] is all its lines, and the page changes nothing.
 */
private fun ruleAt(rule: HonkRule, read: HonkPolicyRead, config: HonkConfig?): RvNativeRuleAt {
    val rules = read.rules.rules.filterNot { it.isFallback }
    val lines = config?.let { statementLines(it, rule) }
    if (lines != null) {
        val indent = lines.minOf { (_, text) -> text.takeWhile(Char::isWhitespace).length }
        val hunk = lines.map { (line, text) -> RvDiffLine(RvDiffKind.Same, line, text.drop(indent)) }
        return RvNativeRuleAt(rules.indexOf(rule) + 1, rules.size, RvDiffFile(rule.source!!.file, listOf(hunk)), sourceOnly = true)
    }
    val statement = rule.source?.takeIf { formMatch(ruleCondition(rule.expression)) == null }?.let {
        // honk's expression is the condition alone; the line shows the statement as written.
        val text = config?.let { read -> runCatching { statementAt(read, it).code }.getOrNull() }
        RvDiffFile(it.file, listOf(listOf(RvDiffLine(RvDiffKind.Same, it.line, text ?: rule.expression))))
    }
    val index = rules.indexOf(rule)

    // One write changes one file, so a move past a statement of another file is off.
    fun elsewhere(other: HonkRule?) = other != null && other.source?.sourceId != rule.source?.sourceId
    return RvNativeRuleAt(index + 1, rules.size, statement, aboveElsewhere = elsewhere(rules.getOrNull(index - 1)), belowElsewhere = elsewhere(rules.getOrNull(index + 1)))
}

/** The rule's text: [condition] (a statement's own, or the form's match), the arrow, its target with `(must)` when set. */
internal fun ruleText(draft: RvRuleDraft, condition: String?, read: HonkPolicyRead): String =
    "${condition ?: matchText(draft.kind, draft.value)} -> ${outboundName(draft.targetId, read)}${if (draft.must) "(must)" else ""}"

private fun String.withMust(outbound: String, must: Boolean): String {
    if (outbound != RV_DIRECT) return if (must) "$this(must)" else removeSuffix("(must)").trimEnd()
    val open = indexOf('(')
    val args = if (open < 0) emptyList() else topLevel(substring(open + 1, lastIndexOf(')')), ",").filter { it.isNotEmpty() && it.trim('\'', '"') != "must" }
    val options = if (must) listOf("must") + args else args
    return substring(0, if (open < 0) length else open).trimEnd() + if (options.isEmpty()) "" else options.joinToString(", ", "(", ")")
}

/** A new rule turned off is written as a comment, as a paused one stays. */
internal fun paused(draft: RvRuleDraft, text: String) = if (draft.enabled) text else PAUSED + text
