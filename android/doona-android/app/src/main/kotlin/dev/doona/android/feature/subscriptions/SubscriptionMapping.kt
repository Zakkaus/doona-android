package dev.doona.android.feature.subscriptions

import dev.doona.android.R
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.SubscriptionFetchDetails
import dev.doona.android.engine.SubscriptionFetchStage
import dev.doona.android.feature.model.RvSubFormat
import dev.doona.android.feature.model.RvSubscription
import dev.doona.android.feature.model.protocolName
import dev.doona.android.honk.HonkConfig
import dev.doona.android.honk.Provider
import dev.doona.android.honk.epochMs
import dev.doona.android.honk.errorCode
import dev.doona.android.honk.fetchDetails

/**
 * Used is known only when honk received both upload and download in the `subscription-userinfo` header. The format is
 * that of the last body honk accepted, and [RvSubscription.userAgent] the one honk fetches with, its default included.
 * The link is reduced to its host: `url_redacted` masks only honk's listener secrets, and the rest of a link carries its token.
 * [RvSubscription.deleteHeld] is null only when [files], honk's configuration files as read with the provider, say the
 * main one declares it.
 */
internal fun rvSubscription(provider: Provider, files: HonkConfig? = null): RvSubscription = RvSubscription(
    id = provider.id,
    name = provider.name,
    nodes = provider.nodeCount,
    updatedAtEpochMs = provider.updatedAt?.let(::epochMs),
    usedBytes = provider.traffic?.run { if (uploadBytes != null && downloadBytes != null) uploadBytes.byteCount() + downloadBytes.byteCount() else null },
    totalBytes = provider.traffic?.totalBytes?.byteCount(),
    expiresAtEpochMs = provider.expiresAt?.let(::epochMs),
    host = provider.urlRedacted?.let(::subscriptionHost).orEmpty(),
    format = rvSubFormat(provider.format),
    userAgent = provider.userAgent,
    lastFetchError = provider.lastError?.errorCode(),
    lastFetchDetails = provider.lastError?.fetchDetails(),
    deleteHeld = when (provider.source?.let { files?.source(it.sourceId, it.sha256) }?.id) {
        null -> R.string.rv_sub_delete_unknown
        files?.main?.id -> null
        else -> R.string.rv_sub_delete_included
    },
)

/** Whether these files, as last read, are still the ones that declare [providers]. */
internal fun HonkConfig?.declares(providers: List<Provider>): Boolean =
    providers.all { p -> p.source?.let { this?.source(it.sourceId, it.sha256) != null } != false }

/** honk's `format`: null for a subscription never fetched, and for a format this build does not know. */
internal fun rvSubFormat(format: String?): RvSubFormat? = when (format) {
    "clash" -> RvSubFormat.Clash
    "sing_box" -> RvSubFormat.SingBox
    "sip008" -> RvSubFormat.Sip008
    "uri" -> RvSubFormat.Links
    "records" -> RvSubFormat.Records
    null -> null
    else -> null
}

/** honk sends byte counts as unsigned 64-bit decimals; two of them added need more than 64 bits. */
private fun String.byteCount() = toULong().toString().toBigInteger()

internal fun rvAddFailure(code: ErrorCode, fetch: SubscriptionFetchDetails? = null): RvAddFailure {
    val status = fetch?.httpStatus
    return when {
        code == ErrorCode.TooLarge -> RvAddFailure.TooLarge
        code == ErrorCode.ParseFailed || code == ErrorCode.NoNodes -> RvAddFailure.NotSubscription
        code == ErrorCode.DnsFailed -> RvAddFailure.Dns
        fetch?.stage == SubscriptionFetchStage.ContentEncodingRejected -> RvAddFailure.Compression
        fetch?.stage == SubscriptionFetchStage.DownloadTimeout -> RvAddFailure.Timeout
        fetch?.stage == SubscriptionFetchStage.TlsFailed -> RvAddFailure.Tls
        fetch?.stage == SubscriptionFetchStage.RedirectDowngrade -> RvAddFailure.Redirect
        status == 401 || status == 403 -> RvAddFailure.Refused(status)
        status != null || fetch?.stage == SubscriptionFetchStage.HttpStatusRejected -> RvAddFailure.HttpStatus(status)
        code == ErrorCode.FetchFailed -> RvAddFailure.Unreachable
        else -> RvAddFailure.NotSaved(code)
    }
}

/** How many of [protocols] speak each protocol, most first; equal counts keep the order they first appear in. */
internal fun rvProtocolCounts(protocols: List<String>): List<RvProtocolCount> =
    protocols.groupingBy(::protocolName).eachCount().entries.sortedByDescending { it.value }.map { RvProtocolCount(it.key, it.value) }

/**
 * The host of a subscription's link as written, without user info or port, cut from the authority as written and not
 * parsed: [urlProblem] accepts an internationalized name such as `bücher.example`, and honk's `url_redacted` can hold
 * a literal `<redacted>`, which `java.net.URI` refuses.
 */
internal fun subscriptionHost(url: String): String {
    val link = url.trim()
    val start = link.indexOf("://").takeIf { it >= 0 }?.plus(3) ?: return ""
    val authority = link.substring(start).substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringAfterLast('@')
    return if (host.startsWith('[')) host.substringBefore(']') + "]" else host.substringBefore(':')
}
