package com.accounthub.app.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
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
import com.accounthub.app.ui.screens.MailboxImportSheet
import com.accounthub.app.ui.screens.ManualQuotaDialog
import com.accounthub.app.ui.screens.RelayScreen
import com.accounthub.app.ui.screens.SettingsScreen
import com.accounthub.app.ui.screens.TotpDialog
import com.accounthub.app.ui.theme.AccountHubTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class MimeAwareCreateDocument : ActivityResultContracts.CreateDocument("application/octet-stream") {
    override fun createIntent(context: Context, input: String): Intent {
        val mime = when {
            input.endsWith(".json", ignoreCase = true) -> "application/json"
            input.endsWith(".toml", ignoreCase = true) -> "application/toml"
            input.endsWith(".sh", ignoreCase = true) -> "application/x-sh"
            else -> "text/plain"
        }
        return super.createIntent(context, input).setType(mime)
    }
}

@Composable
fun AccountHubApp(hub: AccountHubViewModel) {
    val state by hub.state.collectAsStateWithLifecycle()
    val updateState by hub.updateState.collectAsStateWithLifecycle()
    val mailboxStates by hub.mailboxStates.collectAsStateWithLifecycle()
    val mailDetailState by hub.mailDetailState.collectAsStateWithLifecycle()
    val presetsById = remember(hub.presets) { hub.presets.associateBy { it.id } }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHubHaptics()
    val snackbarHostState = remember { SnackbarHostState() }
    val pageStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    var destination by rememberSaveable { mutableStateOf(HubDestination.ACCOUNTS) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }

    var showMailboxImport by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var showAllGuidesDialog by remember { mutableStateOf(false) }
    var selectedInboxAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingAccount by remember { mutableStateOf<Account?>(null) }
    var manualQuotaAccount by remember { mutableStateOf<Account?>(null) }
    var totpAccount by remember { mutableStateOf<Account?>(null) }
    var balanceEstimateAccount by remember { mutableStateOf<Account?>(null) }
    var pendingOAuthAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportText by rememberSaveable { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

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
        contract = MimeAwareCreateDocument(),
    ) { uri ->
        val exportName = pendingExportName
        val exportBody = pendingExportText
        pendingExportName = null
        pendingExportText = null
        if (uri != null && exportName != null && exportBody != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(exportBody.toByteArray(Charsets.UTF_8))
                        } ?: error("无法写入目标文件")
                    }
                }
                if (outcome.isSuccess) haptics.confirm()
                val msg = if (outcome.isSuccess) "已保存 $exportName" else "保存失败：${outcome.exceptionOrNull()?.message}"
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

    BackHandler(enabled = searchExpanded) {
        haptics.click()
        searchExpanded = false
        hub.setSearch("")
    }

    fun copyToClipboard(label: String, text: String, sensitive: Boolean = false) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = ClipData.newPlainText(label, text).apply {
            if (sensitive) {
                val extraKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ClipDescription.EXTRA_IS_SENSITIVE
                } else {
                    "android.content.extra.IS_SENSITIVE"
                }
                description.extras = PersistableBundle().apply { putBoolean(extraKey, true) }
            }
        }
        manager?.setPrimaryClip(clip)
        haptics.confirm()
        scope.launch { snackbarHostState.showSnackbar("已复制 $label") }
    }

    fun openConsole(url: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) && !trimmed.startsWith("http://", ignoreCase = true)) {
            scope.launch { snackbarHostState.showSnackbar("无效的链接协议") }
            return
        }
        val uri = Uri.parse(trimmed)
        val openedCustomTab = runCatching {
            CustomTabsIntent.Builder().build().launchUrl(context, uri)
        }.isSuccess
        if (!openedCustomTab) {
            runCatching {
                val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }.onFailure {
                scope.launch { snackbarHostState.showSnackbar("无法打开浏览器：$trimmed") }
            }
        }
    }

    AccountHubTheme(
        themePreference = state.theme,
        fontScale = state.fontScale,
    ) {
        val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        val usedPresetIds = remember(state.allAccounts) {
            state.allAccounts.map { it.presetId }.distinct()
        }
        LaunchedEffect(usedPresetIds, isDarkSurface) {
            if (usedPresetIds.isNotEmpty()) {
                com.accounthub.app.ui.components.prewarmBrandIcons(
                    context = context,
                    presetIds = usedPresetIds,
                    isDarkSurface = isDarkSurface,
                )
            }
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
                        label = "查看教程与错误提示",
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
                        id = "mail_import",
                        label = "批量导入邮箱",
                        icon = Icons.Rounded.Add,
                        dividerBefore = emailAccounts.isNotEmpty(),
                        onClick = { showMailboxImport = true },
                    ),
                )
                add(
                    com.accounthub.app.ui.components.TopMenuEntry(
                        id = "mail_add",
                        label = "手动添加邮箱",
                        icon = Icons.Rounded.Add,
                        onClick = {
                            editingAccount = null
                            showEditor = true
                        },
                    ),
                )
                if (activeInboxAccount != null) {
                    add(
                        com.accounthub.app.ui.components.TopMenuEntry(
                            id = "mail_edit",
                            label = "编辑当前邮箱授权",
                            icon = Icons.Rounded.MailOutline,
                            onClick = {
                                editingAccount = activeInboxAccount
                                showEditor = true
                            },
                        ),
                    )
                }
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
                        val targetPort = state.runningRelayPort ?: state.savedRelayPort
                        if (!running && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        hub.setRelay(!running, targetPort)
                    },
                ),
                com.accounthub.app.ui.components.TopMenuEntry(
                    id = "relay_copy_token",
                    label = "复制 POCKET_RELAY_TOKEN",
                    icon = androidx.compose.material.icons.Icons.Rounded.Key,
                    onClick = {
                        scope.launch {
                            com.accounthub.app.util.runSuspendCatching { hub.relayToken() }
                                .onSuccess { token -> copyToClipboard("POCKET_RELAY_TOKEN", token, sensitive = true) }
                                .onFailure { err ->
                                    snackbarHostState.showSnackbar("读取本地网关令牌失败：${err.message ?: "Keystore 异常"}")
                                }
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
                    label = "查看教程与错误提示",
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
                    isBusy = state.probingAccountIds.isNotEmpty(),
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
                    .padding(innerPadding)
                    .imePadding(),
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
                            onCopyEmail = { email -> copyToClipboard("邮箱地址", email, sensitive = false) },
                        )

                        HubDestination.INBOX -> InboxScreen(
                            accounts = state.allAccounts,
                            presetsById = presetsById,
                            mailboxStates = mailboxStates,
                            mailDetailState = mailDetailState,
                            onImportMailboxes = { showMailboxImport = true },
                            onRefreshMailbox = hub::refreshMailbox,
                            onFetchCapacity = hub::fetchMailCapacity,
                            onOpenMailDetail = hub::openMailDetail,
                            onCloseMailDetail = hub::closeMailDetail,
                            onToggleMailSeen = hub::toggleMailSeen,
                            onDeleteMail = hub::deleteMailAndUpdate,
                            onSendMail = hub::sendMail,
                            onStartOAuth = { accountId, config ->
                                scope.launch {
                                    runCatching {
                                        val intent = hub.authorizationIntent(accountId, config)
                                        pendingOAuthAccountId = accountId
                                        oauthLauncher.launch(intent)
                                    }.onFailure { err ->
                                        pendingOAuthAccountId = null
                                        snackbarHostState.showSnackbar(err.message ?: "请先在账号中配置 OAuth Client ID 并安装浏览器")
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
                                onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                onSaveConfigFile = { filename, text ->
                                    pendingExportName = filename
                                    pendingExportText = text
                                    runCatching { createDocumentLauncher.launch(filename) }.onFailure {
                                        pendingExportName = null
                                        pendingExportText = null
                                        scope.launch {
                                            snackbarHostState.showSnackbar("未找到系统文件选择器，请改用「复制内容」")
                                        }
                                    }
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
                                    (updateState as? com.accounthub.app.update.UpdateState.ReadyToInstall)?.let { ready ->
                                        hub.resetUpdateToAvailable(ready.release)
                                    }
                                    scope.launch { snackbarHostState.showSnackbar("安装包不存在，请重新下载") }
                                } else if (!com.accounthub.app.update.AppUpdater.canRequestPackageInstalls(context)) {
                                    val started = runCatching {
                                        context.startActivity(
                                            com.accounthub.app.update.AppUpdater.buildInstallPermissionIntent(context),
                                        )
                                    }
                                    scope.launch {
                                        if (started.isSuccess) {
                                            snackbarHostState.showSnackbar("请先开启「允许安装未知应用」，返回后再次点击立即安装")
                                        } else {
                                            snackbarHostState.showSnackbar(
                                                "无法打开系统安装权限设置：${started.exceptionOrNull()?.message ?: "请手动前往系统设置开启"}",
                                            )
                                        }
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
                            onOpenTutorial = { showAllGuidesDialog = true },
                        )
                    }
                }
            }
        }

        if (showMailboxImport) {
            MailboxImportSheet(
                onPreview = hub::previewMailboxImport,
                onImport = hub::importMailbox,
                onOpenInbox = { account ->
                    selectedInboxAccountId = account.id
                    showMailboxImport = false
                },
                onSetAuthorization = { account, needsClientId ->
                    selectedInboxAccountId = account.id
                    showMailboxImport = false
                    if (account.authType != com.accounthub.app.domain.model.AuthType.OAUTH2 || needsClientId) {
                        editingAccount = account
                        showEditor = true
                    }
                },
                onManualAdd = {
                    showMailboxImport = false
                    editingAccount = null
                    showEditor = true
                },
                onDismiss = { showMailboxImport = false },
            )
        }

        if (showEditor) {
            AccountEditorSheet(
                editingAccount = editingAccount,
                presets = hub.presets,
                onNewAccount = hub::newAccount,
                onSaveAndVerify = { account, credentials ->
                    hub.saveAndVerify(account, credentials).onSuccess {
                        if (destination == HubDestination.INBOX && credentials?.password != null &&
                            account.category == com.accounthub.app.domain.model.Category.EMAIL
                        ) {
                            hub.refreshMailbox(account.id, fullReload = true)
                        }
                    }
                },
                onAutoProbe = { id -> hub.probe(id, discoverModels = true) },
                onDiscoverApiModels = hub::discoverApiModels,
                onOpenUrl = ::openConsole,
                onOpenTutorial = { showAllGuidesDialog = true },
                onCopyText = { label, value -> copyToClipboard(label, value) },
                channelSignIn = state.channelSignIn,
                channelSignedInIds = state.credentialPresence.filterValues { it }.keys,
                channelRegions = state.channelRegions,
                modelResults = state.quotaResults,
                modelErrors = state.probeErrors,
                onChannelStart = hub::startChannelSignIn,
                onChannelVerify = hub::verifySavedChannel,
                onChannelCode = hub::submitChannelCode,
                onChannelToken = hub::submitChannelToken,
                onChannelRegion = hub::setChannelRegion,
                onLoadChannelRegion = hub::loadChannelRegion,
                onChannelCancel = hub::cancelChannelSignIn,
                onDiscardChannelDraft = hub::discardUnauthenticatedChannelDraft,
                onDismiss = {
                    showEditor = false
                    editingAccount = null
                },
            )
        }

        if (showAllGuidesDialog) {
            com.accounthub.app.ui.screens.AllImportGuidesDialog(
                onCopyText = { label, value -> copyToClipboard(label, value) },
                onOpenUrl = ::openConsole,
                onDismiss = { showAllGuidesDialog = false },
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
                onCopy = { code -> copyToClipboard("验证码", code, sensitive = true) },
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
