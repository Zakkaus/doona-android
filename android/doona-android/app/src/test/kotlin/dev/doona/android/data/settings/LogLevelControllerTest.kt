package dev.doona.android.data.settings

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeSettings
import dev.doona.android.report.AppEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogLevelControllerTest {
    @Test
    fun `Debug expires one hour after the last selection`() = runTest {
        val engine = Honk()
        val levels = levels(engine)
        val hour = 3_600_000L
        levels.set(RvLogLevel.Debug).getOrThrow()
        assertEquals(hour, levels.remainingMs())
        advanceTimeBy(hour / 2)
        levels.set(RvLogLevel.Debug).getOrThrow()
        advanceTimeBy(hour - 1)
        assertEquals(1L, levels.remainingMs())
        assertEquals(RvLogLevel.Debug, engine.level)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(RvLogLevel.Info, engine.level)
        assertEquals(RvLogLevel.Info, levels.level.value)
        assertEquals(0L, levels.remainingMs())
    }

    @Test
    fun `a refresh after the override is gone ends the Debug capture, though the configuration logs at Debug`() = runTest {
        for (configured in listOf(RvLogLevel.Info, RvLogLevel.Debug)) {
            val engine = Honk()
            val levels = levels(engine)
            levels.set(RvLogLevel.Debug).getOrThrow()
            levels.refresh().join()
            assertEquals(3_600_000L, levels.remainingMs())
            engine.activate(configured)
            levels.refresh().join()
            assertEquals(configured, levels.level.value)
            assertNull(levels.debugDeadlineMs.value)
        }
    }

    @Test
    fun `a failed reset records its code and retries once`() = runTest {
        for (refusals in 1..2) {
            AppEvents.clear()
            var resets = 0
            val engine = Honk { level -> level == RvLogLevel.Info && ++resets <= refusals }
            val levels = levels(engine)
            levels.set(RvLogLevel.Debug).getOrThrow()
            advanceTimeBy(3_600_000)
            runCurrent()
            assertEquals(RvLogLevel.Debug, engine.level)
            advanceTimeBy(1_000)
            runCurrent()
            advanceTimeBy(10_000)
            runCurrent()

            assertEquals(2, resets)
            assertEquals(if (refusals == 1) RvLogLevel.Info else RvLogLevel.Debug, engine.level)
            assertEquals("command=setLogLevel phase=reset outcome=failed code=Busy", AppEvents.snapshot().single { it.text.startsWith("command=") }.text)
            if (refusals == 2) {
                levels.expireIfDue()?.join()
                assertEquals(RvLogLevel.Info, engine.level)
                assertEquals(3, resets)
            }
        }
    }

    @Test
    fun `a new process puts an unexpired Debug back until the saved end`() = runTest {
        val hour = 3_600_000L
        val store = AppSettings(MemoryPreferences())
        val wall = { 1_700_000_000_000L + testScheduler.currentTime }
        val killed = CoroutineScope(StandardTestDispatcher(testScheduler))
        LogLevelController(Honk(), killed, store, wall) { testScheduler.currentTime }.set(RvLogLevel.Debug).getOrThrow()
        advanceTimeBy(hour / 2)
        killed.cancel()

        val engine = Honk()
        val levels = LogLevelController(engine, backgroundScope, store, wall) { testScheduler.currentTime - hour / 2 }
        levels.restore().join()
        assertEquals(RvLogLevel.Debug, engine.level)
        assertEquals(RvLogLevel.Debug, levels.level.value)
        assertEquals(hour / 2, levels.remainingMs())

        advanceTimeBy(hour / 2)
        runCurrent()
        assertEquals(RvLogLevel.Info, engine.level)
        assertNull(store.debugUntil())
    }

    @Test
    fun `a new process sets the Error, Warn or Info chosen, and Debug is not kept as one`() = runTest {
        val store = AppSettings(MemoryPreferences())
        for (chosen in listOf(RvLogLevel.Error, RvLogLevel.Warn, RvLogLevel.Info)) {
            val killed = CoroutineScope(StandardTestDispatcher(testScheduler))
            LogLevelController(Honk(), killed, store) { testScheduler.currentTime }.set(chosen).getOrThrow()
            killed.cancel()

            val engine = Honk()
            val levels = LogLevelController(engine, backgroundScope, store) { testScheduler.currentTime }
            levels.restore().join()
            assertEquals(chosen, engine.level)
            assertEquals(chosen, levels.level.value)
        }
        LogLevelController(Honk(), backgroundScope, store) { testScheduler.currentTime }.set(RvLogLevel.Debug).getOrThrow()
        assertNull(store.level())
    }

    @Test
    fun `Debug's end leaves a level set after it and shows that level`() = runTest {
        val path = "/api/v1/runtime/settings"
        val engine = FakeHonk()
        engine.on("PATCH", path, 200, HonkFixtures.body("runtime-settings/level-overridden"))
        val honk = NativeLogLevel(NativeSettings(engine), StandardTestDispatcher(testScheduler))
        val levels = LogLevelController(honk, backgroundScope) { testScheduler.currentTime }
        levels.set(RvLogLevel.Debug).getOrThrow()
        engine.on("PATCH", path, 412, HonkFixtures.body("errors/stale-revision"))
        engine.on("GET", path, 200, """{"log":{"level":"warn","level_version":null}}""")
        advanceTimeBy(3_600_000)
        runCurrent()

        assertEquals("\"6f1c2f4e-5b3a-4c1e-9a53-0d6f1f2b7a11\"", engine.calls[1].headers["If-Match"])
        assertEquals(RvLogLevel.Warn, levels.level.value)
        assertNull(levels.debugDeadlineMs.value)
        assertEquals(listOf("PATCH", "PATCH", "GET"), engine.calls.map { it.method })
    }

    private fun TestScope.levels(engine: Honk) = LogLevelController(engine, backgroundScope) { testScheduler.currentTime }

    /** The level honk logs at, as the controller's patches leave it. */
    private class Honk(private val refuses: (RvLogLevel) -> Boolean = { false }) : HonkLogLevel {
        var level = RvLogLevel.Info
        private var version = 0
        private var standing: String? = null

        override suspend fun set(level: RvLogLevel, ifMatch: String?): Result<String?> {
            if (refuses(level)) return Result.failure(EngineException(ErrorCode.Busy))
            if (ifMatch != null && ifMatch != standing) return Result.failure(EngineException(ErrorCode.Conflict))
            this.level = level
            standing = (++version).toString()
            return Result.success(standing)
        }

        override suspend fun level(): Result<Pair<RvLogLevel, String?>> = Result.success(level to standing)

        /** An activated configuration: its own level, and no override. */
        fun activate(configured: RvLogLevel) {
            level = configured
            standing = null
        }
    }
}
