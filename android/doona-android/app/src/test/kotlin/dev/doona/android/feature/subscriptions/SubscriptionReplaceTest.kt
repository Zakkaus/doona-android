package dev.doona.android.feature.subscriptions

import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.localnetwork.LocalNetworkAccess
import dev.doona.android.honk.HonkFixtures
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** A corrected link that takes the place of a provider honk added and could not fetch. */
@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionReplaceTest {
    @Test
    fun `a corrected link can reuse the name of its failed provider`() = runTest {
        for (name in listOf(null, "Harbor")) {
            val catalog = ProvidersHonk()
            val writes = mutableListOf<String>()
            val api = object : NativeApi by catalog {
                override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse =
                    if (method == "GET" && path == "/api/v1/operations/op-p1") {
                        NativeResponse(200, HonkFixtures.body("operations/provider-refresh-failed").replace("op-refresh", "op-p1"))
                    } else {
                        if (method != "GET") writes += "$method $path"
                        catalog.call(method, path, body, headers)
                    }
            }
            val imports = SubscriptionImports(api, LocalNetworkAccess { true }, backgroundScope, StandardTestDispatcher(testScheduler))
            val request = ImportRequest(LINK, name, null)
            imports.start(request)
            testScheduler.runCurrent()
            assertEquals(ErrorCode.FetchFailed, imports.state.value.error)

            val corrected = "https://sub.example/fixed"
            imports.start(request.copy(url = corrected))
            testScheduler.runCurrent()
            assertEquals(name ?: "sub.example", imports.state.value.added?.name)
            assertEquals(JsonPrimitive(corrected), catalog.providers.values.single()["url_redacted"])
            assertEquals(
                "the failed one is deleted once honk has the new one",
                listOf("POST /api/v1/providers", "DELETE /api/v1/providers/p1", "PATCH /api/v1/x-honk/providers/p2", "POST /api/v1/providers/p2/refresh"),
                writes.drop(2),
            )
        }
    }

    @Test
    fun `a retry finishes a replacement honk refused before it fetches the new provider`() = runTest {
        for (refused in listOf("DELETE", "PATCH")) {
            val catalog = ProvidersHonk()
            var refuse = true
            val api = object : NativeApi by catalog {
                override fun call(method: String, path: String, body: String?, headers: Map<String, String>): NativeResponse = when {
                    method == "GET" && path == "/api/v1/operations/op-p1" -> NativeResponse(200, HonkFixtures.body("operations/provider-refresh-failed").replace("op-refresh", "op-p1"))
                    method == refused && refuse -> NativeResponse(503, HonkFixtures.body("errors/temporarily-unavailable")).also { refuse = false }
                    else -> catalog.call(method, path, body, headers)
                }
            }
            val imports = SubscriptionImports(api, LocalNetworkAccess { true }, backgroundScope, StandardTestDispatcher(testScheduler))
            val request = ImportRequest(LINK, "Harbor", null)
            imports.start(request)
            testScheduler.runCurrent()
            val corrected = request.copy(url = "https://sub.example/fixed")
            imports.start(corrected)
            testScheduler.runCurrent()
            assertEquals(refused, null, imports.state.value.added)

            imports.start(corrected.copy())
            testScheduler.runCurrent()
            assertEquals(refused, "Harbor", imports.state.value.added?.name)
            assertEquals(refused, listOf("p2"), catalog.providers.keys.toList())
        }
    }

    private companion object {
        const val LINK = "https://sub.example/api?token=1"
    }
}
