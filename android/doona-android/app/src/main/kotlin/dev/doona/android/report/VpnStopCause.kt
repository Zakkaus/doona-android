package dev.doona.android.report

internal enum class VpnStopCause(val level: AppEventLevel = AppEventLevel.Warn) {
    InApp(AppEventLevel.Info),
    Notification(AppEventLevel.Info),
    QuickTile(AppEventLevel.Info),
    SystemRevoked,
    OtherVpn,
    VpnPolicyChanged,
    ServiceDestroyed,
    NetworkUpdateFailed,
    EngineFailure,
    ;

    val eventText = "session: stopping (cause=$name)"
}

internal const val TUNNEL_EXIT = "tunnel: ended at="

/** The core's words for a failed capture: a place it lists and the system's error, never a message. */
internal val TUNNEL_EXIT_EVENT = Regex("${TUNNEL_EXIT}[a-z_]{1,20}(?: (?:os=[A-Z0-9]{1,20}|kind=[A-Za-z]{1,30}))?")

private val stopCauses = VpnStopCause.entries.associate { it.eventText to it.name } + ExitCause.entries.associate { it.eventText to it.name }

internal fun vpnStopCause(text: String): String? = stopCauses[text]

internal fun lastVpnStopCause(events: List<AppEvent>): String? {
    var latest = Long.MIN_VALUE
    var cause: String? = null
    for (event in events) {
        if (event.atEpochMs < latest) continue
        val stop = vpnStopCause(event.text) ?: continue
        latest = event.atEpochMs
        cause = stop
    }
    return cause
}
