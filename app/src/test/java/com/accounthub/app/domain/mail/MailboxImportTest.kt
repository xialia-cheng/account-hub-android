package com.accounthub.app.domain.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MailboxImportTest {
    private val clientId = "11111111-2222-4333-8444-555555555555"

    @Test
    fun identifiesAddressesAndKeepsSourceLineNumbers() {
        val rows = parseMailboxImport(
            "\uFEFF  User@iCloud.com\r\n\r\n somebody@foxmail.com \nother@163.com\nclient@example.test",
            emptySet(),
        )

        assertEquals(listOf(1, 3, 4, 5), rows.map { it.line })
        assertEquals(listOf("icloud", "qq", "netease-163", null), rows.map { it.presetId })
        assertEquals("User@iCloud.com", rows.first().address)
        assertNull(rows.first().refreshToken)
        assertNotNull(rows.last().issue)
    }

    @Test
    fun prefersCompleteRowsAndSkipsExistingMailboxesIgnoringCase() {
        val rows = parseMailboxImport(
            """
            name@hotmail.com
            Name@HOTMAIL.com----ignored----$clientId----fake-refresh
            owner@gmail.com
            name@hotmail.com----ignored----$clientId----other-refresh
            """.trimIndent(),
            setOf("owner@gmail.com"),
        )

        assertNotNull(rows[0].issue)
        assertNull(rows[1].issue)
        assertEquals("fake-refresh", rows[1].refreshToken)
        assertNotNull(rows[2].issue)
        assertNotNull(rows[3].issue)
        assertNull(rows[3].refreshToken)
    }

    @Test
    fun distinguishesMissingCredentialsFromMalformedRowsAndPreservesOpaqueToken() {
        val token = "fake.*!----opaque_\$"
        val rows = parseMailboxImport(
            """
            a@outlook.com----ignored----$clientId----
            b@outlook.com----ignored------$clientId----bad
            c@outlook.com----ignored--------fake
            d@outlook.com----ignored----$clientId----$token
            bad@@outlook.com
            e@outlook.com----ignored----$clientId----fake token
            """.trimIndent(),
            emptySet(),
        )

        assertNull(rows[0].issue)
        assertEquals(clientId, rows[0].clientId)
        assertNull(rows[0].refreshToken)
        assertNotNull(rows[1].issue)
        assertNotNull(rows[2].issue)
        assertEquals(token, rows[3].refreshToken)
        assertFalse(rows[3].toString().contains(token))
        assertNotNull(rows[4].issue)
        assertNotNull(rows[5].issue)
    }
}
