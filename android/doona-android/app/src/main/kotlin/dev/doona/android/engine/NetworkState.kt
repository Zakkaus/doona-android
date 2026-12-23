package dev.doona.android.engine

/**
 * The default network with internet capability, whether or not Android's connectivity probe succeeded. [privateDns] is
 * whether the user named a Private DNS provider, which Android then uses alone; false under "automatic".
 */
data class NetworkState(val transport: NetworkTransport? = null, val metered: Boolean = false, val validated: Boolean = false, val privateDns: Boolean = false) {
    val online: Boolean get() = transport != null
}

enum class NetworkTransport { WiFi, Cellular, Other }
