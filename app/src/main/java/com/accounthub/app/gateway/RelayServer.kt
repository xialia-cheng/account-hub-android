package com.accounthub.app.gateway

import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.domain.adapter.providerKey
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.channel.ChannelAuth
import com.accounthub.app.domain.channel.ChannelAuthException
import com.accounthub.app.domain.channel.ChannelStreamDecoder
import com.accounthub.app.domain.channel.ChannelUpstream
import com.accounthub.app.domain.channel.SseFrameLike
import com.accounthub.app.domain.channel.qoderLoginExpired
import com.accounthub.app.domain.channel.qoderUpstreamError
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.util.awaitResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.coroutines.coroutineContext

class RelayServer(
    private val repository: AccountRepository,
    httpClient: OkHttpClient,
    private val scheduler: AccountScheduler = AccountScheduler(),
    private val translator: ProtocolTranslator = ProtocolTranslator(),
    channelAuth: ChannelAuth? = null,
    channelUpstream: ChannelUpstream? = null,
) {
    private val http = httpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
    private val lifecycle = Mutex()
    private val channelAuth = channelAuth ?: ChannelAuth(http)
    private val channelUpstream = channelUpstream ?: ChannelUpstream(this.channelAuth)
    private val refreshLocks = ConcurrentHashMap<String, Mutex>()
    private val discoveredModels = ConcurrentHashMap<String, List<String>>()
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var serverScope: CoroutineScope? = null
    private val _runningPort = MutableStateFlow<Int?>(null)
    val runningPortFlow: StateFlow<Int?> = _runningPort

    val runningPort: Int?
        get() = _runningPort.value

    fun updateDiscoveredModels(accountId: String, models: List<String>) {
        if (models.isEmpty()) {
            discoveredModels.remove(accountId)
        } else {
            discoveredModels[accountId] = models.distinct()
        }
    }

    fun removeAccountState(accountId: String) {
        discoveredModels.remove(accountId)
        channelUpstream.forgetQoderSession(accountId)
        refreshLocks.remove(accountId)
        scheduler.forgetAccount(accountId)
    }

    fun schedulerSnapshot(): Map<String, AccountScheduler.AccountRuntimeStatus> = scheduler.snapshot()

    fun clearCooldown(accountId: String? = null) {
        if (accountId == null) scheduler.clearAllCooldowns() else scheduler.clearCooldown(accountId)
    }

    suspend fun start(port: Int, localToken: String): Int = lifecycle.withLock {
        require(port in 0..65535 && localToken.length >= 32)
        val currentPort = runningPort
        if (currentPort != null) {
            check(port == currentPort) { "Relay already started on a different port" }
            return@withLock currentPort
        }
        // CIO reports startup failure to the caller and rethrows it from its own launch coroutine.
        val engineScope = CoroutineScope(
            CoroutineExceptionHandler { _, failure ->
                Logger.getLogger(RelayServer::class.java.name).log(Level.WARNING, "Local gateway engine stopped", failure)
            },
        )
        val engine = engineScope.embeddedServer(CIO, host = "127.0.0.1", port = port) {
            routing {
                get("/health") { call.respondText("ok") }
                get("/v1/models") {
                    if (call.authorize(localToken)) call.respondModels()
                }
                get("/v1/models/{id...}") {
                    if (call.authorize(localToken)) {
                        val modelId = call.parameters.getAll("id")?.joinToString("/").orEmpty()
                        call.respondModel(modelId)
                    }
                }
                for (route in listOf(RelayRoute.CHAT, RelayRoute.RESPONSES, RelayRoute.MESSAGES)) {
                    post(route.path) {
                        if (call.authorize(localToken)) relay(call, route)
                    }
                }
                post("/v1beta/models/{operation}") {
                    if (call.authorize(localToken)) relay(call, RelayRoute.GEMINI, call.parameters["operation"])
                }
            }
        }
        try {
            val activePort = withTimeoutOrNull(4_000) {
                engine.startSuspend(wait = false)
                engine.engine.resolvedConnectors().firstOrNull()?.port
            } ?: throw IOException("Local gateway did not bind its port")
            server = engine
            serverScope = engineScope
            _runningPort.value = activePort
            activePort
        } catch (error: Exception) {
            withContext(NonCancellable + Dispatchers.IO) {
                engineScope.cancel()
                try {
                    withTimeoutOrNull(2_000) { engine.stopSuspend(0, 1000) }
                } catch (cleanup: Exception) {
                    if (cleanup !== error) error.addSuppressed(cleanup)
                }
            }
            coroutineContext.ensureActive()
            if (error is CancellationException) {
                throw IOException("Local gateway could not start", error)
            }
            throw error
        }
    }

    suspend fun stop() = lifecycle.withLock {
        val engine = server ?: return@withLock
        try {
            withContext(NonCancellable + Dispatchers.IO) { engine.stopSuspend(100, 2000) }
        } finally {
            serverScope?.cancel()
            serverScope = null
            server = null
            _runningPort.value = null
        }
    }

    private suspend fun ApplicationCall.authorize(token: String): Boolean {
        val provided = request.headers["Authorization"]?.takeIf { it.startsWith("Bearer ", true) }?.substring(7)
            ?: request.headers["x-api-key"] ?: request.headers["x-goog-api-key"]
        if (provided == null || !MessageDigest.isEqual(token.toByteArray(Charsets.UTF_8), provided.toByteArray(Charsets.UTF_8))) {
            problem(401, "Invalid local gateway token")
            return false
        }
        return true
    }

    private suspend fun collectPoolModels(pool: String): List<String> {
        val now = System.currentTimeMillis()
        val accounts = repository.relayAccounts().filter { account ->
            val subscription = Channel.of(account.presetId) != null
            pool in account.poolIds &&
                (subscription || account.baseUrl.isNotBlank()) &&
                account.enabledRoutes.isNotEmpty() &&
                account.expiryDateEpochMs?.let { it <= now } != true
        }
        return accounts.flatMap { account ->
            if (account.modelAliases.isNotEmpty()) {
                account.modelAliases.keys
            } else {
                discoveredModels[account.id].orEmpty()
            }
        }.filter(String::isNotBlank).distinct().sorted()
    }

    private suspend fun ApplicationCall.respondModels() {
        val pool = request.headers["x-relay-pool"] ?: "default"
        val models = collectPoolModels(pool)
        respondText(
            buildJsonObject {
                put("object", "list")
                put(
                    "data",
                    JsonArray(
                        models.map { model ->
                            buildJsonObject {
                                put("id", model)
                                put("object", "model")
                                put("created", 0)
                                put("owned_by", "pocket-relay")
                            }
                        },
                    ),
                )
            }.toString(),
            ContentType.Application.Json,
        )
    }

    private suspend fun ApplicationCall.respondModel(modelId: String) {
        val pool = request.headers["x-relay-pool"] ?: "default"
        val models = collectPoolModels(pool)
        if (modelId.isBlank() || modelId !in models) {
            return problem(404, "Model '$modelId' not found in pool '$pool'")
        }
        respondText(
            buildJsonObject {
                put("id", modelId)
                put("object", "model")
                put("created", 0)
                put("owned_by", "pocket-relay")
            }.toString(),
            ContentType.Application.Json,
        )
    }

    private suspend fun relay(call: ApplicationCall, route: RelayRoute, operation: String? = null) {
        val payload = try {
            val body = parseObject(call.receiveBounded())
            val gemini = if (route == RelayRoute.GEMINI) parseGemini(operation) else null
            val alias = gemini?.first ?: body.requiredText("model")
            require(alias.isNotBlank() && alias.length <= 256)
            val streaming = gemini?.second ?: body.bool("stream")
            val pool = call.request.headers["x-relay-pool"] ?: "default"
            val affinity = call.request.headers["session_id"]?.takeIf { it.isNotBlank() && it.length <= 256 }
                ?.let { AccountScheduler.Affinity(pool, route, alias, it) }
            RelayPayload(body, alias, streaming, pool, affinity)
        } catch (_: PayloadTooLarge) {
            return call.problem(413, "Request exceeds the gateway size limit")
        } catch (_: IllegalArgumentException) {
            return call.problem(400, "Invalid JSON body, model or Gemini operation")
        }
        relayPayload(call, route, payload)
    }

    private suspend fun relayPayload(call: ApplicationCall, route: RelayRoute, payload: RelayPayload) {
        val prevResponseId = payload.body.text("previous_response_id")?.takeIf(String::isNotBlank)
        val conversationId = payload.body.text("conversation")?.takeIf(String::isNotBlank)
        val stateful = route == RelayRoute.RESPONSES && (prevResponseId != null || conversationId != null)
        val pinnedOnly = route == RelayRoute.RESPONSES && prevResponseId != null
        if (stateful && payload.affinity == null) {
            return call.problem(400, "Set session_id before creating a stateful Responses conversation")
        }
        val candidates = repository.relayAccounts().flatMap { account ->
            // 订阅通道的账号 baseUrl 可以为空：端点由 Channel 常量决定，不靠用户填。
            val subscription = Channel.of(account.presetId) != null
            if (payload.pool !in account.poolIds || route !in account.enabledRoutes ||
                (!subscription && account.baseUrl.isEmpty()) ||
                account.expiryDateEpochMs?.let { it <= System.currentTimeMillis() } == true
            ) {
                return@flatMap emptyList()
            }
            val model = account.modelAliases[payload.alias] ?: payload.alias.takeIf { account.modelAliases.isEmpty() }
                ?: return@flatMap emptyList()
            val upstreams = account.upstreamRoutes.ifEmpty { account.enabledRoutes }
            upstreams.mapNotNull { upstream ->
                if (stateful && upstream != RelayRoute.RESPONSES) return@mapNotNull null
                val hops = translator.hops(route, upstream) ?: return@mapNotNull null
                AccountScheduler.Candidate(account, upstream, hops, model)
            }
        }
        val excludedAccounts = mutableSetOf<String>()
        val excludedRoutes = mutableSetOf<Pair<String, RelayRoute>>()
        var last = Failure(503, "No available account in the selected pool")
        repeat(MAX_ATTEMPTS) {
            val available = candidates.filter { candidate ->
                candidate.account.id !in excludedAccounts &&
                    (candidate.account.id to candidate.route) !in excludedRoutes
            }
            val lease = scheduler.acquire(available, payload.affinity, excludedAccounts, pinnedOnly)
                ?: return call.problem(last.code, last.message)
            val result = lease.use {
                attempt(call, route, payload, lease, stateful)
            }
            if (result == null) return
            last = result
            if (result.excludeRouteOnly) {
                excludedRoutes += lease.candidate.account.id to lease.candidate.route
            } else {
                excludedAccounts += lease.candidate.account.id
            }
            if (stateful || !result.retry) return call.problem(last.code, last.message)
        }
        call.problem(last.code, last.message)
    }

    private suspend fun attempt(
        call: ApplicationCall,
        route: RelayRoute,
        payload: RelayPayload,
        lease: AccountScheduler.Lease,
        stateful: Boolean,
    ): Failure? {
        val candidate = lease.candidate
        val account = candidate.account
        val current = try {
            repository.findWithCredentials(account.id)
        } catch (_: GeneralSecurityException) {
            return Failure(503, "Account credentials could not be decrypted", true)
        } catch (_: IllegalStateException) {
            return Failure(503, "Account credentials could not be decrypted", true)
        }
        fun matchesConfiguration(updated: Account): Boolean =
            updated.relayEnabled && updated.presetId == account.presetId && updated.baseUrl == account.baseUrl &&
                updated.modelAliases == account.modelAliases && route in updated.enabledRoutes &&
                payload.pool in updated.poolIds && candidate.route in updated.upstreamRoutes.ifEmpty { updated.enabledRoutes }

        if (current == null || !matchesConfiguration(current.first)) {
            return Failure(503, "Account configuration changed", true)
        }
        val channel = Channel.of(account.presetId)
        val credentials = if (channel != null && channelAuth.canRefresh(channel) &&
            !current.second.channelRefreshToken.isNullOrBlank() && channelAuth.needsRefresh(current.second)
        ) {
            refreshChannelCredentials(account, channel, ::matchesConfiguration)
                ?: return Failure(503, "Account configuration changed or credentials could not be read", true)
        } else {
            current.second
        }
        val secret = if (channel == null) credentials.apiKey else credentials.channelAccessToken
        if (secret.isNullOrBlank()) return Failure(503, "An enabled account is missing upstream credentials", true)
        val body = try {
            translator.request(route, candidate.route, payload.body, candidate.model, payload.streaming)
        } catch (e: UnsupportedTranslation) {
            return Failure(422, e.message ?: "Unsupported conversion", retry = true, excludeRouteOnly = true)
        }

        val request = try {
            if (channel != null) {
                withContext(Dispatchers.IO) {
                    channelUpstream.request(
                        channel = channel,
                        accountId = account.id,
                        credentials = credentials,
                        route = candidate.route,
                        body = body,
                        stream = payload.streaming,
                    )
                }
            } else {
                Request.Builder()
                    .url(apiEndpoint(account.baseUrl, candidate.route, candidate.model, payload.streaming))
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .providerKey(candidate.route, secret)
                    .build()
            }
        } catch (error: ChannelAuthException) {
            return Failure(if (error.statusCode == 401) 401 else 502, error.message ?: "Qoder authorization failed", true)
        } catch (_: IOException) {
            return Failure(502, "Could not connect to Qoder authorization service", true)
        } catch (_: IllegalArgumentException) {
            return Failure(502, "Invalid upstream configuration", true)
        }

        val time = System.nanoTime()
        var status = 502
        var usage = Usage()
        var committed = false
        var rateWindows = emptyList<QuotaWindow>()
        val upstreamCall = http.newCall(request)
        try {
            val response = upstreamCall.awaitResponse()
            response.use { upstream ->
                status = upstream.code
                if (!upstream.isSuccessful) {
                    if (status == 429) {
                        rateWindows = RateLimitHeaders.read(upstream.headers, candidate.model, System.currentTimeMillis())
                    }
                    val cool = shouldCoolDown(account, status)
                    val cooldownDuration = if (status == 401) {
                        maxOf(cooldown(upstream), AUTH_COOLDOWN_MS)
                    } else {
                        cooldown(upstream)
                    }
                    if (cool) lease.coolDown(cooldownDuration)
                    val retry = cool && !stateful
                    if (channel == Channel.QODER) {
                        val code = status.takeIf { it in 400..599 } ?: 502
                        return Failure(code, qoderUpstreamError(code), retry)
                    }
                    if (retry) {
                        val msg = if (status == 401) "Upstream authentication failed" else "Upstream rejected the request"
                        return Failure(status, msg, true)
                    }
                    committed = true
                    if (status == 401) {
                        call.problem(502, "Upstream authentication failed; verify account API key")
                    } else {
                        call.errorFrom(upstream)
                    }
                    return null
                }
                rateWindows = RateLimitHeaders.read(upstream.headers, candidate.model, System.currentTimeMillis())
                val source = upstream.body?.source() ?: run {
                    status = 502
                    return Failure(502, "Upstream returned an empty body", true)
                }
                if (channel == Channel.QODER &&
                    upstream.header("Content-Type")?.contains("application/json", ignoreCase = true) == true
                ) {
                    val expired = runInterruptible(Dispatchers.IO) {
                        val peek = source.peek()
                        if (peek.request(MAX_ERROR_BYTES + 1)) {
                            false
                        } else {
                            qoderLoginExpired(runCatching { parseObject(peek.readUtf8()) }.getOrNull())
                        }
                    }
                    if (expired) throw RetryableStreamError(401)
                }
                if (payload.streaming) {
                    val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                        if (cause is CancellationException) upstreamCall.cancel()
                    }
                    try {
                        val parser = SseReader(source)
                        val stream = if (route == candidate.route) {
                            null
                        } else {
                            val includeChatUsage = if (route == RelayRoute.CHAT) {
                                payload.body.obj("stream_options")?.bool("include_usage") == true
                            } else {
                                true
                            }
                            streamTranslation(candidate.route, route, includeChatUsage)
                        }
                        val decoder = channel?.let { ChannelStreamDecoder(it) }
                        val first = readFirst(parser, stream, decoder, channel)
                        usage = usage.merge(first.usage)
                        committed = true
                        lease.bind(payload.affinity)
                        call.respondBytesWriter(ContentType.Text.EventStream, HttpStatusCode.fromValue(status)) {
                            for (frame in first.frames) writeFully(frame.encode().encodeToByteArray())
                            flush()
                            upstreamStream@ while (stream?.completed != true) {
                                val raw = runInterruptible(Dispatchers.IO) { parser.read() } ?: break
                                for (frame in channelFrames(decoder, raw)) {
                                    usage = usage.merge(usageFrom(frame))
                                    val outgoing = stream?.consume(frame) ?: listOf(frame)
                                    for (event in outgoing) writeFully(event.encode().encodeToByteArray())
                                    if (outgoing.isNotEmpty()) flush()
                                    if (channel == Channel.QODER && frame.data == "[DONE]") break@upstreamStream
                                }
                            }
                            if (stream != null && !stream.completed) {
                                for (event in stream.end()) writeFully(event.encode().encodeToByteArray())
                                flush()
                                if (!stream.completed) throw IOException("Upstream stream ended early")
                            }
                        }
                    } finally {
                        cancelHandle.dispose()
                    }
                } else {
                    val isSseResponse = channel == Channel.QODER ||
                        upstream.header("Content-Type")?.contains("text/event-stream", ignoreCase = true) == true
                    val upstreamBody = runInterruptible(Dispatchers.IO) {
                        try {
                            if (channel != null && isSseResponse) {
                                aggregateChannelSse(SseReader(source), channel, candidate.model)
                            } else {
                                if (source.request(MAX_RESPONSE_BYTES + 1)) throw IOException("Upstream response too large")
                                parseObject(source.readUtf8())
                            }
                        } catch (err: UnsupportedTranslation) {
                            lease.coolDown(DEFAULT_COOLDOWN_MS)
                            throw err
                        } catch (err: IllegalStateException) {
                            lease.coolDown(DEFAULT_COOLDOWN_MS)
                            throw IOException(err.message ?: "Upstream Qoder stream error", err)
                        }
                    }
                    usage = Usage.from(upstreamBody)
                    val result = translator.response(candidate.route, route, upstreamBody)
                    committed = true
                    lease.bind(payload.affinity)
                    call.respondText(result.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))
                }
            }
            return null
        } catch (error: RetryableStreamError) {
            status = error.statusCode
            if (channel == Channel.QODER) {
                val retry = shouldCoolDown(account, status)
                if (retry) lease.coolDown(if (status == 401) AUTH_COOLDOWN_MS else DEFAULT_COOLDOWN_MS)
                return Failure(status, qoderUpstreamError(status), retry && !stateful)
            }
            lease.coolDown(DEFAULT_COOLDOWN_MS)
            return Failure(status, "Upstream rejected the stream before its first event", !stateful)
        } catch (error: SocketTimeoutException) {
            status = 504
            if (committed) throw error
            lease.coolDown(DEFAULT_COOLDOWN_MS)
            return Failure(status, "Upstream timed out", !stateful)
        } catch (error: IOException) {
            status = 502
            if (committed) throw error
            lease.coolDown(DEFAULT_COOLDOWN_MS)
            return Failure(status, "Upstream connection interrupted", !stateful)
        } catch (error: UnsupportedTranslation) {
            status = 502
            if (committed) throw IOException("Upstream stream cannot be converted", error)
            return Failure(status, "Upstream response is incompatible with this route", true, excludeRouteOnly = true)
        } catch (error: CancellationException) {
            status = 499
            upstreamCall.cancel()
            throw error
        } finally {
            val log = RelayLog(
                UUID.randomUUID().toString(), System.currentTimeMillis(), route.path, payload.alias, candidate.model,
                account.id, (System.nanoTime() - time) / 1_000_000, usage.input, usage.output, status,
            )
            withContext(NonCancellable) {
                try {
                    repository.log(log)
                    repository.updateRelayWindows(account.id, rateWindows)
                } catch (error: Exception) {
                    // Telemetry must not replace an already committed response.
                    System.err.println("Pocket Relay could not save request metadata: ${error.javaClass.simpleName}")
                }
            }
        }
    }

    /**
     * 通道 token 续期。
     *
     * 只有能自动续期的通道才会走这里；失败时沿用旧 token（可能还能用），
     * 真失效会由上游 401 反映出来。
     */
    private suspend fun refreshChannelCredentials(
        account: Account,
        channel: Channel,
        matchesConfiguration: (Account) -> Boolean,
    ): Credentials? {
        val accountId = account.id
        val lock = refreshLocks.getOrPut(accountId) { Mutex() }
        return lock.withLock {
            val latest = readChannelCredentials(accountId, matchesConfiguration) ?: return@withLock null
            if (!channelAuth.needsRefresh(latest) || latest.channelRefreshToken.isNullOrBlank()) return@withLock latest
            try {
                val tokens = withContext(Dispatchers.IO) { channelAuth.refresh(channel, latest) }
                val renewed = latest.copy(
                    channelAccessToken = tokens.accessToken,
                    channelRefreshToken = tokens.refreshToken ?: latest.channelRefreshToken,
                    channelExpiresAt = tokens.expiresAtEpochMs,
                )
                val current = readChannelCredentials(accountId, matchesConfiguration) ?: return@withLock null
                coroutineContext.ensureActive()
                if (current == latest) {
                    repository.replaceChannelCredentials(accountId, account.presetId, latest, renewed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                System.err.println("Pocket Relay could not refresh the channel token: ${error.javaClass.simpleName}")
            }
            readChannelCredentials(accountId, matchesConfiguration)
        }
    }

    private suspend fun readChannelCredentials(
        accountId: String,
        matchesConfiguration: (Account) -> Boolean,
    ): Credentials? =
        com.accounthub.app.util.runSuspendCatching { repository.findWithCredentials(accountId) }.getOrNull()
            ?.takeIf { matchesConfiguration(it.first) }?.second

    /** 订阅通道的帧形状与 OpenAI 不同，先解码成标准 chunk 再走通用流程。 */
    private fun channelFrames(decoder: ChannelStreamDecoder?, frame: SseFrame): List<SseFrame> {
        if (decoder == null) return listOf(frame)
        return decoder.decode(SseFrameLike(frame.event, frame.data)).map { data ->
            SseFrame(event = null, data = data)
        }
    }

    private fun aggregateChannelSse(
        reader: SseReader,
        channel: Channel,
        model: String,
    ): JsonObject {
        val decoder = ChannelStreamDecoder(channel)
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val tools = sortedMapOf<Int, ToolFragments>()
        var id: String? = null
        var resolvedModel = model
        var finishReason = "stop"
        var usage = Usage()
        var totalChars = 0
        var sawChoice = false

        upstreamStream@ while (true) {
            val raw = reader.read() ?: break
            for (frame in channelFrames(decoder, raw)) {
                if (channel == Channel.QODER && frame.data == "[DONE]") break@upstreamStream
                if (frame.isPing || frame.data == "[DONE]") continue
                val chunk = parseObject(frame.data)
                streamErrorStatus(frame, channel)?.let { throw RetryableStreamError(it) }
                if (chunk.streamError() != null) {
                    val msg = chunk.streamError()?.text("message") ?: "Upstream channel returned an error"
                    unsupported(msg)
                }
                id = chunk.text("id") ?: id
                resolvedModel = chunk.text("model")?.takeIf(String::isNotBlank) ?: resolvedModel
                usage = usage.merge(Usage.from(chunk))
                val choice = chunk.objects("choices").firstOrNull() ?: continue
                sawChoice = true
                finishReason = choice.text("finish_reason") ?: finishReason
                val delta = choice.obj("delta") ?: choice.obj("message")
                delta?.text("content")?.let { part ->
                    totalChars += part.length
                    if (totalChars > MAX_RESPONSE_BYTES) throw IOException("Upstream response too large")
                    text.append(part)
                }
                delta?.text("reasoning_content")?.let { part ->
                    totalChars += part.length
                    if (totalChars > MAX_RESPONSE_BYTES) throw IOException("Upstream response too large")
                    reasoning.append(part)
                }
                delta?.objects("tool_calls")?.forEach { call ->
                    val index = call.integer("index") ?: 0
                    tools.getOrPut(index) { ToolFragments() }.append(call.text("id"), call.obj("function"))
                }
            }
        }

        if (channel == Channel.QODER && !sawChoice) throw RetryableStreamError(502)
        val message = buildJsonObject {
            put("role", "assistant")
            put("content", text.toString())
            if (reasoning.isNotEmpty()) put("reasoning_content", reasoning.toString())
            if (tools.isNotEmpty()) {
                put("tool_calls", JsonArray(tools.values.map { it.finish() }))
            }
        }
        val envelope = buildJsonObject {
            put("id", id ?: "chatcmpl-${UUID.randomUUID()}")
            put("model", resolvedModel)
            if (usage.input > 0 || usage.output > 0) {
                put(
                    "usage",
                    buildJsonObject {
                        put("prompt_tokens", usage.input)
                        put("completion_tokens", usage.output)
                    },
                )
            }
        }
        val resolvedStop = if (tools.isNotEmpty() && finishReason == "stop") "tool_calls" else finishReason
        return completion(envelope, message, resolvedStop)
    }

    private suspend fun readFirst(
        reader: SseReader,
        stream: StreamTranslation?,
        decoder: ChannelStreamDecoder?,
        channel: Channel?,
    ): FirstFrames {
        var usage = Usage()
        repeat(256) {
            val raw = runInterruptible(Dispatchers.IO) { reader.read() } ?: throw IOException("No SSE event")
            for (event in channelFrames(decoder, raw)) {
                if (event.isPing) continue
                streamErrorStatus(event, channel)?.let { throw RetryableStreamError(it) }
                if (channel == Channel.QODER && event.data == "[DONE]") throw RetryableStreamError(502)
                usage = usage.merge(usageFrom(event))
                val converted = stream?.consume(event) ?: listOf(event)
                if (converted.isNotEmpty()) return FirstFrames(converted, usage)
            }
        }
        throw IOException("Too many upstream events before first payload")
    }

    private fun streamErrorStatus(frame: SseFrame, channel: Channel?): Int? {
        val error = runCatching { parseObject(frame.data).streamError() }.getOrNull() ?: return null
        val code = error.integer("code")
        if (channel == Channel.QODER && code != null && code in 400..599) return code
        if (code in setOf(403, 429, 503, 529)) return code
        return listOf(error.text("code"), error.text("type")).firstNotNullOfOrNull {
            when (it) {
                "rate_limit_error", "rate_limit_exceeded" -> 429
                "permission_error" -> 403
                "overloaded_error" -> 503
                else -> null
            }
        } ?: 502.takeIf { channel == Channel.QODER }
    }

    private fun usageFrom(frame: SseFrame): Usage =
        runCatching { Usage.from(parseObject(frame.data)) }.getOrDefault(Usage())

    private suspend fun ApplicationCall.errorFrom(response: Response) {
        val body = runInterruptible(Dispatchers.IO) {
            response.body?.source()?.let { source ->
                if (source.request(MAX_ERROR_BYTES + 1)) null else source.readUtf8()
            }
        }
        if (body == null || runCatching { parseObject(body) }.isFailure) {
            problem(response.code, "Upstream rejected the request")
        } else {
            respondText(body, ContentType.Application.Json, HttpStatusCode.fromValue(response.code))
        }
    }

    private suspend fun ApplicationCall.receiveBounded(): String {
        val channel = receiveChannel()
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = channel.readAvailable(buffer)
            if (count == -1) break
            if (output.size() + count > MAX_REQUEST_BYTES) throw PayloadTooLarge()
            output.write(buffer, 0, count)
        }
        return output.toByteArray().decodeToString()
    }

    private suspend fun ApplicationCall.problem(code: Int, message: String) {
        val body = buildJsonObject {
            put("error", buildJsonObject { put("message", message) })
        }
        respondText(body.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(code))
    }

    private fun parseGemini(operation: String?): Pair<String, Boolean> {
        require(operation != null && ':' in operation)
        val model = operation.substringBeforeLast(':')
        require(model.isNotBlank() && '/' !in model)
        val streaming = when (operation.substringAfterLast(':')) {
            "generateContent" -> false
            "streamGenerateContent" -> true
            else -> throw IllegalArgumentException("Unsupported Gemini operation")
        }
        return model to streaming
    }

    private fun shouldCoolDown(account: Account, status: Int): Boolean =
        status in setOf(401, 403, 429, 500, 502, 503, 504, 529) ||
            (status == 400 && account.http400TriggersCooldown)

    private fun cooldown(response: Response): Long {
        val header = response.header("Retry-After")?.trim() ?: return DEFAULT_COOLDOWN_MS
        header.toDoubleOrNull()?.let { seconds ->
            return (seconds * 1000).toLong().coerceIn(1_000L, 3_600_000L)
        }
        val until = runCatching {
            ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        }.getOrNull()
        if (until != null) {
            val delta = Duration.between(java.time.Instant.now(), until).toMillis()
            if (delta > 0L) return delta.coerceIn(1_000L, 3_600_000L)
        }
        return DEFAULT_COOLDOWN_MS
    }

    private data class FirstFrames(val frames: List<SseFrame>, val usage: Usage)
    private data class Failure(
        val code: Int,
        val message: String,
        val retry: Boolean = false,
        val excludeRouteOnly: Boolean = false,
    )
    private data class RelayPayload(
        val body: JsonObject,
        val alias: String,
        val streaming: Boolean,
        val pool: String,
        val affinity: AccountScheduler.Affinity?,
    )
    private class PayloadTooLarge : IllegalArgumentException()
    private class RetryableStreamError(val statusCode: Int) : IOException()

    private companion object {
        const val MAX_REQUEST_BYTES = 4 * 1024 * 1024
        const val MAX_RESPONSE_BYTES = 16L * 1024 * 1024
        const val MAX_ERROR_BYTES = 64L * 1024
        const val MAX_ATTEMPTS = 4
        const val DEFAULT_COOLDOWN_MS = 30_000L
        const val AUTH_COOLDOWN_MS = 300_000L
    }
}
