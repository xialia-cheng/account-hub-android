package com.accounthub.app.domain.estimator

import com.accounthub.app.data.preset.QuotaBenchmark
import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.domain.adapter.QuotaProbeAdapter
import com.accounthub.app.domain.adapter.QuotaProbeResult
import com.accounthub.app.domain.adapter.providerBase
import com.accounthub.app.domain.model.Account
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
        repository.updateQuotas(id, now) { account ->
            mergeWindows(account, listOf(observation.copy(confidenceSource = QuotaSource.ESTIMATED)), now)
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
        val completedAt = maxOf(startedAt, clock())
        repository.updateQuotas(id, completedAt) { current ->
            if (!sameProbeSettings(account, current) || repository.credentials(id)?.apiKey != key) {
                return@updateQuotas null
            }
            mergeWindows(current, outcome.windows, completedAt)
        }
        val after = repository.findWithCredentials(id)
        check(after != null && sameProbeSettings(account, after.first) && after.second.apiKey == key) {
            "Account settings changed during the probe"
        }
        return outcome
    }

    suspend fun discoverModels(account: Account, enteredKey: String?): QuotaProbeResult {
        val key = enteredKey ?: repository.findWithCredentials(account.id)?.let { (saved, credentials) ->
            if (saved.presetId == account.presetId && saved.baseUrl.isNotBlank() &&
                providerBase(saved.baseUrl) == providerBase(account.baseUrl)
            ) {
                credentials.apiKey
            } else {
                null
            }
        }
        check(!key.isNullOrBlank()) { "请填写 API Key。更改上游地址后需要重新填写" }
        return adapter.discoverModels(account, key)
    }

    private suspend fun mergeWindows(account: Account, observations: List<QuotaWindow>, now: Long): List<QuotaWindow> {
        val previousById = account.quotas.associateBy(QuotaWindow::id)
        val merged = account.quotas.associateByTo(linkedMapOf(), QuotaWindow::id)
        for (observed in observations) {
            val previous = previousById[observed.id]
            val window = previous?.let { ResetDetector.observe(it, observed, now) } ?: observed
            val benchmark = benchmarks.firstOrNull { it.presetId == account.presetId && it.quotaId == window.id }
            val multiplier = window.modelId?.let { benchmark?.modelMultipliers?.get(it) } ?: 1.0
            val sameModel = previous?.modelId == window.modelId
            val baseline = observed.tokensPerPercent ?: previous?.tokensPerPercent?.takeIf { sameModel }
                ?: benchmark?.tokensPerPercent?.div(multiplier)
            val lastObservation = previous?.lastObservedAtEpochMs
            val before = previous?.lastObservedPercent ?: previous?.percent
            val calibrated = when {
                !window.tokenEstimateEnabled -> null
                sameModel && !window.justReset && before != null && before > window.percent && lastObservation != null && lastObservation < now -> {
                    val tokens = repository.tokensUsed(account.id, lastObservation, now, window.modelId)
                    TokenRunwayEstimator.calibrate(baseline, before, window.percent, tokens)
                }
                else -> baseline
            }
            merged[window.id] = window.copy(
                lastObservedPercent = window.percent,
                lastObservedAtEpochMs = now,
                confidenceSource = observed.confidenceSource,
                tokensPerPercent = calibrated,
                estimatedTokensRemaining = window.estimatedTokensRemaining
                    ?: TokenRunwayEstimator.fromPercent(window.percent, calibrated),
            )
        }
        return merged.values.toList()
    }

    private fun sameProbeSettings(original: Account, current: Account): Boolean =
        current.baseUrl == original.baseUrl && current.presetId == original.presetId &&
            current.billingProbeType == original.billingProbeType &&
            current.customBillingProbe == original.customBillingProbe &&
            current.enabledRoutes == original.enabledRoutes && current.upstreamRoutes == original.upstreamRoutes
}
