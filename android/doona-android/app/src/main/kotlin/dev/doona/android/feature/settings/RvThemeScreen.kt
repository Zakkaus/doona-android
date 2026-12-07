package dev.doona.android.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_THEMES
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvBarSpacer
import dev.doona.android.designsystem.rv.RvChrome
import dev.doona.android.designsystem.rv.RvColorChoice
import dev.doona.android.designsystem.rv.RvGlassButton
import dev.doona.android.designsystem.rv.RvGlyph
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRoundButton
import dev.doona.android.designsystem.rv.RvSchemes
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSettingsSection
import dev.doona.android.designsystem.rv.RvSettingsSize
import dev.doona.android.designsystem.rv.RvSettingsSpace
import dev.doona.android.designsystem.rv.RvSettingsText
import dev.doona.android.designsystem.rv.RvSheet
import dev.doona.android.designsystem.rv.RvSheetHead
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvTheme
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
 * actions. 模式 swaps that row in place for the modes as discs with a back arrow; 主題 opens a sheet of the themes as
 * cards. Everything is staged: [stored] is what the app wears, and the page with it; [staged] is what the cards and discs
 * show. [onStage] takes the change a tap makes; ↺ stages [RV_DEFAULT_APPEARANCE]. 套用 ([onApply]) stores the staged
 * choice; it shows while the modes are open or the staged choice differs, and is off until it differs. Back ([onBack])
 * leaves and stores nothing. [schemes] are the light and dark schemes the page and its cards wear.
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
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(R.string.rv_settings_theme)
    val pageDark = Rv.colors.dark
    var modes by rememberSaveable { mutableStateOf(false) }
    var gallery by rememberSaveable { mutableStateOf(false) }
    val changed = staged != stored
    // The page wears what is stored, 純黑's black included; the cards wear what is staged.
    val worn = remember(schemes, stored.mode) { schemes.wornFor(stored.mode) }
    val cards = remember(schemes, staged.mode) { schemes.wornFor(staged.mode) }
    val applyAction: (@Composable () -> Unit)? = if (modes || changed) {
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
            PageCarousel(staged, cards, previewPages)
            Spacer(Modifier.height(RvSettingsSpace.themeActionsTop))
            if (modes) {
                // Back to the two actions; the modes' choice goes with them.
                val close = {
                    onStage { it.copy(mode = stored.mode) }
                    modes = false
                }
                ModeRow(staged.mode, schemes, close) { mode -> onStage { it.copy(mode = mode) } }
            } else {
                ActionRow(onModes = { modes = true }, onThemes = { gallery = true })
            }
        }
        ThemeGallery(gallery, staged, cards, previewPages.first(), { gallery = false }) { accent -> onStage { it.copy(accent = accent) } }
    }
}

/** These schemes as [mode] wears them: on pure black for 純黑. */
private fun RvSchemes.wornFor(mode: RvThemeMode): RvSchemes = if (mode == RvThemeMode.Black) pureBlack() else this

/** The [pages] side by side in the staged look, [RvSettingsSize.themeCard] wide, the centred one in the middle and the next peeking in. */
@Composable
private fun PageCarousel(staged: RvAppearance, schemes: RvSchemes, pages: List<RvThemePreviewPage>) {
    val pager = rememberPagerState { pages.size }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val card = RvSettingsSize.themeCard
        HorizontalPager(
            pager,
            contentPadding = PaddingValues(horizontal = (maxWidth - card) / 2),
            pageSpacing = RvSettingsSpace.themeCardGap,
            verticalAlignment = Alignment.Top,
        ) { page -> RvThemePreview(staged, schemes, pages[page], card) }
    }
}

/** 模式 and 主題 as Revolut's round actions, each a disc over its name in a column of its own, centred. */
@Composable
private fun ActionRow(onModes: () -> Unit, onThemes: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        RoundAction(R.drawable.rv_sym_contrast, stringResource(R.string.rv_settings_mode), onModes)
        RoundAction(R.drawable.rv_sym_brush, stringResource(R.string.rv_settings_theme), onThemes)
    }
}

@Composable
private fun RoundAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Column(Modifier.width(RvSettingsSize.themeActionColumn), horizontalAlignment = Alignment.CenterHorizontally) {
        RvRoundButton(icon, label, onClick)
        Spacer(Modifier.height(RvSettingsSpace.themeLabelGap))
        // The button already says its name to a screen reader.
        RvSettingsText(label, Rv.type.action, Modifier.clearAndSetSemantics {}, align = TextAlign.Center, maxLines = 2)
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
        Row(Modifier.align(Alignment.Center)) {
            MODES.forEach { each ->
                val name = stringResource(each.label)
                Column(Modifier.width(RvSettingsSize.modeColumn), horizontalAlignment = Alignment.CenterHorizontally) {
                    val pick = { onMode(each) }
                    when (each) {
                        RvThemeMode.Light -> RvColorChoice(light, name, mode == each, true, pick)
                        RvThemeMode.Dark -> RvColorChoice(dark, name, mode == each, true, pick)
                        RvThemeMode.Black -> RvColorChoice(black, name, mode == each, true, pick)
                        RvThemeMode.System -> RvColorChoice(dark, name, mode == each, true, pick, split = light)
                    }
                    Spacer(Modifier.height(RvSettingsSpace.themeLabelGap))
                    // The disc already says its name to a screen reader.
                    RvSettingsText(name, Rv.type.pill, Modifier.clearAndSetSemantics {}, Rv.colors.textSecondary, TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
}

private val MODES = listOf(RvThemeMode.Light, RvThemeMode.Dark, RvThemeMode.Black, RvThemeMode.System)

/**
 * 主題's sheet while [visible], Revolut's Gallery: under the section title 主題, the themes of [RV_THEMES] as tall cards
 * in a row, each [page] in that theme over its name, the staged one outlined in the accent. A pick stages it ([onPick])
 * and closes the sheet ([onDismiss]).
 */
@Composable
private fun ThemeGallery(visible: Boolean, staged: RvAppearance, schemes: RvSchemes, page: RvThemePreviewPage, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val title = stringResource(R.string.rv_settings_theme)
    RvSheet(visible, onDismiss, RvSheetHead(title)) {
        RvSettingsSection(title, first = true)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = RvSpace.gutter),
            horizontalArrangement = Arrangement.spacedBy(RvSettingsSpace.galleryCardGap),
        ) {
            RV_THEMES.forEachIndexed { accent, name ->
                val chosen = staged.accent == accent
                Column(
                    Modifier.selectable(chosen, role = Role.RadioButton) {
                        onPick(accent)
                        onDismiss()
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shape = RoundedCornerShape(Rv.highlightRadius)
                    val outline = if (chosen) Modifier.border(RvSettingsSize.accentRingStroke, Rv.colors.selected, shape) else Modifier
                    Box(outline.padding(RvSettingsSize.accentRingStroke)) {
                        RvThemePreview(staged.copy(accent = accent), schemes, page, RvSettingsSize.galleryCard)
                    }
                    Spacer(Modifier.height(RvSettingsSpace.themeNameGap))
                    RvSettingsText(stringResource(name), Rv.type.action, color = Rv.colors.textSecondary, align = TextAlign.Center)
                }
            }
        }
    }
}

/**
 * 主題 in the app: the [store]'s choice, staged on the page until 套用 stores it and leaves. The app's theme reads the
 * same store, so the whole app wears a choice once it is stored. [schemes] are the system's.
 */
@Composable
internal fun ThemeRoute(store: SettingsStore, schemes: RvSchemes, previewPages: List<RvThemePreviewPage>, onBack: () -> Unit) {
    val viewModel: ThemeViewModel = viewModel(factory = ThemeViewModel.factory(store))
    // The page waits for the store, as 設定 does, rather than show a choice the user may not have made.
    val stored = viewModel.stored.collectAsStateWithLifecycle().value ?: return RvSettingsLoading()
    val staged = viewModel.staged.collectAsStateWithLifecycle().value ?: stored
    val failed = viewModel.failed.collectAsStateWithLifecycle().value
    RvRejectHaptic(failed)
    val banner = failed?.let { changeBanner(stringResource(R.string.rv_save_failed), ErrorCode.WriteFailed) { viewModel.set(it, onBack) } }
    RvThemeScreen(stored, staged, { viewModel.stage(stored, it) }, { viewModel.apply(onBack) }, schemes, previewPages, onBack, banner)
}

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
