package com.accounthub.app.gateway

import com.accounthub.app.domain.model.RelayRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal interface StreamTranslation {
    fun consume(frame: SseFrame): List<SseFrame>
    val completed: Boolean
    fun end(): List<SseFrame> = emptyList()
}

internal fun streamTranslation(
    from: RelayRoute,
    to: RelayRoute,
    includeChatUsage: Boolean? = null,
): StreamTranslation = when (from to to) {
    RelayRoute.CHAT to RelayRoute.MESSAGES -> ChatToMessages()
    RelayRoute.MESSAGES to RelayRoute.CHAT -> MessagesToChat(includeChatUsage ?: true)
    RelayRoute.GEMINI to RelayRoute.CHAT -> GeminiToChatStream(includeChatUsage ?: true)
    RelayRoute.CHAT to RelayRoute.GEMINI -> ChatToGeminiStream()
    RelayRoute.CHAT to RelayRoute.RESPONSES -> ChatToResponsesStream()
    RelayRoute.RESPONSES to RelayRoute.CHAT -> ResponsesToChatStream(includeChatUsage ?: false)
    else -> {
        if (from != to && from != RelayRoute.CHAT && to != RelayRoute.CHAT) {
            ChainedStreamTranslation(
                first = streamTranslation(from, RelayRoute.CHAT, includeChatUsage = true),
                second = streamTranslation(RelayRoute.CHAT, to, includeChatUsage = includeChatUsage ?: false),
            )
        } else {
            unsupported("Unsupported stream conversion")
        }
    }
}

private class ChainedStreamTranslation(
    private val first: StreamTranslation,
    private val second: StreamTranslation,
) : StreamTranslation {
    override val completed: Boolean
        get() = second.completed

    override fun consume(frame: SseFrame): List<SseFrame> = buildList {
        for (mid in first.consume(frame)) {
            addAll(second.consume(mid))
        }
    }

    override fun end(): List<SseFrame> = buildList {
        for (mid in first.end()) {
            addAll(second.consume(mid))
        }
        if (!second.completed) {
            addAll(second.end())
        }
    }
}

private class ChatToMessages : StreamTranslation {
    private val tools = sortedMapOf<Int, ToolFragments>()
    private var index = 0
    private var activeType: String? = null
    private var started = false
    private var finishReason: String? = null
    private var usage = Usage()
    override var completed = false
        private set

    override fun consume(frame: SseFrame): List<SseFrame> = buildList {
        if (completed || frame.isPing) return@buildList
        if (frame.data == "[DONE]") {
            if (!started || finishReason == null) unsupported("Chat stream ended before completion")
            addAll(finish())
            return@buildList
        }
        val data = parseObject(frame.data)
        if (data.streamError() != null) unsupported("Upstream returned a streaming error")
        usage = usage.merge(Usage.from(data))
        val choices = data.objects("choices")
        if (choices.size > 1) unsupported("Expected one streamed completion choice")
        val choice = choices.firstOrNull() ?: return@buildList
        if (!started) {
            val id = data.requiredText("id")
            val model = data.requiredText("model")
            add(
                messageEvent("message_start") {
                    put(
                        "message",
                        buildJsonObject {
                            put("id", id)
                            put("model", model)
                            put("type", "message")
                            put("role", "assistant")
                            put("content", JsonArray(emptyList()))
                            put("stop_reason", JsonNull)
                            put("stop_sequence", JsonNull)
                            put("usage", messagesUsage(usage))
                        },
                    )
                },
            )
            started = true
        }
        val delta = choice.obj("delta")
        delta?.text("reasoning_content")?.takeIf(String::isNotEmpty)?.let { textDelta(this, "thinking", it) }
        delta?.text("content")?.takeIf(String::isNotEmpty)?.let { textDelta(this, "text", it) }
        delta?.objects("tool_calls")?.forEach { call ->
            val i = call.integer("index") ?: unsupported("Tool delta is missing an index")
            if (i >= 128) unsupported("Too many streamed tool calls")
            val tool = tools.getOrPut(i) { ToolFragments() }
            tool.append(call.text("id"), call.obj("function"))
        }
        finishReason = choice.text("finish_reason") ?: finishReason
    }

    override fun end(): List<SseFrame> =
        if (!completed && started && finishReason != null) finish() else emptyList()

    private fun finish(): List<SseFrame> = buildList {
        closeBlock(this)
        for (tool in tools.values) {
            addToolBlock(index++, tool)
        }
        add(
            messageEvent("message_delta") {
                put(
                    "delta",
                    buildJsonObject {
                        put("stop_reason", messagesStop(finishReason))
                        put("stop_sequence", JsonNull)
                    },
                )
                put("usage", buildJsonObject { put("output_tokens", usage.output) })
            },
        )
        add(messageEvent("message_stop"))
        completed = true
    }

    private fun MutableList<SseFrame>.addToolBlock(index: Int, tool: ToolFragments) {
        val call = tool.finish()
        val function = call.requiredObject("function")
        add(
            messageEvent("content_block_start") {
                put("index", index)
                put(
                    "content_block",
                    buildJsonObject {
                        put("type", "tool_use")
                        put("id", call.requiredText("id"))
                        put("name", function.requiredText("name"))
                        put("input", buildJsonObject {})
                    },
                )
            },
        )
        add(
            messageEvent("content_block_delta") {
                put("index", index)
                put("delta", block("input_json_delta", "partial_json", function.requiredText("arguments")))
            },
        )
        add(messageEvent("content_block_stop") { put("index", index) })
    }

    private fun textDelta(frames: MutableList<SseFrame>, type: String, text: String) {
        if (activeType != type) {
            closeBlock(frames)
            frames += messageEvent("content_block_start") {
                put("index", index)
                put("content_block", block(type, type, ""))
            }
            activeType = type
        }
        frames += messageEvent("content_block_delta") {
            put("index", index)
            put("delta", block("${type}_delta", type, text))
        }
    }

    private fun closeBlock(frames: MutableList<SseFrame>) {
        if (activeType != null) {
            frames += messageEvent("content_block_stop") { put("index", index) }
            index++
            activeType = null
        }
    }
}

private class MessagesToChat(private val includeUsage: Boolean = true) : StreamTranslation {
    private data class Pending(val position: Int, val id: String, val name: String, val arguments: StringBuilder)

    private val tools = mutableMapOf<Int, Pending>()
    private var nextTool = 0
    private var id: String? = null
    private var model: String? = null
    private val created = System.currentTimeMillis() / 1000
    private var stop: String? = null
    private var usage = Usage()
    override var completed = false
        private set

    override fun consume(frame: SseFrame): List<SseFrame> = buildList {
        if (completed || frame.isPing) return@buildList
        val data = parseObject(frame.data)
        usage = usage.merge(Usage.from(data))
        when (data.text("type")) {
            "message_start" -> {
                val message = data.requiredObject("message")
                id = message.requiredText("id")
                model = message.requiredText("model")
                add(
                    chunk(
                        buildJsonObject {
                            put("role", "assistant")
                            put("content", "")
                        },
                    ),
                )
            }
            "content_block_start" -> {
                val block = data.requiredObject("content_block")
                when (block.text("type")) {
                    "text" -> block.text("text")?.takeIf(String::isNotEmpty)?.let { add(text("content", it)) }
                    "thinking" -> block.text("thinking")?.takeIf(String::isNotEmpty)?.let { add(text("reasoning_content", it)) }
                    "redacted_thinking" -> Unit
                    "tool_use" -> {
                        val index = data.integer("index") ?: unsupported("Missing block index")
                        if (index in tools || nextTool >= 128) unsupported("Invalid tool block index")
                        val initial = block.obj("input")?.takeUnless(JsonObject::isEmpty)?.toString().orEmpty()
                        tools[index] = Pending(nextTool++, block.requiredText("id"), block.requiredText("name"), StringBuilder(initial))
                    }
                    else -> unsupported("Unsupported streaming content block")
                }
            }
            "content_block_delta" -> {
                val delta = data.requiredObject("delta")
                when (delta.text("type")) {
                    "text_delta" -> add(text("content", delta.requiredText("text")))
                    "thinking_delta" -> add(text("reasoning_content", delta.requiredText("thinking")))
                    "input_json_delta" -> {
                        val tool = tools[data.integer("index")] ?: unsupported("Tool delta is missing its start block")
                        tool.arguments.append(delta.requiredText("partial_json"))
                        if (tool.arguments.length > MAX_ARGUMENTS_LENGTH) unsupported("Tool input too large")
                    }
                    "signature_delta" -> Unit // Chat has no signature field. Native Messages preserves signatures.
                    else -> unsupported("Unsupported streaming delta")
                }
            }
            "content_block_stop" -> tools.remove(data.integer("index"))?.let { tool ->
                val args = tool.arguments.toString().ifEmpty { "{}" }
                parseObject(args)
                val call = chatToolCall(tool.id, tool.name, args)
                add(
                    chunk(
                        buildJsonObject {
                            put("tool_calls", JsonArray(listOf(JsonObject(call + ("index" to kotlinx.serialization.json.JsonPrimitive(tool.position))))))
                        },
                    ),
                )
            }
            "message_delta" -> stop = data.obj("delta")?.text("stop_reason") ?: stop
            "message_stop" -> {
                if (tools.isNotEmpty() || stop == null) unsupported("Incomplete Messages stream")
                add(chunk(buildJsonObject {}, chatStop(stop)))
                if (includeUsage) add(chunk(buildJsonObject {}, finalUsage = true))
                add(SseFrame(data = "[DONE]"))
                completed = true
            }
            "ping" -> Unit
            else -> unsupported("Unsupported Messages stream event")
        }
    }

    private fun text(field: String, value: String) = chunk(buildJsonObject { put(field, value) })

    private fun chunk(delta: JsonObject, finish: String? = null, finalUsage: Boolean = false): SseFrame {
        val chunkId = id ?: unsupported("Messages stream is missing its start frame")
        val chunkModel = model ?: unsupported("Messages stream is missing a model")
        return SseFrame.json(
            buildJsonObject {
                put("id", chunkId)
                put("model", chunkModel)
                put("created", created)
                put("object", "chat.completion.chunk")
                val choices = if (finalUsage) {
                    emptyList()
                } else {
                    listOf(
                        buildJsonObject {
                            put("index", 0)
                            put("delta", delta)
                            if (finish == null) put("finish_reason", JsonNull) else put("finish_reason", finish)
                        },
                    )
                }
                put("choices", JsonArray(choices))
                if (finalUsage) put("usage", chatUsage(usage))
            },
        )
    }
}

internal class ToolFragments {
    private val id = StringBuilder()
    private val name = StringBuilder()
    private val arguments = StringBuilder()

    fun append(idPart: String?, function: JsonObject?) {
        if (!idPart.isNullOrEmpty() && !(id.length > 1 && id.toString() == idPart)) {
            id.append(idPart)
        }
        val namePart = function?.text("name")
        if (!namePart.isNullOrEmpty() && !(name.length > 1 && name.toString() == namePart)) {
            name.append(namePart)
        }
        function?.text("arguments")?.let(arguments::append)
        if (arguments.length > MAX_ARGUMENTS_LENGTH || name.length > 256 || id.length > 512) {
            unsupported("Streamed tool call exceeds its size limit")
        }
    }

    fun finish(): JsonObject {
        if (id.isEmpty() || name.isEmpty()) unsupported("Streamed tool call lacks an ID or name")
        val args = parseObject(arguments.toString().ifEmpty { "{}" })
        return chatToolCall(id.toString(), name.toString(), args.toString())
    }
}

private fun messageEvent(
    type: String,
    content: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
) = SseFrame.json(
    buildJsonObject {
        put("type", type)
        content()
    },
    type,
)

private const val MAX_ARGUMENTS_LENGTH = 512 * 1024
