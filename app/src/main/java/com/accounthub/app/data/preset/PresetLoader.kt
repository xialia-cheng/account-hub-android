package com.accounthub.app.data.preset

import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.RelayRoute
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val appJson = Json { ignoreUnknownKeys = true }

@Serializable
data class MailPreset(
    val imapHost: String,
    val smtpHost: String,
    val imapPort: Int = 993,
    val smtpPort: Int = 465,
    val imapId: Boolean = false,
    val smtpStartTls: Boolean = false,
)

@Serializable
data class PresetQuota(
    val id: String,
    val label: String,
    val periodMs: Long? = null,
    val tone: String = "primary",
)

@Serializable
data class ProviderPreset(
    val id: String,
    val name: String,
    val category: Category,
    val authType: AuthType,
    val popularityRank: Int,
    val baseUrl: String = "",
    val consoleUrl: String = "",
    val mail: MailPreset? = null,
    val routes: Set<RelayRoute> = emptySet(),
    val probe: BillingProbe = BillingProbe.LOCAL,
    val tiers: List<String> = emptyList(),
    val quotas: List<PresetQuota> = emptyList(),
)

@Serializable
data class QuotaBenchmark(
    val presetId: String,
    val quotaId: String,
    val tokensPerPercent: Double,
    val sourceUrl: String,
    val modelMultipliers: Map<String, Double> = emptyMap(),
)

@Serializable
internal data class BenchmarkCatalog(val records: List<QuotaBenchmark>)

object ProviderPresetLoader {
    fun parse(source: String): List<ProviderPreset> =
        appJson.decodeFromString<List<ProviderPreset>>(source).also { presets ->
            require(presets.map { it.id }.distinct().size == presets.size) { "Duplicate provider ID" }
            require(presets.map { it.popularityRank }.zipWithNext().all { (a, b) -> a < b }) {
                "Provider ranks must be strictly increasing"
            }
        }
}

object BenchmarkLoader {
    fun parse(source: String): List<QuotaBenchmark> =
        appJson.decodeFromString<BenchmarkCatalog>(source).records.also { records ->
            require(records.distinctBy { it.presetId to it.quotaId }.size == records.size)
            require(
                records.all { benchmark ->
                    benchmark.tokensPerPercent.isFinite() && benchmark.tokensPerPercent > 0 &&
                        benchmark.sourceUrl.startsWith("https://") &&
                        benchmark.modelMultipliers.values.all { it.isFinite() && it > 0 }
                },
            )
        }
}
