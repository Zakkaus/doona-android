package dev.doona.android.feature.activity

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvTheme
import dev.doona.android.designsystem.rv.rvSystemScheme
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import dev.doona.android.engine.TunnelExit
import dev.doona.android.engine.TunnelExitCode
import dev.doona.android.feature.model.RvScorePick
import dev.doona.android.feature.nodes.ui.RvScoreChoiceRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RvActivityBannerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aHeldTunnelKeepsThePauseWarningAndRetryAndNamesOnlySpecificCauses() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        val reasons = mapOf(
            TunnelExit(TunnelExitCode.ReadError, null) to res.getString(R.string.vpn_failure_tunnel_read),
            TunnelExit(TunnelExitCode.WriteError, 105) to "${res.getString(R.string.vpn_failure_tunnel_write)} (ENOBUFS)",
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
            assertEquals(if (cause == null) res.getString(R.string.vpn_status_failed) else paused, notice.title)
            assertEquals(cause ?: paused, notice.reason)
            assertEquals(res.getString(R.string.rv_retry), notice.action)
        }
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
