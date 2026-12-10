package dev.doona.android.feature.background

/**
 * What 背景執行 hands to Android and reads from it. The app's is the activity's; a test gives fixed answers.
 * [oem] is the phone's maker, read once when the activity is made.
 */
internal interface BackgroundSystem {
    val oem: Oem

    /** Whether Android lets doona run unrestricted in the background (not battery-optimised). A system call: read it off the main thread. */
    fun batteryUnrestricted(): Boolean

    /** The system's request to leave battery optimisation, or its list of optimised apps where the request is refused. */
    fun requestBatteryExemption()

    /** The maker's autostart or battery screen, the first of [launchOrder] that opens. */
    fun openMakerSettings()

    /** The system's VPN settings, where always-on is turned on. */
    fun openVpnSettings()
}

/** What 背景執行 shows of the system, null until the first read has ended. */
internal data class BackgroundState(val batteryUnrestricted: Boolean? = null)

/** Where 背景執行's rows lead. */
internal class BackgroundRoutes(val battery: () -> Unit, val maker: () -> Unit, val alwaysOn: () -> Unit)
