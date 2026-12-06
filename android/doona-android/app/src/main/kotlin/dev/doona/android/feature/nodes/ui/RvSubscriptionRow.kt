package dev.doona.android.feature.nodes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.doona.android.R
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.feature.model.RvSubscription

/**
 * A subscription's row: a neutral disc, its name over its use against its quota and its end date as of [nowEpochMs], and
 * what is left; what the subscription does not report is left out.
 */
@Composable
internal fun RvSubscriptionRow(sub: RvSubscription, nowEpochMs: Long) {
    val format = rememberRvFormat()
    RvRow(
        { RvIconDisc(R.drawable.rv_sym_rss_feed) },
        sub.name,
        rvSubscriptionUsage(sub, nowEpochMs),
        titleKeepWords = false,
        trailing = if (sub.leftBytes == null) null else ({ RvText(format.bytes(sub.leftBytes).toString(), Rv.type.rowValue, align = TextAlign.End) }),
    )
}

/**
 * A subscription row's second line: its use against its quota, then its end date as of [nowEpochMs], each only when the
 * subscription reports it; null when it reports neither.
 */
@Composable
internal fun rvSubscriptionUsage(sub: RvSubscription, nowEpochMs: Long): String? {
    val format = rememberRvFormat()
    val total = format.bytes(sub.totalBytes)
    val used = if (sub.usedBytes == null && sub.totalBytes == null) null else stringResource(R.string.rv_subs_used, format.usedOf(sub.usedBytes, total), total.unbroken())
    val ends = sub.expiresAtEpochMs?.let { format.expiry(it, nowEpochMs) }
    return when {
        used != null && ends != null -> stringResource(R.string.rv_subscription_usage, used, ends)
        used != null -> used
        ends != null -> stringResource(R.string.rv_expires, ends)
        else -> null
    }
}

/** The 組態內 card's head row, laid out as a subscription's: the link disc, 組態內, and how many nodes were added by hand. */
@Composable
internal fun RvInlineRow(count: Int) {
    RvRow({ RvIconDisc(R.drawable.rv_sym_link) }, stringResource(R.string.rv_nodes_inline), pluralStringResource(R.plurals.rv_nodes_nodes, count, count))
}
