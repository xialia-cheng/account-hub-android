package com.accounthub.app.domain.adapter

import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.ui.components.sanitizeAppPassword
import com.accounthub.app.util.awaitResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.UUID

enum class BulkImportAuthKind {
    IMAP_PASSWORD,
    OAUTH2_REFRESH_TOKEN,
}

data class BulkEmailEntry(
    val lineNumber: Int,
    val email: String,
    val domain: String,
    val presetId: String,
    val authKind: BulkImportAuthKind,
    val password: String? = null,
    val oauthClientId: String? = null,
    val oauthRefreshToken: String? = null,
    val customMail: MailPreset? = null,
    val note: String = "",
    val mxHint: String? = null,
    val forwardingOnly: Boolean = false,
)

data class BulkParseError(
    val lineNumber: Int,
    val rawLine: String,
    val reason: String,
)

data class BulkParseResult(
    val entries: List<BulkEmailEntry>,
    val errors: List<BulkParseError>,
    val duplicateInBatchCount: Int,
)

data class MxDetectionResult(
    val domain: String,
    val presetId: String,
    val customMail: MailPreset?,
    val mxHost: String?,
    val providerLabel: String,
    val forwardingOnly: Boolean = false,
)

data class BulkImportPlan(
    val itemsToSave: List<Pair<Account, Credentials>>,
    val createdCount: Int,
    val updatedCount: Int,
    val skippedDuplicateCount: Int,
)

object BulkEmailImporter {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    private val DOMAIN_TO_PRESET: Map<String, String> = mapOf(
        "gmail.com" to "gmail",
        "googlemail.com" to "gmail",
        "outlook.com" to "outlook",
        "hotmail.com" to "outlook",
        "live.com" to "outlook",
        "msn.com" to "outlook",
        "outlook.jp" to "outlook",
        "outlook.co.uk" to "outlook",
        "outlook.de" to "outlook",
        "outlook.fr" to "outlook",
        "hotmail.co.uk" to "outlook",
        "hotmail.fr" to "outlook",
        "qq.com" to "qq",
        "foxmail.com" to "qq",
        "vip.qq.com" to "qq",
        "163.com" to "netease-163",
        "vip.163.com" to "netease-163",
        "yeah.net" to "netease-163",
        "126.com" to "netease-126",
        "vip.126.com" to "netease-126",
        "aliyun.com" to "aliyun-mail",
        "189.cn" to "189-mail",
        "sina.com" to "sina-mail",
        "sina.cn" to "sina-mail",
        "icloud.com" to "icloud",
        "me.com" to "icloud",
        "mac.com" to "icloud",
        "yahoo.com" to "yahoo",
        "yahoo.co.jp" to "yahoo",
        "yahoo.co.uk" to "yahoo",
        "ymail.com" to "yahoo",
        "proton.me" to "proton",
        "protonmail.com" to "proton",
        "pm.me" to "proton",
    )

    fun presetIdForEmail(email: String): String {
        val domain = email.substringAfter('@', "").trim().lowercase()
        return DOMAIN_TO_PRESET[domain] ?: "custom-mail"
    }

    fun isKnownDomain(domain: String): Boolean = DOMAIN_TO_PRESET.containsKey(domain.trim().lowercase())

    fun parse(rawText: String): BulkParseResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return BulkParseResult(emptyList(), emptyList(), 0)
        if (trimmed.startsWith("[")) {
            return parseJsonArray(trimmed)
        }
        val lines = trimmed.lines()
        val firstNonBlank = lines.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (looksLikeCsvHeader(firstNonBlank)) {
            return parseCsvWithHeader(lines)
        }
        return parseDelimitedLines(lines)
    }

    private fun parseJsonArray(raw: String): BulkParseResult {
        val entries = mutableListOf<BulkEmailEntry>()
        val errors = mutableListOf<BulkParseError>()
        val seen = HashSet<String>()
        var dupes = 0
        val array = runCatching { appJson.parseToJsonElement(raw).jsonArray }.getOrElse { err ->
            return BulkParseResult(
                emptyList(),
                listOf(BulkParseError(1, raw.take(80), "JSON 格式无效：${err.message ?: "无法解析"}")),
                0,
            )
        }
        array.forEachIndexed { index, element ->
            val obj = element as? JsonObject ?: run {
                errors += BulkParseError(index + 1, element.toString().take(80), "JSON 数组元素必须是对象")
                return@forEachIndexed
            }
            val email = (obj.str("email") ?: obj.str("mail") ?: obj.str("username") ?: obj.str("account"))
                ?.trim()
                .orEmpty()
            if (!EMAIL_REGEX.matches(email)) {
                errors += BulkParseError(index + 1, email.ifBlank { obj.toString().take(60) }, "邮箱格式无效")
                return@forEachIndexed
            }
            val key = email.lowercase()
            if (!seen.add(key)) {
                dupes++
                return@forEachIndexed
            }
            val password = (obj.str("password") ?: obj.str("pass") ?: obj.str("auth_code"))
                ?.let(::sanitizeAppPassword)
                ?.ifBlank { null }
            val refreshToken = (obj.str("refresh_token") ?: obj.str("refreshToken"))?.trim()?.ifBlank { null }
            val clientId = (obj.str("client_id") ?: obj.str("clientId"))?.trim()?.ifBlank { null }
            val imapHost = (obj.str("imap_host") ?: obj.str("imapHost"))?.trim()?.ifBlank { null }
            val smtpHost = (obj.str("smtp_host") ?: obj.str("smtpHost"))?.trim()?.ifBlank { null }
            val imapPort = obj.int("imap_port") ?: obj.int("imapPort") ?: 993
            val smtpPort = obj.int("smtp_port") ?: obj.int("smtpPort") ?: 465
            val note = (obj.str("note") ?: obj.str("remark"))?.trim().orEmpty()
            val domain = email.substringAfter('@').lowercase()
            val presetId = obj.str("preset_id")?.trim()?.ifBlank { null } ?: presetIdForEmail(email)
            val customMail = imapHost?.let { host ->
                MailPreset(
                    imapHost = host,
                    smtpHost = smtpHost ?: host,
                    imapPort = imapPort.coerceIn(1, 65535),
                    smtpPort = smtpPort.coerceIn(1, 65535),
                    smtpStartTls = smtpPort == 587,
                )
            }
            val authKind = if (refreshToken != null && clientId != null) {
                BulkImportAuthKind.OAUTH2_REFRESH_TOKEN
            } else {
                BulkImportAuthKind.IMAP_PASSWORD
            }
            if (authKind == BulkImportAuthKind.IMAP_PASSWORD && password == null) {
                errors += BulkParseError(index + 1, email, "缺少密码/授权码或 OAuth refresh_token")
                return@forEachIndexed
            }
            entries += BulkEmailEntry(
                lineNumber = index + 1,
                email = email,
                domain = domain,
                presetId = presetId,
                authKind = authKind,
                password = password,
                oauthClientId = clientId,
                oauthRefreshToken = refreshToken,
                customMail = customMail,
                note = note,
            )
        }
        return BulkParseResult(entries, errors, dupes)
    }

    private fun looksLikeCsvHeader(line: String): Boolean {
        val lower = line.lowercase()
        return (',' in lower || '\t' in lower) &&
            (lower.startsWith("email") || lower.startsWith("mail") || lower.startsWith("邮箱")) &&
            ("password" in lower || "pass" in lower || "token" in lower || "密码" in lower || "授权码" in lower)
    }

    private fun parseCsvWithHeader(lines: List<String>): BulkParseResult {
        val nonEmpty = lines.mapIndexedNotNull { idx, raw ->
            val t = raw.trim()
            if (t.isEmpty() || t.startsWith("#")) null else (idx + 1) to t
        }
        if (nonEmpty.isEmpty()) return BulkParseResult(emptyList(), emptyList(), 0)
        val sep = if ('\t' in nonEmpty.first().second) '\t' else ','
        val headers = nonEmpty.first().second.split(sep).map { it.trim().lowercase().removeSurrounding("\"") }
        val emailIdx = headers.indexOfFirst { it in setOf("email", "mail", "username", "account", "邮箱") }
        val passIdx = headers.indexOfFirst { it in setOf("password", "pass", "auth_code", "密码", "授权码") }
        val clientIdx = headers.indexOfFirst { it in setOf("client_id", "clientid") }
        val refreshIdx = headers.indexOfFirst { it in setOf("refresh_token", "refreshtoken", "token") }
        val imapIdx = headers.indexOfFirst { it in setOf("imap_host", "imaphost", "imap") }
        val smtpIdx = headers.indexOfFirst { it in setOf("smtp_host", "smtphost", "smtp") }
        val noteIdx = headers.indexOfFirst { it in setOf("note", "remark", "备注") }

        val entries = mutableListOf<BulkEmailEntry>()
        val errors = mutableListOf<BulkParseError>()
        val seen = HashSet<String>()
        var dupes = 0
        nonEmpty.drop(1).forEach { (lineNo, raw) ->
            val cols = raw.split(sep).map { it.trim().removeSurrounding("\"") }
            val email = cols.getOrNull(emailIdx).orEmpty().trim()
            if (!EMAIL_REGEX.matches(email)) {
                errors += BulkParseError(lineNo, raw.take(80), "邮箱格式无效")
                return@forEach
            }
            if (!seen.add(email.lowercase())) {
                dupes++
                return@forEach
            }
            val password = passIdx.takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.let(::sanitizeAppPassword)?.ifBlank { null }
            val clientId = clientIdx.takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.trim()?.ifBlank { null }
            val refreshToken = refreshIdx.takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.trim()?.ifBlank { null }
            val imapHost = imapIdx.takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.trim()?.ifBlank { null }
            val smtpHost = smtpIdx.takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.trim()?.ifBlank { null }
            val note = noteIdx.takeIf { it >= 0 }?.let { cols.getOrNull(it) }?.trim().orEmpty()
            val authKind = if (refreshToken != null && clientId != null) {
                BulkImportAuthKind.OAUTH2_REFRESH_TOKEN
            } else {
                BulkImportAuthKind.IMAP_PASSWORD
            }
            if (authKind == BulkImportAuthKind.IMAP_PASSWORD && password == null) {
                errors += BulkParseError(lineNo, raw.take(80), "缺少密码或授权码")
                return@forEach
            }
            entries += BulkEmailEntry(
                lineNumber = lineNo,
                email = email,
                domain = email.substringAfter('@').lowercase(),
                presetId = presetIdForEmail(email),
                authKind = authKind,
                password = password,
                oauthClientId = clientId,
                oauthRefreshToken = refreshToken,
                customMail = imapHost?.let { MailPreset(imapHost = it, smtpHost = smtpHost ?: it) },
                note = note,
            )
        }
        return BulkParseResult(entries, errors, dupes)
    }

    private fun parseDelimitedLines(lines: List<String>): BulkParseResult {
        val entries = mutableListOf<BulkEmailEntry>()
        val errors = mutableListOf<BulkParseError>()
        val seen = HashSet<String>()
        var dupes = 0

        lines.forEachIndexed { idx, rawLine ->
            val lineNo = idx + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return@forEachIndexed
            val parts = splitLine(line)
            if (parts.size < 2) {
                errors += BulkParseError(lineNo, line.take(80), "至少需要「邮箱 + 分隔符 + 密码/令牌」")
                return@forEachIndexed
            }
            val email = parts[0].trim()
            if (!EMAIL_REGEX.matches(email)) {
                errors += BulkParseError(lineNo, line.take(80), "首列不是有效的邮箱地址")
                return@forEachIndexed
            }
            if (!seen.add(email.lowercase())) {
                dupes++
                return@forEachIndexed
            }
            val domain = email.substringAfter('@').lowercase()
            val presetId = presetIdForEmail(email)
            val entry = buildEntryFromParts(lineNo, email, domain, presetId, parts)
            if (entry == null) {
                errors += BulkParseError(lineNo, line.take(80), "缺少有效密码、授权码或 OAuth 令牌")
                return@forEachIndexed
            }
            entries += entry
        }
        return BulkParseResult(entries, errors, dupes)
    }

    private fun splitLine(line: String): List<String> = when {
        "----" in line -> line.split("----")
        '|' in line -> line.split('|')
        '\t' in line -> line.split('\t')
        ';' in line -> line.split(';')
        ',' in line -> line.split(',')
        ':' in line -> line.split(':')
        else -> line.split(Regex("\\s+"))
    }.map(String::trim)

    private fun buildEntryFromParts(
        lineNo: Int,
        email: String,
        domain: String,
        presetId: String,
        parts: List<String>,
    ): BulkEmailEntry? {
        val f1 = parts.getOrNull(1).orEmpty().trim()
        val f2 = parts.getOrNull(2).orEmpty().trim()
        val f3 = parts.getOrNull(3).orEmpty().trim()
        val f4 = parts.getOrNull(4).orEmpty().trim()

        // 常见 4 列 Outlook 批量格式：
        // 1) email----password----client_id----refresh_token
        // 2) email----password----refresh_token----client_id
        val f2Uuid = UUID_REGEX.matches(f2)
        val f3Uuid = UUID_REGEX.matches(f3)
        if (parts.size >= 4 && (f2Uuid || f3Uuid)) {
            val clientId = if (f2Uuid) f2 else f3
            val refreshToken = if (f2Uuid) f3 else f2
            if (refreshToken.isNotBlank()) {
                return BulkEmailEntry(
                    lineNumber = lineNo,
                    email = email,
                    domain = domain,
                    presetId = presetId,
                    authKind = BulkImportAuthKind.OAUTH2_REFRESH_TOKEN,
                    password = sanitizeAppPassword(f1).ifBlank { null },
                    oauthClientId = clientId,
                    oauthRefreshToken = refreshToken,
                    note = f4,
                )
            }
        }
        // 3 列 OAuth：email----refresh_token----client_id
        if (parts.size == 3 && f2Uuid && f1.length >= 20) {
            return BulkEmailEntry(
                lineNumber = lineNo,
                email = email,
                domain = domain,
                presetId = presetId,
                authKind = BulkImportAuthKind.OAUTH2_REFRESH_TOKEN,
                oauthClientId = f2,
                oauthRefreshToken = f1,
            )
        }
        val cleanedPassword = sanitizeAppPassword(f1)
        if (cleanedPassword.isBlank()) return null

        // 如果第 3 列像主机名（如 mail.domain.com），解析为自定义 IMAP/SMTP
        val hostCandidate = f2.takeIf { '.' in it && '@' !in it && ' ' !in it }
        val customMail = hostCandidate?.let { imap ->
            val smtp = f3.takeIf { '.' in it && '@' !in it && ' ' !in it } ?: imap
            MailPreset(imapHost = imap, smtpHost = smtp)
        }
        val note = when {
            customMail != null -> f4
            else -> listOf(f2, f3, f4).filter(String::isNotBlank).joinToString(" ")
        }
        return BulkEmailEntry(
            lineNumber = lineNo,
            email = email,
            domain = domain,
            presetId = presetId,
            authKind = BulkImportAuthKind.IMAP_PASSWORD,
            password = cleanedPassword,
            customMail = customMail,
            note = note,
        )
    }

    /**
     * 通过 DNS-over-HTTPS 查询域名的 MX 记录，自动识别企业邮局 / 转发服务 / 自建邮局。
     */
    suspend fun lookupMxPreset(http: OkHttpClient, domain: String): MxDetectionResult = withContext(Dispatchers.IO) {
        val cleanDomain = domain.trim().lowercase()
        val encoded = URLEncoder.encode(cleanDomain, "UTF-8")
        val endpoints = listOf(
            "https://dns.alidns.com/resolve?name=$encoded&type=MX",
            "https://cloudflare-dns.com/dns-query?name=$encoded&type=MX",
        )
        var bestMx: String? = null
        var bestPriority = Int.MAX_VALUE
        for (url in endpoints) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .get()
                .build()
            val body = runCatching {
                http.newCall(request).awaitResponse().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull() ?: continue
            val answers = runCatching {
                appJson.parseToJsonElement(body).jsonObject["Answer"] as? JsonArray
            }.getOrNull() ?: continue
            for (item in answers) {
                val obj = item as? JsonObject ?: continue
                val data = obj.str("data")?.trim()?.trimEnd('.') ?: continue
                val tokens = data.split(Regex("\\s+"))
                val priority = tokens.firstOrNull()?.toIntOrNull() ?: 100
                val host = tokens.lastOrNull()?.lowercase()?.trimEnd('.') ?: continue
                if (priority < bestPriority && host.isNotBlank()) {
                    bestPriority = priority
                    bestMx = host
                }
            }
            if (bestMx != null) break
        }
        classifyMxHost(cleanDomain, bestMx)
    }

    internal fun classifyMxHost(domain: String, mxHost: String?): MxDetectionResult {
        val mx = mxHost?.lowercase().orEmpty()
        return when {
            mx.endsWith("google.com") || mx.endsWith("googlemail.com") -> MxDetectionResult(
                domain = domain,
                presetId = "gmail",
                customMail = null,
                mxHost = mxHost,
                providerLabel = "Google Workspace (Gmail)",
            )
            mx.endsWith("outlook.com") || mx.endsWith("protection.outlook.com") -> MxDetectionResult(
                domain = domain,
                presetId = "outlook",
                customMail = null,
                mxHost = mxHost,
                providerLabel = "Microsoft 365",
            )
            mx.endsWith("mxhichina.com") || mx.endsWith("qiye.aliyun.com") -> MxDetectionResult(
                domain = domain,
                presetId = "aliyun-mail",
                customMail = null,
                mxHost = mxHost,
                providerLabel = "阿里企业邮箱",
            )
            mx.endsWith("exmail.qq.com") -> MxDetectionResult(
                domain = domain,
                presetId = "tencent-mail",
                customMail = null,
                mxHost = mxHost,
                providerLabel = "腾讯企业邮箱",
            )
            mx.endsWith("ym.163.com") || mx.endsWith("qiye.163.com") -> MxDetectionResult(
                domain = domain,
                presetId = "netease-enterprise",
                customMail = null,
                mxHost = mxHost,
                providerLabel = "网易企业邮箱",
            )
            mx.endsWith("zoho.com.cn") -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = MailPreset("imap.zoho.com.cn", "smtp.zoho.com.cn", 993, 465),
                mxHost = mxHost,
                providerLabel = "Zoho Mail (CN)",
            )
            mx.endsWith("zoho.com") || mx.endsWith("zoho.eu") -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = MailPreset("imap.zoho.com", "smtp.zoho.com", 993, 465),
                mxHost = mxHost,
                providerLabel = "Zoho Mail",
            )
            mx.endsWith("yandex.net") || mx.endsWith("yandex.ru") -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = MailPreset("imap.yandex.com", "smtp.yandex.com", 993, 465),
                mxHost = mxHost,
                providerLabel = "Yandex 360",
            )
            mx.endsWith("fastmail.com") || mx.endsWith("messagingengine.com") -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = MailPreset("imap.fastmail.com", "smtp.fastmail.com", 993, 465),
                mxHost = mxHost,
                providerLabel = "Fastmail",
            )
            mx.endsWith("migadu.com") -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = MailPreset("imap.migadu.com", "smtp.migadu.com", 993, 465),
                mxHost = mxHost,
                providerLabel = "Migadu",
            )
            mx.endsWith("mx.cloudflare.net") || mx.endsWith("improvmx.com") || mx.endsWith("forwardemail.net") -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = null,
                mxHost = mxHost,
                providerLabel = "仅转发域名（无 IMAP 收件箱）",
                forwardingOnly = true,
            )
            else -> MxDetectionResult(
                domain = domain,
                presetId = "custom-mail",
                customMail = MailPreset(imapHost = "mail.$domain", smtpHost = "mail.$domain", imapPort = 993, smtpPort = 465),
                mxHost = mxHost,
                providerLabel = if (mxHost != null) "自建邮局 ($mxHost)" else "自定义域名邮局",
            )
        }
    }

    fun buildImportPlan(
        entries: List<BulkEmailEntry>,
        presets: List<ProviderPreset>,
        existingAccounts: List<Account>,
        fallbackPresetId: String,
        fallbackCustomMail: MailPreset?,
        customGroup: String,
        updateExisting: Boolean,
        oauthStateBuilder: (clientId: String, refreshToken: String) -> String = { clientId, refreshToken ->
            AuthAdapter.buildMicrosoftOAuthState(clientId, refreshToken)
        },
    ): BulkImportPlan {
        val existingByEmail = existingAccounts
            .filter { it.category == Category.EMAIL }
            .associateBy { it.title.trim().lowercase() }
        val presetMap = presets.associateBy { it.id }
        val items = mutableListOf<Pair<Account, Credentials>>()
        var created = 0
        var updated = 0
        var skipped = 0

        for (entry in entries) {
            val existing = existingByEmail[entry.email.lowercase()]
            if (existing != null && !updateExisting) {
                skipped++
                continue
            }
            val resolvedPresetId = if (entry.presetId == "custom-mail" && fallbackPresetId != "custom-mail") {
                fallbackPresetId
            } else {
                entry.presetId
            }
            val preset = presetMap[resolvedPresetId] ?: presetMap["custom-mail"]
            val authType = when (entry.authKind) {
                BulkImportAuthKind.OAUTH2_REFRESH_TOKEN -> AuthType.OAUTH2
                BulkImportAuthKind.IMAP_PASSWORD -> AuthType.IMAP_APP_PASSWORD
            }
            val customMail = when {
                preset?.mail != null -> null
                entry.customMail != null -> entry.customMail
                fallbackCustomMail != null -> fallbackCustomMail
                else -> MailPreset(
                    imapHost = "mail.${entry.domain}",
                    smtpHost = "mail.${entry.domain}",
                )
            }
            val credentials = when (entry.authKind) {
                BulkImportAuthKind.OAUTH2_REFRESH_TOKEN -> Credentials(
                    username = entry.email,
                    password = entry.password,
                    oauthClientId = entry.oauthClientId,
                    oauthState = oauthStateBuilder(
                        requireNotNull(entry.oauthClientId),
                        requireNotNull(entry.oauthRefreshToken),
                    ),
                    customMail = customMail,
                )
                BulkImportAuthKind.IMAP_PASSWORD -> Credentials(
                    username = entry.email,
                    password = entry.password,
                    customMail = customMail,
                )
            }
            val account = if (existing != null) {
                updated++
                existing.copy(
                    presetId = resolvedPresetId,
                    authType = authType,
                    customGroup = customGroup.trim().ifBlank { existing.customGroup },
                    customNote = entry.note.ifBlank { existing.customNote },
                )
            } else {
                created++
                Account(
                    id = UUID.randomUUID().toString(),
                    presetId = resolvedPresetId,
                    title = entry.email,
                    category = Category.EMAIL,
                    authType = authType,
                    customGroup = customGroup.trim(),
                    customNote = entry.note,
                    popularityRank = preset?.popularityRank ?: Int.MAX_VALUE,
                    billingProbeType = preset?.probe ?: BillingProbe.LOCAL,
                )
            }
            items += account to credentials
        }
        return BulkImportPlan(
            itemsToSave = items,
            createdCount = created,
            updatedCount = updated,
            skippedDuplicateCount = skipped,
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
}
