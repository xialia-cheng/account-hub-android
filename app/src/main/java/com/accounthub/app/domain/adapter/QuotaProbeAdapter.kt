package com.accounthub.app.domain.adapter

import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.util.awaitResponse
import com.accounthub.app.util.isValidHeaderSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.roundToInt

data class MonetaryBalance(val amount: Double, val currency: String)

enum class RouteEvidence { OPTIONS_ALLOW, GEMINI_MODEL_CAPABILITIES }

data class QuotaProbeResult(
    val source: BillingProbe,
    val windows: List<QuotaWindow> = emptyList(),
    val balances: List<MonetaryBalance> = emptyList(),
    val modelIds: List<String> = emptyList(),
    val isModelListAvailable: Boolean = false,
    val routeEvidence: Map<RelayRoute, RouteEvidence> = emptyMap(),
)

class QuotaProbeAdapter(httpClient: OkHttpClient) {
    private val http = httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun probe(account: Account, apiKey: String, discoverModels: Boolean = false): QuotaProbeResult = coroutineScope {
        if (account.billingProbeType == BillingProbe.LOCAL && !discoverModels) return@coroutineScope QuotaProbeResult(BillingProbe.LOCAL)
        require(apiKey.isNotBlank())
        require(isValidHeaderSecret(apiKey)) { "API Key 包含非法字符或换行，请在编辑账号中重新粘贴" }
        val baseUrl = providerBase(account.baseUrl)
        val discovery = if (discoverModels || account.billingProbeType == BillingProbe.AUTO) {
            async { discover(account, baseUrl, apiKey) }
        } else {
            null
        }

        val url = baseUrl.toString().trimEnd('/')
        val base = url.removeSuffix("/v1")
        val candidates = if (account.billingProbeType == BillingProbe.AUTO) {
            listOf(BillingProbe.ONEAPI, BillingProbe.LITELLM, BillingProbe.DEEPSEEK, BillingProbe.NANOGPT, BillingProbe.SILICONFLOW)
        } else {
            listOf(account.billingProbeType)
        }
        val result = candidates.firstNotNullOfOrNull { candidate ->
            when (candidate) {
                BillingProbe.ONEAPI -> oneApi("$base/v1", apiKey)
                BillingProbe.LITELLM -> liteLlm(base, apiKey)
                BillingProbe.DEEPSEEK -> deepSeek(base, apiKey)
                BillingProbe.NANOGPT -> nanoGpt(url.removeSuffix("/api/v1"), apiKey)
                BillingProbe.SILICONFLOW -> siliconFlow("$base/v1", apiKey)
                BillingProbe.CUSTOM -> custom(account, baseUrl, apiKey)
                else -> null
            }
        } ?: QuotaProbeResult(BillingProbe.LOCAL)
        val discovered = discovery?.await()
        result.copy(
            modelIds = discovered?.modelIds.orEmpty(),
            isModelListAvailable = discovered?.isModelListAvailable == true,
            routeEvidence = discovered?.routeEvidence.orEmpty(),
        )
    }

    suspend fun discoverModels(account: Account, apiKey: String): QuotaProbeResult {
        require(isValidHeaderSecret(apiKey)) { "请填写有效的 API Key" }
        return discover(account, providerBase(account.baseUrl), apiKey)
    }

    private suspend fun discover(account: Account, base: HttpUrl, key: String): QuotaProbeResult = coroutineScope {
        val initialFamily = if (account.presetId == "anthropic" ||
            account.upstreamRoutes.ifEmpty { account.enabledRoutes } == setOf(RelayRoute.MESSAGES)
        ) {
            RelayRoute.MESSAGES
        } else {
            RelayRoute.CHAT
        }
        val generic = async { modelList(base, initialFamily, key, "data") }
        val gemini = async { modelList(base, RelayRoute.GEMINI, key, "models") }
        val candidates = listOf(
            RelayRoute.CHAT to "chat/completions",
            RelayRoute.RESPONSES to "responses",
            RelayRoute.MESSAGES to "messages",
        ).map { (route, path) ->
            async {
                val url = providerApiRoot(base, route).addPathSegments(path).build()
                val request = Request.Builder().url(url).method("OPTIONS", null).providerKey(route, key).build()
                val advertised = execute(request) { response ->
                    (response.isSuccessful || response.code == 405) &&
                        response.headers.values("Allow").flatMap { it.split(',') }.any { it.trim() == "POST" }
                }
                route.takeIf { advertised == true }
            }
        }
        val evidence = candidates.mapNotNull { it.await() }.associateWith { RouteEvidence.OPTIONS_ALLOW }.toMutableMap()
        val models = generic.await() ?: if (initialFamily == RelayRoute.CHAT && RelayRoute.MESSAGES in evidence) {
            modelList(base, RelayRoute.MESSAGES, key, "data")
        } else {
            null
        }
        val native = gemini.await()
        val geminiIds = native.orEmpty().mapNotNull { model ->
            val supportsGeneration = model.array("supportedGenerationMethods").orEmpty().any {
                (it as? JsonPrimitive)?.content in setOf("generateContent", "streamGenerateContent")
            }
            if (!supportsGeneration) return@mapNotNull null
            model.string("name")?.takeIf { it.startsWith("models/") }?.removePrefix("models/")
                ?.takeIf { it.isNotBlank() && '/' !in it }
        }
        if (geminiIds.isNotEmpty()) evidence[RelayRoute.GEMINI] = RouteEvidence.GEMINI_MODEL_CAPABILITIES
        QuotaProbeResult(
            source = BillingProbe.LOCAL,
            modelIds = (models.orEmpty().mapNotNull { it.string("id")?.takeIf(String::isNotBlank) } + geminiIds).distinct(),
            isModelListAvailable = models != null || native != null,
            routeEvidence = evidence,
        )
    }

    private suspend fun modelList(base: HttpUrl, family: RelayRoute, key: String, field: String): List<JsonObject>? {
        val url = providerApiRoot(base, family).addPathSegment("models").build()
        val request = Request.Builder().url(url).providerKey(family, key).build()
        return json(request)?.array(field)?.mapNotNull { it as? JsonObject }
    }

    private suspend fun custom(account: Account, base: HttpUrl, key: String): QuotaProbeResult? {
        val config = requireNotNull(account.customBillingProbe)
        config.validate()
        val request = Request.Builder().url(base.newBuilder().encodedPath(config.path).build()).header("Authorization", "Bearer $key").build()
        val body = json(request) ?: return null
        val remaining = body.atPointer(config.remainingPointer).finiteNumber() ?: return null
        val limit = config.limitPointer?.let { body.atPointer(it).finiteNumber() }
        val reset = config.resetAtPointer?.let { body.atPointer(it).epochMilliseconds() }
        val windows = limit?.let { listOfNotNull(window("自定义额度", it, remaining, reset)) }.orEmpty()
        val balances = config.currency?.let { listOf(MonetaryBalance(remaining, it)) }.orEmpty()
        if (windows.isEmpty() && balances.isEmpty()) return null
        return QuotaProbeResult(BillingProbe.CUSTOM, windows = windows, balances = balances)
    }

    private suspend fun oneApi(root: String, key: String): QuotaProbeResult? {
        val limit = get("$root/dashboard/billing/subscription", key)?.number("hard_limit_usd") ?: return null
        val usage = get("$root/dashboard/billing/usage", key)?.number("total_usage") ?: return null
        val window = window("账户额度", limit, limit - usage / 100.0) ?: return null
        return QuotaProbeResult(BillingProbe.ONEAPI, windows = listOf(window))
    }

    private suspend fun liteLlm(root: String, key: String): QuotaProbeResult? {
        val info = get("$root/key/info", key)?.obj("info") ?: return null
        val cap = info.number("max_budget") ?: return null
        val spend = info.number("spend") ?: return null
        val window = window("Key 预算", cap, cap - spend, info.resetAt("budget_reset_at")) ?: return null
        return QuotaProbeResult(BillingProbe.LITELLM, windows = listOf(window), balances = listOf(MonetaryBalance((cap - spend).coerceAtLeast(0.0), "USD")))
    }

    private suspend fun deepSeek(root: String, key: String): QuotaProbeResult? {
        val accounts = get("$root/user/balance", key)?.array("balance_infos") ?: return null
        val balances = accounts.mapNotNull {
            val balance = it as? JsonObject ?: return@mapNotNull null
            val currency = balance.string("currency") ?: return@mapNotNull null
            val amount = balance.number("total_balance") ?: return@mapNotNull null
            MonetaryBalance(amount, currency)
        }
        return balances.takeIf { it.isNotEmpty() }?.let { QuotaProbeResult(BillingProbe.DEEPSEEK, balances = it) }
    }

    private suspend fun nanoGpt(root: String, key: String): QuotaProbeResult? {
        val data = get("$root/api/subscription/v1/usage", key) ?: return null
        val limits = data.obj("limits")
        val windows = listOf(
            "weeklyInputTokens" to "周额度",
            "dailyInputTokens" to "日额度",
            "dailyImages" to "每日图像额度",
        ).mapNotNull { (key, label) ->
            val entry = data.obj(key) ?: limits?.obj(key) ?: return@mapNotNull null
            val limit = entry.number("limit") ?: limits?.number(key) ?: return@mapNotNull null
            val remaining = entry.number("remaining") ?: return@mapNotNull null
            val window = window(label, limit, remaining, entry.resetAt("resetAt")) ?: return@mapNotNull null
            val isTokenWindow = key != "dailyImages"
            window.copy(
                id = key,
                estimatedTokensRemaining = remaining.coerceAtLeast(0.0).toLong().takeIf { isTokenWindow },
                tokenEstimateEnabled = isTokenWindow,
            )
        }
        return windows.takeIf { it.isNotEmpty() }?.let { QuotaProbeResult(BillingProbe.NANOGPT, windows = it) }
    }

    private suspend fun siliconFlow(root: String, key: String): QuotaProbeResult? {
        val currency = when {
            root.startsWith("https://api.siliconflow.cn/", ignoreCase = true) -> "CNY"
            root.startsWith("https://api.siliconflow.com/", ignoreCase = true) ||
                root.startsWith("https://api.ap.siliconflow.com/", ignoreCase = true) -> "USD"
            else -> return null
        }
        val total = get("$root/user/info", key)?.obj("data")?.number("totalBalance") ?: return null
        return QuotaProbeResult(BillingProbe.SILICONFLOW, balances = listOf(MonetaryBalance(total, currency)))
    }

    private suspend fun get(url: String, key: String): JsonObject? =
        json(Request.Builder().url(url).header("Authorization", "Bearer $key").build())

    private suspend fun json(request: Request): JsonObject? = execute(request) { response ->
        if (!response.isSuccessful) return@execute null
        val source = response.body?.source() ?: return@execute null
        if (source.request(MAX_PROBE_BYTES + 1L)) return@execute null
        runCatching { appJson.parseToJsonElement(source.readUtf8()) as? JsonObject }.getOrNull()
    }

    private suspend fun <T> execute(request: Request, handle: (Response) -> T?): T? = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).awaitResponse().use(handle)
        } catch (_: IOException) {
            null
        }
    }

    private fun window(label: String, limit: Double, remaining: Double, resetAt: Long? = null): QuotaWindow? {
        if (limit <= 0) return null
        val percent = (remaining / limit * 100).coerceIn(0.0, 100.0).roundToInt()
        return QuotaWindow(label, percent, resetAtEpochMs = resetAt, confidenceSource = QuotaSource.LIVE)
    }

    private companion object {
        const val MAX_PROBE_BYTES = 1024 * 1024
    }
}

private fun JsonObject.obj(key: String) = get(key) as? JsonObject
private fun JsonObject.array(key: String) = get(key) as? JsonArray
private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.number(key: String) = get(key).finiteNumber()

private fun JsonElement?.finiteNumber() = (this as? JsonPrimitive)?.doubleOrNull?.takeIf(Double::isFinite)

private fun JsonObject.resetAt(key: String): Long? = get(key).epochMilliseconds()

private fun JsonElement?.epochMilliseconds(): Long? {
    val primitive = this as? JsonPrimitive ?: return null
    val number = primitive.finiteNumber()
    if (number != null && number > 0) {
        return if (number < 100_000_000_000) (number * 1000).toLong() else number.toLong()
    }
    return primitive.takeIf { it.isString }?.content?.let { raw ->
        runCatching { Instant.parse(raw).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .getOrNull()
    }
}

private fun JsonElement.atPointer(path: String): JsonElement? {
    var value: JsonElement = this
    for (component in path.drop(1).split('/')) {
        val key = component.replace("~1", "/").replace("~0", "~")
        value = when (value) {
            is JsonObject -> value[key]
            is JsonArray -> key.toIntOrNull()?.takeIf { it.toString() == key }?.let(value::getOrNull)
            else -> null
        } ?: return null
    }
    return value
}
