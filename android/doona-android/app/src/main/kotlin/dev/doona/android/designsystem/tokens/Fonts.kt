package dev.doona.android.designsystem.tokens

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.doona.android.R

/**
 * Inter 4.001 at the text optical size (opsz 14), Latin only (rv-fonts/make.py). It has no 700 or 800: a step that
 * asks for them gets the 600, the heaviest it has, and Compose fakes no bold over 600.
 */
val Inter = FontFamily(
    Font(R.font.inter_w400, FontWeight.Normal),
    Font(R.font.inter_w500, FontWeight.Medium),
    Font(R.font.inter_w600, FontWeight.SemiBold),
)

/** Inter 4.001 at the display optical size (opsz 32), for figures and titles of 20 sp and up. */
val InterDisplay = FontFamily(
    Font(R.font.inter_display_w600, FontWeight.SemiBold),
    Font(R.font.inter_display_w700, FontWeight.Bold),
)
