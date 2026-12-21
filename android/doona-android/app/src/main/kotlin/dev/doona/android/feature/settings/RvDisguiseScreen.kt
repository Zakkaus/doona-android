package dev.doona.android.feature.settings

import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.doona.android.R
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvChrome
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvSettingsCard
import dev.doona.android.designsystem.rv.RvSettingsColumn
import dev.doona.android.designsystem.rv.RvSettingsPage
import dev.doona.android.designsystem.rv.RvSettingsSize
import dev.doona.android.designsystem.rv.RvSettingsSpace
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.rvPressSelect
import dev.doona.android.designsystem.rv.rvRowFit
import dev.doona.android.feature.model.RvDisguise
import kotlin.math.roundToInt

/**
 * 偽裝圖示, the page 外觀's row of that name opens: a card with every icon the home screen can show over its name, in rows of
 * [COLUMNS], the [selected] one ringed as 主題's colours are. Another one is asked about first; [onSelect] takes the answer.
 */
@Composable
internal fun RvDisguiseScreen(selected: RvDisguise, onSelect: (RvDisguise) -> Unit, onBack: () -> Unit) {
    var asked by rememberSaveable { mutableStateOf<RvDisguise?>(null) }
    RvSettingsPage(stringResource(R.string.rv_settings_disguise), onBack) {
        RvSettingsColumn {
            RvSettingsCard {
                BoxWithConstraints(Modifier.padding(RvSpace.rowPadding)) {
                    // One size for all the names, the largest at which each is whole in its column.
                    val style = rvRowFit(RvDisguise.entries.map { stringResource(it.label) }, Rv.type.pill, maxWidth / COLUMNS)
                    Column(Modifier.selectableGroup()) {
                        RvDisguise.entries.chunked(COLUMNS).forEachIndexed { row, choices ->
                            if (row > 0) Spacer(Modifier.height(RvSpace.controlToControl))
                            Row(Modifier.fillMaxWidth()) {
                                choices.forEach { IconChoice(it, it == selected, { if (it != selected) asked = it }, Modifier.weight(1f)) }
                            }
                            Spacer(Modifier.height(RvSettingsSpace.themeLabelGap))
                            // On one baseline, Latin and Chinese names alike. The icon already says its name to a screen reader.
                            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                                choices.forEach { RvText(stringResource(it.label), style, Modifier.weight(1f).alignByBaseline(), Rv.colors.textSecondary, TextAlign.Center) }
                            }
                        }
                    }
                }
            }
            RvFootnote(stringResource(R.string.rv_disguise_footnote), whole = true)
        }
    }
    RvConfirmSheet(
        visible = asked != null,
        title = stringResource(R.string.rv_disguise_confirm_title, stringResource((asked ?: selected).label)),
        body = stringResource(R.string.rv_disguise_confirm_body),
        confirm = stringResource(R.string.rv_disguise_confirm),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            asked?.let(onSelect)
            asked = null
        },
        onDismiss = { asked = null },
    )
}

/** An icon to pick, as [dev.doona.android.designsystem.rv.RvColorChoice] draws a colour, its ring as far out. */
@Composable
private fun IconChoice(disguise: RvDisguise, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val name = stringResource(disguise.label)
    val ring = RvSize.headerDisc + (RvSettingsSize.accentRing - RvSettingsSize.accentDisc)
    val worn = if (selected) Modifier.border(RvSettingsSize.accentRingStroke, Rv.colors.text, CircleShape) else Modifier
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(ring).rvPressSelect(CircleShape, selected, onClick, true).then(worn).semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) { DisguiseIcon(disguise) }
    }
}

/** [disguise]'s icon as a launcher with a round mask draws it: the middle 72 of the layers' 108 dp. */
@Composable
private fun DisguiseIcon(disguise: RvDisguise) {
    val resources = LocalResources.current
    val layers = remember(resources, disguise) { (resources.getDrawable(disguise.icon, null) as AdaptiveIconDrawable).let { listOf(it.background, it.foreground) } }
    Box(
        Modifier.size(RvSize.headerDisc).clip(CircleShape).drawBehind {
            val out = (size.width * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
            val side = size.width.roundToInt()
            drawIntoCanvas { canvas ->
                layers.forEach {
                    it.setBounds(-out, -out, side + out, side + out)
                    it.draw(canvas.nativeCanvas)
                }
            }
        }.border(RvChrome.ring, Rv.colors.flagRing, CircleShape),
    )
}

private const val COLUMNS = 4
