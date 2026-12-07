package dev.doona.android.feature.perapp

import dev.doona.android.engine.Engine
import dev.doona.android.engine.InstalledApps
import dev.doona.android.engine.fake.FakeInstalledApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before

/** What the ViewModel tests share: the main dispatcher, a collected ViewModel and short names for its state. */
@OptIn(ExperimentalCoroutinesApi::class)
internal abstract class PerAppViewModelFixtures {
    protected val chrome = "com.android.chrome"
    protected val telegram = "org.telegram.messenger"

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** `WhileSubscribed` only follows the engine while someone collects, as the screen does. */
    protected fun TestScope.collected(engine: Engine, apps: InstalledApps = FakeInstalledApps()) = PerAppViewModel(engine, apps).also { vm ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        // The route sends this when the page is first resumed, which is what reads the device's apps.
        vm.onAction(PerAppAction.Resume)
    }

    protected val PerAppViewModel.state get() = uiState.value
    protected val RvPerAppState.policy get() = edited.policy
    protected val RvPerAppState.checked get() = edited.packages
    protected val RvPerAppState.loaded get() = installed != null
}
