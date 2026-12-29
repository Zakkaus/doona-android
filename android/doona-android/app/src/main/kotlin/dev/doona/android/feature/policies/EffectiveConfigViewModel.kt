package dev.doona.android.feature.policies

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.engine.Engine
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.attempt
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvPerApp
import dev.doona.android.feature.model.RvRouteMode
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.feature.model.rvTemplate
import dev.doona.android.feature.settings.rvPerApp
import dev.doona.android.feature.subscriptions.rvSubscription
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.HonkDnsUpstreams
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeRouting
import dev.doona.android.honk.NativeRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream

/**
 * The active mode, configuration cards and last read failure.
 */
@Immutable
internal data class EffectiveConfigUiState(
    val mode: RvRouteMode? = null,
    val config: RvEffectiveConfig? = null,
    val perApp: RvPerApp? = null,
    val failure: ErrorCode? = null,
)

/** How the last 複製 or 匯出 stands: the file [saved], or why it failed; neither before one ends. */
@Immutable
internal data class EffectiveExport(val saved: Boolean = false, val failure: ErrorCode? = null)

/**
 * 生效設定 on honk's native API: its groups, nodes, providers, rules, config files and DNS rules,
 * read on [io] at start and on 重試, with honk's mode (none while honk publishes none); how many apps 依 App lists comes
 * from the [engine]'s settings.
 * A read that fails shows its failure with 重試 over the configuration last read, if there is one.
 *
 * 複製 and 匯出 take honk's portable export of the accepted files: one inlined `.dae` without listener secrets, which
 * keeps node credentials and subscription URLs, so the text is never kept in the page's state or logged. 匯出 stages it
 * ([exported]) for the system's picker, as 版本紀錄's export does.
 */
internal class EffectiveConfigViewModel(
    private val engine: Engine,
    private val api: NativeApi,
    private val places: NodePlaces = CoreNodePlaces,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val read = MutableStateFlow<RvEffectiveConfig?>(null)
    private val failure = MutableStateFlow<ErrorCode?>(null)
    private val mode = MutableStateFlow<RvRouteMode?>(null)
    private var reading: Job? = null

    val uiState: StateFlow<EffectiveConfigUiState> = combine(read, failure, mode, engine.settings, engine.perAppLoaded) { config, failure, mode, settings, loaded ->
        val apps = if (loaded) rvPerApp(settings.perApp) else null
        EffectiveConfigUiState(
            mode = mode,
            config = config,
            perApp = apps,
            failure = failure,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EffectiveConfigUiState())

    init {
        load()
    }

    private val _exported = MutableStateFlow<String?>(null)
    val exported: StateFlow<String?> = _exported.asStateFlow()
    private val _exportState = MutableStateFlow(EffectiveExport())
    val exportState: StateFlow<EffectiveExport> = _exportState.asStateFlow()

    /** 複製: reads the export and hands it to [put] (the clipboard). */
    fun copy(put: (String) -> Unit) {
        fetch(put)
    }

    /** 匯出: reads the export and stages it for the picker. */
    fun export() {
        fetch { _exported.value = it }
    }

    private fun fetch(use: (String) -> Unit) {
        _exportState.value = EffectiveExport()
        viewModelScope.launch {
            attempt { withContext(io) { NativeConfig(api).export() } }.fold(use) { _exportState.value = EffectiveExport(failure = it.errorCode()) }
        }
    }

    /** The picker answered: writes the staged export to what [open] gives, or drops it when the user chose no file. */
    fun exportHandled(open: (() -> OutputStream?)?) {
        val text = _exported.value
        _exported.value = null
        if (open == null) return
        viewModelScope.launch {
            // The text is checked before the file is opened, so a lost one never leaves the chosen file emptied.
            val written = attempt {
                val body = checkNotNull(text)
                withContext(io) { checkNotNull(open()).bufferedWriter().use { it.write(body) } }
            }
            _exportState.value = if (written.isSuccess) EffectiveExport(saved = true) else EffectiveExport(failure = ErrorCode.WriteFailed)
        }
    }

    /** The export's banner was read. */
    fun exportSeen() {
        _exportState.value = EffectiveExport()
    }

    /** The banner's 重試: reads again. */
    fun retry() = load()

    private fun load() {
        reading?.cancel()
        reading = viewModelScope.launch {
            mode.value = withContext(io) { runCatching { NativeRuntime(api).mode().engineMode?.let(::rvRouteMode) }.getOrNull() }
            try {
                read.value = withContext(io) {
                    val config = NativeConfig(api).config()
                    rvEffectiveConfig(HonkPolicyRead.read(api), config, NativeRouting(api).dnsRules(), NativeRouting(api).dnsUpstreams(), places, now())
                }
                failure.value = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure.value = error.errorCode()
            }
        }
    }

    companion object {
        fun factory(engine: Engine, api: NativeApi): ViewModelProvider.Factory = viewModelFactory {
            initializer { EffectiveConfigViewModel(engine, api) }
        }
    }
}

/**
 * 生效設定's cards from honk: the groups (the main one is the group the rules' fallback names), every rule, the template
 * the routing is, the subscriptions, the DNS servers' addresses and what the request fallback's server goes through
 * ([dnsVia]).
 */
private fun rvEffectiveConfig(policies: HonkPolicyRead, config: HonkConfig, dns: HonkDnsRules, servers: HonkDnsUpstreams, places: NodePlaces, nowEpochMs: Long): RvEffectiveConfig {
    val upstreams = honkUpstreams(config, servers)
    val groups = policies.policyGroups(policies.nodes(places))
    val main = policies.mainGroupId?.let(groups::get)
    return RvEffectiveConfig(
        main = main,
        groups = groups.values.filter { it.id != main?.id },
        rules = policies.policyRules(groups, withPaused(policies.rules.rules, pausedRules(config))),
        source = honkRuleSource(HonkRouting.of(config)),
        subscriptions = policies.subscriptions.map { rvSubscription(it) },
        dns = upstreams.map { dnsShown(it.address) },
        dnsVia = dnsVia(upstreams, servers, dns, policies.groups.firstOrNull { it.id == main?.id }?.name),
        nowEpochMs = nowEpochMs,
    )
}

/**
 * What the request fallback's server goes through: the group its declaration names ([mainName]'s is 主節點) or 直連, else
 * 依路由規則, as for honk's built-in `default`, which no file of [servers] declares. A fallback to a named resolver shows
 * the resolver, and any other, a server whose declaration [upstreams] could not read included, no route: neither says whether its queries
 * go direct.
 */
private fun dnsVia(upstreams: List<HonkUpstream>, servers: HonkDnsUpstreams, dns: HonkDnsRules, mainName: String?): RvLabel {
    val name = fallbackName(dns)
    val upstream = fallbackUpstream(upstreams, dns)
    val builtIn = name == DEFAULT_UPSTREAM && servers.upstreams.none { it.name == name && it.source != null }
    if (upstream == null && !builtIn) {
        return RvLabel.Text(dns.resolvers.firstOrNull { it.resolver == name }?.resolver ?: RV_NO_VALUE)
    }
    return when (val via = upstream?.via) {
        null -> RvLabel.Res(R.string.rv_sub_route_routing)
        RV_DIRECT -> RvLabel.Res(R.string.mode_direct)
        mainName -> RvLabel.Res(R.string.rv_main_node)
        else -> RvLabel.Text(via)
    }
}
