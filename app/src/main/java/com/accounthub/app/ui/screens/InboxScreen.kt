package com.accounthub.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.MailCapacity
import com.accounthub.app.domain.adapter.MailCursor
import com.accounthub.app.domain.adapter.MailHeader
import com.accounthub.app.domain.adapter.MailPage
import com.accounthub.app.domain.adapter.OAuthConfiguration
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.formatKiB
import com.accounthub.app.ui.components.formatTimestamp
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import kotlinx.coroutines.launch

private data class AccountMailboxState(
    val items: List<MailHeader> = emptyList(),
    val cursor: MailCursor? = null,
    val capacities: List<MailCapacity> = emptyList(),
    val error: String? = null,
    val loadedOnce: Boolean = false,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InboxScreen(
    accounts: List<Account>,
    presetsById: Map<String, ProviderPreset>,
    onFetchInbox: suspend (String, MailCursor?) -> MailPage,
    onFetchCapacity: suspend (String) -> List<MailCapacity>,
    onSendMail: suspend (String, List<String>, String, String) -> Unit,
    onStartOAuth: (String, OAuthConfiguration) -> Unit,
    onOpenConsole: (String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    val scope = rememberCoroutineScope()
    val emailAccounts = remember(accounts) { accounts.filter { it.category == Category.EMAIL } }
    var selectedAccountId by remember(emailAccounts) {
        mutableStateOf(emailAccounts.firstOrNull()?.id)
    }
    if (selectedAccountId != null && emailAccounts.none { it.id == selectedAccountId }) {
        selectedAccountId = emailAccounts.firstOrNull()?.id
    }

    val mailboxStates = remember { mutableStateMapOf<String, AccountMailboxState>() }
    var loadingAccountId by remember { mutableStateOf<String?>(null) }
    var showComposeDialog by remember { mutableStateOf(false) }
    var showOAuthDialog by remember { mutableStateOf(false) }

    val selectedAccount = emailAccounts.firstOrNull { it.id == selectedAccountId }
    val selectedPreset = selectedAccount?.let { presetsById[it.presetId] }
    val currentMailbox = selectedAccountId?.let { mailboxStates[it] } ?: AccountMailboxState()
    val isLoading = loadingAccountId != null && loadingAccountId == selectedAccountId

    fun refreshSelected(fullReload: Boolean = false) {
        val account = selectedAccount ?: return
        if (selectedPreset?.mail == null) return
        scope.launch {
            loadingAccountId = account.id
            val existing = mailboxStates[account.id] ?: AccountMailboxState()
            val cursor = if (fullReload) null else existing.cursor
            runCatching { onFetchInbox(account.id, cursor) }
                .onSuccess { page ->
                    val uidValidityChanged = existing.cursor != null &&
                        existing.cursor.uidValidity != page.cursor.uidValidity
                    val mergedItems = if (fullReload || existing.cursor == null || uidValidityChanged) {
                        page.items.sortedByDescending(MailHeader::uid)
                    } else {
                        (page.items + existing.items)
                            .distinctBy(MailHeader::uid)
                            .sortedByDescending(MailHeader::uid)
                    }
                    mailboxStates[account.id] = existing.copy(
                        items = mergedItems,
                        cursor = page.cursor,
                        error = null,
                        loadedOnce = true,
                    )
                }
                .onFailure { err ->
                    mailboxStates[account.id] = existing.copy(
                        error = err.message ?: "无法连接邮箱服务器，请检查凭据或授权状态",
                        loadedOnce = true,
                    )
                }
            loadingAccountId = null
        }
    }

    fun checkCapacity() {
        val account = selectedAccount ?: return
        if (selectedPreset?.mail == null) return
        scope.launch {
            loadingAccountId = account.id
            val existing = mailboxStates[account.id] ?: AccountMailboxState()
            runCatching { onFetchCapacity(account.id) }
                .onSuccess { caps ->
                    mailboxStates[account.id] = existing.copy(capacities = caps, error = null)
                    if (caps.isEmpty()) {
                        onNotify("该邮箱服务器未返回 IMAP QUOTA 容量信息")
                    }
                }
                .onFailure { err ->
                    onNotify(err.message ?: "查询邮箱容量失败")
                }
            loadingAccountId = null
        }
    }

    LaunchedEffect(selectedAccount?.id) {
        val account = selectedAccount ?: return@LaunchedEffect
        val existing = mailboxStates[account.id]
        if (selectedPreset?.mail != null && existing?.loadedOnce != true) {
            refreshSelected(fullReload = false)
        }
    }

    if (emailAccounts.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MailOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                    )
                    Text("尚未添加邮箱账号", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "可在账号池添加 Gmail（应用专用密码免谷歌云）、Outlook、QQ、网易 163/126 等邮箱后在此收发。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(density.cardSpacing),
    ) {
        item(key = "email_account_selector") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                emailAccounts.forEach { account ->
                    FilterChip(
                        selected = account.id == selectedAccountId,
                        onClick = { selectedAccountId = account.id },
                        label = { Text(account.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = {
                            ProviderIconBadge(
                                presetId = account.presetId,
                                category = account.category,
                                size = 20.dp,
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
        }

        if (selectedAccount != null) {
            item(key = "mailbox_actions") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(),
                ) {
                    Column(
                        modifier = Modifier.padding(density.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val hasMailProtocol = selectedPreset?.mail != null
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedPreset?.name ?: selectedAccount.presetId,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = selectedAccount.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selectedAccount.authType == AuthType.OAUTH2) {
                                FilledTonalButton(
                                    onClick = { showOAuthDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("OAuth 授权")
                                }
                            }
                        }

                        if (!hasMailProtocol) {
                            Text(
                                text = "该邮箱采用网页独立登录 + TOTP 辅助，不支持 IMAP 收件。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val consoleUrl = selectedPreset?.consoleUrl.orEmpty()
                            if (consoleUrl.startsWith("https://")) {
                                FilledTonalButton(
                                    onClick = { onOpenConsole(consoleUrl) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("打开网页邮箱")
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AssistChip(
                                    onClick = { refreshSelected(fullReload = false) },
                                    enabled = !isLoading,
                                    label = { Text("增量刷新") },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                                AssistChip(
                                    onClick = { refreshSelected(fullReload = true) },
                                    enabled = !isLoading,
                                    label = { Text("全量重同步") },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                                AssistChip(
                                    onClick = { checkCapacity() },
                                    enabled = !isLoading,
                                    label = { Text("查容量") },
                                    leadingIcon = { Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                                AssistChip(
                                    onClick = { showComposeDialog = true },
                                    label = { Text("写邮件") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                            }
                            currentMailbox.cursor?.let { cursor ->
                                Text(
                                    text = "已同步 ${currentMailbox.items.size} 封 · UIDVALIDITY ${cursor.uidValidity} · 游标 UID ${cursor.uid}",
                                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (isLoading) {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        currentMailbox.capacities.forEach { cap ->
                            val ratio = if (cap.limitKiB > 0) {
                                (cap.usedKiB.toFloat() / cap.limitKiB.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("邮箱存储容量", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        text = "${formatKiB(cap.usedKiB)} / ${formatKiB(cap.limitKiB)}",
                                        style = MaterialTheme.typography.labelMedium.tabularNumbers,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(99.dp)),
                                )
                            }
                        }

                        currentMailbox.error?.let { err ->
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedPreset?.mail != null) {
            if (currentMailbox.items.isEmpty() && !isLoading) {
                item(key = "empty_mail_list") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("收件箱暂无邮件", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "点击上方「增量刷新」从服务器同步最新邮件标题。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(
                    items = currentMailbox.items,
                    key = { "${selectedAccountId}_${it.uid}" },
                ) { header ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(density.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = header.sender.ifBlank { "未知发件人" },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatTimestamp(header.receivedAtEpochMs),
                                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = header.subject.ifBlank { "（无主题）" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showComposeDialog && selectedAccount != null) {
        ComposeMailDialog(
            accountTitle = selectedAccount.title,
            onSend = { recipients, subject, body ->
                scope.launch {
                    runCatching { onSendMail(selectedAccount.id, recipients, subject, body) }
                        .onSuccess {
                            showComposeDialog = false
                            onNotify("邮件已发送")
                        }
                        .onFailure { err ->
                            onNotify(err.message ?: "发送邮件失败")
                        }
                }
            },
            onDismiss = { showComposeDialog = false },
        )
    }

    if (showOAuthDialog && selectedAccount != null) {
        OAuthConfigDialog(
            presetId = selectedAccount.presetId,
            onConfirm = { config ->
                showOAuthDialog = false
                onStartOAuth(selectedAccount.id, config)
            },
            onDismiss = { showOAuthDialog = false },
        )
    }
}

@Composable
private fun ComposeMailDialog(
    accountTitle: String,
    onSend: (List<String>, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var recipientsText by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发送邮件 · $accountTitle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = recipientsText,
                    onValueChange = { recipientsText = it },
                    label = { Text("收件人（多个用逗号分隔）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("主题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("正文") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val recipients = recipientsText.split(',')
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                    if (recipients.isNotEmpty()) {
                        onSend(recipients, subject.trim(), body)
                    }
                },
            ) {
                Text("发送")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun OAuthConfigDialog(
    presetId: String,
    onConfirm: (OAuthConfiguration) -> Unit,
    onDismiss: () -> Unit,
) {
    val isOutlook = presetId == "outlook"
    var authEndpoint by remember {
        mutableStateOf(
            if (isOutlook) {
                "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
            } else {
                "https://accounts.google.com/o/oauth2/v2/auth"
            },
        )
    }
    var tokenEndpoint by remember {
        mutableStateOf(
            if (isOutlook) {
                "https://login.microsoftonline.com/common/oauth2/v2.0/token"
            } else {
                "https://oauth2.googleapis.com/token"
            },
        )
    }
    var scopesText by remember {
        mutableStateOf(
            if (isOutlook) {
                "offline_access https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send"
            } else {
                "https://mail.google.com/"
            },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OAuth 2.0 授权配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "请确认自有 OAuth 应用已配置回调 URI：com.accounthub.app:/oauth2redirect",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = authEndpoint,
                    onValueChange = { authEndpoint = it },
                    label = { Text("授权端点 (HTTPS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tokenEndpoint,
                    onValueChange = { tokenEndpoint = it },
                    label = { Text("令牌端点 (HTTPS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = scopesText,
                    onValueChange = { scopesText = it },
                    label = { Text("Scopes（空格分隔）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val scopes = scopesText.split(Regex("\\s+")).filter(String::isNotBlank).toSet()
                    if (authEndpoint.startsWith("https://") && tokenEndpoint.startsWith("https://") && scopes.isNotEmpty()) {
                        onConfirm(OAuthConfiguration(authEndpoint.trim(), tokenEndpoint.trim(), scopes))
                    }
                },
            ) {
                Text("开始授权")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
