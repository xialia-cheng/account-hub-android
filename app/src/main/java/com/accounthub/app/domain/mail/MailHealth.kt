package com.accounthub.app.domain.mail

import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Credentials

data class EffectiveMailConfig(
    val server: MailPreset?,
    val username: String?,
    val authorized: Boolean,
    val clientConfigured: Boolean,
    val unreadable: Boolean = false,
) {
    override fun toString() = "EffectiveMailConfig([redacted])"
}

internal fun resolveMail(type: AuthType, credentials: Credentials?, preset: MailPreset?): EffectiveMailConfig {
    val authorized = when (type) {
        AuthType.OAUTH2 -> !credentials?.oauthState.isNullOrBlank() || credentials?.importedOutlookSession != null
        AuthType.IMAP_APP_PASSWORD -> !credentials?.password.isNullOrBlank()
        else -> false
    }
    return EffectiveMailConfig(
        credentials?.customMail ?: preset,
        credentials?.username,
        authorized && !credentials?.username.isNullOrBlank(),
        !credentials?.oauthClientId.isNullOrBlank(),
        credentials == null,
    )
}

enum class MailStatus(val label: String) {
    CONFIGURE("待配置"),
    AUTHORIZE("待授权"),
    UNKNOWN("待验证"),
    CHECKING("验证中"),
    INBOX("收件正常"),
    READY("收发正常"),
    PARTIAL("部分可用"),
    EXPIRED("需重新授权"),
    ERROR("连接异常"),
    LOCKED("凭证读取失败"),
}

data class MailboxHealth(
    val received: Boolean? = null,
    val sent: Boolean? = null,
    val lastCheck: Long = 0L,
    val checking: Boolean = false,
    val rejected: Boolean = false,
    val inboxError: String? = null,
    val smtpError: String? = null,
) {
    fun status(config: EffectiveMailConfig): MailStatus = when {
        config.unreadable -> MailStatus.LOCKED
        config.server == null -> MailStatus.CONFIGURE
        !config.authorized -> MailStatus.AUTHORIZE
        checking -> MailStatus.CHECKING
        received == true && sent == true -> MailStatus.READY
        received == true && sent == false || sent == true && received == false -> MailStatus.PARTIAL
        rejected -> MailStatus.EXPIRED
        received == false || sent == false -> MailStatus.ERROR
        received == true -> MailStatus.INBOX
        else -> MailStatus.UNKNOWN
    }
}
