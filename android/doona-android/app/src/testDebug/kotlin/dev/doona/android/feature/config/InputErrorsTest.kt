package dev.doona.android.feature.config

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import dev.doona.android.R
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvCount
import dev.doona.android.prototype.rv.rvText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 新增檔案 and the revision rename sheet say why a typed value is not taken, and their Done saves only when 儲存 can. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class InputErrorsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun addFileReasonsNameTheCause() {
        assertEquals(R.string.rv_config_file_path_relative, addFileReason("/etc/a.dae", includes = false))
        assertEquals(R.string.rv_config_file_path_relative, addFileReason("../a.dae", includes = false))
        assertEquals(R.string.rv_config_file_path_dae, addFileReason("rules/a.txt", includes = false))
        assertEquals(R.string.rv_config_file_path_literal, addFileReason("my rules.dae", includes = true))
        assertNull(addFileReason("my rules.dae", includes = false))
        assertNull(addFileReason("", includes = true))
    }

    @Test
    fun aPathThatIsNoDaeFileSaysSoInTheField() {
        compose.rvContent(dark = false) { RvConfigOverviewPage(null, onBack = {}, addFile = RvConfigAddFile("rules/a.txt", {}, {})) }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_config_file_path_dae)))
        compose.onNodeWithText(rvText(R.string.rv_list_create)).assertIsNotEnabled()
    }

    @Test
    fun doneOnAGoodPathCreatesTheFile() {
        val created = mutableListOf<String>()
        compose.rvContent(dark = false) { RvConfigOverviewPage(null, onBack = {}, addFile = RvConfigAddFile("rules/a.dae", {}, { created += it })) }
        compose.onNodeWithText(rvText(R.string.rv_list_create)).assertIsEnabled()
        compose.onNodeWithText("rules/a.dae").performImeAction()
        assertEquals(listOf("rules/a.dae"), created)
    }

    @Test
    fun aTooLongRevisionNameSaysSoInTheField() {
        compose.rvContent(dark = false) { RvRevisionRenameSheet(RvRevisionRename(1, "a".repeat(129)), {}, { _, _ -> }) }
        assertEquals(1, compose.rvCount(rvText(R.string.rv_config_revision_name_invalid)))
        compose.onNodeWithText(rvText(R.string.rv_save)).assertIsNotEnabled()
    }

    @Test
    fun doneOnAGoodRevisionNameSavesIt() {
        val saved = mutableListOf<Pair<Long, String?>>()
        compose.rvContent(dark = false) { RvRevisionRenameSheet(RvRevisionRename(7, "home"), {}, { rev, name -> saved += rev to name }) }
        compose.onNodeWithText("home").performImeAction()
        assertEquals(listOf(7L to "home"), saved)
    }
}
