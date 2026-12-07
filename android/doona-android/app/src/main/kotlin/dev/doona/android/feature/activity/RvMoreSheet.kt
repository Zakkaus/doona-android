package dev.doona.android.feature.activity

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetBody
import dev.doona.android.designsystem.rv.RvSheetHead

/** 活動's 更多: a sheet of the pages that have no tab, from [routes]. A row closes it ([onDismiss]) and opens its page. */
@Composable
internal fun RvMoreSheet(visible: Boolean, routes: ActivityRoutes, onDismiss: () -> Unit) {
    RvSheet(visible, onDismiss, RvSheetHead(stringResource(R.string.rv_more))) { RvMoreContent(routes, onDismiss) }
}

/** What [RvMoreSheet] shows under its head. */
@Composable
internal fun ColumnScope.RvMoreContent(routes: ActivityRoutes, onDismiss: () -> Unit) {
    RvSheetBody(null, block = {
        RvCard {
            MoreRow(R.drawable.rv_sym_rss_feed, R.string.rv_subscriptions, onDismiss, routes.subscriptions)
            MoreRow(R.drawable.rv_ic_analytics, R.string.rv_stats_title, onDismiss, routes.stats)
            MoreRow(R.drawable.rv_sym_apps, R.string.rv_settings_per_app, onDismiss, routes.perApp)
            MoreRow(R.drawable.rv_sym_call_split, R.string.rv_trace_title, onDismiss, routes.trace)
            MoreRow(R.drawable.rv_sym_info, R.string.rv_diag_title, onDismiss, routes.diagnostics)
            MoreRow(R.drawable.rv_sym_ios_share, R.string.rv_report_title, onDismiss, routes.report)
        }
    })
}

@Composable
private fun MoreRow(@DrawableRes icon: Int, @StringRes label: Int, onDismiss: () -> Unit, open: () -> Unit) {
    val pick = {
        onDismiss()
        open()
    }
    RvRow({ RvIconDisc(icon) }, stringResource(label), null, onClick = pick) { RvChevron() }
}
