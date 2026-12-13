package com.accounthub.app.ui.screens

import android.annotation.SuppressLint
import android.os.Build
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.MICROSOFT_IMAP_SCOPE
import com.accounthub.app.domain.adapter.MICROSOFT_OAUTH_AUTHORIZATION
import com.accounthub.app.domain.adapter.MICROSOFT_OAUTH_TOKEN
import com.accounthub.app.domain.adapter.MailDetail
import com.accounthub.app.domain.adapter.MailHeader
import com.accounthub.app.domain.adapter.OAuthConfiguration
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.ui.MailDetailSheetState
import com.accounthub.app.ui.MailboxUiState
import com.accounthub.app.ui.components.ExpressiveChip
import com.accounthub.app.ui.components.HubSegmentedControl
import com.accounthub.app.ui.components.HubShapes
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.fitsAlongside
import com.accounthub.app.ui.components.formatKiB
import com.accounthub.app.ui.components.formatTimestamp
import com.accounthub.app.ui.components.horizontalFadingEdge
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.components.inlineTextWidth
import com.accounthub.app.ui.components.rememberHubHaptics
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import com.accounthub.app.util.runSuspendCatching
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import android.graphics.Color as AndroidColor

private data class ComposeDraft(
    val accountId: String,
    val accountTitle: String,
    val recipient: String = "",
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String? = null,
)

private enum class MailBodyMode(val label: String) {
    HTML("原版 HTML"),
    PLAIN("纯文本"),
}

private val PLAIN_URL_REGEX = Regex("https?://[^\\s<>()\"']+", RegexOption.IGNORE_CASE)
private val EMAIL_ADDRESS_REGEX = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    accounts: List<Account>,
    presetsById: Map<String, ProviderPreset>,
    mailboxStates: Map<String, MailboxUiState>,
    mailDetailState: MailDetailSheetState?,
    onImportMailboxes: () -> Unit,
    onRefreshMailbox: (String, Boolean) -> Unit,
    onFetchCapacity: (String) -> Unit,
    onOpenMailDetail: (String, MailHeader, Boolean) -> Unit,
    onCloseMailDetail: () -> Unit,
    onToggleMailSeen: suspend (String, Long, Boolean) -> Result<Unit>,
    onDeleteMail: suspend (String, Long) -> Result<Unit>,
    onSendMail: suspend (String, List<String>, String, String, String?, String?) -> Unit,
    onStartOAuth: (String, OAuthConfiguration) -> Unit,
    onOpenConsole: (String) -> Unit,
    onCopyText: (String, String, Boolean) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
    configs: Map<String, com.accounthub.app.domain.mail.EffectiveMailConfig> = emptyMap(),
    onTools: () -> Unit = {},
    externalSelectedAccountId: String? = null,
    onSelectedAccountChange: ((String?) -> Unit)? = null,
) {
    val density = LocalHubDensity.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHubHaptics()
    val emailAccounts = remember(accounts) { accounts.filter { it.category == Category.EMAIL } }
    var internalSelectedId by remember(emailAccounts) {
        mutableStateOf(emailAccounts.firstOrNull()?.id)
    }
    var selectedAccountId = externalSelectedAccountId ?: internalSelectedId
    if (selectedAccountId != null && emailAccounts.none { it.id == selectedAccountId }) {
        selectedAccountId = emailAccounts.firstOrNull()?.id
    }
    fun selectAccount(id: String?) {
        internalSelectedId = id
        onSelectedAccountChange?.invoke(id)
    }

    var composeDraft by remember { mutableStateOf<ComposeDraft?>(null) }
    var showOAuthDialog by remember { mutableStateOf(false) }

    var searchQuery by rememberSaveable(selectedAccountId) { mutableStateOf("") }
    var searchVisible by rememberSaveable(selectedAccountId) { mutableStateOf(false) }
    var days by rememberSaveable(selectedAccountId) { mutableStateOf(0) }
    var unreadOnly by rememberSaveable(selectedAccountId) { mutableStateOf(false) }
    var mailboxMenu by remember(selectedAccountId) { mutableStateOf(false) }

    var pendingDelete by remember { mutableStateOf<Pair<String, Long>?>(null) }

    val selectedAccount = emailAccounts.firstOrNull { it.id == selectedAccountId }
    val config = configs[selectedAccountId]
    val selectedPreset = selectedAccount?.let { presetsById[it.presetId] }?.let { preset ->
        config?.server?.let { preset.copy(mail = it) } ?: preset
    }
    val currentMailbox = selectedAccountId?.let { mailboxStates[it] } ?: MailboxUiState()
    val isLoading = currentMailbox.loading

    fun refreshSelected(fullReload: Boolean = false) {
        val account = selectedAccount ?: return
        if (selectedPreset?.mail == null || config?.authorized == false) return
        onRefreshMailbox(account.id, fullReload)
    }

    fun checkCapacity() {
        val account = selectedAccount ?: return
        if (selectedPreset?.mail == null || config?.authorized == false) return
        onFetchCapacity(account.id)
    }

    fun openMailDetail(header: MailHeader, forceReload: Boolean = false) {
        val account = selectedAccount ?: return
        onOpenMailDetail(account.id, header, forceReload)
    }

    LaunchedEffect(selectedAccount?.id, selectedPreset?.mail != null, config?.authorized, currentMailbox.loadedOnce) {
        val account = selectedAccount ?: return@LaunchedEffect
        val existing = mailboxStates[account.id]
        if (config?.authorized != false && selectedPreset?.mail != null && existing?.loadedOnce != true && existing?.loading != true) {
            onRefreshMailbox(account.id, false)
        }
    }

    if (emailAccounts.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(density.pagePadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = RoundedCornerShape(28.dp))
                    .padding(density.cardPadding),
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
                FilledTonalButton(onClick = onImportMailboxes) { Text("批量导入邮箱") }
                Text(
                    text = "可在账号池添加 Gmail（应用专用密码免谷歌云）、Outlook、QQ、网易 163/126 等邮箱后在此收发。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val unreadCount = remember(currentMailbox.items) { currentMailbox.items.count(MailHeader::isUnread) }
    val filteredItems = remember(currentMailbox.items, searchQuery, unreadOnly, days) {
        val q = searchQuery.trim()
        currentMailbox.items.filter { item ->
            (!unreadOnly || item.isUnread) &&
                (days == 0 || (item.receivedAtEpochMs ?: 0L) >= System.currentTimeMillis() - days * 86400000L) &&
                (q.isEmpty() || item.subject.contains(q, ignoreCase = true) || item.sender.contains(q, ignoreCase = true))
        }
    }

    PullToRefreshBox(
        isRefreshing = isLoading,
        onRefresh = { refreshSelected(fullReload = false) },
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = density.pagePadding, end = density.pagePadding, top = 4.dp, bottom = density.pagePadding),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (onSelectedAccountChange == null) {
                item(key = "email_account_selector", contentType = "mail_selector") {
                    val selectorScroll = rememberScrollState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = density.cardSpacing)
                            .horizontalFadingEdge(selectorScroll)
                            .horizontalScroll(selectorScroll),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        emailAccounts.forEach { account ->
                            ExpressiveChip(
                                selected = account.id == selectedAccountId,
                                onClick = { selectAccount(account.id) },
                                label = account.title,
                                leadingContent = {
                                    ProviderIconBadge(
                                        presetId = account.presetId,
                                        category = account.category,
                                        size = 20.dp,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (selectedAccount != null) {
                item(key = "mailbox_actions", contentType = "mail_actions") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .padding(bottom = density.cardSpacing)
                            .padding(vertical = density.rowSpacing),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val hasMailProtocol = selectedPreset?.mail != null && config?.authorized != false
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val countLabel = "已加载 ${currentMailbox.items.size} 封"
                            val unreadLabel = if (unreadOnly) "仅未读 · $unreadCount" else "未读 $unreadCount"
                            val countStyle = MaterialTheme.typography.labelLarge.tabularNumbers
                            val countWidth = inlineTextWidth(countLabel, countStyle)
                            val unreadWidth = maxOf(48.dp, inlineTextWidth(unreadLabel, MaterialTheme.typography.labelLarge) + 16.dp)
                            val stats: @Composable () -> Unit = {
                                FlowRow(verticalArrangement = Arrangement.spacedBy(0.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        countLabel,
                                        style = countStyle,
                                        modifier = Modifier.align(Alignment.CenterVertically).testTag("inbox-count"),
                                    )
                                    TextButton(
                                        onClick = { unreadOnly = !unreadOnly },
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("inbox-unread"),
                                    ) { Text(unreadLabel) }
                                }
                            }
                            val actions: @Composable () -> Unit = {
                                Row(Modifier.testTag("inbox-actions"), verticalAlignment = Alignment.CenterVertically) {
                                    if (hasMailProtocol) {
                                        IconButton(onClick = {
                                            searchVisible = !searchVisible
                                            if (!searchVisible) searchQuery = ""
                                        }) {
                                            Icon(
                                                if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                                                contentDescription = if (searchVisible) "关闭邮件搜索" else "搜索邮件",
                                            )
                                        }
                                        IconButton(onClick = {
                                            composeDraft = ComposeDraft(accountId = selectedAccount.id, accountTitle = selectedAccount.title)
                                        }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "写邮件")
                                        }
                                    }
                                    Box {
                                        IconButton(onClick = { mailboxMenu = true }) {
                                            Icon(Icons.Rounded.MoreVert, contentDescription = "邮箱操作")
                                        }
                                        DropdownMenu(expanded = mailboxMenu, onDismissRequest = { mailboxMenu = false }) {
                                            if (hasMailProtocol) {
                                                DropdownMenuItem(
                                                    text = { Text("增量刷新") },
                                                    enabled = !isLoading,
                                                    onClick = {
                                                        mailboxMenu = false
                                                        refreshSelected()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("全量重同步") },
                                                    enabled = !isLoading,
                                                    onClick = {
                                                        mailboxMenu = false
                                                        refreshSelected(fullReload = true)
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("查容量") },
                                                    enabled = !isLoading,
                                                    onClick = {
                                                        mailboxMenu = false
                                                        checkCapacity()
                                                    },
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("邮箱工具箱") },
                                                onClick = {
                                                    mailboxMenu = false
                                                    onTools()
                                                },
                                            )
                                            if (selectedAccount.authType == AuthType.OAUTH2) {
                                                DropdownMenuItem(
                                                    text = { Text("OAuth 授权") },
                                                    onClick = {
                                                        mailboxMenu = false
                                                        showOAuthDialog = true
                                                    },
                                                )
                                            }
                                            selectedPreset?.consoleUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                                                DropdownMenuItem(
                                                    text = { Text("网页邮箱") },
                                                    onClick = {
                                                        mailboxMenu = false
                                                        onOpenConsole(url)
                                                    },
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("批量导入邮箱") },
                                                onClick = {
                                                    mailboxMenu = false
                                                    onImportMailboxes()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            when {
                                !hasMailProtocol -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(selectedPreset?.name ?: selectedAccount.presetId, modifier = Modifier.weight(1f))
                                    actions()
                                }
                                fitsAlongside(maxWidth, countWidth + unreadWidth + 4.dp, 144.dp, 8.dp) -> {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.weight(1f)) { stats() }
                                        actions()
                                    }
                                }
                                else -> Column(Modifier.fillMaxWidth()) {
                                    stats()
                                    Box(Modifier.align(Alignment.End)) { actions() }
                                }
                            }
                        }
                        if (!hasMailProtocol) {
                            TextButton(onClick = onTools) {
                                Text(if (config?.server == null) "配置邮件服务器" else "尚未授权 · 打开邮箱工具箱")
                            }
                        }
                        if ((searchVisible || days != 0) && hasMailProtocol) {
                            ImportChoice("时间", mapOf(0 to "全部", 1 to "近 24 小时", 7 to "近 7 天", 30 to "近 30 天"), days) { days = it }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("发件人或主题") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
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
                                Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp)) {
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    if (hasMailProtocol) {
                                        TextButton(
                                            onClick = { refreshSelected(fullReload = true) },
                                            enabled = !isLoading,
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) { Text("重试") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedPreset?.mail != null && config?.authorized != false) {
                if (filteredItems.isEmpty() && !isLoading && currentMailbox.error == null) {
                    item(key = "empty_mail_list", contentType = "mail_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .hubContainer(shape = HubShapes.staticByIndex(index = 0, size = 1))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (currentMailbox.items.isEmpty()) "收件箱暂无邮件" else "无匹配邮件",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = if (currentMailbox.items.isEmpty()) {
                                    "下拉列表或点击「增量刷新」从服务器同步最新邮件。"
                                } else {
                                    "可以清空搜索词或取消未读筛选查看所有邮件。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = filteredItems,
                        key = { _, item -> "${selectedAccountId}_${item.uid}" },
                        contentType = { _, _ -> "mail_row" },
                    ) { index, header ->
                        Column {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = ripple(),
                                    ) {
                                        haptics.click()
                                        openMailDetail(header)
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = density.cardPadding, vertical = density.rowSpacing),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = header.subject.ifBlank { "（无主题）" },
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (header.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                MailListMetadata(header)
                            }
                            if (index < filteredItems.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = density.cardPadding),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    mailDetailState?.let { detailState ->
        val openedHeader = detailState.header
        val sheetAccountId = detailState.accountId
        MailDetailSheet(
            accountId = sheetAccountId,
            header = openedHeader,
            detail = detailState.detail,
            loading = detailState.loading,
            error = detailState.error,
            onRetry = { onOpenMailDetail(sheetAccountId, openedHeader, true) },
            onCopyText = onCopyText,
            onOpenUrl = onOpenConsole,
            onMailto = { email ->
                val draftAccount = emailAccounts.firstOrNull { it.id == sheetAccountId } ?: selectedAccount
                onCloseMailDetail()
                if (draftAccount != null) {
                    composeDraft = ComposeDraft(
                        accountId = draftAccount.id,
                        accountTitle = draftAccount.title,
                        recipient = email,
                    )
                }
            },
            onReply = { loaded ->
                val replyTo = extractEmailAddress(loaded.replyTo ?: loaded.sender)
                val subject = if (loaded.subject.startsWith("Re:", ignoreCase = true)) {
                    loaded.subject
                } else {
                    "Re: ${loaded.subject}"
                }
                val draftAccount = emailAccounts.firstOrNull { it.id == sheetAccountId } ?: selectedAccount
                onCloseMailDetail()
                if (draftAccount != null) {
                    composeDraft = ComposeDraft(
                        accountId = draftAccount.id,
                        accountTitle = draftAccount.title,
                        recipient = replyTo,
                        subject = subject,
                        inReplyTo = loaded.messageId,
                    )
                }
            },
            onForward = { loaded ->
                val subject = if (loaded.subject.startsWith("Fwd:", ignoreCase = true)) {
                    loaded.subject
                } else {
                    "Fwd: ${loaded.subject}"
                }
                val quoted = buildString {
                    append("\n\n---------- 转发邮件 ----------\n")
                    append("发件人：${loaded.sender}\n")
                    append("主题：${loaded.subject}\n\n")
                    append(loaded.plainText.take(2000))
                }
                val draftAccount = emailAccounts.firstOrNull { it.id == sheetAccountId } ?: selectedAccount
                onCloseMailDetail()
                if (draftAccount != null) {
                    composeDraft = ComposeDraft(
                        accountId = draftAccount.id,
                        accountTitle = draftAccount.title,
                        subject = subject,
                        body = quoted,
                    )
                }
            },
            onToggleSeen = { loaded, notifySheet ->
                val targetSeen = loaded.isUnread
                scope.launch {
                    onToggleMailSeen(sheetAccountId, loaded.uid, targetSeen)
                        .onSuccess { notifySheet(if (targetSeen) "已标为已读" else "已标为未读") }
                        .onFailure { err -> notifySheet(err.message ?: "更新已读状态失败") }
                }
            },
            onRequestDelete = { uid -> pendingDelete = sheetAccountId to uid },
            onDismiss = onCloseMailDetail,
        )
    }

    pendingDelete?.let { (deleteAccountId, uidToDelete) ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除邮件") },
            text = { Text("确定要从服务器收件箱删除这封邮件吗？此操作无法撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            onDeleteMail(deleteAccountId, uidToDelete)
                                .onSuccess { onNotify("邮件已删除") }
                                .onFailure { err -> onNotify(err.message ?: "删除邮件失败") }
                        }
                    },
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消")
                }
            },
        )
    }

    composeDraft?.let { activeDraft ->
        ComposeMailDialog(
            initialDraft = activeDraft,
            onSend = { recipients, subject, body ->
                val fromAddress = activeDraft.accountTitle.takeIf { '@' in it }
                onSendMail(
                    activeDraft.accountId,
                    recipients,
                    subject,
                    body,
                    fromAddress,
                    activeDraft.inReplyTo,
                )
            },
            onSent = {
                composeDraft = null
                onNotify("邮件已发送")
            },
            onDismiss = { composeDraft = null },
        )
    }

    if (showOAuthDialog && selectedAccount != null) {
        val oauthAccountId = selectedAccount.id
        OAuthConfigDialog(
            presetId = selectedAccount.presetId,
            onConfirm = { config ->
                showOAuthDialog = false
                onStartOAuth(oauthAccountId, config)
            },
            onDismiss = { showOAuthDialog = false },
        )
    }
}

private val mailDisplaySender = Regex("""^(.+?)\s*<[^<>]+>$""")

internal fun mailSenderLabel(sender: String): String {
    val match = mailDisplaySender.matchEntire(sender.trim())
    return match?.groupValues?.get(1)?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
        ?: sender.trim().ifBlank { "未知发件人" }
}

@Composable
private fun MailListMetadata(header: MailHeader) {
    val sender = mailSenderLabel(header.sender)
    val time = formatTimestamp(header.receivedAtEpochMs)
    val timeStyle = MaterialTheme.typography.labelSmall.tabularNumbers
    val senderStyle = MaterialTheme.typography.labelLarge.copy(
        fontWeight = if (header.isUnread) FontWeight.Bold else FontWeight.Medium,
    )
    val timeWidth = inlineTextWidth(time, timeStyle)
    val senderMinimum = inlineTextWidth(sender, senderStyle).coerceAtMost(inlineTextWidth("未知发件人", senderStyle) * 2)
    val senderContent: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (header.isUnread) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
            Text(sender, style = senderStyle, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val timeContent: @Composable () -> Unit = {
        Text(time, style = timeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("mail-time:${header.uid}"))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (fitsAlongside(maxWidth, senderMinimum + if (header.isUnread) 14.dp else 0.dp, timeWidth, 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { senderContent() }
                timeContent()
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                senderContent()
                Box(Modifier.align(Alignment.End)) { timeContent() }
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun MailDetailSheet(
    accountId: String,
    header: MailHeader,
    detail: MailDetail?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onCopyText: (String, String, Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
    onMailto: (String) -> Unit,
    onReply: (MailDetail) -> Unit,
    onForward: (MailDetail) -> Unit,
    onToggleSeen: (MailDetail, (String) -> Unit) -> Unit,
    onRequestDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetSnackbarHostState = remember { SnackbarHostState() }
    val sheetScope = rememberCoroutineScope()
    val hasHtml = !detail?.htmlBody.isNullOrBlank()
    var bodyMode by remember(accountId, detail?.uid, hasHtml) {
        mutableStateOf(if (hasHtml) MailBodyMode.HTML else MailBodyMode.PLAIN)
    }
    var showRemoteImages by remember(accountId, detail?.uid) { mutableStateOf(true) }
    val appDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var readingOverride by remember(accountId, detail?.uid) { mutableStateOf<Boolean?>(null) }
    val darkReadMode = readingOverride ?: appDark
    var detailsExpanded by rememberSaveable(accountId, header.uid) { mutableStateOf(false) }
    var actionMenu by remember { mutableStateOf(false) }
    val density = LocalHubDensity.current

    fun notifyInSheet(message: String) {
        sheetScope.launch {
            sheetSnackbarHostState.currentSnackbarData?.dismiss()
            sheetSnackbarHostState.showSnackbar(message)
        }
    }

    fun copyWithSheetFeedback(label: String, text: String, sensitive: Boolean) {
        onCopyText(label, text, sensitive)
        notifyInSheet("已复制 $label")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            val metadataHeight = if (detail != null) maxHeight * 0.34f else maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = density.pagePadding, vertical = density.rowSpacing),
                verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = metadataHeight)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
                ) {
                    Text(
                        text = (detail?.subject ?: header.subject).ifBlank { "（无主题）" },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = if (detailsExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (detailsExpanded) {
                                "发件人：${(detail?.sender ?: header.sender).ifBlank { "未知发件人" }}"
                            } else {
                                mailSenderLabel(detail?.sender ?: header.sender)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (detailsExpanded && !detail?.recipients.isNullOrEmpty()) {
                            Text(
                                text = "收件人：${detail?.recipients.orEmpty().joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "时间：${formatTimestamp(detail?.receivedAtEpochMs ?: header.receivedAtEpochMs)}",
                            style = MaterialTheme.typography.labelSmall.tabularNumbers,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (loading) {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "正在从服务器读取完整邮件正文与图片…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (error != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onRetry) { Text("重试") }
                            }
                        }
                    }

                    if (detail != null && detailsExpanded) {
                        if (detail.extractedCode != null || detail.extractedActionUrl != null) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                detail.extractedCode?.let { code ->
                                    Button(
                                        onClick = { copyWithSheetFeedback("验证码", code, true) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("复制验证码：$code")
                                    }
                                }
                                detail.extractedActionUrl?.let { url ->
                                    FilledTonalButton(
                                        onClick = { onOpenUrl(url) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("打开验证链接")
                                    }
                                    OutlinedButton(
                                        onClick = { copyWithSheetFeedback("验证链接", url, false) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("复制链接")
                                    }
                                }
                            }
                        }

                        if (hasHtml) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                HubSegmentedControl(
                                    options = MailBodyMode.entries,
                                    selected = bodyMode,
                                    labelOf = { it.label },
                                    onSelect = { bodyMode = it },
                                )
                                if (bodyMode == MailBodyMode.HTML) {
                                    FilterChip(
                                        selected = showRemoteImages,
                                        onClick = { showRemoteImages = !showRemoteImages },
                                        label = { Text(if (showRemoteImages) "图片已开" else "已隐藏图") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (showRemoteImages) Icons.Rounded.Image else Icons.Rounded.HideImage,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                    )
                                    FilterChip(
                                        selected = darkReadMode,
                                        onClick = { readingOverride = !darkReadMode },
                                        label = { Text("暗色阅读") },
                                    )
                                }
                            }
                        }

                        if (detail.attachments.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                detail.attachments.forEach { att ->
                                    Text(
                                        text = "${att.filename} (${formatFileSize(att.sizeBytes)})",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }

                if (detail != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("mail-detail-body")
                            .hubContainer(shape = RoundedCornerShape(18.dp)),
                    ) {
                        val html = detail.htmlBody
                        if (bodyMode == MailBodyMode.HTML && !html.isNullOrBlank()) {
                            MobileMailHtmlView(
                                detailKey = "${accountId}_${detail.uid}",
                                rawHtml = html,
                                plainFallback = detail.plainText,
                                showRemoteImages = showRemoteImages,
                                darkReadMode = darkReadMode,
                                onOpenUrl = onOpenUrl,
                                onMailto = onMailto,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            val rawPlain = detail.plainText.ifBlank { "（该邮件无正文内容）" }
                            val truncated = rawPlain.length > MAX_DISPLAY_PLAIN_CHARS
                            val displayPlain = if (truncated) {
                                rawPlain.take(MAX_DISPLAY_PLAIN_CHARS) + "\n\n…（正文过长，已截断显示；可通过下方「复制正文」获取内容）"
                            } else {
                                rawPlain
                            }
                            val primaryColor = MaterialTheme.colorScheme.primary
                            val annotated = remember(displayPlain, primaryColor) {
                                buildLinkifiedText(displayPlain, primaryColor, onOpenUrl)
                            }
                            SelectionContainer {
                                Text(
                                    text = annotated,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(14.dp),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (detail != null) {
                        TextButton(
                            onClick = { onReply(detail) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("回复")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { detailsExpanded = !detailsExpanded }) {
                        Icon(Icons.Rounded.Info, contentDescription = if (detailsExpanded) "收起邮件详情" else "展开邮件详情")
                    }
                    if (detail != null) {
                        Box {
                            IconButton(onClick = { actionMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "更多邮件操作")
                            }
                            DropdownMenu(expanded = actionMenu, onDismissRequest = { actionMenu = false }) {
                                DropdownMenuItem(text = { Text("转发") }, onClick = {
                                    actionMenu = false
                                    onForward(detail)
                                })
                                DropdownMenuItem(text = { Text(if (detail.isUnread) "标为已读" else "标为未读") }, onClick = {
                                    actionMenu = false
                                    onToggleSeen(detail, ::notifyInSheet)
                                })
                                DropdownMenuItem(text = { Text("复制正文") }, onClick = {
                                    actionMenu = false
                                    copyWithSheetFeedback("邮件正文", detail.plainText, false)
                                })
                                DropdownMenuItem(text = { Text("删除") }, onClick = {
                                    actionMenu = false
                                    onRequestDelete(detail.uid)
                                })
                            }
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = sheetSnackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

private const val MAX_LINKIFY_CHARS = 40_000
private const val MAX_DISPLAY_PLAIN_CHARS = 200_000

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun MobileMailHtmlView(
    detailKey: String,
    rawHtml: String,
    plainFallback: String,
    showRemoteImages: Boolean,
    darkReadMode: Boolean,
    onOpenUrl: (String) -> Unit,
    onMailto: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var webViewUnavailable by remember { mutableStateOf(false) }
    if (webViewUnavailable) {
        val fallbackBody = remember(rawHtml, plainFallback) {
            plainFallback.ifBlank {
                runCatching {
                    android.text.Html.fromHtml(rawHtml.take(MAX_DISPLAY_PLAIN_CHARS), android.text.Html.FROM_HTML_MODE_COMPACT)
                        .toString().trim()
                }.getOrNull().orEmpty().ifBlank { "系统 WebView 组件当前不可用，无法渲染 HTML 正文。" }
            }
        }
        Column(
            modifier = modifier
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "系统 WebView 当前不可用，已切换为纯文本安全阅读模式。",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
            SelectionContainer {
                Text(
                    text = fallbackBody.take(MAX_DISPLAY_PLAIN_CHARS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        return
    }

    val bgHex = if (darkReadMode) "#08080A" else "#FFFFFF"
    val textColorHex = if (darkReadMode) "#FFFFFF" else "#000000"
    val linkColorHex = textColorHex
    val canvasColorInt = if (darkReadMode) AndroidColor.rgb(0x08, 0x08, 0x0A) else AndroidColor.WHITE
    val fontSizeSp = MaterialTheme.typography.bodyMedium.fontSize.value
    val systemTextZoom = (LocalDensity.current.fontScale * 100).toInt()
    val wrappedHtml = remember(rawHtml, bgHex, textColorHex, linkColorHex, fontSizeSp, darkReadMode) {
        buildResponsiveMailHtml(
            rawHtml = rawHtml,
            backgroundHex = bgHex,
            textColorHex = textColorHex,
            linkColorHex = linkColorHex,
            fontSizePx = fontSizeSp,
            isDark = darkReadMode,
        )
    }
    val allowRemoteRef = remember { AtomicBoolean(showRemoteImages) }
    val openUrlRef = remember { AtomicReference(onOpenUrl) }
    val mailtoRef = remember { AtomicReference(onMailto) }
    allowRemoteRef.set(showRemoteImages)
    openUrlRef.set(onOpenUrl)
    mailtoRef.set(onMailto)

    AndroidView(
        modifier = modifier,
        factory = { context ->
            runCatching {
                WebView(context).apply {
                    setBackgroundColor(canvasColorInt)
                    settings.apply {
                        javaScriptEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        domStorageEnabled = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        textZoom = systemTextZoom
                        builtInZoomControls = true
                        displayZoomControls = false
                        loadsImagesAutomatically = true
                        blockNetworkImage = !showRemoteImages
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            isAlgorithmicDarkeningAllowed = darkReadMode
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            // Compose removes this AndroidView and destroys it in onRelease.
                            webViewUnavailable = true
                            return true
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            if (request?.isForMainFrame == true && request.hasGesture()) {
                                val url = request.url?.toString().orEmpty()
                                handleMailLink(url, openUrlRef.get(), mailtoRef.get())
                            }
                            return true
                        }

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            val url = request?.url?.toString()
                            return if (isAllowedMailSubresource(url, allowRemoteRef.get())) {
                                null
                            } else {
                                WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    403,
                                    "Blocked",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                        }
                    }
                    var downY = 0f
                    setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                downY = event.y
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val pullingDownAtTop = (event.y - downY) > 0f && !v.canScrollVertically(-1)
                                val disallow = event.pointerCount > 1 || !pullingDownAtTop
                                v.parent?.requestDisallowInterceptTouchEvent(disallow)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                v.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        false
                    }
                    loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
                    tag = listOf(detailKey, wrappedHtml.hashCode(), wrappedHtml.length, showRemoteImages, darkReadMode)
                }
            }.getOrElse {
                android.view.View(context).apply {
                    post { webViewUnavailable = true }
                }
            }
        },
        update = { view ->
            val webView = view as? WebView ?: return@AndroidView
            if (webViewUnavailable) return@AndroidView
            allowRemoteRef.set(showRemoteImages)
            openUrlRef.set(onOpenUrl)
            mailtoRef.set(onMailto)
            webView.setBackgroundColor(canvasColorInt)
            if (webView.settings.textZoom != systemTextZoom) webView.settings.textZoom = systemTextZoom
            val currentTag = listOf(detailKey, wrappedHtml.hashCode(), wrappedHtml.length, showRemoteImages, darkReadMode)
            if (webView.tag != currentTag) {
                webView.settings.blockNetworkImage = !showRemoteImages
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    webView.settings.isAlgorithmicDarkeningAllowed = darkReadMode
                }
                webView.loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
                webView.tag = currentTag
            }
        },
        onRelease = { view ->
            val webView = view as? WebView ?: return@AndroidView
            webView.destroy()
        },
    )
}

private val HTML_DOCTYPE_REGEX = Regex("<!doctype[^>]*>", RegexOption.IGNORE_CASE)
private val HTML_WRAPPER_TAG_REGEX = Regex("</?(?:html|head|body)\\b[^>]*>", RegexOption.IGNORE_CASE)
private val HTML_META_BASE_REGEX = Regex("<(?:meta|base)\\b[^>]*>", RegexOption.IGNORE_CASE)
private val HTML_TITLE_REGEX = Regex("<title\\b[^>]*>[\\s\\S]*?</title>", RegexOption.IGNORE_CASE)
private val HTML_SCRIPT_BLOCK_REGEX = Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE)
private val HTML_SCRIPT_SELF_REGEX = Regex("<script\\b[^>]*/>", RegexOption.IGNORE_CASE)
private val HTML_IFRAME_BLOCK_REGEX = Regex("<iframe\\b[^>]*>[\\s\\S]*?</iframe>", RegexOption.IGNORE_CASE)
private val HTML_IFRAME_SELF_REGEX = Regex("<iframe\\b[^>]*/?>", RegexOption.IGNORE_CASE)

internal fun sanitizeMailHtmlFragment(rawHtml: String): String =
    rawHtml
        .replace(HTML_DOCTYPE_REGEX, "")
        .replace(HTML_TITLE_REGEX, "")
        .replace(HTML_SCRIPT_BLOCK_REGEX, "")
        .replace(HTML_SCRIPT_SELF_REGEX, "")
        .replace(HTML_IFRAME_BLOCK_REGEX, "")
        .replace(HTML_IFRAME_SELF_REGEX, "")
        .replace(HTML_META_BASE_REGEX, "")
        .replace(HTML_WRAPPER_TAG_REGEX, "")
        .trim()

internal fun isAllowedMailSubresource(url: String?, allowRemoteImages: Boolean): Boolean {
    val raw = url?.trim().orEmpty()
    if (raw.isEmpty()) return false
    if (raw.equals("about:blank", ignoreCase = true) || raw.startsWith("data:", ignoreCase = true)) {
        return true
    }
    if (!raw.startsWith("https://", ignoreCase = true)) return false
    val host = raw.toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT)?.removeSurrounding("[", "]") ?: return false
    if (host.isEmpty() ||
        host == "localhost" ||
        host.endsWith(".localhost") ||
        host.startsWith("127.") ||
        host == "0.0.0.0" ||
        host == "::1" ||
        host == "0:0:0:0:0:0:0:1"
    ) {
        return false
    }
    return allowRemoteImages
}

internal fun parseMailtoAddress(url: String): String? {
    if (!url.startsWith("mailto:", ignoreCase = true)) return null
    val raw = url.drop(7).substringBefore('?').substringBefore('#').trim()
    if (raw.isEmpty()) return null
    val decoded = runCatching {
        URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(raw).trim()
    return decoded.takeIf { it.isNotEmpty() }
}

private fun handleMailLink(
    url: String,
    onOpenUrl: (String) -> Unit,
    onMailto: (String) -> Unit,
): Boolean {
    if (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) {
        onOpenUrl(url)
        return true
    }
    parseMailtoAddress(url)?.let(onMailto)
    return true
}

private fun buildResponsiveMailHtml(
    rawHtml: String,
    backgroundHex: String,
    textColorHex: String,
    linkColorHex: String,
    fontSizePx: Float,
    isDark: Boolean,
): String {
    val scheme = if (isDark) "dark" else "light"
    val cleanFragment = sanitizeMailHtmlFragment(rawHtml)
    return """
        <!doctype html>
        <html>
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes" />
          <style>
            :root { color-scheme: $scheme; }
            html, body {
              margin: 0;
              padding: 12px;
              width: 100%;
              max-width: 100%;
              box-sizing: border-box;
              background: $backgroundHex;
              color: $textColorHex;
              font-family: -apple-system, BlinkMacSystemFont, Roboto, "Noto Sans SC", sans-serif;
              font-size: ${fontSizePx}px;
              line-height: 1.6;
              word-wrap: break-word;
              overflow-wrap: anywhere;
            }
            img, svg, video, picture {
              max-width: 100% !important;
              height: auto !important;
            }
            table {
              max-width: 100% !important;
              width: auto !important;
              border-collapse: collapse;
            }
            td, th {
              word-break: break-word;
            }
            pre, code {
              max-width: 100%;
              overflow-x: auto;
              white-space: pre-wrap;
            }
            a {
              color: $linkColorHex;
              text-decoration: underline;
            }
          </style>
        </head>
        <body>$cleanFragment</body>
        </html>
    """.trimIndent()
}

private fun buildLinkifiedText(
    text: String,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
) = buildAnnotatedString {
    if (text.length > MAX_LINKIFY_CHARS) {
        val head = text.substring(0, MAX_LINKIFY_CHARS)
        var cursor = 0
        PLAIN_URL_REGEX.findAll(head).forEach { match ->
            if (match.range.first > cursor) {
                append(head.substring(cursor, match.range.first))
            }
            val url = match.value.trimEnd('.', ',', ';', ')', ']')
            withLink(
                LinkAnnotation.Url(
                    url = url,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                    linkInteractionListener = { onOpenUrl(url) },
                ),
            ) {
                append(url)
            }
            cursor = match.range.first + url.length
        }
        if (cursor < head.length) {
            append(head.substring(cursor))
        }
        append(text.substring(MAX_LINKIFY_CHARS))
        return@buildAnnotatedString
    }
    var cursor = 0
    PLAIN_URL_REGEX.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val url = match.value.trimEnd('.', ',', ';', ')', ']')
        withLink(
            LinkAnnotation.Url(
                url = url,
                styles = TextLinkStyles(
                    style = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline,
                    ),
                ),
                linkInteractionListener = { onOpenUrl(url) },
            ),
        ) {
            append(url)
        }
        cursor = match.range.first + url.length
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private fun extractEmailAddress(sender: String): String =
    EMAIL_ADDRESS_REGEX.find(sender)?.value ?: sender.trim()

private fun formatFileSize(bytes: Long): String = when {
    bytes <= 0L -> "未知大小"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun ComposeMailDialog(
    initialDraft: ComposeDraft,
    onSend: suspend (List<String>, String, String) -> Unit,
    onSent: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var recipientsText by remember(initialDraft) { mutableStateOf(initialDraft.recipient) }
    var subject by remember(initialDraft) { mutableStateOf(initialDraft.subject) }
    var body by remember(initialDraft) { mutableStateOf(initialDraft.body) }
    var sending by remember(initialDraft) { mutableStateOf(false) }
    var sendError by remember(initialDraft) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text("发送邮件") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(LocalHubDensity.current.sectionSpacing),
            ) {
                Text(
                    text = "发件账号：${initialDraft.accountTitle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = recipientsText,
                    onValueChange = {
                        recipientsText = it
                        sendError = null
                    },
                    label = { Text("收件人（逗号分隔）*") },
                    singleLine = true,
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("主题") },
                    singleLine = true,
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("正文") },
                    minLines = 4,
                    maxLines = 8,
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (sendError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = sendError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !sending && recipientsText.isNotBlank(),
                onClick = {
                    val recipients = recipientsText.split(',', ';', '，', '；', '、')
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                    if (recipients.isEmpty()) {
                        sendError = "请填写至少一个收件人邮箱"
                        return@Button
                    }
                    sendError = null
                    sending = true
                    scope.launch {
                        runSuspendCatching {
                            onSend(recipients, subject.trim(), body)
                        }.onSuccess {
                            sending = false
                            onSent()
                        }.onFailure { err ->
                            sending = false
                            sendError = err.message ?: "发送失败，请检查收件人与 SMTP 配置"
                        }
                    }
                },
            ) {
                Text(if (sending) "发送中…" else "发送")
            }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = onDismiss) { Text("取消") }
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
    var authEndpoint by remember(presetId) {
        mutableStateOf(
            if (isOutlook) {
                MICROSOFT_OAUTH_AUTHORIZATION
            } else {
                "https://accounts.google.com/o/oauth2/v2/auth"
            },
        )
    }
    var tokenEndpoint by remember(presetId) {
        mutableStateOf(
            if (isOutlook) {
                MICROSOFT_OAUTH_TOKEN
            } else {
                "https://oauth2.googleapis.com/token"
            },
        )
    }
    var scopesText by remember(presetId) {
        mutableStateOf(
            if (isOutlook) {
                "offline_access $MICROSOFT_IMAP_SCOPE https://outlook.office.com/SMTP.Send"
            } else {
                "https://mail.google.com/"
            },
        )
    }
    val scopes = remember(scopesText) {
        scopesText.split(Regex("\\s+")).filter(String::isNotBlank).toSet()
    }
    val canConfirm = authEndpoint.trim().startsWith("https://") &&
        tokenEndpoint.trim().startsWith("https://") &&
        scopes.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OAuth 2.0 授权配置") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                enabled = canConfirm,
                onClick = {
                    if (canConfirm) {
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
