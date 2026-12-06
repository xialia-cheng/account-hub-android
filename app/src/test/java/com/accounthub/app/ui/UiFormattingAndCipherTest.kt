package com.accounthub.app.ui

import com.accounthub.app.data.local.NoOpCredentialCipher
import com.accounthub.app.data.local.hasAnySecret
import com.accounthub.app.data.local.mergeCredentials
import com.accounthub.app.domain.adapter.MonetaryBalance
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.ui.components.formatBalance
import com.accounthub.app.ui.components.formatKiB
import com.accounthub.app.ui.components.formatQuotaMetric
import com.accounthub.app.ui.components.formatResetTime
import com.accounthub.app.ui.components.formatTokenCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFormattingAndCipherTest {
    @Test
    fun formatTokenCountHandlesScales() {
        assertEquals("~850 tok", formatTokenCount(850))
        assertEquals("~12.5K tok", formatTokenCount(12_500))
        assertEquals("~4.1M tok", formatTokenCount(4_100_000))
        assertEquals("~1.25B tok", formatTokenCount(1_250_000_000))
    }

    @Test
    fun formatQuotaMetricRespectsEstimateAvailability() {
        val withEstimate = QuotaWindow(
            label = "5小时额度",
            percent = 82,
            estimatedTokensRemaining = 4_100_000,
            confidenceSource = QuotaSource.ESTIMATED,
        )
        assertEquals("82% · ~4.1M tok", formatQuotaMetric(withEstimate))

        val withoutEstimate = QuotaWindow(
            label = "周额度",
            percent = 65,
            estimatedTokensRemaining = null,
            confidenceSource = QuotaSource.LIVE,
        )
        assertEquals("65%", formatQuotaMetric(withoutEstimate))

        val disabledEstimate = withEstimate.copy(tokenEstimateEnabled = false)
        assertEquals("82%", formatQuotaMetric(disabledEstimate))
    }

    @Test
    fun formatResetTimeCoversCountdownAndUnknown() {
        val now = 1_700_000_000_000L
        assertEquals("重置时间未知", formatResetTime(null, false, now))
        assertEquals("刚刚重置", formatResetTime(null, true, now))
        assertEquals("已到重置窗口", formatResetTime(now - 1_000L, false, now))
        assertEquals("45分钟后重置", formatResetTime(now + 45 * 60_000L, false, now))
        assertEquals("3小时15分后重置", formatResetTime(now + (3 * 60 + 15) * 60_000L, false, now))
        assertEquals("已重置 · 1天2小时后重置", formatResetTime(now + (26 * 60) * 60_000L, true, now))
    }

    @Test
    fun formatBalanceAndStorageUnits() {
        assertEquals("$12.50 USD", formatBalance(MonetaryBalance(12.5, "USD")))
        assertEquals("¥88.00 CNY", formatBalance(MonetaryBalance(88.0, "cny")))
        assertEquals("512 KiB", formatKiB(512))
        assertEquals("2.5 MiB", formatKiB(2560))
        assertEquals("1.50 GiB", formatKiB(1_572_864))
    }

    @Test
    fun mergeCredentialsPreservesUntouchedFields() {
        val existing = Credentials(
            apiKey = "sk-old",
            username = "user@example.com",
            password = "old-password",
            oauthClientId = "client-1",
            oauthState = """{"access":"ok"}""",
            totpSecret = "JBSWY3DPEHPK3PXP",
        )
        val partialUpdate = Credentials(password = "new-password")
        val merged = mergeCredentials(existing, partialUpdate)
        assertEquals("sk-old", merged.apiKey)
        assertEquals("user@example.com", merged.username)
        assertEquals("new-password", merged.password)
        assertEquals("client-1", merged.oauthClientId)
        assertEquals("""{"access":"ok"}""", merged.oauthState)
        assertEquals("JBSWY3DPEHPK3PXP", merged.totpSecret)
    }

    @Test
    fun credentialPresenceAndNoOpCipherBehaveCorrectly() {
        assertFalse(Credentials().hasAnySecret())
        assertFalse(Credentials(username = "only-user@example.com").hasAnySecret())
        assertTrue(Credentials(apiKey = "sk-123").hasAnySecret())
        assertTrue(Credentials(totpSecret = "SECRET").hasAnySecret())
        assertEquals("plain", NoOpCredentialCipher.decrypt(NoOpCredentialCipher.encrypt("plain")))
    }

    @Test
    fun allProvidersHaveOfficialBrandIcons() {
        val providersFile = java.io.File("src/main/assets/providers.json")
        val presets = com.accounthub.app.data.preset.ProviderPresetLoader.parse(providersFile.readText())
        assertEquals(74, presets.size)
        presets.forEach { preset ->
            val asset = com.accounthub.app.ui.components.brandAssetFor(preset.id)
            when (asset) {
                is com.accounthub.app.ui.components.BrandAsset.Png -> {
                    val light = java.io.File("src/main/assets/brand_icons/${asset.filename}")
                    assertTrue("Missing official light icon for ${preset.id}: ${light.path}", light.isFile)
                    if (asset.hasDarkVariant) {
                        val dark = java.io.File("src/main/assets/brand_icons/dark/${asset.filename}")
                        assertTrue("Missing official dark icon for ${preset.id}: ${dark.path}", dark.isFile)
                    }
                }
                is com.accounthub.app.ui.components.BrandAsset.Vector -> {
                    val xml = java.io.File("src/main/res/drawable/${asset.drawableName}.xml")
                    assertTrue("Missing official vector icon for ${preset.id}: ${xml.path}", xml.isFile)
                }
            }
            val guide = com.accounthub.app.ui.components.guideForPreset(preset, preset.authType, preset.probe)
            assertTrue("Missing guide steps for ${preset.id}", guide.steps.isNotEmpty())
        }
    }

    @Test
    fun smartPasteSanitizesAppPasswordAndTotpUri() {
        assertEquals(
            "abcdefghijklmnop",
            com.accounthub.app.ui.components.sanitizeAppPassword("abcd efgh ijkl mnop\n"),
        )
        assertEquals(
            "JBSWY3DPEHPK3PXP",
            com.accounthub.app.ui.components.extractTotpSecret("jbsw-y3dp ehpk-3pxp"),
        )
        assertEquals(
            "JBSWY3DPEHPK3PXP",
            com.accounthub.app.ui.components.extractTotpSecret(
                "otpauth://totp/OpenAI:user@example.com?secret=JBSWY3DPEHPK3PXP&issuer=OpenAI",
            ),
        )
        assertTrue(com.accounthub.app.ui.components.allImportGuideSections().size == 6)
    }

    @Test
    fun highRefreshRateSelectsHighestSameResolutionMode() {
        val modes = listOf(
            DisplayModeCandidate(modeId = 1, width = 1080, height = 2400, refreshRate = 60f),
            DisplayModeCandidate(modeId = 2, width = 1080, height = 2400, refreshRate = 120f),
            DisplayModeCandidate(modeId = 3, width = 1080, height = 2400, refreshRate = 165f),
            DisplayModeCandidate(modeId = 4, width = 720, height = 1600, refreshRate = 240f),
        )
        val best = selectBestDisplayMode(modes, currentWidth = 1080, currentHeight = 2400)
        assertEquals(3, best?.modeId)
        assertEquals(165f, best?.refreshRate)
        assertEquals(null, selectBestDisplayMode(emptyList(), 1080, 2400))
    }
}
