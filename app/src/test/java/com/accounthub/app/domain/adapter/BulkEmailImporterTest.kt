package com.accounthub.app.domain.adapter

import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.data.preset.ProviderPresetLoader
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BulkEmailImporterTest {

    private val presets by lazy {
        ProviderPresetLoader.parse(File("src/main/assets/providers.json").readText())
    }

    @Test
    fun parsesMultipleDelimitersAndDeduplicatesWithinBatch() {
        val raw = """
            # comment line
            alice@gmail.com----abcd efgh ijkl mnop
            bob@163.com|my-auth-code|work-note
            carol@qq.com:qqpass123
            alice@gmail.com----duplicate-should-skip
            invalid-line-without-at
            dave@customdomain.org----secret123----imap.customdomain.org----smtp.customdomain.org
        """.trimIndent()

        val result = BulkEmailImporter.parse(raw)
        assertEquals(4, result.entries.size)
        assertEquals(1, result.duplicateInBatchCount)
        assertEquals(1, result.errors.size)

        val alice = result.entries[0]
        assertEquals("gmail", alice.presetId)
        assertEquals("abcdefghijklmnop", alice.password)

        val bob = result.entries[1]
        assertEquals("netease-163", bob.presetId)
        assertEquals("work-note", bob.note)

        val dave = result.entries[3]
        assertEquals("custom-mail", dave.presetId)
        assertEquals("imap.customdomain.org", dave.customMail?.imapHost)
        assertEquals("smtp.customdomain.org", dave.customMail?.smtpHost)
    }

    @Test
    fun parsesOutlookFourFieldOAuthRefreshTokenInEitherColumnOrder() {
        val uuid = "9e5f94bc-e8a4-4e73-b8be-63364c29d753"
        val raw = """
            a@outlook.com----pass1----$uuid----M.C501_BAY.0.U.-refreshTokenA
            b@hotmail.com----pass2----M.C501_BAY.0.U.-refreshTokenB----$uuid
        """.trimIndent()

        val result = BulkEmailImporter.parse(raw)
        assertEquals(2, result.entries.size)
        assertEquals(BulkImportAuthKind.OAUTH2_REFRESH_TOKEN, result.entries[0].authKind)
        assertEquals(uuid, result.entries[0].oauthClientId)
        assertEquals("M.C501_BAY.0.U.-refreshTokenA", result.entries[0].oauthRefreshToken)

        assertEquals(BulkImportAuthKind.OAUTH2_REFRESH_TOKEN, result.entries[1].authKind)
        assertEquals(uuid, result.entries[1].oauthClientId)
        assertEquals("M.C501_BAY.0.U.-refreshTokenB", result.entries[1].oauthRefreshToken)
    }

    @Test
    fun parsesJsonAndCsvFormats() {
        val json = """
            [
              {"email":"one@example.com","password":"p1","imap_host":"mail.example.com"},
              {"email":"two@gmail.com","password":"p2"}
            ]
        """.trimIndent()
        val jsonRes = BulkEmailImporter.parse(json)
        assertEquals(2, jsonRes.entries.size)
        assertEquals("mail.example.com", jsonRes.entries[0].customMail?.imapHost)
        assertEquals("gmail", jsonRes.entries[1].presetId)

        val csv = """
            email,password,note
            three@126.com,code123,test
        """.trimIndent()
        val csvRes = BulkEmailImporter.parse(csv)
        assertEquals(1, csvRes.entries.size)
        assertEquals("netease-126", csvRes.entries[0].presetId)
        assertEquals("test", csvRes.entries[0].note)
    }

    @Test
    fun classifiesMxHostsAndDetectsForwardingOnlyDomains() {
        val google = BulkEmailImporter.classifyMxHost("corp.io", "aspmx.l.google.com")
        assertEquals("gmail", google.presetId)
        assertFalse(google.forwardingOnly)

        val aliyun = BulkEmailImporter.classifyMxHost("biz.cn", "mxn.mxhichina.com")
        assertEquals("aliyun-mail", aliyun.presetId)

        val cloudflare = BulkEmailImporter.classifyMxHost("cf.dev", "route1.mx.cloudflare.net")
        assertTrue(cloudflare.forwardingOnly)
    }

    @Test
    fun buildImportPlanRespectsDedupAndCustomFallbackMail() {
        val existing = listOf(
            Account(
                id = "existing-1",
                presetId = "gmail",
                title = "dup@gmail.com",
                category = Category.EMAIL,
                authType = AuthType.IMAP_APP_PASSWORD,
            ),
        )
        val parsed = BulkEmailImporter.parse(
            """
            dup@gmail.com----newpass
            brandnew@mydomain.com----pass123
            bot@outlook.com----pass2----9e5f94bc-e8a4-4e73-b8be-63364c29d753----M.C501.refresh
            """.trimIndent(),
        )

        val planSkip = BulkEmailImporter.buildImportPlan(
            entries = parsed.entries,
            presets = presets,
            existingAccounts = existing,
            fallbackPresetId = "custom-mail",
            fallbackCustomMail = MailPreset("imap.mydomain.com", "smtp.mydomain.com", 993, 465),
            customGroup = "批量测试",
            updateExisting = false,
            oauthStateBuilder = { clientId, refresh -> """{"client":"$clientId","refresh":"$refresh"}""" },
        )
        assertEquals(2, planSkip.createdCount)
        assertEquals(0, planSkip.updatedCount)
        assertEquals(1, planSkip.skippedDuplicateCount)
        assertEquals("imap.mydomain.com", planSkip.itemsToSave[0].second.customMail?.imapHost)
        assertNotNull(planSkip.itemsToSave[1].second.oauthState)

        val planUpdate = BulkEmailImporter.buildImportPlan(
            entries = parsed.entries,
            presets = presets,
            existingAccounts = existing,
            fallbackPresetId = "custom-mail",
            fallbackCustomMail = null,
            customGroup = "",
            updateExisting = true,
            oauthStateBuilder = { clientId, refresh -> """{"client":"$clientId","refresh":"$refresh"}""" },
        )
        assertEquals(2, planUpdate.createdCount)
        assertEquals(1, planUpdate.updatedCount)
        assertEquals(0, planUpdate.skippedDuplicateCount)
    }
}
