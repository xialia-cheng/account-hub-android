package com.accounthub.app.domain

import com.accounthub.app.data.preset.BenchmarkLoader
import com.accounthub.app.data.preset.ProviderPresetLoader
import com.accounthub.app.data.repository.normalizeBaseUrl
import com.accounthub.app.domain.adapter.TotpGenerator
import com.accounthub.app.domain.estimator.ModelRate
import com.accounthub.app.domain.estimator.ResetDetector
import com.accounthub.app.domain.estimator.TokenRunwayEstimator
import com.accounthub.app.domain.export.ConfigExporter
import com.accounthub.app.domain.export.ExportTarget
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class QuotaAndAuthTest {
    @Test
    fun resetUsesCalendarAnchorWithoutIteratingMissedWindows() {
        val observed = QuotaWindow("5小时额度", 20, resetAtEpochMs = 1000, periodMs = 100, tokensPerPercent = 50.0)
        val advanced = ResetDetector.project(observed, 5500)
        assertEquals(100, advanced.percent)
        assertEquals(5600L, advanced.resetAtEpochMs)
        assertEquals(5000L, advanced.estimatedTokensRemaining)
        assertEquals(QuotaSource.ESTIMATED, advanced.confidenceSource)
    }

    @Test
    fun percentageJumpAndOfficialTimeTakePrecedence() {
        val old = QuotaWindow("周额度", 20, resetAtEpochMs = 5000, lastObservedPercent = 20, periodMs = 100)
        val lower = ResetDetector.observe(old, old.copy(percent = 10, resetAtEpochMs = null), 1000)
        assertFalse(lower.justReset)
        val jumped = ResetDetector.observe(old, QuotaWindow("周额度", 75), 1000)
        assertTrue(jumped.justReset)
        assertEquals(1100L, jumped.resetAtEpochMs)
        val live = ResetDetector.observe(old, QuotaWindow("周额度", 72, resetAtEpochMs = 3000), 1000)
        assertEquals(3000L, live.resetAtEpochMs)
        assertEquals(QuotaSource.LIVE, live.confidenceSource)
    }

    @Test
    fun currencyAndTokenCalibrationUseActualMeasuredUnits() {
        assertEquals(2_000_000L, TokenRunwayEstimator.fromBalance(6.0, "USD", ModelRate("USD", 2.0, 6.0), 0.25))
        assertNull(TokenRunwayEstimator.fromBalance(6.0, "CNY", ModelRate("USD", 2.0, 6.0), 0.25))
        assertEquals(1200.0, TokenRunwayEstimator.calibrate(1000.0, 60, 50, 20_000))
        assertNull(TokenRunwayEstimator.calibrate(null, 30, 80, 20_000))
        assertEquals(40_000L, TokenRunwayEstimator.fromPercent(80, 1000.0, 2.0))
    }

    @Test
    fun totpUsesRfc6238VectorsIncludingPost2038Time() {
        val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        assertEquals("94287082", TotpGenerator.generate(rfcSecret, 59, digits = 8))
        assertEquals("07081804", TotpGenerator.generate(rfcSecret, 1_111_111_109, digits = 8))
        assertEquals("65353130", TotpGenerator.generate(rfcSecret, 20_000_000_000, digits = 8))
        assertThrows(IllegalArgumentException::class.java) { TotpGenerator.generate("not a secret!", 59) }
    }

    @Test
    fun assetsHaveUniqueIdsAndNetworkDefaults() {
        val assets = File("src/main/assets")
        val presets = ProviderPresetLoader.parse(assets.resolve("providers.json").readText())
        assertEquals(75, presets.size)
        assertEquals("imap.gmail.com", presets.first().mail?.imapHost)
        assertTrue(presets.single { it.id == "netease-163" }.mail!!.imapId)
        BenchmarkLoader.parse(assets.resolve("quota_benchmarks.json").readText()).forEach { record ->
            assertTrue(presets.any { it.id == record.presetId })
        }
        assertEquals("https://example.test/v1", normalizeBaseUrl("  https://example.test/v1///  "))
        assertThrows(IllegalArgumentException::class.java) { normalizeBaseUrl("https://user:secret@example.test") }
    }

    @Test
    fun exportsHaveExpectedShapesAndReferenceLocalToken() {
        val models = mapOf("fast" to "快速")
        assertTrue(Json.parseToJsonElement(ConfigExporter.export(ExportTarget.WORKBUDDY, 18765, models).text) is JsonArray)
        assertTrue(Json.parseToJsonElement(ConfigExporter.export(ExportTarget.CODEBUDDY, 18765, models).text) is JsonObject)
        assertTrue(ConfigExporter.export(ExportTarget.OPENCODE, 18765, models).text.contains("{env:POCKET_RELAY_TOKEN}"))
        assertTrue(ConfigExporter.export(ExportTarget.CLAUDE_CODE, 18765, models).text.contains("ANTHROPIC_BASE_URL='http://127.0.0.1:18765'"))
    }
}
