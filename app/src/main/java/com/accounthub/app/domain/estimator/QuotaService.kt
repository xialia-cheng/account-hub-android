package com.accounthub.app.domain.estimator

import com.accounthub.app.data.preset.QuotaBenchmark
import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.domain.adapter.QuotaProbeAdapter
import com.accounthub.app.domain.adapter.QuotaProbeResult
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow

class QuotaService(
    private val repository: AccountRepository,
    private val adapter: QuotaProbeAdapter,
    private val benchmarks: List<QuotaBenchmark>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun recordManual(id: String, observation: QuotaWindow) {
        require(observation.id.isNotBlank() && observation.label.isNotBlank() && observation.percent in 0..100)
        val now = clock()
        repository.updateQuotas(id, now) { current ->
            val previous = current.quotas.firstOrNull { it.id == observation.id }
            val updated = if (previous == null) {
                observation.copy(lastObservedPercent = observation.percent)
            } else {
                ResetDetector.observe(previous, observation, now)
            }
            current.quotas.filterNot { it.id == updated.id } +
                updated.copy(confidenceSource = QuotaSource.ESTIMATED)
        }
    }

    suspend fun probe(id: String, discoverModels: Boolean = false): QuotaProbeResult {
        val (account, credentials) = repository.findWithCredentials(id) ?: error("Account missing")
        val key = credentials.apiKey
        val startedAt = clock()
        val outcome = if (account.billingProbeType == BillingProbe.LOCAL && !discoverModels) {
            QuotaProbeResult(BillingProbe.LOCAL)
        } else if (!key.isNullOrBlank() && account.baseUrl.isNotBlank()) {
            adapter.probe(account, key, discoverModels)
        } else {
            error("Configure the account API URL and key first")
        }
        repository.updateQuotas(id, startedAt) { current ->
            if (current.baseUrl != account.baseUrl || current.billingProbeType != account.billingProbeType ||
                repository.credentials(id)?.apiKey != key
            ) {
                return@updateQuotas null
            }
            val observedById = outcome.windows.associateBy(QuotaWindow::id)
            val knownIds = current.quotas.map(QuotaWindow::id).toSet()
            val updated = current.quotas.map { previous ->
                val observed = observedById[previous.id] ?: return@map ResetDetector.project(previous, startedAt)
                val merged = ResetDetector.observe(previous, observed, startedAt)
                val benchmark = benchmarks.firstOrNull { it.presetId == current.presetId && it.quotaId == previous.id }
                val multiplier = merged.modelId?.let { benchmark?.modelMultipliers?.get(it) } ?: 1.0
                val baseline = previous.tokensPerPercent ?: benchmark?.tokensPerPercent?.div(multiplier)
                val tokens = if (merged.justReset || current.lastCheckedAt <= 0) {
                    0L
                } else {
                    repository.tokensUsed(id, current.lastCheckedAt, startedAt, merged.modelId)
                }
                val calibrated = TokenRunwayEstimator.calibrate(
                    baseline,
                    previous.lastObservedPercent ?: previous.percent,
                    merged.percent,
                    tokens,
                )
                merged.copy(
                    tokensPerPercent = calibrated,
                    estimatedTokensRemaining = merged.estimatedTokensRemaining
                        ?: TokenRunwayEstimator.fromPercent(merged.percent, calibrated),
                )
            }
            updated + outcome.windows.filterNot { it.id in knownIds }.map { it.copy(lastObservedPercent = it.percent) }
        }
        return outcome
    }
}
