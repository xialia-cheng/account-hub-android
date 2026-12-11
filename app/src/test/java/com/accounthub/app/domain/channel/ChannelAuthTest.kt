package com.accounthub.app.domain.channel

import com.accounthub.app.domain.model.Credentials
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelAuthTest {
    @Test
    fun qoderAcceptsBothTokenFieldsAndWaitsOnEmptyValue() = runBlocking {
        for (field in listOf("token", "access_token")) {
            val auth = authWithResponses(
                404 to "",
                200 to """{"access_token":""}""",
                200 to """{"$field":"test-token","expires_at":1800000000}""",
            )
            val tokens = auth.pollPkceToken(Channel.QODER, "verifier", "nonce", intervalSeconds = 0)
            assertEquals("test-token", tokens.accessToken)
            assertEquals(1_800_000_000_000L, tokens.expiresAtEpochMs)
            assertFalse(auth.canRefresh(Channel.QODER))
        }
    }

    @Test
    fun qoderUsesTheSameRegionForBrowserPollingAndAccountIdentity() = runBlocking {
        val observed = mutableListOf<okhttp3.Request>()
        val auth = authWithResponses(
            200 to """{"token":"fixture-token"}""",
            200 to """{"data":{"id":"upstream-account","userType":"personal_standard"}}""",
            200 to """{"assistant":[{"key":"usable","enable":true},{"key":"disabled","enable":false}]}""",
            200 to """{"choices":[{"message":{"content":"ok"}}]}""",
            observe = { observed.add(it) },
        )
        val flow = ChannelSignInFlow(auth)
        val login = flow.begin(Channel.QODER, "cn") as ChannelSignIn.AwaitingPoll
        assertTrue(login.authorizationUrl.startsWith("https://qoder.com.cn/device/selectAccounts?"))
        val tokens = auth.pollPkceToken(Channel.QODER, login.verifier, login.nonce, intervalSeconds = 0, region = "cn")
        val upstream = ChannelUpstream(auth)
        val credentials = flow.credentials(tokens, "cn")
        assertEquals(listOf("usable"), upstream.discoverModels(Channel.QODER, "local-account", credentials))
        assertNull(upstream.probe(Channel.QODER, "local-account", credentials, "usable"))
        assertEquals(listOf("openapi.qoder.com.cn", "openapi.qoder.com.cn", "gateway.qoder.com.cn", "gateway.qoder.com.cn"), observed.map { it.url.host })
        assertEquals("Bearer fixture-token", observed[1].header("Authorization"))
        assertTrue(observed[2].header("Authorization").orEmpty().startsWith("Bearer COSY."))
        assertEquals("1", observed[2].url.queryParameter("Encode"))
        assertEquals("upstream-account", observed[3].header("cosy-user"))
    }

    @Test
    fun qoderRejectsExpiredIdentityBeforeInference() = runBlocking {
        val upstream = ChannelUpstream(authWithResponses(200 to """{"code":"105","message":"Login expired"}"""))
        assertEquals(QODER_LOGIN_EXPIRED, upstream.probe(Channel.QODER, "account", Credentials(channelAccessToken = "test-token"), "model"))
    }

    @Test
    fun codexRequiresAnExactCallbackAndStateBeforeExchanging() {
        val channel = Channel.CODEX
        val auth = authWithResponses()
        val redirect = (channel.oauth as OAuthSpec.PkceLoopback).redirectUri
        assertEquals("test-code", auth.extractCallbackCode(channel, "$redirect?code=test-code&state=expected", "expected"))
        val invalidCallbacks = listOf(
            "test-code",
            "$redirect?code=test-code",
            "$redirect?code=test-code&state=stale",
            "$redirect?code=test-code&state=expected&state=stale",
            "https://example.test/auth/callback?code=test-code&state=expected",
        )
        for (callback in invalidCallbacks) {
            assertThrows(ChannelAuthException::class.java) {
                auth.extractCallbackCode(channel, callback, "expected")
            }
        }
    }

    @Test
    fun copilotReportsFailureAfterGitHubAuthorization() {
        val flow = ChannelSignInFlow(authWithResponses(403 to """{"token":"must-not-be-accepted"}"""))
        val error = assertThrows(ChannelAuthException::class.java) {
            runBlocking { flow.normalize(Channel.COPILOT, ChannelTokens("test-github-token", null, null)) }
        }
        assertEquals(403, error.statusCode)
        assertTrue(error.message.orEmpty().contains("GitHub 已授权"))
    }

    @Test
    fun devicePollingWaitsAndReportsExpiredOrDenied() = runBlocking {
        val challenge = DeviceCodeChallenge("device", "user", "https://example.test", 30, 0)
        val pending = authWithResponses(
            400 to """{"error":"authorization_pending"}""",
            200 to """{"access_token":"device-token"}""",
        )
        assertEquals("device-token", pending.pollDeviceToken(Channel.KIMI, challenge).accessToken)
        for ((error, message) in listOf("expired_token" to "设备码已过期", "access_denied" to "授权被拒绝")) {
            val auth = authWithResponses(400 to """{"error":"$error"}""")
            assertThrows(ChannelAuthException::class.java) {
                runBlocking { auth.pollDeviceToken(Channel.GROK, challenge) }
            }.let { failure ->
                assertTrue(failure.message.orEmpty().contains(message))
            }
        }
    }

    @Test
    fun verificationRejectsHttpSuccessWithoutAnInferenceResponse() = runBlocking {
        val credentials = Credentials(channelAccessToken = "test-token")
        val errorFrame = """data: {"statusCodeValue":403,"body":"forbidden"}""" + "\n\n"
        val rejected = ChannelUpstream(authWithResponses(qoderIdentity, 200 to errorFrame))
        assertEquals(
            "Qoder 拒绝访问，请检查账号区域及模型权限",
            rejected.probe(Channel.QODER, "account", credentials, "test-model"),
        )

        val empty = ChannelUpstream(authWithResponses(200 to "{}"))
        assertTrue(empty.probe(Channel.KIMI, "account", credentials, "test-model").orEmpty().contains("未返回有效"))

        val valid = ChannelUpstream(authWithResponses(200 to """{"choices":[{"message":{"content":"hi"}}]}"""))
        assertNull(valid.probe(Channel.KIMI, "account", credentials, "test-model"))
    }

    @Test
    fun modelDiscoveryUsesRoutingKeysAndKeepsEmptyListsEmpty() = runBlocking {
        val credentials = Credentials(channelAccessToken = "test-token")
        val qoder = ChannelUpstream(
            authWithResponses(
                qoderIdentity,
                200 to """{"data":{"models":[{"modelKey":"real-model","id":"display-only"},{"model_key":"real-model"}]}}""",
            ),
        )
        assertEquals(listOf("real-model"), qoder.discoverModels(Channel.QODER, "account", credentials))
        val trae = ChannelUpstream(authWithResponses(200 to """{"data":[]}"""))
        assertTrue(trae.discoverModels(Channel.TRAE, "account", credentials).isEmpty())
    }

    @Test
    fun modelDiscoveryRejectsHttpErrorsAndUnknownResponseShapes() {
        val credentials = Credentials(channelAccessToken = "test-token")
        val errors = listOf(
            403 to """{"data":[{"id":"unusable"}]}""",
            200 to """{"data":[{"label":"Display name only"}]}""",
            200 to """{"success":false,"data":[{"id":"unusable"}]}""",
        )
        for (response in errors) {
            val upstream = ChannelUpstream(authWithResponses(qoderIdentity, response))
            assertThrows(IllegalStateException::class.java) {
                runBlocking { upstream.discoverModels(Channel.QODER, "account", credentials) }
            }
        }
    }

    @Test
    fun qoderReportsExpiredLoginInModelLookupAndInference() = runBlocking {
        val expired = """{"code":"105","message":"Login expired"}"""
        val wrapped = """data: {"statusCodeValue":200,"body":$expired}""" + "\n\n"
        val credentials = Credentials(channelAccessToken = "test-token")
        val qoder = ChannelUpstream(authWithResponses(qoderIdentity, 200 to expired, 200 to wrapped, 200 to expired))

        assertEquals(QODER_LOGIN_EXPIRED, qoder.probe(Channel.QODER, "account", credentials, "model"))
        assertEquals(QODER_LOGIN_EXPIRED, qoder.probe(Channel.QODER, "account", credentials, "model"))
        val failure = assertThrows(IllegalStateException::class.java) {
            runBlocking { qoder.discoverModels(Channel.QODER, "account", credentials) }
        }
        assertEquals(QODER_LOGIN_EXPIRED, failure.message)
    }

    private val qoderIdentity = 200 to """{"id":"qoder-fixture","userType":"personal_standard"}"""

    private fun authWithResponses(
        vararg responses: Pair<Int, String>,
        observe: (okhttp3.Request) -> Unit = {},
    ): ChannelAuth {
        val queue = ArrayDeque(responses.toList())
        return ChannelAuth(
            OkHttpClient.Builder().addInterceptor { chain ->
                observe(chain.request())
                val (status, body) = checkNotNull(queue.removeFirstOrNull()) { "Unexpected authorization request" }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(status)
                    .message("Test response")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }.build(),
        )
    }
}
