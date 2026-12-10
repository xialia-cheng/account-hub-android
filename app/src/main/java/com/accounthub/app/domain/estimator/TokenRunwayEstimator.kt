package com.accounthub.app.domain.estimator

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

data class ModelRate(val currency: String, val inputPerMillion: Double, val outputPerMillion: Double)

object TokenRunwayEstimator {
    fun fromPercent(percent: Int, tokensPerPercent: Double?, multiplier: Double = 1.0): Long? {
        if (tokensPerPercent == null || !tokensPerPercent.isFinite() || tokensPerPercent <= 0) return null
        require(multiplier.isFinite() && multiplier > 0)
        val estimated = percent.coerceIn(0, 100) * tokensPerPercent / multiplier
        if (!estimated.isFinite() || estimated < 0 || estimated > Long.MAX_VALUE.toDouble()) return null
        return estimated.toLong()
    }

    fun fromBalance(amount: Double, currency: String, rate: ModelRate, outputShare: Double): Long? {
        require(outputShare in 0.0..1.0)
        if (!amount.isFinite() || amount < 0 || !currency.equals(rate.currency, ignoreCase = true)) return null
        if (rate.inputPerMillion < 0 || rate.outputPerMillion < 0) return null
        val cost = rate.inputPerMillion * (1 - outputShare) + rate.outputPerMillion * outputShare
        if (!cost.isFinite() || cost <= 0) return null
        val estimated = amount / cost * 1_000_000.0
        if (!estimated.isFinite() || estimated < 0 || estimated > Long.MAX_VALUE.toDouble()) return null
        return estimated.toLong()
    }

    // models.dev quotes prices per million tokens in USD, under provider.models[model].cost.
    fun parseModelsDevRate(catalogJson: String, provider: String, model: String): ModelRate? {
        val root = runCatching { Json.parseToJsonElement(catalogJson) as? JsonObject }.getOrNull() ?: return null
        return modelsDevRate(root, provider, model)
    }

    internal fun modelsDevRate(root: JsonObject, provider: String, model: String): ModelRate? {
        val models = (root[provider] as? JsonObject)?.get("models") as? JsonObject ?: return null
        val cost = (models[model] as? JsonObject)?.get("cost") as? JsonObject ?: return null
        val input = (cost["input"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val output = (cost["output"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 } ?: return null
        return ModelRate("USD", input, output)
    }

    fun calibrate(previous: Double?, before: Int, after: Int, recordedTokens: Long): Double? {
        val cleanPrev = previous?.takeIf { it.isFinite() && it > 0.0 }
        if (before !in 0..100 || after !in 0..100 || before <= after || recordedTokens <= 0) return cleanPrev
        val sample = recordedTokens.toDouble() / (before - after)
        return cleanPrev?.let { 0.8 * it + 0.2 * sample } ?: sample
    }
}
