package com.accounthub.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.accounthub.app.domain.mail.ColumnRule
import com.accounthub.app.domain.mail.ImportOptions
import com.accounthub.app.domain.mail.MAX_IMPORT_BYTES
import com.accounthub.app.domain.mail.MailboxImportRow
import com.accounthub.app.domain.model.Account
import com.accounthub.app.ui.MailboxImportOutcome
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.util.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.InputStream

internal fun readMailboxFile(stream: InputStream): String {
    val buffer = ByteArray(8192)
    val output = java.io.ByteArrayOutputStream()
    while (true) {
        val size = stream.read(buffer)
        if (size < 0) break
        require(output.size() + size <= MAX_IMPORT_BYTES)
        output.write(buffer, 0, size)
    }
    return output.toByteArray().decodeToString(throwOnInvalidSequence = true)
}

private fun MailboxImportRow.location() = if (line == end) "第 $line 行" else "第 $line–$end 行"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MailboxImportSheet(
    onPreview: suspend (String, ImportOptions) -> List<MailboxImportRow>,
    providers: Map<String, String>,
    onBatch: suspend (List<MailboxImportRow>) -> List<MailboxImportOutcome>,
    onImport: suspend (MailboxImportRow) -> MailboxImportOutcome,
    onOpenInbox: (Account) -> Unit,
    onSetAuthorization: (Account, Boolean) -> Unit,
    onManualAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    val store = remember { ImportTemplateStore(context) }
    var templates by remember { mutableStateOf(store.load()) }
    var options by remember { mutableStateOf(ImportOptions(providers = providers)) }
    var input by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<MailboxImportRow>?>(null) }
    val outcomes = remember { mutableStateMapOf<Int, MailboxImportOutcome>() }
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var filter by remember { mutableStateOf("全部") }
    var provider by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var mapping by remember { mutableStateOf<ColumnRule?>(null) }
    var target by remember { mutableStateOf<Int?>(null) }
    var repair by remember { mutableStateOf<Int?>(null) }
    var copying by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun updateTemplates(value: List<ColumnRule>) {
        templates = value
        store.save(value)
    }
    fun preview(source: String, next: ImportOptions = options, refresh: Boolean = false) {
        if (busy) return
        busy = true
        error = null
        focus.clearFocus()
        scope.launch {
            try {
                val result = runSuspendCatching { onPreview(source, if (refresh) next else next.copy(templates = templates)) }.getOrElse {
                    error = "读取失败。请检查 UTF-8 编码、表头及上限（5 MB、10,000 条）"
                    return@launch
                }
                if (result.isEmpty()) {
                    error = "没有找到记录，请检查输入及表头选项"
                    return@launch
                }
                val previous = rows.orEmpty().filter { it.issue == null }.map { it.line }.toSet()
                selected = result.filter { it.issue == null && (!refresh || it.line in selected || it.line !in previous) }
                    .mapTo(mutableSetOf()) { it.line }
                input = source
                options = if (refresh) next else next.copy(templates = templates)
                rows = result
                manual = false
                filter = "全部"
                provider = ""
            } finally {
                busy = false
            }
        }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                val source = runSuspendCatching {
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use(::readMailboxFile)
                    }
                }.getOrNull()
                busy = false
                if (source != null) preview(source) else error = "无法读取文件，请选择 5 MB 内的 UTF-8 文本"
            }
        }
    }
    fun importRows(batch: List<MailboxImportRow>) {
        if (busy) return
        busy = true
        started = true
        input = ""
        filter = "全部"
        provider = ""
        scope.launch {
            try {
                val (plain, authorized) = batch.partition { it.refreshToken == null }
                for (chunk in plain.chunked(500)) {
                    val results = runSuspendCatching { onBatch(chunk) }.getOrNull()
                    chunk.forEachIndexed { index, row ->
                        outcomes[row.line] = results?.getOrNull(index) ?: MailboxImportOutcome("保存失败", canRetry = true)
                    }
                    yield()
                }
                for (row in authorized) {
                    outcomes[row.line] = runSuspendCatching { onImport(row) }.getOrElse {
                        MailboxImportOutcome("无法保存，请重试", canRetry = true)
                    }
                }
                rows = rows?.map {
                    if (outcomes[it.line]?.canRetry == true) it else it.copy(clientId = null, refreshToken = null)
                }
            } finally {
                busy = false
            }
        }
    }
    repair?.let { line ->
        RepairDialog(line, providers, { repair = null }) { address, id ->
            repair = null
            preview(input, options.copy(repairs = options.repairs + (line to (address to id))), true)
        }
    }
    mapping?.let { initial ->
        val current = rows?.find { it.line == target }
        val domain = current?.address?.substringAfter('@')?.lowercase()
        val group = rows.orEmpty().filter {
            it.shape == initial.key && it.address?.substringAfter('@')?.lowercase() == domain
        }
        MappingDialog(initial, current?.candidates.orEmpty(), providers, templates, group.size, target, { mapping = null }) { rule, all, edit ->
            val line = target
            if (rule.name.isNotEmpty() && (line == null || templates.none { it.name == rule.name })) {
                updateTemplates(templates.filterNot { !copying && line == null && it.name == initial.name } + rule)
            }
            if (line != null) {
                val next = if (all) {
                    options.copy(
                        individual = options.individual + group.associate { it.line to rule },
                    )
                } else {
                    options.copy(
                        individual = options.individual + (line to rule),
                        edits = if (edit != null) options.edits + (line to edit) else options.edits,
                    )
                }
                preview(input, next, true)
            } else {
                options = options.copy(selected = null)
            }
            mapping = null
        }
    }
    val density = LocalHubDensity.current
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !busy,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().imePadding().padding(horizontal = density.pagePadding),
            verticalArrangement = Arrangement.spacedBy(density.sectionSpacing),
        ) {
            item {
                Text("批量导入邮箱", style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            if (rows == null) {
                item {
                    Text("添加已有邮箱。粘贴名单或选择 TXT、CSV、TSV，先在本机预览，再确认添加。")
                    FlowRow {
                        Button(enabled = !busy, onClick = {
                            val text = clipboard?.primaryClip?.getItemAt(0)?.text
                            if (text.isNullOrBlank()) error = "剪贴板中没有文本" else preview(text.toString())
                        }) { Text("粘贴并预览") }
                        TextButton(enabled = !busy, onClick = {
                            file.launch(arrayOf("text/*", "application/octet-stream", "application/vnd.ms-excel"))
                        }) { Text("选择文件") }
                        TextButton(enabled = !busy, onClick = { manual = !manual }) { Text("手动输入") }
                    }
                    if (manual && input.length <= 16384) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("邮箱列表 · 已遮挡") },
                            enabled = !busy,
                            maxLines = 4,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                        )
                    }
                    if (input.isNotEmpty()) {
                        Text("已读取 ${input.length} 字符 · 原文已隐藏")
                        FlowRow {
                            Button(enabled = !busy, onClick = { preview(input) }) { Text("识别并预览") }
                            TextButton(enabled = !busy, onClick = {
                                input = ""
                                error = null
                            }) { Text("清空") }
                        }
                    }
                    if (!busy) {
                        TextButton(onClick = { advanced = !advanced }) { Text("格式、表头与模板（${templates.size}） ▾") }
                        if (advanced) {
                            ImportChoice("使用模板", mapOf("" to "自动匹配") + templates.associate { it.name to it.name }, options.selected?.name.orEmpty()) { name ->
                                options = options.copy(selected = templates.find { it.name == name })
                            }
                            if (options.selected == null) {
                                OutlinedTextField(
                                    enabled = !options.single,
                                    value = options.separator,
                                    onValueChange = { options = options.copy(separator = it.take(12)) },
                                    singleLine = true,
                                    label = { Text("自定义分隔符（留空自动识别）") },
                                )
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(options.single, { options = options.copy(single = it) })
                                    Text("单列模式（保留地址中的分隔符）")
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(options.header, { options = options.copy(header = it) })
                                    Text("首条为表头")
                                }
                            }
                            Text("自动识别 ----、--、逗号、分号、竖线和制表符。换行代表新记录，CSV 多行字段请用双引号。")
                            Text("预览时点「列与服务商」新建模板。请勿映射密码、令牌或两步验证密钥。")
                        }
                    }
                }
                if (advanced && !busy) {
                    items(templates, key = { it.name }) { rule ->
                        Text("${rule.name} · 邮箱在第 ${rule.email + 1} 列")
                        FlowRow {
                            TextButton(onClick = {
                                copying = false
                                target = null
                                mapping = rule
                            }) { Text("编辑") }
                            TextButton(onClick = {
                                copying = true
                                target = null
                                mapping = rule.copy(name = "")
                            }) { Text("复制") }
                            TextButton(onClick = {
                                updateTemplates(templates - rule)
                                options = options.copy(selected = null)
                            }) { Text("删除") }
                        }
                    }
                }
                item { TextButton(enabled = !busy, onClick = onManualAdd) { Text("单独添加账号") } }
            } else {
                val batch = rows.orEmpty()
                fun failed(row: MailboxImportRow): Boolean {
                    val result = outcomes[row.line]
                    return (row.issue != null && !row.duplicate) || result?.canRetry == true || result?.syncFailed == true
                }
                val visible = batch.filter { row ->
                    (provider.isEmpty() || row.presetId == provider) && when (filter) {
                        "需处理" -> failed(row)
                        "待授权" -> outcomes[row.line]?.needsAuthorization == true
                        "可添加" -> row.issue == null
                        "重复" -> row.duplicate || outcomes[row.line]?.skipped == true
                        else -> true
                    }
                }
                item {
                    val done = outcomes.values
                    Text("共 ${batch.size} 条 · 重复 ${batch.count { it.duplicate } + done.count { it.skipped }} · 需处理 ${batch.count(::failed)}")
                    if (started) {
                        Text("已处理 ${done.size} / ${selected.size} · 待授权 ${done.count { it.needsAuthorization }} · 收件通过 ${done.count { it.account != null && !it.needsAuthorization && !it.syncFailed }}")
                    } else if (batch.none { it.issue == null }) {
                        Text("暂无可添加的邮箱。请检查下方提示，或返回调整格式。")
                    } else {
                        Text("确认会添加所有已选项，包括筛选外的记录。仅添加地址后仍需授权。")
                    }
                    if (!busy) {
                        FlowRow {
                            val filters = listOf("全部", "需处理", "重复", if (started) "待授权" else "可添加")
                            ImportChoice("筛选", filters.associateWith { it }, filter) { filter = it }
                            ImportChoice("服务商", mapOf("" to "全部") + providers, provider) { provider = it }
                        }
                        FlowRow {
                            if (!started) {
                                val available = visible.filter { it.issue == null }.map { it.line }.toSet()
                                val checked = selected.containsAll(available)
                                if (available.isNotEmpty()) {
                                    TextButton(onClick = {
                                        selected = if (checked) selected - available else selected + available
                                    }) { Text(if (checked) "取消选择筛选结果" else "全选筛选结果") }
                                }
                                if (selected.isNotEmpty()) {
                                    Button(onClick = {
                                        importRows(batch.filter { it.line in selected && it.issue == null })
                                    }) { Text("确认导入 ${selected.size} 条") }
                                }
                            } else {
                                Button(onClick = onDismiss) { Text("完成") }
                            }
                            TextButton(onClick = {
                                rows = null
                                outcomes.clear()
                                options = options.copy(overrides = emptyMap(), individual = emptyMap(), edits = emptyMap(), repairs = emptyMap())
                                started = false
                            }) { Text(if (started) "导入另一批" else "调整格式") }
                            if (batch.any(::failed)) {
                                TextButton(onClick = {
                                    val report = batch.filter(::failed).joinToString("\n") {
                                        it.location() + " · " + (it.issue ?: if (outcomes[it.line]?.syncFailed == true) "收件失败" else "导入失败")
                                    }
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("导入报告", report.take(64000)))
                                    error = if (report.length > 64000) "报告过长，已复制前 64000 字符" else "已复制脱敏报告"
                                }) { Text("复制异常报告") }
                            }
                        }
                    }
                    if (visible.isEmpty()) Text("没有符合条件的记录")
                }
                items(visible, key = { it.line }) { row ->
                    val result = outcomes[row.line]
                    val shape = row.shape
                    val masked = row.address?.let { it.take(1) + "***@" + it.substringAfter('@') }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (!started && row.issue == null) {
                            Checkbox(row.line in selected, { checked ->
                                selected = if (checked) selected + row.line else selected - row.line
                            }, enabled = !busy)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(listOfNotNull(row.location(), providers[row.presetId], masked).joinToString(" · "))
                            Text(
                                result?.message ?: row.issue ?: when {
                                    started && row.line !in selected -> "未选择"
                                    busy -> "等待处理"
                                    row.refreshToken != null -> "待验证 Microsoft 授权"
                                    else -> "添加后需授权"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (!started && shape != null) {
                                Text(
                                    "${shape.count} 列 · 邮箱候选 ${shape.emails.joinToString { (it + 1).toString() }.ifEmpty { "无" }}" +
                                        row.template?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                                )
                            }
                        }
                    }
                    if (!busy && !started && shape != null && shape.emails.isNotEmpty()) {
                        TextButton(onClick = {
                            copying = false
                            target = row.line
                            mapping = options.individual[row.line] ?: options.overrides[shape]
                                ?: templates.find { it.name == row.template && it.key == shape } ?: ColumnRule(shape)
                        }) { Text("列与服务商") }
                    }
                    if (!busy && !started && (shape == null || shape.emails.isEmpty()) && (row.issue != null || row.line in options.repairs)) {
                        TextButton(onClick = { repair = row.line }) { Text("改为仅添加地址") }
                    }
                    if (!busy && result != null) {
                        val account = result.account
                        if (account != null && result.needsAuthorization) {
                            TextButton(onClick = { onSetAuthorization(account, result.needsClientId) }) { Text("配置授权") }
                        } else if (account != null) {
                            TextButton(onClick = { onOpenInbox(account) }) { Text("打开收件箱") }
                        } else if (result.canRetry) {
                            FlowRow {
                                TextButton(onClick = { importRows(listOf(row)) }) { Text("重试") }
                                if (row.refreshToken != null) {
                                    TextButton(onClick = { importRows(listOf(row.copy(refreshToken = null))) }) { Text("只添加地址") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
