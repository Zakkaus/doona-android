package dev.doona.android.feature.policies

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.model.RvPolicyRule
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkRules
import dev.doona.android.honk.HonkSource
import dev.doona.android.honk.HonkSourceAt
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.unquoted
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
 * What 新增服務規則 shows: the group the new rules send to ([main]; [noTarget] once honk is read and there is none), the
 * rule each service has already ([rules], by code), the services ticked ([selected]), and why honk could not be read
 * ([failure]).
 */
@Immutable
internal data class ServiceRulesUiState(
    val main: RvPolicyGroup? = null,
    val noTarget: Boolean = false,
    val rules: Map<String, RvPolicyRule> = emptyMap(),
    val selected: Set<String> = emptySet(),
    val failure: ErrorCode? = null,
    val writeFailure: ErrorCode? = null,
    val done: Boolean = false,
    val writing: Boolean = false,
)

/**
 * 新增服務規則 on honk's native API: its groups, nodes, providers and rules, read once on [io]; the ticks are the page's.
 * 加入並套用 ([apply]) writes a rule `domain(geosite:<code>) -> <group>` for each ticked service, in the page's order,
 * on lines where [insertServiceRules] places them in the fallback's file (owner, q-service-rules 2026-11-26), and
 * Telegram's `dip(geoip:telegram)` after its own; [done] once honk took it.
 */
internal class ServiceRulesViewModel(
    private val api: NativeApi,
    private val places: NodePlaces = CoreNodePlaces,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val state = MutableStateFlow(ServiceRulesUiState())
    private var read: HonkPolicyRead? = null

    val uiState: StateFlow<ServiceRulesUiState> = state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            try {
                val read = withContext(io) { HonkPolicyRead.read(api) }.also { this@ServiceRulesViewModel.read = it }
                val groups = read.policyGroups(read.nodes(places))
                val services = buildMap<String, RvPolicyRule> {
                    read.policyRules(groups).forEachIndexed { index, row ->
                        ruledServices(read.rules.rules[index].expression).forEach { putIfAbsent(it, row) }
                    }
                }
                val target = read.serviceGroupId?.let(groups::get)
                state.update { it.copy(main = target, noTarget = target == null, rules = services.filterKeys { code -> RvServiceData.all.any { it.code == code } }, failure = null, writeFailure = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(failure = error.errorCode()) }
            }
        }
    }

    fun toggle(code: String) = state.update { it.copy(selected = if (code in it.selected) it.selected - code else it.selected + code) }

    fun apply() {
        val read = read ?: return
        val target = read.groups.firstOrNull { it.id == read.serviceGroupId }?.name ?: return
        val codes = RvServiceData.all.map { it.code }.filter { it in state.value.selected && it !in state.value.rules }
        if (codes.isEmpty()) return
        state.update { it.copy(writeFailure = null, writing = true) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    val config = NativeConfig(api).config()
                    if (config.generationId != read.rules.generationId) throw EngineException(ErrorCode.Busy)
                    val (source, text) = insertServiceRules(config, read.rules, codes, target)
                    NativeConfig(api).replace(source, text)
                }
                state.update { it.copy(done = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(writeFailure = error.errorCode()) }
            } finally {
                state.update { it.copy(writing = false) }
            }
        }
    }

    companion object {
        fun factory(api: NativeApi): ViewModelProvider.Factory = viewModelFactory {
            initializer { ServiceRulesViewModel(api) }
        }
    }
}

/** Telegram's app also connects to bare addresses, which no GeoSite rule matches; web and the templates write both rules. */
private fun serviceConditions(code: String): List<String> =
    listOfNotNull("domain(geosite:$code)", "dip(geoip:$code)".takeIf { code == "telegram" })

/** Where the new rules send: the main group, else, as the fallback names none, the group named `proxy`. */
private val HonkPolicyRead.serviceGroupId: String? get() = mainGroupId ?: groups.firstOrNull { it.name == "proxy" }?.id

/**
 * The file with the rules for [codes] sending to [outbound]. They go before the first running rule, in the fallback's
 * file and above the fallback, that names a regional category and so would take their flows; a single game's also
 * before a rule on 全部遊戲's category, above that rule's comment lines either way. With none, before the fallback.
 */
private fun insertServiceRules(config: HonkConfig, rules: HonkRules, codes: List<String>, outbound: String): Pair<HonkSource, String> {
    fun lines(of: List<String>) = of.flatMap(::serviceConditions).map { "$it -> $outbound" }
    val fallback = rules.fallbackPlace
    val region = rules.placeBefore(fallback, REGIONAL)
    val game = rules.placeBefore(fallback, REGIONAL + "geosite:$ALL_GAMES")
    val (high, low) = if (game === region) emptyList<String>() to codes else codes.partition { it in SINGLE_GAMES }
    // A rule's comments stop at a paused rule, which is one of its own; the fallback's stay above the new rules.
    val paused = pausedRules(config).filter { it.source.sourceId == fallback?.sourceId }.map { it.source.line }.toSet()
    fun comments(at: HonkSourceAt?) = paused.takeIf { at !== fallback }
    if (low.isEmpty()) return insertStatements(config, game, lines(high), "routing", above = comments(game))
    val (source, text) = insertStatements(config, region, lines(low), "routing", above = comments(region))
    // The games' place is above, so the first insert left its offsets as they were.
    return if (high.isEmpty()) source to text else statementAt(config, game).before(lines(high), text, comments(game))
}

/** The first running rule of [fallback]'s file above it that names one of [categories], else [fallback]. */
private fun HonkRules.placeBefore(fallback: HonkSourceAt?, categories: Set<String>): HonkSourceAt? {
    if (fallback == null) return null
    val broad = rules.firstOrNull { rule ->
        val above = rule.source?.let { it.span != null && it.sourceId == fallback.sourceId && it.line < fallback.line } == true
        above && !rule.isFallback && namedCategories(rule.expression).any(categories::contains)
    }
    return broad?.source ?: fallback
}

/**
 * The services [expression] is a rule for: the GeoSite codes of a `domain(...)` on its own, and Telegram by its GeoIP
 * too, as on web.
 */
private fun ruledServices(expression: String): List<String> {
    val condition = ruleCondition(expression)
    if (condition.startsWith("!") || topLevel(condition, "&&").size > 1) return emptyList()
    return namedCategories(condition).mapNotNull { name ->
        if (name == "geoip:telegram") "telegram" else name.removePrefix("geosite:").takeIf { it != name }
    }
}

/**
 * The categories a rule's `domain(...)` and `dip(...)` calls name, as `geosite:cn` and `geoip:cn`, read as web reads
 * them: quoted, negated or in a conjunction too.
 */
private fun namedCategories(expression: String): List<String> = topLevel(ruleCondition(expression), "&&").flatMap { call ->
    val key = when (call.substringBefore('(').trimStart('!').trim()) {
        "domain" -> "geosite"
        "dip" -> "geoip"
        else -> return@flatMap emptyList<String>()
    }
    val arguments = topLevel(call.substringAfter('(').substringBeforeLast(')'), ",").map { argument(it.unquoted()) }
    arguments.filter { it.key == key }.map { "$key:${it.value.trim().lowercase()}" }
}

private const val ALL_GAMES = "category-games"

private val SINGLE_GAMES = RvServiceData.all.filter { it.section == RvServiceSection.Games && it.code != ALL_GAMES }.map { it.code }.toSet()

/** Categories that catch a whole region, so a service's rule below one never matches (web's `regionalCategories`). */
private val REGIONAL = listOf("gfw", "greatfire", "cn", "geolocation-cn", "geolocation-!cn", "tld-cn", "tld-!cn").map { "geosite:$it" }.toSet() + "geoip:cn" + "geoip:!cn"
