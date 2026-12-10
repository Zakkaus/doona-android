package dev.doona.android.vpn

import dev.doona.android.engine.FailureReason
import dev.doona.android.honk.nativeJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Why a start failed; [error] is the core's, when it refused. */
internal class StartFailure(val reason: FailureReason, val error: String? = null)

internal const val INTERNAL_FAILURE = "{\"kind\":\"internal\"}"

/** The core's start error as it returned it, already cut down to codes and coordinates; [INTERNAL_FAILURE] when it has no `kind`. */
internal fun coreStartError(error: String): String = error.takeIf { runCatching { startErrorCode(it) }.isSuccess } ?: INTERNAL_FAILURE

internal fun startErrorCode(error: String): String = nativeJson.parseToJsonElement(error).jsonObject.getValue("kind").jsonPrimitive.content

/** The epoch in the failure event [HonkCore.awaitFailure] returned. */
internal fun failureEpoch(event: String): Long = nativeJson.parseToJsonElement(event).jsonObject.getValue("epoch").jsonPrimitive.long

/** honk refused the configuration itself: only another revision helps, so the start is not retried and a restore is offered. */
internal fun isConfigError(error: String): Boolean = startErrorCode(error) in CONFIG_ERRORS

private val CONFIG_ERRORS = setOf("config_invalid", "unsupported_feature")

/** Failures the same start would meet again, so it is not retried. */
internal val NO_RECOVERY = setOf(FailureReason.IncompatibleCore, FailureReason.NoAllowedApps, FailureReason.VpnNotEstablished)
