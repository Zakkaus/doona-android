package dev.doona.android.feature.perapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.Engine
import dev.doona.android.engine.InstalledApp
import dev.doona.android.engine.InstalledApps
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.RebuildFailedException
import dev.doona.android.engine.Status
import dev.doona.android.feature.model.RvAppPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What [PerAppViewModel] handles. */
internal sealed interface PerAppAction {
    data class SetPolicy(val policy: RvAppPolicy) : PerAppAction

    data class Toggle(val packageName: String, val checked: Boolean) : PerAppAction

    /** 全選: checks every one of [packages], the apps the page lists. */
    data class CheckAll(val packages: Set<String>) : PerAppAction

    /** 反選: flips each of [packages], the apps the page lists; the rest stay as they are. */
    data class Invert(val packages: Set<String>) : PerAppAction

    data class SetQuery(val query: String) : PerAppAction

    data object Save : PerAppAction

    data class Retry(val failure: Status.Failed) : PerAppAction

    /** 新增訂閱 on the rebuild notice of a start with no node to use: the notice goes, and the route opens 訂閱. */
    data object AddSubscription : PerAppAction

    /** 調整清單 on the rebuild notice when none of the listed apps is installed: the notice goes, and the list is there. */
    data object EditList : PerAppAction

    /** 檢查更新 on the rebuild notice of a core this doona does not match: the notice goes, and the route opens the releases. */
    data object CheckUpdate : PerAppAction

    /** 重試 on the notice of apps the phone would not list: they are read again. */
    data object Reload : PerAppAction

    /** The page is shown again: the apps of the device may have changed while it was away. */
    data object Resume : PerAppAction
}

/**
 * Edits stay here until [PerAppAction.Save] hands them to the engine in one `setPerApp`, so a half-made selection never
 * reaches a running tunnel, which a save rebuilds. An edit made while a save runs stays for the next save. The edits
 * survive rotation with the ViewModel and are lost with the page.
 */
internal class PerAppViewModel(private val engine: Engine, private val installedApps: InstalledApps) : ViewModel() {
    /** What the page holds beyond the engine's values and the device's apps. */
    private data class Local(
        /** The edits over the saved policy; null until the first edit, so the page follows the engine until then. */
        val draft: PerApp? = null,
        val query: String = "",
        val busy: Boolean = false,
        /** The last write failed: shown until a save succeeds or the edits come back to what is saved. */
        val saveFailed: Boolean = false,
        /** Why the tunnel did not come back after the last stored save, as the engine reported it. */
        val rebuildFailure: Status.Failed? = null,
        /** The first read of the apps failed; a later read that fails keeps the list it had instead. */
        val readFailed: Boolean = false,
    )

    private val local = MutableStateFlow(Local())

    /** The device's apps; null until the first read, and kept while a later one runs. */
    private val installed = MutableStateFlow<List<InstalledApp>?>(null)
    private var reading: Job? = null
    private var readAgain = false

    val uiState: StateFlow<RvPerAppState> =
        combine(engine.settings, engine.perAppLoaded, installed, local, combine(engine.status, engine.lockdown, ::Pair)) { settings, loaded, apps, local, (status, lockdown) ->
            state(settings.perApp, loaded, apps, local, status, lockdown)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), current())

    fun onAction(action: PerAppAction) {
        when (action) {
            is PerAppAction.SetPolicy -> edit { it.copy(policy = action.policy.toEngine()) }

            is PerAppAction.Toggle -> edit { it.copy(packages = if (action.checked) it.packages + action.packageName else it.packages - action.packageName) }

            is PerAppAction.CheckAll -> edit { it.copy(packages = it.packages + action.packages) }

            is PerAppAction.Invert -> edit { it.copy(packages = (it.packages - action.packages) + (action.packages - it.packages)) }

            is PerAppAction.SetQuery -> local.update { it.copy(query = action.query) }

            PerAppAction.Save -> save()

            is PerAppAction.Retry -> {
                engine.retryHeld(action.failure)
                local.update { if (it.rebuildFailure == action.failure) it.copy(rebuildFailure = null) else it }
            }

            PerAppAction.AddSubscription, PerAppAction.EditList, PerAppAction.CheckUpdate ->
                local.update { it.copy(rebuildFailure = null) }

            PerAppAction.Reload, PerAppAction.Resume -> readApps()
        }
    }

    private fun edit(change: (PerApp) -> PerApp) {
        // Until the saved policy is read the engine shows the default, and a draft that starts from it would overwrite what was saved.
        if (!engine.perAppLoaded.value) return
        val saved = engine.settings.value.perApp
        local.update {
            val draft = change(it.draft ?: saved)
            if (!it.busy && draft == saved) it.copy(draft = null, saveFailed = false) else it.copy(draft = draft)
        }
    }

    private fun save() {
        val saving = local.value.draft
        if (saving == null || !current().canSave) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            val failure = engine.setPerApp(saving).exceptionOrNull()
            val rebuild = failure as? RebuildFailedException
            val saved = engine.settings.value.perApp
            local.update {
                val draft = it.draft.takeUnless { draft -> draft == saved }
                it.copy(
                    busy = false,
                    saveFailed = draft != null && failure != null && rebuild == null,
                    rebuildFailure = rebuild?.failure,
                    draft = draft,
                )
            }
        }
    }

    /**
     * Reads the device's apps when the page is first shown, and again whenever it shows again, as an app may have come or
     * gone. Showing during a read does not start a second one beside it; it is remembered, and the read that is running
     * is followed by one more, since it may have looked at the device before the change.
     */
    private fun readApps() {
        if (reading?.isActive == true) {
            readAgain = true
            return
        }
        reading = viewModelScope.launch {
            do {
                readAgain = false
                installed.value = loadApps()
            } while (readAgain)
        }
    }

    /**
     * A device that cannot list its apps keeps the list it had, so the page stays usable for every policy. The error is
     * shown only while nothing has loaded, with 重試 to read again; after that a failed refresh says nothing new.
     */
    private suspend fun loadApps(): List<InstalledApp> = try {
        installedApps.launchable().also { local.update { it.copy(readFailed = false) } }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // No read has succeeded yet: the page's empty list is only this failure's.
        if (installed.value == null || local.value.readFailed) local.update { it.copy(readFailed = true) }
        installed.value.orEmpty()
    }

    private fun state(saved: PerApp, loaded: Boolean, apps: List<InstalledApp>?, local: Local, status: Status = engine.status.value, lockdown: Boolean = engine.lockdown.value): RvPerAppState {
        val failure = local.rebuildFailure?.takeIf {
            if (it.trafficHeld) {
                status is Status.Failed && status.trafficHeld && status.captureRequest == it.captureRequest
            } else {
                it.captureRequest == 0L || (status as? Status.Running)?.rebuildFailure == it
            }
        }
        return rvPerAppState(saved, local.draft, apps, local.query, local.busy, local.saveFailed, loaded, failure, local.readFailed, lockdown)
    }

    /** The engine's flows are StateFlows, so the first frame already shows real values. */
    private fun current() = state(engine.settings.value.perApp, engine.perAppLoaded.value, installed.value, local.value)

    companion object {
        fun factory(engine: Engine, installedApps: InstalledApps): ViewModelProvider.Factory = viewModelFactory {
            initializer { PerAppViewModel(engine, installedApps) }
        }
    }
}
