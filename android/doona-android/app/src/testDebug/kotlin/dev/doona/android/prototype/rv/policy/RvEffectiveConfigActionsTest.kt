package dev.doona.android.prototype.rv.policy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.doona.android.R
import dev.doona.android.feature.model.RvLabel
import dev.doona.android.feature.model.RvMemberGroup
import dev.doona.android.feature.model.RvPolicyGroup
import dev.doona.android.feature.model.RvPolicyState
import dev.doona.android.feature.policies.RvEffectiveConfig
import dev.doona.android.feature.policies.RvEffectiveConfigPage
import dev.doona.android.prototype.rv.Utc
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.rvContent
import dev.doona.android.prototype.rv.rvText
import dev.doona.android.prototype.rv.settings.rvSampleSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rTW-w412dp-h915dp-notnight-xhdpi")
class RvEffectiveConfigActionsTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val utc = Utc()

    @Test
    fun rulesOpenTheSummaryWithoutCopyOrExport() {
        compose.rvContent(dark = false) {
            var route by remember { mutableStateOf(RvPolicyPreviewRoutes.RULES) }
            val state = remember { RvPolicyPreviewState() }
            RvPolicyPreview(route, state, rvSampleSettings(), push = { route = it }, pop = {}, onTab = {})
        }
        compose.onNodeWithText(SAMPLE_RULE).performScrollTo().assertExists()
        compose.onNodeWithText(rvText(R.string.rv_effective_open)).performScrollTo().performClick()
        compose.onNodeWithText(rvText(R.string.rv_effective_dns_via)).assertExists()
        for (label in listOf(R.string.rv_effective_copy, R.string.rv_effective_export)) {
            // One node, the row merged with its label, so TalkBack reads it as disabled.
            compose.onNode(isNotEnabled() and hasText(rvText(label))).performScrollTo().assertHasNoClickAction()
        }
    }

    @Test
    fun aGroupsCountHoldsItsMemberGroups() {
        val inner = RvPolicyData.groups.first()
        val group = RvPolicyGroup("g", RvLabel.Text("Outer"), inner.kind, RvData.nodes.take(3), "", listOf(RvMemberGroup(inner.id, inner.name, inner.kind, null)))
        val config = rvSampleEffectiveConfig(rvSampleSettings())
        val shown = RvEffectiveConfig(null, listOf(group), config.rules, config.source, config.subscriptions, config.dns, config.dnsVia, config.nowEpochMs)
        compose.rvContent(dark = false) { RvEffectiveConfigPage(RvPolicyState(), {}, {}, config = shown, perApp = rvSampleSettings().perApp) }
        compose.onNodeWithText("等 4 個", substring = true).assertExists()
    }

    private companion object {
        const val SAMPLE_RULE = "gemini.google.com"
    }
}
