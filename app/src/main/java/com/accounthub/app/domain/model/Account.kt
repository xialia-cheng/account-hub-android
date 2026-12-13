package com.accounthub.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Category {
    @SerialName("email")
    EMAIL,

    @SerialName("ai_chat")
    AI_CHAT,

    @SerialName("ai_code")
    AI_CODE,

    @SerialName("api")
    API,
}

@Serializable
enum class AuthType {
    @SerialName("imap_app_password")
    IMAP_APP_PASSWORD,

    @SerialName("api_key")
    API_KEY,

    @SerialName("oauth2")
    OAUTH2,

    @SerialName("web_totp")
    WEB_TOTP,

    @SerialName("auto_detect")
    AUTO_DETECT,

    @SerialName("custom_api")
    CUSTOM_API,
}

@Serializable
enum class BillingProbe {
    @SerialName("auto")
    AUTO,

    @SerialName("oneapi")
    ONEAPI,

    @SerialName("litellm")
    LITELLM,

    @SerialName("deepseek")
    DEEPSEEK,

    @SerialName("nanogpt")
    NANOGPT,

    @SerialName("siliconflow")
    SILICONFLOW,

    @SerialName("local")
    LOCAL,

    @SerialName("custom")
    CUSTOM,
}

@Serializable
enum class RelayRoute(val path: String) {
    CHAT("/v1/chat/completions"),
    RESPONSES("/v1/responses"),
    MESSAGES("/v1/messages"),
    GEMINI("/v1beta"),
}

enum class GroupBy { NONE, TIER, CUSTOM_GROUP }

enum class FontScale { SMALL, DEFAULT, LARGE }

data class Account(
    val id: String,
    val presetId: String,
    val title: String,
    val category: Category,
    val authType: AuthType,
    val baseUrl: String = "",
    val planTier: String = "",
    val expiryDateEpochMs: Long? = null,
    val customNote: String = "",
    val customGroup: String = "",
    val popularityRank: Int = Int.MAX_VALUE,
    val lastCheckedAt: Long = 0,
    val createdAt: Long = 0,
    val lastUsedAt: Long = 0,
    val relayEnabled: Boolean = false,
    val poolIds: Set<String> = setOf("default"),
    val enabledRoutes: Set<RelayRoute> = emptySet(),
    val modelAliases: Map<String, String> = emptyMap(),
    val billingProbeType: BillingProbe = BillingProbe.AUTO,
    val concurrencyLimit: Int = 2,
    val http400TriggersCooldown: Boolean = false,
    val requestType: String = "standard",
    val quotas: List<QuotaWindow> = emptyList(),
    val upstreamRoutes: Set<RelayRoute> = emptySet(),
    val customBillingProbe: CustomBillingProbe? = null,
)

@Serializable
data class Credentials(
    val apiKey: String? = null,
    val username: String? = null,
    val password: String? = null,
    val oauthClientId: String? = null,
    // AppAuth AuthState includes access/refresh tokens and their expiry.
    val oauthState: String? = null,
    val totpSecret: String? = null,
    // 订阅通道（CLIProxyAPI 反代）专用字段。与上面几个公开 API 字段分开存放，
    // 避免「订阅 token」和「API Key」被 mergeCredentials 互相覆盖。
    /** 官方客户端 OAuth 换来的 access token。 */
    val channelAccessToken: String? = null,
    /** 用于自动续期；GitHub 通道下它是长期有效的 GitHub token。 */
    val channelRefreshToken: String? = null,
    /** access token 到期时间（毫秒），null 表示不过期或未知。 */
    val channelExpiresAt: Long? = null,
    /** 通道地域：null/cn 为默认区，intl 为国际区。 */
    val channelRegion: String? = null,
    /** 自定义域名邮箱 / 自建邮局的 IMAP/SMTP 协议参数（随 Credentials 加密 JSON 持久化）。 */
    val customMail: com.accounthub.app.data.preset.MailPreset? = null,
    val importedOutlookSession: ImportedOutlookSession? = null,
) {
    override fun toString(): String = "Credentials([redacted])"
}

@Serializable
data class ImportedOutlookSession(
    val refreshToken: String,
    val accessToken: String,
    val expiresAt: Long?,
) {
    override fun toString(): String = "ImportedOutlookSession([redacted])"
}

@Serializable
enum class QuotaSource { LIVE, ESTIMATED }

@Serializable
data class QuotaWindow(
    val label: String,
    val percent: Int,
    val estimatedTokensRemaining: Long? = null,
    val resetAtEpochMs: Long? = null,
    val lastObservedPercent: Int? = null,
    val justReset: Boolean = false,
    val confidenceSource: QuotaSource = QuotaSource.ESTIMATED,
    val tone: String = "primary",
    val periodMs: Long? = null,
    val tokensPerPercent: Double? = null,
    val id: String = label,
    val modelId: String? = null,
    val lastObservedAtEpochMs: Long? = null,
    val tokenEstimateEnabled: Boolean = true,
)

data class RelayLog(
    val traceId: String,
    val timestamp: Long,
    val route: String,
    val requestedAlias: String,
    val resolvedModel: String,
    val accountId: String,
    val latencyMs: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val statusCode: Int,
)
