package dev.doona.android.feature.diagnostics

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCaption
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvChipPick
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvFilterChipRow
import dev.doona.android.designsystem.rv.RvGlass
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSearchField
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvText

/**
 * A diagnostic page: a pushed page with the back disc, the large title, an optional [caption] of what it holds and a
 * [control] (its filters), then [content]. A [field] puts a capsule (a search) in the bar, as 連線's.
 */
@Composable
internal fun RvDiagPage(
    title: String,
    onBack: () -> Unit,
    caption: String? = null,
    control: (@Composable () -> Unit)? = null,
    field: (@Composable (RvGlass, Modifier) -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    RvScrollPage(title, insets, onBack = onBack, field = field, bottomAction = bottomAction) { titleBlock ->
        RvPageHeader(title, titleBlock, insets, caption = caption?.let { { RvCaption(it) } }, control = control)
        content()
    }
}

/** A section's title on the page, on the gutter. */
@Composable
internal fun RvDiagSection(title: String, first: Boolean = false) = RvSectionTitle(title, Modifier.padding(horizontal = RvSpace.gutter), first = first)

/** A row that opens another page: its glyph, its label, an optional value under it, and the chevron; without [onClick] (doona has no such page yet) a disabled row. */
@Composable
internal fun RvDiagNavRow(@DrawableRes icon: Int, title: String, subtitle: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)?) {
    RvRow({ RvIconDisc(icon) }, title, subtitle, modifier, onClick = onClick, enabled = onClick != null, trailing = onClick?.let { { RvChevron() } })
}

/** A row's value on its title's line, in the row's value type; [trouble] in the error hue. */
@Composable
internal fun RvEndValue(text: String, trouble: Boolean = false) {
    RvText(text, Rv.type.rowValue, color = if (trouble) Rv.colors.error else Rv.colors.text, align = TextAlign.End)
}

/** A row's second value on its subtitle's line, in secondary text. */
@Composable
internal fun RvEndSub(text: String) {
    RvText(text, Rv.type.rowSub, color = Rv.colors.textSecondary, align = TextAlign.End)
}

/** A count with the thousands grouped, as both of the samples' languages write it. */
internal fun rvCount(n: Long): String = String.format(java.util.Locale.ROOT, "%,d", n)

/** A time in milliseconds, its thousands grouped; 「—」 without one. */
@Composable
internal fun rvMs(n: Int?): String = n?.let { stringResource(R.string.rv_diag_ms, rvCount(it.toLong())) } ?: RV_NO_VALUE

/** The bar's search capsule of a diagnostic page over [query]; none while the list holds nothing to search. */
internal fun rvDiagSearch(held: Boolean, query: String, onQuery: (String) -> Unit, hint: String): (@Composable (RvGlass, Modifier) -> Unit)? =
    if (held || query.isNotEmpty()) ({ glass, modifier -> RvSearchField(glass, query, onQuery, modifier, hint = hint) }) else null

/**
 * A filter chip of a diagnostic page: [all] (nothing picked), then each of [values] by its name. Null, no chip, unless
 * [shown]: by default when the list holds two values or more, or one is picked.
 */
@Composable
internal fun <T : Any> rvDiagPick(
    all: String,
    values: List<Pair<T, String>>,
    picked: T?,
    @DrawableRes glyph: Int,
    shown: Boolean = values.size > 1 || picked != null,
    onPick: (T?) -> Unit,
): RvChipPick? {
    if (!shown) return null
    val items = listOf(RvMenuItem(all, glyph) { onPick(null) }) + values.map { (value, name) -> RvMenuItem(name, glyph) { onPick(value) } }
    return RvChipPick(values.firstOrNull { it.first == picked }?.second ?: all, items)
}

/** A diagnostic page's filter chips; no control at all when neither filter has a choice. */
internal fun rvDiagChips(start: RvChipPick?, end: RvChipPick? = null): (@Composable () -> Unit)? =
    if (start == null && end == null) null else ({ RvFilterChipRow(start, end) })

/** What a list says when its filters leave nothing of what it holds. */
@Composable
internal fun RvNoMatches() = RvEmptyCaption(stringResource(R.string.rv_diag_no_matches), stringResource(R.string.rv_diag_no_matches_caption))
