package dev.doona.android.designsystem.rv

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.doona.android.R

/**
 * A sheet that sets one typed value: [title], which also names the field, one field holding [text] with its
 * [placeholder] and the [hint] under it, or the [error] once a save failed, and 儲存 (once something is typed, and while
 * [saveEnabled]) and 取消. With a [heldReason] the sheet cannot be closed: 取消 and the scrim are off, and the
 * reason stands over the buttons. [saveReason] stands there too and says why 儲存 is off when the text is not the cause.
 * Done on the keyboard saves too; either save is felt as a confirmation. 設定's 自訂 rows (DNS, 更新間隔) open one.
 */
@Composable
internal fun RvInputSheet(
    open: Boolean,
    title: String,
    text: String,
    onText: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    placeholder: String,
    hint: String,
    error: String?,
    keyboardType: KeyboardType,
    saving: Boolean = false,
    saveEnabled: Boolean = true,
    heldReason: String? = null,
    saveReason: String? = null,
) {
    RvSheet(open, onDismiss, RvSheetHead(title), held = heldReason != null) { RvInputContent(title, text, onText, onSave, onDismiss, placeholder, hint, error, keyboardType, saving, saveEnabled, heldReason, saveReason) }
}

/** What [RvInputSheet] shows under its head; [title] names the field. */
@Composable
internal fun ColumnScope.RvInputContent(
    title: String,
    text: String,
    onText: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    placeholder: String,
    hint: String,
    error: String?,
    keyboardType: KeyboardType,
    saving: Boolean = false,
    saveEnabled: Boolean = true,
    heldReason: String? = null,
    saveReason: String? = null,
) {
    val hasText = text.isNotBlank() && saveEnabled
    // Done on the keyboard saves as 儲存 does, felt as its yes is (RvConfirmContent).
    val haptic = LocalHapticFeedback.current
    RvConfirmContent(
        body = null,
        confirm = stringResource(R.string.rv_save),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = onSave,
        onDismiss = onDismiss,
        confirmEnabled = hasText,
        confirmBusy = saving,
        dismissEnabled = heldReason == null,
        hint = heldReason ?: saveReason,
    ) {
        RvTextField(
            value = text,
            onValueChange = onText,
            label = null,
            name = title,
            placeholder = placeholder,
            supporting = hint,
            error = error,
            input = RvFieldInputOptions(
                enabled = !saving,
                keyboard = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                onAction = {
                    if (!saving && hasText) {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        onSave()
                    }
                },
            ),
        )
    }
}

/** A field whose Done on the keyboard runs [onDone] while there is one (what its sheet can save), felt as the sheet's confirm is. */
@Composable
internal fun rvDoneInput(onDone: (() -> Unit)?, keyboardType: KeyboardType = KeyboardType.Unspecified): RvFieldInputOptions {
    val haptic = LocalHapticFeedback.current
    return RvFieldInputOptions(
        keyboard = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        onAction = {
            onDone?.let {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                it()
            }
        },
    )
}
