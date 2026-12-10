package com.accounthub.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.accounthub.app.domain.export.ConfigExporter
import com.accounthub.app.domain.export.ExportTarget
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.ui.AccountHubUiState
import com.accounthub.app.ui.RelaySelfTestResult
import com.accounthub.app.ui.components.ExpressiveChip
import com.accounthub.app.ui.components.HubShapes
import com.accounthub.app.ui.components.agslEnergySheen
import com.accounthub.app.ui.components.displayLabel
import com.accounthub.app.ui.components.formatLogTime
import com.accounthub.app.ui.components.guideForExportTarget
import com.accounthub.app.ui.components.horizontalFadingEdge
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.components.pathHint
import com.accounthub.app.ui.components.rememberHubHaptics
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelayScreen(
    state: AccountHubUiState,
    logs: List<RelayLog>,
    onToggleRelay: (Boolean, Int) -> Unit,
    onReadRelayToken: suspend () -> String,
    onCheckHealth: suspend (Int) -> RelaySelfTestResult,
    onReadPoolStatus: () -> Map<String, com.accounthub.app.gateway.AccountScheduler.AccountRuntimeStatus>,
    onClearCooldown: (String?) -> Unit,
    onCopyText: (String, String, Boolean) -> Unit,
    onNotify: (String) -> Unit,
    onSaveConfigFile: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHubHaptics()
    val runningPort = state.runningRelayPort
    val isRunning = runningPort != null
    var portText by remember(runningPort, state.savedRelayPort) {
        mutableStateOf((runningPort ?: state.savedRelayPort).toString())
    }
    var selectedTarget by remember { mutableStateOf(ExportTarget.WORKBUDDY) }
    var testingHealth by remember { mutableStateOf(false) }
    var selfTestResult by remember { mutableStateOf<RelaySelfTestResult?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    fun toggleWithPermission(active: Boolean, port: Int) {
        haptics.click()
        if (active && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        selfTestResult = null
        onToggleRelay(active, port)
    }

    val relayAccounts = remember(state.allAccounts) { state.allAccounts.filter(Account::relayEnabled) }
    val defaultPoolAccounts = remember(relayAccounts) {
        relayAccounts.filter { "default" in it.poolIds }
    }
    val exportModels = remember(defaultPoolAccounts, state.quotaResults) {
        val collected = linkedMapOf<String, String>()
        defaultPoolAccounts.forEach { acc ->
            if (acc.modelAliases.isNotEmpty()) {
                acc.modelAliases.forEach { (alias, real) ->
                    if (alias.isNotBlank()) {
                        collected.putIfAbsent(alias, "$alias ($real)")
                    }
                }
            } else {
                state.quotaResults[acc.id]?.modelIds.orEmpty()
                    .filter(String::isNotBlank)
                    .take(5)
                    .forEach { id ->
                        collected.putIfAbsent(id, id)
                    }
            }
        }
        if (collected.isEmpty()) {
            mapOf("gpt-4o-mini" to "Pocket Relay Default")
        } else {
            collected
        }
    }

    val effectivePort = (runningPort ?: portText.toIntOrNull()?.takeIf { it in 1024..65535 } ?: state.savedRelayPort)
        .coerceIn(1024, 65535)
    val exported = remember(selectedTarget, effectivePort, exportModels) {
        ConfigExporter.export(selectedTarget, effectivePort, exportModels)
    }
    val compactButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(key = "relay_control_card", contentType = "relay_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 0, size = 3))
                    .agslEnergySheen(
                        active = isRunning,
                        primary = MaterialTheme.colorScheme.primary,
                        tertiary = MaterialTheme.colorScheme.tertiary,
                    )
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Pocket Relay 本地网关", style = MaterialTheme.typography.titleMedium)
                            Surface(
                                color = if (isRunning) {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = if (isRunning) "运行中 :$runningPort · 前台保活" else "已停止",
                                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                    color = if (isRunning) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = "仅监听 127.0.0.1，启动后自动开启前台通知保活，防止切换至外部客户端时进程冻结（已接入 ${relayAccounts.size} 个账号）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = isRunning,
                        onCheckedChange = { active ->
                            val port = portText.toIntOrNull() ?: state.savedRelayPort
                            toggleWithPermission(active, port)
                        },
                    )
                }

                state.relayForegroundWarning?.let { warning ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text("本地端口 (1024-65535)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            val port = portText.toIntOrNull() ?: state.savedRelayPort
                            toggleWithPermission(true, port)
                        },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (isRunning) "应用端口" else "启动",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hubContainer(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            borderAlpha = 0.2f,
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "本地入口：http://127.0.0.1:$effectivePort",
                        style = MaterialTheme.typography.labelLarge.tabularNumbers,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "健康检查 GET /health · 模型目录 GET /v1/models · /v1/models/{id}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "4 协议全互联（含 2 跳互转）：/v1/chat/completions · /v1/responses · /v1/messages · /v1beta",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                com.accounthub.app.util.runSuspendCatching { onReadRelayToken() }
                                    .onSuccess { token -> onCopyText("POCKET_RELAY_TOKEN", token, true) }
                                    .onFailure { err ->
                                        onNotify("读取本地网关令牌失败：${err.message ?: "Keystore 异常"}")
                                    }
                            }
                        },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制令牌", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = {
                            haptics.click()
                            scope.launch {
                                testingHealth = true
                                try {
                                    val result = onCheckHealth(effectivePort)
                                    selfTestResult = result
                                    if (result.healthOk && result.modelsOk) haptics.confirm()
                                } finally {
                                    testingHealth = false
                                }
                            }
                        },
                        enabled = !testingHealth,
                        contentPadding = compactButtonPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (testingHealth) "自检中…" else "本地自检",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                selfTestResult?.let { result ->
                    val allOk = result.healthOk && result.modelsOk
                    Surface(
                        color = if (allOk) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (allOk) "自检通过" else "自检异常",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (allOk) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                            )
                            Text(
                                text = "/health: HTTP ${result.healthCode} · /v1/models: HTTP ${result.modelsCode}",
                                style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                color = if (allOk) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                            )
                            Text(
                                text = result.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (allOk) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                            )
                        }
                    }
                }
            }
        }

        item(key = "relay_pool_status_card", contentType = "relay_card") {
            var refreshTick by remember { mutableIntStateOf(0) }
            val runtimeMap = remember(logs.firstOrNull()?.traceId, isRunning, refreshTick) { onReadPoolStatus() }
            val hasAnyCooldown = runtimeMap.values.any { it.cooldownRemainingMs > 0L }
            val hasAnyInflight = runtimeMap.values.any { it.inflight > 0 }
            LaunchedEffect(isRunning, hasAnyCooldown, hasAnyInflight) {
                if (isRunning && (hasAnyCooldown || hasAnyInflight)) {
                    while (true) {
                        delay(1_000L)
                        refreshTick++
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 1, size = 3))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("已接入账号池（Round-Robin 均衡）", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "空闲多号自动轮询分摊请求，429 响应按 Retry-After 精准冷却。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (hasAnyCooldown) {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                onClearCooldown(null)
                                refreshTick++
                            },
                        ) {
                            Text("解除冷却")
                        }
                    }
                }
                if (relayAccounts.isEmpty()) {
                    Text(
                        text = "尚未开启任何反代账号。可在「账号池」编辑 API 账号 → 高级选项 → 开启「加入本地反代网关」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    relayAccounts.forEach { acc ->
                        val status = runtimeMap[acc.id]
                        val cooldownSec = ((status?.cooldownRemainingMs ?: 0L) + 999L) / 1000L
                        val inflight = status?.inflight ?: 0
                        val (statusLabel, statusBg, statusFg) = when {
                            cooldownSec > 0L -> Triple(
                                "冷却 ${cooldownSec}s",
                                MaterialTheme.colorScheme.errorContainer,
                                MaterialTheme.colorScheme.onErrorContainer,
                            )
                            inflight > 0 -> Triple(
                                "请求中 $inflight/${acc.concurrencyLimit}",
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            else -> Triple(
                                "就绪",
                                MaterialTheme.colorScheme.tertiaryContainer,
                                MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .hubContainer(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    borderAlpha = 0.22f,
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = acc.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "池：${acc.poolIds.joinToString(", ")} · 协议：${acc.enabledRoutes.joinToString("/") { it.displayLabel() }.ifBlank { "未选" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                    color = statusFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "config_exporter_card", contentType = "relay_card") {
            val targetScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 2, size = 3))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("外部客户端配置导出", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "导出模板仅引用环境变量 POCKET_RELAY_TOKEN，不包含明文令牌。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalFadingEdge(targetScroll)
                        .horizontalScroll(targetScroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExportTarget.entries.forEach { target ->
                        ExpressiveChip(
                            selected = selectedTarget == target,
                            onClick = { selectedTarget = target },
                            label = target.displayLabel(),
                        )
                    }
                }
                Text(
                    text = selectedTarget.pathHint(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                val exportGuide = remember(selectedTarget) {
                    guideForExportTarget(selectedTarget)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hubContainer(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            borderAlpha = 0.22f,
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = exportGuide.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    exportGuide.steps.forEachIndexed { idx, step ->
                        Text(
                            text = "${idx + 1}. $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    exportGuide.tips?.let { tip ->
                        Text(
                            text = "提示：$tip",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = exported.text.trimEnd(),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val exportBtnPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    FilledTonalButton(
                        onClick = { onCopyText(exported.filename, exported.text, false) },
                        contentPadding = exportBtnPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制内容", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.click()
                            onSaveConfigFile(exported.filename, exported.text)
                        },
                        contentPadding = exportBtnPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存文件", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item(key = "relay_logs_header", contentType = "section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("最近转发日志（仅元数据）", style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    text = "${logs.size} 条",
                    style = MaterialTheme.typography.labelMedium.tabularNumbers,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (logs.isEmpty()) {
            item(key = "relay_logs_empty", contentType = "empty_card") {
                Text(
                    text = "暂无反代请求记录。启动网关并发起本地请求后，此处会分别记录请求别名与实际计量模型。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .hubContainer(shape = HubShapes.staticByIndex(index = 0, size = 1))
                        .padding(16.dp),
                )
            }
        } else {
            itemsIndexed(
                items = logs,
                key = { _, item -> item.traceId },
                contentType = { _, _ -> "relay_log_card" },
            ) { index, log ->
                RelayLogCard(
                    log = log,
                    shape = HubShapes.staticByIndex(index = index, size = logs.size),
                )
            }
        }
    }
}

@Composable
private fun RelayLogCard(log: RelayLog, shape: Shape) {
    val isOk = log.statusCode in 200..299
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .hubContainer(shape = shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = if (isOk) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = "${log.statusCode}",
                        style = MaterialTheme.typography.labelSmall.tabularNumbers.copy(fontWeight = FontWeight.Bold),
                        color = if (isOk) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = log.route,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${formatLogTime(log.timestamp)} · ${log.latencyMs}ms",
                style = MaterialTheme.typography.labelSmall.tabularNumbers,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        Text(
            text = "请求别名：${log.requestedAlias.ifBlank { "-" }}  →  实际计量：${log.resolvedModel.ifBlank { "-" }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "用量：输入 ${log.promptTokens} tok · 输出 ${log.completionTokens} tok",
            style = MaterialTheme.typography.labelSmall.tabularNumbers,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
