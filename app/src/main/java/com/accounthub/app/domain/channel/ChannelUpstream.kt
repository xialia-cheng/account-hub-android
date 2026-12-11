package com.accounthub.app.domain.channel

import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.gateway.SseReader
import com.accounthub.app.util.awaitResponse
import com.accounthub.app.util.isValidHeaderSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 把「网关入站的 OpenAI 请求」改写成各订阅通道官方客户端真正发出的那个请求。
 *
 * 三件事按通道差异拆开：
 *  1. [url] 上游地址（路径不统一，不能走通用 providerBase）
 *  2. [body] 请求体改写（Trae 的 parts 数组、Qoder 的自定义编码、Codex 的 store）
 *  3. [headers] 伪装头（UA + 专属头 + 设备指纹 + 认证方案）
 *
 * 响应侧的差异由 [ChannelStreamDecoder] 与 [decode] 处理。
 */
class ChannelUpstream(
    private val auth: ChannelAuth,
) {

    private val jsonMedia = "application/json".toMediaType()

    private data class QoderSession(
        val token: String,
        val region: String?,
        val identity: QoderIdentity,
        val signing: QoderCosy.Session,
    )

    private val cosySessions = ConcurrentHashMap<String, QoderSession>()

    internal fun validateQoderCredential(accountId: String, credentials: Credentials) {
        val token = credentials.channelAccessToken ?: throw ChannelAuthException("请先登录 Qoder")
        qoderSession(accountId, credentials.channelRegion, token)
    }

    /** 组装一次上游请求。 */
    fun request(
        channel: Channel,
        accountId: String,
        credentials: Credentials,
        route: RelayRoute,
        body: JsonObject,
        stream: Boolean,
    ): Request {
        val token = credentials.channelAccessToken?.trim()?.takeIf(String::isNotBlank)
            ?: error("Channel account is missing its access token")
        require(isValidHeaderSecret(token)) { "通道凭证包含非法字符或换行，请重新登录或重新粘贴" }
        val region = credentials.channelRegion
        val spec = channel.upstream
        val qoder = if (channel == Channel.QODER) qoderSession(accountId, region, token) else null
        val rewritten = if (qoder != null) {
            qoderBody(accountId, credentials, body, qoder.identity.userType)
        } else {
            body(channel, body, stream)
        }
        // Codex 上游只有 Responses 协议，路径不是 chatPath。
        val path = if (channel.usesResponsesApi) spec.responsePath else spec.chat(region)
        val url = when (channel) {
            Channel.QODER -> qoderUrl(path, region)
            else -> (spec.base(region).trimEnd('/') + path).toHttpUrl()
        }
        val payload = when (channel) {
            Channel.QODER -> QoderCosy.encode(rewritten.toString().toByteArray(Charsets.UTF_8))
            else -> rewritten.toString()
        }
        val builder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")

        if (qoder != null) {
            builder.qoderHeaders(qoder.signing, accountId, url, payload, body.text("model").orEmpty())
        } else {
            builder.header("User-Agent", channel.fingerprint.userAgentFor(region))
            // Trae 的认证方案不是 Bearer，且同一 token 还要再放一份到 x-ide-token。
            builder.header("Authorization", "${channel.fingerprint.authorizationScheme} $token")
            channel.fingerprint.duplicatedTokenHeader?.let { builder.header(it, token) }
            auth.identityHeaders(channel, accountId, region)
                .forEach { (name, value) -> builder.header(name, value) }
        }
        if (stream) builder.header("Accept", "text/event-stream")
        return builder.build()
    }

    // ---------------------------------------------------------------- 请求体

    private fun body(
        channel: Channel,
        body: JsonObject,
        stream: Boolean,
    ): JsonObject = when (channel) {
        // Codex 上游只认 Responses 协议，且要求 store=false（订阅不落库）。
        Channel.CODEX -> JsonObject(
            buildJsonObject {
                put("store", false)
                if (body["instructions"] == null) put("instructions", "")
                if (body["stream"] == null) put("stream", stream)
            } + (body - "store" - "stream") + ("stream" to JsonPrimitive(stream)),
        )

        Channel.TRAE -> traeBody(body, stream)

        Channel.WORKBUDDY -> workBuddyBody(body, stream)

        else -> body
    }

    /**
     * Trae 的 `llm_raw_chat` 不认 OpenAI 的 messages 形态：
     * model 叫 model_name，content 必须是 `[{"type":"text","text":...}]` 数组，
     * 直接传字符串会 400（业务码 4001）。
     */
    private fun traeBody(body: JsonObject, stream: Boolean): JsonObject {
        val messages = body.array("messages").map { element ->
            val message = element as? JsonObject ?: return@map element
            val role = when (message.text("role")) {
                "human", "user" -> "user"
                "ai", "model", "assistant" -> "assistant"
                "system", "developer" -> "system"
                else -> "user"
            }
            buildJsonObject {
                put("role", role)
                put("content", partsOf(message["content"]))
            }
        }
        return buildJsonObject {
            put("model_name", body.text("model").orEmpty())
            put("messages", JsonArray(messages))
            put("stream", stream)
            // 白名单透传：不认识的字段在 Trae 上会触发 4001。
            for (key in listOf("temperature", "top_p", "max_tokens", "stop", "presence_penalty", "frequency_penalty")) {
                body[key]?.let { put(key, it) }
            }
        }
    }

    private fun partsOf(content: JsonElement?): JsonArray = when (content) {
        is JsonArray -> {
            val parts = content.mapNotNull { element ->
                when (element) {
                    is JsonPrimitive -> textPart(element.content)
                    is JsonObject -> {
                        val type = element.text("type")
                        if (type == null || type == "text") {
                            textPart(element.text("text").orEmpty())
                        } else {
                            element
                        }
                    }
                    else -> textPart("")
                }
            }.ifEmpty { listOf(textPart("")) }
            JsonArray(parts)
        }
        is JsonPrimitive -> JsonArray(listOf(textPart(content.content)))
        else -> JsonArray(listOf(textPart("")))
    }

    private fun textPart(text: String): JsonObject = buildJsonObject {
        put("type", "text")
        put("text", text)
    }

    /**
     * WorkBuddy 的上游是 OpenAI 兼容的，但有几处必改：
     *  - `stop` 传字符串会被拒，要包成数组
     *  - 空 text 段会报 400 code=11151，补一个空格
     *  - `stream_options` 不认，删掉
     */
    private fun workBuddyBody(body: JsonObject, stream: Boolean): JsonObject {
        val cleaned = LinkedHashMap<String, JsonElement>()
        for ((key, value) in body) {
            when (key) {
                "stream_options" -> Unit
                "stop" -> cleaned[key] = if (value is JsonPrimitive && value.isString) {
                    JsonArray(listOf(value))
                } else {
                    value
                }
                else -> cleaned[key] = value
            }
        }
        cleaned["stream"] = JsonPrimitive(stream)
        val messages = (cleaned["messages"] as? JsonArray)?.map { element ->
            val message = element as? JsonObject ?: return@map element
            val content = message["content"] as? JsonArray ?: return@map message
            JsonObject(
                message + (
                    "content" to JsonArray(
                        content.map { part ->
                            val obj = part as? JsonObject ?: return@map part
                            if (obj.text("type") == "text" && obj.text("text").isNullOrEmpty()) {
                                JsonObject(obj + ("text" to JsonPrimitive(" ")))
                            } else {
                                part
                            }
                        },
                    )
                    ),
            )
        }
        if (messages != null) cleaned["messages"] = JsonArray(messages)
        return JsonObject(cleaned)
    }

    /**
     * Qoder 的请求体是官方 baseprompt 骨架 + 少量必填字段。
     *
     * 骨架字段（request_id / chat_record_id / model_config / business 等）一个都不能少，
     * 缺了上游在业务层拒；这里只填必要项，其余交给上游默认。
     */
    private fun qoderBody(accountId: String, credentials: Credentials, body: JsonObject, userType: String): JsonObject {
        val modelKey = body.text("model").orEmpty()
        val messages = body.array("messages").map { it as? JsonObject ?: buildJsonObject { } }
        val prompt = messages.lastOrNull { it.text("role") == "user" }
            ?.let { flatten(it["content"]) }.orEmpty()
        val requestId = UUID.randomUUID().toString()
        val modelConfig = buildJsonObject {
            put("key", modelKey)
            put("display_name", modelKey)
            put("model", "")
            put("format", "openai")
            put("is_vl", false)
            put("is_reasoning", false)
            put("api_key", "")
            put("url", "")
            put("source", "system")
            put("max_input_tokens", 180_000)
        }
        return buildJsonObject {
            put("request_id", requestId)
            put("request_set_id", UUID.randomUUID().toString())
            put("chat_record_id", requestId)
            put("stream", true)
            put("chat_task", "FREE_INPUT")
            put(
                "chat_context",
                buildJsonObject {
                    put("chatPrompt", "")
                    put(
                        "text",
                        buildJsonObject {
                            put("type", "text")
                            put("text", prompt)
                        },
                    )
                    put(
                        "extra",
                        buildJsonObject {
                            put("context", JsonArray(emptyList()))
                            put("modelConfig", modelConfig)
                            put(
                                "originalContent",
                                buildJsonObject {
                                    put("type", "text")
                                    put("text", prompt)
                                },
                            )
                        },
                    )
                    put("features", JsonArray(emptyList()))
                    put("imageUrls", JsonArray(emptyList()))
                },
            )
            put("image_urls", JsonArray(emptyList()))
            put("is_reply", true)
            put("is_retry", false)
            put("session_id", accountsSession(accountId, credentials))
            put("code_language", "")
            put("source", 1)
            put("version", "3")
            put("chat_prompt", "")
            put(
                "parameters",
                buildJsonObject {
                    body.integer("max_tokens")?.let { put("max_tokens", it) }
                },
            )
            put("aliyun_user_type", userType)
            put("session_type", "qodercli")
            put("agent_id", "agent_common")
            put("task_id", "common")
            put("model_config", modelConfig)
            put("messages", JsonArray(messages))
            put("tools", body["tools"] ?: JsonArray(emptyList()))
            put(
                "business",
                buildJsonObject {
                    put("id", UUID.randomUUID().toString())
                    put("begin_at", System.currentTimeMillis())
                    put("name", prompt.take(30).ifEmpty { "chat" })
                    put("product", "cli")
                    put("type", "agent")
                    put("stage", "start")
                    put("model_key", modelKey)
                    put("version", QoderCosy.VERSION)
                },
            )
        }
    }

    private fun flatten(content: JsonElement?): String = when (content) {
        is JsonPrimitive -> content.content
        is JsonArray -> content.joinToString("\n") { flatten(it) }
        is JsonObject -> content.text("text").orEmpty()
        else -> ""
    }

    // ---------------------------------------------------------------- 响应侧

    /** 非流式响应的通道差异处理。 */
    fun decode(channel: Channel, body: JsonObject): JsonObject = when (channel) {
        // Qoder 的 HTTP 层永远是 SSE 信封，非流式由调用方聚合后再进来。
        Channel.TRAE -> body
        else -> body
    }

    // ------------------------------------------------------------------ 内部

    /** Qoder 的推理端点固定带这三个查询参数，缺了上游不认。 */
    private fun qoderUrl(path: String, region: String?): HttpUrl {
        val base = Channel.QODER.upstream.base(region).trimEnd('/')
        val query = "FetchKeys=llm_model_result&AgentId=agent_common&Encode=1"
        return (base + path + "?" + query).toHttpUrl()
    }

    private fun qoderSession(accountId: String, region: String?, token: String): QoderSession =
        checkNotNull(
            cosySessions.compute(accountId) { _, cached ->
                if (cached != null && cached.token == token && cached.region == region) {
                    cached
                } else {
                    val identity = auth.qoderIdentity(token, region)
                    QoderSession(
                        token = token,
                        region = region,
                        identity = identity,
                        signing = QoderCosy.Session(identity.uid, identity.name, token, identity.userType),
                    )
                }
            },
        )

    internal fun forgetQoderSession(accountId: String) {
        cosySessions.remove(accountId)
    }

    private fun Request.Builder.qoderHeaders(
        session: QoderCosy.Session,
        accountId: String,
        url: HttpUrl,
        payload: String,
        model: String = "",
    ): Request.Builder = apply {
        session.headers(
            body = payload,
            path = url.encodedPath,
            modelKey = model,
            machineId = uuid(accountId, "machine"),
            machineToken = "mt_${DeviceIdentity.derive(accountId, "QODER-mtoken")}",
            machineType = machineType(accountId),
        ).forEach { (name, value) -> header(name, value) }
    }

    private fun accountsSession(accountId: String, credentials: Credentials): String =
        credentials.channelRegion.orEmpty() + "-" + uuid(accountId, "session")

    /** 按账号稳定派生的 UUID 形状标识（对齐官方客户端的 machineId 形态）。 */
    private fun uuid(accountId: String, salt: String): String {
        val hash = DeviceIdentity.derive(accountId, salt)
        return buildString {
            append(hash, 0, 8).append('-')
            append(hash, 8, 12).append("-4").append(hash, 13, 16).append('-')
            append('a').append(hash, 17, 20).append('-')
            append(hash, 20, 32)
        }
    }

    private val machineTypes = listOf("windows", "mac", "linux")

    private fun machineType(accountId: String): String =
        machineTypes[(DeviceIdentity.derive(accountId, "QODER-mtype").first().code) % machineTypes.size]

    /** 用一次短推理验证已选模型和通道凭证。 */
    suspend fun probe(channel: Channel, accountId: String, credentials: Credentials, model: String): String? =
        withContext(Dispatchers.IO) {
            val route = channel.nativeRoutes.single()
            val responses = route == RelayRoute.RESPONSES
            val body = buildJsonObject {
                put("model", model)
                if (responses) {
                    put("input", "hi")
                } else {
                    put(
                        "messages",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    put("content", "hi")
                                },
                            )
                        },
                    )
                    put("max_tokens", 1)
                }
                put("stream", responses)
            }
            val request = try {
                request(channel, accountId, credentials, route, body, stream = responses)
            } catch (error: ChannelAuthException) {
                return@withContext error.message ?: "无法读取 Qoder 账号身份"
            } catch (_: java.io.IOException) {
                return@withContext "无法连接 Qoder 授权服务，请稍后重试"
            } catch (error: IllegalArgumentException) {
                return@withContext error.message ?: "请求构造失败"
            } catch (error: IllegalStateException) {
                return@withContext error.message ?: "请求构造失败"
            }
            try {
                http.newCall(request).awaitResponse().use { response -> probeResult(channel, response) }
            } catch (error: java.io.IOException) {
                "连通性检查未完成：${error.message ?: "网络或响应异常"}"
            }
        }

    private fun probeResult(channel: Channel, response: Response): String? {
        val source = response.body?.source() ?: return "上游没有返回验证结果（HTTP ${response.code}）"
        val contentType = response.header("Content-Type").orEmpty()
        val eventStream = contentType.contains("text/event-stream", ignoreCase = true) ||
            (channel == Channel.QODER && (!source.request(1) || source.peek().readByte() != '{'.code.toByte()))
        if (response.isSuccessful && eventStream) {
            val reader = SseReader(source)
            val decoder = ChannelStreamDecoder(channel)
            repeat(32) {
                val frame = reader.read() ?: return "上游流结束，未返回有效模型响应"
                for (data in decoder.decode(SseFrameLike(frame.event, frame.data))) {
                    val body = probeJson(data)
                    probeError(body)?.let { return it }
                    if (body?.text("type") in setOf("error", "response.failed") || frame.event == "error") {
                        return "上游返回推理错误"
                    }
                    if (body?.text("type") in setOf("response.output_text.delta", "response.completed") ||
                        (body?.get("choices") as? JsonArray)?.isNotEmpty() == true
                    ) {
                        return null
                    }
                }
            }
            return "上游未返回有效模型响应"
        }
        val body = if (source.request(64 * 1024L + 1)) null else probeJson(source.readUtf8())
        if (channel == Channel.QODER && qoderLoginExpired(body)) return QODER_LOGIN_EXPIRED
        probeError(body)?.let { return it }
        if (!response.isSuccessful) return body?.text("message")?.take(200) ?: "上游拒绝（HTTP ${response.code}）"
        return if ((body?.get("choices") as? JsonArray)?.isNotEmpty() == true ||
            body?.text("status") == "completed"
        ) {
            null
        } else {
            "上游未返回有效模型响应"
        }
    }

    private fun probeJson(raw: String): JsonObject? =
        runCatching { appJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    private fun probeError(body: JsonObject?): String? =
        (body?.get("error") as? JsonObject)?.text("message")?.take(200)

    private val http: okhttp3.OkHttpClient = auth.client

    private val modelHttp = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun discoverModels(channel: Channel, accountId: String, credentials: Credentials): List<String> {
        check(channel.upstream.modelsPath != null) { "此通道未提供模型列表，请手动设置模型" }
        return withContext(Dispatchers.IO) {
            val request = modelsRequest(channel, accountId, credentials) ?: error("请先登录此通道")
            modelHttp.newCall(request).awaitResponse().use { response ->
                if (channel != Channel.QODER) {
                    check(response.isSuccessful) { "无法获取模型列表（HTTP ${response.code}）" }
                }
                val source = response.body?.source() ?: error("上游未返回模型列表")
                check(!source.request(1024 * 1024L + 1)) { "模型列表超过大小限制" }
                val json = runCatching { appJson.parseToJsonElement(source.readUtf8()) }.getOrNull()
                if (channel == Channel.QODER && qoderLoginExpired(json as? JsonObject)) error(QODER_LOGIN_EXPIRED)
                check(response.isSuccessful) { "无法获取模型列表（HTTP ${response.code}）" }
                parseModels(json ?: error("无法读取模型列表"), channel)
            }
        }
    }

    private fun parseModels(json: JsonElement, channel: Channel): List<String> {
        val response = json as? JsonObject
        check(response?.get("success") != JsonPrimitive(false) && response?.get("error") in listOf(null, JsonNull)) {
            "上游拒绝了模型列表请求"
        }
        val data = response?.get("data")
        val groups = if (channel == Channel.QODER) listOf("assistant", "developer", "chat") else emptyList()
        val entries = json as? JsonArray ?: data as? JsonArray
            ?: (data as? JsonObject)?.modelArray(groups) ?: response?.modelArray(groups)
            ?: error("上游返回的模型列表格式不受支持")
        val keys = listOf("modelKey", "model_key", "key", "modelId", "model_id", "id")
        val models = entries.mapNotNull { entry ->
            if (channel == Channel.QODER && (entry as? JsonObject)?.get("enable") == JsonPrimitive(false)) {
                return@mapNotNull null
            }
            val id = when (entry) {
                is JsonPrimitive -> entry.takeIf { it.isString }?.content
                is JsonObject -> keys.firstNotNullOfOrNull { key ->
                    (entry[key] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content
                }

                else -> null
            }
            id?.trim()?.takeIf { it.isNotEmpty() && it.length <= 256 && it.none(Char::isISOControl) }
        }.distinct()
        check(
            entries.isEmpty() || models.isNotEmpty() ||
                (channel == Channel.QODER && entries.all { (it as? JsonObject)?.get("enable") == JsonPrimitive(false) }),
        ) { "上游列表中没有可识别的模型 ID" }
        return models
    }

    private fun JsonObject.modelArray(groups: List<String>): JsonArray? {
        val availableGroups = groups.mapNotNull { get(it) as? JsonArray }
        return listOf("models", "modelList", "model_list", "list").firstNotNullOfOrNull { get(it) as? JsonArray }
            ?: availableGroups.firstOrNull { it.isNotEmpty() }
            ?: availableGroups.firstOrNull()
    }

    /** 订阅通道的模型列表请求。 */
    fun modelsRequest(channel: Channel, accountId: String, credentials: Credentials): Request? {
        val path = channel.upstream.modelsPath ?: return null
        val token = credentials.channelAccessToken?.trim()?.takeIf(String::isNotBlank) ?: return null
        require(isValidHeaderSecret(token)) { "通道凭证包含非法字符或换行，请重新登录或重新粘贴" }
        val region = credentials.channelRegion
        if (channel == Channel.QODER) {
            val url = (channel.upstream.base(region).trimEnd('/') + path).toHttpUrl().newBuilder()
                .addQueryParameter("Encode", "1")
                .build()
            return Request.Builder()
                .url(url)
                .qoderHeaders(qoderSession(accountId, region, token).signing, accountId, url, payload = "")
                .header("Accept", "application/json")
                .get()
                .build()
        }
        return Request.Builder()
            .url((channel.upstream.base(region).trimEnd('/') + path).toHttpUrl())
            .header("User-Agent", channel.fingerprint.userAgentFor(region))
            .header("Authorization", "${channel.fingerprint.authorizationScheme} $token")
            .apply {
                channel.fingerprint.duplicatedTokenHeader?.let {
                    header(it, token)
                }
                auth.identityHeaders(channel, accountId, region).forEach { (name, value) -> header(name, value) }
            }
            .get()
            .build()
    }
}

/** 流式响应里把通道自己的帧翻成 OpenAI chunk。 */
class ChannelStreamDecoder(private val channel: Channel) {
    private var started = false

    fun decode(frame: SseFrameLike): List<String> = when (channel) {
        Channel.TRAE -> traeFrames(frame)
        Channel.QODER -> qoderFrames(frame)
        else -> listOf(frame.data)
    }

    /** Trae 用 event: output + {"response": "..."} 逐段吐正文。 */
    private fun traeFrames(frame: SseFrameLike): List<String> {
        if (frame.event == "metadata") return emptyList()
        if (frame.event == "done") return listOf("[DONE]")
        if (frame.event == "error") return listOf(frame.data)
        val parsed = runCatching { appJson.parseToJsonElement(frame.data).jsonObject }.getOrNull()
            ?: return emptyList()
        if (frame.event != "output") {
            if (frame.event == "token_usage") return emptyList()
            return emptyList()
        }
        val text = parsed.text("response")
        val reasoning = parsed.text("reasoning_content")
        if (text.isNullOrEmpty() && reasoning.isNullOrEmpty()) return emptyList()
        return listOf(
            buildJsonObject {
                put("object", "chat.completion.chunk")
                put("id", "trae")
                put("model", "")
                put(
                    "choices",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("index", 0)
                                put(
                                    "delta",
                                    buildJsonObject {
                                        if (!started) {
                                            put("role", "assistant")
                                            started = true
                                        }
                                        if (!reasoning.isNullOrEmpty()) put("reasoning_content", reasoning)
                                        if (!text.isNullOrEmpty()) put("content", text)
                                    },
                                )
                            },
                        )
                    },
                )
            }.toString(),
        )
    }

    /** Qoder 的帧是 {headers, body, statusCodeValue} 信封，body 里才是真正的 chunk。 */
    private fun qoderFrames(frame: SseFrameLike): List<String> {
        if (frame.event == "ping") return emptyList()
        if (frame.data.trim() == "[DONE]") return listOf("[DONE]")
        val outer = runCatching { appJson.parseToJsonElement(frame.data) as? JsonObject }.getOrNull()
            ?: return emptyList()
        val inner = outer["body"]
        val innerObject = when (inner) {
            is JsonObject -> inner
            is JsonPrimitive -> inner.takeIf { it.isString && it.content.contains("Login expired", ignoreCase = true) }?.let {
                runCatching { appJson.parseToJsonElement(it.content) as? JsonObject }.getOrNull()
            }
            else -> null
        }
        val expired = qoderLoginExpired(outer) || qoderLoginExpired(innerObject)
        val status = if (expired) 401 else outer.integer("statusCodeValue")
        if (status != null && status !in 200..299) {
            val code = status.takeIf { it in 400..599 } ?: 502
            return listOf(
                buildJsonObject {
                    put(
                        "error",
                        buildJsonObject {
                            put("code", code)
                            put("message", if (expired) QODER_LOGIN_EXPIRED else qoderUpstreamError(code))
                        },
                    )
                }.toString(),
            )
        }
        return when (inner) {
            is JsonObject -> listOf(inner.toString())
            is JsonPrimitive -> inner.takeIf { it.isString && it.content.isNotBlank() }?.let { listOf(it.content) }.orEmpty()
            else -> if (outer["choices"] is JsonArray || outer["error"] is JsonObject) listOf(frame.data) else emptyList()
        }
    }

    /** 将只能走 SSE 的通道（如 Qoder）聚合成标准 OpenAI 非流式 chat.completion JSON。 */
    fun aggregateChatCompletion(model: String, frames: Sequence<SseFrameLike>): JsonObject {
        val content = StringBuilder()
        val reasoning = StringBuilder()
        var finishReason: String? = null
        var responseId = "chatcmpl-${UUID.randomUUID().toString().take(8)}"
        var resolvedModel = model
        var usage: JsonObject? = null
        var errorMessage: String? = null

        for (frame in frames) {
            for (rawChunk in decode(frame)) {
                val trimmed = rawChunk.trim()
                if (trimmed.isEmpty() || trimmed == "[DONE]") continue
                val chunk = runCatching { appJson.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: continue
                (chunk["error"] as? JsonObject)?.text("message")?.let {
                    errorMessage = it
                }
                chunk.text("id")?.let { responseId = it }
                chunk.text("model")?.let { resolvedModel = it }
                (chunk["usage"] as? JsonObject)?.let { usage = it }
                val choices = chunk["choices"] as? JsonArray ?: continue
                val firstChoice = choices.firstOrNull() as? JsonObject ?: continue
                firstChoice.text("finish_reason")?.let { finishReason = it }
                val delta = (firstChoice["delta"] as? JsonObject) ?: (firstChoice["message"] as? JsonObject)
                delta?.text("content")?.let { content.append(it) }
                delta?.text("reasoning_content")?.let { reasoning.append(it) }
            }
        }
        if (errorMessage != null && content.isEmpty() && reasoning.isEmpty()) {
            throw IllegalStateException(errorMessage)
        }
        return buildJsonObject {
            put("id", responseId)
            put("object", "chat.completion")
            put("created", System.currentTimeMillis() / 1000L)
            put("model", resolvedModel)
            put(
                "choices",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("index", 0)
                            put(
                                "message",
                                buildJsonObject {
                                    put("role", "assistant")
                                    put("content", content.toString())
                                    if (reasoning.isNotEmpty()) {
                                        put("reasoning_content", reasoning.toString())
                                    }
                                },
                            )
                            put("finish_reason", finishReason ?: "stop")
                        },
                    )
                },
            )
            usage?.let { put("usage", it) }
        }
    }
}

internal const val QODER_LOGIN_EXPIRED = "Qoder 登录已过期（105 / Login expired），请重新登录"

internal fun qoderLoginExpired(body: JsonObject?): Boolean =
    body?.text("code") == "105" && body.text("message").equals("Login expired", ignoreCase = true)

internal fun qoderUpstreamError(status: Int): String = when (status) {
    400, 422 -> "Qoder 拒绝了请求，请核对所选模型"
    401 -> "Qoder 授权无效或已过期，请重新登录"
    403 -> "Qoder 拒绝访问，请检查账号区域及模型权限"
    429 -> "Qoder 请求过多或额度受限，请稍后重试"
    else -> "Qoder 上游调用失败（HTTP $status）"
}

/** 解码器只需要这两个字段，用轻量结构承接，避免依赖 gateway 包内部类型。 */
data class SseFrameLike(val event: String?, val data: String)
