package dev.doona.android.feature.onboarding

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvButtonPair
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvDots
import dev.doona.android.designsystem.rv.RvDuckMark
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvHeader
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.RvTextAction

/** [scroll] also drives the tab frame's navigation bar. */
@Composable
internal fun RvWelcome(onAdd: () -> Unit, onPasteLinks: () -> Unit, onDismiss: () -> Unit, scroll: ScrollState = rememberScrollState()) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val statusBar = with(LocalDensity.current) { insets.getTop(this).toDp() }
    RvScrollPage(
        stringResource(R.string.rv_welcome_title),
        insets,
        scroll = scroll,
        bottomAction = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(RvSpace.controlStack)) {
                RvButtonPair(
                    primary = stringResource(R.string.rv_add_subscription),
                    onPrimary = onAdd,
                    secondary = stringResource(R.string.rv_paste_share_links),
                    onSecondary = onPasteLinks,
                    over = Rv.colors.page,
                )
                RvTextAction(null, stringResource(R.string.rv_welcome_dismiss), onDismiss)
            }
        },
    ) { titleBlock ->
        RvHeader(null, statusBar + RvDots.focusTop, statusBar, Rv.colors.dotsIdle, null) {
            Spacer(Modifier.windowInsetsTopHeight(insets))
            Spacer(Modifier.height(RvSpace.headerTop))
            Column(titleBlock, horizontalAlignment = Alignment.CenterHorizontally) {
                RvDuckMark(RvSize.emptyGlyph)
                Spacer(Modifier.height(RvSpace.markToTitle))
                RvText(stringResource(R.string.rv_welcome_title), Rv.type.largeTitle, Modifier.semantics { heading() })
            }
            Spacer(Modifier.height(RvSpace.noteGap))
            RvCaption(stringResource(R.string.rv_welcome_line), lines = Int.MAX_VALUE)
            Spacer(Modifier.height(RvSpace.headerGap))
        }
        RvGutter {
            RvCard {
                RvRow({ RvIconDisc(R.drawable.rv_sym_memory) }, stringResource(R.string.rv_welcome_core), stringResource(R.string.rv_welcome_core_sub))
                RvRow({ RvIconDisc(R.drawable.rv_sym_call_split) }, stringResource(R.string.rv_welcome_split), stringResource(R.string.rv_welcome_split_sub))
                RvRow({ RvIconDisc(R.drawable.rv_sym_speed) }, stringResource(R.string.rv_welcome_speed), stringResource(R.string.rv_welcome_speed_sub))
            }
        }
    }
}
