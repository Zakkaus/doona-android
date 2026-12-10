package dev.doona.android.feature.settings

import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.doona.android.prototype.rv.rvContent
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 實驗室: 效能模式 is stored at once; the restart banner shows while it differs from what the app started with, and 重開 App restarts. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rTW")
class LabRouteTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theBannerShowsOnceTheSwitchTurnsAndGoesWhenItTurnsBack() {
        var restarts = 0
        val store = FakeSettingsStore()
        compose.rvContent(dark = false) { LabRoute(store, onBack = {}, onRestart = { restarts++ }) }
        compose.onNodeWithText(HINT).assertDoesNotExist()

        compose.onNode(isToggleable()).performClick()
        compose.onNode(isToggleable()).assertIsOn()
        assertTrue("stored at once", store.performanceMode.value)
        compose.onNodeWithText(HINT).assertExists()
        compose.onNodeWithText(RESTART).performClick()
        assertEquals(1, restarts)

        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText(HINT).assertDoesNotExist()
    }

    @Test
    fun theTitleAndTheBackButtonShowBeforeTheStoreAnswers() {
        val waiting = object : SettingsStore by FakeSettingsStore() {
            override val performanceMode = emptyFlow<Boolean>()
        }
        var left = 0
        compose.rvContent(dark = false) { LabRoute(waiting, onBack = { left++ }, onRestart = {}) }
        compose.onNodeWithText("實驗室").assertExists()
        compose.onNode(isToggleable()).assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(1, left)
    }

    @Test
    fun firstVisitShowsTheRestartHintWhenHonkOpenedWithTheModeOff() {
        val store = FakeSettingsStore(performanceMode = true)
        store.appliedPerformanceMode.value = false
        compose.rvContent(dark = false) { LabRoute(store, onBack = {}, onRestart = {}) }
        compose.onNode(isToggleable()).assertIsOn()
        compose.onNodeWithText(HINT).assertExists()
    }

    @Test
    fun anAppThatStartedWithTheModeOnOffersARestartWhenItIsTurnedOff() {
        compose.rvContent(dark = false) { LabRoute(FakeSettingsStore(performanceMode = true), onBack = {}, onRestart = {}) }
        compose.onNodeWithText(HINT).assertDoesNotExist()
        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText(HINT).assertExists()
    }

    private companion object {
        const val HINT = "App 重啟後生效"
        const val RESTART = "重啟 App"
    }
}
