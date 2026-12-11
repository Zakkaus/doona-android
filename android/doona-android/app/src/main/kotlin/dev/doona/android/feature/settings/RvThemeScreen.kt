package dev.doona.android.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_ACCENTS
import dev.doona.android.designsystem.rv.RV_THEMES
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvAction
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvBarSpacer
import dev.doona.android.designsystem.rv.RvChrome
import dev.doona.android.designsystem.rv.RvColorChoiceRows
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGlyph
import dev.doona.android.designsystem.rv.RvNamedColorChoice
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvSchemes
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsSize
import dev.doona.android.designsystem.rv.RvSettingsSpace
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvActionRowFit
import dev.doona.android.designsystem.rv.rvPress
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.model.RV_DEFAULT_APPEARANCE
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * The page 主題 opens, after Revolut's Theme preview (measured, orchestrator note 2): the back disc and the title on the
 * bar, ↺ at its end; a carousel of [previewPages], the app's main pages in the staged look; under it 模式 and 主題 as round
 * actions. Each swaps that row in place for its choices as discs with a back arrow: 模式 the modes, 主題 the colours.
 * Everything is staged: [stored] is what the app wears, and the page with it; [staged] is what the cards and discs
 * show. [onStage] takes the change a tap makes; ↺ stages [RV_DEFAULT_APPEARANCE]. 套用 ([onApply]) stores the staged
 * choice; it shows while a row of discs is open or the staged choice differs, and is off until it differs. Back ([onBack])
 * leaves and stores nothing. [schemes] are the light and dark schemes the page and its cards wear. [arriving] says the
 * page is still out of sight, about to slide in ([PageCarousel]).
 */
@Composable
internal fun RvThemeScreen(
    stored: RvAppearance,
    staged: RvAppearance,
    onStage: ((RvAppearance) -> RvAppearance) -> Unit,
    onApply: () -> Unit,
    schemes: RvSchemes,
    previewPages: List<RvThemePreviewPage>,
    onBack: () -> Unit,
    banner: RvNotice? = null,
    arriving: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_settings_theme)
    val pageDark = Rv.colors.dark
    var open by rememberSaveable { mutableStateOf<ThemeChoices?>(null) }
    val changed = staged != stored
    // The page wears what is stored, 純黑's black included; the cards wear what is staged.
    val worn = remember(schemes, stored.mode) { schemes.wornFor(stored.mode) }
    val cards = remember(schemes, staged.mode) { schemes.wornFor(staged.mode) }
    val applyAction: (@Composable () -> Unit)? = if (open != null || changed) {
        { RvPrimaryButton(stringResource(R.string.rv_policy_apply), onApply, enabled = changed) }
    } else {
        null
    }
    RvTheme(worn, pageDark, stored.accent) {
        RvScrollPage(
            title,
            insets,
            onBack = onBack,
            actions = { glass -> RvGlassButton(glass, R.drawable.rv_sym_restart_alt, stringResource(R.string.rv_settings_theme_reset), { onStage { RV_DEFAULT_APPEARANCE } }) },
            bottomAction = applyAction,
        ) { titleBlock ->
            // The block the bar's title follows ends under the bar, so the title shows from the start, as Revolut's does.
            Box(titleBlock) { RvBarSpacer(insets) }
            RvBannerSlot(banner)
            Spacer(Modifier.height(RvSettingsSpace.themeTop))
            PageCarousel(staged, cards, previewPages, arriving)
            Spacer(Modifier.height(RvSettingsSpace.themeActionsTop))
            // Back to the two actions; the open row's choice goes with it.
            when (open) {
                null -> ActionRow(onModes = { open = ThemeChoices.Mode }, onThemes = { open = ThemeChoices.Color })

                ThemeChoices.Mode -> {
                    val close = {
                        onStage { it.copy(mode = stored.mode) }
                        open = null
                    }
                    ModeRow(staged.mode, schemes, close) { mode -> onStage { it.copy(mode = mode) } }
                }

                ThemeChoices.Color -> {
                    val close = {
                        onStage { it.copy(accent = stored.accent) }
                        open = null
                    }
                    ColorRow(staged.accent, schemes, close) { accent -> onStage { it.copy(accent = accent) } }
                }
            }
        }
    }
}

/** The row of discs open in the actions' place. */
private enum class ThemeChoices { Mode, Color }

/** These schemes as [mode] wears them: on pure black for 純黑. */
private fun RvSchemes.wornFor(mode: RvThemeMode): RvSchemes = if (mode == RvThemeMode.Black) pureBlack() else this

/**
 * The [pages] side by side in the staged look, [RvSettingsSize.themeCard] wide, the centred one in the middle and the
 * next peeking in. Each card is a whole page: while 主題 is [arriving], its cards still out of sight, they compose one a
 * frame after it, and the slide then brings them in drawn.
 */
@Composable
private fun PageCarousel(staged: RvAppearance, schemes: RvSchemes, pages: List<RvThemePreviewPage>, arriving: Boolean) {
    val pager = rememberPagerState { pages.size }
    val composed = remember { mutableIntStateOf(if (arriving) 0 else pages.size) }
    LaunchedEffect(pages.size) {
        while (composed.intValue < pages.size) {
            withFrameNanos {}
            composed.intValue++
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val card = RvSettingsSize.themeCard
        HorizontalPager(
            pager,
            contentPadding = PaddingValues(horizontal = (maxWidth - card) / 2),
            pageSpacing = RvSettingsSpace.themeCardGap,
            verticalAlignment = Alignment.Top,
        ) { page -> if (page < composed.intValue) RvThemePreview(staged, schemes, pages[page], card) else Spacer(Modifier.size(rvThemePreviewSize(card))) }
    }
}

/** 模式 and 主題 as round actions ([RvAction]), each in a column of its own, centred, their labels at one size. */
@Composable
private fun ActionRow(onModes: () -> Unit, onThemes: () -> Unit) {
    val labels = listOf(stringResource(R.string.rv_settings_mode), stringResource(R.string.rv_settings_theme))
    val style = rvActionRowFit(labels, RvSettingsSize.themeActionColumn)
    val column = Modifier.width(RvSettingsSize.themeActionColumn)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        RvAction(R.drawable.rv_sym_contrast, labels[0], onModes, column, labelStyle = style)
        RvAction(R.drawable.rv_sym_brush, labels[1], onThemes, column, labelStyle = style)
    }
}

/**
 * The modes in the action row's place, Revolut's Light, Dark and System discs, each over its name: 淺色, 深色, 純黑, then
 * 跟隨系統 in dark and light halves; the back arrow at the row's start returns to the actions ([onClose]).
 */
@Composable
private fun ModeRow(mode: RvThemeMode, schemes: RvSchemes, onClose: () -> Unit, onMode: (RvThemeMode) -> Unit) {
    val light = remember(schemes) { schemes.colors(dark = false).page }
    val dark = remember(schemes) { schemes.colors(dark = true).page }
    val black = remember(schemes) { schemes.pureBlack().colors(dark = true).page }
    ChoiceRow(onClose) {
        Row(Modifier.align(Alignment.Center)) {
            MODES.forEach { each ->
                val color = when (each) {
                    RvThemeMode.Light -> light
                    RvThemeMode.Dark, RvThemeMode.System -> dark
                    RvThemeMode.Black -> black
                }
                val split = light.takeIf { each == RvThemeMode.System }
                RvNamedColorChoice(color, stringResource(each.label), mode == each, true, { onMode(each) }, Modifier.width(RvSettingsSize.modeColumn), split)
            }
        }
    }
}

private val MODES = listOf(RvThemeMode.Light, RvThemeMode.Dark, RvThemeMode.Black, RvThemeMode.System)

/**
 * The colours of [RV_THEMES] in the action row's place, as [ModeRow]: the system's own first, its dark and light primaries
 * in halves. Six do not fit centred beside the back arrow, so the columns share the room after it, at most
 * [RvSettingsSize.modeColumn] each, the last disc ending no further out than the gutter. A name too wide for its column
 * breaks onto more lines rather than be cut.
 */
@Composable
private fun ColorRow(accent: Int, schemes: RvSchemes, onClose: () -> Unit, onAccent: (Int) -> Unit) {
    val dark = Rv.colors.dark
    ChoiceRow(onClose) {
        RvColorChoiceRows(
            RV_THEMES.size,
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(
                    start = RvSpace.gutter - RvChrome.touchPad + RvSize.touch,
                    end = RvSpace.gutter - (RvSize.touch - RvSettingsSize.accentDisc) / 2,
                ),
        ) { each, column ->
            val color = if (each == 0) schemes.primary(dark = true) else RV_ACCENTS[each - 1].swatch(dark)
            val split = if (each == 0) schemes.primary(dark = false) else null
            RvNamedColorChoice(color, stringResource(RV_THEMES[each]), accent == each, true, { onAccent(each) }, column, split, maxLines = 4)
        }
    }
}

/** A row of discs, [choices], with the back arrow at its start that returns to the actions ([onClose]). */
@Composable
private fun ChoiceRow(onClose: () -> Unit, choices: @Composable BoxScope.() -> Unit) {
    val back = stringResource(R.string.ui_back)
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = RvSpace.gutter - RvChrome.touchPad)
                .size(RvSize.touch)
                .rvPress(CircleShape, Role.Button, onClose)
                .semantics { contentDescription = back },
            contentAlignment = Alignment.Center,
        ) { RvGlyph(R.drawable.rv_sym_undo, RvChrome.controlGlyph, Rv.colors.text) }
        choices()
    }
}

/**
 * 主題 in the app: the [store]'s choice, staged on the page until 套用 stores it and leaves. The app's theme reads the
 * same store, so the whole app wears a choice once it is stored. [schemes] are the system's.
 */
@Composable
internal fun ThemeRoute(store: SettingsStore, schemes: RvSchemes, previewPages: List<RvThemePreviewPage>, onBack: () -> Unit) {
    val viewModel: ThemeViewModel = viewModel(factory = ThemeViewModel.factory(store))
    // The page waits for the store under its title alone, as 設定 does, rather than show a choice the user may not have made.
    val outside = remember { booleanArrayOf(false) }
    val stored = viewModel.stored.collectAsStateWithLifecycle().value ?: return ThemeLoading(onBack) { outside[0] = it }
    val staged = viewModel.staged.collectAsStateWithLifecycle().value ?: stored
    val failed = viewModel.failed.collectAsStateWithLifecycle().value
    RvRejectHaptic(failed)
    val banner = failed?.let { changeBanner(stringResource(R.string.rv_save_failed), ErrorCode.WriteFailed) { viewModel.set(it, onBack) } }
    RvThemeScreen(stored, staged, { viewModel.stage(stored, it) }, { viewModel.apply(onBack) }, schemes, previewPages, onBack, banner, arriving = outside[0])
}

/** The page without its content; [onOutside] hears whether it stands all but whole past the window's end, as a push starts. */
@Composable
private fun ThemeLoading(onBack: () -> Unit, onOutside: (Boolean) -> Unit) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val place = Modifier.onGloballyPositioned { onOutside(it.positionInRoot().x > it.findRootCoordinates().size.width * OUTSIDE) }
    RvScrollPage(stringResource(R.string.rv_settings_theme), insets, place, onBack = onBack) { titleBlock -> Box(titleBlock) { RvBarSpacer(insets) } }
}

/** How far past the window's end, in its widths, the page counts as still out of sight: the next frame shows none of the cards. */
private const val OUTSIDE = 0.9f

/**
 * 主題's choice: the store's ([stored], null until it answers) and the page's [staged] one over it, null until a change.
 * Nothing is stored until [apply]; the store writes in its own scope, so leaving the page at once still keeps it.
 */
internal class ThemeViewModel(private val store: SettingsStore) : ViewModel() {
    val stored: StateFlow<RvAppearance?> = store.appearance.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val staged = MutableStateFlow<RvAppearance?>(null)
    val failed = MutableStateFlow<RvAppearance?>(null)

    /** Applies [change] to the staged choice, or to [stored] before the first change. */
    fun stage(stored: RvAppearance, change: (RvAppearance) -> RvAppearance) {
        staged.value = change(staged.value ?: stored)
    }

    /** Stores the staged choice, then calls [done]. */
    fun apply(done: () -> Unit) {
        staged.value?.let { set(it, done) }
    }

    /** Stores [appearance]; [done] once it is kept, else [failed] holds it for a retry. */
    fun set(appearance: RvAppearance, done: () -> Unit = {}) {
        store.setAppearance(appearance) { saved ->
            failed.value = appearance.takeUnless { saved }
            if (saved) done()
        }
    }

    companion object {
        fun factory(store: SettingsStore): ViewModelProvider.Factory = viewModelFactory {
            initializer { ThemeViewModel(store) }
        }
    }
}
