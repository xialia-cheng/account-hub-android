package com.accounthub.app.ui

import com.accounthub.app.data.local.NoOpCredentialCipher
import com.accounthub.app.data.local.hasAnySecret
import com.accounthub.app.data.local.mergeCredentials
import com.accounthub.app.domain.adapter.MonetaryBalance
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.ui.components.formatBalance
import com.accounthub.app.ui.components.formatKiB
import com.accounthub.app.ui.components.formatQuotaMetric
import com.accounthub.app.ui.components.formatResetTime
import com.accounthub.app.ui.components.formatTokenCount
import com.accounthub.app.ui.theme.densityFor
import com.accounthub.app.ui.theme.typographyFor
import com.accounthub.app.ui.theme.useStackedRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFormattingAndCipherTest {
    @Test
    fun compactLayoutKeepsDistinctFontSizesAndStacksForNarrowOrLargeText() {
        assertEquals(listOf(12f, 16f, 16f), FontScale.entries.map { densityFor(it).pagePadding.value })
        assertEquals(listOf(12f, 14f, 16f), FontScale.entries.map { densityFor(it).cardPadding.value })
        assertEquals(listOf(8f, 10f, 12f), FontScale.entries.map { densityFor(it).cardSpacing.value })
        val sizes = FontScale.entries.map { typographyFor(it).bodyMedium.fontSize.value }
        assertTrue(sizes.zipWithNext().all { (smaller, larger) -> smaller < larger })
        listOf(360, 412).forEach { width ->
            assertFalse(useStackedRows(width, 1f, largeText = false))
            assertTrue(useStackedRows(width, 1.3f, largeText = false))
            assertTrue(useStackedRows(width, 1f, largeText = true))
        }
        assertTrue(useStackedRows(320, 1f, largeText = false))
    }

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
        assertEquals(76, presets.size)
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
    }

    @Test
    fun tutorialsCoverSubscriptionChannelsAndThirdPartySetup() {
        val tutorials = com.accounthub.app.ui.components.allImportGuideSections()
        for (channel in com.accounthub.app.domain.channel.Channel.entries) {
            assertTrue(tutorials.contains(com.accounthub.app.ui.components.channelGuide(channel)))
        }
        assertTrue(tutorials.any { it.title == "批量导入邮箱" })
        assertTrue(tutorials.single { it.title == "第三方应用接入" }.steps.any { "http://127.0.0.1:18765/v1" in it })
        val errors = com.accounthub.app.ui.components.errorGuideSections().flatMap { it.steps }
        assertTrue(errors.any { "105 / Login expired" in it })
        assertTrue(errors.any { "Invalid local gateway token" in it })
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

    @Test
    fun appUpdaterParsesReleaseAndComparesBase10Versions() {
        assertEquals(11, com.accounthub.app.update.parseReleaseVersionCode("v0.1.1"))
        assertEquals(100, com.accounthub.app.update.parseReleaseVersionCode("v1.0.0"))
        assertTrue(com.accounthub.app.update.isNewerRelease("v0.1.6", 15, "0.1.5"))
        assertTrue(com.accounthub.app.update.isNewerRelease("v1.0.0", 99, "0.9.9"))
        assertFalse(com.accounthub.app.update.isNewerRelease("v0.1.5", 15, "0.1.5"))

        val sampleJson = """
            {
              "tag_name": "v0.1.6",
              "name": "账号中枢 v0.1.6 (abc1234)",
              "body": "- 新增软件内自动更新",
              "html_url": "https://github.com/xialia-cheng/account-hub-android/releases/tag/v0.1.6",
              "assets": [
                {
                  "name": "account-hub-v0.1.6-release.apk",
                  "size": 4500000,
                  "browser_download_url": "https://github.com/xialia-cheng/account-hub-android/releases/download/v0.1.6/account-hub-v0.1.6-release.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = com.accounthub.app.update.parseLatestReleaseJson(sampleJson)
        assertEquals("v0.1.6", parsed?.tagName)
        assertEquals(16, parsed?.versionCode)
        assertEquals("account-hub-v0.1.6-release.apk", parsed?.apkName)
        assertEquals(4_500_000L, parsed?.apkSizeBytes)
    }

    @Test
    fun mailParsingExtractsOtpAndActionLinks() {
        assertEquals(
            "482910",
            com.accounthub.app.domain.adapter.extractVerificationCode(
                "登录通知",
                "您的验证码是：482910，5分钟内有效。",
            ),
        )
        assertEquals(
            "931042",
            com.accounthub.app.domain.adapter.extractVerificationCode(
                "Your verification code",
                "Use 931042 to sign in to your account.",
            ),
        )
        assertEquals(
            null,
            com.accounthub.app.domain.adapter.extractVerificationCode(
                "2026 年度账单",
                "您本期消费 100.00 元，感谢支持。",
            ),
        )
        assertEquals(
            "https://claude.ai/magic-link?token=abc123",
            com.accounthub.app.domain.adapter.extractActionLink(
                plainText = "Unsubscribe: https://claude.ai/unsubscribe?id=1",
                htmlBody = """<a href="https://claude.ai/unsubscribe?id=1">退订</a> <a href="https://claude.ai/magic-link?token=abc123">Sign in</a>""",
            ),
        )
        assertEquals(
            "Hello\nWorld & Co",
            com.accounthub.app.domain.adapter.htmlToPlainText("<div>Hello<br/>World &amp; Co</div>"),
        )
    }

    @Test
    fun protocolTranslatorSupportsTwoHopCanonicalTranslation() {
        val translator = com.accounthub.app.gateway.ProtocolTranslator()
        assertEquals(0, translator.hops(com.accounthub.app.domain.model.RelayRoute.CHAT, com.accounthub.app.domain.model.RelayRoute.CHAT))
        assertEquals(1, translator.hops(com.accounthub.app.domain.model.RelayRoute.CHAT, com.accounthub.app.domain.model.RelayRoute.MESSAGES))
        assertEquals(2, translator.hops(com.accounthub.app.domain.model.RelayRoute.MESSAGES, com.accounthub.app.domain.model.RelayRoute.GEMINI))
        assertEquals(2, translator.hops(com.accounthub.app.domain.model.RelayRoute.MESSAGES, com.accounthub.app.domain.model.RelayRoute.RESPONSES))
        assertEquals(2, translator.hops(com.accounthub.app.domain.model.RelayRoute.RESPONSES, com.accounthub.app.domain.model.RelayRoute.GEMINI))

        val claudeReq = kotlinx.serialization.json.buildJsonObject {
            put("model", kotlinx.serialization.json.JsonPrimitive("claude-sonnet"))
            put("max_tokens", kotlinx.serialization.json.JsonPrimitive(256))
            put(
                "messages",
                kotlinx.serialization.json.buildJsonArray {
                    add(
                        kotlinx.serialization.json.buildJsonObject {
                            put("role", kotlinx.serialization.json.JsonPrimitive("user"))
                            put("content", kotlinx.serialization.json.JsonPrimitive("Hello"))
                        },
                    )
                },
            )
        }
        val geminiReq = translator.request(
            com.accounthub.app.domain.model.RelayRoute.MESSAGES,
            com.accounthub.app.domain.model.RelayRoute.GEMINI,
            claudeReq,
            "gemini-2.5-pro",
        )
        assertTrue("contents" in geminiReq)

        val responsesReq = translator.request(
            com.accounthub.app.domain.model.RelayRoute.MESSAGES,
            com.accounthub.app.domain.model.RelayRoute.RESPONSES,
            claudeReq,
            "gpt-5",
        )
        assertTrue("input" in responsesReq)
    }

    @Test
    fun accountSchedulerRotatesRoundRobinAndClearsCooldown() {
        var now = 1000L
        val scheduler = com.accounthub.app.gateway.AccountScheduler(clock = { now })
        val accA = com.accounthub.app.domain.model.Account(
            id = "a",
            presetId = "openai",
            title = "A",
            category = com.accounthub.app.domain.model.Category.API,
            authType = com.accounthub.app.domain.model.AuthType.API_KEY,
        )
        val accB = accA.copy(id = "b", title = "B")
        val candidates = listOf(
            com.accounthub.app.gateway.AccountScheduler.Candidate(accA, com.accounthub.app.domain.model.RelayRoute.CHAT, 0, "gpt-4o"),
            com.accounthub.app.gateway.AccountScheduler.Candidate(accB, com.accounthub.app.domain.model.RelayRoute.CHAT, 0, "gpt-4o"),
        )

        val first = scheduler.acquire(candidates, affinity = null)!!
        assertEquals("a", first.candidate.account.id)
        first.close()

        val second = scheduler.acquire(candidates, affinity = null)!!
        assertEquals("b", second.candidate.account.id)
        second.coolDown(30_000L)
        second.close()

        assertTrue((scheduler.snapshot()["b"]?.cooldownRemainingMs ?: 0L) > 0L)
        scheduler.clearCooldown("b")
        assertEquals(null, scheduler.snapshot()["b"])
    }

    @Test
    fun formatBalanceDoesNotDuplicateUnknownCurrencyCode() {
        val jpy = com.accounthub.app.domain.adapter.MonetaryBalance(100.0, "JPY")
        assertEquals("100.00 JPY", com.accounthub.app.ui.components.formatBalance(jpy))
    }

    @Test
    fun totpAndExtractSecretSupportNonMultipleOfEightAndStripFragments() {
        // 20-char Base32 (not divisible by 8) with hyphens and whitespace
        val code20 = com.accounthub.app.domain.adapter.TotpGenerator.generate("JBSW-Y3DP EHPK-3PXP JBSW", 59L)
        assertEquals(6, code20.length)
        // 26-char Base32
        val code26 = com.accounthub.app.domain.adapter.TotpGenerator.generate("JBSWY3DPEHPK3PXPJBSWY3DPEH", 59L)
        assertEquals(6, code26.length)

        assertEquals(
            "JBSWY3DPEHPK3PXP",
            com.accounthub.app.ui.components.extractTotpSecret(
                "otpauth://totp/Test?secret=JBSW-Y3DP%20EHPK3PXP&issuer=Hub#section",
            ),
        )
        assertEquals(
            "",
            com.accounthub.app.ui.components.extractTotpSecret("otpauth://totp/Test?issuer=NoSecret"),
        )
    }

    @Test
    fun semverIsNewerReleaseAndHeaderSecretValidationWorkProperly() {
        assertTrue(com.accounthub.app.update.isNewerRelease("v1.0.10", 109, "1.0.9"))
        assertTrue(com.accounthub.app.update.isNewerRelease("v1.1.0", 110, "1.0.10"))
        assertEquals(false, com.accounthub.app.update.isNewerRelease("v1.0.10", 110, "1.0.10"))

        assertTrue(com.accounthub.app.util.isValidHeaderSecret("sk-valid_token.123"))
        assertEquals(false, com.accounthub.app.util.isValidHeaderSecret("sk-bad\ntoken"))
        assertEquals(false, com.accounthub.app.util.isValidHeaderSecret("sk-bad\rtoken"))
        assertEquals(false, com.accounthub.app.util.isValidHeaderSecret("sk bad"))
        assertEquals(false, com.accounthub.app.util.isValidHeaderSecret("sk-密钥"))
    }

    @Test
    fun mirroredDownloadUrlValidationWorks() {
        val original = "https://github.com/xialia-cheng/account-hub-android/releases/download/v0.2.1/app.apk"
        assertEquals(
            "https://gh-proxy.com/$original",
            com.accounthub.app.update.AppUpdater.buildMirroredDownloadUrl(original, "https://gh-proxy.com"),
        )
        assertEquals(
            "https://gh-proxy.com/$original",
            com.accounthub.app.update.AppUpdater.buildMirroredDownloadUrl(original, "https://gh-proxy.com/"),
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            com.accounthub.app.update.AppUpdater.buildMirroredDownloadUrl(original, "http://insecure.mirror.com/")
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            com.accounthub.app.update.AppUpdater.buildMirroredDownloadUrl(original, "https://user:pass@mirror.com/")
        }
    }
}
