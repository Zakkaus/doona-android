package dev.doona.android.prototype.rv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvFieldText
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.rememberRvFieldText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [RvTextField] over a caller that hands its text back late, as a ViewModel's flow does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvFieldTextTest {
    @get:Rule
    val compose = createComposeRule()

    private var value by mutableStateOf("")
    private val field get() = compose.onNode(hasSetTextAction())

    @Test
    fun textHandedBackLateIsNotWrittenOverWhatWasTypedSince() {
        val sent = mutableListOf<String>()
        compose.rvContent(dark = false) { RvTextField(value, { sent += it }, label = null) }
        for (key in listOf("a", "b", "-", "c")) field.performTextInput(key)
        assertEquals(listOf("a", "ab", "ab-", "ab-c"), sent)
        for (late in listOf("a", "ab-")) {
            value = late
            assertEquals("ab-c", shown())
            assertEquals("the cursor stays at the end", TextRange(4), compose.runOnIdle { field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange] })
        }
        field.performTextInput("d")
        value = "ab-c"
        assertEquals("ab-cd", shown())
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun undoDoesNotShowATextThePageDoesNotHave() {
        lateinit var text: RvFieldText
        compose.rvContent(dark = false) {
            text = rememberRvFieldText(value, { value = it })
            BasicTextField(text.state, inputTransformation = text.input)
        }
        field.performTextInput("link")
        assertEquals("link", shown())
        compose.runOnIdle { text.state.undoState.undo() }
        assertEquals(value, shown())
    }

    @Test
    fun aTextTheCallerSetGoesIn() {
        compose.rvContent(dark = false) { RvTextField(value, { value = it }, label = null) }
        field.performTextInput("link")
        assertEquals("link", shown())
        value = ""
        assertEquals("reset", "", shown())
    }

    @Test
    fun whatTheFieldDoesNotAcceptNeverShows() {
        val sent = mutableListOf<String>()
        compose.rvContent(dark = false) { RvTextField(value, { sent += it }, label = null, input = RvFieldInputOptions(accept = { it.filter(Char::isDigit) })) }
        for ((key, want) in listOf("8" to "8", "a" to "8", "0x8y0" to "8080")) {
            field.performTextInput(key)
            assertEquals(want, shown())
        }
        assertEquals(listOf("8", "8080"), sent)
    }

    private fun shown(): String {
        compose.waitForIdle()
        return field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
    }
}
