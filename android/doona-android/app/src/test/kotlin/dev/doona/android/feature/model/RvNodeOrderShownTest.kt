package dev.doona.android.feature.model

import dev.doona.android.designsystem.rv.RvPlace
import dev.doona.android.designsystem.rv.rvShownName
import dev.doona.android.feature.nodes.ui.rvComparable
import dev.doona.android.feature.nodes.ui.rvShownOrder
import dev.doona.android.honk.ProbeStability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists' orders over the names as the rows draw them, and over the nodes of no subscription (設定檔內). */
class RvNodeOrderShownTest {
    private fun node(id: String, name: String, ms: Int?, subscriptionId: String = "s-1", place: RvPlace = RvPlace.HK) =
        RvNode(id, name, "", place, null, "VLESS", "$id.example.net", 443, "TCP", true, if (subscriptionId.isEmpty()) "" else "Harbor", subscriptionId, listOf(ms), shareable = false)

    /** The rows' titles as the pages give them ([dev.doona.android.feature.nodes.ui.rememberRvNodeTitles]) for names that keep words. */
    private val title: (RvNode) -> String = { rvShownName(it.name).text }

    private val harbor = RvSubscription("s-1", "Harbor", 3, 0L, null, null, null)

    @Test
    fun byNameSortsTheShownNameWithItsEmojiLeftOut() {
        val nodes = listOf(node("hk2", "HK 02", 30), node("hk1", "🇭🇰 HK 01", 40), node("ae", "🇦🇪 UAE 01", 10), node("au", "🇦🇺 Australia 01", 20))
        assertEquals(listOf("au", "hk1", "hk2", "ae"), rvSectionOrder(nodes, RvNodeSort.Name, title).map { it.id })
    }

    /** 穩定 ranks by the share of honk's rounds that answered, then by their jitter; a node honk has no round of comes after. */
    @Test
    fun byStabilityRanksHonksAnsweredShareThenItsJitter() {
        fun steady(id: String, attempts: Int, successes: Int, jitter: Double?) = node(id, id, 30).copy(stability = ProbeStability(attempts, successes, jitter))
        val unknown = node("unknown", "unknown", 5)
        val down = node("down", "down", null).copy(stability = ProbeStability(10, 10, 0.0))
        val nodes = listOf(unknown, down, steady("8of10", 10, 8, 0.5), steady("wide", 10, 10, 12.0), steady("single", 4, 4, null), steady("even", 4, 4, 2.0))
        assertEquals(listOf("even", "wide", "single", "8of10", "unknown", "down"), rvSectionOrder(nodes, RvNodeSort.Stability, title).map { it.id })
        assertEquals(listOf("even", "wide", "single", "8of10"), nodes.steadiest(8).map { it.id })
        assertTrue(rvComparable(nodes, null))
    }

    /** With no stability from honk and one test a node, 穩定 stays off as before. */
    @Test
    fun withoutHonksStabilityThereIsNothingToCompare() {
        val nodes = listOf(node("a", "A 01", 30), node("b", "B 01", 20))
        assertFalse(rvComparable(nodes, null))
        assertEquals(RvNodeSort.Latency, rvShownOrder(RvNodeSort.Stability, rvComparable(nodes, null)))
        assertFalse(rvComparable(nodes.map { it.copy(stability = ProbeStability(1, 1, null)) }, null))
    }

    @Test
    fun byNameKeepsUntestedNodesLast() {
        val nodes = listOf(node("b", "B 01", 30), node("a", "A 01", null))
        assertEquals(listOf("b", "a"), nodes.sortedWith(rvByName(title)).map { it.id })
    }

    @Test
    fun everyOrderListsTheNodesOfNoSubscriptionUnder設定檔內() {
        val nodes = listOf(node("hk", "HK 01", 30), node("mine", "Home 01", 20, subscriptionId = "", place = RvPlace.JP))
        for (sort in RvNodeSort.entries) {
            val groups = rvNodeGroups(nodes, listOf(harbor), sort, title)
            assertEquals("$sort", setOf("hk", "mine"), groups.flatMap { it.nodes }.map { it.id }.toSet())
            if (sort != RvNodeSort.Region) assertEquals("$sort", listOf("mine"), groups.filterIsInstance<RvNodeGroup.Inline>().single().nodes.map { it.id })
        }
    }

    /** Two subscriptions of one name (one host, two tokens: the name defaults to the host) keep their own nodes. */
    @Test
    fun subscriptionsOfOneNameKeepTheirOwnNodes() {
        val other = harbor.copy(id = "s-2")
        val nodes = listOf(node("a", "HK 01", 30), node("b", "HK 02", 20, subscriptionId = "s-2"))
        for (sort in RvNodeSort.entries.filter { it != RvNodeSort.Region }) {
            val groups = rvNodeGroups(nodes, listOf(harbor, other), sort, title).filterIsInstance<RvNodeGroup.Subscription>()
            assertEquals("$sort", listOf(listOf("a"), listOf("b")), groups.map { g -> g.nodes.map { it.id } })
        }
    }
}
