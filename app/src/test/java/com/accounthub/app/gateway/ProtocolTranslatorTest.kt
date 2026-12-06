package com.accounthub.app.gateway

import com.accounthub.app.domain.model.RelayRoute
import okhttp3.Headers
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTranslatorTest {
    @Test
    fun developerRoleAndAliasSurviveResponsesToChatTransformation() {
        val converted = ProtocolTranslator().request(
            RelayRoute.RESPONSES,
            RelayRoute.CHAT,
            parseObject("""{"model":"alias","input":[{"role":"developer","content":"Use SI units"},{"role":"user","content":"Test"}]}"""),
            "real",
        )
        assertEquals("real", converted.text("model"))
        assertEquals("developer", converted.objects("messages")[0].text("role"))
    }

    @Test
    fun messagesThinkingBecomesChatReasoning() {
        val converted = ProtocolTranslator().request(
            RelayRoute.MESSAGES,
            RelayRoute.CHAT,
            parseObject("""{"model":"alias","messages":[{"role":"assistant","content":[{"type":"thinking","thinking":"first"},{"type":"text","text":"answer"}]}]}"""),
            "real",
        )
        assertEquals("first", converted.objects("messages").single().text("reasoning_content"))
    }

    @Test
    fun fragmentedToolCallIsEmittedOnlyAfterCompletingArgumentsAndNames() {
        val stream = streamTranslation(RelayRoute.CHAT, RelayRoute.MESSAGES)
        val first = stream.consume(
            SseFrame(
                data = """{"id":"chat1","model":"real","choices":[{"delta":{"reasoning_content":"first","tool_calls":[{"index":0,"id":"call_","function":{"name":"wea","arguments":"{\"ci"}}]}}]}""",
            ),
        )
        assertTrue(first.any { it.data.contains("thinking_delta") })
        assertFalse(first.any { it.data.contains("tool_use") })
        val second = stream.consume(
            SseFrame(
                data = """{"id":"chat1","model":"real","choices":[{"delta":{"tool_calls":[{"index":0,"id":"1","function":{"name":"ther","arguments":"ty\":\"SZ\"}"}}]},"finish_reason":"tool_calls"}]}""",
            ),
        )
        assertTrue(second.isEmpty())
        val end = stream.consume(SseFrame(data = "[DONE]"))
        assertTrue(end.any { it.data.contains("weather") && it.data.contains("call_1") })
        assertTrue(end.any { it.data.contains("partial_json") && it.data.contains("SZ") })
        assertEquals("message_stop", end.last().event)
        assertTrue(stream.completed)
    }

    @Test
    fun reverseStreamAggregatesToolsAndUsage() {
        val stream = streamTranslation(RelayRoute.MESSAGES, RelayRoute.CHAT)
        fun emit(data: String) = stream.consume(SseFrame(data = data))
        emit("""{"type":"message_start","message":{"id":"message","model":"real","usage":{"input_tokens":19}}}""")
        emit("""{"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"t","name":"weather","input":{}}}""")
        assertTrue(emit("""{"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"x\":"}}""").isEmpty())
        emit("""{"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"1}"}}""")
        val tool = emit("""{"type":"content_block_stop","index":2}""").single()
        assertTrue(tool.data.contains("weather"))
        emit("""{"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":4}}""")
        val end = emit("""{"type":"message_stop"}""")
        assertTrue(end[1].data.contains("\"total_tokens\":23"))
        assertEquals("[DONE]", end.last().data)
    }

    @Test
    fun geminiNativeBodyAndVersionedEndpointsAreKept() {
        assertEquals("/v1beta/models/gemini:streamGenerateContent", apiEndpoint("https://example.test/v1beta", RelayRoute.GEMINI, "gemini", true).encodedPath)
        assertEquals("/api/v3/chat/completions", apiEndpoint("https://example.test/api/v3", RelayRoute.CHAT, "m", false).encodedPath)
        assertNull(ProtocolTranslator().hops(RelayRoute.GEMINI, RelayRoute.MESSAGES, false))
    }

    @Test
    fun geminiTextAndTokenUsageTranslateWithoutDroppingRole() {
        val translator = ProtocolTranslator()
        val request = translator.request(
            RelayRoute.GEMINI,
            RelayRoute.CHAT,
            parseObject("""{"contents":[{"role":"user","parts":[{"text":"hello"}]}],"systemInstruction":{"parts":[{"text":"help"}]}}"""),
            "real",
        )
        assertEquals("developer", request.objects("messages").first().text("role"))
        val stream = streamTranslation(RelayRoute.GEMINI, RelayRoute.CHAT)
        val text = stream.consume(
            SseFrame(data = """{"candidates":[{"content":{"role":"model","parts":[{"text":"world"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":7,"candidatesTokenCount":5,"thoughtsTokenCount":3}}"""),
        )
        assertTrue(text.any { it.data.contains("world") })
        assertTrue(stream.end().any { it.data.contains("total_tokens") && it.data.contains("15") })
        assertTrue(stream.completed)
    }

    @Test
    fun sseReadsMultilineDataAndRateLimitsReadOpenAiDuration() {
        val reader = SseReader(Buffer().writeUtf8(": ping\r\n\r\nevent: result\r\nid: a\r\ndata: first\r\ndata: second\r\n\r\n"))
        assertEquals(SseFrame("result", "first\nsecond", "a"), reader.read())
        assertNull(reader.read())
        val headers = Headers.headersOf(
            "x-ratelimit-limit-tokens",
            "100",
            "x-ratelimit-remaining-tokens",
            "47",
            "x-ratelimit-reset-tokens",
            "1m2.5s",
        )
        val window = RateLimitHeaders.read(headers, "real", 1000).single()
        assertEquals(47, window.percent)
        assertEquals(63_500L, window.resetAtEpochMs)
    }
}
