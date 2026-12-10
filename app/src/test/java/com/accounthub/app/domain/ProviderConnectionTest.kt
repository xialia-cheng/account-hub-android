package com.accounthub.app.domain

import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.adapter.QuotaProbeAdapter
import com.accounthub.app.domain.adapter.RouteEvidence
import com.accounthub.app.domain.estimator.ModelsDevCatalog
import com.accounthub.app.domain.estimator.TokenRunwayEstimator
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.CustomBillingProbe
import com.accounthub.app.domain.model.RelayRoute
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Proxy
import java.util.concurrent.TimeUnit

class ProviderConnectionTest {
    @Test
    fun discoveryRequiresRouteEvidenceAndNeverRequestsAGeneration() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.method to request.path) {
                        "OPTIONS" to "/api/v1/chat/completions" -> MockResponse().setResponseCode(405).setHeader("Allow", "POST")
                        "OPTIONS" to "/api/v1/responses" -> MockResponse().setResponseCode(204).setHeader("Access-Control-Allow-Methods", "POST")
                        "OPTIONS" to "/api/v1/messages" -> MockResponse().setResponseCode(403).setHeader("Allow", "POST")
                        "GET" to "/api/v1/models" -> MockResponse().setBody("""{"data":[{"id":"chat-model"},{"id":"chat-model"}]}""")
                        "GET" to "/api/v1beta/models" -> MockResponse().setBody(
                            """{"models":[{"name":"models/gemini-model","supportedGenerationMethods":["generateContent"]},{"name":"models/embedding","supportedGenerationMethods":["embedContent"]}]}""",
                        )
                        else -> MockResponse().setResponseCode(404)
                    }
            }
            val account = account(BillingProbe.LOCAL).copy(baseUrl = "https://configured.test/api")
            val result = QuotaProbeAdapter(localHttp(server)).probe(account, "test-api-key", discoverModels = true)
            assertEquals(listOf("chat-model", "gemini-model"), result.modelIds)
            assertEquals(
                mapOf(RelayRoute.CHAT to RouteEvidence.OPTIONS_ALLOW, RelayRoute.GEMINI to RouteEvidence.GEMINI_MODEL_CAPABILITIES),
                result.routeEvidence,
            )
            val requests = List(server.requestCount) { server.takeRequest(2, TimeUnit.SECONDS)!! }
            assertEquals(5, requests.size)
            assertTrue(requests.all { it.method == "GET" || it.method == "OPTIONS" })
            val gemini = requests.single { it.path == "/api/v1beta/models" }
            assertEquals("test-api-key", gemini.getHeader("x-goog-api-key"))
            assertNull(gemini.getHeader("Authorization"))
            val messages = requests.single { it.path == "/api/v1/messages" }
            assertEquals("test-api-key", messages.getHeader("x-api-key"))
            assertEquals("2023-06-01", messages.getHeader("anthropic-version"))
        }
    }

    @Test
    fun automaticBillingRetainsModelResultsWithoutInferringRoutesFromModelIds() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/v1/models" -> MockResponse().setBody("""{"data":[{"id":"compatible-model"}]}""")
                    "/v1/dashboard/billing/subscription" -> MockResponse().setBody("""{"hard_limit_usd":80}""")
                    "/v1/dashboard/billing/usage" -> MockResponse().setBody("""{"total_usage":2000}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val result = QuotaProbeAdapter(localHttp(server)).probe(account(BillingProbe.AUTO), "test-api-key")
            assertEquals(BillingProbe.ONEAPI, result.source)
            assertEquals(75, result.windows.single().percent)
            assertEquals(listOf("compatible-model"), result.modelIds)
            assertTrue(result.isModelListAvailable)
            assertTrue(result.routeEvidence.isEmpty())
        }
    }

    @Test
    fun customBillingReadsSameHostUsingJsonPointersAndRejectsRedirects() = runBlocking<Unit> {
        MockWebServer().use { server ->
            val config = CustomBillingProbe(
                "/billing/wallet",
                "/data/accounts/0/spend~1remaining",
                "USD",
                "/data/limit",
                "/data/reset",
            )
            assertEquals(config, appJson.decodeFromString<CustomBillingProbe>(appJson.encodeToString(config)))
            val configured = account(BillingProbe.CUSTOM).copy(customBillingProbe = config)
            val adapter = QuotaProbeAdapter(localHttp(server))
            server.enqueue(MockResponse().setBody("""{"data":{"accounts":[{"spend/remaining":"6.25"}],"limit":25,"reset":"2030-01-01T00:00:00Z"}}"""))
            val result = adapter.probe(configured, "test-api-key")
            assertEquals(BillingProbe.CUSTOM, result.source)
            assertEquals(6.25, result.balances.single().amount, 0.0)
            assertEquals(25, result.windows.single().percent)
            assertEquals(1893456000000L, result.windows.single().resetAtEpochMs)
            val request = server.takeRequest(2, TimeUnit.SECONDS)!!
            assertEquals("/billing/wallet", request.path)
            assertEquals("GET", request.method)
            assertEquals("Bearer test-api-key", request.getHeader("Authorization"))

            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/other-host"))
            assertEquals(BillingProbe.LOCAL, adapter.probe(configured, "test-api-key").source)
            assertEquals(2, server.requestCount)
            assertThrows(IllegalArgumentException::class.java) {
                config.copy(path = "//external.test/path").validate()
            }
            assertThrows(IllegalArgumentException::class.java) {
                config.copy(path = "/billing/../other").validate()
            }
            assertThrows(IllegalArgumentException::class.java) {
                config.copy(remainingPointer = "/invalid~2escape").validate()
            }
        }
    }

    @Test
    fun modelCatalogUsesAnonymousRequestsAndRefreshesExpiredPrices() = runBlocking<Unit> {
        MockWebServer().use { server ->
            var now = 10L
            val catalog = ModelsDevCatalog(localHttp(server), clock = { now })
            server.enqueue(MockResponse().setBody(catalogData(2)))
            val rate = requireNotNull(catalog.rate("provider", "actual-model"))
            assertEquals(2_000_000L, TokenRunwayEstimator.fromBalance(6.0, "USD", rate, 0.25))
            assertNull(catalog.rate("provider", "relay-alias"))
            assertNull(TokenRunwayEstimator.fromBalance(6.0, "CNY", rate, 0.25))
            val request = server.takeRequest(2, TimeUnit.SECONDS)!!
            assertEquals("/api.json", request.path)
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("x-api-key"))
            assertEquals(1, server.requestCount)
            now += 3_600_000
            server.enqueue(MockResponse().setBody(catalogData(3)))
            assertEquals(3.0, requireNotNull(catalog.rate("provider", "actual-model")).inputPerMillion, 0.0)
            assertEquals(2, server.requestCount)
        }
    }

    private fun catalogData(input: Int) = """{"provider":{"models":{"actual-model":{"cost":{"input":$input,"output":6}}}}}"""

    private fun account(billing: BillingProbe) = Account(
        "custom-account",
        "custom",
        "Custom",
        Category.API,
        AuthType.API_KEY,
        baseUrl = "https://configured.test/v1",
        billingProbeType = billing,
    )

    private fun localHttp(server: MockWebServer) = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .callTimeout(3, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            val url = server.url(request.url.encodedPath)
            chain.proceed(request.newBuilder().url(url).build())
        }
        .build()

    @Test
    fun customProbePreservesBalanceWhenLimitMissingOrZeroAndParsesOffsetReset() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.path) {
                        "/v1/billing" -> MockResponse().setBody("""{"data":{"remaining":42.5,"limit":0,"reset":"2026-12-10T08:00:00+08:00"}}""")
                        else -> MockResponse().setResponseCode(404)
                    }
            }
            val adapter = QuotaProbeAdapter(localHttp(server))
            val acc = account(BillingProbe.CUSTOM).copy(
                customBillingProbe = CustomBillingProbe(
                    path = "/v1/billing",
                    remainingPointer = "/data/remaining",
                    currency = "USD",
                    limitPointer = "/data/limit",
                    resetAtPointer = "/data/reset",
                ),
            )
            val result = adapter.probe(acc, "sk-test-valid")
            assertEquals(1, result.balances.size)
            assertEquals(42.5, result.balances.single().amount, 0.001)
            assertEquals("USD", result.balances.single().currency)
            assertTrue(result.windows.isEmpty())

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setBody("""{"data":{"remaining":50,"limit":100,"reset":"2026-12-10T08:00:00+08:00"}}""")
            }
            val withWindow = adapter.probe(acc, "sk-test-valid")
            assertEquals(
                java.time.OffsetDateTime.parse("2026-12-10T08:00:00+08:00").toInstant().toEpochMilli(),
                withWindow.windows.single().resetAtEpochMs,
            )
        }
    }

    @Test
    fun siliconFlowRejectsNonSiliconFlowHostWithoutNetworkCall() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":{"totalBalance":99.0}}"""))
            val adapter = QuotaProbeAdapter(localHttp(server))
            val result = adapter.probe(account(BillingProbe.SILICONFLOW), "sk-test-valid")
            assertEquals(0, server.requestCount)
            assertEquals(BillingProbe.LOCAL, result.source)
        }
    }

    @Test
    fun providerApiRootTranslatesProxyVersionsWithoutMutatingOfficialGoogleRoot() {
        val proxyV1Beta = com.accounthub.app.domain.adapter.providerBase("https://proxy.example.com/v1beta")
        assertEquals(
            "https://proxy.example.com/v1",
            com.accounthub.app.domain.adapter.providerApiRoot(proxyV1Beta, RelayRoute.CHAT).build().toString(),
        )
        assertEquals(
            "https://proxy.example.com/v1",
            com.accounthub.app.domain.adapter.providerApiRoot(proxyV1Beta, RelayRoute.MESSAGES).build().toString(),
        )
        val proxyV1 = com.accounthub.app.domain.adapter.providerBase("https://proxy.example.com/v1")
        assertEquals(
            "https://proxy.example.com/v1beta",
            com.accounthub.app.domain.adapter.providerApiRoot(proxyV1, RelayRoute.GEMINI).build().toString(),
        )
        val officialGoogle = com.accounthub.app.domain.adapter.providerBase("https://generativelanguage.googleapis.com/v1")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1",
            com.accounthub.app.domain.adapter.providerApiRoot(officialGoogle, RelayRoute.GEMINI).build().toString(),
        )
    }

    @Test
    fun tokenRunwayFromBalanceGuardsNonFiniteAndOverflowValues() {
        val tinyRate = com.accounthub.app.domain.estimator.ModelRate("USD", inputPerMillion = 1e-12, outputPerMillion = 1e-12)
        assertNull(TokenRunwayEstimator.fromBalance(Double.NaN, "USD", tinyRate, 0.25))
        assertNull(TokenRunwayEstimator.fromBalance(Double.POSITIVE_INFINITY, "USD", tinyRate, 0.25))
        assertNull(TokenRunwayEstimator.fromBalance(1e30, "USD", tinyRate, 0.25))
    }

    @Test
    fun resetDetectorHandlesNullLastObservedAndExpiredUnperiodedReset() {
        val prevNoLastObserved = com.accounthub.app.domain.model.QuotaWindow(
            id = "w1",
            label = "Daily",
            percent = 40,
            lastObservedPercent = null,
            periodMs = 60_000L,
            resetAtEpochMs = null,
        )
        val jumped = com.accounthub.app.domain.estimator.ResetDetector.observe(
            prevNoLastObserved,
            com.accounthub.app.domain.model.QuotaWindow(id = "w1", label = "Daily", percent = 90),
            now = 10_000L,
        )
        assertTrue(jumped.justReset)
        assertEquals(70_000L, jumped.resetAtEpochMs)

        val prevExpiredNoPeriod = com.accounthub.app.domain.model.QuotaWindow(
            id = "w2",
            label = "Custom",
            percent = 30,
            lastObservedPercent = 30,
            periodMs = null,
            resetAtEpochMs = 5_000L,
        )
        val afterExpiry = com.accounthub.app.domain.estimator.ResetDetector.observe(
            prevExpiredNoPeriod,
            com.accounthub.app.domain.model.QuotaWindow(id = "w2", label = "Custom", percent = 30),
            now = 6_000L,
        )
        assertTrue(afterExpiry.justReset)
        assertNull(afterExpiry.resetAtEpochMs)
    }
}
