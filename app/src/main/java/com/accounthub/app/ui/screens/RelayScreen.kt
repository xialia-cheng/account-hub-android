package com.accounthub.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.accounthub.app.domain.export.ConfigExporter
import com.accounthub.app.domain.export.ExportTarget
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.ui.AccountHubUiState
import com.accounthub.app.ui.RelayProgress
import com.accounthub.app.ui.RelaySelfTestResult
import com.accounthub.app.ui.components.AdaptivePair
import com.accounthub.app.ui.components.ExpressiveChip
import com.accounthub.app.ui.components.HubDisclosureRow
import com.accounthub.app.ui.components.HubMotion
import com.accounthub.app.ui.components.HubShapes
import com.accounthub.app.ui.components.displayLabel
import com.accounthub.app.ui.components.formatLogTime
import com.accounthub.app.ui.components.guideForExportTarget
import com.accounthub.app.ui.components.horizontalFadingEdge
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.components.inlineTextWidth
import com.accounthub.app.ui.components.pathHint
import com.accounthub.app.ui.components.rememberHubHaptics
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val RelaySelfTestSaver = listSaver<RelaySelfTestResult?, Any>(
    save = { result ->
        if (result == null) {
            emptyList()
        } else {
            listOf(result.healthOk, result.healthCode, result.modelsOk, result.modelsCode, result.modelCount, result.detail)
        }
    },
    restore = { values ->
        if (values.isEmpty()) {
            null
        } else {
            RelaySelfTestResult(
                healthOk = values[0] as Boolean,
                healthCode = values[1] as Int,
                modelsOk = values[2] as Boolean,
                modelsCode = values[3] as Int,
                modelCount = values[4] as Int,
                detail = values[5] as String,
            )
        }
    },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelayScreen(
    state: AccountHubUiState,
    logs: List<RelayLog>,
    onToggleRelay: (Boolean, Int) -> Unit,
    onVerifyUpstream: (String) -> Unit,
    onDiscoverModels: (String) -> Unit,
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
    var verifyId by remember { mutableStateOf<String?>(null) }
    state.allAccounts.firstOrNull { it.id == verifyId && it.relayEnabled }?.let { account ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { verifyId = null },
            title = { Text("验证上游调用") },
            text = { Text("将使用 ${account.title} 发送真实请求，可能消耗额度或产生费用。") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    verifyId = null
                    onVerifyUpstream(account.id)
                }) { Text("验证") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { verifyId = null }) { Text("取消") } },
        )
    }
    val runningPort = state.runningRelayPort
    val isRunning = runningPort != null
    val busy = state.relayProgress != null
    var portText by rememberSaveable(runningPort, state.savedRelayPort) {
        mutableStateOf((runningPort ?: state.savedRelayPort).toString())
    }
    var selectedTarget by rememberSaveable { mutableStateOf(ExportTarget.WORKBUDDY) }
    var showConnectionOptions by rememberSaveable { mutableStateOf(false) }
    var showPool by rememberSaveable { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }
    var showLogs by rememberSaveable { mutableStateOf(false) }
    var showHealth by rememberSaveable { mutableStateOf(false) }
    var testingHealth by remember { mutableStateOf(false) }
    var selfTestResult by rememberSaveable(runningPort, state.savedRelayPort, stateSaver = RelaySelfTestSaver) {
        mutableStateOf<RelaySelfTestResult?>(null)
    }

    var notificationDenied by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationDenied = !granted }

    fun toggleWithPermission(active: Boolean, port: Int) {
        if (busy) return
        haptics.click()
        if (active && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) notificationDenied = false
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
        contentPadding = PaddingValues(start = density.pagePadding, end = density.pagePadding, top = 4.dp, bottom = density.pagePadding),
        verticalArrangement = Arrangement.spacedBy(density.cardSpacing),
    ) {
        item(key = "relay_control_card", contentType = "relay_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = density.rowSpacing),
                verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (isRunning && !busy) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.tertiary, CircleShape))
                            Text(
                                text = when (state.relayProgress) {
                                    RelayProgress.STARTING -> "启动中"
                                    RelayProgress.STOPPING -> "停止中"
                                    null -> if (isRunning) "运行中" else "已停止"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                        Text(
                            text = "已接入 ${relayAccounts.size} 个账号",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    RelaySwitch(
                        enabled = !busy,
                        checked = isRunning,
                        onCheckedChange = { active ->
                            val port = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
                            if (!active || port != null) {
                                toggleWithPermission(active, port ?: state.savedRelayPort)
                            } else {
                                showConnectionOptions = true
                            }
                        },
                    )
                }

                state.relayError?.let { error ->
                    Text(error, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { onCopyText("本地网关错误", error, false) }) { Text("复制错误") }
                }

                val notificationWarning = "通知权限未开启，系统可能限制应用在后台持续运行。"
                val warningMessage = state.relayForegroundWarning ?: notificationWarning.takeIf { isRunning && notificationDenied }
                warningMessage?.let { warning ->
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

                val relayAddress = "http://127.0.0.1:${runningPort ?: state.savedRelayPort}/v1"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = relayAddress,
                        style = MaterialTheme.typography.bodyMedium.tabularNumbers,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onCopyText("本地接口地址", relayAddress, false) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制本地接口地址", modifier = Modifier.size(18.dp))
                    }
                }

                TextButton(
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
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制令牌")
                }
            }
        }

        item(key = "relay_options", contentType = "relay_card") {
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
            val targetScroll = rememberScrollState()
            Column(
                modifier = Modifier.fillMaxWidth()
                    .padding(vertical = density.rowSpacing),
                verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
            ) {
                HubDisclosureRow("本地自检", selfTestResult?.let { if (it.healthOk && it.modelsOk) "通过" else "异常" }, showHealth) {
                    showHealth = !showHealth
                }
                if (showHealth) {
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
                                    text = if (allOk) "本地接口正常 · ${result.modelCount} 个模型，未测试上游" else "自检异常",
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
                    TextButton(
                        onClick = {
                            haptics.click()
                            scope.launch {
                                testingHealth = true
                                try {
                                    val result = onCheckHealth(runningPort ?: state.savedRelayPort)
                                    selfTestResult = result
                                    if (result.healthOk && result.modelsOk) haptics.confirm()
                                } finally {
                                    testingHealth = false
                                }
                            }
                        },
                        enabled = !testingHealth,
                        contentPadding = compactButtonPadding,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (testingHealth) "自检中…" else "运行自检",
                        )
                    }
                }
                HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
                HubDisclosureRow("端口与接口", null, showConnectionOptions) { showConnectionOptions = !showConnectionOptions }
                if (showConnectionOptions) {
                    val editedPort = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text("本地端口") },
                        supportingText = { Text("1024–65535") },
                        isError = editedPort == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FilledTonalButton(
                        onClick = { editedPort?.let { toggleWithPermission(true, it) } },
                        enabled = editedPort != null && !busy,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(if (isRunning) "应用端口" else "应用端口并启动") }
                    Text(
                        "仅监听本机 · /health · /v1/models · /v1/chat/completions · /v1/responses · /v1/messages · /v1beta",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
                val poolValue = "${relayAccounts.size} 个账号" + if (hasAnyCooldown) " · 有账号冷却" else ""
                HubDisclosureRow("反代账号池", poolValue, showPool) { showPool = !showPool }
                if (showPool) {
                    if (hasAnyCooldown) {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                onClearCooldown(null)
                                refreshTick++
                            },
                        ) { Text("解除冷却") }
                    }
                    if (relayAccounts.isEmpty()) {
                        Text(
                            text = "尚未开启任何反代账号。可在「账号池」编辑 API 账号 → 高级选项 → 开启「加入本地反代网关」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        relayAccounts.forEach { acc ->
                            val last = logs.firstOrNull { it.accountId == acc.id }
                            val channel = com.accounthub.app.domain.channel.Channel.of(acc.presetId)
                            val step = state.channelSignIn[acc.id]
                            val verification = (step as? com.accounthub.app.domain.channel.ChannelSignIn.Done)?.verification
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
                                    when {
                                        state.credentialPresence[acc.id] != true -> "待授权"
                                        acc.id in state.probeErrors -> "探测异常"
                                        else -> "空闲"
                                    },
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
                            val evidence = when {
                                step is com.accounthub.app.domain.channel.ChannelSignIn.Failed -> step.reason
                                verification is com.accounthub.app.domain.channel.ChannelSignIn.Verification.Checking -> "正在验证"
                                verification is com.accounthub.app.domain.channel.ChannelSignIn.Verification.Failed -> verification.reason
                                verification is com.accounthub.app.domain.channel.ChannelSignIn.Verification.NeedsModel -> "请先选择模型"
                                verification is com.accounthub.app.domain.channel.ChannelSignIn.Verification.Passed -> "上次调用验证通过"
                                acc.id in state.probeErrors -> "上次探测失败"
                                else -> "尚未验证调用"
                            }
                            Text(evidence, style = MaterialTheme.typography.bodySmall)
                            if (last != null) Text("最近转发 ${formatLogTime(last.timestamp)} · HTTP ${last.statusCode}", style = MaterialTheme.typography.bodySmall.tabularNumbers)
                            if (state.credentialPresence[acc.id] == true) {
                                androidx.compose.material3.TextButton(
                                    enabled = acc.id !in state.probingAccountIds && verification !is com.accounthub.app.domain.channel.ChannelSignIn.Verification.Checking,
                                    onClick = { if (channel != null) verifyId = acc.id else onDiscoverModels(acc.id) },
                                ) { Text(if (channel != null) "验证上游调用" else "刷新模型目录") }
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
                HubDisclosureRow("第三方应用配置导出", null, showExport) { showExport = !showExport }
                if (showExport) {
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
                    val exportBtnPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    AdaptivePair(
                        minimumCellWidth = inlineTextWidth("复制内容", MaterialTheme.typography.labelLarge) + 48.dp,
                        first = { cell ->
                            FilledTonalButton(
                                onClick = { onCopyText(exported.filename, exported.text, false) },
                                contentPadding = exportBtnPadding,
                                modifier = cell.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("复制内容")
                            }
                        },
                        second = { cell ->
                            OutlinedButton(
                                onClick = {
                                    haptics.click()
                                    onSaveConfigFile(exported.filename, exported.text)
                                },
                                contentPadding = exportBtnPadding,
                                modifier = cell.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("保存文件")
                            }
                        },
                    )
                }
            }
        }

        item(key = "relay_logs_header", contentType = "section_header") {
            HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
            HubDisclosureRow("最近转发日志", "${logs.size} 条", showLogs) { showLogs = !showLogs }
        }

        if (!showLogs) return@LazyColumn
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
    val density = LocalHubDensity.current
    var expanded by rememberSaveable(log.traceId) { mutableStateOf(false) }
    val value = "${log.statusCode} · ${log.latencyMs}ms"
    Column(
        modifier = Modifier.fillMaxWidth()
            .hubContainer(shape = shape)
            .padding(horizontal = density.cardPadding),
    ) {
        HubDisclosureRow(
            label = log.resolvedModel.ifBlank { log.requestedAlias.ifBlank { "未解析模型" } },
            value = value,
            expanded = expanded,
            onToggle = { expanded = !expanded },
        )
        if (expanded) {
            HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
            Column(
                modifier = Modifier.padding(vertical = density.rowSpacing),
                verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
            ) {
                Text(
                    "${log.route} · ${formatLogTime(log.timestamp)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
                Text("请求别名 ${log.requestedAlias.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall)
                Text("输入 ${log.promptTokens} · 输出 ${log.completionTokens} Token", style = MaterialTheme.typography.bodySmall.tabularNumbers)
            }
        }
    }
}

@Composable
private fun RelaySwitch(checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val travel = 20.dp
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val currentChange by androidx.compose.runtime.rememberUpdatedState(onCheckedChange)
    var dragFraction by remember(checked, enabled) { mutableStateOf<Float?>(null) }
    val restingOffset by animateDpAsState(
        targetValue = dragFraction?.let { travel * it } ?: if (checked) travel else 0.dp,
        animationSpec = if (dragFraction == null) tween(160, easing = HubMotion.FancyTransitionEasing) else snap(),
        label = "relayThumb",
    )
    val outline = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .semantics { contentDescription = "本地网关" }
            .pointerInput(checked, enabled, direction) {
                if (!enabled) return@pointerInput
                val travelPx = travel.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { dragFraction = if (checked) 1f else 0f },
                    onDragCancel = { dragFraction = null },
                    onDragEnd = {
                        val target = (dragFraction ?: if (checked) 1f else 0f) >= 0.5f
                        dragFraction = null
                        if (target != checked) currentChange(target)
                    },
                ) { change, delta ->
                    change.consume()
                    dragFraction = ((dragFraction ?: 0f) + delta * direction / travelPx).coerceIn(0f, 1f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .background(if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                .border(androidx.compose.ui.unit.Dp.Hairline, if (checked) MaterialTheme.colorScheme.primary else outline, CircleShape)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier.offset(x = dragFraction?.let { travel * it } ?: restingOffset)
                    .size(20.dp)
                    .background(if (checked) MaterialTheme.colorScheme.onPrimary else ink, CircleShape),
            )
        }
    }
}
