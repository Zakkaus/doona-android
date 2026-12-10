package dev.doona.android.designsystem

import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvType
import dev.doona.android.designsystem.rv.scripted
import org.junit.Assert.assertEquals
import org.junit.Test

class CjkFamilyTest {
    @Test
    fun regionalSpansAndSystemFallbackUseTheSameLocale() {
        val simplified = listOf("zh-Hans", "zh-CN", "zh-SG", "zh-Hans-HK")
        val traditional = listOf("zh-Hant", "zh-TW", "zh-HK", "zh-MO", "zh-Hant-CN", "en-US", "ja-JP")
        for (tag in simplified + traditional) {
            val locales = LocaleList(Locale(tag))
            val style = RvType(locales).rowSub
            assertEquals(tag, locales, style.localeList)
            val span = style.scripted("A骨").spanStyles.single()
            assertEquals(tag, 1, span.start)
            val family = span.item.fontFamily as FontListFontFamily
            val expected = if (tag in simplified) R.font.noto_sans_sc_w400 else R.font.noto_sans_tc_w400
            assertEquals(tag, expected, (family.first() as ResourceFont).resId)
        }
    }
}
