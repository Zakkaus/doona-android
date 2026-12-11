package dev.doona.android.prototype.rv

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvSourceField
import dev.doona.android.designsystem.rv.RvTextField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A long press in a field that marks its copies sensitive selects a word, and the copy is marked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RV_EN)
class RvSensitiveFieldTest {
    @get:Rule val compose = createComposeRule()

    private val clipboard = ApplicationProvider.getApplicationContext<android.content.Context>().getSystemService(ClipboardManager::class.java)

    @Test
    fun aLongPressInTheSourceFieldSelectsAWordToCopy() {
        compose.rvContent(dark = false) {
            var value by remember { mutableStateOf(TextFieldValue(WORD)) }
            RvSourceField(value, { value = it }, FIELD)
        }
        copiesTheWordMarked()
    }

    @Test
    fun aLongPressInASensitiveTextFieldSelectsAWordToCopy() {
        compose.rvContent(dark = false) {
            RvTextField(WORD, {}, label = null, name = FIELD, input = RvFieldInputOptions(sensitive = true))
        }
        copiesTheWordMarked()
    }

    private fun copiesTheWordMarked() {
        val field = compose.onNodeWithContentDescription(FIELD)
        field.performTouchInput { longClick(percentOffset(0.15f, 0.5f)) }
        compose.waitForIdle()
        field.performSemanticsAction(SemanticsActions.CopyText)
        compose.waitForIdle()
        val clip = checkNotNull(clipboard.primaryClip)
        assertEquals(WORD, clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    private companion object {
        const val FIELD = "config.dae"
        const val WORD = "routing"
    }
}
