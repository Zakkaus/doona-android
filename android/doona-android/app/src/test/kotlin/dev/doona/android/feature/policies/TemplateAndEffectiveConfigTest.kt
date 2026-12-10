@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.doona.android.feature.policies

import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvPlace
import dev.doona.android.engine.Engine
import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.Mode
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.fake.FakeEngine
import dev.doona.android.feature.model.NodePlace
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.model.RvChange
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvRuleEnd
import dev.doona.android.feature.model.RvRuleSource
import dev.doona.android.feature.model.rvTemplate
import dev.doona.android.honk.HonkConfigDiff
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.HonkRule
import dev.doona.android.honk.HonkRuleChange
import dev.doona.android.honk.HonkRuleChanges
import dev.doona.android.honk.HonkRuleFallback
import dev.doona.android.honk.HonkRules
import dev.doona.android.honk.HonkValidation
import dev.doona.android.honk.nativeJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class TemplateAndEffectiveConfigTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a template the app has no words for shows its id, and one that needs GeoSite says so`() {
        val unknown = rvTemplate("future")
        assertEquals(RvLabel.Text("future"), unknown.name)
        assertNull(unknown.line)
        assertNull(unknown.unsupported)
        assertEquals(R.string.rv_template_needs_geosite, rvTemplate("gfw", needsGeosite = true).unsupported)
    }

    @Test
    fun `the review counts a rule sent elsewhere as one changed`() {
        val files = listOf("group {\n    proxy {\n        policy: select\n    }\n}\n")
        val candidate = "routing {\n    dip(geoip:private) -> direct\n    domain(geosite:cn) -> direct\n    domain(new.example) -> proxy\n    fallback: direct\n}\n"
        val diff = checkNotNull(nativeJson.decodeFromString(HonkValidation.serializer(), HonkFixtures.body("config-validate/diff")).diff)
        val rules = listOf("domain(geosite:cn)" to "proxy", "dip(geoip:private)" to "direct", "domain(old.example)" to "block")
            .mapIndexed { index, (condition, target) -> HonkRule("rule-$index", index, condition, target, false, null, "rule", "0", "0") }
        val running = HonkRules(diff.baseGenerationId, rules, HonkRuleFallback("direct", null))
        val routing = HonkRuleChanges(
            added = 2,
            removed = 2,
            orderChanged = false,
            fallbackChanged = false,
            changed = true,
            truncated = false,
            items = listOf(HonkRuleChange("removed", 0, null), HonkRuleChange("removed", 2, null), HonkRuleChange("added", null, 1), HonkRuleChange("added", null, 2)),
        )
        val changes = HonkConfigDiff(
            diff.baseGenerationId,
            diff.baseRevision,
            true,
            false,
            diff.nodes,
            diff.groups,
            diff.providers,
            diff.dnsUpstreams,
            routing,
            diff.dnsRequest,
            diff.dnsResponse,
            diff.global,
            diff.datapath,
            diff.assets,
        )
        val impact = rvTemplateImpact(RvRuleSource.File, "services", changes, running, files, candidate, setOf("proxy"))
        assertEquals(listOf(1, 1, 1, 2), listOf(impact.added, impact.changed, impact.removed, impact.kept))
        assertEquals(listOf(RvChange.Add, RvChange.Change, RvChange.Remove), impact.rules.map { it.change })
        assertEquals(listOf("proxy" to RvChange.Keep), impact.groups.map { (it.name as RvLabel.Text).text to it.change })
    }

    @Test
    fun `the review names the source and the template and leaves out what the core does not tell`() {
        val impact = rvTemplateImpact(RvRuleSource.File, "cn-direct")
        assertEquals(RvRuleSource.File, impact.from)
        assertEquals(rvTemplate("cn-direct"), impact.to)
        assertEquals(listOf(null, null, null, null), listOf(impact.added, impact.changed, impact.removed, impact.kept))
        assertEquals(0, impact.groups.size + impact.rules.size)
    }
}

/** Every node under 其他, its full name standing for the short one. */
private val NOWHERE = NodePlaces { NodePlace(RvPlace.Other, null, it) }
