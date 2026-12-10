package dev.doona.android.feature.onboarding

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.app.nativeApi
import dev.doona.android.app.rememberSettingsStore
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvPageLoading
import dev.doona.android.engine.Engine
import dev.doona.android.engine.Status
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.subscriptions.ImportState
import dev.doona.android.feature.subscriptions.SubscriptionImports
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.ProviderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

internal enum class FirstRunPage { Loading, Welcome, Activity }

/** Rereads honk on return to the tab (subscriptions can be deleted elsewhere) or when an import adds one. */
internal class FirstRunViewModel(
    engine: Engine,
    api: NativeApi,
    imports: StateFlow<ImportState>,
    dismissed: Flow<Boolean>,
    io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val catalogEmpty = combine(engine.ready, imports.map { it.added }.distinctUntilChanged(), dismissed) { ready, _, dismissed ->
        when {
            dismissed -> false
            !ready -> null
            else -> isCatalogEmpty(api, io)
        }
    }

    val page: StateFlow<FirstRunPage> = combine(catalogEmpty, engine.status) { empty, status ->
        when {
            !status.ended -> FirstRunPage.Activity
            empty == null && status !is Status.Failed -> FirstRunPage.Loading
            empty == true -> FirstRunPage.Welcome
            else -> FirstRunPage.Activity
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), FirstRunPage.Loading)

    private suspend fun isCatalogEmpty(api: NativeApi, io: CoroutineDispatcher): Boolean = withContext(io) {
        try {
            val catalog = NativeCatalog(api)
            catalog.providers().none { it.kind == ProviderKind.Subscription } && catalog.nodes().none { it.providerId != null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Activity owns the catalog read error and its retry action.
            false
        }
    }
}

/** The tab's [frame] provides navigation while the gate loads or shows the welcome page; [content] draws its own. */
@Composable
internal fun FirstRunGate(
    engine: Engine,
    imports: SubscriptionImports,
    onAdd: () -> Unit,
    onPasteLinks: () -> Unit,
    frame: @Composable (ScrollState, @Composable () -> Unit) -> Unit,
    content: @Composable () -> Unit,
) {
    val api = nativeApi()
    val settings = rememberSettingsStore()
    val viewModel: FirstRunViewModel = viewModel(
        factory = viewModelFactory {
            initializer { FirstRunViewModel(engine, api, imports.state, settings.welcomeDismissed) }
        },
    )
    var failure by remember { mutableIntStateOf(0) }
    RvRejectHaptic(failure.takeIf { it != 0 })
    FirstRunGate(viewModel, onAdd, onPasteLinks, { settings.dismissWelcome { saved -> if (!saved) failure++ } }, frame, content)
}

@Composable
internal fun FirstRunGate(
    viewModel: FirstRunViewModel,
    onAdd: () -> Unit,
    onPasteLinks: () -> Unit,
    onDismiss: () -> Unit,
    frame: @Composable (ScrollState, @Composable () -> Unit) -> Unit,
    content: @Composable () -> Unit,
) {
    val page by viewModel.page.collectAsStateWithLifecycle()
    if (page == FirstRunPage.Loading) {
        frame(rememberScrollState()) { RvPageLoading() }
        return
    }
    // Both pages draw a nav bar. Hide the outgoing one from accessibility and let the incoming layer take touches.
    RvFadeThrough(page, "first run") { shown ->
        Box(if (shown == page) Modifier else Modifier.clearAndSetSemantics {}) {
            if (shown == FirstRunPage.Welcome) {
                val scroll = rememberScrollState()
                frame(scroll) { RvWelcome(onAdd, onPasteLinks, onDismiss, scroll) }
            } else {
                content()
            }
        }
    }
}
