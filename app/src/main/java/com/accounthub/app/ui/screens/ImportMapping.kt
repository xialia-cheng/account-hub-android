package com.accounthub.app.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.edit
import com.accounthub.app.domain.mail.ColumnRule
import com.accounthub.app.domain.mail.mailboxAddressKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class ImportTemplateStore(context: Context) {
    private val prefs = context.getSharedPreferences("mail_column_rules", Context.MODE_PRIVATE)

    fun load(): List<ColumnRule> = runCatching {
        Json.decodeFromString<List<ColumnRule>>(prefs.getString("rules", null) ?: "[]").filter { it.valid() }
    }.getOrDefault(emptyList())

    fun save(rules: List<ColumnRule>) {
        prefs.edit { putString("rules", Json.encodeToString(rules)) }
    }
}

@Composable
internal fun <T> ImportChoice(label: String, values: Map<T, String>, current: T, select: (T) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { show = true }) { Text("$label  ${values[current] ?: "请选择"} ▾") }
        DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
            values.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = {
                    show = false
                    select(value)
                })
            }
        }
    }
}

@Composable
internal fun MappingDialog(
    initial: ColumnRule,
    hints: Map<Int, String>,
    providers: Map<String, String>,
    templates: List<ColumnRule>,
    count: Int,
    line: Int?,
    onClose: () -> Unit,
    apply: (ColumnRule, Boolean, String?) -> Unit,
) {
    val key = initial.key
    var rule by remember { mutableStateOf(initial) }
    var edit by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(line == null || initial != ColumnRule(key)) }
    val columns = (0 until key.count).associateWith { index ->
        "第 ${index + 1} 列 " + key.header.getOrNull(index).orEmpty() + if (index in key.emails) " · " + (hints[index] ?: "邮箱") else ""
    }
    val optional = mapOf(-1 to "忽略") + columns
    val saved = templates.filter { it.key == key }.associate { it.name to it.name }
    val name = rule.name.trim()
    val valid = rule.valid() && (name.isEmpty() || templates.none { it.name == name && it.name != initial.name && it != rule }) &&
        (line != null || name.isNotEmpty())
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (line == null) "编辑模板" else "第 $line 行 · 同组 $count 条") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${key.count} 列 · 分隔符 ${key.delimiter.replace("\t", "Tab").ifEmpty { "无" }}")
                if (line != null && saved.isNotEmpty()) {
                    ImportChoice("套用模板", saved, rule.name) { name ->
                        rule = templates.first { it.name == name }
                        more = true
                    }
                }
                ImportChoice("邮箱", columns.filterKeys { it in key.emails }, rule.email) { rule = rule.copy(email = it) }
                ImportChoice("服务商", mapOf("" to "自动识别") + providers, rule.provider) {
                    rule = rule.copy(provider = it, service = -1)
                }
                if (line != null) {
                    OutlinedTextField(
                        value = edit,
                        onValueChange = { edit = it },
                        singleLine = true,
                        label = { Text("替换本条邮箱（可选）") },
                    )
                }
                TextButton(onClick = { more = !more }) { Text("其他字段与本地模板 " + if (more) "▴" else "▾") }
                if (more) {
                    Text("仅选确认无敏感信息的列，附加字段将明文保存。未指定的列将忽略。保存模板只记录列配置。")
                    ImportChoice("账号名称", optional, rule.title) { rule = rule.copy(title = it) }
                    ImportChoice("分组", optional, rule.group) { rule = rule.copy(group = it) }
                    ImportChoice("备注", optional, rule.note) { rule = rule.copy(note = it) }
                    ImportChoice("服务商列", optional, rule.service) { rule = rule.copy(service = it, provider = "") }
                    OutlinedTextField(
                        value = rule.name,
                        onValueChange = { rule = rule.copy(name = it.take(32)) },
                        label = { Text(if (line == null) "模板名称" else "保存为模板（留空仅本次）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                if (!valid) Text("请指定邮箱列，各列不能重复，模板名不能重名。")
                if (edit.isNotBlank() && mailboxAddressKey(edit) == null) Text("请输入完整邮箱地址")
            }
        },
        confirmButton = {
            Column {
                if (line != null) {
                    TextButton(
                        enabled = edit.isBlank() && valid,
                        onClick = { apply(rule.copy(name = name), true, null) },
                    ) { Text("应用到同组 $count 条") }
                }
                TextButton(
                    enabled = valid && (edit.isBlank() || mailboxAddressKey(edit) != null),
                    onClick = { apply(rule.copy(name = name), false, edit.trim().ifBlank { null }) },
                ) { Text(if (line == null) "保存" else "仅修改本条") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
internal fun RepairDialog(
    line: Int,
    providers: Map<String, String>,
    close: () -> Unit,
    apply: (String, String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("第 $line 行 · 仅添加地址") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("忽略本条原始字段，稍后单独配置授权。")
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("邮箱地址") }, singleLine = true)
                ImportChoice("服务商", mapOf("" to "自动识别") + providers, provider) { provider = it }
            }
        },
        confirmButton = {
            TextButton(enabled = mailboxAddressKey(email) != null, onClick = { apply(email.trim(), provider) }) { Text("更新预览") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}
