package com.accounthub.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.channel.ChannelSignIn
import com.accounthub.app.domain.channel.OAuthSpec
import com.accounthub.app.ui.components.AdaptivePair
import com.accounthub.app.ui.components.inlineTextWidth
import com.accounthub.app.ui.theme.LocalHubDensity

/**
 * 订阅通道的登录区。
 *
 * 三种流程共用一个组件：按 [step] 的类型分支，而不是给每个通道各写一套界面。
 * 只在通道（[Channel.of] 非空）的账号上出现。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelSignInSection(
    channel: Channel,
    step: ChannelSignIn?,
    region: String?,
    signedIn: Boolean,
    onStart: () -> Unit,
    onVerify: () -> Unit,
    onSubmitCode: (String) -> Unit,
    onSubmitToken: (String) -> Unit,
    onSetRegion: (String?) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCancel: () -> Unit,
    onCopyText: (String, String) -> Unit,
) {
    var confirm by remember(channel, region, step) { mutableStateOf<String?>(null) }
    confirm?.let { action ->
        val verify = action == "verify"
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (verify) "验证调用" else "切换区域") },
            text = { Text(if (verify) "将向上游发送真实请求，可能消耗额度或产生费用。" else "将清除当前登录凭证和模型缓存，切换后需要重新登录。") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (verify) onVerify() else onSetRegion(action.ifEmpty { null })
                }) { Text("继续") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
        )
    }
    var codeInput by remember(step) { mutableStateOf("") }
    var tokenInput by remember(step) { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LocalHubDensity.current.rowSpacing),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SelectionContainer {
                    Column {
                        Text("${channel.displayName} 订阅登录", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = channel.oauth.summary(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val busy = step == ChannelSignIn.Starting || step is ChannelSignIn.AwaitingCode ||
                step is ChannelSignIn.AwaitingDevice ||
                step is ChannelSignIn.AwaitingPoll
            val verificationFailed = (step as? ChannelSignIn.Done)?.verification is ChannelSignIn.Verification.Failed
            if (signedIn && !busy && !verificationFailed && step !is ChannelSignIn.Failed) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "已保存凭证",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // 分区域：只有分了国内 / 国际的通道才显示。
        if (channel.upstream.regionBases.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(null) + channel.upstream.regionBases.keys).forEach { option ->
                    FilterChip(
                        selected = region == option,
                        onClick = {
                            if (region != option) {
                                if (signedIn) confirm = option.orEmpty() else onSetRegion(option)
                            }
                        },
                        label = { Text(option?.let(::regionLabel) ?: "默认区") },
                    )
                }
                CopyAccountValue("账号区域", region?.let(::regionLabel) ?: "默认区", onCopyText)
            }
        }

        when (step) {
            ChannelSignIn.Starting -> {
                Text("正在处理授权…", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("取消") }
            }

            null, ChannelSignIn.Idle, is ChannelSignIn.Done, is ChannelSignIn.Failed -> {
                if (step is ChannelSignIn.Failed) {
                    CopyableAccountText("授权错误", step.reason, onCopyText, color = MaterialTheme.colorScheme.error)
                }
                if (step is ChannelSignIn.Done) {
                    val detail = when (val verification = step.verification) {
                        ChannelSignIn.Verification.Pending -> "凭证已保存，尚未验证调用"
                        ChannelSignIn.Verification.NeedsModel -> "凭证已保存，配置模型后可验证"
                        ChannelSignIn.Verification.Checking -> "凭证已保存，正在验证调用"
                        ChannelSignIn.Verification.Passed -> "调用验证通过"
                        is ChannelSignIn.Verification.Failed -> "凭证已保存，调用验证失败：${verification.reason}"
                    }
                    CopyableAccountText("调用验证结果", detail, onCopyText)
                }
                if (signedIn && (step as? ChannelSignIn.Done)?.verification != ChannelSignIn.Verification.Checking) {
                    TextButton(onClick = { confirm = "verify" }) { Text("验证调用") }
                }
                OutlinedButton(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (signedIn) "重新登录" else "开始登录",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            is ChannelSignIn.AwaitingCode -> {
                Text(
                    text = "1. 打开授权页登录\n2. 浏览器会跳到打不开的 localhost 页面\n3. 把地址栏整条地址复制回来",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { onOpenUrl(step.authorizationUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("打开授权页", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    label = { Text("完整回调地址") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
                AdaptivePair(
                    minimumCellWidth = inlineTextWidth("完成", MaterialTheme.typography.labelLarge) + 48.dp,
                    first = { cell ->
                        OutlinedButton(
                            onClick = { onSubmitCode(codeInput) },
                            enabled = codeInput.isNotBlank(),
                            modifier = cell.heightIn(min = 48.dp),
                        ) { Text("完成") }
                    },
                    second = { cell ->
                        OutlinedButton(onClick = onCancel, modifier = cell.heightIn(min = 48.dp)) { Text("取消") }
                    },
                )
            }

            is ChannelSignIn.AwaitingDevice -> {
                Text(
                    text = "在任意设备打开下面的地址，输入代码完成授权。App 会自动等待。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = step.challenge.userCode,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                    )
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                OutlinedButton(
                    onClick = { onOpenUrl(step.challenge.verificationUri) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("打开授权页", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("取消") }
            }

            is ChannelSignIn.AwaitingPoll -> {
                Text(
                    text = "1. 点下面按钮打开授权页，用浏览器登录\n2. 授权完成后回到 App，会自动拿到登录态\n3. 一直没反应就重新发起，或直接粘贴 token",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "等待网页授权…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = { onOpenUrl(step.authorizationUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("打开授权页", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("或直接粘贴 access token") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { onSubmitToken(tokenInput) },
                    enabled = tokenInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("用这个 token") }
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("取消") }
            }

            is ChannelSignIn.AwaitingToken -> {
                Text(
                    text = "从官方客户端取出 ${step.label} 粘到下面。取法见「导入说明」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text(step.label) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { onSubmitToken(tokenInput) },
                    enabled = tokenInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("保存并验证") }
            }
        }
    }
}

@Composable
internal fun CopyAccountValue(label: String, value: String, onCopyText: (String, String) -> Unit) {
    IconButton(onClick = { onCopyText(label, value) }, enabled = value.isNotBlank()) {
        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制$label", modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun CopyableAccountText(
    label: String,
    text: String,
    onCopyText: (String, String) -> Unit,
    color: Color = Color.Unspecified,
    clipboardText: String = text,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(text, color = color, style = MaterialTheme.typography.bodySmall)
        }
        CopyAccountValue(label, clipboardText, onCopyText)
    }
}

private fun OAuthSpec.summary(): String = when (this) {
    is OAuthSpec.PkceLoopback -> "官方客户端 OAuth（PKCE 回环）"
    is OAuthSpec.DeviceCode -> "设备码登录"
    is OAuthSpec.PkcePoll -> "官方客户端 OAuth（浏览器授权）"
    is OAuthSpec.ManualToken -> "从官方客户端粘贴 token"
}

private fun regionLabel(key: String): String = when (key) {
    "intl" -> "国际区"
    "cn" -> "国内区"
    else -> key
}
