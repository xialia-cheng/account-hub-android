package com.accounthub.app.domain

import com.accounthub.app.domain.adapter.MailAdapter
import com.accounthub.app.domain.adapter.decodeMailTextBytes
import com.accounthub.app.domain.adapter.extractActionLink
import com.accounthub.app.domain.adapter.resolveMailCharset
import com.accounthub.app.ui.screens.isAllowedMailSubresource
import com.accounthub.app.ui.screens.parseMailtoAddress
import com.accounthub.app.ui.screens.sanitizeMailHtmlFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class MailAdapterTest {
    @Test
    fun decodeMailTextBytesSupportsChineseCharsetsAndSafeFallback() {
        val sample = "验证码：842910，欢迎使用 Account Hub"
        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))
        val big5Sample = "驗證碼：123456"
        val big5Bytes = big5Sample.toByteArray(Charset.forName("Big5"))

        assertEquals(sample, decodeMailTextBytes(gbBytes, "text/plain; charset=\"gb2312\""))
        assertEquals(sample, decodeMailTextBytes(gbBytes, "text/plain; charset=GBK"))
        assertEquals(big5Sample, decodeMailTextBytes(big5Bytes, "text/html; charset=Big5"))
        assertEquals(Charsets.UTF_8, resolveMailCharset("text/plain; charset=invalid-charset-xyz"))
        assertEquals("hello", decodeMailTextBytes("hello".toByteArray(Charsets.UTF_8), null))
    }

    @Test
    fun extractActionLinkPrefersAnchorHrefOverImageOrCssUrlsAndUnescapesAmpersands() {
        val html = """
            <style>.bg { background: url('https://cdn.example.com/auth/bg.png'); }</style>
            <img src="https://cdn.example.com/verify/logo.png" alt="logo" />
            <a href="https://app.example.com/auth/verify?token=abc&amp;next=%2Fhome">Confirm Account</a>
        """.trimIndent()
        assertEquals(
            "https://app.example.com/auth/verify?token=abc&next=%2Fhome",
            extractActionLink(plainText = "", htmlBody = html),
        )
    }

    @Test
    fun resolveCidImagesUsesSinglePassAndCaseInsensitiveMatch() {
        val adapter = MailAdapter()
        val fakeDataUriWithCidText = "data:image/png;base64,cid:logo@example"
        val html = """<img src="cid:LOGO@example"><img src="cid:other">"""
        val resolved = adapter.resolveCidImages(
            html = html,
            cidMap = mapOf(
                "logo@example" to fakeDataUriWithCidText,
                "other" to "data:image/jpeg;base64,XYZ",
            ),
        )
        assertEquals(
            """<img src="$fakeDataUriWithCidText"><img src="data:image/jpeg;base64,XYZ">""",
            resolved,
        )
    }

    @Test
    fun sanitizeMailHtmlFragmentStripsScriptsIframesMetaAndWrappers() {
        val raw = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta http-equiv="refresh" content="0;url=https://evil.test">
              <base href="https://evil.test/">
              <title>Secret</title>
              <script>alert(1)</script>
            </head>
            <body>
              <iframe src="https://evil.test/frame"></iframe>
              <p>Verification code: <strong>482910</strong></p>
            </body>
            </html>
        """.trimIndent()
        val sanitized = sanitizeMailHtmlFragment(raw)
        assertFalse("<script" in sanitized.lowercase())
        assertFalse("<iframe" in sanitized.lowercase())
        assertFalse("<base" in sanitized.lowercase())
        assertFalse("<meta" in sanitized.lowercase())
        assertFalse("<html" in sanitized.lowercase())
        assertFalse("<body" in sanitized.lowercase())
        assertTrue("482910" in sanitized)
    }

    @Test
    fun mailSubresourcePolicyBlocksUnsafeAndLocalhostAndHonorsRemoteToggle() {
        assertTrue(isAllowedMailSubresource("about:blank", allowRemoteImages = false))
        assertTrue(isAllowedMailSubresource("data:image/png;base64,AAAA", allowRemoteImages = false))
        assertTrue(isAllowedMailSubresource("https://cdn.example.com/banner.png", allowRemoteImages = true))
        assertFalse(isAllowedMailSubresource("https://cdn.example.com/banner.png", allowRemoteImages = false))
        assertFalse(isAllowedMailSubresource("http://cdn.example.com/banner.png", allowRemoteImages = true))
        assertFalse(isAllowedMailSubresource("file:///etc/passwd", allowRemoteImages = true))
        assertFalse(isAllowedMailSubresource("https://localhost/secret", allowRemoteImages = true))
        assertFalse(isAllowedMailSubresource("https://127.0.0.1:18765/health", allowRemoteImages = true))
        assertFalse(isAllowedMailSubresource("https://[::1]/local", allowRemoteImages = true))
        assertFalse(isAllowedMailSubresource(null, allowRemoteImages = true))
    }

    @Test
    fun parseMailtoAddressHandlesUppercaseSchemeQueryAndPercentEncoding() {
        assertEquals("User@Example.com", parseMailtoAddress("MAILTO:User@Example.com?subject=Hi"))
        assertEquals("user+tag@example.com", parseMailtoAddress("MailTo:user%2Btag%40example.com?body=1"))
        assertNull(parseMailtoAddress("https://example.com"))
        assertNull(parseMailtoAddress("mailto:?subject=Empty"))
    }
}
