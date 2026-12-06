package com.accounthub.app.domain.adapter

import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import kotlin.math.roundToInt

data class MonetaryBalance(val amount: Double, val currency: String)

data class QuotaProbeResult(
    val source: BillingProbe,
    val windows: List<QuotaWindow> = emptyList(),
    val balances: List<MonetaryBalance> = emptyList(),
    val modelIds: List<String> = emptyList(),
    val isModelListAvailable: Boolean = false,
)

class QuotaProbeAdapter(httpClient: OkHttpClient) {
    private val http = httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun probe(account: Account, apiKey: String, discoverModels: Boolean = false): QuotaProbeResult {
        if (account.billingProbeType == BillingProbe.LOCAL && !discoverModels) {
            return QuotaProbeResult(BillingProbe.LOCAL)
        }
        require(account.baseUrl.startsWith("https://") && apiKey.isNotBlank())
        val url = account.baseUrl.trimEnd('/')
        val base = url.removeSuffix("/v1")
        val apiUrl = url.toHttpUrl()
        val v1 = if (apiUrl.pathSegments.lastOrNull()?.matches(Regex("v[0-9]+[a-z0-9]*")) == true) url else "$url/v1"
        val tryModels = discoverModels || account.billingProbeType == BillingProbe.AUTO
        val models = if (tryModels) get("$v1/models", apiKey)?.array("data") else null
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
                else -> null
            }
        } ?: QuotaProbeResult(BillingProbe.LOCAL)
        return result.copy(
            modelIds = models?.mapNotNull { (it as? JsonObject)?.string("id") }?.distinct().orEmpty(),
            isModelListAvailable = models != null,
        )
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
            window.copy(id = key, estimatedTokensRemaining = remaining.coerceAtLeast(0.0).toLong().takeUnless { key == "dailyImages" })
        }
        return windows.takeIf { it.isNotEmpty() }?.let { QuotaProbeResult(BillingProbe.NANOGPT, windows = it) }
    }

    private suspend fun siliconFlow(root: String, key: String): QuotaProbeResult? {
        val total = get("$root/user/info", key)?.obj("data")?.number("totalBalance") ?: return null
        val currency = when {
            root.startsWith("https://api.siliconflow.cn/") -> "CNY"
            root.startsWith("https://api.siliconflow.com/") || root.startsWith("https://api.ap.siliconflow.com/") -> "USD"
            else -> return null
        }
        return QuotaProbeResult(BillingProbe.SILICONFLOW, balances = listOf(MonetaryBalance(total, currency)))
    }

    private suspend fun get(url: String, key: String): JsonObject? = runInterruptible(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).header("Authorization", "Bearer $key").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val source = response.body?.source() ?: return@use null
                if (source.request(MAX_PROBE_BYTES + 1L)) return@use null
                runCatching { appJson.parseToJsonElement(source.readUtf8()) as? JsonObject }.getOrNull()
            }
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
private fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.doubleOrNull?.takeIf(Double::isFinite)

private fun JsonObject.resetAt(key: String): Long? {
    val number = number(key)
    if (number != null && number > 0) {
        return if (number < 100_000_000_000) (number * 1000).toLong() else number.toLong()
    }
    return string(key)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
}
