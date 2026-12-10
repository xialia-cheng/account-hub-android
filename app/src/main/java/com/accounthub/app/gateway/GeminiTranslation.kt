package com.accounthub.app.gateway

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

internal object GeminiTranslation {
    fun fromChat(body: JsonObject): JsonObject {
        body.allow("model", "messages", "stream", "stream_options", "temperature", "top_p", "max_tokens", "max_completion_tokens", "stop", "tools", "tool_choice", "parallel_tool_calls")
        val contents = mutableListOf<JsonElement>()
        val instructions = mutableListOf<JsonElement>()
        for (message in body.objects("messages")) {
            message.allow("role", "content", "name")
            val textValue = chatTextContent(message.nonNull("content")) ?: unsupported("Responses conversion requires text")
            val text = textPart(textValue)
            when (message.text("role")) {
                "user" -> contents += content("user", listOf(text))
                "assistant" -> contents += content("model", listOf(text))
                "system", "developer" -> instructions += text
                else -> unsupported("Use a native route for non-text Gemini messages")
            }
        }
        if (contents.isEmpty()) unsupported("No user or model message")
        return buildJsonObject {
            put("contents", JsonArray(contents))
            if (instructions.isNotEmpty()) put("systemInstruction", content("user", instructions))
            val config = buildJsonObject {
                body.nonNull("temperature")?.let { put("temperature", it) }
                body.nonNull("top_p")?.let { put("topP", it) }
                (body.nonNull("max_completion_tokens") ?: body.nonNull("max_tokens"))?.let { put("maxOutputTokens", it) }
                body.nonNull("stop")?.let { put("stopSequences", if (it is JsonArray) it else JsonArray(listOf(it))) }
            }
            if (config.isNotEmpty()) put("generationConfig", config)
        }
    }

    fun toChat(body: JsonObject, streaming: Boolean = false): JsonObject {
        body.allow("model", "contents", "systemInstruction", "system_instruction", "generationConfig")
        val messages = buildList {
            (body.obj("systemInstruction") ?: body.obj("system_instruction"))?.let {
                add(chatMessage("developer", text(it)))
            }
            for (item in body.objects("contents")) {
                val role = when (item.text("role")) {
                    "model" -> "assistant"
                    null, "user" -> "user"
                    else -> unsupported("Unsupported Gemini role")
                }
                add(chatMessage(role, text(item)))
            }
        }
        if (messages.isEmpty()) unsupported("No user or model message")
        return buildJsonObject {
            put("model", body.requiredText("model"))
            put("messages", JsonArray(messages))
            if (streaming) {
                put("stream", true)
                put("stream_options", buildJsonObject { put("include_usage", true) })
            }
            body.obj("generationConfig")?.let { config ->
                config.allow("temperature", "topP", "maxOutputTokens", "stopSequences")
                config.nonNull("temperature")?.let { put("temperature", it) }
                config.nonNull("topP")?.let { put("top_p", it) }
                config.nonNull("maxOutputTokens")?.let { put("max_completion_tokens", it) }
                config.nonNull("stopSequences")?.let { put("stop", it) }
            }
        }
    }

    fun responseFromChat(body: JsonObject): JsonObject {
        val choice = body.objects("choices").singleOrNull() ?: unsupported("Expected one Chat choice")
        val message = choice.requiredObject("message")
        return geminiOutput(
            body.text("id"),
            body.text("model"),
            parts(message),
            geminiStop(choice.text("finish_reason")),
            Usage.from(body),
        )
    }

    fun responseToChat(body: JsonObject): JsonObject {
        val candidate = body.objects("candidates").singleOrNull() ?: unsupported("Expected one Gemini candidate")
        val (text, thinking) = readParts(candidate.obj("content"))
        val output = buildJsonObject {
            put("role", "assistant")
            put("content", text)
            if (thinking.isNotEmpty()) put("reasoning_content", thinking)
        }
        val metadata = JsonObject(
            body + buildJsonObject {
                put("id", body.text("responseId") ?: "chatcmpl-${UUID.randomUUID()}")
                put("model", body.text("modelVersion") ?: "gemini")
            },
        )
        return completion(metadata, output, chatReason(candidate.text("finishReason")))
    }

    fun readParts(content: JsonObject?): Pair<String, String> {
        if (content == null) return "" to ""
        val parts = content.objects("parts")
        parts.forEach { it.allow("text", "thought", "thoughtSignature") }
        val (thoughts, answer) = parts.partition { it.bool("thought") }
        val answerText = answer.mapNotNull { it.text("text") }.joinToString("")
        val thoughtText = thoughts.mapNotNull { it.text("text") }.joinToString("")
        return answerText to thoughtText
    }

    fun parts(message: JsonObject): List<JsonObject> {
        if (message.objects("tool_calls").isNotEmpty() || message.nonNull("refusal") != null) {
            unsupported("Use a native route for non-text Chat results")
        }
        return listOfNotNull(
            message.text("reasoning_content")?.takeIf(String::isNotEmpty)?.let { textPart(it, thought = true) },
            message.text("content")?.takeIf(String::isNotEmpty)?.let(::textPart),
        )
    }

    fun geminiOutput(
        id: String?,
        model: String?,
        parts: List<JsonObject>,
        stop: String?,
        usage: Usage?,
    ): JsonObject = buildJsonObject {
        id?.let { put("responseId", it) }
        model?.let { put("modelVersion", it) }
        if (parts.isNotEmpty() || stop != null) {
            put(
                "candidates",
                JsonArray(
                    listOf(
                        buildJsonObject {
                            put("index", 0)
                            if (parts.isNotEmpty()) put("content", content("model", parts))
                            stop?.let { put("finishReason", it) }
                        },
                    ),
                ),
            )
        }
        usage?.let {
            put(
                "usageMetadata",
                buildJsonObject {
                    put("promptTokenCount", it.input)
                    put("candidatesTokenCount", it.output)
                    put("totalTokenCount", it.input.toLong() + it.output)
                },
            )
        }
    }

    fun geminiStop(stop: String?): String? = when (stop) {
        null -> null
        "stop" -> "STOP"
        "length" -> "MAX_TOKENS"
        "content_filter" -> "SAFETY"
        else -> unsupported("Use a native route for this stop reason")
    }

    fun chatReason(stop: String?): String = when (stop) {
        "MAX_TOKENS" -> "length"
        "STOP" -> "stop"
        "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY" -> "content_filter"
        else -> unsupported("Use a native route for this stop reason")
    }

    private fun text(item: JsonObject): String = readParts(item).let { (text, thoughts) ->
        if (thoughts.isNotEmpty()) unsupported("Use Gemini native for reasoning history")
        text
    }

    private fun textPart(text: String, thought: Boolean = false) = buildJsonObject {
        put("text", text)
        if (thought) put("thought", true)
    }

    private fun content(role: String, parts: List<JsonElement>) = buildJsonObject {
        put("role", role)
        put("parts", JsonArray(parts))
    }

    private fun chatMessage(role: String, text: String) = buildJsonObject {
        put("role", role)
        put("content", text)
    }
}

internal class GeminiToChatStream(private val includeUsage: Boolean = true) : StreamTranslation {
    private var finish: String? = null
    private var id: String? = null
    private var model = "gemini"
    private var usage = Usage()
    private val created = System.currentTimeMillis() / 1000
    override var completed = false
        private set

    override fun consume(frame: SseFrame): List<SseFrame> = buildList {
        val body = parseObject(frame.data)
        if (body.streamError() != null) unsupported("Gemini stream error")
        if (id == null) {
            id = body.text("responseId") ?: "chatcmpl-${UUID.randomUUID()}"
            model = body.text("modelVersion") ?: model
            add(chunk(buildJsonObject { put("role", "assistant") }))
        }
        usage = usage.merge(Usage.from(body))
        val candidates = body.objects("candidates")
        if (candidates.size > 1) unsupported("Expected one Gemini candidate")
        candidates.firstOrNull()?.let { candidate ->
            val (text, thinking) = GeminiTranslation.readParts(candidate.obj("content"))
            if (text.isNotEmpty() || thinking.isNotEmpty()) {
                add(
                    chunk(
                        buildJsonObject {
                            if (text.isNotEmpty()) put("content", text)
                            if (thinking.isNotEmpty()) put("reasoning_content", thinking)
                        },
                    ),
                )
            }
            candidate.text("finishReason")?.let { finish = GeminiTranslation.chatReason(it) }
        }
    }

    override fun end(): List<SseFrame> {
        val stop = finish ?: return emptyList()
        completed = true
        return buildList {
            add(chunk(buildJsonObject {}, stop))
            if (includeUsage) add(chunk(buildJsonObject {}, finalUsage = true))
            add(SseFrame(data = "[DONE]"))
        }
    }

    private fun chunk(delta: JsonObject, stop: String? = null, finalUsage: Boolean = false) = SseFrame.json(
        buildJsonObject {
            put("id", requireNotNull(id))
            put("model", model)
            put("created", created)
            put("object", "chat.completion.chunk")
            val choices = if (finalUsage) {
                emptyList()
            } else {
                listOf(
                    buildJsonObject {
                        put("index", 0)
                        put("delta", delta)
                        if (stop == null) put("finish_reason", JsonNull) else put("finish_reason", stop)
                    },
                )
            }
            put("choices", JsonArray(choices))
            if (finalUsage) put("usage", chatUsage(usage))
        },
    )
}

internal class ChatToGeminiStream : StreamTranslation {
    private var id: String? = null
    private var model: String? = null
    private var stop: String? = null
    private var usage = Usage()
    override var completed = false
        private set

    override fun consume(frame: SseFrame): List<SseFrame> {
        if (completed || frame.isPing) return emptyList()
        if (frame.data == "[DONE]") {
            if (stop == null) unsupported("Chat stream ended before completion")
            return finish()
        }
        val body = parseObject(frame.data)
        if (body.streamError() != null) unsupported("Chat stream error")
        id = body.text("id") ?: id
        model = body.text("model") ?: model
        usage = usage.merge(Usage.from(body))
        val choices = body.objects("choices")
        if (choices.size > 1) unsupported("Expected one Chat choice")
        val choice = choices.firstOrNull() ?: return emptyList()
        stop = GeminiTranslation.geminiStop(choice.text("finish_reason")) ?: stop
        val parts = choice.obj("delta")?.let(GeminiTranslation::parts).orEmpty()
        if (parts.isEmpty()) return emptyList()
        return listOf(SseFrame.json(GeminiTranslation.geminiOutput(id, model, parts, null, null)))
    }

    override fun end(): List<SseFrame> = if (completed || stop == null) emptyList() else finish()

    private fun finish(): List<SseFrame> {
        completed = true
        return listOf(SseFrame.json(GeminiTranslation.geminiOutput(id, model, emptyList(), stop, usage)))
    }
}
