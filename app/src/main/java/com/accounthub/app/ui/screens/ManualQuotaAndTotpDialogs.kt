package com.accounthub.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.MonetaryBalance
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.ui.components.formatBalance
import com.accounthub.app.ui.components.formatTokenCount
import com.accounthub.app.ui.theme.tabularNumbers
import com.accounthub.app.util.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualQuotaDialog(
    account: Account,
    preset: ProviderPreset?,
    onRecord: (QuotaWindow) -> Unit,
    onDismiss: () -> Unit,
) {
    val presetQuotas = preset?.quotas.orEmpty()
    var selectedId by remember(account.id) { mutableStateOf(presetQuotas.firstOrNull()?.id ?: "manual") }
    var label by remember(account.id) { mutableStateOf(presetQuotas.firstOrNull()?.label ?: "5小时额度") }
    var tone by remember(account.id) { mutableStateOf(presetQuotas.firstOrNull()?.tone ?: "primary") }
    var periodMs by remember(account.id) { mutableStateOf(presetQuotas.firstOrNull()?.periodMs) }
    var percent by remember(account.id) { mutableFloatStateOf(100f) }
    var resetHoursText by remember(account.id) {
        mutableStateOf(
            presetQuotas.firstOrNull()?.periodMs?.let { (it / 3_600_000L).toString() }.orEmpty(),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("记录额度 · ${account.title}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (presetQuotas.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presetQuotas.forEach { template ->
                            FilterChip(
                                selected = selectedId == template.id,
                                onClick = {
                                    selectedId = template.id
                                    label = template.label
                                    tone = template.tone
                                    periodMs = template.periodMs
                                    resetHoursText = template.periodMs?.let { (it / 3_600_000L).toString() }.orEmpty()
                                },
                                label = { Text(template.label) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("额度窗口名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("剩余比例", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${percent.roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium.tabularNumbers,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = percent,
                    onValueChange = { percent = it },
                    valueRange = 0f..100f,
                )
                OutlinedTextField(
                    value = resetHoursText,
                    onValueChange = { resetHoursText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("距离重置（小时，可选）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "手动录入将标记为「估算」，已有固定周期时会在到期后本地推进窗口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = label.isNotBlank(),
                onClick = {
                    val trimmedLabel = label.trim().ifBlank { return@Button }
                    val hours = resetHoursText.toDoubleOrNull()?.takeIf { it > 0 }
                    val resetAt = hours?.let { System.currentTimeMillis() + (it * 3_600_000.0).toLong() }
                    onRecord(
                        QuotaWindow(
                            id = selectedId.ifBlank { trimmedLabel },
                            label = trimmedLabel,
                            percent = percent.roundToInt().coerceIn(0, 100),
                            resetAtEpochMs = resetAt,
                            confidenceSource = QuotaSource.ESTIMATED,
                            tone = tone,
                            periodMs = periodMs,
                        ),
                    )
                },
            ) {
                Text("保存记录")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
fun TotpDialog(
    account: Account,
    onGenerateTotp: suspend (String, Long) -> String,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var code by remember(account.id) { mutableStateOf<String?>(null) }
    var error by remember(account.id) { mutableStateOf<String?>(null) }
    var remainingSeconds by remember(account.id) { mutableIntStateOf(30) }
    var copiedRecently by remember(account.id) { mutableStateOf(false) }

    LaunchedEffect(account.id) {
        while (true) {
            val nowMs = System.currentTimeMillis()
            val nowSec = nowMs / 1000L
            remainingSeconds = (30 - (nowSec % 30)).toInt()
            runSuspendCatching { onGenerateTotp(account.id, nowSec) }
                .onSuccess {
                    code = it
                    error = null
                }
                .onFailure {
                    code = null
                    error = "未配置有效的 TOTP 密钥，请在编辑账号中录入 Base32 密钥。"
                }
            val delayMs = (1000L - (nowMs % 1000L) + 15L).coerceIn(50L, 1050L)
            delay(delayMs)
        }
    }

    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(2_000L)
            copiedRecently = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("2FA 动态验证码 · ${account.title}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    val formatted = code?.let {
                        if (it.length == 6) "${it.substring(0, 3)} ${it.substring(3)}" else it
                    } ?: "--- ---"
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 20.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = formatted,
                                style = MaterialTheme.typography.headlineSmall.tabularNumbers.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            LinearProgressIndicator(
                                progress = { remainingSeconds / 30f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(99.dp)),
                            )
                            Text(
                                text = "${remainingSeconds}s 后刷新",
                                style = MaterialTheme.typography.labelMedium.tabularNumbers,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    code?.let { raw ->
                        FilledTonalButton(
                            onClick = {
                                onCopy(raw)
                                copiedRecently = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (copiedRecently) "已复制到剪贴板" else "复制 6 位验证码")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
fun BalanceEstimateDialog(
    account: Account,
    balances: List<MonetaryBalance>,
    discoveredModels: List<String>,
    onEstimate: suspend (String, String, String, Double) -> Map<String, Long>,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var provider by remember(account.id) { mutableStateOf(account.presetId) }
    var model by remember(account.id) {
        mutableStateOf(
            discoveredModels.firstOrNull()
                ?: account.modelAliases.keys.firstOrNull()
                ?: "deepseek-chat",
        )
    }
    var outputShare by remember(account.id) { mutableFloatStateOf(0.25f) }
    var loading by remember(account.id) { mutableStateOf(false) }
    var results by remember(account.id) { mutableStateOf<Map<String, Long>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("余额折算 Token · ${account.title}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "当前余额：${balances.joinToString(" · ") { formatBalance(it) }}",
                    style = MaterialTheme.typography.labelLarge.tabularNumbers,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedTextField(
                    value = provider,
                    onValueChange = { provider = it },
                    label = { Text("Models.dev 平台标识（如 deepseek / openai）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型 ID 或别名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("输出 Token 占比", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${(outputShare * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge.tabularNumbers,
                    )
                }
                Slider(
                    value = outputShare,
                    onValueChange = { outputShare = it },
                    valueRange = 0f..1f,
                )
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            loading = true
                            try {
                                results = runSuspendCatching {
                                    onEstimate(account.id, provider.trim(), model.trim(), outputShare.toDouble())
                                }.getOrDefault(emptyMap())
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading && provider.isNotBlank() && model.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(if (loading) "正在获取公开费率…" else "按公开费率折算")
                }
                results?.let { map ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (map.isEmpty()) {
                                Text(
                                    text = "未匹配到同币种公开费率（Models.dev 报价为 USD），原币种余额保持不变。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text("余额折算结果（与额度窗口分开呈现）", style = MaterialTheme.typography.labelSmall)
                                map.forEach { (currency, tokens) ->
                                    Text(
                                        text = "$currency → ${formatTokenCount(tokens)}",
                                        style = MaterialTheme.typography.titleMedium.tabularNumbers,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}
