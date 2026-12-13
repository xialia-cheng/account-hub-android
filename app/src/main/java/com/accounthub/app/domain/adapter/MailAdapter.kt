package com.accounthub.app.domain.adapter

import com.accounthub.app.BuildConfig
import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.domain.model.Credentials
import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale
import java.util.Properties
import javax.mail.Address
import javax.mail.FetchProfile
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.ContentType
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeUtility

data class MailCursor(val uidValidity: Long, val uid: Long)

data class MailHeader(
    val uid: Long,
    val subject: String,
    val sender: String,
    val receivedAtEpochMs: Long?,
    val isUnread: Boolean = false,
)

data class MailPage(val items: List<MailHeader>, val cursor: MailCursor)
data class MailCapacity(val usedKiB: Long, val limitKiB: Long)

data class MailAttachment(
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
)

data class MailDetail(
    val uid: Long,
    val subject: String,
    val sender: String,
    val recipients: List<String>,
    val receivedAtEpochMs: Long?,
    val plainText: String,
    val htmlBody: String?,
    val attachments: List<MailAttachment>,
    val extractedCode: String?,
    val extractedActionUrl: String?,
    val isUnread: Boolean,
    val replyTo: String? = null,
    val messageId: String? = null,
)

private const val MAX_TEXT_PART_BYTES = 2 * 1024 * 1024
private const val MAX_INLINE_IMAGE_BYTES = 2 * 1024 * 1024
private const val MAX_TOTAL_INLINE_BYTES = 6 * 1024 * 1024

private val OTP_CONTEXT_REGEX = Regex(
    "(验证码|校验码|动态码|安全码|登录码|确认码|一次性密码|verification\\s+code|security\\s+code|login\\s+code|passcode|one[- ]time|otp|2fa)",
    RegexOption.IGNORE_CASE,
)
private val OTP_CODE_NEAR_KEYWORD_REGEX = Regex(
    "(?:验证码|校验码|动态码|安全码|登录码|确认码|code|otp|passcode)[^A-Za-z0-9]{0,20}([0-9]{4,8}|[A-Z0-9]{6,8})",
    RegexOption.IGNORE_CASE,
)
private val OTP_STANDALONE_DIGITS_REGEX = Regex("\\b([0-9]{6}|[0-9]{4})\\b")
private val HTML_ANCHOR_HREF_REGEX = Regex("""<a\b[^>]*\bhref\s*=\s*["'](https://[^"']+)["']""", RegexOption.IGNORE_CASE)
private val HTTPS_URL_REGEX = Regex("https://[^\\s\"'<>()\\]]+", RegexOption.IGNORE_CASE)
private val CID_REF_REGEX = Regex("cid:([^\"'\\s>)]+)", RegexOption.IGNORE_CASE)
private val ACTION_LINK_KEYWORDS = listOf(
    "verify",
    "confirm",
    "login",
    "signin",
    "sign-in",
    "auth",
    "magic",
    "activate",
    "reset",
    "token=",
    "code=",
    "invite",
)
private val IGNORED_LINK_KEYWORDS = listOf(
    "unsubscribe",
    "optout",
    "opt-out",
    "privacy",
    "terms",
    "policy",
    "preferences",
    "help",
    "support",
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".svg",
    ".css",
)

fun extractVerificationCode(subject: String, plainText: String): String? {
    val combined = "$subject\n$plainText"
    if (!OTP_CONTEXT_REGEX.containsMatchIn(combined)) return null
    OTP_CODE_NEAR_KEYWORD_REGEX.find(combined)?.groupValues?.getOrNull(1)?.let { candidate ->
        if (candidate.any(Char::isDigit) && !isLikelyYear(candidate)) return candidate
    }
    OTP_STANDALONE_DIGITS_REGEX.findAll(combined)
        .map { it.groupValues[1] }
        .firstOrNull { !isLikelyYear(it) }
        ?.let { return it }
    return null
}

private fun isLikelyYear(token: String): Boolean {
    if (token.length != 4) return false
    val year = token.toIntOrNull() ?: return false
    return year in 1990..2039
}

fun extractActionLink(plainText: String, htmlBody: String?): String? {
    fun Sequence<String>.firstActionUrl(): String? = this
        .map { it.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'') }
        .map { it.replace("&amp;", "&") }
        .distinct()
        .firstOrNull { url ->
            val lower = url.lowercase(Locale.ROOT)
            ACTION_LINK_KEYWORDS.any { it in lower } && IGNORED_LINK_KEYWORDS.none { it in lower }
        }

    if (!htmlBody.isNullOrBlank()) {
        HTML_ANCHOR_HREF_REGEX.findAll(htmlBody)
            .map { it.groupValues[1] }
            .firstActionUrl()
            ?.let { return it }
    }
    HTTPS_URL_REGEX.findAll(plainText)
        .map { it.value }
        .firstActionUrl()
        ?.let { return it }
    if (!htmlBody.isNullOrBlank()) {
        HTTPS_URL_REGEX.findAll(htmlBody)
            .map { it.value }
            .firstActionUrl()
            ?.let { return it }
    }
    return null
}

fun htmlToPlainText(html: String): String {
    if (html.isBlank()) return ""
    return html
        .replace(Regex("<(script|style|head)[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</(p|div|li|tr|h[1-6])>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}

internal fun decodeMailTextBytes(bytes: ByteArray, contentTypeHeader: String?): String {
    val charset = resolveMailCharset(contentTypeHeader)
    return String(bytes, charset)
}

internal fun resolveMailCharset(contentTypeHeader: String?): Charset {
    val rawName = contentTypeHeader?.let { header ->
        runCatching { ContentType(header).getParameter("charset") }.getOrNull()
    }?.trim()?.trim('"', '\'')?.lowercase(Locale.ROOT).orEmpty()

    return when (rawName) {
        "", "utf8", "utf-8" -> Charsets.UTF_8
        "gb2312", "gbk", "x-gbk", "cp936", "ms936", "gb18030", "gb_2312-80" ->
            runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
        "big5", "big5-hkscs", "csbig5" ->
            runCatching { Charset.forName("Big5") }.getOrDefault(Charsets.UTF_8)
        else -> runCatching { Charset.forName(rawName) }.getOrDefault(Charsets.UTF_8)
    }
}

class MailAdapter {
    suspend fun inbox(
        preset: MailPreset,
        credentials: Credentials,
        cursor: MailCursor? = null,
        limit: Int = 50,
        oauthAccessToken: String? = null,
    ): MailPage = runInterruptible(Dispatchers.IO) {
        require(limit in 1..200)
        withStore(preset, credentials, oauthAccessToken) { store ->
            val folder = store.getFolder("INBOX") as IMAPFolder
            folder.open(Folder.READ_ONLY)
            try {
                val validity = folder.uidValidity
                val freshCursor = cursor?.takeIf { it.uidValidity == validity && it.uid >= 0 }
                val rawMessages = if (freshCursor == null) {
                    val count = folder.messageCount
                    if (count <= 0) emptyArray() else folder.getMessages(maxOf(1, count - limit + 1), count)
                } else {
                    val uidNext = folder.uidNext
                    if (uidNext > 0) {
                        val end = uidNext - 1
                        if (end <= freshCursor.uid) emptyArray() else folder.getMessagesByUID(freshCursor.uid + 1, end)
                    } else {
                        folder.getMessagesByUID(freshCursor.uid + 1, UIDFolder.LASTUID)
                    }
                }
                val messages = if (rawMessages.size > limit) {
                    rawMessages.copyOfRange(rawMessages.size - limit, rawMessages.size)
                } else {
                    rawMessages
                }
                if (messages.isNotEmpty()) {
                    val profile = FetchProfile().apply {
                        add(FetchProfile.Item.ENVELOPE)
                        add(FetchProfile.Item.FLAGS)
                        add(UIDFolder.FetchProfileItem.UID)
                    }
                    folder.fetch(messages, profile)
                }
                val items = messages.asSequence()
                    .mapNotNull { message ->
                        runCatching {
                            val uid = folder.getUID(message)
                            uid to message.toHeader(uid)
                        }.getOrNull()
                    }
                    .filter { (uid, _) -> uid > (freshCursor?.uid ?: 0) }
                    .sortedBy { it.first }
                    .map { it.second }
                    .toList()
                MailPage(items, MailCursor(validity, items.lastOrNull()?.uid ?: freshCursor?.uid ?: 0))
            } finally {
                folder.close(false)
            }
        }
    }

    suspend fun readMessage(
        preset: MailPreset,
        credentials: Credentials,
        uid: Long,
        oauthAccessToken: String? = null,
    ): MailDetail = runInterruptible(Dispatchers.IO) {
        withStore(preset, credentials, oauthAccessToken) { store ->
            val folder = store.getFolder("INBOX") as IMAPFolder
            folder.open(Folder.READ_ONLY)
            try {
                val message = folder.getMessageByUID(uid) ?: error("该邮件已不存在或已被移动")
                val collector = BodyCollector()
                collector.collect(message)
                val resolvedHtml = collector.htmlBuilder.toString().trim().ifBlank { null }?.let { rawHtml ->
                    resolveCidImages(rawHtml, collector.inlineCidImages)
                }
                val plain = collector.plainBuilder.toString().trim().ifBlank {
                    resolvedHtml?.let(::htmlToPlainText).orEmpty()
                }
                val subject = decodeMimeText(message.subject.orEmpty())
                val sender = message.from?.joinToString { decodeMimeText(it.toString()) }.orEmpty()
                val replyTo = runCatching {
                    message.replyTo?.joinToString { decodeMimeText(it.toString()) }
                }.getOrNull()?.takeIf { it.isNotBlank() }
                val messageId = runCatching {
                    message.getHeader("Message-ID")?.firstOrNull()?.trim()
                }.getOrNull()?.takeIf { it.isNotBlank() }
                val recipients = message.allRecipients.orEmpty().map { decodeMimeText(it.toString()) }
                val unread = runCatching { !message.isSet(Flags.Flag.SEEN) }.getOrDefault(false)
                MailDetail(
                    uid = uid,
                    subject = subject,
                    sender = sender,
                    recipients = recipients,
                    receivedAtEpochMs = message.receivedDate?.time ?: message.sentDate?.time,
                    plainText = plain,
                    htmlBody = resolvedHtml,
                    attachments = collector.attachments,
                    extractedCode = extractVerificationCode(subject, plain),
                    extractedActionUrl = extractActionLink(plain, resolvedHtml),
                    isUnread = unread,
                    replyTo = replyTo,
                    messageId = messageId,
                )
            } finally {
                folder.close(false)
            }
        }
    }

    suspend fun setSeen(
        preset: MailPreset,
        credentials: Credentials,
        uid: Long,
        seen: Boolean,
        oauthAccessToken: String? = null,
    ) = runInterruptible(Dispatchers.IO) {
        withStore(preset, credentials, oauthAccessToken) { store ->
            val folder = store.getFolder("INBOX") as IMAPFolder
            folder.open(Folder.READ_WRITE)
            try {
                val message = folder.getMessageByUID(uid) ?: return@withStore
                message.setFlag(Flags.Flag.SEEN, seen)
            } finally {
                folder.close(false)
            }
        }
    }

    suspend fun deleteMessage(
        preset: MailPreset,
        credentials: Credentials,
        uid: Long,
        oauthAccessToken: String? = null,
    ) = runInterruptible(Dispatchers.IO) {
        withStore(preset, credentials, oauthAccessToken) { store ->
            val folder = store.getFolder("INBOX") as IMAPFolder
            folder.open(Folder.READ_WRITE)
            try {
                val message = folder.getMessageByUID(uid) ?: return@withStore
                message.setFlag(Flags.Flag.DELETED, true)
                runCatching { folder.expunge(arrayOf(message)) }.onFailure {
                    folder.expunge()
                }
            } finally {
                folder.close(false)
            }
        }
    }

    suspend fun capacity(preset: MailPreset, credentials: Credentials, oauthAccessToken: String? = null): List<MailCapacity> =
        runInterruptible(Dispatchers.IO) {
            withStore(preset, credentials, oauthAccessToken) { store ->
                if (!store.hasCapability("QUOTA")) return@withStore emptyList()
                store.getQuota("INBOX").flatMap { quota ->
                    quota.resources.orEmpty().filter { it.name.equals("STORAGE", ignoreCase = true) }
                        .map { MailCapacity(it.usage, it.limit) }
                }
            }
        }

    suspend fun checkSmtp(preset: MailPreset, credentials: Credentials, token: String?) = runInterruptible(Dispatchers.IO) {
        val protocol = if (preset.smtpStartTls) "smtp" else "smtps"
        session(protocol, token != null).getTransport(protocol).use {
            it.connect(preset.smtpHost, preset.smtpPort, requireNotNull(credentials.username), requireNotNull(token ?: credentials.password))
        }
    }

    suspend fun send(
        preset: MailPreset,
        credentials: Credentials,
        recipients: List<String>,
        subject: String,
        body: String,
        oauthAccessToken: String? = null,
        fromAddress: String? = null,
        inReplyTo: String? = null,
    ) = runInterruptible(Dispatchers.IO) {
        require(recipients.isNotEmpty() && recipients.all { '\r' !in it && '\n' !in it }) {
            "请填写合法的收件人邮箱地址"
        }
        require('\r' !in subject && '\n' !in subject) { "邮件主题不能包含换行符" }
        val username = credentials.username?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("请先在账号设置中填写邮箱登录用户名")
        val secret = (oauthAccessToken ?: credentials.password)?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("请先在账号设置中填写邮箱授权码或完成 OAuth 授权")
        val effectiveFrom = fromAddress
            ?.takeIf { '@' in it && '\r' !in it && '\n' !in it }
            ?: username
        val protocol = if (preset.smtpStartTls) "smtp" else "smtps"
        val session = session(protocol, oauthAccessToken != null)
        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(effectiveFrom, true))
            val addresses: Array<Address> = recipients.map { InternetAddress(it, true) }.toTypedArray()
            setRecipients(Message.RecipientType.TO, addresses)
            setSubject(subject, "UTF-8")
            setText(body, "UTF-8")
            inReplyTo?.replace("\r", "")?.replace("\n", "")?.trim()?.takeIf(String::isNotEmpty)?.let { ref ->
                setHeader("In-Reply-To", ref)
                setHeader("References", ref)
            }
            saveChanges()
        }
        session.getTransport(protocol).use { transport ->
            transport.connect(preset.smtpHost, preset.smtpPort, username, secret)
            transport.sendMessage(message, message.allRecipients)
        }
    }

    fun decodeMimeText(value: String): String = runCatching { MimeUtility.decodeText(value) }.getOrDefault(value)

    private inner class BodyCollector {
        val plainBuilder = StringBuilder()
        val htmlBuilder = StringBuilder()
        val attachments = mutableListOf<MailAttachment>()
        val inlineCidImages = linkedMapOf<String, String>()
        private var totalInlineBytes = 0

        fun collect(part: Part, depth: Int = 0) {
            if (depth > 8) return
            val disposition = runCatching { part.disposition }.getOrNull().orEmpty()
            val fileName = runCatching { part.fileName }.getOrNull()?.let(::decodeMimeText)
            val contentId = runCatching { part.getHeader("Content-ID")?.firstOrNull() }.getOrNull()
                ?.trim()
                ?.removePrefix("<")
                ?.removeSuffix(">")
            val isAttachment = disposition.equals(Part.ATTACHMENT, ignoreCase = true)

            when {
                runCatching { part.isMimeType("multipart/*") }.getOrDefault(false) -> {
                    val multipart = runCatching { part.content as? Multipart }.getOrNull() ?: return
                    val count = runCatching { multipart.count }.getOrDefault(0)
                    for (idx in 0 until count) {
                        runCatching { multipart.getBodyPart(idx) }.getOrNull()?.let { bodyPart ->
                            collect(bodyPart, depth + 1)
                        }
                    }
                }
                runCatching { part.isMimeType("message/rfc822") }.getOrDefault(false) -> {
                    val nested = runCatching { part.content as? Part }.getOrNull() ?: return
                    collect(nested, depth + 1)
                }
                !isAttachment && runCatching { part.isMimeType("text/plain") }.getOrDefault(false) &&
                    (fileName.isNullOrBlank() || plainBuilder.isEmpty()) -> {
                    val text = extractTextContent(part)
                    if (text.isNotBlank()) {
                        if (plainBuilder.isNotEmpty()) plainBuilder.append("\n\n")
                        plainBuilder.append(text)
                    }
                }
                !isAttachment && runCatching { part.isMimeType("text/html") }.getOrDefault(false) &&
                    (fileName.isNullOrBlank() || htmlBuilder.isEmpty()) -> {
                    val html = extractTextContent(part)
                    if (html.isNotBlank()) {
                        if (htmlBuilder.isNotEmpty()) htmlBuilder.append("\n")
                        htmlBuilder.append(html)
                    }
                }
                !contentId.isNullOrBlank() && runCatching { part.isMimeType("image/*") }.getOrDefault(false) -> {
                    val mime = runCatching { part.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) }
                        .getOrNull()
                        ?.takeIf { it.startsWith("image/") }
                        ?: "image/png"
                    val bytes = runCatching { readBoundedBytes(part.inputStream, MAX_INLINE_IMAGE_BYTES) }.getOrNull()
                    if (bytes != null && totalInlineBytes + bytes.size <= MAX_TOTAL_INLINE_BYTES) {
                        totalInlineBytes += bytes.size
                        val encoded = Base64.getEncoder().encodeToString(bytes)
                        inlineCidImages[contentId] = "data:$mime;base64,$encoded"
                    }
                }
                isAttachment || !fileName.isNullOrBlank() -> {
                    val mime = runCatching { part.contentType?.substringBefore(';')?.trim() }.getOrNull()
                        ?.takeIf(String::isNotBlank)
                        ?: "application/octet-stream"
                    val size = runCatching { part.size.toLong().coerceAtLeast(0L) }.getOrDefault(0L)
                    attachments += MailAttachment(
                        filename = fileName?.ifBlank { "未命名附件" } ?: "未命名附件",
                        mimeType = mime,
                        sizeBytes = size,
                    )
                }
            }
        }
    }

    private fun extractTextContent(part: Part): String = runCatching {
        val bytes = runCatching { readBoundedBytes(part.inputStream, MAX_TEXT_PART_BYTES) }.getOrNull()
        if (bytes != null) {
            return@runCatching decodeMailTextBytes(bytes, runCatching { part.contentType }.getOrNull())
        }
        when (val content = part.content) {
            is String -> content.take(MAX_TEXT_PART_BYTES)
            is InputStream -> {
                val fallback = readBoundedBytes(content, MAX_TEXT_PART_BYTES) ?: return@runCatching ""
                decodeMailTextBytes(fallback, runCatching { part.contentType }.getOrNull())
            }
            else -> content?.toString()?.take(MAX_TEXT_PART_BYTES).orEmpty()
        }
    }.getOrDefault("")

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? = runCatching {
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) return@runCatching null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()

    internal fun resolveCidImages(html: String, cidMap: Map<String, String>): String {
        if (cidMap.isEmpty()) return html
        val normalized = cidMap.entries.associate { (k, v) -> k.lowercase(Locale.ROOT) to v }
        return CID_REF_REGEX.replace(html) { match ->
            val cid = match.groupValues[1].lowercase(Locale.ROOT)
            normalized[cid] ?: match.value
        }
    }

    private fun <T> withStore(
        preset: MailPreset,
        credentials: Credentials,
        oauthAccessToken: String?,
        block: (IMAPStore) -> T,
    ): T {
        val username = credentials.username?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("请先在账号设置中填写邮箱登录用户名")
        val secret = (oauthAccessToken ?: credentials.password)?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("请先在账号设置中填写邮箱授权码或完成 OAuth 授权")
        val store = session("imaps", oauthAccessToken != null).getStore("imaps") as IMAPStore
        return store.use {
            it.connect(preset.imapHost, preset.imapPort, username, secret)
            if (preset.imapId && it.hasCapability("ID")) {
                it.id(mapOf("name" to "Account Hub Android", "version" to BuildConfig.VERSION_NAME))
            }
            block(it)
        }
    }

    private fun Message.toHeader(uid: Long) = MailHeader(
        uid = uid,
        subject = decodeMimeText(subject.orEmpty()),
        sender = from?.joinToString { decodeMimeText(it.toString()) }.orEmpty(),
        receivedAtEpochMs = receivedDate?.time ?: sentDate?.time,
        isUnread = runCatching { !isSet(Flags.Flag.SEEN) }.getOrDefault(false),
    )

    private fun session(protocol: String, oauth: Boolean) = Session.getInstance(
        Properties().apply {
            val prefix = "mail.$protocol"
            setProperty("$prefix.ssl.checkserveridentity", "true")
            setProperty("$prefix.connectiontimeout", "8000")
            setProperty("$prefix.timeout", "15000")
            setProperty("$prefix.writetimeout", "15000")
            setProperty("$prefix.auth", "true")
            if (protocol == "smtp") {
                setProperty("$prefix.starttls.enable", "true")
                setProperty("$prefix.starttls.required", "true")
            }
            if (oauth) setProperty("$prefix.auth.mechanisms", "XOAUTH2")
        },
    )
}
