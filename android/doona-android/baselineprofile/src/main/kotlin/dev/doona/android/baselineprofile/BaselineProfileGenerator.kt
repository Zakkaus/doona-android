package dev.doona.android.baselineprofile

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val app = requireNotNull(InstrumentationRegistry.getArguments().getString("targetAppId")?.ifEmpty { null }) {
        "targetAppId not passed as an instrumentation argument"
    }

    @Test
    fun startup() = rule.collect(packageName = app, includeInStartupProfile = true, maxIterations = 8) {
        startActivityAndWait(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(app, "dev.doona.android.app.LauncherDoona"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }
}
