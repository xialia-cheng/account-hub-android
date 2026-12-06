package com.accounthub.app.gateway

import com.accounthub.app.domain.model.RelayRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsesStreamTranslationTest {
    @Test
    fun chatTextAndFragmentedToolsProduceOrderedResponsesEvents() {
        val stream = streamTranslation(RelayRoute.CHAT, RelayRoute.RESPONSES)
        val start = stream.consume(
            frame("""{"id":"upstream","model":"actual","created":2200000000,"choices":[{"delta":{"content":"Hello"}}]}"""),
        )
        assertEquals("response.created", start.first().event)
        assertEquals("Hello", parseObject(start.last().data).text("delta"))
        val first = stream.consume(
            frame("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_","function":{"name":"wea","arguments":"{\"ci"}}]}}]}"""),
        )
        val second = stream.consume(
            frame("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"1","function":{"name":"ther","arguments":"ty\":\"SZ\"}"}}]},"finish_reason":"tool_calls"}]}"""),
        )
        assertTrue(first.isEmpty())
        assertTrue(second.isEmpty())
        stream.consume(frame("""{"choices":[],"usage":{"prompt_tokens":13,"completion_tokens":5}}"""))
        val end = stream.consume(frame("[DONE]"))
        assertTrue(stream.completed)
        val events = (start + end).map { parseObject(it.data) }
        assertEquals(events.indices.toList(), events.map { it.integer("sequence_number") })
        val response = events.last().requiredObject("response")
        assertEquals("actual", response.text("model"))
        assertEquals("2200000000", response["created_at"].toString())
        assertEquals(18, response.requiredObject("usage").integer("total_tokens"))
        val call = response.objects("output").last()
        assertEquals("call_1", call.text("call_id"))
        assertEquals("weather", call.text("name"))
        assertEquals("SZ", parseObject(call.requiredText("arguments")).text("city"))
        assertEquals("response.completed", end.last().event)
    }

    @Test
    fun responsesToolsAreEmittedOnceAndChatUsageIsSeparate() {
        val stream = streamTranslation(RelayRoute.RESPONSES, RelayRoute.CHAT, includeChatUsage = true)
        startResponses(stream)
        val item = """{"id":"fc_1","type":"function_call","call_id":"call_1","name":"lookup","arguments":"{\"n\":1}","status":"completed"}"""
        stream.consume(frame("""{"type":"response.output_item.added","item":{"id":"fc_1","type":"function_call","call_id":"call_1","name":"lookup","arguments":""}}"""))
        assertTrue(stream.consume(frame("""{"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"{\"n\":"}""")).isEmpty())
        assertTrue(stream.consume(frame("""{"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"1}"}""")).isEmpty())
        val tool = stream.consume(frame("""{"type":"response.output_item.done","item":$item}""")).single()
        assertEquals("null", parseObject(tool.data)["usage"].toString())
        val call = parseObject(tool.data).objects("choices").single().requiredObject("delta").objects("tool_calls").single()
        assertEquals("call_1", call.text("id"))
        assertEquals(0, call.integer("index"))
        assertEquals("lookup", call.requiredObject("function").text("name"))
        val end = stream.consume(
            frame("""{"type":"response.completed","response":{"id":"resp_test","model":"actual","output":[$item],"usage":{"input_tokens":11,"output_tokens":7}}}"""),
        )
        assertEquals(3, end.size)
        assertEquals("tool_calls", parseObject(end.first().data).objects("choices").single().text("finish_reason"))
        assertEquals(18, parseObject(end[1].data).requiredObject("usage").integer("total_tokens"))
        assertEquals("[DONE]", end.last().data)
    }

    @Test
    fun responsesFailureAfterTextIsAnErrorWithoutASuccessfulTerminator() {
        val stream = streamTranslation(RelayRoute.RESPONSES, RelayRoute.CHAT)
        startResponses(stream)
        val text = stream.consume(frame("""{"type":"response.output_text.delta","delta":"partial"}""")).single()
        assertEquals("partial", parseObject(text.data).objects("choices").single().requiredObject("delta").text("content"))
        val error = stream.consume(
            frame("""{"type":"response.failed","response":{"error":{"code":"server_error","message":"Upstream did not finish"}}}"""),
        ).single()
        assertEquals("server_error", parseObject(error.data).requiredObject("error").text("code"))
        assertTrue(stream.completed)
        assertTrue(stream.consume(frame("[DONE]")).isEmpty())
    }

    @Test
    fun unfinishedChatToolDoesNotBecomeAnExecutableCall() {
        val stream = streamTranslation(RelayRoute.CHAT, RelayRoute.RESPONSES)
        stream.consume(
            frame("""{"id":"upstream","model":"actual","choices":[{"delta":{"refusal":"Partial refusal","tool_calls":[{"index":0,"id":"call","function":{"name":"lookup","arguments":"{"}}]},"finish_reason":"length"}]}"""),
        )
        val events = stream.consume(frame("[DONE]"))
        assertEquals("response.incomplete", events.last().event)
        val response = parseObject(events.last().data).requiredObject("response")
        assertEquals("max_output_tokens", response.requiredObject("incomplete_details").text("reason"))
        assertEquals("message", response.objects("output").single().text("type"))
        assertEquals("Partial refusal", response.objects("output").single().objects("content").single().text("refusal"))
    }

    @Test
    fun statelessConversionsSetStreamFlagsWithoutDroppingDeveloperOrParallelTools() {
        val translator = ProtocolTranslator()
        val responseRequest = translator.request(
            RelayRoute.CHAT,
            RelayRoute.RESPONSES,
            parseObject("""{"stream":true,"stream_options":{"include_usage":true},"messages":[{"role":"developer","content":"Instructions"}]}"""),
            "actual",
        )
        assertTrue(responseRequest.bool("stream"))
        assertEquals("false", responseRequest["store"].toString())
        assertNull(responseRequest["stream_options"])
        assertEquals("developer", responseRequest.objects("input").single().text("role"))

        val chatRequest = translator.request(
            RelayRoute.RESPONSES,
            RelayRoute.CHAT,
            parseObject(
                """{"stream":true,"input":[{"role":"developer","content":"Instructions"},{"type":"message","id":"msg_history","status":"completed","role":"assistant","content":[{"type":"output_text","text":"Checking"}]},{"type":"function_call","call_id":"a","name":"lookup","arguments":"{}"},{"type":"function_call","call_id":"b","name":"lookup","arguments":"{}"},{"type":"function_call_output","call_id":"a","output":"ok"},{"type":"function_call_output","call_id":"b","output":"ok"}]}""",
            ),
            "actual",
        )
        assertTrue(chatRequest.bool("stream"))
        assertTrue(chatRequest.requiredObject("stream_options").bool("include_usage"))
        val history = chatRequest.objects("messages")
        assertEquals(listOf("developer", "assistant", "tool", "tool"), history.map { it.text("role") })
        assertEquals("Checking", history[1].text("content"))
        assertEquals(listOf("a", "b"), history[1].objects("tool_calls").map { it.text("id") })
    }

    @Test
    fun chatUsageIsOmittedByDefaultAndResponsesCanEndWithContentFilter() {
        val stream = streamTranslation(RelayRoute.RESPONSES, RelayRoute.CHAT)
        startResponses(stream)
        val final = stream.consume(
            frame(
                """{"type":"response.incomplete","response":{"id":"resp_test","model":"actual","output":[],"incomplete_details":{"reason":"content_filter"},"usage":{"input_tokens":11,"output_tokens":2}}}""",
            ),
        )
        assertEquals(2, final.size)
        assertFalse(final.any { parseUsage(it) })
        assertEquals("content_filter", parseObject(final.first().data).objects("choices").single().text("finish_reason"))
    }

    private fun parseUsage(frame: SseFrame): Boolean = frame.data != "[DONE]" && parseObject(frame.data).obj("usage") != null

    private fun startResponses(stream: StreamTranslation) = stream.consume(
        frame("""{"type":"response.created","response":{"id":"resp_test","model":"actual","created_at":1700000000}}"""),
    )

    private fun frame(data: String) = SseFrame(data = data)
}
