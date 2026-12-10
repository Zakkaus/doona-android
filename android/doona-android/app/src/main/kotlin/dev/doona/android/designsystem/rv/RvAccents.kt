package dev.doona.android.designsystem.rv

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import dev.doona.android.R
import dev.doona.android.designsystem.theme.DoonaTheme

internal class RvAccent(@StringRes val name: Int, private val seed: Color) {
    private val lightScheme by lazy { tonalSpot(seed.toArgb(), false) }
    private val darkScheme by lazy { tonalSpot(seed.toArgb(), true) }

    fun scheme(dark: Boolean): ColorScheme = if (dark) darkScheme else lightScheme

    fun swatch(dark: Boolean): Color = if (dark) lerp(seed, Color.White, RvAccentColors.DARK_LIFT) else seed
}

/** The fixed colours the theme page offers after the first theme, which follows the system's scheme (S8-10). */
internal val RV_ACCENTS = listOf(
    RvAccent(R.string.rv_settings_accent_teal, RvAccentColors.teal),
    RvAccent(R.string.rv_settings_accent_blue, RvAccentColors.blue),
    RvAccent(R.string.rv_settings_accent_purple, RvAccentColors.purple),
    RvAccent(R.string.rv_settings_accent_orange, RvAccentColors.orange),
    RvAccent(R.string.rv_settings_accent_pink, RvAccentColors.pink),
)

/**
 * 主題's themes in their discs' order, by name: the nth is accent n, 0 the system's own colour and then [RV_ACCENTS].
 * A new theme is one entry there.
 */
internal val RV_THEMES: List<Int> = listOf(R.string.rv_settings_accent_system) + RV_ACCENTS.map { it.name }

/** Read the wallpaper only for the system choice. Pure black changes the ground, not the chosen palette. */
internal inline fun rvColorScheme(accent: Int, dark: Boolean, black: Boolean, system: () -> ColorScheme): ColorScheme {
    val scheme = if (accent == 0) system() else RV_ACCENTS[accent - 1].scheme(dark)
    return if (dark && black) scheme.pureBlack() else scheme
}

/**
 * This dark scheme as 純黑 wears it: the page, the cards and the sheets pure black, a card told from the page by its rim
 * ([RvColors.cardRim]). The containers above them stay.
 */
internal fun ColorScheme.pureBlack(): ColorScheme =
    copy(
        background = RvHue.pureBlack,
        surface = RvHue.pureBlack,
        surfaceDim = RvHue.pureBlack,
        surfaceContainerLowest = RvHue.pureBlack,
        surfaceContainerLow = RvHue.pureBlack,
    )

/** A light and a dark scheme, the wallpaper's in the app and fixed seeds in tests, which pages pass on without opening. */
@Immutable
internal class RvSchemes(private val light: ColorScheme, private val dark: ColorScheme, private val black: Boolean = false) {
    fun scheme(dark: Boolean, accent: Int = 0): ColorScheme = rvColorScheme(accent, dark, black) { if (dark) this.dark else light }

    /** The RV roles of the light or [dark] scheme, without an accent: the theme page's mode pictures. */
    fun colors(dark: Boolean): RvColors = RvColors(scheme(dark), dark)

    /** These schemes with the dark one in 純黑 ([ColorScheme.pureBlack]). */
    fun pureBlack(): RvSchemes = RvSchemes(light, dark, black = true)

    /** The scheme's own primary, the first swatch. */
    fun primary(dark: Boolean): Color = scheme(dark).primary

    /** The colour of a mark on [primary]. */
    fun onPrimary(dark: Boolean): Color = scheme(dark).onPrimary
}

/** The wallpaper's two schemes ([rvSystemScheme]). */
@Composable
internal fun rvSystemSchemes(): RvSchemes = RvSchemes(rvSystemScheme(false), rvSystemScheme(true))

/** RV's tokens on [schemes]' light or [dark] scheme under swatch [accent]. */
@Composable
internal fun RvTheme(schemes: RvSchemes, dark: Boolean, accent: Int, content: @Composable () -> Unit) {
    RvTheme(schemes.scheme(dark, accent), dark, content)
}

/** RV's tokens on the scheme the old pages' [DoonaTheme] wears, for an RV page the app shows among the old ones. */
@Composable
internal fun RvOverDoona(content: @Composable () -> Unit) {
    RvTheme(MaterialTheme.colorScheme, DoonaTheme.colors.dark, content)
}
