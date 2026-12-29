package dev.doona.android.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.feature.passing
import dev.doona.android.feature.policies.HonkUpstream
import dev.doona.android.feature.policies.fallbackBuiltIn
import dev.doona.android.feature.policies.readDns
import dev.doona.android.feature.policies.upstreamReaddressed
import dev.doona.android.feature.policies.upstreamRenamed
import dev.doona.android.honk.HonkDnsRules
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeRouting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress

/** A failed read offers a retry. A successful read may still have no writable fallback. */
internal data class DnsUiState(
    val upstream: HonkUpstream?,
    val readFailure: ErrorCode? = null,
    val customOpen: Boolean = false,
    val customText: String = "",
    val customError: ErrorCode? = null,
    val presetFailure: Pair<RvDnsUpstream, ErrorCode>? = null,
    val pending: RvDnsUpstream? = null,
    val savingCustom: Boolean = false,
    /** The fallback goes to honk's built-in server, which no file declares: the page says why its picker is off. */
    val builtIn: Boolean = false,
) {
    val writable: HonkUpstream? get() = upstream?.takeIf { it.source.writable }

    /** A preset's write or 自訂's: one at a time. */
    val saving: Boolean get() = pending != null || savingCustom
}

/**
 * DNS: the server honk's DNS request fallback names, read from honk's config and DNS rules on [io]. A preset or the
 * address typed in 自訂 becomes that server's address in the file that declares it, and a preset also its name in that
 * file's DNS rules; honk checks the file before it takes it.
 */
internal class DnsViewModel(private val api: NativeApi, private val io: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    private val state = MutableStateFlow<DnsUiState?>(null)

    /** Null until honk has answered; honk that cannot answer leaves no server chosen. */
    val uiState: StateFlow<DnsUiState?> = state.asStateFlow()

    fun refresh() = viewModelScope.launch { reload() }

    fun select(preset: RvDnsUpstream) {
        val upstream = state.value?.takeUnless { it.saving }?.writable ?: return
        state.update { it?.copy(presetFailure = null, pending = preset) }
        viewModelScope.launch {
            try {
                save(upstream, preset.endpoint, preset.name.lowercase())
                reload(written = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reload()
                state.update { current -> if (current?.writable != null) current.copy(presetFailure = preset to e.errorCode()) else current }
            } finally {
                state.update { it?.copy(pending = null) }
            }
        }
    }

    /** Opens 自訂 on the server honk asks now, as typed: a plain one without the default port or IPv6's brackets. */
    fun openCustom() = state.update { current ->
        current?.takeUnless { it.saving }?.writable?.let { current.copy(customOpen = true, customText = typed(it.address), customError = null) } ?: current
    }

    fun editCustom(text: String) = state.update { it?.copy(customText = text, customError = null) }

    /** Ignored while 自訂 saves: the sheet stays until its own result. */
    fun dismissCustom() = state.update { it?.copy(customOpen = it.savingCustom) }

    fun saveCustom() {
        val current = state.value?.takeUnless { it.saving } ?: return
        val upstream = current.writable ?: return
        val typed = current.customText
        state.update { it?.copy(savingCustom = true, customError = null) }
        viewModelScope.launch {
            try {
                save(upstream, honkAddress(typed.trim()) ?: throw EngineException(ErrorCode.InvalidArgument))
                reload(written = true)
                state.update { it?.copy(customOpen = false, savingCustom = false, presetFailure = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // As [select]: a refused write has met a change, so the next save goes over the file just read.
                reload()
                state.update { it?.copy(customError = error.errorCode()) }
            } finally {
                state.update { it?.copy(savingCustom = false) }
            }
        }
    }

    /**
     * Writes [address] as the fallback's server; a preset's [name] renames it, kept when another file's rules name it,
     * something but the request and response rules can, or an unwritten request fallback does.
     */
    private suspend fun save(upstream: HonkUpstream, address: String, name: String? = null) {
        withContext(io) {
            val config = NativeConfig(api)
            val text = name?.takeUnless { NativeRouting(api).dnsRules().keeps(upstream.name) }?.let {
                val current = async { config.config() }
                val names = NativeRouting(api).dnsUpstreams().upstreams.mapTo(HashSet()) { server -> server.name }
                upstreamRenamed(current.await(), names, upstream, it, address)
            } ?: upstreamReaddressed(upstream, address)
            config.replace(upstream.source, text)
        }
    }

    /** Whether the server [name] stays so named: an unwritten request fallback goes to `default` by name. */
    private fun HonkDnsRules.keeps(name: String) = namesElsewhere || request.any { it.isFallback && it.source == null && it.upstream == name }

    /** A read that fails for a passing reason keeps the server shown, unless its file was just [written]. */
    private suspend fun reload(written: Boolean = false) {
        try {
            val (upstream, builtIn) = withContext(io) { readDns(api).let { it to (it == null && fallbackBuiltIn(api)) } }
            state.update { last ->
                if (last != null && upstream?.source?.writable == true) last.copy(upstream = upstream, readFailure = null, presetFailure = null, builtIn = false) else DnsUiState(upstream, builtIn = builtIn).keeping(last)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val code = e.errorCode()
            state.update { last -> last?.takeIf { code.passing && !written }?.copy(readFailure = code) ?: DnsUiState(null, readFailure = code).keeping(last) }
        }
    }

    /** This state with [last]'s open 自訂 sheet and its draft: only 取消 or a write's own result closes it. */
    private fun DnsUiState.keeping(last: DnsUiState?) =
        if (last?.customOpen == true) copy(customOpen = true, customText = last.customText, customError = last.customError, savingCustom = last.savingCustom) else this

    companion object {
        private const val DNS_PORT = 53

        private val DNS_SCHEMES = setOf("udp", "tcp", "tcp+udp", "udp+tcp", "tls", "https", "h3", "http3", "quic")
        private val BRACKETED = Regex("""\[([^\]]+)](?::([0-9]{1,5}))?""")
        private val HOST_PORT = Regex("""([^:\[\]\s/]+)(?::([0-9]{1,5}))?""")
        private const val OCTET = """(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])"""
        private val IPV4 = Regex("""$OCTET(?:\.$OCTET){3}""")
        private val HEX_GROUP = Regex("""[0-9A-Fa-f]{1,4}""")
        private val HOST_NAME = Regex("""(?:[A-Za-z0-9-]+\.)*[A-Za-z][A-Za-z0-9-]*\.?""")

        /**
         * [typed] as honk's DNS endpoint parser takes it, in the form a DNS server is written; 新增伺服器 and 自訂 both
         * check with it. A URL in one of honk's schemes (`parse_upstream_uri`) stays as it is, its scheme in lower case
         * (honk reads any other case as plain UDP), when its host is
         * an IPv4 address, an IPv6 one in brackets or a host name; one IP address with an optional port (`1.1.1.1`,
         * `1.1.1.1:5353`, `2606:4700:4700::1111`, `[2606:4700:4700::1111]:53`) becomes plain DNS, on port 53 unless
         * given. Null for anything else: an IPv6 zone id (`fe80::1%wlan0`), a link-local address or an unclosed bracket.
         */
        internal fun honkAddress(typed: String): String? {
            if ("://" in typed) {
                val rest = typed.substringAfter("://")
                val host = rest.substringBefore('/').substringBefore('?')
                val scheme = typed.substringBefore("://").lowercase()
                val known = scheme in DNS_SCHEMES && rest.none { it.isWhitespace() }
                return "$scheme://$rest".takeIf { known && hostPort(host, names = true) != null }
            }
            val (host, port) = hostPort(typed, names = false) ?: return null
            val number = port.ifEmpty { "$DNS_PORT" }
            return if (':' in host) "udp://[$host]:$number" else "udp://$host:$number"
        }

        /** [authority]'s host and port ("" for none): an IP address, IPv6 bare or in brackets, or with [names] a host name. */
        private fun hostPort(authority: String, names: Boolean): Pair<String, String>? {
            val match = BRACKETED.matchEntire(authority)?.takeIf { ':' in it.groupValues[1] } ?: HOST_PORT.matchEntire(authority)
            val host = match?.groupValues?.get(1) ?: authority
            val port = match?.groupValues?.get(2).orEmpty()
            if (port.isNotEmpty() && port.toInt() !in 1..65535) return null
            val literal = if (':' in host) ipv6(host) else IPV4.matches(host)
            if (!literal) return (host to port).takeIf { names && ':' !in host && HOST_NAME.matches(host) }
            // A literal: getByName parses it and asks no resolver.
            val ip = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
            return (host to port).takeIf { !ip.isLinkLocalAddress }
        }

        /** Whether [text] is an IPv6 address written out: eight groups, or fewer around one `::`, the last two maybe as IPv4. */
        private fun ipv6(text: String): Boolean {
            val halves = text.split("::")
            if (halves.size > 2) return false
            val groups = halves.filter { it.isNotEmpty() }.flatMap { it.split(':') }
            val v4 = groups.lastOrNull()?.let(IPV4::matches) == true
            val hex = if (v4) groups.dropLast(1) else groups
            val width = hex.size + if (v4) 2 else 0
            return hex.all(HEX_GROUP::matches) && if (halves.size == 2) width <= 7 else width == 8
        }

        /**
         * An address as the user types it: a plain DNS one without its scheme, default port or IPv6's brackets, where
         * [honkAddress] reads that back as the same server (a host name it does not).
         */
        internal fun typed(address: String): String {
            if (!address.startsWith("udp://")) return address
            val short = address.removePrefix("udp://").removeSuffix(":$DNS_PORT").removeSurrounding("[", "]")
            return short.takeIf { honkAddress(it)?.removeSuffix(":$DNS_PORT") == address.removeSuffix(":$DNS_PORT") } ?: address
        }

        fun factory(api: NativeApi): ViewModelProvider.Factory = viewModelFactory {
            initializer { DnsViewModel(api) }
        }
    }
}
