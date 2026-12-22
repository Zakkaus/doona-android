package dev.doona.android.feature.diagnostics

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A diagnostic page's filter chip once no record has the picked value any more. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h891dp")
class DiagPickTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val all = ApplicationProvider.getApplicationContext<Context>().getString(R.string.rv_diag_all_targets)

    @Test
    fun theChipAndItsMenuKeepThePickedName() {
        var records by mutableStateOf(listOf(record("alpha"), record("beta")))
        compose.setContent { RvTheme(rvSystemScheme(false), false) { RvLogsScreen(records, {}, {}) } }
        compose.onNodeWithText(all).performClick()
        compose.onNodeWithText("alpha").performClick()
        compose.runOnIdle { records = listOf(record("beta")) }
        compose.onNodeWithText(all).assertDoesNotExist()
        compose.onNodeWithText("alpha").performClick()
        compose.onAllNodesWithText("alpha").assertCountEquals(2)
    }

    private fun record(target: String) = RvLogRecord(0, RvLevel.Info, target, "message")
}
