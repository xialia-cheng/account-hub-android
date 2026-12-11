package com.accounthub.app.gateway

import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.domain.adapter.QuotaProbeAdapter
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.domain.model.RelayRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Proxy
import java.util.concurrent.TimeUnit

class RelayIntegrationTest {
    private val token = "local-test-token-local-test-token-123456"
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).callTimeout(8, TimeUnit.SECONDS).build()

    @Test
    fun occupiedPortReturnsAnErrorAndAllowsRebinding() = runBlocking {
        val relay = RelayServer(TestRepository(emptyList()), client)
        val loopback = java.net.InetAddress.getByName("127.0.0.1")
        val port = java.net.ServerSocket(0, 1, loopback).use { occupied ->
            val outcome = com.accounthub.app.util.runSuspendCatching { relay.start(occupied.localPort, token) }
            assertTrue(outcome.isFailure)
            assertEquals(null, relay.runningPort)
            occupied.localPort
        }
        try {
            assertEquals(port, relay.start(port, token))
        } finally {
            relay.stop()
        }
    }

    @Test
    fun modelListUsesDiscoveredIdsAndRespectsPoolAndExplicitAliases() = runBlocking {
        val discovered = upstream("discovered", 1).copy(modelAliases = emptyMap())
        val aliased = upstream("aliased", 2).copy(poolIds = setOf("other"))
        val relay = RelayServer(TestRepository(listOf(discovered, aliased)), client)
        relay.updateDiscoveredModels(discovered.id, listOf("real-model"))
        relay.updateDiscoveredModels(aliased.id, listOf("hidden-by-alias"))
        val port = relay.start(0, token)
        try {
            val request = Request.Builder()
                .url("http://127.0.0.1:$port/v1/models")
                .header("Authorization", "Bearer $token")
                .build()
            client.newCall(request).execute().use {
                assertEquals(200, it.code)
                val body = it.body!!.string()
                assertTrue(body.contains("\"id\":\"real-model\""))
                assertFalse(body.contains("\"id\":\"fast\""))
            }
            client.newCall(request.newBuilder().header("x-relay-pool", "other").build()).execute().use {
                assertEquals(200, it.code)
                val body = it.body!!.string()
                assertTrue(body.contains("\"id\":\"fast\""))
                assertFalse(body.contains("hidden-by-alias"))
            }
        } finally {
            relay.stop()
        }
    }

    @Test
    fun nativeForwardingRequiresLocalTokenAndRecordsResolvedModel() = runBlocking {
        MockWebServer().use { primary ->
            MockWebServer().use { secondary ->
                val repository = TestRepository(listOf(upstream("primary", 1), upstream("secondary", 2)))
                val relay = RelayServer(repository, mockHttp(mapOf("primary.test" to primary, "secondary.test" to secondary)))
                val port = relay.start(0, token)
                try {
                    primary.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "2"))
                    secondary.enqueue(MockResponse().setBody("""{"model":"real-model","usage":{"prompt_tokens":12,"completion_tokens":3}}"""))
                    val request = post(port, stream = false)
                    client.newCall(request.newBuilder().removeHeader("Authorization").build()).execute().use {
                        assertEquals(401, it.code)
                    }
                    assertEquals(0, primary.requestCount)
                    client.newCall(request).execute().use {
                        assertEquals(200, it.code)
                        assertTrue(it.body!!.string().contains("real-model"))
                    }
                    val sent = secondary.takeRequest(3, TimeUnit.SECONDS)!!
                    assertEquals("/v1/chat/completions", sent.path)
                    assertEquals("Bearer key-for-secondary", sent.getHeader("Authorization"))
                    assertTrue(sent.body.readUtf8().contains("\"model\":\"real-model\""))
                    assertEquals(1, primary.requestCount)
                    val log = kotlinx.coroutines.withTimeout(5_000) {
                        while (repository.logs.value.none { it.statusCode == 200 }) {
                            kotlinx.coroutines.delay(20)
                        }
                        repository.logs.value.single { it.statusCode == 200 }
                    }
                    assertEquals("real-model", log.resolvedModel)
                    assertEquals("fast", log.requestedAlias)
                    assertEquals(12, log.promptTokens)
                    assertEquals(3, log.completionTokens)
                } finally {
                    relay.stop()
                }
            }
        }
    }

    @Test
    fun emptyStreamFailsOverButStreamWithFirstEventNeverSwitches() = runBlocking {
        MockWebServer().use { primary ->
            MockWebServer().use { secondary ->
                val upstreams = mapOf("primary.test" to primary, "secondary.test" to secondary)
                val accounts = listOf(upstream("primary", 1), upstream("secondary", 2))
                val relay = RelayServer(TestRepository(accounts), mockHttp(upstreams))
                val port = relay.start(0, token)
                try {
                    primary.enqueue(eventStream(""))
                    secondary.enqueue(eventStream("data: {\"id\":\"fallback\"}\n\ndata: [DONE]\n\n"))
                    client.newCall(post(port, true)).execute().use {
                        assertEquals(200, it.code)
                        assertTrue(it.body!!.string().contains("fallback"))
                    }
                    assertEquals(1, secondary.requestCount)
                } finally {
                    relay.stop()
                }

                val nextRelay = RelayServer(TestRepository(accounts), mockHttp(upstreams))
                val nextPort = nextRelay.start(0, token)
                try {
                    primary.enqueue(eventStream("data: {\"id\":\"committed\"}\n\ndata: incomplete"))
                    secondary.enqueue(eventStream("data: {\"id\":\"wrong\"}\n\n"))
                    client.newCall(post(nextPort, true)).execute().use {
                        assertEquals(200, it.code)
                        val stream = it.body!!.source()
                        assertEquals("data: {\"id\":\"committed\"}", stream.readUtf8Line())
                        val remainder = runCatching { stream.readUtf8() }.getOrNull().orEmpty()
                        assertFalse(remainder.contains("wrong"))
                    }
                    assertEquals(1, secondary.requestCount)
                } finally {
                    nextRelay.stop()
                }
            }
        }
    }

    @Test
    fun responsesRouteTranslatesAChatStreamAndRejectsStatefulFollowUpOnThatUpstream() = runBlocking {
        MockWebServer().use { upstream ->
            val account = upstream("primary", 1).copy(
                enabledRoutes = setOf(RelayRoute.RESPONSES),
                upstreamRoutes = setOf(RelayRoute.CHAT),
            )
            val repository = TestRepository(listOf(account))
            val relay = RelayServer(repository, mockHttp(mapOf("primary.test" to upstream)))
            val port = relay.start(0, token)
            val mediaType = "application/json".toMediaType()
            val request = Request.Builder()
                .url("http://127.0.0.1:$port/v1/responses")
                .header("Authorization", "Bearer $token")
                .header("session_id", "responses-test")
                .post("""{"model":"fast","input":"hello","instructions":"Use SI units","stream":true}""".toRequestBody(mediaType))
                .build()
            try {
                upstream.enqueue(
                    eventStream(
                        "data: {\"id\":\"chat_test\",\"model\":\"real-model\",\"choices\":[{\"delta\":{\"content\":\"answer\"},\"finish_reason\":\"stop\"}]}\n\n" +
                            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":4}}\n\n" +
                            "data: [DONE]\n\n",
                    ),
                )
                client.newCall(request).execute().use { response ->
                    assertEquals(200, response.code)
                    val sse = response.body!!.string()
                    assertTrue(sse.contains("event: response.output_text.delta"))
                    assertTrue(sse.contains("event: response.completed"))
                    assertTrue(sse.contains("\"total_tokens\":14"))
                }
                val sent = upstream.takeRequest(3, TimeUnit.SECONDS)!!
                assertEquals("/v1/chat/completions", sent.path)
                val translated = parseObject(sent.body.readUtf8())
                assertTrue(translated.bool("stream"))
                assertTrue(translated.requiredObject("stream_options").bool("include_usage"))
                assertEquals("developer", translated.objects("messages").first().text("role"))

                val followUp = request.newBuilder()
                    .post("""{"model":"fast","input":"continue","previous_response_id":"resp_chat_test","stream":true}""".toRequestBody(mediaType))
                    .build()
                client.newCall(followUp).execute().use { assertEquals(503, it.code) }
                assertEquals(1, upstream.requestCount)
            } finally {
                relay.stop()
            }
            assertEquals(10, repository.logs.value.single { it.statusCode == 200 }.promptTokens)
        }
    }

    @Test
    fun topLevelResponsesRateLimitBeforeFirstFrameRetriesAndLaterErrorStaysOnStream() = runBlocking {
        MockWebServer().use { primary ->
            MockWebServer().use { secondary ->
                val accounts = listOf(upstream("primary", 1), upstream("secondary", 2))
                    .map { it.copy(upstreamRoutes = setOf(RelayRoute.RESPONSES)) }
                val relay = RelayServer(TestRepository(accounts), mockHttp(mapOf("primary.test" to primary, "secondary.test" to secondary)))
                val port = relay.start(0, token)
                try {
                    primary.enqueue(eventStream("data: {\"type\":\"error\",\"code\":\"rate_limit_exceeded\"}\n\n"))
                    secondary.enqueue(
                        eventStream(
                            "data: {\"type\":\"response.created\",\"response\":{\"id\":\"resp_fallback\",\"model\":\"real-model\"}}\n\n" +
                                "data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"server_error\"}}}\n\n",
                        ),
                    )
                    client.newCall(post(port, stream = true)).execute().use { response ->
                        assertEquals(200, response.code)
                        val sse = response.body!!.string()
                        assertTrue(sse.contains("resp_fallback"))
                        assertTrue(sse.contains("server_error"))
                        assertFalse(sse.contains("[DONE]"))
                    }
                    assertEquals(1, primary.requestCount)
                    val requested = secondary.takeRequest(3, TimeUnit.SECONDS)!!
                    assertEquals("/v1/responses", requested.path)
                    assertTrue(parseObject(requested.body.readUtf8()).bool("stream"))
                } finally {
                    relay.stop()
                }
            }
        }
    }

    @Test
    fun deepSeekAndNanoGptUseCorrectBillingPathsAndTypes() = runBlocking {
        MockWebServer().use { server ->
            val probe = QuotaProbeAdapter(mockHttp(mapOf("primary.test" to server)))
            server.enqueue(MockResponse().setBody("""{"balance_infos":[{"currency":"CNY","total_balance":"17.25"}]}"""))
            val base = upstream("primary", 1)
            val balance = probe.probe(base.copy(billingProbeType = BillingProbe.DEEPSEEK), "secret")
            assertEquals(17.25, balance.balances.single().amount, 0.0)
            assertEquals("CNY", balance.balances.single().currency)
            assertEquals("/user/balance", server.takeRequest(3, TimeUnit.SECONDS)?.path)

            server.enqueue(MockResponse().setBody("""{"limits":{"weeklyInputTokens":60000000},"weeklyInputTokens":{"remaining":30000000,"resetAt":1797000000000}}"""))
            val windows = probe.probe(base.copy(baseUrl = "https://primary.test/api/v1", billingProbeType = BillingProbe.NANOGPT), "secret").windows
            assertEquals("/api/subscription/v1/usage", server.takeRequest(3, TimeUnit.SECONDS)?.path)
            assertEquals(50, windows.single().percent)
            assertEquals(1797000000000L, windows.single().resetAtEpochMs)
        }
    }

    private fun eventStream(body: String) = MockResponse().addHeader("Content-Type", "text/event-stream").setBody(body)

    private fun post(port: Int, stream: Boolean) = Request.Builder()
        .url("http://127.0.0.1:$port/v1/chat/completions")
        .header("Authorization", "Bearer $token")
        .post("""{"model":"fast","messages":[{"role":"user","content":"hello"}],"stream":$stream}""".toRequestBody("application/json".toMediaType()))
        .build()

    private fun mockHttp(upstream: Map<String, MockWebServer>): OkHttpClient = client.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request()
            val destination = upstream.getValue(request.url.host).url(request.url.encodedPath)
            chain.proceed(request.newBuilder().url(destination).build())
        }
        .build()

    private fun upstream(id: String, rank: Int) = Account(
        id, "custom", id, Category.API, AuthType.API_KEY, baseUrl = "https://$id.test/v1",
        relayEnabled = true, enabledRoutes = setOf(RelayRoute.CHAT), modelAliases = mapOf("fast" to "real-model"),
        popularityRank = rank,
    )

    private class TestRepository(initial: List<Account>) : AccountRepository {
        override val accounts = MutableStateFlow(initial)
        val logs = MutableStateFlow(emptyList<RelayLog>())
        override fun logs(limit: Int) = logs
        override suspend fun find(id: String) = accounts.value.firstOrNull { it.id == id }
        override suspend fun credentials(id: String) = Credentials(apiKey = "key-for-$id")
        override suspend fun findWithCredentials(id: String) = find(id)?.let { it to credentials(id) }
        override suspend fun save(account: Account, credentials: Credentials?) = error("Unexpected write")
        override suspend fun replaceCredentials(id: String, expected: Credentials, replacement: Credentials) = error("Unexpected write")
        override suspend fun updateQuotas(id: String, checkedAt: Long, transform: suspend (Account) -> List<QuotaWindow>?) = error("Unexpected write")
        override suspend fun updateRelayWindows(id: String, windows: List<QuotaWindow>) = Unit
        override suspend fun delete(id: String) = error("Unexpected delete")
        override suspend fun relayAccounts() = accounts.value
        override suspend fun log(log: RelayLog) {
            logs.value += log
        }
        override suspend fun tokensUsed(id: String, after: Long, until: Long, modelId: String?) = 0L
    }

    @Test
    fun schedulerForgetAndSseCrlfAndTruncatedEventBehaveSafely() {
        var nowMs = Long.MAX_VALUE - 500L
        val scheduler = com.accounthub.app.gateway.AccountScheduler(clock = { nowMs })
        val account = com.accounthub.app.domain.model.Account(
            id = "acc-edge",
            presetId = "openai",
            title = "Edge",
            category = com.accounthub.app.domain.model.Category.API,
            authType = com.accounthub.app.domain.model.AuthType.API_KEY,
            baseUrl = "https://api.example.com/v1",
        )
        val candidate = com.accounthub.app.gateway.AccountScheduler.Candidate(
            account = account,
            route = com.accounthub.app.domain.model.RelayRoute.CHAT,
            hops = 0,
            model = "gpt-4o",
        )
        val lease = requireNotNull(scheduler.acquire(listOf(candidate), null))
        lease.coolDown(60_000L)
        org.junit.Assert.assertTrue((scheduler.snapshot()["acc-edge"]?.cooldownRemainingMs ?: 0L) > 0L)
        lease.close()
        lease.close()
        org.junit.Assert.assertEquals(0, scheduler.snapshot()["acc-edge"]?.inflight)
        scheduler.forgetAccount("acc-edge")
        org.junit.Assert.assertNull(scheduler.snapshot()["acc-edge"])

        val validSse = "event: msg\r\ndata: line1\r\ndata: line2\r\n\r\n"
        val reader = com.accounthub.app.gateway.SseReader(okio.Buffer().writeUtf8(validSse))
        val frame = requireNotNull(reader.read())
        org.junit.Assert.assertEquals("msg", frame.event)
        org.junit.Assert.assertEquals("line1\nline2", frame.data)
        org.junit.Assert.assertNull(reader.read())

        val truncatedReader = com.accounthub.app.gateway.SseReader(okio.Buffer().writeUtf8("data: partial\n"))
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            truncatedReader.read()
        }
    }
}
