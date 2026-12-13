package com.accounthub.app.domain.mail

import kotlinx.serialization.Serializable

internal const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
internal const val MAX_RECORDS = 10000

@Serializable
internal data class LayoutKey(
    val delimiter: String,
    val count: Int,
    val emails: List<Int>,
    val header: List<String>,
)

@Serializable
internal data class ColumnRule(
    val key: LayoutKey,
    val name: String = "",
    val email: Int = key.emails.singleOrNull() ?: -1,
    val provider: String = "",
    val title: Int = -1,
    val group: Int = -1,
    val note: Int = -1,
    val service: Int = -1,
    val version: Int = 1,
) {
    fun valid(): Boolean {
        val indices = listOf(email, title, group, note, service).filter { it >= 0 }
        return version == 1 && email in key.emails && indices.all { it < key.count } &&
            indices.distinct().size == indices.size && (service < 0 || provider.isEmpty())
    }
}

internal data class ImportOptions(
    val domains: Map<String, Pair<String, com.accounthub.app.data.preset.MailPreset?>> = emptyMap(),
    val separator: String = "",
    val header: Boolean = false,
    val single: Boolean = false,
    val templates: List<ColumnRule> = emptyList(),
    val overrides: Map<LayoutKey, ColumnRule> = emptyMap(),
    val individual: Map<Int, ColumnRule> = emptyMap(),
    val repairs: Map<Int, Pair<String, String>> = emptyMap(),
    val edits: Map<Int, String> = emptyMap(),
    val providers: Map<String, String> = emptyMap(),
    val selected: ColumnRule? = null,
)

private class Record(val start: Int, val end: Int, val raw: String, val invalid: Boolean)

private val looksPrivate = Regex("(?i)(?:[a-z2-7]{16,}={0,6}|[a-z0-9._~+/=-]{32,})")
private val delimiters = listOf("----", "--", "\t", "|", ",", ";")
private val privateHeader = Regex("(?i)pass(word|wd)?|pwd|otp|2fa|token|secret|密钥|密码|验证码|授权码|口令|令牌|api[ _-]?key")

private val safeHeaders = setOf(
    "email", "mail", "address", "邮箱", "邮箱地址", "name", "名称", "姓名", "分组", "group",
    "note", "备注", "服务商", "provider", "password", "密码", "token", "2fa", "secret", "密钥",
)

// CSV quotes may span physical lines. Never join arbitrary unquoted continuations.
private fun records(input: String, separator: String): Sequence<Record> = sequence {
    val raw = StringBuilder()
    var start = 1
    var quoted = false
    var last = 0
    for ((index, line) in input.lineSequence().withIndex()) {
        last = index + 1
        if (!quoted && line.isBlank()) continue
        if (!quoted) start = last else raw.append('\n')
        raw.append(line)
        if (separator == "," || separator == "\t" || separator == ";" ||
            (separator.isEmpty() && ("----" !in raw.take(512) || quoted))
        ) {
            var i = 0
            while (i < line.length) {
                if (line[i] == '"') {
                    if (quoted && line.getOrNull(i + 1) == '"') {
                        i++
                    } else if (quoted || i == 0 || line[i - 1] in ",;\t") {
                        quoted = !quoted
                    }
                }
                i++
            }
        }
        if (!quoted) {
            yield(Record(start, last, raw.toString(), false))
            raw.setLength(0)
        }
    }
    if (quoted) yield(Record(start, last, "", true))
}

private fun columns(raw: String, sep: String): List<String>? {
    if (sep.isEmpty()) return listOf(raw.trim())
    if (sep !in listOf(",", ";", "\t") || '"' !in raw) {
        return raw.split(sep, limit = 65).takeIf { it.size <= 64 }?.map { it.trim() }
    }
    val cells = mutableListOf<String>()
    val value = StringBuilder()
    var quoted = false
    var closed = false
    var i = 0
    while (i < raw.length) {
        val c = raw[i++]
        when {
            quoted && c == '"' && raw.getOrNull(i) == '"' -> {
                value.append('"')
                i++
            }
            quoted && c == '"' -> {
                quoted = false
                closed = true
            }
            quoted -> value.append(c)
            c == sep.first() -> {
                cells.add(value.toString().trim())
                if (cells.size >= 64) return null
                value.setLength(0)
                closed = false
            }
            closed -> if (!c.isWhitespace()) return null
            c == '"' && value.isEmpty() -> quoted = true
            c == '"' -> return null
            else -> value.append(c)
        }
    }
    return if (quoted) null else cells + value.toString().trim()
}

private class Cells(val sep: String, val fields: List<String>) {
    val emails = fields.indices.filter { mailboxAddressKey(fields[it]) != null }
}

internal fun previewImport(input: String, existing: Set<String>, options: ImportOptions): List<MailboxImportRow> {
    require(input.length <= MAX_IMPORT_BYTES && input.toByteArray().size <= MAX_IMPORT_BYTES)
    val source = input.removePrefix("\uFEFF").trimStart()
    if (source.startsWith("[") || source.startsWith("{")) {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(source)
        val items = root as? kotlinx.serialization.json.JsonArray ?: listOf(root)
        require(items.size <= MAX_RECORDS)
        val lines = items.joinToString("\n") { item ->
            val value = if (item is kotlinx.serialization.json.JsonObject) {
                item["email"] ?: item["address"] ?: item["username"]
            } else {
                item
            }
            (value as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.takeIf {
                !it.startsWith("[") && !it.startsWith("{") && mailboxAddressKey(it) != null && it.none(Char::isWhitespace)
            } ?: "?"
        }
        return previewImport(lines, existing, options.copy(single = true, header = false, selected = null))
    }
    val single = options.selected?.key?.delimiter?.isEmpty() ?: options.single
    val forced = if (single) "" else options.selected?.key?.delimiter ?: options.separator
    val templates = options.templates.groupBy { it.key }
    val separators = (delimiters + templates.keys.map { it.delimiter }).filter(String::isNotEmpty).distinct()
    var header: List<String> = emptyList()
    var headerSep = forced
    val rows = mutableListOf<MailboxImportRow>()
    for (record in records(input.removePrefix("\uFEFF"), forced)) {
        require(rows.size < MAX_RECORDS)
        val line = record.start
        val raw = record.raw
        val corrected = options.repairs[line]
        if (corrected != null) {
            val replacement = parseMailboxLine(line, corrected.first, addressOnly = true)
            val id = corrected.second.ifBlank { replacement.presetId }
            val issue = when {
                replacement.address == null -> "请检查修改后的邮箱"
                id == null || (options.providers.isNotEmpty() && id !in options.providers) -> "请选择服务商"
                else -> null
            }
            rows.add(replacement.copy(end = record.end, presetId = id, issue = issue))
            continue
        }
        fun problem(message: String) = MailboxImportRow(line, end = record.end, issue = message)
        if (record.invalid || '\u0000' in raw) {
            rows.add(problem("引号未闭合或文件编码错误，请检查 UTF-8 原文"))
            continue
        }
        if ((options.selected?.key?.header?.isNotEmpty() ?: options.header) && header.isEmpty()) {
            headerSep = forced.ifEmpty { delimiters.firstOrNull { it in raw }.orEmpty() }
            header = columns(raw, headerSep)?.map { name ->
                val key = name.lowercase()
                when {
                    key in safeHeaders -> key
                    privateHeader.containsMatchIn(key) -> "secret"
                    else -> "?"
                }
            }
                ?: error("header")
            continue
        }
        val legacy = parseMailboxLine(line, raw.trim()).copy(end = record.end)
        if (!single && header.isEmpty() && forced in listOf("", "----") && legacy.presetId == "outlook" &&
            raw.split("----", limit = 4).size == 4 && options.selected == null
        ) {
            rows.add(legacy)
            continue
        }
        val choices = when {
            single -> listOf("")
            headerSep.isNotEmpty() -> listOf(headerSep)
            else -> separators.filter { it in raw && !(it == "--" && "----" in raw) }.ifEmpty { listOf("") }
        }
        val candidates = choices.mapNotNull { sep -> columns(raw, sep)?.let { Cells(sep, it) } }
        val cells = candidates.filter { it.emails.isNotEmpty() }.singleOrNull() ?: candidates.singleOrNull()
        if (cells == null || (header.isNotEmpty() && cells.fields.size != header.size)) {
            rows.add(problem("分隔符冲突、引号错误或列数异常，请指定格式（最多 64 列）"))
            continue
        }
        val key = LayoutKey(cells.sep, cells.fields.size, cells.emails, header)
        val hints = cells.emails.associateWith {
            val email = cells.fields[it]
            email.take(1) + "***@" + email.substringAfter('@')
        }
        val matches = templates[key].orEmpty().filter { it.valid() }
        val explicit = options.individual[line] ?: options.overrides[key] ?: options.selected
        val rule = explicit ?: matches.singleOrNull()
        val edit = options.edits[line]
        val email = rule?.email ?: cells.emails.singleOrNull()
        val address = edit ?: email?.let { cells.fields.getOrNull(it) }
        val issue = when {
            edit != null && mailboxAddressKey(edit) == null -> "请检查修改后的邮箱"
            rule != null && (rule.key != key || !rule.valid()) -> "与指定模板不符，请确认邮箱列"
            explicit == null && rule != null && listOf(rule.title, rule.group, rule.note, rule.service).any { it >= 0 } ->
                "匹配模板，请确认附加列后应用"
            explicit == null && !rule?.provider.isNullOrEmpty() -> "匹配模板，请确认服务商"
            rule == null && matches.size > 1 -> "多个模板匹配，请选择"
            rule == null && forced.isEmpty() && cells.fields.size == 2 && mailboxAddressKey(raw) != null ->
                "分隔符也可能属于邮箱，请确认邮箱列或使用单列模式"
            address == null && cells.emails.isEmpty() -> "没有完整邮箱，检查断行或分隔符"
            address == null -> "多个邮箱，请指定邮箱列"
            else -> null
        }
        if (issue != null || address == null) {
            rows.add(problem(issue ?: "缺少邮箱").copy(shape = key, template = rule?.name, candidates = hints, address = address?.takeIf { mailboxAddressKey(it) != null }))
            continue
        }
        val base = parseMailboxLine(line, address, addressOnly = true)
        fun field(index: Int?): String = index?.let { cells.fields.getOrNull(it) }.orEmpty()
        val assigned = options.domains[address.substringAfter('@').lowercase()]
        val provider = when {
            assigned != null -> assigned.first
            rule != null && rule.service >= 0 -> options.providers.entries.firstOrNull {
                it.key.equals(field(rule.service), true) || it.value.equals(field(rule.service), true) ||
                    (it.key == "google_workspace" && field(rule.service).lowercase() in setOf("google workspace", "谷歌企业邮箱"))
            }?.key
            !rule?.provider.isNullOrEmpty() -> rule?.provider
            else -> base.presetId
        }
        val metadata = listOf(field(rule?.title), field(rule?.group), field(rule?.note))
        val error = when {
            provider == null || (options.providers.isNotEmpty() && provider !in options.providers && assigned?.second == null) -> "请选择邮箱服务商"
            metadata.any { it.length > 256 || looksPrivate.matches(it) || '\n' in it || '@' in it } -> "名称、分组或备注异常，请忽略该列"
            listOf(rule?.title, rule?.group, rule?.note).any {
                header.getOrNull(it ?: -1) in setOf("password", "密码", "token", "2fa", "secret", "密钥")
            } -> "不能映射敏感列"
            else -> null
        }
        rows.add(
            base.copy(
                address = address, server = assigned?.second, presetId = provider, issue = error, shape = key, end = record.end,
                displayName = if (error == null) metadata[0] else "", group = if (error == null) metadata[1] else "", note = if (error == null) metadata[2] else "", template = rule?.name,
                candidates = hints,
            ),
        )
    }
    return deduplicate(rows, existing)
}
