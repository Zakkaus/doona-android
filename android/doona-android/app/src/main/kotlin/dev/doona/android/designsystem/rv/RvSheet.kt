package dev.doona.android.designsystem.rv

import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import dev.doona.android.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Revolut's modal sheet (measured §2): 8 dp in from the screen's sides and 10 dp above its bottom edge, about 41 dp round,
 * a 47 x 5 dp handle, over a scrim of black at 80 %. Inside, the head that never scrolls: the title 20 dp under the
 * handle and, where the sheet has one, its switch [titleToControl] under the title. The body scrolls under the head,
 * clipped [titleToBody] under it: its words first, a block (card, field, list) [blockGap] under the words or
 * [headToBlock] more under the head, the actions 24 dp under the body; at least 10 dp under the last action, more over a
 * taller system bar. Its parts sit on the lines every page uses: buttons and fields on the page's edge line, 16 dp from
 * the screen ([edge] in from the sheet's side), so the primary button is a page's 380 dp; the title and body on the
 * card-content line, 32 dp in.
 */
internal object RvSheetSize {
    val inset = 8.dp
    val bottom = 10.dp
    val radius = 41.dp
    val handleWidth = 47.dp
    val handleHeight = 5.dp
    val handleTop = 8.dp
    val titleTop = 20.dp
    val titleToBody = RvSpace.noteGap
    val titleToControl = RvSpace.gutter
    val bodyToActions = RvSpace.chartGap

    /** Between the body's words and a block under them (a card, a field, a list). */
    val blockGap = RvSpace.gutter

    /** What a block that opens the body adds to [titleToBody]: as far under the head as under the words. */
    val headToBlock = blockGap - titleToBody

    /**
     * What a body whose first row has a text action adds under the clip line, so the action's target, which reaches past
     * its line, is whole at rest: that row then stands [RvSpace.controlGap] under the head.
     */
    val actionRoom = RvSpace.controlGap - blockGap

    /** Between the primary button and the secondary pill under it: two controls stacked, as a list's search and order. */
    val actionGap = RvSpace.controlStack
    val lastPad = bottom

    /** From the sheet's side to the page's edge line: the gutter less the sheet's own inset. */
    val edge = RvSpace.gutter - inset
}

/**
 * What a sheet pins above its body: its [title] (held whole unless it names something: [keepWords] as [RvText]'s) and
 * the [control] that belongs to the head, such as a segmented switch between the sheet's forms; [words] the switch
 * changes stand over it, as a body's words do under a title. [actionFirst] when the body's first row has a text action
 * ([RvSheetSize.actionRoom]). [foot] is pinned under the scrolling body, over the card's bottom edge and the keyboard.
 * Every sheet has one.
 */
internal class RvSheetHead(
    val title: String,
    val keepWords: Boolean = true,
    val control: (@Composable () -> Unit)? = null,
    val words: String? = null,
    val actionFirst: Boolean = false,
    val foot: (@Composable ColumnScope.() -> Unit)? = null,
)

/**
 * A modal sheet while [visible]: its own window, so a screen reader stays inside it, with the scrim drawn here (the
 * platform's dim is off). It rises in [RvMotion.MENU_MS] and falls in [RvMotion.MENU_OUT_MS] (the menu's measured
 * timings; Revolut's sheet was not timed); closed while it rises, it falls back from where it got to. Back, a tap on
 * the scrim, or a drag down past [RvMotion.SHEET_DISMISS_SHARE] or let go faster than [RvMotion.sheetFling] calls
 * [onDismiss]; the system's predictive back moves it down with the gesture ([rvOverlayBack]). [onGone] runs once a
 * close has settled and the window is gone. [head] stays put while [content], the body, scrolls under it; [label] names
 * the pane for a screen reader, the title unless the title is a name (a node's QR code). While [held], no drag or back
 * gesture moves it and the scrim is off: its caller is writing and ignores [onDismiss], so the card must not leave.
 */
@Composable
internal fun RvSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    head: RvSheetHead,
    onGone: (() -> Unit)? = null,
    label: String = head.title,
    hideFromRecents: Boolean = false,
    held: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    val settled = rvSettledClosed(shown)
    onGone?.let { RvGone(visible, settled, it) }
    if (settled) return
    val motion = Rv.motion
    if (hideFromRecents && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RvHideFromRecents()
    val secure = if (hideFromRecents && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(securePolicy = secure, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        val progress by rememberTransition(shown, label = "sheet").animateFloat(
            transitionSpec = { if (targetState) motion.tween(RvMotion.MENU_MS, RvMotion.Decelerate) else motion.tween(RvMotion.MENU_OUT_MS, RvMotion.Accelerate) },
            label = "open",
        ) { if (it) 1f else 0f }
        // A cancelled gesture lands the card back in place as a let-go drag does.
        val back = rvOverlayBack(visible && !held, onDismiss, motion.spatial(RvSpring.Default))
        // Falling, it still shows its last words but takes no touch: its question has gone.
        Box(Modifier.rvNoTouch(!visible)) { RvSheetLayout({ progress * (1f - back()) }, onDismiss, head, visible, label, held, content) }
    }
}

/**
 * Whether an overlay of [shown] (a sheet, a menu) is closed and its close has run out, so its window can go. Both ends
 * false is not enough: closed while it still comes in, the transition is on its way back from where it got to.
 */
internal fun rvSettledClosed(shown: MutableTransitionState<Boolean>): Boolean = !shown.targetState && shown.isIdle

/** Runs [onGone] once each time a sheet that was [visible] has [settled] closed. */
@Composable
private fun RvGone(visible: Boolean, settled: Boolean, onGone: () -> Unit) {
    // A plain holder, set while it is open: read only by the effect below, which a change of [settled] starts.
    val opened = remember { booleanArrayOf(false) }
    if (visible) opened[0] = true
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(settled) {
        if (settled && opened[0]) {
            opened[0] = false
            gone()
        }
    }
}

/**
 * The system's predictive back in an overlay's own window ([RvSheet]'s dialog, [RvMenu]'s popup; each window has its
 * own back dispatcher, so the page under it never hears of it), while [enabled]: how far the gesture has gone, 0 to 1,
 * which the overlay takes off its own progress. The finger drives it frame by frame with animations off too (owner
 * item a11y-pull). Completed, it calls [onDismiss] once and the overlay's close carries on from where the gesture left
 * it; cancelled, it runs back to 0 by [cancel]. A back key is a gesture with no progress: it only dismisses. While
 * the keyboard is up, back only puts the keyboard away, as it does on a page: the overlay and what was typed in it stay.
 */
@Composable
internal fun rvOverlayBack(enabled: Boolean, onDismiss: () -> Unit, cancel: AnimationSpec<Float>): () -> Float {
    val gone = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val typing by rememberUpdatedState(WindowInsets.ime.getBottom(LocalDensity.current) > 0)
    val keyboard = LocalSoftwareKeyboardController.current
    // Opened again while it leaves after a gesture, it comes back all the way, not to where the gesture left it.
    LaunchedEffect(enabled) { if (enabled && gone.value > 0f) gone.animateTo(0f, cancel) }
    PredictiveBackHandler(enabled) { events ->
        if (typing) {
            // The gesture does not move the overlay; completed, it hides the keyboard, and a cancelled one does nothing.
            events.collect {}
            keyboard?.hide()
            return@PredictiveBackHandler
        }
        try {
            events.collect { gone.snapTo(it.progress) }
        } catch (e: CancellationException) {
            scope.launch { gone.animateTo(0f, cancel) }
            throw e
        }
        onDismiss()
    }
    return { gone.value }
}

/**
 * The sheet's scrim and its card at the bottom, [progress] of the way in (0 under the screen's edge, 1 in place); a tap
 * on the scrim calls [onDismiss]. The card follows a drag down and the scrim lightens with it, as far as the card has
 * gone of its height; let go, it springs ([RvSpring.Default]) from the finger's speed back into place, or, dismissed, on
 * down out of sight as its close runs, and back into place if it is [open] again meanwhile. [RvSheet] draws it in its
 * window; a golden draws it over the page at 1.
 */
@Composable
internal fun RvSheetLayout(
    progress: () -> Float,
    onDismiss: () -> Unit,
    head: RvSheetHead,
    open: Boolean = true,
    label: String = head.title,
    held: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    var drag by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    val motion = Rv.motion
    val scope = rememberCoroutineScope()
    // The way out after a let-go dismissal: opened again on its way, it springs back into place from where it got to.
    val away = remember { arrayOfNulls<Job>(1) }
    LaunchedEffect(open) {
        if (!open || drag == 0f) return@LaunchedEffect
        away[0]?.cancel()
        animate(drag, 0f, 0f, motion.spatial(RvSpring.Default, RvMotion.REST_PX)) { value, _ -> drag = value.coerceAtLeast(0f) }
    }
    val fling = with(density) { RvMotion.sheetFling.toPx() }
    val bottom = with(density) { RvSheetSize.bottom.toPx() }
    // A sheet taller than the window keeps clear of the status bar, as far from it as from the screen's bottom edge.
    val top = with(density) { (LocalFrameInsets.current ?: WindowInsets.systemBars).getTop(this).toDp() } + RvSheetSize.bottom
    // Over the keyboard, as far from it as from the screen's bottom edge: the field typed into and the save stay in sight.
    val keyboard = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    val drags = rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) }
    // What the scrim does is close the sheet, whatever the sheet is about: it must not read as its title (S2).
    val dismiss = stringResource(R.string.ui_dismiss)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress() * (1f - if (height > 0f) (drag / height).coerceAtMost(1f) else 0f) }
                .background(Rv.colors.sheetScrim)
                // A tap outside the card, or a screen reader's click on the scrim, dismisses the sheet; a keyboard or a
                // D-pad never stops here, so Tab starts on the sheet's own controls and back closes it. The
                // scrim is the one clickable of the library without the focus outline (q-a11y-focus): it takes no focus.
                .focusProperties { canFocus = false }
                .clickable(interactionSource = null, indication = null, enabled = !held, onClickLabel = dismiss, role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = dismiss },
        )
        RvSheetPanel(
            head,
            Modifier
                .align(Alignment.BottomCenter)
                .rvSafeSides()
                .padding(start = RvSheetSize.inset, top = top, end = RvSheetSize.inset, bottom = RvSheetSize.bottom + keyboard)
                .graphicsLayer {
                    height = size.height
                    translationY = drag + (1f - progress()) * (size.height + bottom)
                }
                .draggable(
                    drags,
                    Orientation.Vertical,
                    enabled = !held,
                    onDragStopped = { velocity ->
                        if (rvSheetAway(drag, height, velocity, fling)) {
                            onDismiss()
                            // It goes on down out of sight at the finger's speed while the close runs, never from rest.
                            away[0] = scope.launch {
                                animate(drag, height + bottom, velocity.coerceAtLeast(0f), motion.spatial(RvSpring.Default, RvMotion.REST_PX)) { value, _ -> drag = value }
                            }
                        } else {
                            // The card goes no higher than its place: a flick up lands it there, never past.
                            animate(drag, 0f, rvSheetReturn(drag, velocity), motion.spatial(RvSpring.Default, RvMotion.REST_PX)) { value, _ -> drag = value.coerceAtLeast(0f) }
                        }
                    },
                )
                .semantics { paneTitle = label },
            content,
        )
    }
}

/**
 * Whether a sheet let go [drag] px below its place, [height] px tall, at [velocity] px a second (down positive), is
 * dismissed: flung down faster than [fling], or past [RvMotion.SHEET_DISMISS_SHARE] of its height unless flung back up.
 */
internal fun rvSheetAway(drag: Float, height: Float, velocity: Float, fling: Float): Boolean =
    velocity > fling || (drag > height * RvMotion.SHEET_DISMISS_SHARE && velocity > -fling)

/** The speed a sheet let go [drag] px below its place springs back with: the finger's, unless it is at its place already. */
internal fun rvSheetReturn(drag: Float, velocity: Float): Float = if (drag > 0f) velocity else 0f

/**
 * The sheet's card: the card's fill, its rim in dark ([RvColors.cardRim] in 純黑), the handle and [head], which never scroll, and [content] on the
 * page's edge line under them. Content taller than the window scrolls under the head and is clipped
 * [RvSheetSize.titleToBody] under it, so nothing it brings into view (a field with an error) sits in the card's round
 * top corner; content that fits does not scroll, so a drag on it moves the sheet. A
 * [RvSheetHead.foot] stays under the scrolling content, which gives way to it: while more of the list is
 * below, it runs on under the foot's top edge and blurs and fades into the card there, as under a page's action.
 */
@Composable
internal fun RvSheetPanel(head: RvSheetHead, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = Rv.colors
    val shape = RoundedCornerShape(RvSheetSize.radius)
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val density = LocalDensity.current
    // The last action keeps 10 dp to the card's edge, as the card keeps to the screen's, and as much over a system bar
    // taller than the sheet's own 10 dp;
    // the keyboard, which the card then sits over, covers the bar as it rises.
    val bar = with(density) { (insets.getBottom(this) - WindowInsets.ime.getBottom(this)).coerceAtLeast(0).toDp() }
    val last = maxOf(RvSheetSize.lastPad, bar - RvSheetSize.bottom + RvSheetSize.lastPad)
    val rim = (colors.cardRim ?: colors.raisedRim)?.let { Modifier.border(RvChrome.ring, it, shape) } ?: Modifier
    Column(modifier.fillMaxWidth().clip(shape).background(colors.card).then(rim).padding(horizontal = RvSheetSize.edge)) {
        Spacer(Modifier.height(RvSheetSize.handleTop))
        Box(Modifier.align(Alignment.CenterHorizontally).size(RvSheetSize.handleWidth, RvSheetSize.handleHeight).clip(CircleShape).background(colors.track))
        SheetHead(head)
        // Scrolling only on overflow: an enabled scroll takes the drag even with nothing to scroll, which would leave a
        // sheet that fits no way to be dragged down. The gap under the head sits outside the scroll, so its clip runs
        // there; the last gap sits inside, whose clip would otherwise cut the shadow the last button casts into it.
        val scroll = rememberScrollState()
        val glass = rememberRvGlass()
        val tint = remember(colors.card) { RvGlassTint(colors.card.copy(alpha = RvAlpha.BAR_GLASS), colors.card.copy(alpha = RvAlpha.GLASS_SOLID)) }
        // The list runs under the foot as far as the foot's own gap and fades there. The glass lets a little through, so
        // the fade ends in the card's own colour, over the line the list is clipped at.
        val fade = RvSheetSize.bodyToActions
        val ends = listOf(colors.card.copy(alpha = 0f), colors.card) // literal: the gradient's transparent end
        val overlap = if (head.foot == null) RvSpace.none else fade
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(top = RvSheetSize.titleToBody)
                .underNext(overlap)
                .then(if (head.foot != null && scroll.maxValue > 0) Modifier.rvGlassSource(glass) else Modifier)
                .verticalScroll(scroll, enabled = scroll.maxValue > 0)
                .padding(top = if (head.actionFirst) RvSheetSize.actionRoom else RvSpace.none, bottom = if (head.foot == null) last else overlap),
            content = content,
        )
        head.foot?.let {
            val after = with(density) { RvChrome.shadeAfter.toPx() }
            val below = { ((scroll.maxValue - scroll.value) / after).coerceIn(0f, 1f) }
            val more by remember { derivedStateOf { scroll.value < scroll.maxValue } }
            Box(Modifier.fillMaxWidth()) {
                if (more) Box(Modifier.matchParentSize().fadeInTop(fade, below).rvGlass(glass, RectangleShape, tint).background(Brush.verticalGradient(ends, endY = with(density) { fade.toPx() })))
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(RvSheetSize.bodyToActions))
                    Column(Modifier.fillMaxWidth().padding(bottom = last), content = it)
                }
            }
        }
    }
}

/** This element, [by] shorter than it measures: what follows it in a column stands over its last [by]. */
private fun Modifier.underNext(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.copy(maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + extra else constraints.maxHeight))
    layout(placeable.width, (placeable.height - extra).coerceAtLeast(0)) { placeable.place(0, 0) }
}

/**
 * A question before something that cannot be taken back or needs the user's yes: [title] in the head, with the head's
 * [control] if it has one, then an optional [body], an optional [extra] (stat rows, a field), then [confirm] as the
 * primary button and [dismiss] as the neutral secondary pill under it, as a card's notice sets its action: no action of
 * the sheet is a coloured text link (the owner, 2026-11-23). [titleKeepWords] and [bodyKeepWords] false for a title or
 * body that quotes a name or an address ([RvText]'s `keepWords`: 刪除「香港 01」?). Back and a tap above the sheet run
 * [onDismissRequest], by default [onDismiss]; a question whose secondary pill means no, while closing it means not yet,
 * passes its own. While it closes it keeps the words it last showed open: what it asked about may already be gone (a
 * deleted subscription). [onGone] as [RvSheet]'s. [pinBody] holds [body] in the head over [control], for a sheet whose
 * switch changes those words. [actionFirst] as [RvSheetHead]'s. [hint], why [confirm] is off, stands over the two buttons
 * ([RvActionHint]); [pinActions] pins them at the sheet's foot, while [extra] scrolls above. [hideFromRecents] as [RvSheet]'s.
 * [confirmBusy] while what [confirm] started runs ([RvPrimaryButton]'s `busy`).
 */
@Composable
internal fun RvConfirmSheet(
    visible: Boolean,
    title: String,
    body: String?,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    titleKeepWords: Boolean = true,
    bodyKeepWords: Boolean = true,
    onDismissRequest: () -> Unit = onDismiss,
    onGone: (() -> Unit)? = null,
    control: (@Composable () -> Unit)? = null,
    pinBody: Boolean = false,
    actionFirst: Boolean = false,
    pinActions: Boolean = false,
    hint: String? = null,
    hideFromRecents: Boolean = false,
    confirmBusy: Boolean = false,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val words = remember { ShownWords(title, body) }
    if (visible) {
        words.title = title
        words.body = body
    }
    val buttons: @Composable ColumnScope.() -> Unit = {
        RvActionHint(hint)
        RvConfirmButtons(confirm, dismiss, onConfirm, onDismiss, confirmEnabled, confirmBusy)
    }
    val foot = buttons.takeIf { pinActions }
    RvSheet(visible, onDismissRequest, RvSheetHead(words.title, titleKeepWords, control, words.body.takeIf { pinBody }, actionFirst, foot), onGone, hideFromRecents = hideFromRecents) {
        RvSheetBody(words.body.takeIf { !pinBody }, bodyKeepWords, extra, buttons.takeIf { !pinActions })
    }
}

/** The [title] and [body] an [RvConfirmSheet] last showed open; plain fields, as the sheet's own composition sets them. */
private class ShownWords(var title: String, var body: String?)

/**
 * A sheet's body, the one skeleton every sheet fills under its head: the optional [body] words, the optional [block]
 * (a card, a field, a list) [RvSheetSize.blockGap] under them or under the head, and the optional [actions]
 * [RvSheetSize.bodyToActions] under what is above them.
 */
@Composable
internal fun ColumnScope.RvSheetBody(
    body: String?,
    bodyKeepWords: Boolean = true,
    block: (@Composable ColumnScope.() -> Unit)? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    body?.let { SheetWords(it, bodyKeepWords) }
    block?.let {
        Spacer(Modifier.height(if (body != null) RvSheetSize.blockGap else RvSheetSize.headToBlock))
        it()
    }
    actions?.let {
        Spacer(Modifier.height(RvSheetSize.bodyToActions))
        it()
    }
}

/** What [RvConfirmSheet] shows under its head; [hint] stands over the two buttons, as there. */
@Composable
internal fun ColumnScope.RvConfirmContent(
    body: String?,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    bodyKeepWords: Boolean = true,
    confirmBusy: Boolean = false,
    dismissEnabled: Boolean = true,
    hint: String? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    RvSheetBody(body, bodyKeepWords, extra) {
        RvActionHint(hint)
        RvConfirmButtons(confirm, dismiss, onConfirm, onDismiss, confirmEnabled, confirmBusy, dismissEnabled)
    }
}

/** [confirm] as the primary button and [dismiss] under it. */
@Composable
private fun ColumnScope.RvConfirmButtons(
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean,
    confirmBusy: Boolean = false,
    dismissEnabled: Boolean = true,
) {
    // The yes to what cannot be taken back (a delete, a removal) is felt as well as seen.
    val haptic = LocalHapticFeedback.current
    val yes: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        onConfirm()
    }
    RvPrimaryButton(confirm, yes, enabled = confirmEnabled, busy = confirmBusy)
    Spacer(Modifier.height(RvSheetSize.actionGap))
    // As tall as the primary over it, as [RvButtonPair] sets the two.
    RvSecondaryButton(dismiss, onDismiss, enabled = dismissEnabled, height = RvControlSize.primary, labelStyle = Rv.type.button)
}

/**
 * Something to read with one way out: [title], [body], then [done] as the primary button, which closes it as back or
 * the scrim does ([onDismiss]).
 */
@Composable
internal fun RvInfoSheet(visible: Boolean, title: String, body: String, done: String, onDismiss: () -> Unit) {
    RvSheet(visible, onDismiss, RvSheetHead(title)) { RvInfoContent(body, done, onDismiss) }
}

/** What [RvInfoSheet] shows under its head: [RvConfirmContent]'s words and its primary button alone. */
@Composable
internal fun ColumnScope.RvInfoContent(body: String, done: String, onDone: () -> Unit) {
    RvSheetBody(body) { RvPrimaryButton(done, onDone) }
}

/**
 * The head's title [RvSheetSize.titleTop] under the handle on the card-content line, and its control
 * [RvSheetSize.titleToControl] under the title on the page's edge line.
 */
@Composable
private fun SheetHead(head: RvSheetHead) {
    Spacer(Modifier.height(RvSheetSize.titleTop))
    // The words on the card-content line, as a card's rows set theirs.
    RvText(head.title, Rv.type.section, Modifier.padding(horizontal = RvSpace.rowPadding).semantics { heading() }, maxLines = TITLE_LINES, keepWords = head.keepWords)
    head.words?.let {
        Spacer(Modifier.height(RvSheetSize.titleToBody))
        SheetWords(it, keepWords = true)
    }
    head.control?.let {
        Spacer(Modifier.height(if (head.words != null) RvSheetSize.blockGap else RvSheetSize.titleToControl))
        it()
    }
}

/** A sheet's words, on the card-content line: every line they need, as a body taller than the window scrolls. */
@Composable
private fun SheetWords(text: String, keepWords: Boolean) {
    RvText(text, Rv.type.rowSub, Modifier.padding(horizontal = RvSpace.rowPadding), color = Rv.colors.textSecondary, maxLines = Int.MAX_VALUE, keepWords = keepWords)
}

private const val TITLE_LINES = 2
