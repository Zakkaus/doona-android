package dev.doona.android.feature.settings

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvInputSheet
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageEnd
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsColumn
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.designsystem.rv.RvSettingsRow
import dev.doona.android.designsystem.rv.RvSettingsSpace
import dev.doona.android.designsystem.rv.rvRowPress

/** 更新間隔's presets in hours, 0 being 關閉. */
internal val SUBSCRIPTION_INTERVAL_HOURS = listOf(1, 3, 6, 12, 24, 48, 0)

private const val SECONDS_PER_MINUTE = 60
internal const val SECONDS_PER_HOUR = 3600

/**
 * 更新間隔, opened from 設定's 訂閱 card (the default for new subscriptions) and from a subscription's 自動更新, laid out as
 * the DNS page is: one card of radio rows, each preset of [choices] in hours, 0 as 關閉, then 自訂, a sheet with a field for
 * 1 to 168 hours. [selected] is the interval in hours, checking no row when no preset names it. A preset or a saved
 * custom value goes to [onSelect]; with it null the rows are drawn disabled.
 */
@Composable
internal fun RvIntervalScreen(
    selected: Int?,
    choices: List<Int>,
    onSelect: ((Int) -> Unit)?,
    onBack: () -> Unit,
    banner: RvNotice? = null,
    footnote: String? = null,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_settings_update_interval)
    var typing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    RvScrollPage(title, insets, onBack = onBack, end = RvPageEnd.Inset(RvSettingsSpace.bottom)) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvBannerSlot(banner)
        RvSettingsColumn {
            RvIntervalChoices(selected, choices, onSelect) {
                typed = it
                typing = true
            }
            footnote?.let { RvFootnote(it) }
        }
    }
    RvIntervalCustomSheet(
        typing,
        typed,
        { typed = it },
        onSave = {
            typing = false
            onSelect?.invoke(it)
        },
        onDismiss = { typing = false },
    )
}

/**
 * The interval choices as one card of radio rows: each preset of [choices] in hours, 0 as 關閉, then 自訂, which gives
 * [onCustom] what its field starts with ([selected] when no preset names it). With [onSelect] null the rows are drawn
 * disabled.
 */
@Composable
internal fun RvIntervalChoices(selected: Int?, choices: List<Int>, onSelect: ((Int) -> Unit)?, onCustom: (String) -> Unit) {
    RvSettingsRadioCard {
        choices.forEach { hours ->
            RvRadioRow(null, rvIntervalLabel(hours * SECONDS_PER_HOUR), hours == selected, enabled = onSelect != null) { onSelect?.invoke(hours) }
        }
        // As DNS's 自訂: no radio, a chevron, since it opens a field rather than choosing.
        val custom = if (onSelect == null) {
            Modifier
        } else {
            Modifier.rvRowPress(Role.Button, onClick = { onCustom(selected?.takeIf { it !in choices }?.toString().orEmpty()) })
        }
        RvSettingsRow(stringResource(R.string.rv_settings_dns_custom), custom, enabled = onSelect != null) { RvChevron() }
    }
}

/** 自訂's sheet: a field for 1 to 168 hours; [onSave] gets only a value in that range. */
@Composable
internal fun RvIntervalCustomSheet(visible: Boolean, typed: String, onTyped: (String) -> Unit, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    val hours = customHours(typed)
    RvInputSheet(
        visible,
        stringResource(R.string.rv_settings_interval_custom_title),
        typed,
        onTyped,
        onSave = { hours?.let(onSave) },
        onDismiss = onDismiss,
        placeholder = CUSTOM_PLACEHOLDER,
        hint = stringResource(R.string.rv_settings_interval_custom_hint, 1, MAX_CUSTOM_HOURS),
        error = if (typed.isNotBlank() && hours == null) stringResource(R.string.rv_settings_interval_custom_invalid, 1, MAX_CUSTOM_HOURS) else null,
        keyboardType = KeyboardType.Number,
    )
}

private const val MAX_CUSTOM_HOURS = 168
private const val CUSTOM_PLACEHOLDER = "48"

/** What 自訂's field saves: a whole number of hours from 1 to a week, else null. */
internal fun customHours(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..MAX_CUSTOM_HOURS }

/** An interval in [seconds] as the preset that names it, in hours; null when it is no whole number of hours. */
internal fun intervalHours(seconds: Int): Int? = (seconds / SECONDS_PER_HOUR).takeIf { seconds % SECONDS_PER_HOUR == 0 }

/** An interval in the largest unit that holds it whole: its plural and count. Not for 0, which is 關閉. */
internal fun intervalAmount(seconds: Int): Pair<Int, Int> = when {
    seconds % SECONDS_PER_HOUR == 0 -> R.plurals.rv_interval_hours to seconds / SECONDS_PER_HOUR
    seconds % SECONDS_PER_MINUTE == 0 -> R.plurals.rv_interval_minutes to seconds / SECONDS_PER_MINUTE
    else -> R.plurals.rv_interval_seconds to seconds
}

/** An interval in [seconds] as its rows say it: 每 6 小時, or 關閉 for 0. */
@Composable
internal fun rvIntervalLabel(seconds: Int): String {
    if (seconds == 0) return stringResource(R.string.rv_sub_interval_off)
    val (plural, count) = intervalAmount(seconds)
    return pluralStringResource(plural, count, count)
}
