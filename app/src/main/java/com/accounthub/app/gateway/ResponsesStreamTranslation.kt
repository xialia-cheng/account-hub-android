package com.accounthub.app.gateway

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal class ChatToResponsesStream : StreamTranslation {
    private val tools = sortedMapOf<Int, ToolFragments>()
    private val parts = linkedMapOf<ResponseContentType, StringBuilder>()
    private var reasoningBuffer: StringBuilder? = null
    private var reasoningOutputIndex: Int? = null
    private var messageOutputIndex: Int? = null
    private var nextOutputIndex = 0
    private var source: StreamIdentity? = null
    private var sequence = 0
    private var finishReason: String? = null
    private var usage: Usage? = null
    override var completed = false
        private set

    override fun consume(frame: SseFrame): List<SseFrame> {
        if (completed || frame.isPing) return emptyList()
        if (frame.data == "[DONE]") return finish()

        val body = parseObject(frame.data)
        body.streamError()?.let { error ->
            completed = true
            return listOf(
                event("error") {
                    put("message", error.text("message") ?: "Upstream stream failed")
                    put("code", error["code"] ?: JsonNull)
                    put("param", error["param"] ?: JsonNull)
                },
            )
        }
        if (body.obj("usage") != null) usage = (usage ?: Usage()).merge(Usage.from(body))
        val choices = body.objects("choices")
        if (choices.size > 1) unsupported("Expected one streamed Chat choice")
        val choice = choices.firstOrNull() ?: return emptyList()
        return buildList {
            if (source == null) {
                source = StreamIdentity(
                    body.requiredText("id"),
                    body.requiredText("model"),
                    body.timestamp("created"),
                )
                add(responseEvent("created", "in_progress", emptyList()))
                add(responseEvent("in_progress", "in_progress", emptyList()))
            }
            choice.obj("delta")?.let { delta ->
                delta.text("reasoning_content")?.takeIf(String::isNotEmpty)?.let { appendReasoning(this, it) }
                for (type in ResponseContentType.entries) {
                    delta.text(type.chatField)?.takeIf(String::isNotEmpty)?.let { appendContent(this, type, it) }
                }
                for (call in delta.objects("tool_calls")) {
                    val index = call.integer("index") ?: unsupported("Tool delta is missing an index")
                    if (index >= MAX_STREAM_TOOLS || call.text("type")?.let { it != "function" } == true) {
                        unsupported("Unsupported streamed tool call")
                    }
                    tools.getOrPut(index) { ToolFragments() }.append(call.text("id"), call.obj("function"))
                }
            }
            finishReason = choice.text("finish_reason") ?: finishReason
        }
    }

    override fun end(): List<SseFrame> = if (source == null || finishReason == null) emptyList() else finish()

    private fun finish(): List<SseFrame> {
        if (source == null) unsupported("Chat stream is missing its start frame")
        val incompleteReason = when (finishReason) {
            "stop", "tool_calls" -> null
            "length" -> "max_output_tokens"
            "content_filter" -> "content_filter"
            else -> unsupported("Chat stream ended without a supported finish reason")
        }
        val toolCalls = if (incompleteReason == null) tools.values.map { it.finish() } else emptyList()
        val output = mutableListOf<JsonObject>()
        val status = if (incompleteReason == null) "completed" else "incomplete"
        val frames = buildList {
            reasoningBuffer?.let { buffer ->
                val text = buffer.toString()
                val rsIndex = reasoningOutputIndex ?: 0
                add(
                    event("response.reasoning_text.done") {
                        put("output_index", rsIndex)
                        put("item_id", reasoningId())
                        put("content_index", 0)
                        put("text", text)
                    },
                )
                add(
                    event("response.content_part.done") {
                        put("output_index", rsIndex)
                        put("item_id", reasoningId())
                        put("content_index", 0)
                        put("part", reasoningPart(text))
                    },
                )
                val item = reasoningItem(status, text)
                add(itemEvent("done", rsIndex, item))
                output.add(item)
            }
            val msgIndex = messageOutputIndex ?: 0
            parts.entries.forEachIndexed { index, (type, buffer) ->
                val value = buffer.toString()
                add(
                    contentEvent("${type.event}.done", msgIndex, index) {
                        put(type.field, value)
                        type.putLogprobs(this)
                    },
                )
                add(contentEvent("content_part.done", msgIndex, index) { put("part", type.part(value)) })
            }
            if (parts.isNotEmpty()) {
                val item = messageItem(status)
                add(itemEvent("done", msgIndex, item))
                output.add(item)
            }
            for (call in toolCalls) {
                val callId = call.requiredText("id")
                val function = call.requiredObject("function")
                val name = function.requiredText("name")
                val arguments = function.requiredText("arguments")
                val itemId = "fc_${requireNotNull(source).id}_${output.size}"
                val item = functionItem(itemId, callId, name, arguments, "completed")
                val index = output.size
                add(itemEvent("added", index, functionItem(itemId, callId, name, "", "in_progress")))
                add(functionEvent("delta", index, itemId) { put("delta", arguments) })
                add(
                    functionEvent("done", index, itemId) {
                        put("arguments", arguments)
                    },
                )
                add(itemEvent("done", index, item))
                output.add(item)
            }
            add(responseEvent(status, status, output, incompleteReason))
        }
        completed = true
        return frames
    }

    private fun appendReasoning(frames: MutableList<SseFrame>, delta: String) {
        val buffer = reasoningBuffer ?: run {
            val index = nextOutputIndex++
            reasoningOutputIndex = index
            frames += itemEvent("added", index, reasoningItem("in_progress", ""))
            frames += event("response.content_part.added") {
                put("output_index", index)
                put("item_id", reasoningId())
                put("content_index", 0)
                put("part", reasoningPart(""))
            }
            StringBuilder().also { reasoningBuffer = it }
        }
        if (buffer.length > MAX_STREAM_CONTENT - delta.length) unsupported("Streamed content exceeds its size limit")
        buffer.append(delta)
        val index = requireNotNull(reasoningOutputIndex)
        frames += event("response.reasoning_text.delta") {
            put("output_index", index)
            put("item_id", reasoningId())
            put("content_index", 0)
            put("delta", delta)
        }
    }

    private fun appendContent(frames: MutableList<SseFrame>, type: ResponseContentType, delta: String) {
        val msgIndex = messageOutputIndex ?: nextOutputIndex++.also { messageOutputIndex = it }
        val buffer = parts.getOrPut(type) {
            val index = parts.size
            if (index == 0) frames += itemEvent("added", msgIndex, messageItem("in_progress"))
            frames += contentEvent("content_part.added", msgIndex, index) { put("part", type.part("")) }
            StringBuilder()
        }
        if (buffer.length > MAX_STREAM_CONTENT - delta.length) unsupported("Streamed content exceeds its size limit")
        buffer.append(delta)
        frames += contentEvent("${type.event}.delta", msgIndex, parts.keys.indexOf(type)) {
            put("delta", delta)
            type.putLogprobs(this)
        }
    }

    private fun reasoningItem(status: String, text: String) = buildJsonObject {
        put("type", "reasoning")
        put("id", reasoningId())
        put("status", status)
        put("summary", JsonArray(emptyList()))
        val content = if (status == "in_progress") emptyList() else listOf(reasoningPart(text))
        put("content", JsonArray(content))
    }

    private fun reasoningPart(text: String) = buildJsonObject {
        put("type", "reasoning_text")
        put("text", text)
    }

    private fun reasoningId() = "rs_${requireNotNull(source).id}"

    private fun messageItem(status: String) = buildJsonObject {
        put("type", "message")
        put("id", messageId())
        put("role", "assistant")
        put("status", status)
        val content = if (status == "in_progress") emptyList() else parts.map { (type, value) -> type.part(value.toString()) }
        put("content", JsonArray(content))
    }

    private fun messageId() = "msg_${requireNotNull(source).id}"

    private fun responseEvent(
        phase: String,
        status: String,
        output: List<JsonObject>,
        incompleteReason: String? = null,
    ): SseFrame {
        val identity = requireNotNull(source)
        return event("response.$phase") {
            put(
                "response",
                buildJsonObject {
                    put("id", "resp_${identity.id}")
                    put("object", "response")
                    put("created_at", identity.created)
                    put("model", identity.model)
                    put("status", status)
                    put("output", JsonArray(output))
                    put("error", JsonNull)
                    put("incomplete_details", incompleteReason?.let { buildJsonObject { put("reason", it) } } ?: JsonNull)
                    put("usage", usage?.let(::responseUsage) ?: JsonNull)
                },
            )
        }
    }

    private fun itemEvent(phase: String, index: Int, item: JsonObject) =
        event("response.output_item.$phase") {
            put("output_index", index)
            put("item", item)
        }

    private fun contentEvent(phase: String, outputIndex: Int, index: Int, payload: JsonObjectBuilder.() -> Unit) =
        event("response.$phase") {
            put("output_index", outputIndex)
            put("item_id", messageId())
            put("content_index", index)
            payload()
        }

    private fun functionEvent(phase: String, index: Int, id: String, payload: JsonObjectBuilder.() -> Unit) =
        event("response.function_call_arguments.$phase") {
            put("output_index", index)
            put("item_id", id)
            payload()
        }

    private fun event(type: String, payload: JsonObjectBuilder.() -> Unit) = SseFrame.json(
        buildJsonObject {
            put("type", type)
            put("sequence_number", sequence++)
            payload()
        },
        type,
    )
}

internal class ResponsesToChatStream(private val includeUsage: Boolean) : StreamTranslation {
    private val toolIndices = mutableMapOf<String, Int>()
    private val emittedCalls = mutableSetOf<String>()
    private var source: StreamIdentity? = null
    override var completed = false
        private set

    override fun consume(frame: SseFrame): List<SseFrame> = buildList {
        if (completed || frame.isPing || frame.data == "[DONE]") return@buildList
        val body = parseObject(frame.data)
        val type = body.text("type") ?: frame.event ?: unsupported("Responses event is missing its type")
        if (type == "response.failed" || body.streamError() != null) {
            val error = body.streamError() ?: buildJsonObject { put("message", "Upstream Responses stream failed") }
            completed = true
            add(SseFrame.json(buildJsonObject { put("error", error) }))
            return@buildList
        }
        when (type) {
            "response.created", "response.in_progress" -> begin(this, body.requiredObject("response"))
            "response.output_item.added" -> {
                val item = body.requiredObject("item")
                when (item.text("type")) {
                    "function_call" -> toolIndex(item.requiredText("call_id"))
                    "message", "reasoning" -> Unit
                    else -> unsupported("Use a native route for this Responses output item")
                }
            }
            "response.output_text.delta" -> add(textDelta("content", body.requiredText("delta")))
            "response.refusal.delta" -> add(textDelta("refusal", body.requiredText("delta")))
            "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
                add(textDelta("reasoning_content", body.requiredText("delta")))
            "response.output_item.done" -> {
                val item = body.requiredObject("item")
                if (item.text("type") == "function_call" && item.text("status") != "incomplete") emitTool(this, item)
            }
            "response.completed", "response.incomplete" -> {
                val response = body.requiredObject("response")
                begin(this, response)
                val output = response.objects("output")
                if (output.any { it.text("type") !in setOf("message", "function_call", "reasoning") }) {
                    unsupported("Use a native route for this Responses output item")
                }
                val finishReason = if (type == "response.incomplete") {
                    when (response.obj("incomplete_details")?.text("reason")) {
                        "content_filter" -> "content_filter"
                        "max_output_tokens" -> "length"
                        else -> unsupported("Unsupported incomplete Responses reason")
                    }
                } else {
                    output.filter { it.text("type") == "function_call" }.forEach { emitTool(this, it) }
                    if (emittedCalls.isEmpty()) "stop" else "tool_calls"
                }
                add(chunk(buildJsonObject {}, finishReason))
                if (includeUsage && response.obj("usage") != null) {
                    add(chunk(buildJsonObject {}, finalUsage = Usage.from(response)))
                }
                add(SseFrame(data = "[DONE]"))
                completed = true
            }
            "response.output_text.annotation.added" -> Unit
        }
    }

    private fun begin(frames: MutableList<SseFrame>, response: JsonObject) {
        if (source != null) return
        source = StreamIdentity(response.requiredText("id"), response.requiredText("model"), response.timestamp("created_at"))
        frames += chunk(buildJsonObject { put("role", "assistant") })
    }

    private fun toolIndex(id: String): Int = toolIndices.getOrPut(id) {
        if (toolIndices.size >= MAX_STREAM_TOOLS) unsupported("Too many streamed tool calls")
        toolIndices.size
    }

    private fun emitTool(frames: MutableList<SseFrame>, item: JsonObject) {
        val callId = item.requiredText("call_id")
        if (callId in emittedCalls) return
        val arguments = (item.text("arguments") ?: "").ifEmpty { "{}" }
        if (arguments.length > MAX_STREAM_CONTENT) unsupported("Streamed tool arguments exceed their size limit")
        parseObject(arguments)
        val call = chatToolCall(callId, item.requiredText("name"), arguments)
        val indexed = JsonObject(call + ("index" to JsonPrimitive(toolIndex(callId))))
        frames += chunk(buildJsonObject { put("tool_calls", JsonArray(listOf(indexed))) })
        emittedCalls.add(callId)
    }

    private fun textDelta(field: String, value: String) = chunk(buildJsonObject { put(field, value) })

    private fun chunk(delta: JsonObject, finishReason: String? = null, finalUsage: Usage? = null): SseFrame {
        val identity = source ?: unsupported("Responses stream is missing its start event")
        return SseFrame.json(
            buildJsonObject {
                put("object", "chat.completion.chunk")
                put("id", identity.id)
                put("created", identity.created)
                put("model", identity.model)
                val choices = if (finalUsage != null) {
                    emptyList()
                } else {
                    listOf(
                        buildJsonObject {
                            put("index", 0)
                            put("delta", delta)
                            put("finish_reason", finishReason?.let(::JsonPrimitive) ?: JsonNull)
                        },
                    )
                }
                put("choices", JsonArray(choices))
                if (includeUsage) put("usage", finalUsage?.let(::chatUsage) ?: JsonNull)
            },
        )
    }
}

private data class StreamIdentity(val id: String, val model: String, val created: Long)

private enum class ResponseContentType(val event: String, val field: String, val chatField: String) {
    TEXT("output_text", "text", "content"),
    REFUSAL("refusal", "refusal", "refusal"),
    ;

    fun part(value: String) = buildJsonObject {
        put("type", event)
        put(field, value)
        if (this@ResponseContentType == TEXT) {
            put("annotations", JsonArray(emptyList()))
            putLogprobs(this)
        }
    }

    fun putLogprobs(builder: JsonObjectBuilder) {
        if (this == TEXT) builder.put("logprobs", JsonArray(emptyList()))
    }
}

private fun functionItem(id: String, callId: String, name: String, arguments: String, status: String) = buildJsonObject {
    put("type", "function_call")
    put("id", id)
    put("call_id", callId)
    put("name", name)
    put("arguments", arguments)
    put("status", status)
}

internal fun JsonObject.streamError(): JsonObject? = obj("error") ?: obj("response")?.obj("error")
    ?: takeIf { text("type") == "error" }

private fun JsonObject.timestamp(key: String): Long =
    (get(key) as? JsonPrimitive)?.longOrNull ?: System.currentTimeMillis() / 1000

private const val MAX_STREAM_TOOLS = 32
private const val MAX_STREAM_CONTENT = 4 * 1024 * 1024
