package dev.doona.android.feature.activity

import dev.doona.android.R
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AwayLabelTest {
    @Test
    fun `未連線 is said only once the VPN is off`() {
        assertNull(Status.Running(0).awayLabel)
        assertEquals(R.string.status_starting, Status.Starting.awayLabel)
        assertEquals(R.string.status_stopping, Status.Stopping.awayLabel)
        assertEquals(R.string.status_stopped, Status.Stopped.awayLabel)
        assertEquals(R.string.status_stopped, Status.Failed(FailureReason.StartFailed).awayLabel)
        assertEquals(R.string.vpn_status_failed, Status.Failed(FailureReason.StartFailed, trafficHeld = true).awayLabel)
        assertEquals(R.string.status_failed_core_stopped, Status.Failed(FailureReason.CoreStopped, trafficHeld = true).awayLabel)
        assertEquals(R.string.status_starting, Status.Failed(FailureReason.StartFailed, retryPending = true).awayLabel)
    }
}
