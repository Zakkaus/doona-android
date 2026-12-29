package dev.doona.android.feature.activity

import android.content.Context
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvBanner
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvNoticeKind
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import dev.doona.android.engine.TunnelExit
import dev.doona.android.engine.TunnelExitCode
import dev.doona.android.feature.model.RvScorePick
import dev.doona.android.feature.nodes.ui.RvScoreChoiceRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class RvActivityBannerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en")
    fun aHeldTunnelKeepsThePauseWarningAndRetryAndNamesOnlySpecificCauses() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        val reasons = mapOf(
            TunnelExit(TunnelExitCode.ReadError, null) to res.getString(R.string.vpn_failure_tunnel_read),
            TunnelExit(TunnelExitCode.WriteError, 105) to res.getString(R.string.vpn_failure_tunnel_write),
            TunnelExit(TunnelExitCode.WorkerPanic, null) to res.getString(R.string.vpn_failure_worker_panic),
            TunnelExit(TunnelExitCode.WorkerError, null) to res.getString(R.string.vpn_failure_internal),
            TunnelExit(TunnelExitCode.Eof, null) to null,
            TunnelExit(TunnelExitCode.EndpointClosed, null) to null,
            TunnelExit(TunnelExitCode.OwnerDropped, null) to null,
            null to null,
        )
        var notices = emptyList<RvNotice>()
        compose.setContent {
            notices = reasons.keys.map { exit ->
                val held = Status.Failed(FailureReason.CoreStopped, trafficHeld = true, tunnelExit = exit)
                checkNotNull(rvActivityBanner(RvActivityNotice.StartFailed, held) {})
            }
        }
        val paused = res.getString(R.string.vpn_failure_traffic_held)
        assertEquals(reasons.size, notices.size)
        for ((notice, cause) in notices.zip(reasons.values)) {
            assertEquals(res.getString(R.string.vpn_status_failed), notice.title)
            assertEquals(if (cause == null) paused else "$cause $paused", notice.reason)
            assertEquals(res.getString(R.string.rv_retry), notice.action)
        }
    }

    @Test
    @Config(qualifiers = "en")
    fun aPendingRetryIsSaidAfterTheReasonOrCauseAndNeverCut() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        val failed = Status.Failed(FailureReason.StartFailed)
        val caused = Status.Failed(FailureReason.CoreStopped, tunnelExit = TunnelExit(TunnelExitCode.ReadError, null))
        var notices = emptyList<RvNotice>()
        compose.setContent {
            notices = listOf(failed, failed.copy(retryPending = true), caused.copy(retryPending = true)).map {
                checkNotNull(rvActivityBanner(RvActivityNotice.StartFailed, it) {})
            }
        }
        val start = res.getString(R.string.vpn_failure_start_failed)
        val retrying = res.getString(R.string.rv_retrying_auto)
        val cause = res.getString(R.string.vpn_failure_tunnel_read)
        assertEquals(listOf(start, "$start $retrying", "$cause $retrying"), notices.map { it.reason })
        assertEquals(listOf(null, Int.MAX_VALUE, Int.MAX_VALUE), notices.map { it.reasonMaxLines })
        assertEquals(List(3) { res.getString(R.string.vpn_status_failed) }, notices.map { it.title })
        assertEquals(List(3) { res.getString(R.string.rv_retry) }, notices.map { it.action })
    }

    @Test
    @Config(qualifiers = "en")
    fun aSavedNodeThatIsGoneIsNamedAndNeverCut() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        var notice: RvNotice? = null
        compose.setContent { notice = rvActivityBanner(RvActivityNotice.StartFailed, Status.Failed(FailureReason.SavedNodeGone)) {} }
        assertEquals(res.getString(R.string.vpn_status_failed), notice?.title)
        assertEquals(res.getString(R.string.vpn_failure_saved_node_gone), notice?.reason)
        assertEquals(Int.MAX_VALUE, notice?.reasonMaxLines)
    }

    @Test
    @Config(qualifiers = "en")
    fun aRefusedConsentAndASignInPageLeadToTheirSettings() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        var notices = emptyList<RvNotice>()
        compose.setContent {
            notices = listOf(RvActivityNotice.ConsentDenied, RvActivityNotice.SignIn).map { checkNotNull(rvActivityBanner(it) {}) }
        }
        val (consent, signIn) = notices
        assertEquals(res.getString(R.string.rv_vpn_denied_reason), consent.reason)
        assertEquals(res.getString(R.string.rv_vpn_settings), consent.action)
        assertEquals(RvNoticeKind.Warning, signIn.kind)
        assertEquals(res.getString(R.string.rv_sign_in), signIn.title)
        assertEquals(res.getString(R.string.rv_sign_in_reason), signIn.reason)
        assertEquals(res.getString(R.string.rv_network_settings), signIn.action)
    }

    @Test
    @Config(qualifiers = "en")
    fun theFullHeldReasonFitsInEnglish() = assertFullHeldReasonFits(" ")

    @Test
    @Config(qualifiers = "zh-rCN")
    fun theFullHeldReasonFitsInSimplifiedChinese() = assertFullHeldReasonFits("")

    @Test
    @Config(qualifiers = "zh-rTW")
    fun theFullHeldReasonFitsInTraditionalChinese() = assertFullHeldReasonFits("")

    private fun assertFullHeldReasonFits(separator: String) {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        val reason = res.getString(R.string.vpn_failure_internal) + separator + res.getString(R.string.vpn_failure_traffic_held)
        val held = Status.Failed(FailureReason.CoreStopped, trafficHeld = true, tunnelExit = TunnelExit(TunnelExitCode.WorkerError, null))
        compose.setContent {
            RvTheme(rvSystemScheme(false), false) {
                RvBanner(checkNotNull(rvActivityBanner(RvActivityNotice.StartFailed, held) {}), Modifier.width(288.dp))
            }
        }
        val node = compose.onNodeWithText(reason, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertFalse(layout.hasVisualOverflow || (0 until layout.lineCount).any(layout::isLineEllipsized))
    }

    @Test
    fun `every node failing its test is titled as such, and a pick of no node still says no node is available`() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        var banner: RvNotice? = null
        val none = RvScorePick(selectedId = null, selectedName = null, settled = false, wait = null, compared = 0, candidates = 0, challengers = emptyList())
        compose.setContent {
            RvTheme(rvSystemScheme(false), false) {
                banner = rvActivityBanner(RvActivityNotice.NoNode) {}
                RvScoreChoiceRow(none, members = emptyList(), line = null)
            }
        }

        assertEquals(res.getString(R.string.rv_latency_all_failed), banner?.title)
        compose.onNodeWithText(res.getString(R.string.rv_no_node)).assertExists()
    }
}
