package dev.doona.android.feature.config

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvDiffFile
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSourceDiff
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.RvWhole
import dev.doona.android.designsystem.rv.rememberRvLast
import dev.doona.android.designsystem.rv.rvDoneInput
import dev.doona.android.honk.revisionNameAccepted

/**
 * One revision, opened from its 版本紀錄 row: its number as the
 * large title, then its 名稱 row (the name, or 未命名), which opens the rename sheet as 訂閱's name row does, so naming
 * needs no long press, over when it was applied and how. Under 檔案, what restoring it changes against the head, one
 * [RvSourceDiff] per file; 還原 applies it as a new revision. The head, or a
 * revision whose files match the head's, has nothing to restore: 檔案 says it matches the revision in use, and there is
 * no 還原. Before the first read ([revision]
 * null) the page is 版本紀錄's title over the read's failure in [banner]; the revision fades in once read.
 */
@Composable
internal fun RvConfigRevisionPage(
    revision: RvRevision?,
    files: List<RvDiffFile>?,
    nowEpochMs: Long,
    onBack: () -> Unit,
    onRestore: (() -> Unit)? = null,
    rename: RvRevisionRename? = null,
    onRename: ((RvRevisionRename?) -> Unit)? = null,
    onSaveName: ((Long, String?) -> Unit)? = null,
    banner: RvNotice? = null,
    restoring: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = revision?.let { stringResource(R.string.rv_config_revision, it.rev) } ?: stringResource(R.string.rv_config_history)
    val restore: (@Composable () -> Unit)? = if (onRestore == null || revision == null) null else ({ RvPrimaryButton(stringResource(R.string.rv_config_restore), onRestore, busy = restoring) })
    RvScrollPage(title, insets, onBack = onBack, bottomAction = restore) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        // Before the first read the title stands over the read's failure; the revision fades in under it once read.
        if (revision == null) RvBannerSlot(banner)
        RvSkeletonFade(revision == null && banner == null, {}) {
            Column(Modifier.fillMaxWidth()) { if (revision != null) RevisionBody(revision, files, nowEpochMs, onRename, banner) }
        }
    }
    RvRevisionRenameSheet(rename, onRename, onSaveName)
}

/** A read revision under its title: its name under [banner], then the files it changes against the head, or that it has none. */
@Composable
private fun RevisionBody(revision: RvRevision, files: List<RvDiffFile>?, nowEpochMs: Long, onRename: ((RvRevisionRename?) -> Unit)?, banner: RvNotice?) {
    RvGutter(banner = banner) {
        RvCard {
            RvRow(
                { RvIconDisc(R.drawable.rv_sym_edit) },
                stringResource(R.string.rv_sub_name),
                revision.name ?: stringResource(R.string.rv_config_unnamed),
                onClick = onRename?.let { { it(RvRevisionRename(revision.rev, revision.name.orEmpty())) } },
                subtitleKeepWords = false,
                // The user's own name is shown whole (owner, q-s1125c-vname).
                subtitleLines = Int.MAX_VALUE,
                subtitleWhole = RvWhole.RevisionName,
                trailing = if (onRename == null) null else ({ RvChevron() }),
            )
            RvStatRow(stringResource(R.string.rv_diag_time), rvConfigWhen(revision.appliedAtEpochMs, nowEpochMs))
            RvStatRow(stringResource(R.string.rv_effective_source), rvRevisionOrigin(revision))
        }
    }
    RvConfigSection(R.string.rv_config_files) {
        when {
            files == null -> RvCard { RvRow(null, RV_NO_VALUE, null) }
            files.isEmpty() -> RvEmptyCaption(stringResource(R.string.rv_config_no_changes), stringResource(R.string.rv_config_same_as_head))
            else -> files.forEach { RvSourceDiff(it, onOpen = null) }
        }
    }
    if (files?.isEmpty() != true) RvFootnote(stringResource(R.string.rv_template_new_flows))
}

/**
 * The rename sheet over 版本紀錄 and a revision's page: open while [rename] is set ([onRename] types into and closes
 * it); 儲存 gives [onSaveName] the name trimmed, or null for an empty field, which takes the name away. 儲存 waits for a
 * name honk takes ([revisionNameAccepted]).
 */
@Composable
internal fun RvRevisionRenameSheet(rename: RvRevisionRename?, onRename: ((RvRevisionRename?) -> Unit)?, onSaveName: ((Long, String?) -> Unit)?) {
    // The sheet keeps drawing the last name typed while it falls; visible reads [rename] itself.
    val form = rememberRvLast(rename)
    val typed = form?.name?.trim().orEmpty()
    val accepted = typed.isEmpty() || revisionNameAccepted(typed)
    val canSave = onSaveName != null && accepted
    val save: () -> Unit = {
        rename?.let { onSaveName?.invoke(it.rev, it.name.trim().ifEmpty { null }) }
        onRename?.invoke(null)
    }
    RvConfirmSheet(
        visible = rename != null,
        title = stringResource(R.string.rv_sub_rename),
        body = null,
        confirm = stringResource(R.string.rv_save),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = save,
        onDismiss = { onRename?.invoke(null) },
        confirmEnabled = canSave,
    ) { form?.let { RvRevisionNameField(it, accepted, save.takeIf { canSave }) { name -> onRename?.invoke(it.copy(name = name)) } } }
}

/**
 * The rename sheet's field: the sheet's title names it, so it has no label of its own; empty, it shows the revision's
 * number, which is what the list row says while the revision has no name (the placeholder is that value, not a hint).
 * A name honk would refuse shows the inline error; Done on the keyboard runs [onDone] while there is one.
 */
@Composable
internal fun RvRevisionNameField(rename: RvRevisionRename, accepted: Boolean = true, onDone: (() -> Unit)? = null, onName: (String) -> Unit) {
    RvTextField(
        value = rename.name,
        onValueChange = onName,
        label = null,
        name = stringResource(R.string.rv_sub_rename),
        placeholder = stringResource(R.string.rv_config_revision, rename.rev),
        error = if (accepted) null else stringResource(R.string.rv_config_revision_name_invalid),
        input = rvDoneInput(onDone),
    )
}
