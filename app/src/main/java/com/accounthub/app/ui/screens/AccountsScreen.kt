package com.accounthub.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.QuotaProbeResult
import com.accounthub.app.domain.channel.ChannelSignIn
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.GroupBy
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.ui.AccountHubUiState
import com.accounthub.app.ui.components.ExpressiveChip
import com.accounthub.app.ui.components.HubMotion
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.displayLabel
import com.accounthub.app.ui.components.fitsAlongside
import com.accounthub.app.ui.components.formatBalance
import com.accounthub.app.ui.components.formatQuotaMetric
import com.accounthub.app.ui.components.formatResetTime
import com.accounthub.app.ui.components.horizontalFadingEdge
import com.accounthub.app.ui.components.inlineTextWidth
import com.accounthub.app.ui.components.rememberHubHaptics
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import com.accounthub.app.ui.theme.useStackedRows

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AccountsScreen(
    state: AccountHubUiState,
    presetsById: Map<String, ProviderPreset>,
    onSelectCategory: (Category?) -> Unit,
    onSelectProvider: (String?) -> Unit,
    onSelectGrouping: (GroupBy) -> Unit,
    onClearFilters: () -> Unit,
    onAddAccount: () -> Unit,
    onOpenImportGuide: () -> Unit,
    onEditAccount: (Account) -> Unit,
    onDeleteAccount: (Account) -> Unit,
    onProbeAccount: (Account, Boolean) -> Unit,
    onApplyDiscoveredRoutes: (Account, Set<RelayRoute>) -> Unit,
    onRecordManualQuota: (Account) -> Unit,
    onOpenTotp: (Account) -> Unit,
    onEstimateBalance: (Account) -> Unit,
    onOpenConsole: (String) -> Unit,
    onOpenMailbox: (Account) -> Unit,
    onCopyEmail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    val haptics = rememberHubHaptics()
    var pendingDelete by remember { mutableStateOf<Account?>(null) }
    var groupingMenu by remember { mutableStateOf(false) }
    val isSegmentedGroups = state.groupBy != GroupBy.NONE

    val groupedAccounts = remember(state.accounts, state.groupBy) {
        when (state.groupBy) {
            GroupBy.NONE -> listOf("" to state.accounts)
            GroupBy.TIER ->
                state.accounts
                    .groupBy { it.planTier.ifBlank { "未设等级" } }
                    .entries
                    .sortedBy { it.key == "未设等级" }
                    .map { it.key to it.value }
            GroupBy.CUSTOM_GROUP ->
                state.accounts
                    .groupBy { it.customGroup.ifBlank { "未分组" } }
                    .entries
                    .sortedBy { it.key == "未分组" }
                    .map { it.key to it.value }
        }
    }

    val hasActiveFilter = state.categoryFilter != null ||
        state.providerFilter != null ||
        state.relayOnlyFilter ||
        state.customGroupFilter != null ||
        state.searchQuery.isNotBlank()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = density.pagePadding,
            end = density.pagePadding,
            top = 4.dp,
            bottom = density.pagePadding,
        ),
        verticalArrangement = Arrangement.spacedBy(if (isSegmentedGroups) 3.dp else density.cardSpacing),
    ) {
        if (state.allAccounts.isNotEmpty()) {
            item(key = "add_account") {
                AddAccountButton(onAddAccount)
            }
        }
        item(key = "category_filters", contentType = "filter_row") {
            val categoryScroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (isSegmentedGroups) 6.dp else 0.dp)
                    .horizontalFadingEdge(categoryScroll)
                    .horizontalScroll(categoryScroll),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExpressiveChip(
                    selected = state.categoryFilter == null,
                    onClick = { onSelectCategory(null) },
                    label = "全部",
                )
                Category.entries.forEach { category ->
                    ExpressiveChip(
                        selected = state.categoryFilter == category,
                        onClick = {
                            onSelectCategory(if (state.categoryFilter == category) null else category)
                        },
                        label = category.displayLabel(),
                    )
                }
            }
        }

        if (state.availableProviders.isNotEmpty()) {
            item(key = "provider_quick_filters", contentType = "filter_row") {
                val providerScroll = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isSegmentedGroups) 6.dp else 0.dp)
                        .horizontalFadingEdge(providerScroll)
                        .horizontalScroll(providerScroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "多账号平台",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.availableProviders.forEach { provider ->
                        val selected = state.providerFilter == provider.id
                        ExpressiveChip(
                            selected = selected,
                            onClick = { onSelectProvider(if (selected) null else provider.id) },
                            label = "${provider.name} (${provider.count})",
                        )
                    }
                }
            }
        }

        item(key = "grouping_row", contentType = "grouping_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (isSegmentedGroups) 6.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val count = if (hasActiveFilter) "${state.accounts.size} / ${state.allAccounts.size} 个账号" else "${state.accounts.size} 个账号"
                Text(
                    count,
                    style = MaterialTheme.typography.labelLarge.tabularNumbers,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    TextButton(onClick = { groupingMenu = true }) { Text(state.groupBy.displayLabel()) }
                    DropdownMenu(expanded = groupingMenu, onDismissRequest = { groupingMenu = false }) {
                        GroupBy.entries.forEach { grouping ->
                            DropdownMenuItem(
                                text = { Text(grouping.displayLabel()) },
                                leadingIcon = if (grouping == state.groupBy) {
                                    { Icon(Icons.Rounded.Check, contentDescription = "当前分组") }
                                } else {
                                    null
                                },
                                onClick = {
                                    groupingMenu = false
                                    onSelectGrouping(grouping)
                                },
                            )
                        }
                    }
                }
            }
        }

        if (state.accounts.isEmpty()) {
            item(key = "empty_state", contentType = "empty_state") {
                EmptyAccountsState(
                    hasActiveFilter = hasActiveFilter,
                    onClearFilters = onClearFilters,
                    onAddAccount = onAddAccount,
                    onOpenImportGuide = onOpenImportGuide,
                )
            }
        } else {
            groupedAccounts.forEach { (groupTitle, accounts) ->
                if (groupTitle.isNotEmpty()) {
                    item(key = "group_header_$groupTitle", contentType = "group_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = groupTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = "${accounts.size}",
                                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                itemsIndexed(
                    items = accounts,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "account_card" },
                ) { _, account ->
                    AccountCard(
                        account = account,
                        preset = presetsById[account.presetId],
                        probeResult = state.quotaResults[account.id],
                        probeError = state.probeErrors[account.id],
                        hasCredentials = state.credentialPresence[account.id] ?: false,
                        verification = (state.channelSignIn[account.id] as? ChannelSignIn.Done)?.verification,
                        nowMs = state.clockNowMs,
                        isProbing = account.id in state.probingAccountIds,
                        discoverOnRetry = state.lastProbeDiscoverModels[account.id] == true,
                        onEdit = { onEditAccount(account) },
                        onDelete = {
                            haptics.heavy()
                            pendingDelete = account
                        },
                        onProbe = { discover ->
                            haptics.click()
                            onProbeAccount(account, discover)
                        },
                        onApplyDiscoveredRoutes = { routes ->
                            haptics.confirm()
                            onApplyDiscoveredRoutes(account, routes)
                        },
                        onRecordManualQuota = { onRecordManualQuota(account) },
                        onOpenTotp = { onOpenTotp(account) },
                        onEstimateBalance = { onEstimateBalance(account) },
                        onOpenConsole = onOpenConsole,
                        onOpenMailbox = { onOpenMailbox(account) },
                        onCopyEmail = { onCopyEmail(account.title) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        ),
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除账号") },
            text = { Text("确定删除「${target.title}」吗？该账号对应的本地加密凭证与额度记录也会一并清除。") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAccount(target)
                        pendingDelete = null
                    },
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountCard(
    account: Account,
    preset: ProviderPreset?,
    probeResult: QuotaProbeResult?,
    probeError: String?,
    hasCredentials: Boolean,
    verification: ChannelSignIn.Verification?,
    nowMs: Long,
    isProbing: Boolean,
    discoverOnRetry: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onProbe: (Boolean) -> Unit,
    onApplyDiscoveredRoutes: (Set<RelayRoute>) -> Unit,
    onRecordManualQuota: () -> Unit,
    onOpenTotp: () -> Unit,
    onEstimateBalance: () -> Unit,
    onOpenConsole: (String) -> Unit,
    onOpenMailbox: () -> Unit,
    onCopyEmail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    val providerName = preset?.name ?: account.presetId
    val isEmailAccount = account.category == Category.EMAIL
    val canLiveProbe = !isEmailAccount && account.billingProbeType != BillingProbe.LOCAL && account.baseUrl.isNotBlank()
    val channel = com.accounthub.app.domain.channel.Channel.of(account.presetId)
    val canDiscoverModels = if (channel != null) {
        channel.upstream.modelsPath != null && hasCredentials
    } else {
        account.baseUrl.isNotBlank() && account.category in setOf(Category.API, Category.AI_CODE, Category.AI_CHAT)
    }
    val supportsManualQuota = !isEmailAccount && (
        account.billingProbeType == BillingProbe.LOCAL ||
            !preset?.quotas.isNullOrEmpty()
        )
    val isChannelAccount = channel != null
    val needsCredentials = !hasCredentials && (
        isChannelAccount ||
            account.authType in setOf(
                AuthType.API_KEY,
                AuthType.AUTO_DETECT,
                AuthType.CUSTOM_API,
                AuthType.IMAP_APP_PASSWORD,
                AuthType.OAUTH2,
            )
        )
    val emailProtocolReady = isEmailAccount && hasCredentials && preset?.mail != null
    var expanded by rememberSaveable(account.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val balances = probeResult?.balances.orEmpty()
    val evidence = probeResult?.routeEvidence.orEmpty()
    val supportsInbox = isEmailAccount && preset?.mail != null
    val supportsModelRead = canDiscoverModels && (channel != null || account.billingProbeType != BillingProbe.AUTO)
    val supportsTotp = account.authType == AuthType.WEB_TOTP && hasCredentials && !isChannelAccount
    val consoleUrl = preset?.consoleUrl.orEmpty()
    val modelAction = if (isChannelAccount) "刷新模型" else "探测模型"
    val primary = when {
        supportsInbox -> "打开收件箱"
        probeError != null -> "重试"
        needsCredentials -> "编辑"
        canLiveProbe -> "查额"
        supportsModelRead -> modelAction
        supportsTotp -> "验证码"
        supportsManualQuota -> "记额度"
        else -> "编辑"
    }
    val primaryAction: () -> Unit = when {
        supportsInbox -> onOpenMailbox
        probeError != null -> {
            { onProbe(discoverOnRetry) }
        }
        needsCredentials -> onEdit
        canLiveProbe -> {
            { onProbe(false) }
        }
        supportsModelRead -> {
            { onProbe(true) }
        }
        supportsTotp -> onOpenTotp
        supportsManualQuota -> onRecordManualQuota
        else -> onEdit
    }
    val summary = buildList {
        if (isProbing) add("正在检查")
        if (needsCredentials) add("未配置凭证")
        if (isChannelAccount && hasCredentials) {
            when (verification) {
                ChannelSignIn.Verification.Passed -> add("验证通过")
                is ChannelSignIn.Verification.Failed -> add("调用验证失败")
                else -> add("已保存凭证")
            }
        }
        if (emailProtocolReady) add(if (account.authType == AuthType.OAUTH2) "OAuth 已配置" else "IMAP 已配置")
        if (account.relayEnabled) add("反代 · ${account.enabledRoutes.joinToString("/") { it.displayLabel() }.ifBlank { "未选协议" }}")
        if (probeError != null) {
            add("检查失败")
        } else {
            balances.firstOrNull()?.let { add(formatBalance(it)) }
            account.quotas.firstOrNull()?.let { add("${it.label} ${formatQuotaMetric(it)}") }
            if (probeResult?.isModelListAvailable == true) add("${probeResult.modelIds.size} 个模型")
        }
        if (isEmpty() && canLiveProbe) add("待查额")
        if (isEmpty() && supportsModelRead) add("待验证模型")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec())
            .padding(vertical = density.rowSpacing),
        verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
    ) {
        HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = if (expanded) "收起账号详情" else "展开账号详情") { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProviderIconBadge(presetId = account.presetId, category = account.category)
                Column(Modifier.weight(1f)) {
                    Text(providerName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (account.title != providerName) {
                        Text(
                            account.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "账号更多操作") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    fun invoke(action: () -> Unit) {
                        menuOpen = false
                        action()
                    }
                    DropdownMenuItem(text = { Text("编辑账号") }, onClick = { invoke(onEdit) })
                    if (isEmailAccount) DropdownMenuItem(text = { Text("复制地址") }, onClick = { invoke(onCopyEmail) })
                    if (canLiveProbe && primary != "查额") {
                        DropdownMenuItem(text = { Text("查额") }, enabled = !isProbing, onClick = { invoke { onProbe(false) } })
                    }
                    if (supportsModelRead && primary != modelAction) {
                        DropdownMenuItem(text = { Text(modelAction) }, enabled = !isProbing, onClick = { invoke { onProbe(true) } })
                    }
                    if (supportsManualQuota && primary != "记额度") {
                        DropdownMenuItem(text = { Text("记额度") }, onClick = { invoke(onRecordManualQuota) })
                    }
                    if (supportsTotp && primary != "验证码") {
                        DropdownMenuItem(text = { Text("验证码") }, onClick = { invoke(onOpenTotp) })
                    }
                    if (consoleUrl.startsWith("https://")) {
                        DropdownMenuItem(text = { Text(if (isEmailAccount) "网页邮箱" else "控制台") }, onClick = { invoke { onOpenConsole(consoleUrl) } })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("删除账号", color = MaterialTheme.colorScheme.error) },
                        onClick = { invoke(onDelete) },
                    )
                }
            }
        }
        val summaryText = summary.take(2).joinToString(" · ").ifBlank { account.planTier.ifBlank { "已添加" } }
        val summaryStyle = MaterialTheme.typography.bodySmall.tabularNumbers
        val summaryColor = if (probeError != null || verification is ChannelSignIn.Verification.Failed) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
        val actionWidth = inlineTextWidth(primary, MaterialTheme.typography.labelLarge) + 32.dp
        val summaryWidth = inlineTextWidth(summaryText, summaryStyle)
        val primaryButton: @Composable () -> Unit = {
            TextButton(
                enabled = !isProbing || supportsInbox,
                onClick = primaryAction,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(primary) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (fitsAlongside(maxWidth, summaryWidth, actionWidth.coerceAtLeast(48.dp), 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(summaryText, style = summaryStyle, color = summaryColor, modifier = Modifier.weight(1f))
                    primaryButton()
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Text(summaryText, style = summaryStyle, color = summaryColor)
                    Box(Modifier.align(Alignment.End)) { primaryButton() }
                }
            }
        }
        if (isProbing) LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (!expanded && evidence.isNotEmpty() && account.upstreamRoutes != evidence.keys) {
            TextButton(onClick = { expanded = true }) { Text("查看发现的上游协议") }
        }
        if (expanded) {
            HorizontalDivider()
            if (summary.size > 2) {
                Text(summary.drop(2).joinToString(" · "), style = summaryStyle, color = summaryColor)
            }
            if (account.planTier.isNotBlank() || account.customGroup.isNotBlank() || account.relayEnabled || needsCredentials || emailProtocolReady) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (account.planTier.isNotBlank()) {
                        MetaPill(account.planTier, MaterialTheme.colorScheme.surfaceContainerHigh)
                    }
                    if (emailProtocolReady) {
                        MetaPill(
                            text = if (account.authType == AuthType.OAUTH2) "OAuth 已配置" else "IMAP / SMTP 已配置",
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (account.customGroup.isNotBlank()) {
                        MetaPill(text = "分组 · ${account.customGroup}", container = MaterialTheme.colorScheme.surfaceContainerHigh)
                    }
                    if (account.relayEnabled) {
                        val routesText = account.enabledRoutes.joinToString("/") { it.displayLabel() }.ifBlank { "未选协议" }
                        MetaPill(
                            text = "反代 · $routesText",
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    if (needsCredentials) {
                        MetaPill(
                            text = "未配置凭证",
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (account.customNote.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = account.customNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            if (probeError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "查额失败：$probeError",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onProbe(discoverOnRetry) }) {
                            Text("重试")
                        }
                    }
                }
            }

            if (balances.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "账户余额（实时）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = balances.joinToString(" · ") { formatBalance(it) },
                                style = MaterialTheme.typography.titleMedium.tabularNumbers,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FilledTonalButton(
                            onClick = onEstimateBalance,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "余额折算",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (account.quotas.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(density.rowSpacing)) {
                    account.quotas.forEach { window ->
                        QuotaWindowRow(window = window, nowMs = nowMs)
                    }
                }
            } else if (balances.isEmpty() && !isEmailAccount) {
                val hint = when {
                    needsCredentials -> "凭证缺失，点击「更多 → 编辑账号」补齐 API Key 或授权凭据后再测活"
                    probeResult != null && probeResult.source == BillingProbe.LOCAL -> "该平台未提供实时查额数据，可按需手动记录台账"
                    account.billingProbeType == BillingProbe.LOCAL && !preset?.quotas.isNullOrEmpty() ->
                        "待记录：点击「记额度」录入当前周期余量"
                    canLiveProbe && account.lastCheckedAt == 0L -> "待检查：点击「测活查额」获取最新余额或额度窗口"
                    canDiscoverModels && account.lastCheckedAt == 0L -> "待测活：点击「探测模型/协议」验证密钥连通性与可用模型"
                    account.authType == AuthType.WEB_TOTP -> "网页订阅账号：可按需点击「记额度」记录订阅周期余量"
                    else -> "暂未记录额度，可按需点击「记额度」手动维护"
                }
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (probeResult != null && probeResult.isModelListAvailable) {
                val preview = probeResult.modelIds.joinToString("、")
                SelectionContainer {
                    Text(
                        text = if (preview.isEmpty()) "上游未返回可用模型" else "已发现模型：$preview",
                        style = MaterialTheme.typography.bodySmall.tabularNumbers,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (evidence.isNotEmpty()) {
                val discoveredRoutes = evidence.keys
                val alreadyApplied = account.upstreamRoutes == discoveredRoutes
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Route,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = "探测到上游原生协议",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Text(
                            text = evidence.entries.joinToString(" · ") { (route, source) ->
                                "${route.displayLabel()} (${source.displayLabel()})"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            if (alreadyApplied) {
                                Text(
                                    text = "已写入上游协议",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                FilledTonalButton(
                                    onClick = { onApplyDiscoveredRoutes(discoveredRoutes) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("确认写入上游协议")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuotaWindowRow(window: QuotaWindow, nowMs: Long) {
    val density = LocalHubDensity.current
    val stacked = useStackedRows()
    val animatedProgress by animateFloatAsState(
        targetValue = (window.percent.coerceIn(0, 100)) / 100f,
        animationSpec = HubMotion.springySpec(),
        label = "quotaProgress",
    )
    val indicatorColor = when {
        window.percent <= 15 -> MaterialTheme.colorScheme.error
        window.tone == "tertiary" -> MaterialTheme.colorScheme.tertiary
        window.tone == "secondary" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f),
            ) {
                Text(
                    text = window.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (stacked) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Surface(
                    color = if (window.confidenceSource == QuotaSource.LIVE) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = window.confidenceSource.displayLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (window.confidenceSource == QuotaSource.LIVE) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = formatQuotaMetric(window),
                style = MaterialTheme.typography.labelLarge.tabularNumbers.copy(fontWeight = FontWeight.SemiBold),
                color = indicatorColor,
                modifier = if (stacked) Modifier.fillMaxWidth() else Modifier,
            )
        }
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(density.quotaBarHeight)
                .clip(RoundedCornerShape(99.dp)),
            color = indicatorColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        Text(
            text = formatResetTime(window.resetAtEpochMs, window.justReset, nowMs),
            style = MaterialTheme.typography.bodySmall.tabularNumbers,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MetaPill(
    text: String,
    container: Color,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        color = container,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun EmptyAccountsState(
    hasActiveFilter: Boolean,
    onClearFilters: () -> Unit,
    onAddAccount: () -> Unit,
    onOpenImportGuide: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (hasActiveFilter) Icons.Rounded.SearchOff else Icons.Rounded.AccountBalanceWallet,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
        }
        Text(
            text = if (hasActiveFilter) "当前筛选无匹配账号" else "还没有托管任何账号",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = if (hasActiveFilter) {
                "可以清空搜索词或切换分类查看全部账号。"
            } else {
                "支持 75 个主流邮箱、AI 对话、编程 IDE 与 API 平台，凭证本地隔离保存。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (hasActiveFilter) {
            OutlinedButton(
                onClick = onClearFilters,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("重置筛选")
            }
        } else {
            AddAccountButton(onAddAccount)
            TextButton(
                onClick = onOpenImportGuide,
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text("查看教程与错误提示")
            }
        }
    }
}

@Composable
private fun AddAccountButton(onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val offset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (pressed) 1.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(160, easing = HubMotion.FancyTransitionEasing),
        label = "addAccountPress",
    )
    Button(
        onClick = onClick,
        interactionSource = interaction,
        modifier = Modifier.heightIn(min = 48.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = com.accounthub.app.ui.theme.HubAccent,
            contentColor = androidx.compose.ui.graphics.Color.White,
        ),
    ) {
        Row(Modifier.offset(y = offset), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加账号")
        }
    }
}
