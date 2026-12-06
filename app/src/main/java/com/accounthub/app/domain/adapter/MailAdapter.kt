package com.accounthub.app.domain.adapter

import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.domain.model.Credentials
import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.util.Properties
import javax.mail.Address
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeUtility

data class MailCursor(val uidValidity: Long, val uid: Long)
data class MailHeader(val uid: Long, val subject: String, val sender: String, val receivedAtEpochMs: Long?)
data class MailPage(val items: List<MailHeader>, val cursor: MailCursor)
data class MailCapacity(val usedKiB: Long, val limitKiB: Long)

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
                it.id(mapOf("name" to "Account Hub Android", "version" to "0.1.0"))
            }
            block(it)
        }
    }

    private fun Message.toHeader(uid: Long) = MailHeader(
        uid,
        decodeMimeText(subject.orEmpty()),
        from?.joinToString { decodeMimeText(it.toString()) }.orEmpty(),
        receivedDate?.time ?: sentDate?.time,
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
