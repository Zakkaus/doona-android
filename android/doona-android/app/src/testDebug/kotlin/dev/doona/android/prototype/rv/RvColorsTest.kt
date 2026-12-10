package dev.doona.android.prototype.rv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import dev.doona.android.designsystem.rv.RV_ACCENTS
import dev.doona.android.designsystem.rv.RV_THEMES
import dev.doona.android.designsystem.rv.RvColors
import dev.doona.android.designsystem.rv.RvContrast
import dev.doona.android.designsystem.rv.rvContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contrast on the wallpaper scheme and each fixed palette, including pure black surfaces. */
class RvColorsTest {
    private val schemes = seedSchemes()
    private val themes = RV_THEMES.indices.flatMap { accent ->
        listOf(schemes.scheme(false, accent) to false, schemes.scheme(true, accent) to true, schemes.pureBlack().scheme(true, accent) to true)
            .map { (scheme, dark) -> RvColors(scheme, dark) }
    }

    @Test
    fun fixedAccentsUseTheirSeedForTintsSurfacesAndFixedRoles() {
        RV_ACCENTS.forEachIndexed { index, accent ->
            for (dark in listOf(false, true)) {
                val expected = seedColorScheme(accent.swatch(false).toArgb(), dark)
                val actual = schemes.scheme(dark, index + 1)
                assertEquals(expected.secondary, actual.secondary)
                assertEquals(expected.tertiary, actual.tertiary)
                assertEquals(expected.surfaceContainer, actual.surfaceContainer)
                assertEquals(expected.outline, actual.outline)
                assertEquals(expected.inversePrimary, actual.inversePrimary)
                assertEquals(expected.primaryFixed, actual.primaryFixed)
            }
        }
    }

    @Test
    fun blackChangesTheGroundButKeepsTheChosenPalette() {
        val system = schemes.pureBlack().colors(true)
        for (accent in RV_THEMES.indices) {
            val dark = schemes.scheme(true, accent)
            val black = schemes.pureBlack().scheme(true, accent)
            assertEquals(Color.Black, black.surfaceContainerLow)
            assertEquals(Color.Black, black.surfaceContainerLowest)
            assertEquals(dark.surfaceContainerHighest, black.surfaceContainerHighest)
            assertEquals(dark.tertiary, black.tertiary)
            val colors = RvColors(black, true)
            assertEquals(system.navGlass.over.compositeOver(system.page), colors.navGlass.over.compositeOver(colors.page))
        }
        assertSame(schemes.scheme(false), schemes.pureBlack().scheme(false))
    }

    @Test
    fun labelsAndTrafficLinesReadOnTheirFills() {
        for (c in themes) {
            for (fill in listOf(c.page, c.card, c.discOnCard, c.pill)) {
                assertAtLeast("${c.name} text", RvContrast.TEXT_MIN, c.text, fill)
                assertAtLeast("${c.name} secondary text", RvContrast.TEXT_MIN, c.textSecondary, fill)
            }
            assertAtLeast("${c.name} positive label", RvContrast.TEXT_MIN, c.onPositive, c.positive)
            for (series in listOf(c.down, c.up)) {
                for (fill in listOf(c.page, c.card, series.disc)) assertAtLeast("${c.name} traffic line", RvContrast.MARK, series.line, fill)
            }
        }
    }

    /** Item 1: each thumb 3:1 on its track, each track (or its outline) 3:1 on the card, on and off. */
    @Test
    fun theSwitchReadsInBothThemesAndStates() {
        for (c in themes) {
            val theme = c.name
            assertAtLeast("$theme on thumb on its track", RvContrast.MARK, c.switchOnThumb, c.switchOnTrack)
            assertAtLeast("$theme on track or its outline on the card", RvContrast.MARK, c.switchOnRim ?: c.switchOnTrack, c.card)
            assertAtLeast("$theme off thumb on its track", RvContrast.MARK, c.switchOffThumb, c.control)
            assertAtLeast("$theme off track on the card", RvContrast.MARK, c.control, c.card)
        }
    }

    /**
     * Item 8: in dark the capsule and the top bar's discs are a step above the black page, as Revolut's dark controls are
     * (#232325 on #000000, 1.33:1; on its card #161618, 1.14:1), over the page and over a card alike.
     */
    @Test
    fun darkGlassStandsOffThePageAndTheCard() {
        for (c in themes.filter { it.dark }) {
            for ((what, tint) in listOf("capsule" to c.navGlass.over, "top bar disc" to c.controlGlass.over)) {
                // Pure black has no separate page step: the page and the card are the same fill.
                if (c.page != c.card) assertAtLeast("$what over the page", GLASS_ON_PAGE, tint.compositeOver(c.page), c.page)
                assertAtLeast("$what over a card", GLASS_ON_CARD, tint.compositeOver(c.card), c.card)
            }
        }
    }

    /** Item 22: the capsule's labels keep 4.5:1 over the blur even where the page's text colour lies under them. */
    @Test
    fun navLabelsReadOverAnyRow() {
        for (c in themes) {
            for ((what, under) in listOf("text" to c.text, "page" to c.page, "card" to c.card)) {
                assertAtLeast("${c.name} label over the capsule on $what", RvContrast.TEXT_MIN, c.textSecondary, c.navGlass.over.compositeOver(under))
            }
        }
    }

    /** Item 7 and item 6: the pager's dots on the page, and every subscription's used arc on the card, at 3:1. */
    @Test
    fun pagerDotsAndUsedArcsRead() {
        for (c in themes) {
            assertAtLeast("${c.name} pager dot on the page", RvContrast.MARK, c.control, c.page)
            c.categories.forEachIndexed { i, used -> assertAtLeast("${c.name} used arc $i on the card", RvContrast.MARK, used, c.card) }
        }
    }

    /** G8: a pressed disc lightens in both themes, the hero's action disc and the top bar's glass alike. */
    @Test
    fun aPressedDiscLightens() {
        for (c in themes) {
            for ((what, disc) in listOf("action disc" to c.discOnHeader, "glass disc" to c.controlGlass.over.compositeOver(c.page))) {
                val lit = c.discLit.compositeOver(disc)
                assertTrue("${c.name} $what lightens: ${lit.luminance()} over ${disc.luminance()}", lit.luminance() > disc.luminance())
            }
        }
    }

    private val RvColors.name get() = "primary=$positive dark=$dark page=$page"

    private fun assertAtLeast(what: String, ratio: Float, a: Color, b: Color) {
        val measured = rvContrast(a, b)
        assertTrue("$what: %.2f:1, needs %.2f:1".format(measured, ratio), measured >= ratio)
    }

    private companion object {
        const val GLASS_ON_PAGE = 1.25f
        const val GLASS_ON_CARD = 1.1f
    }
}
