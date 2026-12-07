package dev.doona.android.feature.perapp

import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.fake.FakeEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The bulk row: 全選 and 反轉選取. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class PerAppBulkViewModelTest : PerAppViewModelFixtures() {
    @Test
    fun `check all and invert change only the apps they are given`() = runTest {
        val engine = FakeEngine().apply { setPerApp(PerApp(AppPolicy.ExceptListed, setOf(chrome))) }
        val vm = collected(engine)
        vm.onAction(PerAppAction.CheckAll(setOf(telegram)))
        assertEquals(setOf(chrome, telegram), vm.state.checked)
        vm.onAction(PerAppAction.Invert(setOf(chrome)))
        assertEquals(setOf(telegram), vm.state.checked)
        vm.onAction(PerAppAction.Invert(setOf(chrome, telegram)))
        assertEquals(setOf(chrome), vm.state.checked)
        assertFalse("back to what is saved", vm.state.canSave)
    }
}
