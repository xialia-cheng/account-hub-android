package com.accounthub.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.accounthub.app.domain.mail.MailboxImportRow
import com.accounthub.app.domain.model.Account
import com.accounthub.app.ui.MailboxImportOutcome
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.util.runSuspendCatching
import kotlinx.coroutines.launch

private val hideImportSecrets = VisualTransformation { input ->
    val masked = input.text.split('\n').joinToString("\n") { line ->
        val separator = line.indexOf("----")
        if (separator < 0) {
            line
        } else {
            val prefixLength = separator + 4
            line.take(prefixLength) + "•".repeat(line.length - prefixLength)
        }
    }
    // Keep the same offsets so selections and edits target the pasted text.
    TransformedText(AnnotatedString(masked), OffsetMapping.Identity)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MailboxImportSheet(
    onPreview: suspend (String) -> List<MailboxImportRow>,
    onImport: suspend (MailboxImportRow) -> MailboxImportOutcome,
    onOpenInbox: (Account) -> Unit,
    onSetAuthorization: (Account, Boolean) -> Unit,
    onManualAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val density = LocalHubDensity.current
    var input by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<MailboxImportRow>?>(null) }
    var outcomes by remember { mutableStateOf<Map<Int, MailboxImportOutcome>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun importRows(batch: List<MailboxImportRow>, addressesOnly: Boolean = false) {
        busy = true
        started = true
        input = ""
        scope.launch {
            try {
                batch.forEach { row ->
                    val candidate = if (addressesOnly) row.copy(refreshToken = null) else row
                    val result = runSuspendCatching { onImport(candidate) }.getOrElse {
                        MailboxImportOutcome("无法保存，请重试", canRetry = true)
                    }
                    outcomes = outcomes + (row.line to result)
                    if (!result.canRetry) {
                        rows = rows?.map {
                            if (it.line == row.line) it.copy(clientId = null, refreshToken = null) else it
                        }
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !busy,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .then(if (rows == null) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = density.pagePadding, end = density.pagePadding, bottom = density.pagePadding),
            verticalArrangement = Arrangement.spacedBy(density.sectionSpacing),
        ) {
            Text("批量导入邮箱", style = MaterialTheme.typography.titleLarge)
            if (rows == null) {
                Text("每行粘贴一个邮箱地址。Outlook / Hotmail 也支持现有的四段格式。")
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    label = { Text("粘贴邮箱列表") },
                    placeholder = { Text("地址----密码列----Client ID----刷新令牌") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    minLines = 3,
                    maxLines = 6,
                    visualTransformation = hideImportSecrets,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = input.isNotBlank() && !busy,
                        onClick = {
                            busy = true
                            error = null
                            focus.clearFocus()
                            scope.launch {
                                try {
                                    val preview = runSuspendCatching { onPreview(input) }.getOrElse {
                                        error = "无法读取现有邮箱，请重试"
                                        emptyList()
                                    }
                                    if (preview.isNotEmpty()) {
                                        rows = preview
                                    } else if (error == null) {
                                        error = "请粘贴至少一个邮箱地址"
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) { Text("识别并预览") }
                    TextButton(onClick = onManualAdd, enabled = !busy) { Text("手动添加") }
                }
            } else {
                val batch = rows.orEmpty()
                val eligible = batch.count { it.issue == null }
                val completed = outcomes.size
                Text(
                    if (started) {
                        "已处理 $completed / $eligible 行，已添加 ${outcomes.values.count { it.account != null }} 个邮箱"
                    } else {
                        "共 ${batch.size} 行，$eligible 行可导入"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(batch, key = { it.line }) { row ->
                        val result = outcomes[row.line]
                        val detail = result?.message ?: row.issue ?: when {
                            busy -> "等待处理"
                            row.refreshToken != null -> "待验证 Microsoft 授权"
                            else -> "导入后需要授权"
                        }
                        Column {
                            Text("第 ${row.line} 行" + (row.address?.let { " · $it" } ?: ""))
                            Text(detail, style = MaterialTheme.typography.bodySmall)
                            if (!busy && result != null) {
                                val account = result.account
                                if (account != null) {
                                    if (result.needsAuthorization) {
                                        TextButton(onClick = { onSetAuthorization(account, result.needsClientId) }) {
                                            Text(
                                                if (row.presetId == "outlook" && !result.needsClientId) {
                                                    "前往 OAuth 授权"
                                                } else {
                                                    "配置授权"
                                                },
                                            )
                                        }
                                    } else {
                                        TextButton(onClick = { onOpenInbox(account) }) { Text("打开收件箱") }
                                    }
                                } else if (result.canRetry) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { importRows(listOf(row)) }) { Text("重试") }
                                        if (row.refreshToken != null) {
                                            TextButton(onClick = { importRows(listOf(row), addressesOnly = true) }) {
                                                Text("只添加地址")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!started) {
                        Button(
                            onClick = { importRows(batch.filter { it.issue == null }) },
                            enabled = eligible != 0 && !busy,
                        ) { Text("确认导入") }
                    } else {
                        Button(onClick = onDismiss, enabled = !busy) { Text("完成") }
                    }
                    TextButton(
                        onClick = {
                            rows = null
                            outcomes = emptyMap()
                            started = false
                        },
                        enabled = !busy,
                    ) { Text(if (started) "导入另一批" else "修改内容") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
