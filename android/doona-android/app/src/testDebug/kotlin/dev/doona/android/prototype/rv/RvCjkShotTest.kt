package dev.doona.android.prototype.rv

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.RvTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h420dp-notnight-xhdpi")
class RvCjkShotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun regionalForms() = compose.rvShot("cjk-forms", dark = false) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(LocalFrameInsets.current ?: WindowInsets.systemBars).background(Rv.colors.card).padding(RvSpace.rowPadding)) {
            Sample("zh-TW")
            Sample("zh-CN")
        }
    }

    @Composable
    private fun Sample(tag: String) {
        val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(tag)) }
        CompositionLocalProvider(LocalConfiguration provides config) {
            RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) {
                for (weight in listOf(FontWeight.Normal, FontWeight.Bold)) {
                    RvText("$tag · ${weight.weight}", Rv.type.rowSub)
                    RvText("骨 誤 才 角 雪 直 次", Rv.type.largeTitle.copy(fontWeight = weight))
                }
            }
        }
    }
}
