package dev.doona.android.feature.diagnostics

import dev.doona.android.feature.model.RvRecorderKind
import dev.doona.android.feature.model.RvRecordingMode
import dev.doona.android.feature.model.RvRecordingWrite
import dev.doona.android.honk.NativeSettings
import dev.doona.android.honk.SettingsHonk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingViewModelTest {
    private val api = SettingsHonk.running()
    private val turnOn = RvRecordingWrite.Mode(RvRecorderKind.Flows, RvRecordingMode.On)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.loaded() = RecordingViewModel(NativeSettings(api), UnconfinedTestDispatcher(testScheduler)).apply { load() }

    @Test
    fun `a write shows what honk replied`() = runTest {
        api.now("PATCH", SETTINGS, 200, FLOWS_ON)
        val vm = loaded()
        assertEquals(RvRecordingMode.Auto, vm.uiState.value.value?.flows?.mode)

        vm.write(turnOn)

        assertEquals(RvRecordingMode.On, vm.uiState.value.value?.flows?.mode)
        assertNull(vm.uiState.value.writeFailure)
    }

    @Test
    fun `a failed write keeps the value and says so`() = runTest {
        api.now("PATCH", SETTINGS, 503, "")
        val vm = loaded()
        val before = vm.uiState.value.value

        vm.write(turnOn)

        assertEquals(before, vm.uiState.value.value)
        assertEquals(turnOn, vm.uiState.value.writeFailure?.first)
    }

    @Test
    fun `the notice of a failed write outlasts a return to the page, not a new read asked for`() = runTest {
        api.now("PATCH", SETTINGS, 503, "")
        val vm = loaded()
        vm.write(turnOn)

        vm.load()
        assertEquals(turnOn, vm.uiState.value.writeFailure?.first)

        vm.reread()
        assertNull(vm.uiState.value.writeFailure)
    }

    @Test
    fun `while one write runs a second is not sent`() = runTest {
        val vm = RecordingViewModel(NativeSettings(api), StandardTestDispatcher(testScheduler))
        vm.load()
        testScheduler.advanceUntilIdle()

        vm.write(turnOn)
        vm.write(RvRecordingWrite.Mode(RvRecorderKind.Dns, RvRecordingMode.Off))
        // The page holds its controls meanwhile, so no choice is taken only to be dropped.
        assertEquals(turnOn, vm.uiState.value.writing)
        testScheduler.advanceUntilIdle()

        assertNull(vm.uiState.value.writing)
        assertEquals(1, api.calls.count { it.method == "PATCH" })
    }

    @Test
    fun `a recorder the configuration refuses is shown as not allowed`() = runTest {
        api.now("GET", SETTINGS, 200, SettingsHonk.RUNTIME_SETTINGS.replace("\"dns_log\": {\"allowed\": true", "\"dns_log\": {\"allowed\": false"))

        assertFalse(checkNotNull(loaded().uiState.value.value).dns.allowed)
    }

    @Test
    fun `the page in front reads the recorders again`() = runTest {
        val vm = RecordingViewModel(NativeSettings(api), UnconfinedTestDispatcher(testScheduler))
        backgroundScope.launch { vm.watch() }
        runCurrent()
        assertEquals(RvRecordingMode.Auto, vm.uiState.value.value?.flows?.mode)

        api.now("GET", SETTINGS, 200, FLOWS_ON)
        advanceTimeBy(6_000)

        assertEquals(RvRecordingMode.On, vm.uiState.value.value?.flows?.mode)
    }

    @Test
    fun `a first read that fails has no value and says why`() = runTest {
        api.now("GET", SETTINGS, 503, "")

        val state = loaded().uiState.value

        assertNull(state.value)
        assertNotNull(state.failure)
    }

    private companion object {
        const val SETTINGS = "/api/v1/runtime/settings"
        val FLOWS_ON = SettingsHonk.RUNTIME_SETTINGS.replace("\"flows\": {\"allowed\": true, \"mode\": \"auto\"", "\"flows\": {\"allowed\": true, \"mode\": \"on\"")
    }
}
