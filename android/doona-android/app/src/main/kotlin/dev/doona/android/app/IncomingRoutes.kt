package dev.doona.android.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
import dev.doona.android.feature.subscriptions.IncomingImport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * What 新增節點 ([nodeText]) and 新增訂閱 ([subscription]) open filled with: share links or a link from another app or a
 * QR code. Each page takes its own once and sets it back. Kept in memory only: a link can carry a subscription's token.
 */
@Stable
internal class AddPrefill {
    var nodeText by mutableStateOf("")
    var subscription by mutableStateOf<IncomingImport?>(null)
}

/** Takes each import [incoming] holds, once (it is set back to null), and hands it to [open]. */
@Composable
internal fun TakeIncoming(incoming: MutableStateFlow<IncomingImport?>, open: (IncomingImport) -> Unit) {
    val take by rememberUpdatedState(open)
    LaunchedEffect(incoming) {
        incoming.filterNotNull().collect {
            incoming.value = null
            take(it)
        }
    }
}

/**
 * Opens the page [import] fills, through [prefill]: share links open 新增節點 on 訂閱 ([openNodeSheet]), leaving 新增訂閱
 * when they were scanned there; anything else opens 新增訂閱, which shows a text it cannot take as an invalid link.
 */
internal fun MutableList<NavKey>.openIncoming(import: IncomingImport, prefill: AddPrefill, openNodeSheet: () -> Unit) {
    if (import is IncomingImport.Nodes) {
        pop(SubAddKey)
        prefill.nodeText = import.text
        openNodeSheet()
        push(SubscriptionsKey)
    } else {
        prefill.subscription = import
        push(SubAddKey)
    }
}
