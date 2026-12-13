package com.accounthub.app.ui.components

import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.export.ExportTarget
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class ImportGuide(
    val title: String,
    val summary: String,
    val steps: List<String>,
    val actionLabel: String? = null,
    val actionUrl: String? = null,
    val tips: String? = null,
)

internal fun ImportGuide.asText(): String =
    (listOf(title, summary) + steps.mapIndexed { index, step -> "${index + 1}. $step" } + listOfNotNull(tips, actionUrl))
        .joinToString("\n")

fun sanitizeAppPassword(raw: String): String =
    raw.filterNot(Char::isWhitespace)

fun extractTotpSecret(raw: String): String {
    val trimmed = raw.trim()
    val extracted = if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
        val query = trimmed.substringBefore('#').substringAfter('?', "")
        val secretParam = query.split('&')
            .firstOrNull { it.startsWith("secret=", ignoreCase = true) }
            ?.substringAfter('=')
        if (!secretParam.isNullOrBlank()) {
            runCatching { URLDecoder.decode(secretParam, StandardCharsets.UTF_8.name()) }
                .getOrDefault(secretParam)
        } else {
            ""
        }
    } else {
        trimmed
    }
    return extracted
        .filterNot { it.isWhitespace() || it == '-' }
        .uppercase(Locale.ROOT)
}

fun guideForPreset(
    preset: ProviderPreset?,
    authType: AuthType,
    billingProbe: BillingProbe,
): ImportGuide {
    val id = preset?.id.orEmpty()
    if (authType == AuthType.OAUTH2) {
        return if (id == "outlook") {
            ImportGuide(
                title = "Outlook / Microsoft 365（OAuth 2.0）",
                summary = "使用自有 Microsoft Entra 公开客户端完成 PKCE 授权，无需填写密码。",
                steps = listOf(
                    "打开 Microsoft Entra ID（应用注册）新建应用，平台选「移动和桌面应用程序」。",
                    "添加重定向 URI：com.accounthub.app:/oauth2redirect（注意单斜杠）。",
                    "在「API 权限」添加 IMAP.AccessAsUser.All 与 SMTP.Send。",
                    "复制「应用程序(客户端) ID」填入下方并保存，然后到「收件箱」点「OAuth 授权」。",
                ),
                actionLabel = "打开 Entra 应用注册",
                actionUrl = "https://portal.azure.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade",
                tips = "应用已内置 outlook.office365.com:993 与 smtp.office365.com:587（STARTTLS）。",
            )
        } else {
            ImportGuide(
                title = "${preset?.name ?: "邮箱"}（OAuth 2.0）",
                summary = "通过标准 OAuth 2.0 PKCE 授权，令牌加密保存在本地 Keystore。",
                steps = listOf(
                    "在对应云控制台创建 OAuth 桌面/移动客户端，配置回调 URI：com.accounthub.app:/oauth2redirect。",
                    "将 Client ID 填入下方并保存账号。",
                    "切换到「收件箱」页选中该邮箱，点击「OAuth 授权」完成浏览器登录。",
                ),
                tips = "若不想配置 Google Cloud，Gmail 推荐直接切回「应用密码 / 授权码」。",
            )
        }
    }

    if (authType == AuthType.IMAP_APP_PASSWORD || preset?.category == Category.EMAIL) {
        return when (id) {
            "gmail", "google_workspace" -> ImportGuide(
                title = if (id == "google_workspace") "Google Workspace 企业邮箱" else "Gmail 应用专用密码（免谷歌云）",
                summary = "无需创建 Google Cloud 项目，直接用 16 位应用专用密码连接 IMAP/SMTP。",
                steps = listOf(
                    "先在 Google 账号「安全性」中开启「两步验证」。",
                    "点击下方按钮进入「应用专用密码」页面，输入名称（如 账号中枢）生成 16 位密码。",
                    "直接粘贴到下方输入框（系统会自动去除中间空格），邮箱地址自动作为登录名。",
                ),
                actionLabel = "打开 Google 应用专用密码",
                actionUrl = "https://myaccount.google.com/apppasswords",
                tips = if (id == "google_workspace") {
                    "若无应用专用密码入口或 IMAP 被禁用，请联系管理员确认企业策略。不要填写普通密码或两步验证密钥。"
                } else {
                    "已内置 imap.gmail.com:993 与 smtp.gmail.com:465，并支持 IMAP QUOTA 查容量。"
                },
            )
            "qq" -> ImportGuide(
                title = "QQ 邮箱 / Foxmail 授权码",
                summary = "使用 16 位客户端授权码登录，不可填写 QQ 登录密码。",
                steps = listOf(
                    "登录网页版 QQ 邮箱 → 设置 → 账号。",
                    "找到「POP3/IMAP/SMTP/Exchange/CardDAV/CalDAV 服务」，开启 IMAP/SMTP 服务。",
                    "按提示短信验证后生成 16 位授权码并粘贴到下方。",
                ),
                actionLabel = "打开 QQ 邮箱网页版",
                actionUrl = "https://mail.qq.com/",
                tips = "已内置 imap.qq.com:993 与 smtp.qq.com:465，支持查询邮箱容量。",
            )
            "netease-163", "netease-126", "netease-enterprise" -> ImportGuide(
                title = "${preset?.name ?: "网易邮箱"} 客户端授权密码",
                summary = "应用已自动发送网易要求的 IMAP ID 握手声明，防服务器拦截。",
                steps = listOf(
                    "登录网易邮箱网页版 → 设置 → POP3/SMTP/IMAP。",
                    "开启「IMAP/SMTP 服务」，新增一个客户端授权密码。",
                    "将生成的授权密码粘贴到下方，邮箱地址填完整地址。",
                ),
                actionLabel = "打开网易邮箱",
                actionUrl = "https://mail.163.com/",
                tips = "若收件报 Unsafe Login，请确认授权密码未过期且邮箱地址无误。",
            )
            "icloud" -> ImportGuide(
                title = "iCloud 邮件 App 专用密码",
                summary = "需在 Apple Account 中生成一次性 App 专用密码。",
                steps = listOf(
                    "访问 account.apple.com → 登录与安全 → App 专用密码。",
                    "点击「生成 App 专用密码」并命名（如 账号中枢）。",
                    "复制密码粘贴到下方（支持直接粘贴带横杠/空格格式）。",
                ),
                actionLabel = "打开 Apple Account",
                actionUrl = "https://account.apple.com/",
                tips = "已内置 imap.mail.me.com:993 与 smtp.mail.me.com:587（STARTTLS）。",
            )
            "proton" -> ImportGuide(
                title = "Proton Mail（网页登录 + 2FA 辅助）",
                summary = "Proton Mail 移动端不开放标准 IMAP，采用独立网页入口 + TOTP 辅助。",
                steps = listOf(
                    "填写你的 Proton 邮箱标识以便台账管理。",
                    "（可选）在 Proton 账号安全设置开启 2FA 时，复制 Base32 密钥或 otpauth:// 链接粘贴到下方。",
                    "保存后可在卡片点击「验证码」随时复制 6 位 2FA 码。",
                ),
                actionLabel = "打开 Proton Mail",
                actionUrl = "https://mail.proton.me/",
            )
            else -> ImportGuide(
                title = "${preset?.name ?: "邮箱"} IMAP/SMTP 授权码",
                summary = "通过标准 TLS IMAP/SMTP 接入收件箱与发信功能。",
                steps = listOf(
                    "登录对应邮箱网页版，在「设置 → 客户端/IMAP/SMTP」中开启 IMAP 与 SMTP 服务。",
                    "生成客户端专用授权码/应用密码（不要填写网页主密码）。",
                    "填写完整邮箱地址与授权码并保存，到「收件箱」点「增量刷新」测试。",
                ),
                tips = "若登录用户名与邮箱地址不同，可展开下方「高级选项」单独覆盖用户名。",
            )
        }
    }

    // 订阅通道（CLIProxyAPI 反代）走自己的说明：三种登录流程的步骤完全不同。
    Channel.of(id)?.let { channel -> return channelGuide(channel) }

    if (authType == AuthType.WEB_TOTP) {
        val consoleUrl = preset?.consoleUrl?.takeIf { it.startsWith("https://") }
        return ImportGuide(
            title = "${preset?.name ?: "网页会员"}（台账 + 2FA 验证码）",
            summary = "低风控模式：不导出 Cookie、不静默抓包，支持订阅等级、手动记额度与 TOTP 验证码。",
            steps = listOf(
                "填写账号标识（如登录邮箱）并点选当前订阅等级。",
                "（可选）在平台安全设置开启 Authenticator 2FA 时，点「无法扫描/查看密钥」复制 Base32 密钥，或直接粘贴 otpauth:// 链接。",
                "保存后可在卡片上点击「验证码」生成 30 秒 6 位 2FA 码，或点「记额度」录入 5 小时/周余量。",
            ),
            actionLabel = consoleUrl?.let { "打开官方控制台" },
            actionUrl = consoleUrl,
            tips = "系统会自动去除 TOTP 密钥中的空格与短横线（标准 30 秒 6 位 SHA-1）。",
        )
    }

    if (billingProbe == BillingProbe.CUSTOM) {
        return ImportGuide(
            title = "自定义 JSON Pointer 查额",
            summary = "针对非标中转站或自建网关，按同源 GET 路径与 RFC 6901 JSON Pointer 读取余额/限额。",
            steps = listOf(
                "在上方填写合法的 HTTPS Base URL 与 API Key。",
                "展开「高级选项」→ 查额方式选「自定义 JSON Pointer」。",
                "填写根相对路径（如 /billing/wallet）与剩余量指针（如 /data/remaining）。",
                "按需填写币种（3 位大写如 USD/CNY）或限额指针（如 /data/limit，填重置时间指针时需同时填限额指针）。",
            ),
            tips = "仅请求配置的同源 HTTPS 主机且禁用重定向，保存后点「测活查额」即刻验证。",
        )
    }

    if (authType == AuthType.AUTO_DETECT || authType == AuthType.CUSTOM_API) {
        return ImportGuide(
            title = "${preset?.name ?: "中转站 / 聚合代理"}（自动探测）",
            summary = "自动探测 /v1/models 模型列表、OPTIONS 协议能力与 One API / New API / LiteLLM 账单接口。",
            steps = listOf(
                "填写中转站的 HTTPS Base URL（如 https://你的域名/v1，末尾斜杠会自动规范化）。",
                "粘贴该站点的 API Key / 令牌，保持「保存后自动探测余额与协议」开启。",
                "保存后查看卡片上的「探测到上游原生协议」提示，确认无误后点击「确认写入上游协议」。",
            ),
            tips = "若站点返回非标账单结构，可在高级选项切换「自定义 JSON Pointer」；若需防 HTTP 400 临时故障，可开启「HTTP 400 触发账号冷却」。",
        )
    }

    val consoleUrl = preset?.consoleUrl?.takeIf { it.startsWith("https://") }
    val probeTip = when (id) {
        "deepseek" -> "已支持 /user/balance 实时查余额（CNY/USD）。"
        "nanogpt" -> "已支持 /api/subscription/v1/usage 实时读取周/日 Token 与每日图像余量。"
        "siliconflow" -> "按地域域名自动识别 CNY（.cn）或 USD（.com / .ap.），支持 /v1/user/info 实时查余额。"
        else -> "已预填官方 HTTPS API 地址，保存后可直接测活发现模型或在高级选项接入 Pocket Relay。"
    }
    return ImportGuide(
        title = "${preset?.name ?: "API 平台"} API Key 导入",
        summary = "直接填入官方 API Key，凭证经 Android Keystore AES-256-GCM 加密隔离。",
        steps = listOf(
            "前往该平台开发者控制台创建或复制 API Key。",
            "将 API Key 粘贴到下方（系统已自动预填官方 Base URL）。",
            "保持「保存后自动探测余额与协议」开启，点击保存即可自动校验与查额。",
        ),
        actionLabel = consoleUrl?.let { "打开平台控制台" },
        actionUrl = consoleUrl,
        tips = probeTip,
    )
}

fun guideForExportTarget(target: ExportTarget): ImportGuide = when (target) {
    ExportTarget.WORKBUDDY -> ImportGuide(
        title = "WorkBuddy 导入步骤",
        summary = "导出标准 JSON 数组格式，仅引用环境变量 POCKET_RELAY_TOKEN。",
        steps = listOf(
            "开启上方 Pocket Relay 开关，点击「本地自检」确认 /health 与 /v1/models 返回 200。",
            "点击「复制令牌」，在桌面终端或系统环境变量中设置 export POCKET_RELAY_TOKEN=\"你的令牌\"。",
            "点击「保存文件」导出 models.json，放到 ~/.workbuddy-ai/models.json 后重启 WorkBuddy。",
        ),
        tips = "如客户端版本路径有差异，请以当前 WorkBuddy 桌面端设置页显示路径为准。",
    )
    ExportTarget.CODEBUDDY -> ImportGuide(
        title = "CodeBuddy 导入步骤",
        summary = "导出 {\"models\": [...]} 对象结构，兼容腾讯云代码助手。",
        steps = listOf(
            "开启 Pocket Relay 并点击「本地自检」确认网关可达。",
            "复制网关令牌并配置环境变量 POCKET_RELAY_TOKEN。",
            "点击「保存文件」导出 models.json，覆盖至 ~/.codebuddy/models.json 即可选用本地模型。",
        ),
    )
    ExportTarget.OPENCODE -> ImportGuide(
        title = "OpenCode v1 导入步骤",
        summary = "导出 OpenCode v1 标准 opencode.jsonc，使用 {env:POCKET_RELAY_TOKEN} 占位符。",
        steps = listOf(
            "开启 Pocket Relay 并确认本地自检通过。",
            "复制网关令牌并执行 export POCKET_RELAY_TOKEN=\"你的令牌\"。",
            "点击「保存文件」将 opencode.jsonc 放入项目根目录或 ~/.config/opencode/opencode.jsonc。",
        ),
    )
    ExportTarget.CLAUDE_CODE -> ImportGuide(
        title = "Claude Code 导入步骤",
        summary = "通过 Shell 环境变量将 Claude Code 指向本地 Pocket Relay（/v1/messages 直通或转码）。",
        steps = listOf(
            "开启 Pocket Relay，确保至少有一个账号勾选了 Messages 入站协议。",
            "点击「复制令牌」后先在终端执行 export POCKET_RELAY_TOKEN=\"你的令牌\"。",
            "点击「保存文件」导出 pocket-relay.env.sh，执行 source pocket-relay.env.sh 后启动 claude。",
        ),
    )
}

fun allImportGuideSections(): List<ImportGuide> = listOf(
    ImportGuide(
        title = "手机上从哪里开始",
        summary = "先按用途选账号，再决定是否开放给第三方应用。",
        steps = listOf(
            "收邮件：打开「收件箱」，点「批量导入邮箱」或手动添加账号，再按服务商完成授权。",
            "使用模型：在「账号池」添加平台。用订阅时展开「订阅通道」；有官方 API Key 时选 API 平台或自定义 API。",
            "给第三方应用用：先验证通道或读取模型，再启动「反代网关」。按「第三方应用接入」配置本机地址。",
        ),
    ),
    ImportGuide(
        title = "批量导入邮箱",
        summary = "支持粘贴、TXT、CSV、TSV 和 JSON 地址列表。可指定邮箱列并保存本地模板。",
        steps = listOf(
            "粘贴或选文件后预览。点「列与服务商」选择邮箱列，企业域名可指定 Google Workspace。同组应用前检查列顺序，忽略密码与两步验证密钥。",
            "自定义域名可点「配置域名」，手动选择服务商或填写 IMAP、SMTP 主机和端口。可选的 MX 查询仅发送域名，核对后再应用。",
            "重复地址默认跳过。映射了名称、分组或备注时，可逐条确认更新资料，保留原有凭证。",
            "在邮箱工具箱选择「邮箱诊断」，可检查收件和 SMTP 登录，不会发出邮件。",
            "Outlook / Hotmail 四段格式为 邮箱----密码列----Client ID----刷新令牌。密码列会被忽略，令牌要与 Client ID 匹配。",
            "点「确认导入」。仅填地址的账号可先保存，再从导入结果选择「配置授权」。四段账号通过 Microsoft 验证后会尝试收件。",
            "失败的行可单独「重试」，或者选择「只添加地址」后重新授权。仅添加地址后仍需在账号编辑页配置授权。",
        ),
    ),
    ImportGuide(
        title = "邮箱授权码",
        summary = "适用于 Gmail、QQ/Foxmail、网易 163/126/企业邮、阿里/腾讯企业邮、189、新浪、iCloud、Yahoo。",
        steps = listOf(
            "Gmail：开启两步验证 → 访问 myaccount.google.com/apppasswords 生成 16 位应用专用密码。",
            "QQ / 网易：网页版设置 → POP3/IMAP/SMTP → 开启 IMAP 并生成授权码（网易已自动内置 IMAP ID 握手）。",
            "iCloud：account.apple.com → 登录与安全 → App 专用密码（已内置 STARTTLS 587）。",
            "在「添加账号」填邮箱地址（自动同步为登录名）与授权码，粘贴时自动去除空格。",
        ),
    ),
    ImportGuide(
        title = "邮箱 OAuth 授权",
        summary = "适用于 Outlook / Microsoft 365 及可选自建 Google Cloud 的 Gmail。",
        steps = listOf(
            "在 Microsoft Entra ID 或 Google Cloud 注册移动/桌面公开客户端。",
            "配置重定向 URI：com.accounthub.app:/oauth2redirect（单斜杠）。",
            "添加账号时填入 Client ID，保存后进入「收件箱」点击「OAuth 授权」完成登录。",
        ),
    ),
    ImportGuide(
        title = "网页会员与 2FA",
        summary = "适用于 Google Antigravity、ChatGPT/Codex、Claude/Claude Code、TRAE、Qoder、Kiro、Cursor、Proton Mail 等。",
        steps = listOf(
            "选择平台并填账号标识 + 订阅等级芯片，无需填写 API 参数。",
            "可选：开启平台 2FA 时复制 Base32 密钥或完整 otpauth:// 链接粘贴，自动清洗空格与横杠。",
            "卡片上可直接点「验证码」复制 6 位动态码，点「记额度」追踪 5 小时/周周期余量。",
        ),
    ),
    ImportGuide(
        title = "官方 API Key 与模型列表",
        summary = "已内置 40+ 官方 HTTPS Base URL 与实时查额适配。",
        steps = listOf(
            "选择平台预设 → 填写账号名与官方 API Key（自动识别密钥前缀特征）。",
            "点击「读取模型」，选中模型或手填上游模型 ID，然后保存。支持的模型由服务商返回。",
            "按需开启「保存后自动探测余额与协议」。探测结果因平台而异，可返回余额、模型列表或额度窗口。",
            "有货币余额的账号可在卡片点「余额折算」按 Models.dev 公开费率估算可用 Token。",
        ),
    ),
    ImportGuide(
        title = "自定义 HTTPS 上游与查额",
        summary = "适用于 One API、New API、Veloera、LiteLLM Proxy 及任意自建 HTTPS 网关。",
        steps = listOf(
            "填入 HTTPS Base URL（如 https://你的域名/v1）与 API Key，自动探测模型、协议与账单接口。",
            "测活后卡片展示 routeEvidence，确认后一键写入 upstreamRoutes。",
            "非标账单接口可在高级选项选「自定义 JSON Pointer」，填根相对路径（如 /billing/wallet）与剩余量指针（如 /data/remaining），并至少填币种（USD/CNY）或限额指针。",
        ),
    ),
    ImportGuide(
        title = "订阅登录、读取模型与验证",
        summary = "从平台选择的「订阅通道」分组进入。",
        steps = listOf(
            "填写账号名称，按通道指引完成浏览器授权、设备码授权或填写供应商正式签发的凭证。如果有区域设置，按账号所属区域选择。",
            "点「读取模型」。若通道未提供可读取的列表，可填供应商确认可用的模型 ID 并点「使用」。",
            "点「验证调用」。开启「加入本地反代网关」并保存；在「模型别名」可填写 alias=real-model，左侧供第三方应用填写。",
            "验证失败时复制错误提示，到「错误提示」找对应处理方法。登录已过期时须重新授权。",
        ),
    ),
    ImportGuide(
        title = "第三方应用接入",
        summary = "通过同一部手机上的 OpenAI 兼容接口使用已接入的模型。",
        steps = listOf(
            "在账号编辑的「高级选项」开启「加入本地反代网关」，入站协议选「Chat」（Chat Completions），保存模型及别名。",
            "在「反代网关」打开服务，点「本地自检」。确认 /health 和 /v1/models 都通过检查，模型列表包含要用的别名。",
            "在第三方应用添加 OpenAI 兼容供应商。Base URL 填 http://127.0.0.1:18765/v1；如果改过网关端口，填实际端口。",
            "API Key 填「反代网关 → 复制令牌」取得的本地令牌。模型填 /v1/models 里的 ID，再发一条简短消息。",
            "请求失败时，在「反代网关 → 最近转发日志」查看模型与状态码。127.0.0.1 只指向运行应用的这部手机。",
        ),
    ),
) + Channel.entries.map(::channelGuide)

/** 订阅通道的操作步骤。 */
fun channelGuide(channel: Channel): ImportGuide = when (channel) {
    Channel.CODEX -> ImportGuide(
        title = "ChatGPT / Codex 订阅直连",
        summary = "使用自己的 ChatGPT 账号，按 App 提示完成浏览器授权。",
        steps = listOf(
            "填写账号名称，然后点「开始登录」。",
            "点「打开授权页」，用你的 ChatGPT 账号登录并同意授权。",
            "浏览器最后会跳到 http://localhost:1455/auth/callback?code=... 这个页面打不开是正常的。",
            "把地址栏里整条地址复制，粘回「完整回调地址」框，点「完成」。",
        ),
        actionLabel = "打开 ChatGPT",
        actionUrl = "https://chatgpt.com/",
        tips = "上游只吃 Responses 协议，网关会自动把 chat/messages 请求转过去。授权页出现「选择组织」时选个人空间。",
    )

    Channel.COPILOT -> ImportGuide(
        title = "GitHub Copilot 订阅直连",
        summary = "走 GitHub 官方 device flow，再用 GitHub token 换 Copilot 短期会话 token。",
        steps = listOf(
            "填写账号名称，然后点「开始登录」，界面会显示一个 8 位代码。",
            "点「打开授权页」跳到 github.com/login/device，输入那个代码。",
            "在 GitHub 页面点 Authorize，App 会自动轮询并完成登录。",
            "Copilot 会话到期时，App 会尝试刷新。授权被撤销时需要重新登录。",
        ),
        actionLabel = "打开 GitHub 授权页",
        actionUrl = "https://github.com/login/device",
        tips = "如果账号属于组织且开启了 SSO，需要先在 GitHub 上为该组织批准这个 OAuth App，否则拿不到 Copilot 会话。",
    )

    Channel.KIMI -> ImportGuide(
        title = "Kimi Code 订阅直连",
        summary = "浏览器完成设备码授权后，回到 App 等待登录结果。",
        steps = listOf(
            "填写账号名称，然后点「开始登录」，界面会显示一个用户码。",
            "点「打开授权页」，在 Kimi 页面输入该用户码并确认。",
            "App 自动轮询，授权成功后直接可用。",
        ),
        actionLabel = "打开 Kimi 授权页",
        actionUrl = "https://auth.kimi.com/",
        tips = "授权完成后回到账号页设置模型，点「验证调用」。",
    )

    Channel.GROK -> ImportGuide(
        title = "Grok (xAI) 订阅直连",
        summary = "用自己的 xAI 账号完成设备码授权。",
        steps = listOf(
            "填写账号名称，点「开始登录」，记下 App 显示的用户码。",
            "点「打开授权页」，登录 xAI，按浏览器提示输入用户码并授权。",
            "回到 App 等待验证，设置模型后点「验证调用」。",
        ),
        actionLabel = "打开 xAI",
        actionUrl = "https://grok.com/",
        tips = "HTTP 426 表示服务端要求更新客户端。可检查账号中枢是否有新版。",
    )

    Channel.WORKBUDDY -> ImportGuide(
        title = "WorkBuddy 订阅",
        summary = "此通道使用服务商授权的凭证，账号区域要与凭证一致。",
        steps = listOf(
            "保存账号并选择所属区域，再点「开始登录」。",
            "若服务商为你的账号提供了允许接入的凭证，按提示填写并点「保存并验证」。",
            "只有官方 API Key 时，改选服务商的 API 入口或「自定义 API」，填写服务商提供的 HTTPS 地址。",
        ),
        actionLabel = "打开 WorkBuddy 官网",
        actionUrl = "https://www.codebuddy.cn/",
    )
    Channel.TRAE -> ImportGuide(
        title = "TRAE 订阅",
        summary = "此通道需要服务商授权的通道凭证。",
        steps = listOf(
            "保存账号，选择实际所属区域。",
            "点「开始登录」，填入服务商允许用于该接入方式的凭证，点「保存并验证」。",
            "如果供应商提供的是标准 API 地址和 API Key，请选择「自定义 API」。",
        ),
        actionLabel = "打开 TRAE",
        actionUrl = "https://www.trae.ai/",
    )
    Channel.QODER -> ImportGuide(
        title = "Qoder 订阅",
        summary = "在手机浏览器登录后回到 App，读取模型并验证调用。",
        steps = listOf(
            "选择 Qoder，按账号所属区域选「默认区」或「国内区」。",
            "点「开始登录 → 打开授权页」，在浏览器完成授权后返回 App 等待。",
            "点「读取模型」，选模型或填入已知模型 ID，然后点「验证调用」。",
            "如果看到 105 / Login expired，点「重新登录」并重新验证。若仍失败，复制完整错误、所选区域及模型 ID。",
        ),
        actionLabel = "打开 Qoder",
        actionUrl = "https://qoder.com/",
    )
}

internal fun errorGuideSections(): List<ImportGuide> = listOf(
    ImportGuide(
        title = "订阅登录与授权",
        summary = "105 / Login expired、授权超时、Access Token 缺失",
        steps = listOf(
            "105 / Login expired：Qoder 已拒绝当前凭证。用该账号所属区域重新授权，再点「验证调用」。",
            "Access Token 缺失：网页登录后，App 还要拿到授权结果。回到原登录页面等待，设备码过期则重新发起。",
            "OAuth 回调打不开：如果页面确实跳到了该通道提示的 localhost 回调地址，复制完整地址回 App 的回调输入框。",
            "OAuth 拒绝、组织 SSO 或权限不足：确认用的是有权限的账号，并在服务商页面完成授权或组织审批。",
            "403：检查账号区域、订阅权限和所选模型。426：检查 App 是否需要更新。",
        ),
    ),
    ImportGuide(
        title = "邮箱导入与收件",
        summary = "格式不正确、重复、待授权、收件验证失败",
        steps = listOf(
            "邮箱地址或四段格式错误：每个邮箱独占一行，校对四个短横线、Client ID 和完整令牌，移除误粘贴的空白。",
            "已存在：从收件箱里编辑已有邮箱。粘贴重复条目会跳过。",
            "未识别服务商：用手动添加选择预设。Microsoft Client ID 缺失或格式错误：核对应用注册信息或只导入地址。",
            "Microsoft 授权已失效、权限不足或 Client ID 不匹配：重新授权并检查 IMAP 权限。",
            "已保存授权，收件验证失败：打开收件箱重试，并检查服务商的 IMAP 设置。应用密码账号要在邮箱设置开启 IMAP 并使用专用授权码。",
        ),
    ),
    ImportGuide(
        title = "模型列表与上游配置",
        summary = "读不到模型、401 / 403 / 404、模型 ID 不匹配",
        steps = listOf(
            "此通道未提供模型列表、列表为空或格式不支持：填入服务商确认可用的真实模型 ID，选「使用」再保存。",
            "读取模型返回 401 或 403：检查该账号的 API Key 或订阅登录、所属区域及模型权限。",
            "上游返回 404：核对上游 HTTPS 地址的路径，以及该服务是否提供模型列表。第三方应用连接本地网关时使用本机 HTTP 地址。",
            "第三方应用找不到模型：在「反代网关」做本地自检，使用实际列出的模型 ID。配置了别名时，第三方应用填左侧别名。",
        ),
    ),
    ImportGuide(
        title = "反代网关与 HTTP 状态",
        summary = "连不上网关、400 / 401 / 403 / 404 / 413 / 422 / 429 / 5xx",
        steps = listOf(
            "连接被拒绝或超时：先打开「反代网关」并做本地自检。确认第三方应用与网关在同一部手机，检查实际端口。长时间后台使用时检查系统后台限制。",
            "400：检查请求格式、模型 ID 和入站协议。413：缩短对话、减少附件或请求体。422：当前协议无法转换该请求，换用上游支持的入站方式。",
            "401 / Invalid local gateway token：重新复制本地网关令牌填到第三方应用。上游认证失败：回账号页重新登录或更新上游 API Key。",
            "403 / 404：检查上游权限、模型，以及本地地址是否误写成完整的聊天接口路径。",
            "429：检查上游额度与并发限制，等限流结束后重试。日志 499：第三方应用取消或断开了请求。",
            "502 / 503 / 504：查看最近转发日志。502 常见于上游连接或响应异常；503 先检查是否有已启用的账号匹配模型、协议和调度池；504 先检查上游网络或超时。",
            "Account credentials could not be decrypted：打开对应账号重新授权或更新凭证。若仍提示无法读取已有加密凭证，复制报错以便排查。",
        ),
    ),
    ImportGuide(
        title = "查额、2FA 与上报问题",
        summary = "账单字段不匹配、动态验证码错误、需要排查日志",
        steps = listOf(
            "查额失败：先确认 API Key 有账单读取权限。自定义查额还需要检查账单路径、JSON Pointer 和返回字段类型。",
            "2FA 验证失败：开启 Android 自动日期与时间，确认账号与密钥对应，等下一个验证码再试。",
            "仍失败时，从编辑账号复制验证结果或模型读取错误，并附上 App 版本、操作步骤、模型 ID、区域和反代日志里的 HTTP 状态码。发送前删去令牌、API Key、密码和完整回调地址。",
        ),
    ),
)
