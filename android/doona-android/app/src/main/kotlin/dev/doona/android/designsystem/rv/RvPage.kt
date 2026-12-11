package dev.doona.android.designsystem.rv

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** Keep the page background until the first read completes; a skeleton would flash on a quick read. */
@Composable
internal fun RvPageLoading() = Box(Modifier.fillMaxSize().background(Rv.colors.page))

/**
 * The one scaffold of every page but 活動: the page scrolls under [RvBar], whose strip blurs it once it moves under the
 * bar. A pushed page ([onBack] adds the back disc) puts [content]'s `titleBlock` modifier on the block that ends with
 * its [RvLargeTitle]; as that block's bottom edge passes under the bar, the 20 sp [title] fades in on the bar beside the
 * disc and the block fades out, hidden where the bar's strip turns solid ([underBar]). A page with a [field] and no
 * [onBack] is a tab home (策略, 連線): 活動's bar ([RvTabBarRow]) at its height
 * ([RvChrome.tabBarTop]), [field] as its search capsule and [actions] after it, and no large title; its content begins
 * with [RvTabHeader]. A page with neither (歡迎, 設定's hero) centres the title on the bar, fading in as the
 * `titleBlock` passes under it. The content starts at the screen's top, so it begins with [RvBarSpacer]. On any other
 * page, [actions] puts round glass buttons
 * ([RvGlassButton]) at the bar's end, on its row and in 48 dp targets, and [field] puts a list page's search field
 * ([RvSearchField]) beside the back disc, in the title's place, as the node picker's bar holds it; either draws in the
 * bar's glass, [field] with the modifier that sizes it to the row. [bottomAction] floats a page's one action (an
 * [RvPrimaryButton]) on the gutter, 16 dp above the inset, or above the keyboard while it is up and leaves the page room
 * ([RvActionRoom]), over [RvActionStrip] (on every page, device audit 2026-11-25 finding 13). The page
 * scrolls only above the action and its strip, so nothing stands under the action, at rest or scrolled, a row cut there
 * fades into the page, and a focused
 * field is brought into view between the bar and the action or the keyboard (LAYOUT-RULES A1-A3). A scroll let go with
 * the large title partly collapsed settles at one end ([rememberRvTitleSettle]). [overlay] draws over the page with its [RvGlass] (the floating nav, a page's
 * floating actions). Without a [bottomAction] the content ends with [end]'s room ([RvPageEndRoom]): the navigation bar's
 * inset (or the keyboard's, while it is up) under a gap, or the floating nav's clearance on a tab home.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun RvScrollPage(
    title: String,
    insets: WindowInsets,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    scroll: ScrollState = rememberScrollState(),
    actions: (@Composable (RvGlass) -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
    overlay: @Composable BoxScope.(RvGlass) -> Unit = {},
    field: (@Composable (RvGlass, Modifier) -> Unit)? = null,
    end: RvPageEnd = RvPageEnd.Inset,
    content: @Composable ColumnScope.(titleBlock: Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val tab = field != null && onBack == null
    val barTop = if (tab) RvChrome.tabBarTop else RvChrome.barTop
    var titleBottom by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val barBottom = with(density) { insets.getTop(this) + rvBarHeight(barTop).roundToPx() }
    val fade = with(density) { RvChrome.collapse.toPx() }
    // 0 while the large title is clear of the bar, 1 once its bottom edge is under it.
    val collapse = { ((barBottom + fade - titleBottom) / fade).coerceIn(0f, 1f) }
    val glass = rememberRvGlass()
    // What stands at the window's foot: the navigation bar, or the keyboard once it rises, which a pushed page's end follows.
    val foot = insets.union(WindowInsets.ime)
    val ime = WindowInsets.ime
    // The keyboard at its full height, from the first frame of its rise to the last of its fall.
    val reach = ime.union(WindowInsets.imeAnimationSource).union(WindowInsets.imeAnimationTarget)
    val acted = bottomAction != null
    val room = remember(density, insets, ime, reach, barBottom, acted) { RvActionRoom(density, insets, ime, reach, barBottom, acted) }
    val floor = remember(room) { { room.floor() } }
    val clear = remember(room) { RvClearOfFoot(barBottom.toFloat(), room::clearFoot) }
    val inner = LocalBringIntoViewSpec.current
    val settle = rememberRvTitleSettle(scroll, barBottom)
    val viewport = rememberRvViewport(scroll)
    Box(modifier.fillMaxSize().onGloballyPositioned { room.place(it.positionInRoot().y, it.size.height) }) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides clear) {
            // With a bottom action the page scrolls only above it (LAYOUT-RULES A1); the page's colour and glass still fill the window.
            val cut = if (acted) Modifier.fadeIntoPage(Rv.colors.page, room::shown) else Modifier
            Column(viewport.modifier.fillMaxSize().rvGlassSource(glass).background(Rv.colors.page).bottomRoom(room::reserve).then(cut).verticalScroll(scroll, flingBehavior = settle)) {
                // The content's own scrolling (a row of chips) brings into view as ever.
                CompositionLocalProvider(
                    LocalRvContentFloor provides floor.takeIf { acted },
                    LocalRvClearPart provides room::clearPart,
                    LocalRvFieldRoom provides room,
                    LocalRvViewport provides viewport,
                    LocalBringIntoViewSpec provides inner,
                ) {
                    content(Modifier.onGloballyPositioned { titleBottom = it.boundsInWindow().bottom.roundToInt() }.then(settle.title).underBar({ titleBottom }, barBottom, collapse))
                }
                // The gap between the last content and the action, whose own room the page keeps outside its scroll.
                if (acted) Spacer(Modifier.height(RvSpace.gutter)) else RvPageEndRoom(end, if (end == RvPageEnd.Inset) foot else insets)
            }
        }
        RvBar(glass, insets, rvShade(scroll), Modifier.align(Alignment.TopStart), barTop, room::headFade) {
            when {
                field == null -> TitleBar(title, onBack, collapse)
                onBack == null -> RvTabBarRow(glass, { field(glass, it) }, actions?.let { { it(glass) } })
                else -> FieldBar(glass, onBack, field)
            }
        }
        // A tab home's buttons are on its bar's row.
        if (!tab) {
            actions?.let {
                // Each disc keeps its 48 dp target, so the gap between targets is the gap between discs less the overhangs.
                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(insets.only(WindowInsetsSides.Top))
                        .rvSafeSides()
                        .padding(top = RvChrome.barTop - RvChrome.touchPad, end = RvSpace.gutter - RvChrome.touchPad),
                    horizontalArrangement = Arrangement.spacedBy(RvChrome.buttonGap - RvChrome.touchPad * 2),
                ) { it(glass) }
            }
        }
        bottomAction?.let {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().placedAt(room::shown)) {
                RvActionStrip(glass, Modifier.matchParentSize())
                Column(Modifier.fillMaxWidth().padding(horizontal = RvSpace.gutter)) {
                    // Measured outside the fade's padding, so the room the page's scroll ends above holds the fade (A1).
                    Column(Modifier.fillMaxWidth().onSizeChanged { size -> room.body = size.height }.padding(top = RvChrome.stripFade)) {
                        it()
                        Spacer(Modifier.height(RvSpace.gutter))
                    }
                    // Over the keyboard while it rides it, else over the navigation bar's inset (A3).
                    Spacer(Modifier.heightPx { room.foot() })
                }
            }
        }
        overlay(glass)
    }
}

/**
 * Where [RvScrollPage]'s bottom action stands and what it leaves the content, in px (LAYOUT-RULES A1-A3). The page's
 * scroll ends at the action's top, its strip's fade included ([reserve]), so no content stands under the action at rest
 * or anywhere else; scrolled to its end, the last content stands the gutter above it, as before. The action rides above
 * the keyboard only while the keyboard at its full height ([reach]) leaves [RvChrome.actionRideRoom] between the bar's
 * bottom ([barBottom]) and the action; otherwise it keeps its place over the navigation bar's inset for the whole of the
 * keyboard's rise and fall, and the scroll ends at the keyboard or at the action's top, whichever is higher. There it
 * shows only as far as the keyboard has left its place ([shown]): not at all behind the whole keyboard, since a landscape
 * keyboard leaves the display cutout's side of the window uncovered.
 */
@Stable
private class RvActionRoom(
    private val density: Density,
    private val insets: WindowInsets,
    private val ime: WindowInsets,
    private val reach: WindowInsets,
    private val barBottom: Int,
    private val acted: Boolean,
) : RvFieldRoom {
    /** The action without what stands under it: its strip's fade, the button and the gutter under the button. */
    var body by mutableIntStateOf(0)
    private var top by mutableFloatStateOf(0f)
    private var height by mutableIntStateOf(0)
    private val gap = with(density) { RvSpace.gutter.toPx() }
    private val ride = with(density) { RvChrome.actionRideRoom.roundToPx() }
    private val solid = with(density) { RvChrome.stripBelow.toPx() }
    private val fade = with(density) { RvChrome.stripFade.toPx() }

    /** The focused text field's pill, 0 with none. */
    private var pill by mutableIntStateOf(0)

    /** The page's top in root px and its height. */
    fun place(top: Float, height: Int) {
        this.top = top
        this.height = height
    }

    private fun nav() = insets.getBottom(density)

    private fun keyboard() = ime.getBottom(density)

    /** Whether the action stands over the keyboard or no keyboard is up; otherwise the keyboard takes its place. */
    fun rides() = reach.getBottom(density).let { full -> full <= nav() || height - full - body - barBottom >= ride }

    /** How much of the action shows, 0 to 1: all of it while it rides, else the share of its place the keyboard has left. */
    fun shown() = if (rides()) 1f else ((body + nav() - keyboard()).toFloat() / body).coerceIn(0f, 1f)

    /** What stands under the action: the keyboard while the action rides it, else the navigation bar's inset. */
    fun foot() = if (rides()) maxOf(nav(), keyboard()) else nav()

    /** The room under the page's scroll: the action, or the keyboard while the action stays behind it; none without an action. */
    fun reserve() = when {
        !acted -> 0
        rides() -> body + foot()
        else -> maxOf(keyboard(), body + nav())
    }

    /**
     * What a field brought into view keeps under it at the scroll's bottom: the gutter above the action, none over the
     * keyboard; without an action, the keyboard's height, which the page's scroll reaches under.
     */
    fun clearFoot() = when {
        !acted -> keyboard().toFloat()
        rides() -> gap
        else -> 0f
    }

    /** Where the content stops being in the clear, in root px ([LocalRvContentFloor]). */
    fun floor() = top + height - reserve() - gap

    /** The part of the scroll's viewport in the clear, in px from its top: [RvClearOfFoot]'s, for [LocalRvClearPart]. */
    fun clearPart() = barBottom.toFloat().let { start -> start..(height - reserve() - clearFoot()).coerceAtLeast(start) }

    override fun around(shown: Float, above: Float): Pair<Float, Float> {
        val spare = (room() - shown).coerceAtLeast(0f)
        // The head first: the top clear of the bar's solid strip, and the pill, [above] it, clear of the strip's fade too.
        val over = maxOf(solid, solid + fade - above).coerceAtMost(spare)
        // Over the action the clear part already ends the gutter above it.
        val under = if (keyboard() <= nav() || (acted && rides())) 0f else (spare - over).coerceAtMost(gap)
        return over to under
    }

    override fun focused(pill: Int) {
        this.pill = pill
    }

    private fun room() = clearPart().let { it.endInclusive - it.start }

    /**
     * How far past its solid part the bar's strip fades, in px: all of [RvChrome.stripFade], or, where the focused
     * field's pill leaves less than that of [clearPart] (a keyboard in landscape), only up to the pill.
     */
    fun headFade(): Float {
        if (pill == 0) return fade
        val spare = room() - pill
        return if (spare < 0f) fade else (spare - solid).coerceIn(0f, fade)
    }
}

/**
 * The part of a [RvScrollPage]'s scroll viewport a request to show something lands in, in px from the viewport's top:
 * under the bar, above the gap over the bottom action or above the keyboard (LAYOUT-RULES A1, A2); null outside one.
 */
internal val LocalRvClearPart = staticCompositionLocalOf<(() -> ClosedFloatingPointRange<Float>)?> { null }

/** Lays the content out [room] px short of the bottom while taking the whole height, so what draws under it fills the page. */
private fun Modifier.bottomRoom(room: () -> Int) = layout { measurable, constraints ->
    val cut = if (constraints.hasBoundedHeight) room().coerceIn(0, constraints.maxHeight) else 0
    val placeable = measurable.measure(constraints.copy(minHeight = (constraints.minHeight - cut).coerceAtLeast(0), maxHeight = constraints.maxHeight - cut))
    layout(placeable.width, placeable.height + cut) { placeable.place(0, 0) }
}

/** Drawn at [alpha], and at 0 not placed: measured and sized as ever, but neither drawn nor touched. */
private fun Modifier.placedAt(alpha: () -> Float) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val shown = alpha()
        if (shown > 0f) placeable.placeWithLayer(0, 0) { this.alpha = shown }
    }
}

/**
 * Fades the last [RvChrome.stripFade] of a scroll into [page] by [shown], as much as the action under it shows, so a row
 * cut there fades out rather than ending at a line. The action's strip starts where the scroll ends, with nothing of the
 * content under it to fade.
 */
private fun Modifier.fadeIntoPage(page: Color, shown: () -> Float) = drawWithCache {
    val top = size.height - RvChrome.stripFade.toPx()
    val fade = Brush.verticalGradient(listOf(page.copy(alpha = 0f), page), top, size.height) // literal: the page's own colour, clear
    onDrawWithContent {
        drawContent()
        drawRect(fade, Offset(0f, top), Size(size.width, size.height - top), alpha = shown())
    }
}

/** A spacer [height] px tall, read at layout, so the keyboard's motion lays it out again without composing. */
private fun Modifier.heightPx(height: () -> Int) = layout { measurable, constraints ->
    val px = height().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
    layout(placeable.width, px) { placeable.place(0, 0) }
}

/**
 * Brings what the page is asked to show (a focused field, a field's cursor as it types, a line revealed) into the part
 * of it in the clear: [top] px down, under the bar, and above the [foot] px at the scroll's bottom, the gutter over the
 * bottom action or the keyboard's. The window resizes for the
 * keyboard rather than panning (`adjustResize`), so the page keeps a cursor clear of it itself; the platform's pan moved
 * the whole page, its bar off the top and the action with it, over a black gap down to the keyboard.
 */
@OptIn(ExperimentalFoundationApi::class)
private class RvClearOfFoot(private val top: Float, private val foot: () -> Float) : BringIntoViewSpec {
    // As the default spec, measured against the clear part's start and end in place of the page's.
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val start = top.coerceAtMost(containerSize)
        val end = (containerSize - foot()).coerceAtLeast(start)
        val leading = offset - start
        val trailing = offset + size - end
        return when {
            leading >= 0 && trailing <= 0 -> 0f
            leading < 0 && trailing > 0 -> 0f
            abs(leading) < abs(trailing) -> leading
            else -> trailing
        }
    }
}

@Composable
internal fun RvLazyTabPage(
    insets: WindowInsets,
    scroll: LazyListState,
    field: @Composable (RvGlass, Modifier) -> Unit,
    overlay: @Composable BoxScope.(RvGlass) -> Unit,
    actions: (@Composable (RvGlass) -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val glass = rememberRvGlass()
    val after = with(LocalDensity.current) { RvChrome.shadeAfter.toPx() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().rvGlassSource(glass).background(Rv.colors.page), state = scroll) {
            content()
            item { RvPageEndRoom(RvPageEnd.Nav, insets) }
        }
        RvBar(glass, insets, { if (scroll.firstVisibleItemIndex > 0) 1f else (scroll.firstVisibleItemScrollOffset / after).coerceAtMost(1f) }, Modifier.align(Alignment.TopStart), RvChrome.tabBarTop) {
            RvTabBarRow(glass, { field(glass, it) }, actions?.let { buttons -> { buttons(glass) } })
        }
        overlay(glass)
    }
}

/**
 * What a page keeps free under its last content, the one end rule of every page, so that scrolled to its end the last
 * line ends above whatever stands at the window's foot: [Inset] on a pushed page, [Nav] on a tab home. A page with a
 * bottom action keeps the action's room instead ([RvScrollPage]).
 */
internal sealed interface RvPageEnd {
    /** [RvSpace.pageEnd] under the last card, then the navigation bar's inset (the gesture handle's strip or three-button bar). */
    data object Inset : RvPageEnd

    /** The floating nav's clearance ([rvNavClearance]): over the inset, the capsule, then [RvChrome.navGap]. */
    data object Nav : RvPageEnd
}

/** [end]'s room at the foot of a page's content, read from [insets]. */
@Composable
internal fun RvPageEndRoom(end: RvPageEnd, insets: WindowInsets) {
    when (end) {
        RvPageEnd.Inset -> {
            Spacer(Modifier.height(RvSpace.pageEnd))
            Spacer(Modifier.windowInsetsBottomHeight(insets))
        }

        RvPageEnd.Nav -> Spacer(Modifier.height(rvNavClearance(insets)))
    }
}

/**
 * [RvScrollPage]'s title block under its bar: it fades out as the bar's title fades in ([collapse]), and it is not drawn
 * above where the bar's strip turns solid ([RvChrome.stripBelow] under [barBottom]), its edge fading over the strip's own
 * fade. The title passes under the bar before its fade ends, and through the glass it would still show beside the back
 * disc (verify F13: DNS scrolled mid-fade). [bottom] is the block's bottom edge in the window.
 */
private fun Modifier.underBar(bottom: () -> Int, barBottom: Int, collapse: () -> Float): Modifier {
    // How far down the block the solid strip reaches, in the block's own px; at most 0 while the block is clear of it.
    fun Density.under(height: Float) = barBottom + RvChrome.stripBelow.toPx() - (bottom() - height)
    return graphicsLayer {
        alpha = 1f - collapse() // literal: the large title shows what the bar has not taken
        // The mask needs its own layer only while it cuts; at rest the title draws as before.
        compositingStrategy = if (under(size.height) > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val cut = under(size.height)
        if (cut > 0f) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), cut, cut + RvChrome.stripFade.toPx()), blendMode = BlendMode.DstIn)
    }
}

/** The bar's title, faded in by [collapse], beside the back disc or centred without one. */
@Composable
private fun TitleBar(title: String, onBack: (() -> Unit)?, collapse: () -> Float) {
    // The page's large title is the heading for a screen reader, and the bar's only repeats it.
    RvText(
        title,
        Rv.type.barTitle,
        Modifier
            .fillMaxWidth()
            .padding(start = if (onBack == null) RvChrome.titleStart - RvSpace.gutter else RvChrome.titleStart, end = RvChrome.titleStart - RvSpace.gutter)
            .graphicsLayer { alpha = collapse() }
            .clearAndSetSemantics {},
        align = if (onBack == null) TextAlign.Center else TextAlign.Start,
    )
    onBack?.let { RvBackDisc(it) }
}

/** The bar of a page with a search [field]: the back disc, then the field to the bar's end, as the node picker's bar. */
@Composable
private fun FieldBar(glass: RvGlass, onBack: () -> Unit, field: @Composable (RvGlass, Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RvBackDisc(onBack)
        Spacer(Modifier.width(RvChrome.controlGap - RvChrome.touchPad))
        field(glass, Modifier.weight(1f).padding(end = RvSpace.gutter - RvChrome.touchPad))
    }
}

/**
 * From the status bar to the bar's controls' bottom, for a bar whose controls sit [top] under it: what the content keeps
 * free above it.
 */
internal fun rvBarHeight(top: Dp = RvChrome.barTop) = top + RvChrome.control

/** The room the status bar and the bar's controls take at the top of the scrolling content, for a bar at [top]. */
@Composable
internal fun RvBarSpacer(insets: WindowInsets, top: Dp = RvChrome.barTop) {
    Column {
        Spacer(Modifier.windowInsetsTopHeight(insets))
        Spacer(Modifier.height(rvBarHeight(top)))
    }
}

/**
 * The head of every large-title page, one layout for all of them (spacing audit 2026-11-23, measured §2, §4): the bar's
 * room, then [RvChrome.largeTitleTop] under the bar's controls an optional [mark] (a node's flag) [RvSpace.markToTitle]
 * over the 32 sp title on the gutter, then [caption] (the page's description, [RvCaption] lines) [RvSpace.noteGap] under
 * the title's line box. An optional [control] row on the page (filter chips, a status chip) sits [RvSpace.controlGap] under
 * that block and [RvSpace.controlGap] over what follows, as Revolut's Analytics sets its chips; without one, the first card
 * or section title follows [RvSpace.headerGap] under the block and adds nothing above itself ([RvSectionTitle]'s `first`).
 * [titleBlock] is the modifier [RvScrollPage] hands its content.
 */
@Composable
internal fun RvPageHeader(
    title: String,
    titleBlock: Modifier,
    insets: WindowInsets,
    mark: (@Composable () -> Unit)? = null,
    caption: (@Composable ColumnScope.() -> Unit)? = null,
    control: (@Composable () -> Unit)? = null,
) {
    RvBarSpacer(insets)
    Spacer(Modifier.height(RvChrome.largeTitleTop))
    mark?.let {
        Box(Modifier.padding(start = RvSpace.gutter, bottom = RvSpace.markToTitle).testTag(RvPart.MARK)) { it() }
    }
    RvText(text = title, style = Rv.type.largeTitle, modifier = titleBlock.padding(horizontal = RvSpace.gutter).testTag(RvPart.TITLE).semantics { heading() })
    caption?.let {
        Column(
            Modifier.padding(start = RvSpace.gutter, top = RvSpace.noteGap, end = RvSpace.gutter).testTag(RvPart.CAPTION),
            verticalArrangement = Arrangement.spacedBy(RvSpace.tight),
            content = it,
        )
    }
    if (control != null) RvControlRow(control) else Spacer(Modifier.height(RvSpace.headerGap))
}

/**
 * [RvPageHeader]'s skeleton for a page whose title is its data (a node's name): the bar's room, the [mark]'s disc where
 * the header sets a mark, the title's bar ([title]'s kind) on the large title's line and, with a [caption] of that kind, the caption's bar
 * under it, in the header's gaps, under one shimmer. A page whose header has a control row draws no skeleton for it: the
 * row is there only for some of its data (a node's status chips).
 */
@Composable
internal fun RvSkeletonPageHeader(insets: WindowInsets, mark: Dp? = null, title: RvSkeletonText = RvSkeletonText.Words, caption: RvSkeletonText? = RvSkeletonText.Words) {
    RvBarSpacer(insets)
    Spacer(Modifier.height(RvChrome.largeTitleTop))
    Column(Modifier.rvShimmer()) {
        mark?.let { Box(Modifier.padding(start = RvSpace.gutter, bottom = RvSpace.markToTitle)) { RvSkeletonDisc(it) } }
        RvSkeletonLine(Rv.type.largeTitle, RvSkeletonSize.TITLE, Modifier.padding(horizontal = RvSpace.gutter), title)
        caption?.let { RvSkeletonLine(Rv.type.rowSub, RvSkeletonSize.CAPTION, Modifier.padding(start = RvSpace.gutter, top = RvSpace.noteGap, end = RvSpace.gutter), it) }
    }
    Spacer(Modifier.height(RvSpace.headerGap))
}

/**
 * A control row on the page (filter chips, a status chip, a list's search and order), on the gutter with
 * [RvSpace.controlGap] above and below it wherever it stands, under a page's title or between two cards (策略 全域's
 * order between its mode card and its node list), as Revolut's Analytics sets its chips between its title and its
 * first card: one value (the owner, 2026-11-25).
 */
@Composable
internal fun RvControlRow(control: @Composable () -> Unit) {
    Spacer(Modifier.height(RvSpace.controlGap))
    Box(Modifier.padding(horizontal = RvSpace.gutter).testTag(RvPart.CONTROL)) { control() }
    Spacer(Modifier.height(RvSpace.controlGap))
}

/**
 * The head of a tab home (策略, 連線), which has no large title, as Revolut's tabs have none (revolut-ux3 §5): the
 * bar's room ([RvChrome.tabBarTop]); the bar's search capsule is the head's first control. An optional [control] row
 * (the tab's chips) stacks [RvSpace.controlToControl] under it, a control of the whole tab; then an optional [caption]
 * ([RvCaption] lines, what the list holds) as the list's own header, [RvSpace.sectionAbove] under the last control and
 * [RvSpace.sectionBelow] over the card it counts, as a section title sits (owner, 2026-12-01, variant B). With no
 * caption the first block sits [RvSpace.controlGap] under the last control, as on every page.
 */
@Composable
internal fun RvTabHeader(insets: WindowInsets, caption: (@Composable ColumnScope.() -> Unit)? = null, control: (@Composable () -> Unit)? = null) {
    RvBarSpacer(insets, RvChrome.tabBarTop)
    control?.let {
        Spacer(Modifier.height(RvSpace.controlToControl))
        Box(Modifier.padding(horizontal = RvSpace.gutter).testTag(RvPart.CONTROL)) { it() }
    }
    if (caption == null) {
        Spacer(Modifier.height(RvSpace.controlGap))
        return
    }
    Spacer(Modifier.height(RvSpace.sectionAbove))
    Column(Modifier.padding(horizontal = RvSpace.gutter).testTag(RvPart.CAPTION), verticalArrangement = Arrangement.spacedBy(RvSpace.tight), content = caption)
    Spacer(Modifier.height(RvSpace.sectionBelow))
}

/**
 * An in-page search field ([field], given the modifier that sizes and tags it) over the list it searches: a control of
 * the page, [RvSpace.controlGap] under what is above it and over the list under it, as every control row sits.
 */
@Composable
internal fun RvSearchSlot(field: @Composable (Modifier) -> Unit) {
    Spacer(Modifier.height(RvSpace.controlGap))
    field(Modifier.fillMaxWidth().testTag(RvPart.SEARCH))
    Spacer(Modifier.height(RvSpace.controlGap))
}

/** A pushed page's large title alone: [RvPageHeader] with no caption and no control. */
@Composable
internal fun RvLargeTitle(text: String, titleBlock: Modifier, insets: WindowInsets) = RvPageHeader(text, titleBlock, insets)

/**
 * A caption in secondary text at the row subtitle's step: by default a page header's caption, after an optional 16 dp
 * [icon] in the same colour. It wraps to every line it needs and the header grows with it, so a long caption (a
 * revision's base, a translation) is never cut at one line (owner, 2026-11-25, q-a11y-caption). With [lines] other than
 * one it is a hero's line under its centred large title (歡迎's): centred in the cards' text column and taking up to
 * [lines] lines. A hero's line has no icon: one given both is an error.
 */
@Composable
internal fun RvCaption(text: String, @DrawableRes icon: Int? = null, lines: Int = 1) {
    require(lines == 1 || icon == null) { "a caption of $lines lines is a hero's line, which takes no icon" }
    val color = Rv.colors.textSecondary
    when {
        lines != 1 -> RvText(text, Rv.type.rowSub, Modifier.padding(horizontal = RvSpace.gutter + RvSpace.rowPadding), color = color, align = TextAlign.Center, maxLines = lines)
        icon == null -> RvText(text, Rv.type.rowSub, color = color, maxLines = Int.MAX_VALUE)
        else -> RvInline(icon, text, color, Rv.type.rowSub, maxLines = Int.MAX_VALUE)
    }
}
