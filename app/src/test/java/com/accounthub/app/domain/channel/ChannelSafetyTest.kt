package com.accounthub.app.domain.channel

import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.RelayRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelSafetyTest {

    private val auth = ChannelAuth(OkHttpClient())
    private val upstream = ChannelUpstream(auth)

    @Test
    fun requestRejectsCrlfTokenInjection() {
        val creds = Credentials(channelAccessToken = "valid-token\r\nX-Injected: evil")
        assertThrows(IllegalArgumentException::class.java) {
            upstream.request(
                channel = Channel.CODEX,
                accountId = "acc-1",
                credentials = creds,
                route = RelayRoute.CHAT,
                body = buildJsonObject { put("model", "gpt-5") },
                stream = false,
            )
        }
    }

    @Test
    fun modelsRequestRejectsCrlfTokenInjection() {
        val creds = Credentials(channelAccessToken = "bad\ntoken", channelRegion = "cn")
        assertThrows(IllegalArgumentException::class.java) {
            upstream.modelsRequest(Channel.TRAE, "acc-2", creds)
        }
    }

    @Test
    fun qoderNonStreamingAggregatesSseEnvelopeFrames() {
        val decoder = ChannelStreamDecoder(Channel.QODER)
        val frames = sequenceOf(
            SseFrameLike(
                event = null,
                data = """{"statusCodeValue":"200","body":"{\"id\":\"q1\",\"model\":\"qoder-model\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hello \"}}]}"}""",
            ),
            SseFrameLike(
                event = null,
                data = """{"statusCodeValue":"200","body":"{\"id\":\"q1\",\"model\":\"qoder-model\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"world!\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2}}"}""",
            ),
            SseFrameLike(event = null, data = """{"statusCodeValue":"200","body":"[DONE]"}"""),
        )
        val result = decoder.aggregateChatCompletion("qoder-model", frames)
        assertEquals("chat.completion", result["object"]?.jsonPrimitive?.content)
        val choices = result["choices"] as JsonArray
        val message = (choices.first() as JsonObject)["message"]!!.jsonObject
        assertEquals("assistant", message["role"]?.jsonPrimitive?.content)
        assertEquals("Hello world!", message["content"]?.jsonPrimitive?.content)
        assertEquals("stop", (choices.first() as JsonObject)["finish_reason"]?.jsonPrimitive?.content)
        assertTrue(result.containsKey("usage"))
    }

    @Test
    fun qoderNonStreamingSurfacesUpstreamEnvelopeError() {
        val decoder = ChannelStreamDecoder(Channel.QODER)
        val frames = sequenceOf(
            SseFrameLike(
                event = null,
                data = """{"statusCodeValue":"429","body":"rate limit exceeded"}""",
            ),
        )
        assertThrows(IllegalStateException::class.java) {
            decoder.aggregateChatCompletion("qoder-model", frames)
        }
    }
}
