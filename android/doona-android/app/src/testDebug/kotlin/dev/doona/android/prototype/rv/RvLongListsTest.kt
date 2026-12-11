package dev.doona.android.prototype.rv

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.doona.android.designsystem.rv.LocalRvShown
import dev.doona.android.designsystem.rv.LocalRvViewport
import dev.doona.android.designsystem.rv.RvItemRow
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvMotion
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rememberRvRowWindow
import dev.doona.android.designsystem.rv.rememberRvViewport
import dev.doona.android.designsystem.rv.rvRowsTop
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.designsystem.rv.rvWindowedStack
import dev.doona.android.feature.model.RvGroupKind
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvNode
import dev.doona.android.feature.model.RvNodeGroup
import dev.doona.android.feature.model.RvNodeSort
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.model.RvPolicyRule
import dev.doona.android.feature.model.RvRuleEnd
import dev.doona.android.feature.model.RvRuleMatch
import dev.doona.android.feature.nodes.RvNodePicker
import dev.doona.android.feature.nodes.RvNodePickerPage
import dev.doona.android.feature.nodes.ui.RvApplyTo
import dev.doona.android.feature.nodes.ui.RvNodeGroups
import dev.doona.android.feature.policies.RvApplyChoice
import dev.doona.android.feature.policies.RvGroupActions
import dev.doona.android.feature.policies.RvGroupContent
import dev.doona.android.feature.policies.RvGroupPage
import dev.doona.android.feature.policies.RvRulesPage
import dev.doona.android.feature.policies.RvRulesRoutes
import dev.doona.android.prototype.rv.data.RvData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Lists of hundreds of rows ([dev.doona.android.designsystem.rv.RvRowWindow]): only the rows near what shows are
 * composed, wherever the page is scrolled, after a search, 查看全部 and a drag, and the window is never left bare; the page comes
 * back where it was, and what shows does not move when the rows above it turn out taller than taken for.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvLongListsTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun aPickerComposesTheRowsNearWhatShows() {
        compose.rvContent(dark = false) { Picker(NODES) }
        assertNear("at the top")
        scrollBy(FAR_PX)
        assertNear("far down")
        assertTrue("it has scrolled", shown().first() > 100)
        scrollBy(-FAR_PX)
        assertNear("back at the top")
        assertEquals(0, shown().first())
    }

    @Test
    fun aPickersSearchComposesTheRowsNearWhatShows() {
        compose.rvContent(dark = false) { Picker(NODES) }
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        field.performTextInput("N 4")
        assertNear("searched")
        assertEquals((400..499).toList().take(shown().size), shown())
        field.performTextInput("49")
        assertEquals("every match is listed", listOf(449), rows().keys.toList())
        field.performTextClearance()
        assertNear("the search cleared")
        assertEquals((0..99).toList().take(shown().size), shown())
    }

    @Test
    fun aPickerComposedAheadTakesItsRowsOneAFrame() {
        compose.mainClock.autoAdvance = false
        compose.rvContent(dark = false) { CompositionLocalProvider(LocalRvShown provides { false }) { Picker(NODES) } }
        val counts = List(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            rows().size
        }
        assertTrue("no frame takes in more than one: $counts", counts.zipWithNext().all { (a, b) -> b - a in 0..1 })
        assertEquals("they come in from the first", (0 until counts.last()).toList(), rows().keys.toList())
        assertTrue("and stop past the window: $counts", counts.last() in 12..LIMIT && counts[counts.size - 10] == counts.last())
    }

    @Test
    fun aShortListIsWhole() {
        compose.rvContent(dark = false) { Picker(NODES.take(SHORT)) }
        assertEquals((0 until SHORT).toList(), rows().keys.toList())
    }

    @Test
    fun aGroupComposesTheRowsNearWhatShowsAndComesBackWhereItWas() {
        var open by mutableStateOf(true)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RvTheme(rvSystemScheme(false), false) {
                val holder = rememberSaveableStateHolder()
                if (open) holder.SaveableStateProvider(1) { Group(NODES) } else Box(Modifier.fillMaxSize())
            }
        }
        assertNear("at the top")
        scrollBy(FAR_PX)
        assertNear("far down")
        val before = places()
        compose.rvChange { open = false }
        compose.waitForIdle()
        compose.rvChange { open = true }
        assertEquals("back from a page over it", before, places())
        assertNear("back from a page over it")
        restoration.emulateSavedInstanceStateRestore()
        assertEquals("after the process ended", before, places())
    }

    @Test
    fun seeAllComposesTheRowsNearWhatShows() {
        compose.rvContent(dark = false) {
            RvNodePickerPage(NODES, RvData.subscriptions, NODES[0].id, RvNodeSort.Latency, {}, {}, {}, {}, {}, RvData.nowEpochMs, onAddNode = null)
        }
        assertEquals(8, rows().size)
        compose.onNode(hasText("500", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).performScrollTo().performClick()
        assertNear("every node listed")
        scrollBy(FAR_PX)
        assertNear("far down")
        assertTrue("it has scrolled", shown().first() > 100)
    }

    @Test
    fun theRulesComposeTheRowsNearWhatShows() {
        compose.rvContent(dark = false) { RvRulesPage(RULES, emptyList(), false, {}) }
        assertNear("at the top")
        scrollBy(FAR_PX)
        assertNear("far down")
        assertTrue("it has scrolled", shown().first() > 100)
    }

    @Test
    fun aRuleIsDraggedPastTheRowsComposedAtFirst() {
        val rules = mutableStateListOf<RvPolicyRule>().apply { addAll(RULES) }
        val moves = mutableListOf<Pair<Int, Int>>()
        compose.rvContent(dark = false) {
            RvRulesPage(
                rules,
                emptyList(),
                true,
                {},
                RvRulesRoutes(move = { from, to ->
                    moves += from to to
                    rules.add(to, rules.removeAt(from))
                }),
            )
        }
        compose.mainClock.autoAdvance = false
        val start = rows().getValue(1).center
        val foot = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        compose.onRoot().performTouchInput { down(start) }
        compose.mainClock.advanceTimeBy(RvMotion.LONG_PRESS_MS + 100L)
        compose.onRoot().performTouchInput { repeat(20) { moveTo(Offset(start.x, start.y + (foot - EDGE_PX - start.y) * (it + 1) / 20), delayMillis = 16) } }
        compose.mainClock.advanceTimeBy(HELD_MS)
        val held = rows().getValue(1)
        assertTrue("the rule stays under the finger: $held", held.top < foot && held.bottom > foot - EDGE_PX * 4)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(RvMotion.MOVE_MS * 3L)
        compose.mainClock.autoAdvance = true
        val (from, to) = moves.single()
        assertEquals(1, from)
        assertTrue("it lands past what was composed at first: $to", to > LIMIT)
        assertTrue("and shows where it landed", "N 001" in text(1) && rows().getValue(1).let { it.top > 0f && it.bottom < foot })
        assertEquals("between its new neighbours", listOf(to, 1, to + 1), listOf(to, 1, to + 1).sortedBy { rows().getValue(it).top })
        assertNear("after the drop", ordered = false)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aFocusedRowStaysWhileThePageScrolls() {
        compose.rvContent(dark = false) {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            Picker(NODES)
        }
        val row = compose.onAllNodes(hasText("N 003", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus)).onFirst()
        row.performSemanticsAction(SemanticsActions.RequestFocus)
        scrollBy(FAR_PX)
        assertEquals("it is still there, and focused", true, row.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused))
    }

    @Test
    fun whatShowsStaysWhenTheRowsAboveAreTallerThanTakenFor() {
        val scroll = ScrollState(FAR_PX)
        var items by mutableStateOf((0 until COUNT).toList())
        compose.rvContent(dark = false) { Rows(items, scroll) }
        // Rows sorted anew above, and once that has played, every frame stands still.
        compose.rvChange { items = listOf(1, 0) + items.drop(2) }
        compose.mainClock.advanceTimeBy(RvMotion.MOVE_MS * 2L)
        compose.mainClock.autoAdvance = false
        repeat(STEPS) {
            val row = (0 until COUNT).first { i -> compose.onAllNodesWith("row-$i").any { it.top >= 200f } }
            val before = compose.onNodeWithTag("row-$row").fetchSemanticsNode().positionInRoot.y
            compose.runOnIdle { scroll.dispatchRawDelta(-STEP_PX) }
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
            assertEquals("step $it", before + STEP_PX, compose.onNodeWithTag("row-$row").fetchSemanticsNode().positionInRoot.y, 1f)
        }
    }

    @Test
    fun aListFoldedWhenSavedComesBackWhereItWasOnceOpened() {
        val restoration = StateRestorationTester(compose)
        var open by mutableStateOf(false)
        lateinit var scroll: ScrollState
        restoration.setContent {
            RvTheme(rvSystemScheme(false), false) {
                scroll = rememberScrollState()
                Rows((0 until COUNT).toList().takeIf { open }, scroll)
            }
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.rvChange { open = true }
        repeat(STEPS) {
            compose.runOnIdle { scroll.dispatchRawDelta(STEP_PX * 2) }
            compose.waitForIdle()
        }
        val row = (0 until COUNT).first { i -> compose.onAllNodesWith("row-$i").any { it.top >= 200f } }
        val before = compose.onNodeWithTag("row-$row").fetchSemanticsNode().positionInRoot.y
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(before, compose.onNodeWithTag("row-$row").fetchSemanticsNode().positionInRoot.y, 1f)
    }

    @Test
    fun aRowNotComposedIsNotAskedForItsAnimation() {
        val rows = List(COUNT) { RvItemRow(it, null, true, 0, 1f) }
        var asked = 0
        compose.rvContent(dark = false) {
            val viewport = rememberRvViewport(rememberScrollState())
            CompositionLocalProvider(LocalRvViewport provides viewport) {
                val window = requireNotNull(rememberRvRowWindow())
                Layout({}) { measurables, constraints -> rvWindowedStack(measurables, constraints, rows, window) { 1f.also { asked++ } } }
            }
        }
        compose.waitForIdle()
        assertEquals(0, asked)
    }

    @Test
    fun manyCardsKeepTheirRowsAndOneOpensInPlace() {
        val groups = NODES.chunked(CARD).mapIndexed { i, nodes -> RvNodeGroup.Subscription(RvData.subscriptions[0].copy(id = "s$i"), nodes) }
        compose.rvContent(dark = false, fontScale = RV_FS200) {
            val scroll = rememberScrollState()
            val viewport = rememberRvViewport(scroll)
            CompositionLocalProvider(LocalRvViewport provides viewport) {
                Column(viewport.modifier.fillMaxSize().verticalScroll(scroll)) { RvNodeGroups(groups, "", RvNodeSort.Latency, RvData.nowEpochMs, onPick = {}) }
            }
        }
        compose.waitForIdle()
        assertEquals("the first rows of every card", groups.size * FIRST, rows().size)
        val all = compose.onAllNodes(hasText("檢視全部", substring = true))[OPENED]
        all.performScrollTo()
        scrollBy(CARD_UP_PX)
        val before = places()
        compose.mainClock.autoAdvance = false
        all.performSemanticsAction(SemanticsActions.OnClick)
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            val now = rows()
            assertEquals("frame $it", before, before.mapValues { (row) -> now[row]?.top })
        }
        compose.mainClock.autoAdvance = true
        assertNear("opened", LIMIT + groups.size * FIRST)
    }

    /** The rows composed are few, and those that show stand one under another to the window's foot. */
    private fun assertNear(at: String, limit: Int = LIMIT, ordered: Boolean = true) {
        compose.waitForIdle()
        val rows = rows()
        assertTrue("$at, ${rows.size} rows are composed", rows.size in 8..limit)
        val seen = rows.values.filter { it.bottom > 0f && it.top < window().bottom }.sortedBy { it.top }
        assertTrue("$at, rows to the window's foot: ${seen.lastOrNull()}", seen.last().bottom > window().bottom - FOOT_PX)
        if (ordered) assertEquals("$at, with none missing", (shown().first() until shown().first() + shown().size).toList(), shown())
    }

    private fun window() = compose.onRoot().fetchSemanticsNode().boundsInRoot

    /** The composed rows, by number: where each is, in the window or past it. */
    private fun rows(): Map<Int, Rect> = compose.onAllNodes(hasText("N ", substring = true), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()
        NAME.find(text)?.let { it.groupValues[1].toInt() to Rect(node.positionInRoot, androidx.compose.ui.geometry.Size(node.size.width.toFloat(), node.size.height.toFloat())) }
    }.toMap()

    private fun shown(): List<Int> = rows().filterValues { it.bottom > 0f && it.top < window().bottom }.entries.sortedBy { it.value.top }.map { it.key }

    private fun places(): Map<Int, Float> {
        compose.waitForIdle()
        return rows().filterValues { it.bottom > 0f && it.top < window().bottom }.mapValues { it.value.top }
    }

    private fun text(row: Int) = compose.onNodeWithText("N ${row.toString().padStart(3, '0')}", substring = true, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()

    private fun scrollBy(px: Int) {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px.toFloat()) }
        compose.waitForIdle()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWith(tag: String) = onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().map { it.boundsInRoot }

    private companion object {
        const val COUNT = 500
        const val SHORT = 15
        const val LIMIT = 45
        const val FRAMES = 60
        const val FAR_PX = 30_000
        const val STEPS = 30
        const val STEP_PX = 150f

        /** The nodes of a card, the rows it shows at first, the card opened, and how far past its 檢視全部 the page then scrolls. */
        const val CARD = 25
        const val FIRST = 8
        const val OPENED = 9
        const val CARD_UP_PX = 300
        const val HELD_MS = 9_000L
        const val EDGE_PX = 60f
        const val FOOT_PX = 330f
        val NAME = Regex("N (\\d{3})")

        /** Fastest first in their order; every fifth's line runs to a second one. */
        val NODES: List<RvNode> = List(COUNT) { i ->
            val n = i.toString().padStart(3, '0')
            RvData.nodes[0].copy(id = "n-$n", name = "N $n", short = "", protocol = if (i % 5 == 0) "A protocol whose name takes the second line of the row with it" else "Trojan", subscriptionId = "s1", subscription = "s1", history = listOf(10 + i), trendMs = null)
        }
        val RULES = List(300) { RvPolicyRule(RvRuleMatch.GeoSite("N ${it.toString().padStart(3, '0')}"), null, null, end = RvRuleEnd.Direct) }
    }
}

/** [items] in a long list of rows of two heights, on a page scrolled by [scroll]; null is the list folded. */
@Composable
private fun Rows(items: List<Int>?, scroll: ScrollState) {
    val viewport = rememberRvViewport(scroll)
    CompositionLocalProvider(LocalRvViewport provides viewport) {
        Column(viewport.modifier.fillMaxSize().verticalScroll(scroll)) {
            val window = rememberRvRowWindow()
            Box(Modifier.rvRowsTop(window)) {
                if (items != null) RvItems(items, { it }, window = window) { Box(Modifier.fillMaxWidth().height(if (it % 3 == 0) 120.dp else 82.dp).testTag("row-$it")) }
            }
        }
    }
}

@Composable
private fun Picker(nodes: List<RvNode>) = RvNodePicker(nodes, RvData.subscriptions, nodes[0].id, RvData.nowEpochMs, onPick = {}, onDetail = {}, onClose = {}, onAddNode = null)

@Composable
private fun Group(nodes: List<RvNode>) {
    val group = RvPolicyGroup("g", RvLabel.Text("G"), RvGroupKind.entries.first(), nodes, nodes[0].id)
    RvGroupPage(RvGroupContent(group, RvData.subscriptions, RvApplyChoice(nodes[0].id, nodes[0].id, false), RvApplyTo.Tcp, false, RvData.nowEpochMs), RvGroupActions())
}
