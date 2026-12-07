package com.accounthub.app.ui.screens

import android.annotation.SuppressLint
import android.os.Build
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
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
import com.accounthub.app.domain.adapter.MailCapacity
import com.accounthub.app.domain.adapter.MailCursor
import com.accounthub.app.domain.adapter.MailDetail
import com.accounthub.app.domain.adapter.MailHeader
import com.accounthub.app.domain.adapter.MailPage
import com.accounthub.app.domain.adapter.OAuthConfiguration
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.ui.components.ExpressiveChip
import com.accounthub.app.ui.components.HubSegmentedControl
import com.accounthub.app.ui.components.HubShapes
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.formatKiB
import com.accounthub.app.ui.components.formatTimestamp
import com.accounthub.app.ui.components.horizontalFadingEdge
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.components.rememberHubHaptics
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import kotlinx.coroutines.launch
import java.util.Locale
import android.graphics.Color as AndroidColor

private data class AccountMailboxState(
    val items: List<MailHeader> = emptyList(),
    val cursor: MailCursor? = null,
    val capacities: List<MailCapacity> = emptyList(),
    val error: String? = null,
    val loadedOnce: Boolean = false,
)

private data class ComposeDraft(
    val recipient: String = "",
    val subject: String = "",
    val body: String = "",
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
    onFetchInbox: suspend (String, MailCursor?) -> MailPage,
    onFetchMailDetail: suspend (String, Long) -> MailDetail,
    onSetMailSeen: suspend (String, Long, Boolean) -> Unit,
    onDeleteMail: suspend (String, Long) -> Unit,
    onFetchCapacity: suspend (String) -> List<MailCapacity>,
    onSendMail: suspend (String, List<String>, String, String) -> Unit,
    onStartOAuth: (String, OAuthConfiguration) -> Unit,
    onOpenConsole: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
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

    val mailboxStates = remember { mutableStateMapOf<String, AccountMailboxState>() }
    val detailCache = remember { mutableStateMapOf<String, MailDetail>() }
    var loadingAccountId by remember { mutableStateOf<String?>(null) }
    var composeDraft by remember { mutableStateOf<ComposeDraft?>(null) }
    var showOAuthDialog by remember { mutableStateOf(false) }

    var searchQuery by remember(selectedAccountId) { mutableStateOf("") }
    var unreadOnly by remember(selectedAccountId) { mutableStateOf(false) }

    var activeHeader by remember { mutableStateOf<MailHeader?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var pendingDeleteUid by remember { mutableStateOf<Long?>(null) }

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
            runCatching {
                onFetchInbox(account.id, if (fullReload) null else existing.cursor)
            }.onSuccess { page ->
                val merged = if (fullReload || existing.cursor?.uidValidity != page.cursor.uidValidity) {
                    page.items
                } else {
                    (existing.items + page.items).associateBy(MailHeader::uid).values.toList()
                }.sortedByDescending(MailHeader::uid)
                mailboxStates[account.id] = existing.copy(
                    items = merged,
                    cursor = page.cursor,
                    error = null,
                    loadedOnce = true,
                )
            }.onFailure { err ->
                mailboxStates[account.id] = existing.copy(
                    error = err.message ?: "拉取邮件失败，请检查授权码或 OAuth 令牌",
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

    fun updateLocalSeen(accountId: String, uid: Long, seen: Boolean) {
        val existing = mailboxStates[accountId]
        if (existing != null) {
            mailboxStates[accountId] = existing.copy(
                items = existing.items.map { item ->
                    if (item.uid == uid) item.copy(isUnread = !seen) else item
                },
            )
        }
        val cacheKey = "${accountId}_$uid"
        detailCache[cacheKey]?.let { cached ->
            detailCache[cacheKey] = cached.copy(isUnread = !seen)
        }
    }

    fun openMailDetail(header: MailHeader, forceReload: Boolean = false) {
        val account = selectedAccount ?: return
        val cacheKey = "${account.id}_${header.uid}"
        activeHeader = header
        detailError = null
        if (!forceReload && detailCache.containsKey(cacheKey)) {
            loadingDetail = false
            return
        }
        loadingDetail = true
        scope.launch {
            runCatching { onFetchMailDetail(account.id, header.uid) }
                .onSuccess { detail ->
                    detailCache[cacheKey] = detail
                    loadingDetail = false
                    if (detail.isUnread) {
                        updateLocalSeen(account.id, header.uid, seen = true)
                        launch {
                            runCatching { onSetMailSeen(account.id, header.uid, true) }
                        }
                    }
                }
                .onFailure { err ->
                    loadingDetail = false
                    detailError = err.message ?: "读取邮件正文失败，请重试"
                }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = RoundedCornerShape(28.dp))
                    .padding(28.dp),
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
        return
    }

    val unreadCount = remember(currentMailbox.items) { currentMailbox.items.count(MailHeader::isUnread) }
    val filteredItems = remember(currentMailbox.items, searchQuery, unreadOnly) {
        val q = searchQuery.trim()
        currentMailbox.items.filter { item ->
            (!unreadOnly || item.isUnread) &&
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(density.cardSpacing),
        ) {
            item(key = "email_account_selector", contentType = "mail_selector") {
                val selectorScroll = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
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

            if (selectedAccount != null) {
                item(key = "mailbox_actions", contentType = "mail_actions") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .hubContainer(shape = HubShapes.standaloneCard)
                            .padding(density.cardPadding),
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
                            val actionScroll = rememberScrollState()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalFadingEdge(actionScroll)
                                    .horizontalScroll(actionScroll),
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
                                    onClick = ::checkCapacity,
                                    enabled = !isLoading,
                                    label = { Text("查容量") },
                                    leadingIcon = { Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                                AssistChip(
                                    onClick = { composeDraft = ComposeDraft() },
                                    label = { Text("写邮件") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                            }

                            if (currentMailbox.items.isNotEmpty()) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("搜索发件人或邮件主题", maxLines = 1) },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                    trailingIcon = if (searchQuery.isNotEmpty()) {
                                        {
                                            IconButton(onClick = { searchQuery = "" }) {
                                                Icon(Icons.Rounded.Close, contentDescription = "清空搜索")
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ExpressiveChip(
                                        selected = !unreadOnly,
                                        onClick = { unreadOnly = false },
                                        label = "全部 (${currentMailbox.items.size})",
                                    )
                                    ExpressiveChip(
                                        selected = unreadOnly,
                                        onClick = { unreadOnly = true },
                                        label = "未读 ($unreadCount)",
                                    )
                                }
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

            if (selectedPreset?.mail != null) {
                if (filteredItems.isEmpty() && !isLoading) {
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
                                    "可以清空搜索词或切换回「全部」查看所有邮件。"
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
                        val shape = HubShapes.staticByIndex(index = index, size = filteredItems.size)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .hubContainer(shape = shape)
                                .clickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                    indication = ripple(),
                                ) {
                                    haptics.click()
                                    openMailDetail(header)
                                }
                                .padding(density.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (header.isUnread) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                    Text(
                                        text = header.sender.ifBlank { "未知发件人" },
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (header.isUnread) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatTimestamp(header.receivedAtEpochMs),
                                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = header.subject.ifBlank { "（无主题）" },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (header.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    val openedHeader = activeHeader
    if (openedHeader != null && selectedAccount != null) {
        val cacheKey = "${selectedAccount.id}_${openedHeader.uid}"
        val detail = detailCache[cacheKey]
        MailDetailSheet(
            header = openedHeader,
            detail = detail,
            loading = loadingDetail,
            error = detailError,
            onRetry = { openMailDetail(openedHeader, forceReload = true) },
            onCopyText = onCopyText,
            onOpenUrl = onOpenConsole,
            onMailto = { email ->
                activeHeader = null
                composeDraft = ComposeDraft(recipient = email)
            },
            onReply = { loaded ->
                val replyTo = extractEmailAddress(loaded.sender)
                val subject = if (loaded.subject.startsWith("Re:", ignoreCase = true)) {
                    loaded.subject
                } else {
                    "Re: ${loaded.subject}"
                }
                activeHeader = null
                composeDraft = ComposeDraft(recipient = replyTo, subject = subject)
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
                activeHeader = null
                composeDraft = ComposeDraft(subject = subject, body = quoted)
            },
            onToggleSeen = { loaded ->
                val targetSeen = loaded.isUnread
                updateLocalSeen(selectedAccount.id, loaded.uid, seen = targetSeen)
                scope.launch {
                    runCatching { onSetMailSeen(selectedAccount.id, loaded.uid, targetSeen) }
                        .onSuccess { onNotify(if (targetSeen) "已标为已读" else "已标为未读") }
                        .onFailure { err -> onNotify(err.message ?: "更新已读状态失败") }
                }
            },
            onRequestDelete = { uid -> pendingDeleteUid = uid },
            onDismiss = {
                activeHeader = null
                detailError = null
            },
        )
    }

    val uidToDelete = pendingDeleteUid
    if (uidToDelete != null && selectedAccount != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteUid = null },
            title = { Text("删除邮件") },
            text = { Text("确定要从服务器收件箱删除这封邮件吗？此操作无法撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteUid = null
                        activeHeader = null
                        val accId = selectedAccount.id
                        scope.launch {
                            runCatching { onDeleteMail(accId, uidToDelete) }
                                .onSuccess {
                                    val existing = mailboxStates[accId]
                                    if (existing != null) {
                                        mailboxStates[accId] = existing.copy(
                                            items = existing.items.filterNot { it.uid == uidToDelete },
                                        )
                                    }
                                    detailCache.remove("${accId}_$uidToDelete")
                                    onNotify("邮件已删除")
                                }
                                .onFailure { err ->
                                    onNotify(err.message ?: "删除邮件失败")
                                }
                        }
                    },
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteUid = null }) {
                    Text("取消")
                }
            },
        )
    }

    val activeDraft = composeDraft
    if (activeDraft != null && selectedAccount != null) {
        ComposeMailDialog(
            accountTitle = selectedAccount.title,
            initialDraft = activeDraft,
            onSend = { recipients, subject, body ->
                scope.launch {
                    runCatching { onSendMail(selectedAccount.id, recipients, subject, body) }
                        .onSuccess {
                            composeDraft = null
                            onNotify("邮件已发送")
                        }
                        .onFailure { err ->
                            onNotify(err.message ?: "发送失败")
                        }
                }
            },
            onDismiss = { composeDraft = null },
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

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun MailDetailSheet(
    header: MailHeader,
    detail: MailDetail?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onMailto: (String) -> Unit,
    onReply: (MailDetail) -> Unit,
    onForward: (MailDetail) -> Unit,
    onToggleSeen: (MailDetail) -> Unit,
    onRequestDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasHtml = !detail?.htmlBody.isNullOrBlank()
    var bodyMode by remember(detail?.uid, hasHtml) {
        mutableStateOf(if (hasHtml) MailBodyMode.HTML else MailBodyMode.PLAIN)
    }
    var showRemoteImages by remember(detail?.uid) { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = (detail?.subject ?: header.subject).ifBlank { "（无主题）" },
                style = MaterialTheme.typography.titleLarge,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "发件人：${(detail?.sender ?: header.sender).ifBlank { "未知发件人" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (!detail?.recipients.isNullOrEmpty()) {
                    Text(
                        text = "收件人：${detail?.recipients.orEmpty().joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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

            if (detail != null) {
                if (detail.extractedCode != null || detail.extractedActionUrl != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        detail.extractedCode?.let { code ->
                            Button(
                                onClick = { onCopyText("验证码", code) },
                                modifier = Modifier.heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("复制验证码：$code", maxLines = 1, softWrap = false)
                            }
                        }
                        detail.extractedActionUrl?.let { url ->
                            FilledTonalButton(
                                onClick = { onOpenUrl(url) },
                                modifier = Modifier.heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("打开验证链接", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { onCopyText("验证链接", url) },
                                modifier = Modifier.heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("复制链接", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                if (hasHtml) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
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
                                label = { Text(if (showRemoteImages) "图片已开" else "已隐藏图", maxLines = 1, softWrap = false) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (showRemoteImages) Icons.Rounded.Image else Icons.Rounded.HideImage,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                }

                if (detail.attachments.isNotEmpty()) {
                    val attachScroll = rememberScrollState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalFadingEdge(attachScroll)
                            .horizontalScroll(attachScroll),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        detail.attachments.forEach { att ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "${att.filename} (${formatFileSize(att.sizeBytes)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .hubContainer(shape = RoundedCornerShape(18.dp)),
                ) {
                    val html = detail.htmlBody
                    if (bodyMode == MailBodyMode.HTML && !html.isNullOrBlank()) {
                        MobileMailHtmlView(
                            rawHtml = html,
                            showRemoteImages = showRemoteImages,
                            onOpenUrl = onOpenUrl,
                            onMailto = onMailto,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val plainBody = detail.plainText.ifBlank { "（该邮件无正文内容）" }
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val annotated = remember(plainBody, primaryColor) {
                            buildLinkifiedText(plainBody, primaryColor, onOpenUrl)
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

                val bottomActionScroll = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalFadingEdge(bottomActionScroll)
                        .horizontalScroll(bottomActionScroll)
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
                        onClick = { onReply(detail) },
                        label = { Text("回复") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                    AssistChip(
                        onClick = { onForward(detail) },
                        label = { Text("转发") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Forward, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                    AssistChip(
                        onClick = { onToggleSeen(detail) },
                        label = { Text(if (detail.isUnread) "标为已读" else "标为未读") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (detail.isUnread) Icons.Rounded.MarkEmailRead else Icons.Rounded.MarkEmailUnread,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                    AssistChip(
                        onClick = { onCopyText("邮件正文", detail.plainText) },
                        label = { Text("复制正文") },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                    AssistChip(
                        onClick = { onRequestDelete(detail.uid) },
                        label = { Text("删除") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                }
            }
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun MobileMailHtmlView(
    rawHtml: String,
    showRemoteImages: Boolean,
    onOpenUrl: (String) -> Unit,
    onMailto: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val textColorHex = colorToHex(MaterialTheme.colorScheme.onSurface)
    val linkColorHex = colorToHex(MaterialTheme.colorScheme.primary)
    val fontSizeSp = MaterialTheme.typography.bodyMedium.fontSize.value.coerceIn(13f, 20f)
    val wrappedHtml = remember(rawHtml, textColorHex, linkColorHex, fontSizeSp, isDark) {
        buildResponsiveMailHtml(
            rawHtml = rawHtml,
            textColorHex = textColorHex,
            linkColorHex = linkColorHex,
            fontSizePx = fontSizeSp,
            isDark = isDark,
        )
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    loadsImagesAutomatically = true
                    blockNetworkImage = !showRemoteImages
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        isAlgorithmicDarkeningAllowed = isDark
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        return handleMailLink(url, onOpenUrl, onMailto)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                        handleMailLink(url.orEmpty(), onOpenUrl, onMailto)
                }
                // Allow smooth vertical/horizontal scrolling & pinch zoom inside ModalBottomSheet.
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
                loadDataWithBaseURL("https://localhost/", wrappedHtml, "text/html", "UTF-8", null)
                tag = Triple(wrappedHtml, showRemoteImages, isDark)
            }
        },
        update = { webView ->
            val currentTag = Triple(wrappedHtml, showRemoteImages, isDark)
            if (webView.tag != currentTag) {
                webView.settings.blockNetworkImage = !showRemoteImages
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    webView.settings.isAlgorithmicDarkeningAllowed = isDark
                }
                webView.loadDataWithBaseURL("https://localhost/", wrappedHtml, "text/html", "UTF-8", null)
                webView.tag = currentTag
            }
        },
    )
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
    if (url.startsWith("mailto:", ignoreCase = true)) {
        val email = url.removePrefix("mailto:").substringBefore('?').trim()
        if (email.isNotEmpty()) onMailto(email)
        return true
    }
    return true
}

private fun buildResponsiveMailHtml(
    rawHtml: String,
    textColorHex: String,
    linkColorHex: String,
    fontSizePx: Float,
    isDark: Boolean,
): String {
    val scheme = if (isDark) "dark" else "light"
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
              background: transparent;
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
        <body>$rawHtml</body>
        </html>
    """.trimIndent()
}

private fun colorToHex(color: Color): String {
    val argb = color.toArgb()
    return String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
}

private fun buildLinkifiedText(
    text: String,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
) = buildAnnotatedString {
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
    accountTitle: String,
    initialDraft: ComposeDraft,
    onSend: (List<String>, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var recipientsText by remember(initialDraft) { mutableStateOf(initialDraft.recipient) }
    var subject by remember(initialDraft) { mutableStateOf(initialDraft.subject) }
    var body by remember(initialDraft) { mutableStateOf(initialDraft.body) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发送邮件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "发件账号：$accountTitle",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = recipientsText,
                    onValueChange = { recipientsText = it },
                    label = { Text("收件人（逗号分隔）*") },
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
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val recipients = recipientsText.split(',', ';')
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
