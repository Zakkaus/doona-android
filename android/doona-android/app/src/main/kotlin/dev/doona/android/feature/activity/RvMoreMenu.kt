package dev.doona.android.feature.activity

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvAction
import dev.doona.android.designsystem.rv.RvMenuAnchor
import dev.doona.android.designsystem.rv.RvMenuItem

/**
 * 活動's 更多: a tap opens a menu at the action of the pages that have no tab, from [routes], and 新增訂閱 set apart
 * under them, as Revolut's More popup.
 */
@Composable
internal fun MoreAction(routes: RvActivityRoutes, label: String, style: TextStyle, modifier: Modifier) {
    val items = listOf(
        RvMenuItem(stringResource(R.string.rv_subscriptions), R.drawable.rv_sym_rss_feed, onClick = routes.subscriptions),
        RvMenuItem(stringResource(R.string.rv_stats_title), R.drawable.rv_ic_analytics, onClick = routes.stats),
        RvMenuItem(stringResource(R.string.rv_settings_per_app), R.drawable.rv_sym_apps, onClick = routes.perApp),
        RvMenuItem(stringResource(R.string.rv_trace_title), R.drawable.rv_sym_call_split, onClick = routes.trace),
        RvMenuItem(stringResource(R.string.rv_diag_title), R.drawable.rv_sym_info, onClick = routes.diagnostics),
        RvMenuItem(stringResource(R.string.rv_report_title), R.drawable.rv_sym_ios_share, onClick = routes.report),
        RvMenuItem(stringResource(R.string.rv_add_subscription), R.drawable.rv_sym_add, separated = true, onClick = routes.addSubscription),
    )
    RvMenuAnchor(items, modifier) { open, _ ->
        RvAction(R.drawable.rv_sym_more_horiz, label, open ?: {}, Modifier.fillMaxWidth(), labelStyle = style)
    }
}
