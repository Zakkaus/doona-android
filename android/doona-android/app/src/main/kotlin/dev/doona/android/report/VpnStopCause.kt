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
