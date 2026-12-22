package dev.doona.android.vpn

import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.PerApp
import kotlinx.coroutines.CancellationException

/**
 * Resolved per-app routing policy passed to honk's hot `replaceAppRoutingPolicy` without rebuilding Android's TUN.
 * Self-exclusion stays permanently on `VpnService.Builder.addDisallowedApplication(packageName)`.
 */
internal data class ResolvedAppPolicy(val mode: Int, val uids: IntArray) {
    override fun equals(other: Any?) =
        other is ResolvedAppPolicy && mode == other.mode && uids.contentEquals(other.uids)

    override fun hashCode() = 31 * mode + uids.contentHashCode()

    companion object {
        const val MODE_NONE = 0
        const val MODE_BYPASS_LISTED = 1
        const val MODE_PROXY_ONLY_LISTED = 2

        /**
         * Resolves [perApp] against [uidOf] (never listing [selfPackage]). Under lockdown the protector refuses
         * AppDirect sockets instead of changing the policy. Returns null when [AppPolicy.OnlyListed] leaves zero
         * installed apps (fail-closed: `NoAllowedApps`).
         */
        fun resolve(perApp: PerApp, selfPackage: String, uidOf: (String) -> Int?): ResolvedAppPolicy? {
            if (perApp.policy == AppPolicy.All) {
                return ResolvedAppPolicy(MODE_NONE, IntArray(0))
            }
            val uids = (perApp.packages - selfPackage).mapNotNullTo(sortedSetOf(), uidOf)
            if (perApp.policy == AppPolicy.ExceptListed) {
                return ResolvedAppPolicy(MODE_BYPASS_LISTED, uids.toIntArray())
            }
            if (uids.isEmpty()) return null
            // Android performs both strict Private DNS steps on behalf of all apps.
            uids.add(1073) // AID_NETWORK_STACK: provider hostname lookup
            uids.add(1051) // AID_DNS: DNS over TLS
            return ResolvedAppPolicy(MODE_PROXY_ONLY_LISTED, uids.toIntArray())
        }
    }
}

/** Resolves and hot-swaps [perApp] with [install]; returns null on success or the failure reason. */
internal suspend fun pushAppRoutingPolicy(
    install: (ResolvedAppPolicy) -> Unit,
    opener: CoreOpener,
    host: TunHost,
    perApp: suspend () -> PerApp,
): FailureReason? {
    val policy = try {
        ResolvedAppPolicy.resolve(perApp(), host.selfPackage, host::packageUid)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return FailureReason.StartFailed
    } ?: return FailureReason.NoAllowedApps
    return try {
        install(policy)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (_: LinkageError) {
        opener.disable()
        FailureReason.IncompatibleCore
    } catch (e: Exception) {
        VpnLog.warn("replaceAppRoutingPolicy failed: ${e.javaClass.simpleName}")
        FailureReason.StartFailed
    }
}
