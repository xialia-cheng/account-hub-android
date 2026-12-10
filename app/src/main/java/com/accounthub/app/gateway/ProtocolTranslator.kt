package com.accounthub.app.gateway

import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.model.RelayRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal class UnsupportedTranslation(message: String) : IllegalArgumentException(message)

class ProtocolTranslator {
    fun hops(from: RelayRoute, to: RelayRoute): Int? = when {
        from == to -> 0
        from == RelayRoute.CHAT || to == RelayRoute.CHAT -> 1
        else -> 2
    }

    fun request(
        from: RelayRoute,
        to: RelayRoute,
        body: JsonObject,
        model: String,
        streaming: Boolean = false,
    ): JsonObject {
        val overridden = JsonObject(body + ("model" to JsonPrimitive(model)))
        if (from == to) return if (to == RelayRoute.GEMINI) JsonObject(body - "model") else overridden
        return when (from to to) {
            RelayRoute.CHAT to RelayRoute.MESSAGES -> chatToMessages(overridden)
            RelayRoute.MESSAGES to RelayRoute.CHAT -> messagesToChat(overridden)
            RelayRoute.CHAT to RelayRoute.RESPONSES -> chatToResponses(overridden)
            RelayRoute.CHAT to RelayRoute.GEMINI -> GeminiTranslation.fromChat(overridden)
            RelayRoute.GEMINI to RelayRoute.CHAT -> GeminiTranslation.toChat(overridden, streaming)
            RelayRoute.RESPONSES to RelayRoute.CHAT -> responsesToChat(overridden)
            else -> {
                val canonical = request(from, RelayRoute.CHAT, body, model, streaming)
                request(RelayRoute.CHAT, to, canonical, model, streaming)
            }
        }
    }

    fun response(from: RelayRoute, to: RelayRoute, body: JsonObject): JsonObject {
        if (from == to) return body
        return when (from to to) {
            RelayRoute.CHAT to RelayRoute.MESSAGES -> chatCompletionToMessage(body)
            RelayRoute.MESSAGES to RelayRoute.CHAT -> messageToChatCompletion(body)
            RelayRoute.CHAT to RelayRoute.RESPONSES -> chatCompletionToResponse(body)
            RelayRoute.CHAT to RelayRoute.GEMINI -> GeminiTranslation.responseFromChat(body)
            RelayRoute.GEMINI to RelayRoute.CHAT -> GeminiTranslation.responseToChat(body)
            RelayRoute.RESPONSES to RelayRoute.CHAT -> responseToChatCompletion(body)
            else -> {
                val canonical = response(from, RelayRoute.CHAT, body)
                response(RelayRoute.CHAT, to, canonical)
            }
        }
    }

    private fun chatToMessages(body: JsonObject): JsonObject {
        body.allow(
            "model",
            "messages",
            "stream",
            "temperature",
            "top_p",
            "max_tokens",
            "max_completion_tokens",
            "tools",
            "tool_choice",
            "parallel_tool_calls",
            "stop",
            "stream_options",
        )
        val system = mutableListOf<JsonElement>()
        val messages = mutableListOf<JsonObject>()
        for (message in body.objects("messages")) {
            message.allow("role", "content", "reasoning_content", "tool_calls", "tool_call_id", "name")
            val role = message.requiredText("role")
            val content = when (role) {
                "system", "developer" -> {
                    system += chatContent(message["content"])
                    continue
                }
                "tool" -> listOf(
                    buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", message.requiredText("tool_call_id"))
                        put("content", JsonArray(chatContent(message["content"])))
                    },
                )
                "user", "assistant" -> chatMessageBlocks(message, includeThinking = false)
                else -> unsupported("Unsupported message role")
            }
            val targetRole = if (role == "tool") "user" else role
            val last = messages.lastOrNull()
            if (last?.text("role") == targetRole) {
                messages[messages.lastIndex] = message(targetRole, last.array("content") + content)
            } else {
                messages += message(targetRole, content)
            }
        }
        return buildJsonObject {
            retain(body, "model", "stream", "temperature", "top_p")
            put("max_tokens", body.nonNull("max_completion_tokens") ?: body.nonNull("max_tokens") ?: JsonPrimitive(4096))
            put("messages", JsonArray(messages))
            if (system.isNotEmpty()) put("system", JsonArray(system))
            body.nonNull("stop")?.let { put("stop_sequences", if (it is JsonArray) it else JsonArray(listOf(it))) }
            if (body.nonNull("tools") != null) {
                put("tools", JsonArray(body.objects("tools").map(::chatToolToMessages)))
            }
        }
    }

    private fun messagesToChat(body: JsonObject): JsonObject {
        body.allow(
            "model",
            "messages",
            "system",
            "stream",
            "temperature",
            "top_p",
            "max_tokens",
            "tools",
            "tool_choice",
            "stop_sequences",
            "metadata",
            "thinking",
        )
        val messages = mutableListOf<JsonObject>()
        body.nonNull("system")?.let {
            messages += buildJsonObject {
                put("role", "system")
                put("content", messageText(it))
            }
        }
        for (message in body.objects("messages")) {
            message.allow("role", "content")
            val role = message.requiredText("role")
            val raw = message["content"]
            if (raw is JsonPrimitive) {
                messages += message
                continue
            }
            val blocks = message.objects("content")
            val toolResults = blocks.filter { it.text("type") == "tool_result" }
            for (result in toolResults) {
                result.allow("type", "tool_use_id", "content", "is_error", "cache_control")
                messages += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", result.requiredText("tool_use_id"))
                    put("content", result.nonNull("content")?.let(::messageText) ?: "")
                }
            }
            val normal = blocks.filter { it.text("type") != "tool_result" && it.text("type") != "redacted_thinking" }
            if (normal.isNotEmpty()) messages += messageBlocksToChat(role, normal)
        }
        return buildJsonObject {
            retain(body, "model", "stream", "temperature", "top_p", "max_tokens")
            put("messages", JsonArray(messages))
            body.nonNull("stop_sequences")?.let { put("stop", it) }
            if (body.nonNull("tools") != null) {
                put("tools", JsonArray(body.objects("tools").map(::messagesToolToChat)))
            }
            if (body.bool("stream")) put("stream_options", buildJsonObject { put("include_usage", true) })
        }
    }

    private fun chatToResponses(body: JsonObject): JsonObject {
        body.allow(
            "model",
            "messages",
            "max_tokens",
            "max_completion_tokens",
            "temperature",
            "top_p",
            "tools",
            "tool_choice",
            "parallel_tool_calls",
            "stream",
            "stream_options",
        )
        body.obj("stream_options")?.allow("include_usage", "include_obfuscation")
        val items = body.objects("messages").flatMap { message ->
            message.allow("role", "content", "reasoning_content", "tool_calls", "tool_call_id", "name")
            val role = message.requiredText("role")
            if (role == "tool") {
                listOf(
                    buildJsonObject {
                        put("type", "function_call_output")
                        put("call_id", message.requiredText("tool_call_id"))
                        put("output", chatTextContent(message.nonNull("content")) ?: unsupported("Tool message missing content"))
                    },
                )
            } else {
                val text = chatTextContent(message.nonNull("content"))
                val calls = message.objects("tool_calls").map { tool ->
                    val function = tool.requiredObject("function")
                    buildJsonObject {
                        put("type", "function_call")
                        put("call_id", tool.requiredText("id"))
                        retain(function, "name", "arguments")
                    }
                }
                if (text == null && calls.isEmpty()) unsupported("Responses conversion needs text or tool calls")
                listOfNotNull(
                    text?.let {
                        buildJsonObject {
                            put("role", role)
                            put("content", it)
                        }
                    },
                ) + calls
            }
        }
        return buildJsonObject {
            retain(body, "model", "temperature", "top_p")
            put("input", JsonArray(items))
            put("store", false)
            body.nonNull("stream")?.let { put("stream", it) }
            body.obj("stream_options")?.nonNull("include_obfuscation")?.let { obfuscation ->
                put("stream_options", buildJsonObject { put("include_obfuscation", obfuscation) })
            }
            (body.nonNull("max_completion_tokens") ?: body.nonNull("max_tokens"))?.let { put("max_output_tokens", it) }
            if (body.nonNull("tools") != null) {
                put(
                    "tools",
                    JsonArray(
                        body.objects("tools").map {
                            if (it.text("type") != "function") unsupported("Unsupported Responses tool")
                            JsonObject(it.requiredObject("function") + ("type" to JsonPrimitive("function")))
                        },
                    ),
                )
            }
        }
    }

    private fun responsesToChat(body: JsonObject): JsonObject {
        body.allow(
            "model",
            "input",
            "instructions",
            "max_output_tokens",
            "temperature",
            "top_p",
            "stream",
            "tools",
            "tool_choice",
            "parallel_tool_calls",
            "store",
            "stream_options",
        )
        body.obj("stream_options")?.allow("include_obfuscation")
        if (body.bool("store")) unsupported("Stored Responses require a native endpoint")
        val messages = mutableListOf<JsonElement>()
        body.text("instructions")?.let { messages += textMessage("developer", it) }
        val input = body.nonNull("input")
        if (input is JsonPrimitive && input.isString) {
            messages += textMessage("user", input.content)
        } else {
            for (item in body.objects("input")) {
                when (item.text("type")) {
                    null, "message" -> {
                        item.allow("type", "role", "content", "id", "status")
                        val text = item.text("content") ?: item.objects("content").joinToString("") { part ->
                            if (part.text("type") !in setOf("input_text", "output_text")) unsupported("Responses conversion requires text")
                            part.requiredText("text")
                        }
                        messages += textMessage(item.requiredText("role"), text)
                    }
                    "reasoning" -> Unit
                    "function_call" -> {
                        val args = item.text("arguments")?.ifEmpty { "{}" } ?: "{}"
                        val call = chatToolCall(item.requiredText("call_id"), item.requiredText("name"), args)
                        val previous = (messages.lastOrNull() as? JsonObject)?.takeIf { it.text("role") == "assistant" }
                        if (previous != null) messages.removeAt(messages.lastIndex)
                        val assistant = previous ?: buildJsonObject { put("role", "assistant") }
                        messages += JsonObject(assistant + ("tool_calls" to JsonArray(assistant.array("tool_calls") + call)))
                    }
                    "function_call_output" -> {
                        messages += buildJsonObject {
                            put("role", "tool")
                            put("tool_call_id", item.requiredText("call_id"))
                            put("content", item.text("output") ?: "")
                        }
                    }
                    else -> unsupported("Unsupported Responses input item")
                }
            }
        }
        if (messages.isEmpty()) unsupported("Responses input is required")
        return buildJsonObject {
            retain(body, "model", "temperature", "top_p")
            put("messages", JsonArray(messages))
            if (body.bool("stream")) {
                put("stream", true)
                put(
                    "stream_options",
                    buildJsonObject {
                        put("include_usage", true)
                        body.obj("stream_options")?.nonNull("include_obfuscation")?.let { put("include_obfuscation", it) }
                    },
                )
            }
            body.nonNull("max_output_tokens")?.let { put("max_completion_tokens", it) }
            if (body.nonNull("tools") != null) {
                put(
                    "tools",
                    JsonArray(
                        body.objects("tools").map {
                            if (it.text("type") != "function") unsupported("Unsupported Responses tool")
                            buildJsonObject {
                                put("type", "function")
                                put("function", JsonObject(it - "type"))
                            }
                        },
                    ),
                )
            }
        }
    }

    private fun chatCompletionToMessage(body: JsonObject): JsonObject {
        val choice = body.objects("choices").singleOrNull() ?: unsupported("Expected one completion choice")
        return buildJsonObject {
            retain(body, "id", "model")
            put("type", "message")
            put("role", "assistant")
            put("content", JsonArray(chatMessageBlocks(choice.requiredObject("message"), includeThinking = true)))
            put("stop_reason", messagesStop(choice.text("finish_reason")))
            put("usage", messagesUsage(Usage.from(body)))
        }
    }

    private fun messageToChatCompletion(body: JsonObject): JsonObject =
        completion(body, messageBlocksToChat("assistant", body.objects("content")), chatStop(body.text("stop_reason")))

    private fun chatCompletionToResponse(body: JsonObject): JsonObject {
        val choice = body.objects("choices").singleOrNull() ?: unsupported("Expected one completion choice")
        val message = choice.requiredObject("message")
        val output = mutableListOf<JsonElement>()
        val toolCalls = message.objects("tool_calls")
        val textContent = message.text("content")
        val refusalContent = message.text("refusal")
        val finishReason = choice.text("finish_reason")
        val incompleteReason = when (finishReason) {
            "length" -> "max_output_tokens"
            "content_filter" -> "content_filter"
            else -> null
        }
        val status = if (incompleteReason == null) "completed" else "incomplete"
        val messageParts = buildList {
            if (!textContent.isNullOrEmpty() || (toolCalls.isEmpty() && refusalContent.isNullOrEmpty() && textContent != null)) {
                add(
                    buildJsonObject {
                        put("type", "output_text")
                        put("text", textContent.orEmpty())
                        put("annotations", JsonArray(emptyList()))
                    },
                )
            }
            if (!refusalContent.isNullOrEmpty()) {
                add(
                    buildJsonObject {
                        put("type", "refusal")
                        put("refusal", refusalContent)
                    },
                )
            }
        }
        if (messageParts.isNotEmpty()) {
            output += buildJsonObject {
                put("id", "msg_${body.requiredText("id")}")
                put("type", "message")
                put("status", status)
                put("role", "assistant")
                put("content", JsonArray(messageParts))
            }
        }
        toolCalls.forEach { tool ->
            val id = tool.requiredText("id")
            output += buildJsonObject {
                put("id", "fc_$id")
                put("type", "function_call")
                put("call_id", id)
                put("status", "completed")
                retain(tool.requiredObject("function"), "name", "arguments")
            }
        }
        return buildJsonObject {
            retain(body, "id", "model")
            put("object", "response")
            put("created_at", body.nonNull("created") ?: JsonPrimitive(System.currentTimeMillis() / 1000))
            put("status", status)
            put("output", JsonArray(output))
            put("error", JsonNull)
            put("incomplete_details", incompleteReason?.let { buildJsonObject { put("reason", it) } } ?: JsonNull)
            put("usage", responseUsage(Usage.from(body)))
        }
    }

    private fun responseToChatCompletion(body: JsonObject): JsonObject {
        val output = body.objects("output")
        val calls = output.filter { it.text("type") == "function_call" }
        val messageItems = output.filter { it.text("type") == "message" }
        val content = messageItems.flatMap { it.objects("content") }
        val reasoningItems = output.filter { it.text("type") == "reasoning" }
        if (output.any { it.text("type") !in setOf("message", "function_call", "reasoning") } ||
            content.any { it.text("type") !in setOf("output_text", "refusal") }
        ) {
            unsupported("Unsupported Responses output item")
        }
        val text = content.filter { it.text("type") == "output_text" }.joinToString("") { it.requiredText("text") }
        val refusal = content.filter { it.text("type") == "refusal" }.joinToString("") { it.requiredText("refusal") }
        val reasoningText = reasoningItems.flatMap { item ->
            item.objects("summary") + item.objects("content")
        }.mapNotNull { it.text("text") }.joinToString("")
        val message = buildJsonObject {
            put("role", "assistant")
            put("content", text)
            if (refusal.isNotEmpty()) put("refusal", refusal)
            if (reasoningText.isNotEmpty()) put("reasoning_content", reasoningText)
            if (calls.isNotEmpty()) {
                put(
                    "tool_calls",
                    JsonArray(
                        calls.map {
                            val args = it.text("arguments")?.ifEmpty { "{}" } ?: "{}"
                            chatToolCall(it.requiredText("call_id"), it.requiredText("name"), args)
                        },
                    ),
                )
            }
        }
        val incompleteReason = body.obj("incomplete_details")?.text("reason")
        val stop = when {
            body.text("status") == "incomplete" && incompleteReason == "content_filter" -> "content_filter"
            body.text("status") == "incomplete" -> "length"
            calls.isNotEmpty() -> "tool_calls"
            else -> "stop"
        }
        return completion(body, message, stop)
    }
}

private fun chatMessageBlocks(message: JsonObject, includeThinking: Boolean): List<JsonElement> = buildList {
    if (includeThinking) {
        message.text("reasoning_content")?.takeIf(String::isNotEmpty)?.let { add(block("thinking", "thinking", it)) }
    }
    addAll(chatContent(message.nonNull("content")))
    message.objects("tool_calls").forEach { tool ->
        val function = tool.requiredObject("function")
        val args = function.text("arguments")?.ifEmpty { "{}" } ?: "{}"
        add(
            buildJsonObject {
                put("type", "tool_use")
                put("id", tool.requiredText("id"))
                put("name", function.requiredText("name"))
                put("input", parseObject(args))
            },
        )
    }
}

private fun chatContent(content: JsonElement?): List<JsonElement> = when (content) {
    null, JsonNull -> emptyList()
    is JsonPrimitive -> if (content.content.isEmpty()) emptyList() else listOf(block("text", "text", content.content))
    is JsonArray -> content.mapNotNull { element ->
        val part = element as? JsonObject ?: unsupported("Invalid content part")
        when (part.text("type")) {
            "text" -> part.takeUnless { it.text("text").isNullOrEmpty() }
            "image_url" -> {
                val image = part.requiredObject("image_url").requiredText("url")
                buildJsonObject {
                    put("type", "image")
                    put(
                        "source",
                        buildJsonObject {
                            if (image.startsWith("data:") && image.contains(";base64,")) {
                                put("type", "base64")
                                put("media_type", image.removePrefix("data:").substringBefore(';'))
                                put("data", image.substringAfter(','))
                            } else {
                                put("type", "url")
                                put("url", image)
                            }
                        },
                    )
                }
            }
            else -> unsupported("Unsupported content part")
        }
    }
    else -> unsupported("Invalid content")
}

internal fun chatTextContent(content: JsonElement?): String? = when (content) {
    null, JsonNull -> null
    is JsonPrimitive -> content.content
    is JsonArray -> content.joinToString("") { element ->
        val part = element as? JsonObject ?: unsupported("Invalid content part")
        if (part.text("type") != "text") unsupported("Unsupported content part")
        part.requiredText("text")
    }
    else -> unsupported("Invalid content")
}

private fun messageBlocksToChat(role: String, parts: List<JsonObject>): JsonObject = buildJsonObject {
    put("role", role)
    val visible = parts.filter { it.text("type") != "redacted_thinking" }
    if (visible.any { it.text("type") !in setOf("thinking", "text", "tool_use") }) unsupported("Use native Messages for non-text content")
    if (visible.any { it.text("type") == "thinking" && it.text("signature") != null }) unsupported("Signed thinking needs a native Messages route")
    val text = visible.filter { it.text("type") == "text" }.joinToString("") { it.requiredText("text") }
    put("content", text)
    val thinking = visible.filter { it.text("type") == "thinking" }.joinToString("") { it.requiredText("thinking") }
    if (thinking.isNotEmpty()) put("reasoning_content", thinking)
    val calls = visible.filter { it.text("type") == "tool_use" }
    if (calls.isNotEmpty()) {
        put("tool_calls", JsonArray(calls.map { chatToolCall(it.requiredText("id"), it.requiredText("name"), it.requiredObject("input").toString()) }))
    }
}

private fun messageText(content: JsonElement?): String = when (content) {
    is JsonPrimitive -> content.content
    is JsonArray -> content.joinToString("") {
        val part = it as? JsonObject ?: unsupported("Invalid content block")
        if (part.text("type") != "text") unsupported("Use native Messages for non-text content")
        part.requiredText("text")
    }
    else -> unsupported("Missing text content")
}

private fun message(role: String, content: List<JsonElement>) = buildJsonObject {
    put("role", role)
    put("content", JsonArray(content))
}

private fun textMessage(role: String, text: String) = buildJsonObject {
    put("role", role)
    put("content", text)
}

private fun chatToolToMessages(tool: JsonObject): JsonObject {
    if (tool.text("type") != "function") unsupported("Unsupported tool type")
    val function = tool.requiredObject("function")
    function.allow("name", "description", "parameters", "strict")
    return buildJsonObject {
        put("name", function.requiredText("name"))
        retain(function, "description")
        put("input_schema", function.nonNull("parameters") ?: buildJsonObject { put("type", "object") })
    }
}

private fun messagesToolToChat(tool: JsonObject): JsonObject {
    tool.allow("name", "description", "input_schema", "cache_control")
    return buildJsonObject {
        put("type", "function")
        put(
            "function",
            buildJsonObject {
                put("name", tool.requiredText("name"))
                retain(tool, "description")
                put("parameters", tool.requiredObject("input_schema"))
            },
        )
    }
}

internal fun completion(body: JsonObject, message: JsonObject, stop: String) = buildJsonObject {
    retain(body, "id", "model")
    put("object", "chat.completion")
    put("created", body.nonNull("created_at") ?: JsonPrimitive(System.currentTimeMillis() / 1000))
    put(
        "choices",
        JsonArray(
            listOf(
                buildJsonObject {
                    put("index", 0)
                    put("message", message)
                    put("finish_reason", stop)
                },
            ),
        ),
    )
    put("usage", chatUsage(Usage.from(body)))
}

internal fun chatToolCall(id: String, name: String, arguments: String) = buildJsonObject {
    put("id", id)
    put("type", "function")
    put(
        "function",
        buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        },
    )
}

internal fun block(type: String, field: String, value: String) = buildJsonObject {
    put("type", type)
    put(field, value)
}

internal fun chatStop(stop: String?) = when (stop) {
    "tool_use" -> "tool_calls"
    "max_tokens" -> "length"
    else -> "stop"
}

internal fun messagesStop(stop: String?) = when (stop) {
    "tool_calls" -> "tool_use"
    "length" -> "max_tokens"
    else -> "end_turn"
}

internal data class Usage(val input: Int = 0, val output: Int = 0) {
    fun merge(update: Usage) = Usage(maxOf(input, update.input), maxOf(output, update.output))

    companion object {
        fun from(body: JsonObject): Usage {
            val envelope = body.obj("message") ?: body.obj("response") ?: body
            val usage = envelope.obj("usage") ?: envelope.obj("usageMetadata") ?: return Usage()
            return Usage(
                usage.integer("prompt_tokens") ?: usage.integer("input_tokens") ?: usage.integer("promptTokenCount") ?: 0,
                usage.integer("completion_tokens") ?: usage.integer("output_tokens")
                    ?: ((usage.integer("candidatesTokenCount") ?: 0).toLong() + (usage.integer("thoughtsTokenCount") ?: 0))
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
        }
    }
}

internal fun messagesUsage(usage: Usage) = buildJsonObject {
    put("input_tokens", usage.input)
    put("output_tokens", usage.output)
}

internal fun responseUsage(usage: Usage) = buildJsonObject {
    put("input_tokens", usage.input)
    put("output_tokens", usage.output)
    put("total_tokens", usage.input.toLong() + usage.output)
}

internal fun chatUsage(usage: Usage) = buildJsonObject {
    put("prompt_tokens", usage.input)
    put("completion_tokens", usage.output)
    put("total_tokens", usage.input.toLong() + usage.output)
}

internal fun parseObject(data: String): JsonObject =
    runCatching { appJson.parseToJsonElement(data) as? JsonObject }
        .getOrNull() ?: unsupported("Expected a JSON object")

internal fun JsonObject.nonNull(key: String): JsonElement? = get(key)?.takeUnless { it is JsonNull }
internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.bool(key: String): Boolean = (get(key) as? JsonPrimitive)?.let { !it.isString && it.content == "true" } == true
internal fun JsonObject.integer(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
internal fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
internal fun JsonObject.array(key: String): List<JsonElement> =
    when (val element = get(key)) {
        null, JsonNull -> emptyList()
        is JsonArray -> element
        else -> unsupported("Expected array: $key")
    }
internal fun JsonObject.objects(key: String): List<JsonObject> =
    array(key).map { it as? JsonObject ?: unsupported("Expected object in $key") }
internal fun JsonObject.requiredText(key: String): String = text(key) ?: unsupported("Missing field: $key")
internal fun JsonObject.requiredObject(key: String): JsonObject = obj(key) ?: unsupported("Missing object: $key")
internal fun JsonObject.allow(vararg fields: String) {
    val unknown = keys - fields.toSet()
    if (unknown.isNotEmpty()) unsupported("Native route required for fields: ${unknown.sorted().joinToString()}")
}
private fun kotlinx.serialization.json.JsonObjectBuilder.retain(source: JsonObject, vararg keys: String) {
    keys.forEach { key -> source.nonNull(key)?.let { put(key, it) } }
}
internal fun unsupported(message: String): Nothing = throw UnsupportedTranslation(message)
