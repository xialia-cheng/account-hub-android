package com.accounthub.app.domain.adapter

import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.domain.model.Credentials
import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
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
)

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
private val HTTPS_URL_REGEX = Regex("https://[^\\s\"'<>()\\]]+", RegexOption.IGNORE_CASE)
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
    val source = buildString {
        if (!htmlBody.isNullOrBlank()) append(htmlBody).append('\n')
        append(plainText)
    }
    val urls = HTTPS_URL_REGEX.findAll(source)
        .map { it.value.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'') }
        .map { it.replace("&amp;", "&") }
        .distinct()
        .toList()
    return urls.firstOrNull { url ->
        val lower = url.lowercase()
        ACTION_LINK_KEYWORDS.any { it in lower } && IGNORED_LINK_KEYWORDS.none { it in lower }
    }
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
                val messages = if (freshCursor == null) {
                    val count = folder.messageCount
                    if (count == 0) emptyArray() else folder.getMessages(maxOf(1, count - limit + 1), count)
                } else {
                    val end = folder.uidNext - 1
                    if (end <= freshCursor.uid) emptyArray() else folder.getMessagesByUID(freshCursor.uid + 1, end)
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
                    .map { message -> folder.getUID(message) to message }
                    .filter { (uid, _) -> uid > (freshCursor?.uid ?: 0) }
                    .sortedBy { it.first }
                    .take(limit)
                    .map { (uid, message) -> message.toHeader(uid) }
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
                folder.expunge()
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

    suspend fun send(
        preset: MailPreset,
        credentials: Credentials,
        recipients: List<String>,
        subject: String,
        body: String,
        oauthAccessToken: String? = null,
    ) = runInterruptible(Dispatchers.IO) {
        require(recipients.isNotEmpty() && recipients.all { '\r' !in it && '\n' !in it })
        require('\r' !in subject && '\n' !in subject)
        val username = requireNotNull(credentials.username)
        val secret = requireNotNull(oauthAccessToken ?: credentials.password)
        val protocol = if (preset.smtpStartTls) "smtp" else "smtps"
        val session = session(protocol, oauthAccessToken != null)
        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(username, true))
            val addresses: Array<Address> = recipients.map { InternetAddress(it, true) }.toTypedArray()
            setRecipients(Message.RecipientType.TO, addresses)
            setSubject(subject, "UTF-8")
            setText(body, "UTF-8")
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
                part.isMimeType("multipart/*") -> {
                    val multipart = runCatching { part.content as? Multipart }.getOrNull() ?: return
                    for (idx in 0 until multipart.count) {
                        collect(multipart.getBodyPart(idx), depth + 1)
                    }
                }
                part.isMimeType("message/rfc822") -> {
                    val nested = runCatching { part.content as? Part }.getOrNull() ?: return
                    collect(nested, depth + 1)
                }
                !isAttachment && part.isMimeType("text/plain") && fileName.isNullOrBlank() -> {
                    val text = extractTextContent(part)
                    if (text.isNotBlank()) {
                        if (plainBuilder.isNotEmpty()) plainBuilder.append("\n\n")
                        plainBuilder.append(text)
                    }
                }
                !isAttachment && part.isMimeType("text/html") && fileName.isNullOrBlank() -> {
                    val html = extractTextContent(part)
                    if (html.isNotBlank()) {
                        if (htmlBuilder.isNotEmpty()) htmlBuilder.append("\n")
                        htmlBuilder.append(html)
                    }
                }
                !contentId.isNullOrBlank() && part.isMimeType("image/*") -> {
                    val mime = part.contentType.substringBefore(';').trim().lowercase()
                    val bytes = readBoundedBytes(part.inputStream, MAX_INLINE_IMAGE_BYTES)
                    if (bytes != null && totalInlineBytes + bytes.size <= MAX_TOTAL_INLINE_BYTES) {
                        totalInlineBytes += bytes.size
                        val encoded = Base64.getEncoder().encodeToString(bytes)
                        inlineCidImages[contentId] = "data:$mime;base64,$encoded"
                    }
                }
                isAttachment || !fileName.isNullOrBlank() -> {
                    val mime = runCatching { part.contentType.substringBefore(';').trim() }.getOrDefault("application/octet-stream")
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
        when (val content = part.content) {
            is String -> content
            is InputStream -> content.bufferedReader(Charsets.UTF_8).use { it.readText() }
            else -> content?.toString().orEmpty()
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

    private fun resolveCidImages(html: String, cidMap: Map<String, String>): String {
        if (cidMap.isEmpty()) return html
        var resolved = html
        cidMap.forEach { (cid, dataUri) ->
            resolved = resolved.replace("cid:$cid", dataUri, ignoreCase = true)
        }
        return resolved
    }

    private fun <T> withStore(
        preset: MailPreset,
        credentials: Credentials,
        oauthAccessToken: String?,
        block: (IMAPStore) -> T,
    ): T {
        val username = requireNotNull(credentials.username)
        val secret = requireNotNull(oauthAccessToken ?: credentials.password)
        val store = session("imaps", oauthAccessToken != null).getStore("imaps") as IMAPStore
        return store.use {
            it.connect(preset.imapHost, preset.imapPort, username, secret)
            if (preset.imapId && it.hasCapability("ID")) {
                it.id(mapOf("name" to "Account Hub Android", "version" to "0.1.7"))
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
