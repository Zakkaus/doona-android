package dev.doona.android.designsystem

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.designsystem.rv.AppIcons
import dev.doona.android.designsystem.rv.RvAppDisc
import dev.doona.android.designsystem.rv.RvRowPart
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.testing.Seed
import dev.doona.android.testing.seedColorScheme
import dev.doona.android.testing.setDoonaContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * An app's disc reads its icon off the main thread: with none to read, the disc is the placeholder and keeps its name;
 * a kept icon is read again once its app is updated.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xxhdpi")
class RvAppDiscTest {
    @get:Rule
    val compose = createComposeRule()

    private fun themed(content: @Composable () -> Unit) = compose.setDoonaContent { RvTheme(seedColorScheme(Seed.Cyan.argb, false), false) { content() } }

    @Test
    fun anUninstalledAppKeepsItsPlaceholderAndItsName() {
        themed { RvAppDisc("not.installed.app", "Some app") }
        compose.waitForIdle()
        compose.onAllNodesWithTag(RvRowPart.APP_DISC, useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithContentDescription("Some app").assertExists()
    }

    @Test
    fun anUpdatedAppsIconIsReadAgain() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val packages = shadowOf(context.packageManager)
        val name = "example.updated.app"
        suspend fun iconAt(updated: Long, color: Int): Int {
            packages.installPackage(
                PackageInfo().apply {
                    packageName = name
                    lastUpdateTime = updated
                    applicationInfo = ApplicationInfo().apply { packageName = name }
                },
            )
            packages.setApplicationIcon(name, ColorDrawable(color))
            return AppIcons.load(context, name, 8)!!.asAndroidBitmap().getPixel(0, 0)
        }
        assertEquals(Color.RED, iconAt(1, Color.RED))
        assertEquals("not updated: the kept icon", Color.RED, iconAt(1, Color.BLUE))
        assertEquals("updated: the new icon", Color.BLUE, iconAt(2, Color.BLUE))
    }
}
