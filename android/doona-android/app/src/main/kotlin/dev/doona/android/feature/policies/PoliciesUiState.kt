package dev.doona.android.feature.policies

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.model.RvPolicyState

/**
 * The 策略 actions that reach the engine, and the first read of the profile; a failure names the one that failed, so the
 * banner can say which.
 */
internal enum class PolicyAction { Read, Mode, Ads, Quic, MainNode, TestAll, Update, RemoveGroup, MoveGroup }

/**
 * A failed [action] and its [code], shown in the banner until the next attempt of any action succeeds (plan 8). A change
 * the app refused before honk saw it says why in [reason] instead (a group's lines it cannot rewrite alone).
 */
@Immutable
internal data class PolicyFailure(val action: PolicyAction, val code: ErrorCode, @StringRes val reason: Int? = null, val refused: GroupUsers? = null)

/** What keeps honk from deleting the group [name]: [rules] rules, the fallback, and the others by the names the pages show. */
@Immutable
internal data class GroupUsers(
    val name: String,
    val rules: Int = 0,
    val fallback: Boolean = false,
    val groups: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val subscriptions: List<String> = emptyList(),
    val downloads: Boolean = false,
    val geodata: Boolean = false,
) {
    val rulesOnly get() = this == GroupUsers(name, rules) && rules > 0
}

/**
 * What 策略 shows. [loading] holds the skeleton until the engine is ready and the first profile is read, or that read
 * failed, which [failure] then says; [empty]
 * replaces the cards with the empty state. [state] is the page's own state: the mode and the two switches as the engine
 * has them, the order as the user left it; [profile] is everything the cards list. [running] holds the actions honk is
 * still carrying out, and [refreshing] the subscriptions honk reports refreshing.
 */
@Immutable
internal data class PoliciesUiState(
    val loading: Boolean = true,
    val empty: Boolean = false,
    val state: RvPolicyState = RvPolicyState(),
    val profile: RvPolicyProfile? = null,
    val failure: PolicyFailure? = null,
    val configRev: Long? = null,
    val running: Set<PolicyAction> = emptySet(),
    val refreshing: Set<String> = emptySet(),
)
