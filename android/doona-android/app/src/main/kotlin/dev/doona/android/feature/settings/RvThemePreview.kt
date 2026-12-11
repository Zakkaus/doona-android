package dev.doona.android.feature.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.LocalRvShared
import dev.doona.android.designsystem.rv.RV_PICTURE_TAG
import dev.doona.android.designsystem.rv.RvColors
import dev.doona.android.designsystem.rv.RvSchemes
import dev.doona.android.designsystem.rv.RvSettingsSize
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvFadeToward
import dev.doona.android.designsystem.rv.rvPictureFrame
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvThemeMode

/** Whether these choices are dark when the system is [systemDark]: the system's for 跟隨系統, else the chosen mode. */
internal fun RvAppearance.isDark(systemDark: Boolean): Boolean = when (mode) {
    RvThemeMode.System -> systemDark
    RvThemeMode.Light -> false
    RvThemeMode.Dark, RvThemeMode.Black -> true
}

/**
 * One theme as Revolut's Theme preview shows it: a whole page (活動's: its top bar, hero, dot map, round actions and
 * cards, S8-12, or another tab's) on a phone's screen, scaled down to [width] in a phone-shaped frame and wearing [appearance]. It is a picture of
 * [page]: the screen reader hears nothing from it (the card's name speaks for it) and a touch does not reach the page.
 */
@Composable
internal fun RvThemePreview(appearance: RvAppearance, schemes: RvSchemes, page: RvThemePreviewPage, width: Dp, modifier: Modifier = Modifier) {
    val isDark = appearance.isDark(isSystemInDarkTheme())
    val screen = RvSettingsSize.previewScreen
    val scale = width / screen.width
    val card = rvThemePreviewSize(width)
    // The previewed page's own background, which the card's foot fades into.
    val ground = RvColors(schemes.scheme(isDark, appearance.accent), isDark).page
    Box(modifier.size(card).rvPictureFrame().clearAndSetSemantics { testTag = RV_PICTURE_TAG }) {
        Box(
            Modifier
                .wrapContentSize(Alignment.TopCenter, unbounded = true)
                .requiredSize(screen)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
        ) {
            // A picture takes no part in the app's shared transitions: its pages' search capsules would share one key.
            CompositionLocalProvider(
                LocalFrameInsets provides WindowInsets(top = RvSettingsSize.previewStatus),
                LocalRvShared provides { null },
            ) {
                RvTheme(schemes, isDark, appearance.accent, page)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(RvSettingsSize.previewFade)
                .rvFadeToward(ground),
        )
        // Above the page, so no tap or drag reaches it.
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

/** The card of a [RvThemePreview] [width] wide: the previewed phone's screen, scaled. */
internal fun rvThemePreviewSize(width: Dp) = DpSize(width, RvSettingsSize.previewScreen.let { it.height * (width / it.width) })

/** A page the preview draws, scaled down, inside the RV theme the choices give: one of the app's four tabs. */
internal typealias RvThemePreviewPage = @Composable () -> Unit
