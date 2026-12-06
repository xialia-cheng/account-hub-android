package com.accounthub.app.gateway

import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import okhttp3.Headers
import java.time.Instant
import kotlin.math.roundToInt

internal object RateLimitHeaders {
    private val part = Regex("(\\d+(?:\\.\\d+)?)(ms|d|h|m|s)")

    fun read(headers: Headers, model: String, now: Long): List<QuotaWindow> =
        listOf("requests" to "API 请求速率", "tokens" to "API Token 速率").mapNotNull { (kind, name) ->
            val cap = headers["x-ratelimit-limit-$kind"]?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val left = headers["x-ratelimit-remaining-$kind"]?.toLongOrNull()?.coerceIn(0, cap) ?: return@mapNotNull null
            val reset = headers["x-ratelimit-reset-$kind"]?.let { resetTime(it, now) }
            QuotaWindow(
                label = name,
                percent = (left.toDouble() / cap * 100).roundToInt(),
                resetAtEpochMs = reset,
                confidenceSource = QuotaSource.LIVE,
                id = "relay:$kind:$model",
                modelId = model,
            )
        }

    private fun resetTime(value: String, now: Long): Long? {
        val input = value.trim()
        input.toLongOrNull()?.takeIf { it > 0 }?.let {
            return when {
                it >= 100_000_000_000L -> it
                it >= 1_000_000_000L -> it * 1000L
                else -> now + it * 1000L
            }
        }
        runCatching { Instant.parse(input).toEpochMilli() }.getOrNull()?.let { return it }
        val matches = part.findAll(input).toList()
        if (matches.isEmpty() || matches.joinToString("") { it.value } != input) return null
        val ms = matches.sumOf {
            val scale = when (it.groupValues[2]) {
                "d" -> 86_400_000
                "h" -> 3_600_000
                "m" -> 60_000
                "s" -> 1000
                else -> 1
            }
            it.groupValues[1].toDouble() * scale
        }
        return ms.takeIf { it.isFinite() && it <= Long.MAX_VALUE - now }?.let { now + it.toLong() }
    }
}
