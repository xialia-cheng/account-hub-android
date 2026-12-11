package com.accounthub.app.domain

import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.data.repository.CredentialDecryptionException
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.channel.ChannelAuth
import com.accounthub.app.domain.channel.ChannelStreamDecoder
import com.accounthub.app.domain.channel.ChannelUpstream
import com.accounthub.app.domain.channel.SseFrameLike
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.gateway.RelayServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Proxy
import java.util.concurrent.TimeUnit

class ChannelAndHardeningTest {
    private val localToken = "local-test-token-local-test-token-123456"
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).callTimeout(8, TimeUnit.SECONDS).build()

    private fun qoderIdentity(request: Request): Response {
        assertEquals("/api/v1/userinfo", request.url.encodedPath)
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body("""{"id":"qoder-fixture"}""".toResponseBody()).build()
    }

    @Test
    fun channelUpstreamRewritesTraeDeveloperRoleAndRejectsInvalidToken() {
        val upstream = ChannelUpstream(ChannelAuth(client))
        val body = buildJsonObject {
            put("model", "claude-3-7-sonnet")
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "developer")
                            put("content", "Be concise")
                        },
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", "Hello")
                        },
                    )
                },
            )
        }
        val req = upstream.request(
            channel = Channel.TRAE,
            accountId = "acc-trae",
            credentials = Credentials(channelAccessToken = "valid-trae-token", channelRegion = "intl"),
            route = RelayRoute.CHAT,
            body = body,
            stream = true,
        )
        assertEquals("Cloud-IDE-JWT valid-trae-token", req.header("Authorization"))
        assertEquals("valid-trae-token", req.header("x-ide-token"))
        val buffer = okio.Buffer()
        req.body!!.writeTo(buffer)
        val parsed = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
        val roles = parsed["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("system", "user"), roles)

        assertThrows(IllegalArgumentException::class.java) {
            upstream.request(
                channel = Channel.TRAE,
                accountId = "acc-trae",
                credentials = Credentials(channelAccessToken = "bad\ntoken"),
                route = RelayRoute.CHAT,
                body = body,
                stream = false,
            )
        }
    }

    @Test
    fun qoderSessionMapIsSafeUnderConcurrentRequests() {
        runBlocking {
            val lookup = client.newBuilder().addInterceptor { chain -> qoderIdentity(chain.request()) }.build()
            val upstream = ChannelUpstream(ChannelAuth(lookup))
            val body = buildJsonObject {
                put("model", "qwen-coder")
                put(
                    "messages",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put("content", "ping")
                            },
                        )
                    },
                )
            }
            val jobs = (1..24).map { idx ->
                async(Dispatchers.Default) {
                    val req = upstream.request(
                        channel = Channel.QODER,
                        accountId = "qoder-${idx % 4}",
                        credentials = Credentials(channelAccessToken = "token-${idx % 4}"),
                        route = RelayRoute.CHAT,
                        body = body,
                        stream = true,
                    )
                    assertTrue(req.header("authorization")!!.startsWith("Bearer COSY."))
                }
            }
            jobs.awaitAll()
        }
    }

    @Test
    fun channelStreamDecoderParsesTraeAndQoderEnvelopes() {
        val trae = ChannelStreamDecoder(Channel.TRAE)
        assertTrue(trae.decode(SseFrameLike("metadata", "{}")).isEmpty())
        val chunkJson = trae.decode(SseFrameLike("output", """{"response":"Hi"}""")).single()
        val parsed = Json.parseToJsonElement(chunkJson).jsonObject
        assertEquals(
            "Hi",
            parsed["choices"]!!.jsonArray[0].jsonObject["delta"]!!.jsonObject["content"]!!.jsonPrimitive.content,
        )
        assertEquals(listOf("[DONE]"), trae.decode(SseFrameLike("done", "")))

        val qoder = ChannelStreamDecoder(Channel.QODER)
        val inner = """{"id":"q1","choices":[{"delta":{"content":"ok"}}]}"""
        val envelope = buildJsonObject {
            put("statusCodeValue", JsonPrimitive("200"))
            put("body", JsonPrimitive(inner))
        }.toString()
        assertEquals(listOf(inner), qoder.decode(SseFrameLike(null, envelope)))
        assertEquals(listOf("[DONE]"), qoder.decode(SseFrameLike(null, "[DONE]")))
        assertEquals(listOf(inner), qoder.decode(SseFrameLike(null, """{"statusCodeValue":200,"body":$inner}""")))
    }

    @Test
    fun relayExposesChannelModelsAggregatesQoderNonStreamingAndRecoversFromDecryptFailure() = runBlocking {
        MockWebServer().use { qoderServer ->
            MockWebServer().use { fallbackServer ->
                val brokenAcc = Account(
                    id = "broken",
                    presetId = "custom",
                    title = "Broken",
                    category = Category.API,
                    authType = AuthType.API_KEY,
                    baseUrl = "https://broken.test/v1",
                    relayEnabled = true,
                    enabledRoutes = setOf(RelayRoute.CHAT),
                    modelAliases = mapOf("broken-model" to "real"),
                    popularityRank = 1,
                )
                val qoderAcc = Account(
                    id = "qoder-1",
                    presetId = Channel.QODER.presetId,
                    title = "Qoder",
                    category = Category.AI_CODE,
                    authType = AuthType.WEB_TOTP,
                    baseUrl = "",
                    relayEnabled = true,
                    enabledRoutes = setOf(RelayRoute.CHAT),
                    upstreamRoutes = setOf(RelayRoute.CHAT),
                    modelAliases = mapOf("qoder-fast" to "qwen-coder"),
                    popularityRank = 2,
                )
                val chatFallbackAcc = Account(
                    id = "chat-2",
                    presetId = "custom",
                    title = "Fallback",
                    category = Category.API,
                    authType = AuthType.API_KEY,
                    baseUrl = "https://fallback.test/v1",
                    relayEnabled = true,
                    enabledRoutes = setOf(RelayRoute.CHAT),
                    modelAliases = mapOf("broken-model" to "real-ok"),
                    popularityRank = 3,
                )
                val repo = HardeningTestRepository(
                    accountsList = listOf(brokenAcc, qoderAcc, chatFallbackAcc),
                    brokenIds = setOf("broken"),
                )
                val http = client.newBuilder()
                    .addInterceptor { chain ->
                        val req = chain.request()
                        if (req.url.encodedPath == "/api/v1/userinfo") return@addInterceptor qoderIdentity(req)
                        val server = when {
                            req.url.host.contains("qoder") -> qoderServer
                            else -> fallbackServer
                        }
                        val target = server.url(req.url.encodedPath).newBuilder().query(req.url.encodedQuery).build()
                        chain.proceed(req.newBuilder().url(target).build())
                    }
                    .build()

                val relay = RelayServer(repo, http)
                val port = relay.start(0, localToken)
                try {
                    // 1. Channel account with blank baseUrl must appear in /v1/models
                    val modelsReq = Request.Builder()
                        .url("http://127.0.0.1:$port/v1/models")
                        .header("Authorization", "Bearer $localToken")
                        .get()
                        .build()
                    client.newCall(modelsReq).execute().use { resp ->
                        assertEquals(200, resp.code)
                        val body = resp.body!!.string()
                        assertTrue(body.contains("qoder-fast"))
                    }

                    // 2. Non-streaming request to Qoder aggregates SSE envelopes cleanly
                    val chunk1 = """{"id":"q-1","model":"qwen-coder","choices":[{"index":0,"delta":{"role":"assistant","content":"Hello "}}]}"""
                    val chunk2 = """{"id":"q-1","model":"qwen-coder","choices":[{"index":0,"delta":{"content":"world"},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":2}}"""
                    val env1 = buildJsonObject {
                        put("statusCodeValue", JsonPrimitive("200"))
                        put("body", JsonPrimitive(chunk1))
                    }.toString()
                    val env2 = buildJsonObject {
                        put("statusCodeValue", JsonPrimitive("200"))
                        put("body", JsonPrimitive(chunk2))
                    }.toString()
                    qoderServer.enqueue(
                        MockResponse()
                            .addHeader("Content-Type", "text/event-stream")
                            .setBody("data: $env1\n\ndata: $env2\n\ndata: [DONE]\n\n"),
                    )
                    val qoderReq = Request.Builder()
                        .url("http://127.0.0.1:$port/v1/chat/completions")
                        .header("Authorization", "Bearer $localToken")
                        .post("""{"model":"qoder-fast","messages":[{"role":"user","content":"hi"}],"stream":false}""".toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(qoderReq).execute().use { resp ->
                        assertEquals(200, resp.code)
                        val json = Json.parseToJsonElement(resp.body!!.string()).jsonObject
                        val msg = json["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject
                        assertEquals("Hello world", msg["content"]!!.jsonPrimitive.content)
                        assertEquals(5, json["usage"]!!.jsonObject["prompt_tokens"]!!.jsonPrimitive.content.toInt())
                    }

                    // 3. Decryption failure on broken account fails over cleanly without crashing server
                    fallbackServer.enqueue(
                        MockResponse().setBody("""{"id":"ok-1","model":"real-ok","choices":[{"index":0,"message":{"role":"assistant","content":"recovered"},"finish_reason":"stop"}]}"""),
                    )
                    val failOverReq = Request.Builder()
                        .url("http://127.0.0.1:$port/v1/chat/completions")
                        .header("Authorization", "Bearer $localToken")
                        .post("""{"model":"broken-model","messages":[{"role":"user","content":"hi"}],"stream":false}""".toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(failOverReq).execute().use { resp ->
                        assertEquals(200, resp.code)
                        assertTrue(resp.body!!.string().contains("recovered"))
                        assertFalse(resp.body == null)
                    }

                    val rejected = """{"statusCodeValue":403,"body":{"message":"private upstream details"}}"""
                    val streamRequest = qoderReq.newBuilder()
                        .post(
                            """{"model":"qoder-fast","messages":[{"role":"user","content":"hi"}],"stream":true}"""
                                .toRequestBody("application/json".toMediaType()),
                        )
                        .build()
                    qoderServer.enqueue(
                        MockResponse()
                            .addHeader("Content-Type", "text/event-stream")
                            .setBody("data: $env1\n\ndata: $env2\n\ndata: [DONE]\n\ndata: $rejected\n\n"),
                    )
                    client.newCall(streamRequest).execute().use { resp ->
                        assertEquals(200, resp.code)
                        val events = resp.body!!.string()
                        assertTrue(events.contains("data: [DONE]"))
                        assertFalse(events.contains("Qoder 拒绝访问"))
                    }
                    qoderServer.enqueue(
                        MockResponse().addHeader("Content-Type", "text/event-stream")
                            .setBody("""data: {"statusCodeValue":400}""" + "\n\n"),
                    )
                    client.newCall(qoderReq).execute().use { resp ->
                        assertEquals(400, resp.code)
                        assertTrue(resp.body!!.string().contains("请核对所选模型"))
                    }
                    qoderServer.enqueue(
                        MockResponse().addHeader("Content-Type", "text/event-stream")
                            .setBody("data: $rejected\n\n"),
                    )
                    client.newCall(streamRequest).execute().use { resp ->
                        assertEquals(403, resp.code)
                        val error = resp.body!!.string()
                        assertTrue(error.contains("Qoder 拒绝访问"))
                        assertFalse(error.contains("private upstream details"))
                    }
                } finally {
                    relay.stop()
                }
            }
        }
    }

    private class HardeningTestRepository(
        accountsList: List<Account>,
        private val brokenIds: Set<String> = emptySet(),
    ) : AccountRepository {
        override val accounts = MutableStateFlow(accountsList)
        override fun logs(limit: Int) = MutableStateFlow(emptyList<RelayLog>())
        override suspend fun find(id: String) = accounts.value.firstOrNull { it.id == id }
        override suspend fun credentials(id: String): Credentials? {
            if (id in brokenIds) throw CredentialDecryptionException("Corrupted key")
            val acc = find(id) ?: return null
            return if (Channel.of(acc.presetId) != null) {
                Credentials(channelAccessToken = "channel-token-$id")
            } else {
                Credentials(apiKey = "api-key-$id")
            }
        }

        override suspend fun findWithCredentials(id: String): Pair<Account, Credentials>? =
            find(id)?.let { it to credentials(id)!! }

        override suspend fun save(account: Account, credentials: Credentials?) = Unit
        override suspend fun replaceCredentials(id: String, expected: Credentials, replacement: Credentials) = false
        override suspend fun updateQuotas(id: String, checkedAt: Long, transform: suspend (Account) -> List<QuotaWindow>?) = Unit
        override suspend fun updateRelayWindows(id: String, windows: List<QuotaWindow>) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun relayAccounts() = accounts.value
        override suspend fun log(log: RelayLog) = Unit
        override suspend fun tokensUsed(id: String, after: Long, until: Long, modelId: String?) = 0L
    }
}
