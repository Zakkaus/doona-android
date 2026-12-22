package dev.doona.android.feature.config

import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.PolicyHonkFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** 設定檔's summary of what honk runs. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfigOverviewViewModelTest {
    private val io = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(io)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a flat configuration counts its table as query rules and its resolvers' as response rules`() = runTest {
        val honk = PolicyHonkFixtures.flatDns().apply { on("GET", "/api/v1/capabilities", 200, HonkFixtures.body("capabilities/db-store")) }
        val vm = ConfigOverviewViewModel(honk, reads = io).apply { retry() }
        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.failure)
        val summary = checkNotNull(vm.uiState.value.value).summary
        assertEquals(4, summary.dnsRequestRules)
        assertEquals(3, summary.dnsResponseRules)
    }
}
