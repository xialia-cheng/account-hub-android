package com.accounthub.app.domain.channel

import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.util.awaitResponse
import com.accounthub.app.util.isValidHeaderSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 换到的 token 结果。 */
data class ChannelTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtEpochMs: Long?,
)

internal data class QoderIdentity(val uid: String, val name: String, val userType: String)

/** 设备码流程的用户可见信息。 */
data class DeviceCodeChallenge(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
)

/** 通道鉴权失败。所有可展示给用户的失败都走这里，message 直接上界面。 */
class ChannelAuthException(
    message: String,
    val statusCode: Int = 0,
    internal val isTransient: Boolean = false,
) : IOException(message)

/**
 * 各订阅通道的 OAuth 实现。
 *
 * 请求一律按官方客户端的形态发：UA 用通道自己的、表单字段与官方一致、专属头一个不少。
 * 上游就是靠这些判断「请求是不是官方客户端发的」。
 *
 * 阻塞方法由调用方切到 IO 线程；`suspend` 轮询方法内部已切到 `Dispatchers.IO`。
 */
class ChannelAuth(private val http: OkHttpClient) {

    /** 供 [ChannelUpstream] 复用同一个连接池。 */
    internal val client: OkHttpClient get() = http

    // ---------------------------------------------------------------- 授权 URL

    /**
     * 拼 PKCE 授权 URL。
     *
     * 手机上没有 localhost 服务，redirect 仍用官方那个 localhost 端口——浏览器跳过去
     * 会打不开页面，但地址栏里的 `?code=...` 正是要的东西，用户粘回来即可。
     */
    fun authorizationUrl(channel: Channel, state: String, verifier: String, region: String? = null): String {
        // Qoder 这类没有本机回调：授权页只认 nonce / challenge，登录完成后靠轮询取 token。
        (channel.oauth as? OAuthSpec.PkcePoll)?.let { spec ->
            return spec.endpoints(region).deviceLoginUrl.toHttpUrl().newBuilder()
                .addQueryParameter("nonce", state)
                .addQueryParameter("challenge", DeviceIdentity.codeChallenge(verifier))
                .addQueryParameter("challenge_method", "S256")
                .addQueryParameter("client_id", spec.clientId)
                .build()
                .toString()
        }
        val spec = channel.oauth as? OAuthSpec.PkceLoopback
            ?: error("Channel ${channel.displayName} does not use the PKCE flow")
        val url = spec.authorizationEndpoint.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", spec.clientId)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", spec.redirectUri)
            .addQueryParameter("scope", spec.scopes)
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", DeviceIdentity.codeChallenge(verifier))
            .addQueryParameter("code_challenge_method", "S256")
        spec.extraAuthorizeParams.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return url.build().toString()
    }

    fun extractCallbackCode(channel: Channel, raw: String, expectedState: String): String {
        val spec = channel.oauth as? OAuthSpec.PkceLoopback
            ?: throw ChannelAuthException("该通道不支持回调登录")
        val url = runCatching { raw.trim().toHttpUrl() }
            .getOrElse { throw ChannelAuthException("请粘贴完整的回调地址") }
        val callback = url.newBuilder().query(null).fragment(null).build()
        if (callback != spec.redirectUri.toHttpUrl()) {
            throw ChannelAuthException("回调地址与当前授权不匹配，请重新发起登录")
        }
        if (url.queryParameterValues("state").singleOrNull() != expectedState) {
            throw ChannelAuthException("回调 state 缺失或不匹配，请重新发起登录")
        }
        if (url.queryParameter("error") != null) throw ChannelAuthException("授权被拒绝")
        return url.queryParameterValues("code").singleOrNull()?.takeIf { it.isNotBlank() }
            ?: throw ChannelAuthException("回调地址缺少有效的授权码")
    }

    // ------------------------------------------------------------ PKCE 换 token

    suspend fun exchangeCode(channel: Channel, code: String, verifier: String): ChannelTokens {
        val spec = channel.oauth as? OAuthSpec.PkceLoopback
            ?: throw ChannelAuthException("该通道不支持授权码兑换")
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", spec.clientId)
            .add("code", code)
            .add("redirect_uri", spec.redirectUri)
            .add("code_verifier", verifier)
            .build()
        return postForm(channel, spec.tokenEndpoint, form, withIdentity = false)
    }

    // --------------------------------------------------------------- 设备码流程

    /** 发起设备码。用户拿 user_code 去 verification_uri 输入。 */
    suspend fun requestDeviceCode(channel: Channel): DeviceCodeChallenge {
        val spec = channel.oauth as? OAuthSpec.DeviceCode
            ?: throw ChannelAuthException("该通道不支持设备码登录")
        val form = FormBody.Builder().add("client_id", spec.clientId).apply {
            if (spec.scopes.isNotBlank()) add("scope", spec.scopes)
        }.build()
        // Qoder 没有独立的 device_authorization：取码与换 token 是同一个轮询端点。
        val endpoint = if (spec.pollOnly) spec.tokenEndpoint else spec.deviceAuthorizationEndpoint
        val json = postJson(channel, endpoint, form)
        val deviceCode = json.text("device_code")
            ?: json.text("deviceCode")
            ?: json.text("token")
        val userCode = json.text("user_code") ?: json.text("userCode")
        val verifyUri = json.text("verification_uri_complete")
            ?: json.text("verification_uri")
            ?: json.text("verification_url")
        if (deviceCode == null || userCode == null || verifyUri == null) {
            throw ChannelAuthException("设备码响应缺少字段")
        }
        return DeviceCodeChallenge(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUri = verifyUri,
            expiresInSeconds = json.integer("expires_in") ?: 900,
            // 官方常给 5 秒；缺省也用 5 秒，别把上游问急。
            intervalSeconds = (json.integer("interval") ?: 5).coerceIn(1, 30),
        )
    }

    /**
     * 轮询设备码换 token。
     *
     * `authorization_pending` / `slow_down` 属正常态继续轮询；其余错误立即失败，
     * 免得用户在错误提示上白等一整轮超时。
     */
    suspend fun pollDeviceToken(channel: Channel, challenge: DeviceCodeChallenge): ChannelTokens {
        val spec = channel.oauth as? OAuthSpec.DeviceCode
            ?: throw ChannelAuthException("该通道不支持设备码登录")
        var interval = challenge.intervalSeconds
        var transientErrors = 0
        val deadline = System.currentTimeMillis() + challenge.expiresInSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val form = FormBody.Builder()
                .add("client_id", spec.clientId)
                .add("device_code", challenge.deviceCode)
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .build()
            val (status, json) = try {
                withContext(Dispatchers.IO) { formJson(channel, spec.tokenEndpoint, form) }
            } catch (err: ChannelAuthException) {
                if (err.isTransient && ++transientErrors <= 3) continue
                throw err
            }
            transientErrors = 0
            val token = json.text("access_token")
            if (status in 200..299 && token != null) return tokensFrom(json)
            when (json.text("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval = (interval + 5).coerceAtMost(30)
                "expired_token" -> throw ChannelAuthException("设备码已过期，请重新发起")
                "access_denied" -> throw ChannelAuthException("授权被拒绝")
                null -> throw ChannelAuthException("登录失败（HTTP $status）", status)
                else -> throw ChannelAuthException("登录失败：${json.text("error")}（HTTP $status）", status)
            }
        }
        throw ChannelAuthException("设备码登录超时，请重新发起")
    }

    /**
     * 轮询式 PKCE 换 token：用户网页授权后，GET 同一个端点。
     *
     * 未授权时上游返回 404（不是 `authorization_pending`），所以 404 当正常态继续等。
     */
    suspend fun pollPkceToken(
        channel: Channel,
        verifier: String,
        nonce: String,
        timeoutSeconds: Int = 600,
        intervalSeconds: Int = 3,
        region: String? = null,
    ): ChannelTokens {
        val spec = channel.oauth as? OAuthSpec.PkcePoll
            ?: throw ChannelAuthException("该通道不支持轮询登录")
        val url = spec.endpoints(region).pollEndpoint.toHttpUrl().newBuilder()
            .addQueryParameter("nonce", nonce)
            .addQueryParameter("verifier", verifier)
            .addQueryParameter("challenge_method", "S256")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", channel.fingerprint.userAgent)
            .get()
            .build()
        var transientErrors = 0
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(intervalSeconds * 1000L)
            val (status, json) = try {
                withContext(Dispatchers.IO) { execute(request) }
            } catch (err: ChannelAuthException) {
                if (err.statusCode == 404) {
                    transientErrors = 0
                    continue
                }
                if (err.isTransient && ++transientErrors <= 5) continue
                throw err
            }
            transientErrors = 0
            // 404 = 用户还没在网页上完成授权。
            if (status == 404) continue
            val token = json.text("access_token") ?: json.text("token")
            if (status in 200..299 && token != null) return tokensFrom(json, token)
            if (status in 200..299) continue
            throw ChannelAuthException("登录失败（HTTP $status）", status)
        }
        throw ChannelAuthException("登录超时，请重新发起")
    }

    /**
     * Copilot 特例：GitHub token 本身长期有效，但上游只认再用它换出来的短期
     * Copilot 会话 token。
     */
    suspend fun exchangeCopilotSession(githubToken: String): ChannelTokens {
        if (!isValidHeaderSecret(githubToken)) {
            throw ChannelAuthException("GitHub 令牌包含非法字符")
        }
        val request = Request.Builder()
            .url("https://api.github.com/copilot_internal/v2/token")
            .header("Authorization", "token $githubToken")
            .header("Accept", "application/json")
            .header("User-Agent", Channel.COPILOT.fingerprint.userAgent)
            .header("Editor-Version", "vscode/1.104.1")
            .header("Editor-Plugin-Version", "copilot-chat/0.35.0")
            .get()
            .build()
        val (status, json) = execute(request)
        if (status !in 200..299) throw ChannelAuthException("Copilot 会话换取失败（HTTP $status）", status)
        val token = json.text("token")?.takeIf(::isValidHeaderSecret)
            ?: throw ChannelAuthException("Copilot 会话响应缺少有效令牌（HTTP $status）", status)
        val raw = json.long("expires_at")
        val expiresAt = raw?.let { if (it < 10_000_000_000L) it * 1000 else it }
        // refreshToken 存 GitHub token，续期时还要用它再换一次会话 token。
        return ChannelTokens(accessToken = token, refreshToken = githubToken, expiresAtEpochMs = expiresAt)
    }

    private val qoderIdentityHttp = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    internal fun qoderIdentity(token: String, region: String?): QoderIdentity {
        if (!isValidHeaderSecret(token)) throw ChannelAuthException("Qoder 凭证格式无效，请重新授权")
        val oauth = Channel.QODER.oauth as OAuthSpec.PkcePoll
        val url = oauth.endpoints(region).pollEndpoint.toHttpUrl().newBuilder()
            .encodedPath("/api/v1/userinfo")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return qoderIdentityHttp.newCall(request).execute().use { response ->
            val source = response.body?.source()
            val body = if (source != null && !source.request(65_537L)) {
                runCatching { appJson.parseToJsonElement(source.readUtf8()) as? JsonObject }.getOrNull()
            } else {
                null
            }
            val data = body?.get("data") as? JsonObject
            if (response.code == 401 || qoderLoginExpired(body) || qoderLoginExpired(data)) {
                throw ChannelAuthException(QODER_LOGIN_EXPIRED, 401)
            }
            if (!response.isSuccessful) {
                throw ChannelAuthException("无法读取 Qoder 账号身份（HTTP ${response.code}）", response.code)
            }
            val identity = data ?: body
            val uid = sequenceOf("id", "userId", "uid").firstNotNullOfOrNull { identity?.text(it) }
                ?.takeIf(::isValidHeaderSecret)
                ?: throw ChannelAuthException("Qoder 未返回可用的账号身份，请确认所选区域后重新授权")
            QoderIdentity(
                uid = uid,
                name = identity?.text("name").orEmpty(),
                userType = identity?.text("userType") ?: "personal_standard",
            )
        }
    }

    // ------------------------------------------------------------------- 续期

    /** 通道能否自动续期；ManualToken 只能重新粘贴。 */
    fun canRefresh(channel: Channel): Boolean =
        channel.oauth is OAuthSpec.PkceLoopback || channel.oauth is OAuthSpec.DeviceCode

    /** 用 refresh_token 续期。 */
    suspend fun refresh(channel: Channel, credentials: Credentials): ChannelTokens {
        val refreshToken = credentials.channelRefreshToken?.takeIf(String::isNotBlank)
            ?: throw ChannelAuthException("登录已失效，请重新登录")
        if (channel == Channel.COPILOT) return exchangeCopilotSession(refreshToken)
        val (endpoint, clientId, scope) = when (val spec = channel.oauth) {
            is OAuthSpec.PkceLoopback -> Triple(spec.tokenEndpoint, spec.clientId, spec.scopes)
            is OAuthSpec.DeviceCode -> Triple(spec.tokenEndpoint, spec.clientId, spec.scopes)
            // 轮询式通道没有 refresh_token，过期只能重新登录。
            is OAuthSpec.PkcePoll -> throw ChannelAuthException("该通道不支持自动续期，请重新登录")
            is OAuthSpec.ManualToken -> throw ChannelAuthException("该通道不支持自动续期")
        }
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .apply { if (scope.isNotBlank()) add("scope", scope) }
            .build()
        val (status, json) = formJson(channel, endpoint, form)
        if (status !in 200..299 || json.text("access_token") == null) {
            throw ChannelAuthException("登录已失效，请重新登录（HTTP $status）", status)
        }
        return tokensFrom(json).copy(
            // 上游不一定每次重发 refresh_token，沿旧的。
            refreshToken = json.text("refresh_token") ?: refreshToken,
        )
    }

    /** 提前 5 分钟续期，避免正好卡在过期边界上。 */
    fun needsRefresh(credentials: Credentials): Boolean {
        val expiresAt = credentials.channelExpiresAt ?: return false
        return System.currentTimeMillis() >= expiresAt - 5 * 60 * 1000L
    }

    // --------------------------------------------------------------- 身份请求头

    /**
     * 官方客户端身份头。
     *
     * Kimi 的 X-Msh-* 与 TRAE 的 X-Device-Id / X-Machine-Id 都按账号稳定派生：
     * 同一账号永远是同一台「设备」，换账号就换机器，符合官方客户端一机一号的形态。
     */
    fun identityHeaders(channel: Channel, accountId: String, region: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out.putAll(channel.fingerprint.headers)
        if (channel.fingerprint.deviceHeaders) {
            val deviceId = DeviceIdentity.derive(accountId, "${channel.name}-device")
            val machineId = DeviceIdentity.derive(accountId, "${channel.name}-machine")
            when (channel) {
                Channel.KIMI -> {
                    out["X-Msh-Device-Id"] = deviceId
                    out["X-Msh-Device-Name"] = "iPhone"
                    out["X-Msh-Device-Model"] = "iPhone16,2"
                }
                Channel.TRAE -> {
                    out["X-Device-Id"] = deviceId
                    out["X-Machine-Id"] = machineId
                    out["X-Device-Type"] = "mac"
                    out["X-Request-Id"] = "$machineId-${System.currentTimeMillis() % 1_000_000L}"
                }
                else -> {
                    out["X-Device-Id"] = deviceId
                    out["X-Machine-Id"] = machineId
                }
            }
        }
        channel.fingerprint.originRefererFor(region)?.let { origin ->
            out["Origin"] = origin
            out["Referer"] = origin
        }
        return out
    }

    // --------------------------------------------------------------- HTTP 细节

    private fun tokensFrom(json: JsonObject, token: String? = json.text("access_token")): ChannelTokens {
        val accessToken = token?.takeIf(::isValidHeaderSecret)
            ?: throw ChannelAuthException("响应缺少有效的 access token")
        val expiry = json.long("expires_at")?.let { if (it < 10_000_000_000L) it * 1000 else it }
            ?: json.long("expires_in")?.let { System.currentTimeMillis() + it * 1000 }
        return ChannelTokens(accessToken, json.text("refresh_token"), expiry)
    }

    private suspend fun postForm(
        channel: Channel,
        endpoint: String,
        form: FormBody,
        withIdentity: Boolean,
    ): ChannelTokens {
        val (status, json) = formJson(channel, endpoint, form, withIdentity)
        if (status !in 200..299) throw ChannelAuthException("换取令牌失败（HTTP $status）", status)
        return tokensFrom(json)
    }

    private suspend fun postJson(channel: Channel, endpoint: String, form: FormBody): JsonObject =
        formJson(channel, endpoint, form).second

    private suspend fun formJson(
        channel: Channel,
        endpoint: String,
        form: FormBody,
        withIdentity: Boolean = true,
    ): Pair<Int, JsonObject> {
        val builder = Request.Builder()
            .url(endpoint)
            .post(form)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json")
            .header("User-Agent", channel.fingerprint.userAgent)
        if (withIdentity) {
            // 设备指纹按通道固定 salt 派生；登录阶段还没有账号 id，用通道名占位，
            // 与后续请求不同属正常——上游只看同一个账号内是否稳定。
            identityHeaders(channel, "login", region = null)
                .forEach { (name, value) -> builder.header(name, value) }
        }
        return execute(builder.build())
    }

    private suspend fun execute(request: Request): Pair<Int, JsonObject> = withContext(Dispatchers.IO) {
        val response = try {
            http.newCall(request).awaitResponse()
        } catch (error: ChannelAuthException) {
            throw error
        } catch (error: IOException) {
            throw ChannelAuthException(
                message = "请求失败，请检查网络：${error.message ?: "未知错误"}",
                isTransient = true,
            )
        } catch (error: IllegalArgumentException) {
            throw ChannelAuthException(error.message ?: "请求参数不合法")
        }
        response.use { resolved ->
            val body = resolved.body?.string().orEmpty()
            val json = runCatching { appJson.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: throw ChannelAuthException("响应格式不正确（HTTP ${resolved.code}）", resolved.code)
            resolved.code to json
        }
    }
}

internal fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

internal fun JsonObject.integer(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

internal fun JsonObject.array(key: String): List<JsonElement> =
    (this[key] as? JsonArray)?.toList() ?: emptyList()
