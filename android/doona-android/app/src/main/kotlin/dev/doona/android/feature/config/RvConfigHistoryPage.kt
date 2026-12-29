package dev.doona.android.feature.config

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_ROW_TITLE_LINES
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvLongPressMenu
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.designsystem.rv.RvNavEnd
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSkeletonCards
import dev.doona.android.designsystem.rv.RvStatusChip
import dev.doona.android.designsystem.rv.RvWhole
import dev.doona.android.designsystem.rv.rvConfigLine

/**
 * 版本紀錄: the applied revisions newest first, each a plain navigation row
 * with when and how it was applied, the head marked 使用中; a row opens that revision's diff against the head, from
 * which a restore makes a new revision. A revision the user named shows its name, wrapping as long as it is, over its
 * time, origin and number (the number last: a line ending in a two-letter origin would hold 第 N 版 to it, and the
 * whole would not fit the column at a large font size); one without shows its number over its time. A tap opens the
 * revision's page ([RvConfigRevisionPage], where its 名稱 row renames it); a long press offers 重新命名 at the finger as
 * a shortcut, which opens [RvRevisionRenameSheet] on [rename] ([onRename] opens, types into and closes it; [onSaveName]
 * gets the name trimmed, or null to take it away). 匯出設定檔 follows in its own card
 * (`GET /x-honk/config/export`, behind the picker and a confirmation, since the files can carry credentials); [banner] says how the
 * last export ended, and while one runs ([exporting]) its row waits and says so. Before the first read ([revisions] null) the page is its title
 * over the read's failure in [banner]; the cards fade in under the same title once read.
 */
@Composable
internal fun RvConfigHistoryPage(
    revisions: List<RvRevision>?,
    headRev: Long?,
    nowEpochMs: Long,
    onBack: () -> Unit,
    onRevision: (Long) -> Unit = {},
    onExport: () -> Unit = {},
    rename: RvRevisionRename? = null,
    onRename: ((RvRevisionRename?) -> Unit)? = null,
    onSaveName: ((Long, String?) -> Unit)? = null,
    banner: RvNotice? = null,
    exporting: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_config_history)
    RvScrollPage(title, insets, onBack = onBack) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvGutter(banner = banner) {
            RvSkeletonCards(revisions == null && banner == null, {}) {
                if (revisions != null) {
                    if (revisions.isEmpty()) {
                        RvEmptyCaption(stringResource(R.string.rv_config_no_revisions), stringResource(R.string.rv_config_no_revisions_line))
                    } else {
                        RvCard {
                            revisions.forEach { revision ->
                                val renameRevision = onRename?.let { { it(RvRevisionRename(revision.rev, revision.name.orEmpty())) } }
                                RevisionRow(revision, revision.rev == headRev, nowEpochMs, onRevision, renameRevision)
                            }
                        }
                    }
                    RvCard { ExportRow(exporting, onExport) }
                }
            }
        }
    }
    RvRevisionRenameSheet(rename, onRename, onSaveName)
}

@Composable
private fun ExportRow(exporting: Boolean, onExport: () -> Unit) {
    val title = stringResource(R.string.rv_config_export)
    if (exporting) {
        RvSettingsRow(title, icon = R.drawable.rv_sym_ios_share, subtitle = stringResource(R.string.rv_config_exporting), enabled = false)
    } else {
        RvSettingsNavRow(title, R.drawable.rv_sym_ios_share, onExport)
    }
}

/** Where [revision] came from; a restore names the revision it restored when that is known, and is 復原 alone when not. */
@Composable
internal fun rvRevisionOrigin(revision: RvRevision): String {
    val restored = revision.restored ?: return stringResource(revision.origin.label)
    return stringResource(R.string.rv_config_origin_restore, restored.toString())
}

/** The menu a revision's row opens on a long press: 重新命名. */
@Composable
internal fun rvRevisionMenu(onRename: (() -> Unit)?): List<RvMenuItem> =
    listOf(RvMenuItem(stringResource(R.string.rv_sub_rename), R.drawable.rv_sym_edit, enabled = onRename != null, onClick = { onRename?.invoke() }))

@Composable
private fun RevisionRow(revision: RvRevision, head: Boolean, nowEpochMs: Long, onRevision: (Long) -> Unit, onRename: (() -> Unit)?) {
    val number = stringResource(R.string.rv_config_revision, revision.rev)
    val origin = rvRevisionOrigin(revision)
    val inUse: (@Composable () -> Unit)? = if (head) ({ RvStatusChip(R.drawable.rv_nodes_ic_check_circle, stringResource(R.string.rv_template_in_use), Rv.colors.positive) }) else null
    val time = rvConfigWhen(revision.appliedAtEpochMs, nowEpochMs)
    val name = revision.name
    RvLongPressMenu(rvRevisionMenu(onRename), { onRevision(revision.rev) }) { press ->
        RvSettingsRow(
            name ?: number,
            press,
            subtitle = rvConfigLine(listOfNotNull(time, origin, number.takeIf { name != null })),
            titleLines = if (name == null) RV_ROW_TITLE_LINES else Int.MAX_VALUE,
            titleKeepWords = false,
            titleWhole = RvWhole.RevisionName.takeIf { name != null },
        ) { RvNavEnd(inUse) }
    }
}
