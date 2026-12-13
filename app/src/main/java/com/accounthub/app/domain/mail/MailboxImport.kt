package com.accounthub.app.domain.mail

import java.util.Locale

internal data class MailboxImportRow(
    val line: Int,
    val address: String? = null,
    val presetId: String? = null,
    val clientId: String? = null,
    val refreshToken: String? = null,
    val issue: String? = null,
    val end: Int = line,
    val duplicate: Boolean = false,
    val displayName: String = "",
    val group: String = "",
    val note: String = "",
    val shape: LayoutKey? = null,
    val template: String? = null,
    val server: com.accounthub.app.data.preset.MailPreset? = null,
    val candidates: Map<Int, String> = emptyMap(),
) {
    override fun toString(): String = "MailboxImportRow(line=$line)"
}

private val emailPattern = Regex("[A-Za-z0-9.!#\$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+")
private val microsoftClientId = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

internal fun mailboxAddressKey(value: String?): String? {
    val address = value?.trim() ?: return null
    if (address.length > 254 || !emailPattern.matches(address)) return null
    val local = address.substringBefore('@')
    val domain = address.substringAfter('@')
    if (local.length > 64 || local.startsWith('.') || local.endsWith('.') || ".." in local ||
        domain.split('.').any { it.length > 63 || it.startsWith('-') || it.endsWith('-') }
    ) {
        return null
    }
    return address.lowercase(Locale.ROOT)
}

internal fun parseMailboxImport(input: String, existing: Set<String>): List<MailboxImportRow> {
    val rows = input.lineSequence().mapIndexedNotNull { index, raw ->
        val line = raw.trim().removePrefix("\uFEFF").trim()
        if (line.isEmpty()) null else parseMailboxLine(index + 1, line)
    }.toList()
    return deduplicate(rows, existing)
}

internal fun deduplicate(rows: List<MailboxImportRow>, existing: Set<String>): List<MailboxImportRow> {
    val usable = rows.filter { it.issue == null }
    val preferred = (usable.filter { it.refreshToken != null } + usable.filter { it.refreshToken == null })
        .distinctBy { mailboxAddressKey(it.address) }
        .associateBy { mailboxAddressKey(it.address) }
    return rows.map { row ->
        val key = mailboxAddressKey(row.address)
        when {
            row.issue != null -> row
            key in existing -> row.copy(clientId = null, refreshToken = null, duplicate = true, issue = "已存在，跳过")
            preferred[key]?.line != row.line -> row.copy(clientId = null, refreshToken = null, duplicate = true, issue = "与第 ${preferred[key]?.line} 行重复，跳过")
            else -> row
        }
    }
}

internal fun parseMailboxLine(number: Int, line: String, addressOnly: Boolean = false): MailboxImportRow {
    val fields = if (addressOnly) listOf(line) else line.split("----", limit = 4)
    val address = fields.first().trim()
    val key = mailboxAddressKey(address)
        ?: return MailboxImportRow(number, issue = "邮箱地址格式不正确")
    val preset = when (key.substringAfter('@')) {
        "outlook.com", "hotmail.com", "live.com", "msn.com", "hotmail.co.uk", "outlook.co.uk" -> "outlook"
        "icloud.com", "me.com", "mac.com" -> "icloud"
        "gmail.com", "googlemail.com" -> "gmail"
        "qq.com", "foxmail.com" -> "qq"
        "163.com" -> "netease-163"
        "126.com" -> "netease-126"
        "yahoo.com", "ymail.com", "rocketmail.com" -> "yahoo"
        "189.cn" -> "189-mail"
        "sina.com", "sina.cn" -> "sina-mail"
        else -> return MailboxImportRow(number, address, issue = "未识别邮箱服务商，请手动添加")
    }
    val row = MailboxImportRow(number, address, preset)
    if (fields.size == 1) return row
    if (preset != "outlook" || fields.size != 4) {
        return row.copy(issue = "请填写单个邮箱地址，或使用四段 Outlook 格式")
    }
    val clientId = fields[2].trim()
    val token = fields[3].trim()
    if (clientId.isNotEmpty() && !microsoftClientId.matches(clientId)) {
        return row.copy(issue = "Microsoft Client ID 格式不正确")
    }
    if (token.any(Char::isWhitespace)) return row.copy(issue = "刷新令牌含空白，请重新复制")
    if (token.isNotEmpty() && clientId.isEmpty()) return row.copy(issue = "缺少 Microsoft Client ID")
    return row.copy(clientId = clientId.ifEmpty { null }, refreshToken = token.ifEmpty { null })
}
