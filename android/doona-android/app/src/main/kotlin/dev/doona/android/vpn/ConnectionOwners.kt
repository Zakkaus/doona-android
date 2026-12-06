package dev.doona.android.vpn

/**
 * Finds the app behind a new connection, as `ConnectivityManager.getConnectionOwnerUid` does. honk calls it on its own
 * thread once per connection, never per packet, with the protocol number (6 TCP, 17 UDP) and the app's numeric
 * `address:port` and the destination's; the answer is the owner's uid, or `Process.INVALID_UID` when it is unknown.
 */
fun interface ConnectionOwners {
    fun owner(protocol: Int, local: String, remote: String): Int
}
