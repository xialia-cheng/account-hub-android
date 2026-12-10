package com.accounthub.app.ui.components

import com.accounthub.app.domain.adapter.MonetaryBalance
import com.accounthub.app.domain.adapter.RouteEvidence
import com.accounthub.app.domain.export.ExportTarget
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.domain.model.GroupBy
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.ui.ThemePreference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

fun Category.displayLabel(): String = when (this) {
    Category.EMAIL -> "邮箱"
    Category.AI_CHAT -> "对话"
    Category.AI_CODE -> "编程"
    Category.API -> "API"
}

fun GroupBy.displayLabel(): String = when (this) {
    GroupBy.NONE -> "默认"
    GroupBy.TIER -> "等级"
    GroupBy.CUSTOM_GROUP -> "分组"
}

fun FontScale.displayLabel(): String = when (this) {
    FontScale.SMALL -> "小"
    FontScale.DEFAULT -> "默认"
    FontScale.LARGE -> "大"
}

fun FontScale.description(): String = when (this) {
    FontScale.SMALL -> "紧凑高密度，一屏展示更多账号卡片与完整邮箱"
    FontScale.DEFAULT -> "平衡可读性，确保平台、等级、额度与重置时间完整显示"
    FontScale.LARGE -> "舒适大字阅读，次要说明自然换行"
}

fun ThemePreference.displayLabel(): String = when (this) {
    ThemePreference.SYSTEM -> "跟随系统"
    ThemePreference.LIGHT -> "浅色"
    ThemePreference.DARK -> "深色"
}

fun AuthType.displayLabel(): String = when (this) {
    AuthType.IMAP_APP_PASSWORD -> "应用专用密码 / 授权码"
    AuthType.API_KEY -> "API Key"
    AuthType.OAUTH2 -> "OAuth 2.0"
    AuthType.WEB_TOTP -> "网页会员 + TOTP"
    AuthType.AUTO_DETECT -> "自动检测协议"
    AuthType.CUSTOM_API -> "自定义 API"
}

fun BillingProbe.displayLabel(): String = when (this) {
    BillingProbe.AUTO -> "自动探测"
    BillingProbe.ONEAPI -> "One API / New API"
    BillingProbe.LITELLM -> "LiteLLM"
    BillingProbe.DEEPSEEK -> "DeepSeek"
    BillingProbe.NANOGPT -> "NanoGPT"
    BillingProbe.SILICONFLOW -> "硅基流动"
    BillingProbe.LOCAL -> "本地台账 / 手动"
    BillingProbe.CUSTOM -> "自定义 JSON Pointer"
}

fun RelayRoute.displayLabel(): String = when (this) {
    RelayRoute.CHAT -> "Chat"
    RelayRoute.RESPONSES -> "Responses"
    RelayRoute.MESSAGES -> "Messages"
    RelayRoute.GEMINI -> "Gemini"
}

fun RouteEvidence.displayLabel(): String = when (this) {
    RouteEvidence.OPTIONS_ALLOW -> "OPTIONS Allow"
    RouteEvidence.GEMINI_MODEL_CAPABILITIES -> "Gemini 模型能力"
}

fun QuotaSource.displayLabel(): String = when (this) {
    QuotaSource.LIVE -> "实时"
    QuotaSource.ESTIMATED -> "估算"
}

fun ExportTarget.displayLabel(): String = when (this) {
    ExportTarget.WORKBUDDY -> "WorkBuddy"
    ExportTarget.CODEBUDDY -> "CodeBuddy"
    ExportTarget.OPENCODE -> "OpenCode"
    ExportTarget.CLAUDE_CODE -> "Claude Code"
}

fun ExportTarget.pathHint(): String = when (this) {
    ExportTarget.WORKBUDDY -> "桌面路径参考：~/.workbuddy-ai/models.json（数组结构）"
    ExportTarget.CODEBUDDY -> "桌面路径参考：~/.codebuddy/models.json（对象结构）"
    ExportTarget.OPENCODE -> "配置文件：opencode.jsonc（OpenCode v1）"
    ExportTarget.CLAUDE_CODE -> "终端环境变量：pocket-relay.env.sh"
}

fun formatTokenCount(tokens: Long): String {
    val value = abs(tokens)
    return when {
        value >= 1_000_000_000L -> String.format(Locale.US, "~%.2fB tok", tokens / 1_000_000_000.0)
        value >= 1_000_000L -> String.format(Locale.US, "~%.1fM tok", tokens / 1_000_000.0)
        value >= 1_000L -> String.format(Locale.US, "~%.1fK tok", tokens / 1_000.0)
        else -> "~$tokens tok"
    }
}

fun formatQuotaMetric(window: QuotaWindow): String {
    val tokens = window.estimatedTokensRemaining?.takeIf { it >= 0 && window.tokenEstimateEnabled }
    return if (tokens != null) {
        "${window.percent}% · ${formatTokenCount(tokens)}"
    } else {
        "${window.percent}%"
    }
}

fun formatResetTime(resetAtEpochMs: Long?, justReset: Boolean, nowMs: Long = System.currentTimeMillis()): String {
    if (resetAtEpochMs == null || resetAtEpochMs <= 0L) {
        return if (justReset) "刚刚重置" else "重置时间未知"
    }
    val diffMs = resetAtEpochMs - nowMs
    if (diffMs <= 0L) return "已到重置窗口"
    val totalMinutes = (diffMs / 60_000L).coerceAtLeast(1L)
    val days = totalMinutes / (60L * 24L)
    val hours = (totalMinutes % (60L * 24L)) / 60L
    val minutes = totalMinutes % 60L
    val prefix = if (justReset) "已重置 · " else ""
    return when {
        days > 0L -> "${prefix}${days}天${hours}小时后重置"
        hours > 0L -> "${prefix}${hours}小时${minutes}分后重置"
        else -> "${prefix}${minutes}分钟后重置"
    }
}

fun formatBalance(balance: MonetaryBalance): String {
    val code = balance.currency.uppercase(Locale.US)
    val symbol = when (code) {
        "USD" -> "$"
        "CNY", "RMB" -> "¥"
        "EUR" -> "€"
        "GBP" -> "£"
        else -> ""
    }
    return if (symbol.isNotEmpty()) {
        String.format(Locale.US, "%s%.2f %s", symbol, balance.amount, code)
    } else {
        String.format(Locale.US, "%.2f %s", balance.amount, code)
    }
}

fun formatKiB(kib: Long): String {
    val value = kib.coerceAtLeast(0L)
    return when {
        value >= 1024L * 1024L -> String.format(Locale.US, "%.2f GiB", value / (1024.0 * 1024.0))
        value >= 1024L -> String.format(Locale.US, "%.1f MiB", value / 1024.0)
        else -> "$value KiB"
    }
}

fun formatTimestamp(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "未知时间"
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
}

fun formatLogTime(epochMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(epochMs))
