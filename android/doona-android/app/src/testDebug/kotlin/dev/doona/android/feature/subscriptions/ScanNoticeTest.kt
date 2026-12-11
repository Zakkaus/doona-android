package dev.doona.android.feature.subscriptions

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvBanner
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A scan notice whose only button closes it says 完成, as every such notice does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class ScanNoticeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theNoticeThatOnlyClosesSaysDone() {
        var dismissed = 0
        compose.rvContent(dark = false) { RvBanner(scanNotice(RvScanProblem.NotLink, {}, { dismissed++ })) }
        compose.onNodeWithText(rvText(R.string.rv_done)).performClick()
        assertEquals(1, dismissed)
    }
}
