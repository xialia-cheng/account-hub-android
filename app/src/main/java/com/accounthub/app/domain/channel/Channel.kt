package com.accounthub.app.domain.channel

import com.accounthub.app.domain.model.RelayRoute

/**
 * CLIProxyAPI 反代通道。
 *
 * 这些渠道的共同点：用户买的是「订阅」，官方只给自家客户端用，不发公开 API Key。
 * 通道凭据 = 官方客户端自己走的那套 OAuth 换来的 token，请求时把官方客户端的标识
 * 和身份头一并带上。
 *
 * 每个通道的三件事都集中在这里，避免散落到各处：
 *  1. [oauth] 官方客户端私有 OAuth 参数（client_id / 端点 / scope / redirect）
 *  2. [upstream] 上游真实端点
 *  3. [fingerprint] 官方客户端身份头与设备指纹
 */
enum class Channel(
    val presetId: String,
    val displayName: String,
    /** 该通道原生支持的上游协议；网关入站协议由 ProtocolTranslator 转换过来。 */
    val nativeRoutes: Set<RelayRoute>,
    val oauth: OAuthSpec,
    val upstream: UpstreamSpec,
    val fingerprint: Fingerprint,
    /** 订阅额度窗口，用于台账展示。 */
    val quotas: List<ChannelQuota> = emptyList(),
) {
    /** OpenAI Codex / ChatGPT 订阅。CLIProxyAPI 有该通道。 */
    CODEX(
        presetId = "chatgpt-codex",
        displayName = "ChatGPT / Codex",
        nativeRoutes = setOf(RelayRoute.RESPONSES),
        oauth = OAuthSpec.PkceLoopback(
            authorizationEndpoint = "https://auth.openai.com/oauth/authorize",
            tokenEndpoint = "https://auth.openai.com/oauth/token",
            clientId = "app_EMoamEEZ73f0CkXaXp7hrann",
            scopes = "openid email profile offline_access",
            redirectUri = "http://localhost:1455/auth/callback",
            // 官方 CLI 的简化流程标志，缺了会走完整授权页并多要一步 org 选择。
            extraAuthorizeParams = mapOf(
                "prompt" to "login",
                "id_token_add_organizations" to "true",
                "codex_cli_simplified_flow" to "true",
            ),
        ),
        upstream = UpstreamSpec(
            baseUrl = "https://chatgpt.com/backend-api/codex",
            responsePath = "/responses",
            // Codex 上游只吃 Responses 协议，会话内需要 stable session id。
            usesResponsesApi = true,
        ),
        fingerprint = Fingerprint(
            userAgent = "codex-tui/0.154.0 (Mac OS 26.5.2; arm64) iTerm.app/3.6.11 (codex-tui; 0.154.0)",
            headers = mapOf("Originator" to "codex-tui"),
        ),
        quotas = listOf(
            ChannelQuota("codex-5h", "Codex · 5小时额度", 18_000_000L),
            ChannelQuota("codex-week", "Codex · 周额度", 604_800_000L),
        ),
    ),

    /** GitHub Copilot 订阅。CLIProxyAPI 有该通道，走 GitHub device flow。 */
    COPILOT(
        presetId = "copilot",
        displayName = "GitHub Copilot",
        nativeRoutes = setOf(RelayRoute.CHAT),
        oauth = OAuthSpec.DeviceCode(
            deviceAuthorizationEndpoint = "https://github.com/login/device/code",
            tokenEndpoint = "https://github.com/login/oauth/access_token",
            clientId = "Iv1.b507a08c87ecfe98",
            scopes = "read:user",
        ),
        upstream = UpstreamSpec(
            baseUrl = "https://api.individual.githubcopilot.com",
            chatPath = "/chat/completions",
        ),
        fingerprint = Fingerprint(
            userAgent = "GitHubCopilotChat/0.35.0",
            headers = mapOf(
                "Editor-Version" to "vscode/1.104.1",
                "Editor-Plugin-Version" to "copilot-chat/0.35.0",
                "Copilot-Integration-Id" to "copilot-developer-cli",
                "X-Initiator" to "user",
            ),
        ),
        quotas = listOf(ChannelQuota("copilot-month", "Copilot · 月度额度", 2_592_000_000L)),
    ),

    /** Kimi Code 订阅。CLIProxyAPI 有该通道，走 device flow。 */
    KIMI(
        presetId = "kimi-code",
        displayName = "Kimi Code",
        nativeRoutes = setOf(RelayRoute.CHAT),
        oauth = OAuthSpec.DeviceCode(
            deviceAuthorizationEndpoint = "https://auth.kimi.com/api/oauth/device_authorization",
            tokenEndpoint = "https://auth.kimi.com/api/oauth/token",
            clientId = "17e5f671-d194-4dfb-9706-5516cb48c098",
            scopes = "",
        ),
        upstream = UpstreamSpec(
            baseUrl = "https://api.kimi.com/coding",
            chatPath = "/v1/chat/completions",
        ),
        fingerprint = Fingerprint(
            userAgent = "Kimi-CLI/1.0",
            // X-Msh-* 是 Kimi Code 客户端的设备指纹组，缺失会被判非官方客户端。
            headers = mapOf(
                "X-Msh-Platform" to "kimi-cli",
                "X-Msh-Version" to "1.0.0",
            ),
            // 这几个头需要按设备指纹动态生成，见 [Fingerprint.dynamicHeaders]。
            deviceHeaders = true,
        ),
        quotas = listOf(ChannelQuota("kimi-month", "Kimi Code · 月度额度", 2_592_000_000L)),
    ),

    /** xAI Grok 订阅。CLIProxyAPI 有该通道。 */
    GROK(
        presetId = "grok",
        displayName = "Grok (xAI)",
        nativeRoutes = setOf(RelayRoute.CHAT),
        // xAI 的授权端点不接受回环 redirect_uri（实测报 "redirect_uri does not match
        // any registered URI"），官方 CLI 走的是 OIDC 设备码，这里照抄。
        oauth = OAuthSpec.DeviceCode(
            deviceAuthorizationEndpoint = "https://auth.x.ai/oauth2/device/code",
            tokenEndpoint = "https://auth.x.ai/oauth2/token",
            clientId = "b1a00492-073a-47ea-816f-4c329264a828",
            scopes = "openid profile email offline_access grok-cli:access api:access",
        ),
        upstream = UpstreamSpec(
            baseUrl = "https://cli-chat-proxy.grok.com/v1",
            chatPath = "/chat/completions",
        ),
        fingerprint = Fingerprint(
            userAgent = "xai-grok-workspace/1.0.13",
            // xAI 用一个三件套头组把请求认成 grok-shell；版本低于 1.0.13 会被 426 拒绝。
            headers = mapOf(
                "X-XAI-Token-Auth" to "xai-grok-cli",
                "x-grok-client-version" to "1.0.13",
                "x-grok-client-identifier" to "grok-shell",
                "x-authenticateresponse" to "authenticate-response",
            ),
        ),
        quotas = listOf(ChannelQuota("grok-month", "Grok · 月度额度", 2_592_000_000L)),
    ),

    /**
     * 腾讯 WorkBuddy 订阅。
     *
     * 注意：CLIProxyAPI 本体**没有**这个通道，参数取自反代项目
     * workbuddy2api-panel / wb2api_android 的实测结论。
     */
    WORKBUDDY(
        presetId = "workbuddy",
        displayName = "WorkBuddy",
        nativeRoutes = setOf(RelayRoute.CHAT),
        oauth = OAuthSpec.ManualToken(
            // WorkBuddy 桌面端把登录态放在本地私有存储，没有可复用的公开 OAuth 客户端，
            // 因此走「从官方客户端取 token 再粘贴」的方式。
            tokenLabel = "WorkBuddy access token",
        ),
        upstream = UpstreamSpec(
            baseUrl = "https://copilot.tencent.com",
            chatPath = "/v2/chat/completions",
            // 国际区走另一套域名与路径，见 [regionBases]。
            regionBases = mapOf(
                "intl" to "https://www.workbuddy.ai",
            ),
            regionChatPaths = mapOf(
                "intl" to "/console/chat/completions",
            ),
        ),
        fingerprint = Fingerprint(
            // 官方桌面端 RestOperations 层 UA 形状：WorkBuddy/<v> <platform>/<v> CLI/<v>
            userAgent = "WorkBuddy/5.5.4 WorkBuddy/5.5.4 CLI/2.137.1",
            headers = mapOf(
                "X-IDE-Version" to "5.5.4",
            ),
            originReferer = "https://www.codebuddy.cn",
            originRefererByRegion = mapOf("intl" to "https://www.workbuddy.ai"),
        ),
        quotas = listOf(ChannelQuota("wb-month", "WorkBuddy · 月度额度", 2_592_000_000L)),
    ),

    /**
     * TRAE 订阅。
     *
     * CLIProxyAPI 本体没有该通道，参数取自 trae2api-hub 的实测结论。
     */
    TRAE(
        presetId = "trae",
        displayName = "TRAE",
        nativeRoutes = setOf(RelayRoute.CHAT),
        oauth = OAuthSpec.ManualToken(tokenLabel = "TRAE access token"),
        upstream = UpstreamSpec(
            baseUrl = "https://trae-api-cn.mchost.guru",
            chatPath = "/api/ide/v1/llm_raw_chat",
            modelsPath = "/api/ide/v1/model_list",
            regionBases = mapOf(
                "intl" to "https://core-normal.traeapi.us",
            ),
        ),
        fingerprint = Fingerprint(
            userAgent = "Trae CN/3.4.3",
            headers = mapOf(
                "X-App-Id" to "6eefa01c-1036-4c7e-9ca5-d891f63bfcd8",
                "x-plugin-channel" to "icube-ai",
                "x-ide-version-code" to "20260212",
            ),
            // TRAE 的 Authorization 不是 Bearer，而是 Cloud-IDE-JWT。
            authorizationScheme = "Cloud-IDE-JWT",
            // 还要把同一个 token 再放进 x-ide-token，两个头缺一不可。
            duplicatedTokenHeader = "x-ide-token",
            deviceHeaders = true,
            originReferer = "https://www.trae.ai",
            uaByRegion = mapOf("intl" to "Trae/3.4.3"),
        ),
        quotas = listOf(ChannelQuota("trae-month", "TRAE · 月度额度", 2_592_000_000L)),
    ),

    /**
     * Qoder 订阅。
     *
     * CLIProxyAPI 本体没有该通道，参数取自 qoder2api 的实测结论。
     */
    QODER(
        presetId = "qoder",
        displayName = "Qoder",
        nativeRoutes = setOf(RelayRoute.CHAT),
        oauth = OAuthSpec.PkcePoll(
            deviceLoginUrl = "https://qoder.com/device/selectAccounts",
            pollEndpoint = "https://openapi.qoder.sh/api/v1/deviceToken/poll",
            clientId = "e883ade2-e6e3-4d6d-adf7-f92ceff5fdcb",
            regionEndpoints = mapOf(
                "cn" to PollEndpoints(
                    deviceLoginUrl = "https://qoder.com.cn/device/selectAccounts",
                    pollEndpoint = "https://openapi.qoder.com.cn/api/v1/deviceToken/poll",
                ),
            ),
        ),
        upstream = UpstreamSpec(
            baseUrl = "https://api1.qoder.sh",
            chatPath = "/algo/api/v2/service/pro/sse/agent_chat_generation",
            modelsPath = "/algo/api/v2/model/list",
            regionBases = mapOf(
                "cn" to "https://gateway.qoder.com.cn",
            ),
        ),
        fingerprint = Fingerprint(
            userAgent = "Qoder/1.0.0",
            headers = mapOf("X-Requested-With" to "XMLHttpRequest"),
        ),
        quotas = listOf(ChannelQuota("qoder-day", "Qoder · 日额度", 86_400_000L)),
    ),
    ;

    val usesResponsesApi: Boolean get() = upstream.usesResponsesApi

    companion object {
        fun of(presetId: String): Channel? = entries.firstOrNull { it.presetId == presetId }
    }
}

/** 订阅额度窗口描述。 */
data class ChannelQuota(val id: String, val label: String, val periodMs: Long)

/**
 * 官方客户端私有 OAuth 参数。
 *
 * 三种形态对应手机端三种可行的登录路径：
 *  - [PkceLoopback]：浏览器授权 + PKCE，回调结算成 `code` 手工粘回（手机上没有 localhost 服务）
 *  - [DeviceCode]：设备码，用户在任意设备输 user_code，App 轮询拿 token
 *  - [ManualToken]：厂商没提供可用 OAuth，只能从官方客户端取 token
 */
sealed interface OAuthSpec {
    data class PkceLoopback(
        val authorizationEndpoint: String,
        val tokenEndpoint: String,
        val clientId: String,
        val scopes: String,
        val redirectUri: String,
        val extraAuthorizeParams: Map<String, String> = emptyMap(),
    ) : OAuthSpec

    data class DeviceCode(
        val deviceAuthorizationEndpoint: String,
        val tokenEndpoint: String,
        val clientId: String,
        val scopes: String,
        /** 有些厂商把「取设备码」和「换 token」合并成同一个轮询端点。 */
        val pollOnly: Boolean = false,
    ) : OAuthSpec

    data class ManualToken(val tokenLabel: String) : OAuthSpec

    /**
     * 浏览器授权页 + PKCE，但没有本机回调：用户在网页里登录后，客户端拿
     * nonce/verifier **轮询**同一个端点取 token（qoder2api 就是这套）。
     *
     * 与 [DeviceCode] 的区别：不发设备码请求，用户码由网页自己产生；轮询用 GET，
     * 未授权返回 404 而不是 `authorization_pending`。
     */
    data class PkcePoll(
        val deviceLoginUrl: String,
        val pollEndpoint: String,
        val clientId: String,
        val regionEndpoints: Map<String, PollEndpoints> = emptyMap(),
    ) : OAuthSpec {
        fun endpoints(region: String?): PollEndpoints =
            regionEndpoints[region] ?: PollEndpoints(deviceLoginUrl, pollEndpoint)
    }
}

data class PollEndpoints(val deviceLoginUrl: String, val pollEndpoint: String)

/** 上游真实端点。 */
data class UpstreamSpec(
    val baseUrl: String,
    val chatPath: String = "/v1/chat/completions",
    val responsePath: String = "/v1/responses",
    val modelsPath: String? = null,
    /** 部分通道分国内 / 国际两个区，账号可切换。 */
    val regionBases: Map<String, String> = emptyMap(),
    val regionChatPaths: Map<String, String> = emptyMap(),
    val usesResponsesApi: Boolean = false,
) {
    fun base(region: String?): String =
        region?.let { regionBases[it] } ?: baseUrl

    fun chat(region: String?): String =
        region?.let { regionChatPaths[it] } ?: chatPath
}

/**
 * 官方客户端身份头与设备指纹。
 *
 * 这是绕过「个人订阅仅限官方客户端使用」的核心：上游按 UA + 专属头判断请求是否
 * 来自官方客户端，这里逐项对齐官方客户端的真实取值。
 */
data class Fingerprint(
    val userAgent: String,
    /** 官方客户端固定携带的专属头。 */
    val headers: Map<String, String> = emptyMap(),
    /** 是否补 X-Msh-* / X-Device-* 这类按设备派生的头。 */
    val deviceHeaders: Boolean = false,
    /** 认证方案；TRAE 用的是非 Bearer 的 Cloud-IDE-JWT。 */
    val authorizationScheme: String = "Bearer",
    /** 同一 token 需要再放一份到这个头（TRAE 的 x-ide-token）。 */
    val duplicatedTokenHeader: String? = null,
    val originReferer: String? = null,
    val originRefererByRegion: Map<String, String> = emptyMap(),
    val uaByRegion: Map<String, String> = emptyMap(),
) {
    fun userAgentFor(region: String?): String =
        region?.let { uaByRegion[it] } ?: userAgent

    fun originRefererFor(region: String?): String? =
        region?.let { originRefererByRegion[it] } ?: originReferer
}
