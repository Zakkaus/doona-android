package dev.doona.android.feature.background

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvConfirmSheet
import kotlinx.coroutines.flow.Flow

/**
 * The one-time offer of 背景執行 once a connection has first come up. [due] is true from then until the offer is
 * answered, in this run and every later one; [open] opens the page and [dismiss] records the answer, so either one ends
 * the offer for good.
 */
class BackgroundOffer(val due: Flow<Boolean>, val open: () -> Unit, val dismiss: () -> Unit)

/** Whether [offer] is due, as the host that picks the sheet to show reads it. */
@Composable
fun backgroundDue(offer: BackgroundOffer?): Boolean = offer?.due?.collectAsStateWithLifecycle(false)?.value == true

/**
 * The offer in the confirm sheet while it is [visible] (the host shows one sheet at a time): 開啟設定 opens the page,
 * 知道了 and a tap outside close it, and both are remembered: the host shows it only while it is [BackgroundOffer.due], which the answer ends. [onGone] once the sheet has closed all the way.
 */
@Composable
fun BackgroundPrompt(offer: BackgroundOffer, visible: Boolean = true, onGone: (() -> Unit)? = null) {
    RvConfirmSheet(
        visible,
        stringResource(R.string.rv_bg_prompt_title),
        stringResource(R.string.rv_bg_prompt_body),
        stringResource(R.string.rv_bg_prompt_open),
        stringResource(R.string.rv_bg_prompt_dismiss),
        onConfirm = {
            offer.open()
            offer.dismiss()
        },
        onDismiss = offer.dismiss,
        onGone = onGone,
    )
}
