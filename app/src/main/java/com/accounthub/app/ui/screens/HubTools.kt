package com.accounthub.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.accounthub.app.domain.channel.ChannelSignIn
import com.accounthub.app.domain.mail.MailStatus
import com.accounthub.app.domain.mail.MailboxHealth
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.Category
import com.accounthub.app.ui.AccountHubUiState
import java.text.DateFormat
import java.util.Date

internal fun AccountHubUiState.mailStatus(id: String) =
    mailConfigs[id]?.let { (mailHealth[id] ?: MailboxHealth()).status(it) }

internal fun AccountHubUiState.condition(account: Account): String {
    val id = account.id
    val step = channelSignIn[id]
    return when {
        probeErrors[id] != null || step is ChannelSignIn.Failed || (step as? ChannelSignIn.Done)?.verification is ChannelSignIn.Verification.Failed -> "异常"
        account.category == Category.EMAIL -> when (mailStatus(id)) {
            MailStatus.READY, MailStatus.INBOX -> "正常"
            MailStatus.AUTHORIZE, MailStatus.EXPIRED -> "待授权"
            MailStatus.PARTIAL, MailStatus.ERROR, MailStatus.LOCKED -> "异常"
            MailStatus.UNKNOWN, MailStatus.CHECKING -> "待验证"
            else -> "待配置"
        }
        credentialPresence[id] != true -> "待配置"
        (step as? ChannelSignIn.Done)?.verification == ChannelSignIn.Verification.Passed || (com.accounthub.app.domain.channel.Channel.of(account.presetId) == null && quotaResults[id] != null) -> "正常"
        else -> "待验证"
    }
}

internal fun AccountHubUiState.organize(filter: String, order: String): List<Account> {
    val visible = accounts.filter {
        when (filter) {
            "全部" -> true
            "即将到期" -> it.expiryDateEpochMs?.let { end -> end in clockNowMs..(clockNowMs + 7 * 86400000L) } == true
            else -> condition(it) == filter
        }
    }
    return when (order) {
        "最近使用" -> visible.sortedByDescending { it.lastUsedAt }
        "最近添加" -> visible.sortedByDescending { it.createdAt }
        "名称" -> visible.sortedBy { it.title.lowercase() }
        "分组" -> visible.sortedBy { it.customGroup }
        "到期时间" -> visible.sortedBy { it.expiryDateEpochMs ?: Long.MAX_VALUE }
        else -> visible
    }
}

@Composable
internal fun HubTools(
    state: AccountHubUiState,
    close: () -> Unit,
    open: (Account) -> Unit,
    configure: (Account) -> Unit,
    diagnose: (String) -> Unit,
    importMail: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("快捷查信") }
    val list = state.allAccounts.filter { account ->
        (if (mode == "本地验证器") account.authType == com.accounthub.app.domain.model.AuthType.WEB_TOTP && account.id in state.verifierIds else account.category == Category.EMAIL) &&
            (account.title.contains(query, true) || state.mailConfigs[account.id]?.username?.contains(query, true) == true)
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("邮箱工具箱") },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                item {
                    val choices = listOf("快捷查信", "邮箱诊断", "本地验证器")
                    ImportChoice("工具", choices.associateWith { it }, mode) { mode = it }
                    OutlinedTextField(query, { query = it }, label = { Text("搜索已有账号") }, singleLine = true)
                    if (mode == "邮箱诊断") Text("检查收件与 SMTP 登录，不发送邮件。")
                    if (list.isEmpty()) Text(if (mode == "本地验证器") "未找到已配置动态验证的账号" else "没有匹配的邮箱")
                }
                items(list, key = { it.id }) { account ->
                    val id = account.id
                    val config = state.mailConfigs[id]
                    val health = state.mailHealth[id]
                    Column(Modifier.fillMaxWidth()) {
                        Text(account.title)
                        if (mode != "本地验证器") {
                            Text(state.mailStatus(id)?.label ?: "待配置")
                            if (mode == "邮箱诊断") {
                                fun result(ok: Boolean?) = when (ok) {
                                    true -> "正常"
                                    false -> "失败"
                                    null -> "未检测"
                                }
                                Text("收件 ${result(health?.received)} · 发件 ${result(health?.sent)}")
                                health?.inboxError?.let { Text("收件 · $it") }
                                health?.smtpError?.let { Text("发件 · $it") }
                                if (health != null && health.lastCheck > 0) Text(DateFormat.getDateTimeInstance().format(Date(health.lastCheck)))
                            }
                        }
                        FlowRow {
                            if (mode == "本地验证器" || config?.authorized == true && config.server != null) {
                                if (mode == "邮箱诊断") {
                                    TextButton(enabled = health?.checking != true, onClick = { diagnose(id) }) { Text("检测") }
                                } else {
                                    TextButton(onClick = { open(account) }) { Text(if (mode == "本地验证器") "查看动态码" else "打开收件箱") }
                                }
                            }
                            if (mode != "本地验证器") TextButton(onClick = { configure(account) }) { Text("配置") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = importMail) { Text("导入与模板") } },
        dismissButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}
