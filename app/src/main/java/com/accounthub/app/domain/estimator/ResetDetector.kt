package com.accounthub.app.domain.estimator

import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow

object ResetDetector {
    fun project(window: QuotaWindow, now: Long): QuotaWindow {
        val resetAt = window.resetAtEpochMs ?: return window
        val period = window.periodMs?.takeIf { it > 0 } ?: return window
        if (resetAt < 0 || now < resetAt) return window
        val timeToNext = period - (now - resetAt) % period
        return window.copy(
            percent = 100,
            estimatedTokensRemaining = TokenRunwayEstimator.fromPercent(100, window.tokensPerPercent),
            resetAtEpochMs = now + timeToNext.coerceAtMost(Long.MAX_VALUE - now),
            justReset = true,
            confidenceSource = QuotaSource.ESTIMATED,
        )
    }

    fun observe(previous: QuotaWindow, observed: QuotaWindow, now: Long): QuotaWindow {
        val current = project(previous, now)
        val percent = observed.percent.coerceIn(0, 100)
        val officialReset = observed.resetAtEpochMs?.takeIf { it > 0 }
        val previousPercent = previous.lastObservedPercent ?: previous.percent
        val jumped = percent > previousPercent
        val period = observed.periodMs ?: previous.periodMs
        val passedReset = previous.periodMs == null && previous.resetAtEpochMs != null && previous.resetAtEpochMs in 1..now
        val nextReset = officialReset ?: if (jumped && !current.justReset && period != null && period > 0) {
            now + period.coerceAtMost(Long.MAX_VALUE - now)
        } else if (passedReset) {
            null
        } else {
            current.resetAtEpochMs
        }
        return observed.copy(
            percent = percent,
            resetAtEpochMs = nextReset,
            lastObservedPercent = percent,
            justReset = (current.justReset && current.resetAtEpochMs != previous.resetAtEpochMs) || jumped || passedReset,
            confidenceSource = QuotaSource.LIVE,
            periodMs = period,
            modelId = observed.modelId ?: previous.modelId,
            tokensPerPercent = observed.tokensPerPercent ?: previous.tokensPerPercent,
        )
    }
}
