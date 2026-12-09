package com.accounthub.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.accounthub.app.domain.model.Account
import com.accounthub.app.ui.components.HubDestination
import com.accounthub.app.ui.components.HubMotion
import com.accounthub.app.ui.components.HubTopBar
import com.accounthub.app.ui.components.rememberHubHaptics
import com.accounthub.app.ui.screens.AccountEditorSheet
import com.accounthub.app.ui.screens.AccountsScreen
import com.accounthub.app.ui.screens.BalanceEstimateDialog
import com.accounthub.app.ui.screens.InboxScreen
import com.accounthub.app.ui.screens.ManualQuotaDialog
import com.accounthub.app.ui.screens.RelayScreen
import com.accounthub.app.ui.screens.SettingsScreen
import com.accounthub.app.ui.screens.TotpDialog
import com.accounthub.app.ui.theme.AccountHubTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AccountHubApp(hub: AccountHubViewModel) {
    val state by hub.state.collectAsStateWithLifecycle()
    val updateState by hub.updateState.collectAsStateWithLifecycle()
    val presetsById = remember(hub.presets) { hub.presets.associateBy { it.id } }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHubHaptics()
    val snackbarHostState = remember { SnackbarHostState() }
    val pageStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    var destination by remember { mutableStateOf(HubDestination.ACCOUNTS) }
    var searchExpanded by remember { mutableStateOf(false) }

    var showEditor by remember { mutableStateOf(false) }
    var showAllGuidesDialog by remember { mutableStateOf(false) }
    var selectedInboxAccountId by remember { mutableStateOf<String?>(null) }
    var editingAccount by remember { mutableStateOf<Account?>(null) }
    var manualQuotaAccount by remember { mutableStateOf<Account?>(null) }
    var totpAccount by remember { mutableStateOf<Account?>(null) }
    var balanceEstimateAccount by remember { mutableStateOf<Account?>(null) }
    var pendingOAuthAccountId by remember { mutableStateOf<String?>(null) }
    var pendingExportContent by remember { mutableStateOf<Pair<String, String>?>(null) }

    val oauthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val accountId = pendingOAuthAccountId
        pendingOAuthAccountId = null
        if (accountId != null) {
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                hub.finishAuthorization(accountId, data)
            } else {
                hub.cancelAuthorization(accountId)
                scope.launch { snackbarHostState.showSnackbar("已取消 OAuth 授权") }
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val exportItem = pendingExportContent
        pendingExportContent = null
        if (uri != null && exportItem != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(exportItem.second.toByteArray(Charsets.UTF_8))
                        } ?: error("无法写入目标文件")
                    }
                }
                if (outcome.isSuccess) haptics.confirm()
                val msg = if (outcome.isSuccess) "已保存 ${exportItem.first}" else "保存失败：${outcome.exceptionOrNull()?.message}"
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        hub.clearMessage()
    }

    BackHandler(enabled = destination != HubDestination.ACCOUNTS) {
        haptics.click()
        destination = HubDestination.ACCOUNTS
    }

    fun copyToClipboard(label: String, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText(label, text))
        haptics.confirm()
        scope.launch { snackbarHostState.showSnackbar("已复制 $label") }
    }

    fun openConsole(url: String) {
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
        }.onFailure {
            scope.launch { snackbarHostState.showSnackbar("无法打开浏览器：$url") }
        }
    }

    AccountHubTheme(
        themePreference = state.theme,
        fontScale = state.fontScale,
    ) {
        val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        LaunchedEffect(hub.presets, isDarkSurface) {
            com.accounthub.app.ui.components.prewarmBrandIcons(
                context = context,
                presetIds = hub.presets.map { it.id },
                isDarkSurface = isDarkSurface,
            )
        }

        val emailAccounts = remember(state.allAccounts) {
            state.allAccounts.filter { it.category == com.accounthub.app.domain.model.Category.EMAIL }
        }
        val activeInboxAccount = emailAccounts.firstOrNull { it.id == selectedInboxAccountId }
            ?: emailAccounts.firstOrNull()
        val relayCount = remember(state.allAccounts) { state.allAccounts.count(Account::relayEnabled) }

        val activeGroupFilter = state.customGroupFilter
        val topPillLabel = when (destination) {
            HubDestination.ACCOUNTS -> when {
                state.relayOnlyFilter -> "已接入反代"
                activeGroupFilter != null -> activeGroupFilter
                else -> "全部工作区"
            }
            HubDestination.INBOX -> activeInboxAccount?.title ?: "收件箱"
            HubDestination.RELAY -> if (state.runningRelayPort != null) "反代 · :${state.runningRelayPort}" else "反代 · 已停止"
            HubDestination.SETTINGS -> "外观与偏好"
        }
        val topPillIcon = when (destination) {
            HubDestination.ACCOUNTS -> when {
                state.relayOnlyFilter -> androidx.compose.material.icons.Icons.Rounded.Hub
                state.customGroupFilter != null -> androidx.compose.material.icons.Icons.Rounded.FolderOpen
                else -> destination.icon
            }
            else -> destination.icon
        }
        val topMenuEntries = when (destination) {
            HubDestination.ACCOUNTS -> buildList {
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "ws_all",
                        label = "全部工作区",
                        icon = androidx.compose.material.icons.Icons.Rounded.AccountBalanceWallet,
                        badge = "${state.allAccounts.size}",
                        selected = !state.relayOnlyFilter && state.customGroupFilter == null,
                        onClick = {
                            hub.setRelayOnlyFilter(false)
                            hub.setCustomGroupFilter(null)
                        },
                    ),
                )
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "ws_relay",
                        label = "已接入反代",
                        icon = androidx.compose.material.icons.Icons.Rounded.Hub,
                        badge = "$relayCount",
                        selected = state.relayOnlyFilter,
                        onClick = { hub.setRelayOnlyFilter(true) },
                    ),
                )
                state.availableCustomGroups.forEach { (group, count) ->
                    add(
                        com.accounthub.app.ui.components.TopMenuEntry(
                            id = "ws_group_$group",
                            label = group,
                            icon = androidx.compose.material.icons.Icons.Rounded.FolderOpen,
                            badge = "$count",
                            selected = state.customGroupFilter == group,
                            onClick = { hub.setCustomGroupFilter(group) },
                        ),
                    )
                }
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "act_add",
                        label = "添加新账号",
                        icon = Icons.Rounded.Add,
                        dividerBefore = true,
                        onClick = {
                            editingAccount = null
                            showEditor = true
                        },
                    ),
                )
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "act_guide",
                        label = "查看 6 类导入教程",
                        icon = androidx.compose.material.icons.Icons.AutoMirrored.Rounded.MenuBook,
                        onClick = { showAllGuidesDialog = true },
                    ),
                )
            }
            HubDestination.INBOX -> buildList {
                emailAccounts.forEach { acc ->
                    add(
                        com.accounthub.app.ui.components.TopMenuEntry(
                            id = "mail_${acc.id}",
                            label = acc.title,
                            icon = androidx.compose.material.icons.Icons.Rounded.MailOutline,
                            selected = acc.id == activeInboxAccount?.id,
                            onClick = { selectedInboxAccountId = acc.id },
                        ),
                    )
                }
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "mail_add",
                        label = "添加邮箱账号",
                        icon = Icons.Rounded.Add,
                        dividerBefore = emailAccounts.isNotEmpty(),
                        onClick = {
                            editingAccount = null
                            showEditor = true
                        },
                    ),
                )
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "mail_guide",
                        label = "邮箱授权码 / OAuth 教程",
                        icon = androidx.compose.material.icons.Icons.AutoMirrored.Rounded.MenuBook,
                        onClick = { showAllGuidesDialog = true },
                    ),
                )
            }
            HubDestination.RELAY -> listOf(
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "relay_toggle",
                    label = if (state.runningRelayPort != null) "停止本地网关" else "启动本地网关",
                    icon = androidx.compose.material.icons.Icons.Rounded.PowerSettingsNew,
                    badge = state.runningRelayPort?.let { ":$it" },
                    onClick = {
                        val running = state.runningRelayPort != null
                        hub.setRelay(!running, state.runningRelayPort ?: 18765)
                    },
                ),
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "relay_copy_token",
                    label = "复制 POCKET_RELAY_TOKEN",
                    icon = androidx.compose.material.icons.Icons.Rounded.Key,
                    onClick = {
                        scope.launch {
                            copyToClipboard("POCKET_RELAY_TOKEN", hub.relayToken())
                        }
                    },
                ),
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "relay_guide",
                    label = "查看客户端接入教程",
                    icon = androidx.compose.material.icons.Icons.AutoMirrored.Rounded.MenuBook,
                    dividerBefore = true,
                    onClick = { showAllGuidesDialog = true },
                ),
            )
            HubDestination.SETTINGS -> listOf(
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "theme_system",
                    label = "主题：跟随系统",
                    icon = androidx.compose.material.icons.Icons.Rounded.BrightnessAuto,
                    selected = state.theme == ThemePreference.SYSTEM,
                    onClick = { hub.setTheme(ThemePreference.SYSTEM) },
                ),
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "theme_light",
                    label = "主题：浅色模式",
                    icon = androidx.compose.material.icons.Icons.Rounded.LightMode,
                    selected = state.theme == ThemePreference.LIGHT,
                    onClick = { hub.setTheme(ThemePreference.LIGHT) },
                ),
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "theme_dark",
                    label = "主题：深色模式",
                    icon = androidx.compose.material.icons.Icons.Rounded.DarkMode,
                    selected = state.theme == ThemePreference.DARK,
                    onClick = { hub.setTheme(ThemePreference.DARK) },
                ),
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "settings_guide",
                    label = "查看 6 类导入教程",
                    icon = androidx.compose.material.icons.Icons.AutoMirrored.Rounded.MenuBook,
                    dividerBefore = true,
                    onClick = { showAllGuidesDialog = true },
                ),
            )
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surface,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                HubTopBar(
                    current = destination,
                    pillLabel = topPillLabel,
                    pillIcon = topPillIcon,
                    menuEntries = topMenuEntries,
                    searchQuery = state.searchQuery,
                    searchExpanded = searchExpanded,
                    onToggleSearch = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) hub.setSearch("")
                    },
                    onSearchQueryChange = hub::setSearch,
                    isBusy = state.probingAccountId != null,
                )
            },
            bottomBar = {
                val hasUpdate = updateState is com.accounthub.app.update.UpdateState.Available ||
                    updateState is com.accounthub.app.update.UpdateState.ReadyToInstall
                com.accounthub.app.ui.components.HubBottomBar(
                    current = destination,
                    onSelectDestination = { target -> destination = target },
                    relayRunningPort = state.runningRelayPort,
                    hasUpdateAvailable = hasUpdate,
                )
            },
            floatingActionButton = {
                if (destination == HubDestination.ACCOUNTS && state.allAccounts.isNotEmpty()) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            haptics.click()
                            editingAccount = null
                            showEditor = true
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text("添加账号") },
                    )
                }
            },
        ) { innerPadding ->
            AnimatedContent(
                targetState = destination,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                transitionSpec = {
                    val isForward = targetState.ordinal >= initialState.ordinal
                    HubMotion.hubPageTransition(isForward)
                },
                label = "hubDestination",
            ) { page ->
                pageStateHolder.SaveableStateProvider(key = page.name) {
                    when (page) {
                        HubDestination.ACCOUNTS -> AccountsScreen(
                            state = state,
                            presetsById = presetsById,
                            onSelectCategory = hub::setCategory,
                            onSelectProvider = hub::setProvider,
                            onSelectGrouping = hub::setGrouping,
                            onClearFilters = {
                                hub.setCategory(null)
                                hub.setProvider(null)
                                hub.setRelayOnlyFilter(false)
                                hub.setCustomGroupFilter(null)
                                hub.setSearch("")
                                searchExpanded = false
                            },
                            onAddAccount = {
                                editingAccount = null
                                showEditor = true
                            },
                            onOpenImportGuide = {
                                showAllGuidesDialog = true
                            },
                            onEditAccount = { account ->
                                editingAccount = account
                                showEditor = true
                            },
                            onDeleteAccount = { account -> hub.delete(account.id) },
                            onProbeAccount = { account, discover -> hub.probe(account.id, discover) },
                            onApplyDiscoveredRoutes = { account, routes ->
                                hub.save(account.copy(upstreamRoutes = routes))
                                scope.launch { snackbarHostState.showSnackbar("已更新上游原生协议") }
                            },
                            onRecordManualQuota = { account -> manualQuotaAccount = account },
                            onOpenTotp = { account -> totpAccount = account },
                            onEstimateBalance = { account -> balanceEstimateAccount = account },
                            onOpenConsole = ::openConsole,
                            onOpenMailbox = { account ->
                                selectedInboxAccountId = account.id
                                destination = HubDestination.INBOX
                            },
                            onCopyEmail = { email -> copyToClipboard("邮箱地址", email) },
                        )

                        HubDestination.INBOX -> InboxScreen(
                            accounts = state.allAccounts,
                            presetsById = presetsById,
                            onFetchInbox = hub::inbox,
                            onFetchMailDetail = hub::mailDetail,
                            onSetMailSeen = hub::setMailSeen,
                            onDeleteMail = hub::deleteMail,
                            onFetchCapacity = hub::mailCapacity,
                            onSendMail = hub::sendMail,
                            onStartOAuth = { accountId, config ->
                                scope.launch {
                                    runCatching { hub.authorizationIntent(accountId, config) }
                                        .onSuccess { intent ->
                                            pendingOAuthAccountId = accountId
                                            oauthLauncher.launch(intent)
                                        }
                                        .onFailure { err ->
                                            snackbarHostState.showSnackbar(err.message ?: "请先在账号中配置 OAuth Client ID")
                                        }
                                }
                            },
                            onOpenConsole = ::openConsole,
                            onCopyText = ::copyToClipboard,
                            onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            externalSelectedAccountId = activeInboxAccount?.id,
                            onSelectedAccountChange = { id -> selectedInboxAccountId = id },
                        )

                        HubDestination.RELAY -> {
                            val logs by hub.logs.collectAsStateWithLifecycle()
                            RelayScreen(
                                state = state,
                                logs = logs,
                                onToggleRelay = hub::setRelay,
                                onReadRelayToken = hub::relayToken,
                                onCheckHealth = hub::checkRelayHealth,
                                onReadPoolStatus = hub::relaySchedulerSnapshot,
                                onClearCooldown = hub::clearRelayCooldown,
                                onCopyText = ::copyToClipboard,
                                onSaveConfigFile = { filename, text ->
                                    pendingExportContent = filename to text
                                    createDocumentLauncher.launch(filename)
                                },
                            )
                        }

                        HubDestination.SETTINGS -> SettingsScreen(
                            theme = state.theme,
                            fontScale = state.fontScale,
                            updateState = updateState,
                            hasGithubUpdateToken = state.hasGithubUpdateToken,
                            onSelectTheme = hub::setTheme,
                            onSelectFontScale = hub::setFontScale,
                            onCheckUpdate = { hub.checkForUpdates(silent = false) },
                            onDownloadUpdate = hub::downloadUpdate,
                            onCancelUpdate = hub::cancelUpdateDownload,
                            onSaveGithubToken = hub::setGithubUpdateToken,
                            onInstallApk = { apkPath ->
                                val apkFile = java.io.File(apkPath)
                                if (!apkFile.isFile) {
                                    scope.launch { snackbarHostState.showSnackbar("安装包不存在，请重新下载") }
                                } else if (!com.accounthub.app.update.AppUpdater.canRequestPackageInstalls(context)) {
                                    runCatching {
                                        context.startActivity(
                                            com.accounthub.app.update.AppUpdater.buildInstallPermissionIntent(context),
                                        )
                                    }
                                    scope.launch {
                                        snackbarHostState.showSnackbar("请先开启「允许安装未知应用」，返回后再次点击立即安装")
                                    }
                                } else {
                                    runCatching {
                                        context.startActivity(
                                            com.accounthub.app.update.AppUpdater.buildInstallApkIntent(context, apkFile),
                                        )
                                    }.onFailure { err ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar("调起安装器失败：${err.message}")
                                        }
                                    }
                                }
                            },
                            onOpenUrl = ::openConsole,
                        )
                    }
                }
            }
        }

        if (showAllGuidesDialog) {
            com.accounthub.app.ui.screens.AllImportGuidesDialog(
                onDismiss = { showAllGuidesDialog = false },
            )
        }

        if (showEditor) {
            AccountEditorSheet(
                editingAccount = editingAccount,
                presets = hub.presets,
                onNewAccount = hub::newAccount,
                onSaveAndVerify = hub::saveAndVerify,
                onAutoProbe = { id -> hub.probe(id, discoverModels = true) },
                onOpenUrl = ::openConsole,
                channelSignIn = state.channelSignIn,
                channelSignedInIds = state.credentialPresence.filterValues { it }.keys,
                channelRegions = state.channelRegions,
                onChannelStart = hub::startChannelSignIn,
                onChannelCode = hub::submitChannelCode,
                onChannelToken = { id, raw -> hub.submitChannelToken(id, raw, state.channelRegions[id]) },
                onChannelRegion = hub::setChannelRegion,
                onChannelCancel = hub::cancelChannelSignIn,
                onDismiss = {
                    showEditor = false
                    editingAccount = null
                },
            )
        }

        manualQuotaAccount?.let { account ->
            ManualQuotaDialog(
                account = account,
                preset = presetsById[account.presetId],
                onRecord = { window ->
                    hub.recordQuota(account.id, window)
                    manualQuotaAccount = null
                },
                onDismiss = { manualQuotaAccount = null },
            )
        }

        totpAccount?.let { account ->
            TotpDialog(
                account = account,
                onGenerateTotp = hub::generateTotp,
                onCopy = { code -> copyToClipboard("验证码", code) },
                onDismiss = { totpAccount = null },
            )
        }

        balanceEstimateAccount?.let { account ->
            val probe = state.quotaResults[account.id]
            BalanceEstimateDialog(
                account = account,
                balances = probe?.balances.orEmpty(),
                discoveredModels = probe?.modelIds.orEmpty(),
                onEstimate = hub::estimateBalanceTokens,
                onDismiss = { balanceEstimateAccount = null },
            )
        }
    }
}
