package com.accounthub.app.domain.estimator

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

data class ModelRate(val currency: String, val inputPerMillion: Double, val outputPerMillion: Double)

object TokenRunwayEstimator {
    fun fromPercent(percent: Int, tokensPerPercent: Double?, multiplier: Double = 1.0): Long? {
        if (tokensPerPercent == null || !tokensPerPercent.isFinite() || tokensPerPercent <= 0) return null
        require(multiplier.isFinite() && multiplier > 0)
        return (percent.coerceIn(0, 100) * tokensPerPercent / multiplier).toLong()
    }

    fun fromBalance(amount: Double, currency: String, rate: ModelRate, outputShare: Double): Long? {
        require(outputShare in 0.0..1.0)
        if (!amount.isFinite() || amount < 0 || !currency.equals(rate.currency, ignoreCase = true)) return null
        if (rate.inputPerMillion < 0 || rate.outputPerMillion < 0) return null
        val cost = rate.inputPerMillion * (1 - outputShare) + rate.outputPerMillion * outputShare
        return cost.takeIf { it.isFinite() && it > 0 }?.let { (amount / it * 1_000_000).toLong() }
    }

    // models.dev quotes prices per million tokens in USD, under provider.models[model].cost.
    fun parseModelsDevRate(catalogJson: String, provider: String, model: String): ModelRate? {
        val root = Json.parseToJsonElement(catalogJson) as? JsonObject ?: return null
        val models = (root[provider] as? JsonObject)?.get("models") as? JsonObject ?: return null
        val cost = (models[model] as? JsonObject)?.get("cost") as? JsonObject ?: return null
        val input = cost["input"]?.jsonPrimitive?.doubleOrNull ?: return null
        val output = cost["output"]?.jsonPrimitive?.doubleOrNull ?: return null
        return ModelRate("USD", input, output)
    }

    fun calibrate(previous: Double?, before: Int, after: Int, recordedTokens: Long): Double? {
        if (before !in 0..100 || after !in 0..100 || before <= after || recordedTokens <= 0) return previous
        val sample = recordedTokens.toDouble() / (before - after)
        return previous?.let { 0.8 * it + 0.2 * sample } ?: sample
    }
}
