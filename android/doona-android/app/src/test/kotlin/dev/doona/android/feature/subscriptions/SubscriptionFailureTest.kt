package dev.doona.android.feature.subscriptions

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.honk.FakeHonk
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.SafeError
import dev.doona.android.honk.catalogException
import dev.doona.android.honk.nativeJson
import dev.doona.android.report.AppEvents
import dev.doona.android.report.RedactionOptions
import dev.doona.android.report.ReportScrubber
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionFailureTest {
    @Test
    fun mapsHonkStagesAndUpstreamHttpStatuses() {
        val cases = listOf(
            Triple("http_status_rejected", 401, RvAddFailure.Refused(401)),
            Triple("http_status_rejected", 403, RvAddFailure.Refused(403)),
            Triple("http_status_rejected", 503, RvAddFailure.HttpStatus(503)),
            Triple("http_status_rejected", null, RvAddFailure.HttpStatus(null)),
            Triple("http_not_found", null, RvAddFailure.HttpStatus(404)),
            Triple("content_encoding_rejected", null, RvAddFailure.Compression),
            Triple("download_timeout", null, RvAddFailure.Timeout),
            Triple("resolution_failed", null, RvAddFailure.Dns),
            Triple("tls_failed", null, RvAddFailure.Tls),
            Triple("redirect_downgrade", null, RvAddFailure.Redirect),
            Triple("parse_failed", null, RvAddFailure.NotSubscription),
            Triple("asset_too_large", null, RvAddFailure.TooLarge),
            Triple("connection_failed", null, RvAddFailure.Unreachable),
        )
        for ((stage, status, expected) in cases) {
            val error = nativeJson.decodeFromString(SafeError.serializer(), failure(stage, status)).catalogException()
            val mapped = rvAddFailure(error.code, error.subscriptionFetch)
            assertEquals("$stage $status", expected, mapped)
            assertEquals(expected == RvAddFailure.Refused(403) || expected == RvAddFailure.NotSubscription, mapped.suggestsClash)
        }
        assertEquals(RvAddFailure.NotSubscription, rvAddFailure(ErrorCode.NoNodes))
    }

    @Test
    fun refreshFailureReachesTheReportWithoutTheProviderDetails() = runTest {
        val honk = FakeHonk().apply {
            on("POST", "/api/v1/providers/s1/refresh", 202, HonkFixtures.body("operations/provider-refresh-accepted"))
            on("GET", "/api/v1/operations/op-refresh", 200, HonkFixtures.body("operations/provider-refresh-failed"))
            val completed = nativeJson.parseToJsonElement(HonkFixtures.body("operations/provider-refresh-s1")).jsonObject
            val provider = completed.getValue("result").jsonObject
            val error = nativeJson.parseToJsonElement(failure("http_status_rejected", 503))
            on("GET", "/api/v1/providers/s1", 200, JsonObject(provider + ("last_error" to error)).toString())
        }
        val before = AppEvents.snapshot().lastOrNull()
        val error = runCatching { NativeCatalog(honk).refreshOrJoin(honk, "s1", LocalNetworkAccess { true }) }.exceptionOrNull()
        assertTrue(error != null)
        val event = AppEvents.snapshot().last()
        assertTrue(event !== before)
        val exported = ReportScrubber(RedactionOptions(showVisitedDomains = true)).eventText(event)
        assertTrue(exported, exported.matches(Regex("subscription refresh failed stage=http_status_rejected code=fetch_failed httpStatus=503 elapsedMs=\\d+")))
    }

    private fun failure(stage: String, status: Int?): String =
        """{"code":"fetch_failed","message":"private body","details":{"stage":"$stage","http_status":$status,"node":"privatehost.example","url":"https://privatehost.example/?token=secret"}}"""
}
