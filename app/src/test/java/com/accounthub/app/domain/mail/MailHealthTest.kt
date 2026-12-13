package com.accounthub.app.domain.mail

import com.accounthub.app.data.local.mergeCredentials
import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.update.parseLatestReleaseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MailHealthTest {
    private val server = MailPreset("imap.example.org", "smtp.example.org")

    @Test
    fun clientIdAloneIsNotAuthorization() {
        val config = resolveMail(AuthType.OAUTH2, Credentials(username = "a@example.org", oauthClientId = "client"), server)
        assertFalse(config.authorized)
        assertEquals(MailStatus.AUTHORIZE, MailboxHealth().status(config))
        assertEquals(MailStatus.LOCKED, MailboxHealth().status(resolveMail(AuthType.OAUTH2, null, server)))
    }

    @Test
    fun customServerAndIndependentChecks() {
        val config = resolveMail(
            AuthType.IMAP_APP_PASSWORD,
            Credentials(username = "a@example.org", password = "dummy", customMail = server),
            MailPreset("other.example.org", "other.example.org"),
        )
        assertEquals(server, config.server)
        assertEquals(MailStatus.UNKNOWN, MailboxHealth().status(config))
        assertEquals(MailStatus.INBOX, MailboxHealth(true).status(config))
        assertEquals(MailStatus.PARTIAL, MailboxHealth(true, false).status(config))
        assertEquals(MailStatus.READY, MailboxHealth(true, true).status(config))
        assertEquals(MailStatus.EXPIRED, MailboxHealth(false, rejected = true).status(config))
    }

    @Test
    fun jsonUsesAddressesOnlyAndConfirmedDomains() {
        val rows = previewImport(
            """[{"email":"a@example.org","password":"ignored","note":"ignored"},"b@gmail.com",{"username":"broken"}]""",
            setOf("b@gmail.com"),
            ImportOptions(domains = mapOf("example.org" to ("custom-mail" to server)), providers = mapOf("gmail" to "Gmail")),
        )
        assertEquals(3, rows.size)
        assertEquals(server, rows.first().server)
        assertNull(rows.first().issue)
        assertEquals("", rows.first().note)
        assertEquals(true, rows[1].duplicate)
        assertNull(rows.last().address)
    }

    @Test
    fun validatesGithubDigest() {
        fun release(hash: String) = parseLatestReleaseJson(
            """{"tag_name":"v0.3.6","assets":[{"name":"hub.apk","browser_download_url":"https://example.org/app.apk","digest":"$hash"}]}""",
        )
        assertNull(release("sha256:short"))
        val hash = "ab".repeat(32)
        assertEquals(hash, release("sha256:$hash")?.sha256)
    }

    @Test
    fun changesInvalidateOnlyAffectedCredentials() {
        val old = Credentials(username = "a@example.org", oauthClientId = "one", oauthState = "dummy", password = "fake", customMail = server)
        assertEquals(old, mergeCredentials(old, Credentials()))
        assertNull(mergeCredentials(old, Credentials(oauthClientId = "two")).oauthState)
        assertNull(mergeCredentials(old, Credentials(username = "b@example.org")).password)
        val moved = mergeCredentials(old, Credentials(customMail = server.copy(imapHost = "new.example.org")))
        assertNull(moved.password)
        assertNull(moved.oauthState)
    }

    @Test
    fun sensitiveColumnCannotBecomeMetadata() {
        val csv = "email,refresh_token\na@gmail.com,dummy"
        val original = previewImport(csv, emptySet(), ImportOptions(header = true)).single()
        val rule = ColumnRule(requireNotNull(original.shape), note = 1)
        val row = previewImport(csv, emptySet(), ImportOptions(selected = rule)).single()
        assertEquals("不能映射敏感列", row.issue)
        assertEquals("", row.note)
    }
}
