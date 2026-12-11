package com.accounthub.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.BulkEmailEntry
import com.accounthub.app.domain.adapter.BulkEmailImporter
import com.accounthub.app.domain.adapter.BulkImportAuthKind
import com.accounthub.app.domain.adapter.BulkImportPlan
import com.accounthub.app.domain.adapter.MxDetectionResult
import com.accounthub.app.domain.model.Account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BulkEmailImportSheet(
    presets: List<ProviderPreset>,
    existingAccounts: List<Account>,
    onDetectMx: suspend (List<String>) -> Map<String, MxDetectionResult>,
    onConfirmImport: suspend (BulkImportPlan) -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var rawText by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("") }
    var updateExisting by remember { mutableStateOf(false) }
    var fallbackPresetId by remember { mutableStateOf("custom-mail") }
    var fallbackImapHost by remember { mutableStateOf("") }
    var fallbackImapPort by remember { mutableStateOf("993") }
    var fallbackSmtpHost by remember { mutableStateOf("") }
    var fallbackSmtpPort by remember { mutableStateOf("465") }
    var fallbackSmtpStartTls by remember { mutableStateOf(false) }
    var mxResults by remember { mutableStateOf<Map<String, MxDetectionResult>>(emptyMap()) }
    var detectingMx by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (loaded != null) {
                rawText = loaded
                errorMessage = null
            } else {
                errorMessage = "无法读取所选文件"
            }
        }
    }

    val parseResult = remember(rawText) { BulkEmailImporter.parse(rawText) }
    val resolvedEntries: List<BulkEmailEntry> = remember(parseResult.entries, mxResults) {
        parseResult.entries.map { entry ->
            val mx = mxResults[entry.domain]
            if (mx != null && entry.presetId == "custom-mail") {
                entry.copy(
                    presetId = mx.presetId,
                    customMail = entry.customMail ?: mx.customMail,
                    mxHint = mx.providerLabel,
                    forwardingOnly = mx.forwardingOnly,
                )
            } else {
                entry
            }
        }
    }

    val unknownDomains = remember(resolvedEntries) {
        resolvedEntries.asSequence()
            .filter { it.presetId == "custom-mail" && it.customMail == null && !it.forwardingOnly }
            .map { it.domain }
            .distinct()
            .toList()
    }
    val hasForwardingDomain = remember(resolvedEntries) { resolvedEntries.any { it.forwardingOnly } }
    val hasCustomMailEntries = remember(resolvedEntries) {
        resolvedEntries.any { it.presetId == "custom-mail" && it.customMail == null }
    }

    val presetNames = remember(presets) { presets.associate { it.id to it.name } }
    val fallbackOptions = remember(presets) {
        listOf(
            "custom-mail" to "自定义 IMAP",
            "aliyun-mail" to "阿里企业邮箱",
            "tencent-mail" to "腾讯企业邮箱",
            "netease-enterprise" to "网易企业邮箱",
            "gmail" to "Google Workspace",
            "outlook" to "Microsoft 365",
        ).filter { (id, _) -> presets.any { it.id == id } }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!importing) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "批量导入邮箱",
                    style = MaterialTheme.typography.headlineSmall,
                )
                OutlinedButton(
                    onClick = { fileLauncher.launch(arrayOf("text/*", "application/json", "*/*")) },
                    enabled = !importing,
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入文件")
                }
            }

            Text(
                text = "支持 邮箱----密码、邮箱|密码、邮箱:密码、CSV、JSON，以及 Outlook 4 段令牌格式（邮箱----密码----client_id----refresh_token）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = rawText,
                onValueChange = {
                    rawText = it
                    errorMessage = null
                },
                label = { Text("粘贴邮箱列表（每行一个）") },
                placeholder = {
                    Text(
                        "user@gmail.com----app_password\n" +
                            "bot@outlook.com----pass----client_id----refresh_token\n" +
                            "me@mydomain.com----pass----mail.mydomain.com",
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                minLines = 5,
                maxLines = 10,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )

            if (rawText.isNotBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "解析结果：有效 ${resolvedEntries.size} 条 · 批内去重 ${parseResult.duplicateInBatchCount} 条 · 异常 ${parseResult.errors.size} 行",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        parseResult.errors.take(3).forEach { err ->
                            Text(
                                text = "第 ${err.lineNumber} 行：${err.reason}（${err.rawLine}）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (unknownDomains.isNotEmpty() || hasCustomMailEntries) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "自定义 / 域名邮箱设置",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (unknownDomains.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        detectingMx = true
                                        scope.launch {
                                            val detected = onDetectMx(unknownDomains)
                                            mxResults = mxResults + detected
                                            detectingMx = false
                                        }
                                    },
                                    enabled = !detectingMx && !importing,
                                ) {
                                    if (detectingMx) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("探测未知域名 MX (${unknownDomains.size})")
                                }
                            }
                        }

                        Text(
                            text = "未命中 MX 或自定义托管的域名，将使用以下兜底协议：",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            fallbackOptions.forEach { (id, label) ->
                                FilterChip(
                                    selected = fallbackPresetId == id,
                                    onClick = { fallbackPresetId = id },
                                    label = { Text(label) },
                                )
                            }
                        }
                        if (fallbackPresetId == "custom-mail") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = fallbackImapHost,
                                    onValueChange = { fallbackImapHost = it },
                                    label = { Text("默认 IMAP（可留空自动猜 mail.域名）", maxLines = 1) },
                                    placeholder = { Text("imap.yourdomain.com") },
                                    singleLine = true,
                                    modifier = Modifier.weight(2f),
                                )
                                OutlinedTextField(
                                    value = fallbackImapPort,
                                    onValueChange = { fallbackImapPort = it.filter(Char::isDigit).take(5) },
                                    label = { Text("端口", maxLines = 1) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = fallbackSmtpHost,
                                    onValueChange = { fallbackSmtpHost = it },
                                    label = { Text("默认 SMTP（可选）", maxLines = 1) },
                                    placeholder = { Text("默认同 IMAP") },
                                    singleLine = true,
                                    modifier = Modifier.weight(2f),
                                )
                                OutlinedTextField(
                                    value = fallbackSmtpPort,
                                    onValueChange = { fallbackSmtpPort = it.filter(Char::isDigit).take(5) },
                                    label = { Text("端口", maxLines = 1) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "SMTP 使用 STARTTLS（587 端口常用）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Switch(checked = fallbackSmtpStartTls, onCheckedChange = { fallbackSmtpStartTls = it })
                            }
                        }
                    }
                }
            }

            if (hasForwardingDomain) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "检测到 Cloudflare Email Routing / ImprovMX / ForwardEmail 等仅转发域名。它们本身没有 IMAP 收件箱，请直接导入目标收信邮箱（如 Gmail / QQ / 自建邮局）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("导入分组名（可选）", maxLines = 1) },
                    placeholder = { Text("例如：域名邮箱") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("覆盖重名", style = MaterialTheme.typography.labelSmall)
                    Switch(checked = updateExisting, onCheckedChange = { updateExisting = it })
                }
            }

            if (resolvedEntries.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "导入预览（前 ${minOf(resolvedEntries.size, 30)} 条）",
                    style = MaterialTheme.typography.labelLarge,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    resolvedEntries.take(30).forEach { entry ->
                        val providerLabel = entry.mxHint ?: presetNames[entry.presetId] ?: entry.presetId
                        val authLabel = when (entry.authKind) {
                            BulkImportAuthKind.OAUTH2_REFRESH_TOKEN -> "OAuth2 令牌"
                            BulkImportAuthKind.IMAP_PASSWORD -> "IMAP 密码"
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "$providerLabel · $authLabel" +
                                            (entry.customMail?.let { " · ${it.imapHost}" } ?: ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.forwardingOnly) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            errorMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !importing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        val imapHost = fallbackImapHost.trim()
                        val customFallback = if (fallbackPresetId == "custom-mail" && imapHost.isNotEmpty()) {
                            val imapPort = fallbackImapPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: run {
                                errorMessage = "默认 IMAP 端口需在 1-65535 之间"
                                return@Button
                            }
                            val smtpPort = fallbackSmtpPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: run {
                                errorMessage = "默认 SMTP 端口需在 1-65535 之间"
                                return@Button
                            }
                            MailPreset(
                                imapHost = imapHost,
                                smtpHost = fallbackSmtpHost.trim().ifBlank { imapHost },
                                imapPort = imapPort,
                                smtpPort = smtpPort,
                                smtpStartTls = fallbackSmtpStartTls || smtpPort == 587,
                            )
                        } else {
                            null
                        }
                        val plan = runCatching {
                            BulkEmailImporter.buildImportPlan(
                                entries = resolvedEntries,
                                presets = presets,
                                existingAccounts = existingAccounts,
                                fallbackPresetId = fallbackPresetId,
                                fallbackCustomMail = customFallback,
                                customGroup = groupName,
                                updateExisting = updateExisting,
                            )
                        }.getOrElse { err ->
                            errorMessage = err.message ?: "生成导入计划失败"
                            return@Button
                        }
                        if (plan.itemsToSave.isEmpty()) {
                            errorMessage = "没有可导入的新邮箱（可能全部与现有邮箱重名）"
                            return@Button
                        }
                        importing = true
                        errorMessage = null
                        scope.launch {
                            val result = onConfirmImport(plan)
                            importing = false
                            result.onSuccess { onDismiss() }
                                .onFailure { err -> errorMessage = err.message ?: "批量保存失败" }
                        }
                    },
                    enabled = resolvedEntries.isNotEmpty() && !importing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(if (importing) "导入中..." else "确认导入 (${resolvedEntries.size})")
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}
