package com.accounthub.app.ui

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.accounthub.app.AccountHubApplication
import com.accounthub.app.data.preset.MailPreset
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.MailCapacity
import com.accounthub.app.domain.adapter.MailCursor
import com.accounthub.app.domain.adapter.MailPage
import com.accounthub.app.domain.adapter.OAuthConfiguration
import com.accounthub.app.domain.adapter.OutlookAuthorizationException
import com.accounthub.app.domain.adapter.QuotaProbeResult
import com.accounthub.app.domain.adapter.TotpGenerator
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.channel.ChannelSignIn
import com.accounthub.app.domain.estimator.ModelRate
import com.accounthub.app.domain.estimator.ResetDetector
import com.accounthub.app.domain.estimator.TokenRunwayEstimator
import com.accounthub.app.domain.mail.EffectiveMailConfig
import com.accounthub.app.domain.mail.ImportOptions
import com.accounthub.app.domain.mail.MailboxHealth
import com.accounthub.app.domain.mail.MailboxImportRow
import com.accounthub.app.domain.mail.mailboxAddressKey
import com.accounthub.app.domain.mail.previewImport
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.domain.model.GroupBy
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.gateway.RelayForegroundService
import com.accounthub.app.ui.components.HubDestination
import com.accounthub.app.util.awaitResponse
import com.accounthub.app.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

@androidx.compose.runtime.Immutable
data class ProviderCount(val id: String, val name: String, val count: Int)

@androidx.compose.runtime.Immutable
data class RelaySelfTestResult(
    val healthOk: Boolean,
    val healthCode: Int,
    val modelsOk: Boolean,
    val modelsCode: Int,
    val modelCount: Int,
    val detail: String,
)

@androidx.compose.runtime.Immutable
data class MailboxUiState(
    val items: List<com.accounthub.app.domain.adapter.MailHeader> = emptyList(),
    val cursor: com.accounthub.app.domain.adapter.MailCursor? = null,
    val capacities: List<com.accounthub.app.domain.adapter.MailCapacity> = emptyList(),
    val loading: Boolean = false,
    val loadedOnce: Boolean = false,
    val error: String? = null,
)

internal data class MailboxImportOutcome(
    val message: String,
    val account: Account? = null,
    val needsAuthorization: Boolean = false,
    val needsClientId: Boolean = false,
    val canRetry: Boolean = false,
    val skipped: Boolean = false,
    val syncFailed: Boolean = false,
)

@androidx.compose.runtime.Immutable
data class MailDetailSheetState(
    val accountId: String,
    val header: com.accounthub.app.domain.adapter.MailHeader,
    val loading: Boolean = true,
    val detail: com.accounthub.app.domain.adapter.MailDetail? = null,
    val error: String? = null,
)

enum class RelayProgress { STARTING, STOPPING }

internal data class HubNavigation(val destination: HubDestination, val mailboxId: String?)

@androidx.compose.runtime.Immutable
data class AccountHubUiState(
    val accounts: List<Account> = emptyList(),
    val allAccounts: List<Account> = emptyList(),
    val mailConfigs: Map<String, EffectiveMailConfig> = emptyMap(),
    val mailHealth: Map<String, MailboxHealth> = emptyMap(),
    val verifierIds: Set<String> = emptySet(),
    val credentialPresence: Map<String, Boolean> = emptyMap(),
    val categoryFilter: Category? = null,
    val providerFilter: String? = null,
    val relayOnlyFilter: Boolean = false,
    val customGroupFilter: String? = null,
    val availableCustomGroups: List<Pair<String, Int>> = emptyList(),
    val availableProviders: List<ProviderCount> = emptyList(),
    val groupBy: GroupBy = GroupBy.NONE,
    val searchQuery: String = "",
    val fontScale: FontScale = FontScale.DEFAULT,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val probingAccountId: String? = null,
    val probingAccountIds: Set<String> = emptySet(),
    val lastProbeDiscoverModels: Map<String, Boolean> = emptyMap(),
    val quotaResults: Map<String, QuotaProbeResult> = emptyMap(),
    val probeErrors: Map<String, String> = emptyMap(),
    val runningRelayPort: Int? = null,
    val savedRelayPort: Int = 18765,
    val relayProgress: RelayProgress? = null,
    val relayError: String? = null,
    val relayForegroundWarning: String? = null,
    val hasGithubUpdateToken: Boolean = false,
    val updateDownloadSource: com.accounthub.app.update.UpdateDownloadSource = com.accounthub.app.update.UpdateDownloadSource.DIRECT,
    val customUpdateMirror: String = "",
    val clockNowMs: Long = System.currentTimeMillis(),
    /** 订阅通道登录进行态：账号 id -> 当前步骤。 */
    val channelSignIn: Map<String, ChannelSignIn> = emptyMap(),
    /** 通道区域选择，仅用于界面回显；真实值存在加密凭据里。 */
    val channelRegions: Map<String, String> = emptyMap(),
    val message: String? = null,
)

class AccountHubViewModel internal constructor(
    private val app: AccountHubApplication,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    internal val importing = androidx.compose.runtime.mutableStateOf(false)
    internal var importSession: com.accounthub.app.ui.screens.ImportSession? = null
    internal fun closeImport() {
        importing.value = false
        importSession = null
    }
    internal fun session() = importSession ?: com.accounthub.app.ui.screens.ImportSession(
        viewModelScope, presets.filter { it.mail != null }.associate { it.id to it.name },
    ).also { importSession = it }

    private val selection = MutableStateFlow(AccountHubUiState())
    private val _navigation = MutableStateFlow(
        HubNavigation(
            HubDestination.entries.firstOrNull { it.name == savedState.get<String>("destination") } ?: HubDestination.ACCOUNTS,
            savedState.get<String>("mailbox"),
        ),
    )
    internal val navigation: StateFlow<HubNavigation> = _navigation

    internal fun navigate(destination: HubDestination, mailboxId: String? = _navigation.value.mailboxId) {
        if (destination != HubDestination.INBOX || mailboxId != _navigation.value.mailboxId) closeMailDetail()
        savedState["destination"] = destination.name
        savedState["mailbox"] = mailboxId
        _navigation.value = HubNavigation(destination, mailboxId)
    }

    internal fun restoreMailDetail(accountId: String, items: List<com.accounthub.app.domain.adapter.MailHeader>) {
        if (_mailDetailState.value != null) return
        val uid = savedState.get<Long>("mailUid") ?: return
        if (savedState.get<String>("mailAccount") == accountId) {
            items.firstOrNull { it.uid == uid }?.let { openMailDetail(accountId, it) } ?: closeMailDetail()
        } else {
            closeMailDetail()
        }
    }

    private val _updateState = MutableStateFlow<com.accounthub.app.update.UpdateState>(
        com.accounthub.app.update.UpdateState.Idle,
    )
    val updateState: StateFlow<com.accounthub.app.update.UpdateState> = _updateState
    private val _mailboxStates = MutableStateFlow<Map<String, MailboxUiState>>(emptyMap())
    val mailboxStates: StateFlow<Map<String, MailboxUiState>> = _mailboxStates
    private val _mailDetailState = MutableStateFlow<MailDetailSheetState?>(null)
    val mailDetailState: StateFlow<MailDetailSheetState?> = _mailDetailState
    private val mailDetailCache = object : LinkedHashMap<Pair<String, Long>, com.accounthub.app.domain.adapter.MailDetail>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<String, Long>, com.accounthub.app.domain.adapter.MailDetail>?,
        ): Boolean = size > 8
    }
    private val mailDetailCacheLock = Any()
    private val relayLock = app.relayLock
    private val probeJobs = mutableMapOf<String, Job>()
    private val inboxJobs = mutableMapOf<String, Job>()
    private val capacityJobs = mutableMapOf<String, Job>()
    private val channelSignInJobs = mutableMapOf<String, Job>()
    private val channelCallbacks = mutableMapOf<String, CompletableDeferred<String>>()
    private var mailDetailJob: Job? = null
    private var updateJob: Job? = null
    private val updateGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val loopbackHttp = app.httpClient.newBuilder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    val presets: List<ProviderPreset> = app.presets
    val logs: StateFlow<List<RelayLog>> = app.repository.logs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val mailPresets = presets.associate { it.id to it.mail }
    private val mailSlots = kotlinx.coroutines.sync.Semaphore(3)
    private val diagnostics = mutableMapOf<String, Job>()
    private val names = presets.associate { it.id to it.name }
    private val clock = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    val state: StateFlow<AccountHubUiState> =
        combine(
            app.repository.accounts,
            app.repository.access,
            app.preferences.values,
            selection,
            combine(app.relay.runningPortFlow, clock) { port, now -> port to now },
        ) { accounts, presence, preferences, selected, (runningPort, now) ->
            val projectedAll = accounts.map { acc ->
                acc.copy(quotas = acc.quotas.map { window -> ResetDetector.project(window, now) })
            }
            val frequent = projectedAll.groupingBy(Account::presetId).eachCount()
                .filterValues { it >= 2 }
                .map { (id, count) -> ProviderCount(id, names[id] ?: id, count) }
            val customGroups = projectedAll.asSequence()
                .map { it.customGroup.trim() }
                .filter(String::isNotEmpty)
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .map { it.key to it.value }
            val activeGroup = selected.customGroupFilter?.takeIf { g -> customGroups.any { it.first == g } }
            val provider = selected.providerFilter?.takeIf { id -> frequent.any { it.id == id } }
            val query = selected.searchQuery.trim()
            val visible = projectedAll.asSequence()
                .filter { !selected.relayOnlyFilter || it.relayEnabled }
                .filter { activeGroup == null || it.customGroup.trim() == activeGroup }
                .filter { provider == null || it.presetId == provider }
                .filter { selected.categoryFilter == null || it.category == selected.categoryFilter }
                .filter {
                    listOf(it.title, presence[it.id]?.mail?.username.orEmpty(), names[it.presetId] ?: it.presetId, it.planTier, it.customNote, it.customGroup)
                        .any { value -> value.contains(query, ignoreCase = true) }
                }
                .toList()
            selected.copy(
                accounts = visible,
                allAccounts = projectedAll,
                credentialPresence = presence.mapValues { (_, info) -> info.present && (info.expiry ?: Long.MAX_VALUE) > now },
                verifierIds = presence.filterValues { it.totp }.keys,
                mailConfigs = accounts.mapNotNull { acc ->
                    val mail = presence[acc.id]?.mail ?: return@mapNotNull null
                    acc.id to mail.copy(server = mail.server ?: mailPresets[acc.presetId])
                }.toMap(),
                availableProviders = frequent,
                availableCustomGroups = customGroups,
                customGroupFilter = activeGroup,
                providerFilter = provider,
                probingAccountId = selected.probingAccountIds.firstOrNull(),
                fontScale = preferences.fontScale,
                theme = preferences.theme,
                runningRelayPort = runningPort,
                savedRelayPort = preferences.relayPort,
                hasGithubUpdateToken = preferences.hasGithubUpdateToken,
                updateDownloadSource = preferences.updateDownloadSource,
                customUpdateMirror = preferences.customUpdateMirror,
                clockNowMs = now,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AccountHubUiState())

    init {
        operation("启动本地网关失败") {
            val preferences = app.preferences.values.first()
            if (preferences.relayEnabled) updateRelay(true, preferences.relayPort)
        }
        checkForUpdates(silent = true)
    }

    fun setGithubUpdateToken(raw: String) {
        operation("无法保存 GitHub Token") {
            app.preferences.setGithubUpdateToken(raw)
            checkForUpdates(silent = false)
        }
    }

    fun setUpdateDownloadSource(source: com.accounthub.app.update.UpdateDownloadSource) {
        operation("无法保存下载线路设置") {
            app.preferences.setUpdateDownloadSource(source)
        }
    }

    fun setCustomUpdateMirror(raw: String) {
        operation("无法保存自定义镜像地址") {
            val cleaned = raw.trim()
            if (cleaned.isNotEmpty()) {
                com.accounthub.app.update.AppUpdater.buildMirroredDownloadUrl("https://github.com/test", cleaned)
            }
            app.preferences.setCustomUpdateMirror(cleaned)
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_updateState.value is com.accounthub.app.update.UpdateState.Downloading) return
        val previous = updateJob
        val generation = updateGeneration.incrementAndGet()
        updateJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            if (updateGeneration.get() != generation) return@launch
            if (!silent) {
                _updateState.value = com.accounthub.app.update.UpdateState.Checking
            }
            com.accounthub.app.util.runSuspendCatching {
                val token = app.preferences.githubUpdateToken()
                com.accounthub.app.update.AppUpdater.fetchLatestRelease(githubToken = token)
            }.onSuccess { release ->
                if (updateGeneration.get() != generation) return@onSuccess
                val newer = com.accounthub.app.update.isNewerRelease(
                    remoteTag = release.tagName,
                    currentVersionCode = com.accounthub.app.BuildConfig.VERSION_CODE,
                    currentVersionName = com.accounthub.app.BuildConfig.VERSION_NAME,
                )
                _updateState.value = if (newer) {
                    com.accounthub.app.update.UpdateState.Available(release)
                } else {
                    com.accounthub.app.update.UpdateState.UpToDate(System.currentTimeMillis())
                }
            }.onFailure { err ->
                if (updateGeneration.get() != generation) return@onFailure
                if (!silent) {
                    _updateState.value = com.accounthub.app.update.UpdateState.Error(
                        message = err.message ?: "无法连接 GitHub Releases，请检查网络",
                    )
                }
            }
        }
    }

    fun downloadUpdate(
        release: com.accounthub.app.update.UpdateReleaseInfo,
        sourceOverride: com.accounthub.app.update.UpdateDownloadSource? = null,
    ) {
        val previous = updateJob
        val generation = updateGeneration.incrementAndGet()
        updateJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            if (updateGeneration.get() != generation) return@launch
            _updateState.value = com.accounthub.app.update.UpdateState.Downloading(
                release = release,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
            )
            val prefs = app.preferences.values.first()
            val source = sourceOverride ?: prefs.updateDownloadSource
            val token = app.preferences.githubUpdateToken()
            com.accounthub.app.util.runSuspendCatching {
                com.accounthub.app.update.AppUpdater.downloadApk(
                    context = app,
                    release = release,
                    githubToken = token,
                    downloadSource = source,
                    customMirror = prefs.customUpdateMirror,
                ) { downloaded, total ->
                    if (updateGeneration.get() == generation) {
                        _updateState.value = com.accounthub.app.update.UpdateState.Downloading(
                            release = release,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        )
                    }
                }
            }.onSuccess { apkFile ->
                if (updateGeneration.get() == generation) {
                    _updateState.value = com.accounthub.app.update.UpdateState.ReadyToInstall(
                        release = release,
                        apkPath = apkFile.absolutePath,
                    )
                }
            }.onFailure { err ->
                if (updateGeneration.get() == generation) {
                    _updateState.value = com.accounthub.app.update.UpdateState.Error(
                        message = err.message ?: "安装包下载中断，请重试",
                        release = release,
                    )
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        val current = _updateState.value
        updateGeneration.incrementAndGet()
        updateJob?.cancel()
        updateJob = null
        if (current is com.accounthub.app.update.UpdateState.Downloading) {
            _updateState.value = com.accounthub.app.update.UpdateState.Available(current.release)
        }
    }

    fun resetUpdateToAvailable(release: com.accounthub.app.update.UpdateReleaseInfo) {
        updateGeneration.incrementAndGet()
        updateJob?.cancel()
        updateJob = null
        _updateState.value = com.accounthub.app.update.UpdateState.Available(release)
    }

    fun newAccount(preset: ProviderPreset, title: String): Account {
        // 订阅通道的协议与端点由 Channel 常量决定，预设里不写 baseUrl/routes。
        val channel = Channel.of(preset.id)
        val routes = channel?.nativeRoutes ?: preset.routes
        return Account(
            id = UUID.randomUUID().toString(),
            presetId = preset.id,
            title = title,
            category = preset.category,
            authType = preset.authType,
            baseUrl = preset.baseUrl,
            popularityRank = preset.popularityRank,
            enabledRoutes = routes,
            upstreamRoutes = if (channel != null) routes else emptySet(),
            billingProbeType = preset.probe,
        )
    }

    fun setCategory(category: Category?) = selection.update { it.copy(categoryFilter = category) }
    fun setProvider(id: String?) = selection.update { it.copy(providerFilter = id) }
    fun setRelayOnlyFilter(enabled: Boolean) = selection.update {
        it.copy(relayOnlyFilter = enabled, customGroupFilter = if (enabled) null else it.customGroupFilter)
    }
    fun setCustomGroupFilter(group: String?) = selection.update {
        it.copy(customGroupFilter = group, relayOnlyFilter = if (group != null) false else it.relayOnlyFilter)
    }
    fun setSearch(query: String) = selection.update { it.copy(searchQuery = query) }
    fun setGrouping(group: GroupBy) = selection.update { it.copy(groupBy = group) }
    fun clearMessage() = selection.update { it.copy(message = null) }
    fun setFontScale(scale: FontScale) = operation("无法保存字号") { app.preferences.setFontScale(scale) }
    fun setTheme(theme: ThemePreference) = operation("无法保存主题") { app.preferences.setTheme(theme) }

    fun save(account: Account, credentials: Credentials? = null) = operation("无法保存账号，请检查必填项和 API 地址") {
        app.repository.save(account, credentials)
        if (account.category == Category.EMAIL && credentials != null) invalidateMailbox(account.id)
        selection.update { it.copy(probeErrors = it.probeErrors - account.id) }
    }

    suspend fun saveAndVerify(account: Account, credentials: Credentials? = null): Result<Unit> =
        try {
            val previous = app.repository.find(account.id)
            app.repository.save(account, credentials)
            if (account.category == Category.EMAIL &&
                (credentials != null || previous?.authType != account.authType || previous.presetId != account.presetId)
            ) {
                invalidateMailbox(account.id)
            }
            if (previous != null && (
                    previous.baseUrl != account.baseUrl || previous.presetId != account.presetId || credentials?.apiKey != null
                    )
            ) {
                probeJobs.remove(account.id)?.cancel()
                clearDiscoveredModels(account.id)
            }
            selection.update { it.copy(probeErrors = it.probeErrors - account.id) }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }

    suspend fun detectEmailDomainMx(
        domains: List<String>,
    ): Map<String, com.accounthub.app.domain.adapter.MxDetectionResult> =
        domains.distinct().associateWith { domain ->
            com.accounthub.app.domain.adapter.BulkEmailImporter.lookupMxPreset(app.httpClient, domain)
        }

    fun delete(id: String) = operation("无法删除账号") {
        probeJobs.remove(id)?.cancel()
        inboxJobs.remove(id)?.cancel()
        capacityJobs.remove(id)?.cancel()
        cancelChannelJob(id)
        if (_mailDetailState.value?.accountId == id) {
            closeMailDetail()
        }
        _mailboxStates.update { it - id }
        synchronized(mailDetailCacheLock) {
            mailDetailCache.keys.removeAll { it.first == id }
        }
        app.relay.removeAccountState(id)
        withContext(Dispatchers.IO) { app.channelUpstream.forgetQoderSession(id) }
        app.auth.cancel(id)
        invalidateMailbox(id)
        app.repository.delete(id)
        selection.update {
            it.copy(
                probingAccountIds = it.probingAccountIds - id,
                lastProbeDiscoverModels = it.lastProbeDiscoverModels - id,
                quotaResults = it.quotaResults - id,
                probeErrors = it.probeErrors - id,
                channelSignIn = it.channelSignIn - id,
                channelRegions = it.channelRegions - id,
            )
        }
    }

    suspend fun discoverApiModels(account: Account, enteredKey: String?): QuotaProbeResult =
        app.quota.discoverModels(account, enteredKey)

    fun probe(id: String, discoverModels: Boolean = false) {
        if (probeJobs[id]?.isActive == true) return
        val job = viewModelScope.launch {
            selection.update {
                it.copy(
                    probingAccountIds = it.probingAccountIds + id,
                    lastProbeDiscoverModels = it.lastProbeDiscoverModels + (id to discoverModels),
                    probeErrors = it.probeErrors - id,
                )
            }
            try {
                val account = app.repository.find(id) ?: return@launch
                val channel = Channel.of(account.presetId)
                if (discoverModels && channel != null) {
                    val credentials = app.repository.credentials(id) ?: return@launch
                    refreshChannelModels(account, channel, credentials)
                } else {
                    val result = app.quota.probe(id, discoverModels)
                    if (app.repository.find(id) != null) {
                        app.relay.updateDiscoveredModels(id, result.modelIds)
                        selection.update { it.copy(quotaResults = it.quotaResults + (id to result)) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val rawMsg = error.message.orEmpty()
                val reason = when {
                    error is IllegalArgumentException && (
                        rawMsg.contains("Unexpected char", ignoreCase = true) ||
                            rawMsg.contains("header", ignoreCase = true) ||
                            rawMsg.contains("非法字符")
                        ) -> "API Key 包含非法字符或换行，请在编辑账号中重新粘贴"
                    rawMsg.isNotBlank() -> rawMsg
                    else -> "查额失败，请检查账号设置与网络"
                }
                selection.update {
                    it.copy(
                        probeErrors = it.probeErrors + (id to reason),
                        message = reason,
                    )
                }
            } finally {
                val self = coroutineContext[kotlinx.coroutines.Job]
                if (probeJobs[id] === self) {
                    probeJobs.remove(id)
                }
                selection.update { it.copy(probingAccountIds = it.probingAccountIds - id) }
            }
        }
        probeJobs[id] = job
    }

    suspend fun authorizationIntent(id: String, configuration: OAuthConfiguration): Intent =
        app.auth.authorizationIntent(id, configuration)

    fun finishAuthorization(id: String, intent: Intent) {
        viewModelScope.launch {
            com.accounthub.app.util.runSuspendCatching {
                app.auth.finish(id, intent)
            }.onSuccess {
                invalidateMailbox(id)
                selection.update { it.copy(message = "OAuth 授权成功，正在检查收件") }
                refreshMailbox(id, fullReload = true)
            }.onFailure { err ->
                selection.update { it.copy(message = err.message ?: "授权未完成，请重试") }
            }
        }
    }

    fun cancelAuthorization(id: String) = app.auth.cancel(id)

    fun recordQuota(id: String, observation: QuotaWindow) = operation("无法保存手动额度") {
        app.quota.recordManual(id, observation)
    }

    fun estimateBalanceTokens(
        id: String,
        catalog: String,
        provider: String,
        model: String,
        outputShare: Double,
    ): Map<String, Long> {
        val rate = TokenRunwayEstimator.parseModelsDevRate(catalog, provider, model) ?: return emptyMap()
        return estimateBalances(id, rate, outputShare)
    }

    suspend fun estimateBalanceTokens(id: String, provider: String, model: String, outputShare: Double): Map<String, Long> {
        val account = app.repository.find(id) ?: return emptyMap()
        if (selection.value.quotaResults[id]?.balances.isNullOrEmpty()) return emptyMap()
        val modelId = account.modelAliases[model] ?: model
        val rate = app.modelCatalog.rate(provider, modelId) ?: return emptyMap()
        return estimateBalances(id, rate, outputShare)
    }

    private fun estimateBalances(id: String, rate: ModelRate, outputShare: Double): Map<String, Long> =
        selection.value.quotaResults[id]?.balances.orEmpty().mapNotNull { balance ->
            TokenRunwayEstimator.fromBalance(balance.amount, balance.currency, rate, outputShare)
                ?.let { balance.currency to it }
        }.toMap()

    suspend fun generateTotp(id: String, nowSeconds: Long = System.currentTimeMillis() / 1000): String {
        val secret = app.repository.credentials(id)?.totpSecret ?: error("TOTP secret missing")
        return TotpGenerator.generate(secret, nowSeconds)
    }

    internal suspend fun previewMailboxImport(input: String, options: ImportOptions): List<MailboxImportRow> =
        withContext(Dispatchers.Default) {
            previewImport(input, app.repository.mailboxAddresses(), options)
        }

    internal suspend fun updateMailboxDetails(row: MailboxImportRow) = app.repository.updateMailboxDetails(row)

    internal suspend fun addAddresses(rows: List<MailboxImportRow>): List<MailboxImportOutcome> {
        val entries = rows.map { row ->
            require(row.issue == null && row.refreshToken == null)
            val address = requireNotNull(row.address)
            val preset = presets.single { it.id == row.presetId && it.category == Category.EMAIL && (it.mail != null || (it.id == "custom-mail" && row.server != null)) }
            val account = newAccount(preset, row.displayName.ifBlank { address }).copy(
                customGroup = row.group,
                customNote = row.note,
            )
            account to Credentials(username = address, oauthClientId = row.clientId, customMail = row.server)
        }
        val added = app.repository.addMailboxBatch(entries)
        return entries.map { (account, creds) ->
            if (account.id !in added) {
                MailboxImportOutcome("已存在，跳过", skipped = true)
            } else {
                MailboxImportOutcome(
                    if (account.presetId == "outlook") "待 Microsoft 授权" else "待配置应用专用密码或授权码",
                    account,
                    needsAuthorization = true,
                    needsClientId = account.presetId == "outlook" && creds.oauthClientId == null,
                )
            }
        }
    }

    internal suspend fun importMailbox(row: MailboxImportRow): MailboxImportOutcome {
        require(row.issue == null)
        val address = requireNotNull(row.address)
        val preset = presets.firstOrNull { it.id == row.presetId && it.category == Category.EMAIL }
        val mail = preset?.mail
        if (preset == null || mail == null) return MailboxImportOutcome("此版本没有该邮箱的收件配置")
        if (mailboxAddressKey(address) in app.repository.mailboxAddresses()) {
            return MailboxImportOutcome("已存在，跳过", skipped = true)
        }

        val clientId = row.clientId
        val refreshToken = row.refreshToken
        val imported = if (preset.id == "outlook" && clientId != null && refreshToken != null) {
            runSuspendCatching { app.auth.exchangeImportedOutlookToken(clientId, refreshToken) }.getOrElse {
                return MailboxImportOutcome(
                    message = (it as? OutlookAuthorizationException)?.message ?: "Microsoft 授权验证失败",
                    canRetry = true,
                )
            }
        } else {
            null
        }
        val account = newAccount(preset, address)
        val credentials = Credentials(username = address, oauthClientId = clientId, importedOutlookSession = imported)
        if (!app.repository.insertImportedMailbox(account, credentials)) {
            return MailboxImportOutcome("已存在，跳过", skipped = true)
        }
        if (imported == null) {
            val message = if (preset.id == "outlook") {
                "已添加，请完成 Microsoft OAuth 授权"
            } else {
                "已添加，请填写应用专用密码或授权码"
            }
            return MailboxImportOutcome(
                message,
                account,
                needsAuthorization = true,
                needsClientId = preset.id == "outlook" && clientId == null,
            )
        }

        return runSuspendCatching {
            app.mail.inbox(mail, credentials, oauthAccessToken = imported.accessToken)
        }.fold(
            onSuccess = { page ->
                _mailboxStates.update { states ->
                    states + (account.id to MailboxUiState(items = page.items, cursor = page.cursor, loadedOnce = true))
                }
                mailResult(account.id, true)
                MailboxImportOutcome("已导入，收件验证通过", account)
            },
            onFailure = {
                mailResult(account.id, true, it)
                MailboxImportOutcome("已保存授权，收件验证失败，可打开收件箱重试", account, syncFailed = true)
            },
        )
    }

    private fun mailResult(id: String, incoming: Boolean, error: Throwable? = null) {
        val rejected = error is javax.mail.AuthenticationFailedException ||
            error?.message?.contains("invalid_grant", ignoreCase = true) == true
        val hint = when {
            error == null -> null
            rejected -> "授权被拒绝，请核对应用专用密码或重新授权"
            error is java.net.UnknownHostException -> "无法解析主机，请核对服务器地址"
            error is java.net.SocketTimeoutException -> "连接超时，请检查网络和端口"
            error is javax.net.ssl.SSLException -> "安全连接失败，请核对证书和加密方式"
            else -> "连接失败，请核对网络、服务器与授权"
        }
        selection.update { state ->
            val old = state.mailHealth[id] ?: MailboxHealth()
            val next = old.copy(
                received = if (incoming) error == null else old.received,
                sent = if (!incoming) error == null else old.sent,
                rejected = rejected,
                inboxError = if (incoming) hint else old.inboxError,
                smtpError = if (incoming) old.smtpError else hint,
                lastCheck = System.currentTimeMillis(),
            )
            state.copy(mailHealth = state.mailHealth + (id to next))
        }
    }

    private fun invalidateMailbox(id: String) {
        inboxJobs.remove(id)?.cancel()
        diagnostics.remove(id)?.cancel()
        capacityJobs.remove(id)?.cancel()
        if (_mailDetailState.value?.accountId == id) closeMailDetail()
        synchronized(mailDetailCacheLock) { mailDetailCache.keys.removeAll { it.first == id } }
        _mailboxStates.update { it - id }
        selection.update { it.copy(mailHealth = it.mailHealth - id) }
        app.auth.cancel(id)
    }

    fun diagnoseMailbox(id: String) {
        if (diagnostics[id]?.isActive == true) return
        refreshMailbox(id)
        diagnostics[id] = viewModelScope.launch {
            selection.update {
                it.copy(mailHealth = it.mailHealth + (id to (it.mailHealth[id] ?: MailboxHealth()).copy(checking = true)))
            }
            try {
                inboxJobs[id]?.join()
                if (selection.value.mailHealth[id]?.rejected != true) {
                    com.accounthub.app.util.runSuspendCatching {
                        mailSlots.withPermit {
                            val c = mailConnection(id)
                            app.mail.checkSmtp(c.preset, c.credentials, c.token)
                        }
                    }.onSuccess { mailResult(id, false) }.onFailure { mailResult(id, false, it) }
                }
            } finally {
                if (diagnostics[id] === coroutineContext[Job]) {
                    diagnostics.remove(id)
                    selection.update {
                        val result = it.mailHealth[id] ?: return@update it
                        it.copy(mailHealth = it.mailHealth + (id to result.copy(checking = false)))
                    }
                }
            }
        }
    }

    fun moveAccounts(ids: Set<String>, group: String) = operation("移动分组失败") {
        app.repository.move(ids.toList(), group)
    }

    fun refreshMailbox(accountId: String, fullReload: Boolean = false) {
        inboxJobs.remove(accountId)?.cancel()
        val job = viewModelScope.launch {
            val cursorToFetch = if (fullReload) null else _mailboxStates.value[accountId]?.cursor
            _mailboxStates.update { map ->
                val cur = map[accountId] ?: MailboxUiState()
                map + (accountId to cur.copy(loading = true, error = null))
            }
            try {
                com.accounthub.app.util.runSuspendCatching {
                    mailSlots.withPermit { inbox(accountId, cursorToFetch) }
                }.onSuccess { page ->
                    mailResult(accountId, true)
                    _mailboxStates.update { map ->
                        val cur = map[accountId] ?: MailboxUiState()
                        val merged = if (fullReload || cur.cursor?.uidValidity != page.cursor.uidValidity) {
                            page.items
                        } else {
                            (cur.items + page.items).associateBy { it.uid }.values.toList()
                        }.sortedByDescending { it.uid }
                        val stillBusy = capacityJobs[accountId]?.isActive == true
                        map + (
                            accountId to cur.copy(
                                items = merged,
                                cursor = page.cursor,
                                loading = stillBusy,
                                loadedOnce = true,
                                error = null,
                            )
                            )
                    }
                }.onFailure { err ->
                    mailResult(accountId, true, err)
                    _mailboxStates.update { map ->
                        val cur = map[accountId] ?: MailboxUiState()
                        val stillBusy = capacityJobs[accountId]?.isActive == true
                        map + (
                            accountId to cur.copy(
                                loading = stillBusy,
                                loadedOnce = true,
                                error = if (selection.value.mailHealth[accountId]?.rejected == true) "授权被拒绝，请重新授权" else "收件失败，请检查网络、服务器和授权配置",
                            )
                            )
                    }
                }
            } finally {
                val self = coroutineContext[kotlinx.coroutines.Job]
                if (inboxJobs[accountId] === self) {
                    inboxJobs.remove(accountId)
                    if (capacityJobs[accountId]?.isActive != true) {
                        _mailboxStates.update { map ->
                            val cur = map[accountId]
                            if (cur != null && cur.loading) map + (accountId to cur.copy(loading = false)) else map
                        }
                    }
                }
            }
        }
        inboxJobs[accountId] = job
    }

    fun fetchMailCapacity(accountId: String) {
        capacityJobs.remove(accountId)?.cancel()
        val job = viewModelScope.launch {
            _mailboxStates.update { map ->
                val cur = map[accountId] ?: MailboxUiState()
                map + (accountId to cur.copy(loading = true))
            }
            try {
                com.accounthub.app.util.runSuspendCatching {
                    mailCapacity(accountId)
                }.onSuccess { caps ->
                    val stillBusy = inboxJobs[accountId]?.isActive == true
                    _mailboxStates.update { map ->
                        val cur = map[accountId] ?: MailboxUiState()
                        map + (accountId to cur.copy(capacities = caps, loading = stillBusy, error = null))
                    }
                    if (caps.isEmpty()) {
                        selection.update { it.copy(message = "该邮箱服务器未返回 IMAP QUOTA 容量信息") }
                    }
                }.onFailure { err ->
                    val stillBusy = inboxJobs[accountId]?.isActive == true
                    _mailboxStates.update { map ->
                        val cur = map[accountId] ?: MailboxUiState()
                        map + (accountId to cur.copy(loading = stillBusy))
                    }
                    selection.update { it.copy(message = err.message ?: "查询邮箱容量失败") }
                }
            } finally {
                val self = coroutineContext[kotlinx.coroutines.Job]
                if (capacityJobs[accountId] === self) {
                    capacityJobs.remove(accountId)
                    if (inboxJobs[accountId]?.isActive != true) {
                        _mailboxStates.update { map ->
                            val cur = map[accountId]
                            if (cur != null && cur.loading) map + (accountId to cur.copy(loading = false)) else map
                        }
                    }
                }
            }
        }
        capacityJobs[accountId] = job
    }

    fun openMailDetail(
        accountId: String,
        header: com.accounthub.app.domain.adapter.MailHeader,
        forceReload: Boolean = false,
    ) {
        savedState["mailAccount"] = accountId
        savedState["mailUid"] = header.uid
        mailDetailJob?.cancel()
        mailDetailJob = null
        val cached = if (forceReload) null else synchronized(mailDetailCacheLock) { mailDetailCache[accountId to header.uid] }
        if (cached != null) {
            _mailDetailState.value = MailDetailSheetState(
                accountId = accountId,
                header = header,
                loading = false,
                detail = cached,
                error = null,
            )
            return
        }
        _mailDetailState.value = MailDetailSheetState(
            accountId = accountId,
            header = header,
            loading = true,
            detail = null,
            error = null,
        )
        mailDetailJob = viewModelScope.launch {
            com.accounthub.app.util.runSuspendCatching {
                mailDetail(accountId, header.uid)
            }.onSuccess { loaded ->
                synchronized(mailDetailCacheLock) {
                    mailDetailCache[accountId to header.uid] = loaded
                }
                val current = _mailDetailState.value
                if (current != null && current.accountId == accountId && current.header.uid == header.uid) {
                    _mailDetailState.value = MailDetailSheetState(
                        accountId = accountId,
                        header = header,
                        loading = false,
                        detail = loaded,
                        error = null,
                    )
                }
                if (loaded.isUnread) {
                    viewModelScope.launch {
                        toggleMailSeen(accountId, header.uid, targetSeen = true)
                    }
                }
            }.onFailure { err ->
                val current = _mailDetailState.value
                if (current != null && current.accountId == accountId && current.header.uid == header.uid) {
                    _mailDetailState.value = MailDetailSheetState(
                        accountId = accountId,
                        header = header,
                        loading = false,
                        detail = null,
                        error = err.message ?: "读取邮件正文失败，请重试",
                    )
                }
            }
        }
    }

    fun closeMailDetail() {
        savedState.remove<String>("mailAccount")
        savedState.remove<Long>("mailUid")
        mailDetailJob?.cancel()
        mailDetailJob = null
        _mailDetailState.value = null
    }

    suspend fun toggleMailSeen(accountId: String, uid: Long, targetSeen: Boolean): Result<Unit> {
        fun applyLocalSeen(seen: Boolean) {
            _mailboxStates.update { map ->
                val cur = map[accountId] ?: return@update map
                map + (
                    accountId to cur.copy(
                        items = cur.items.map { item ->
                            if (item.uid == uid) item.copy(isUnread = !seen) else item
                        },
                    )
                    )
            }
            synchronized(mailDetailCacheLock) {
                mailDetailCache[accountId to uid]?.let { cached ->
                    mailDetailCache[accountId to uid] = cached.copy(isUnread = !seen)
                }
            }
            _mailDetailState.update { cur ->
                if (cur != null && cur.accountId == accountId && cur.header.uid == uid) {
                    cur.copy(
                        header = cur.header.copy(isUnread = !seen),
                        detail = cur.detail?.copy(isUnread = !seen),
                    )
                } else {
                    cur
                }
            }
        }

        applyLocalSeen(targetSeen)
        return com.accounthub.app.util.runSuspendCatching {
            setMailSeen(accountId, uid, targetSeen)
        }.onFailure {
            applyLocalSeen(!targetSeen)
        }
    }

    suspend fun deleteMailAndUpdate(accountId: String, uid: Long): Result<Unit> =
        com.accounthub.app.util.runSuspendCatching {
            deleteMail(accountId, uid)
        }.onSuccess {
            _mailboxStates.update { map ->
                val cur = map[accountId] ?: return@update map
                map + (accountId to cur.copy(items = cur.items.filterNot { it.uid == uid }))
            }
            synchronized(mailDetailCacheLock) {
                mailDetailCache.remove(accountId to uid)
            }
            val current = _mailDetailState.value
            if (current != null && current.accountId == accountId && current.header.uid == uid) {
                closeMailDetail()
            }
        }

    suspend fun inbox(id: String, cursor: MailCursor? = null): MailPage {
        val connection = mailConnection(id)
        return app.mail.inbox(connection.preset, connection.credentials, cursor, oauthAccessToken = connection.token).also {
            app.repository.touch(id)
        }
    }

    suspend fun mailDetail(id: String, uid: Long): com.accounthub.app.domain.adapter.MailDetail {
        val connection = mailConnection(id)
        return app.mail.readMessage(connection.preset, connection.credentials, uid, connection.token)
    }

    suspend fun setMailSeen(id: String, uid: Long, seen: Boolean) {
        val connection = mailConnection(id)
        app.mail.setSeen(connection.preset, connection.credentials, uid, seen, connection.token)
    }

    suspend fun deleteMail(id: String, uid: Long) {
        val connection = mailConnection(id)
        app.mail.deleteMessage(connection.preset, connection.credentials, uid, connection.token)
    }

    suspend fun mailCapacity(id: String): List<MailCapacity> {
        val connection = mailConnection(id)
        return app.mail.capacity(connection.preset, connection.credentials, connection.token)
    }

    suspend fun sendMail(
        id: String,
        recipients: List<String>,
        subject: String,
        body: String,
        fromAddress: String? = null,
        inReplyTo: String? = null,
    ) {
        try {
            val connection = mailConnection(id)
            val resolvedFrom = fromAddress ?: connection.accountTitle.takeIf { '@' in it }
            app.mail.send(
                preset = connection.preset,
                credentials = connection.credentials,
                recipients = recipients,
                subject = subject,
                body = body,
                oauthAccessToken = connection.token,
                fromAddress = resolvedFrom,
                inReplyTo = inReplyTo,
            )
            mailResult(id, false)
            viewModelScope.launch { app.repository.touch(id) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mailResult(id, false, failure)
            throw IllegalStateException("发件失败，请检查 SMTP 服务器、授权和收件人地址")
        }
    }

    private suspend fun mailConnection(id: String): MailConnection {
        val (account, credentials) = app.repository.findWithCredentials(id) ?: error("账号不存在")
        val config = com.accounthub.app.domain.mail.resolveMail(account.authType, credentials, mailPresets[account.presetId])
        val mailPreset = config.server ?: error("请配置邮件服务器")
        check(config.authorized) { "请先完成邮箱授权" }
        val token = if (account.authType == AuthType.OAUTH2) app.auth.accessToken(id) else null
        return MailConnection(mailPreset, credentials, token, account.title)
    }

    private class MailConnection(
        val preset: MailPreset,
        val credentials: Credentials,
        val token: String?,
        val accountTitle: String,
    )

    fun setRelay(active: Boolean, port: Int = 18765) {
        val progress = if (active) RelayProgress.STARTING else RelayProgress.STOPPING
        val previous = selection.getAndUpdate { current ->
            if (current.relayProgress == null) current.copy(relayProgress = progress, relayError = null) else current
        }
        if (previous.relayProgress != null) return
        viewModelScope.launch {
            try {
                updateRelay(active, port)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val running = app.relay.runningPort
                val result = if (running == null) "网关已停止" else "网关仍在端口 $running 运行"
                selection.update { it.copy(relayError = "无法切换本地网关，请检查端口设置。$result。") }
            } finally {
                selection.update { it.copy(relayProgress = null) }
            }
        }
    }

    suspend fun relayToken(): String = app.preferences.relayToken()

    suspend fun checkRelayHealth(port: Int): RelaySelfTestResult = withContext(Dispatchers.IO) {
        val token = com.accounthub.app.util.runSuspendCatching { app.preferences.relayToken() }
            .getOrElse { err ->
                return@withContext RelaySelfTestResult(
                    healthOk = false,
                    healthCode = -1,
                    modelsOk = false,
                    modelsCode = -1,
                    modelCount = 0,
                    detail = "读取本地网关令牌失败：${err.message ?: "Keystore 异常"}",
                )
            }
        val origin = "http://127.0.0.1:$port"
        val healthCode = com.accounthub.app.util.runSuspendCatching {
            loopbackHttp.newCall(Request.Builder().url("$origin/health").get().build()).awaitResponse().use { it.code }
        }.getOrDefault(-1)
        val healthOk = healthCode in 200..299
        if (!healthOk) {
            return@withContext RelaySelfTestResult(
                healthOk = false,
                healthCode = healthCode,
                modelsOk = false,
                modelsCode = -1,
                modelCount = 0,
                detail = "无法访问 $origin/health，请确认本地网关已启动且端口未被占用。",
            )
        }
        val modelsOutcome = com.accounthub.app.util.runSuspendCatching {
            val req = Request.Builder()
                .url("$origin/v1/models")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            loopbackHttp.newCall(req).awaitResponse().use { resp ->
                val bodyText = resp.body?.string().orEmpty()
                val count = runCatching {
                    val root = Json.parseToJsonElement(bodyText) as? JsonObject
                    (root?.get("data") as? JsonArray)?.size ?: 0
                }.getOrDefault(0)
                Triple(resp.isSuccessful, resp.code, count)
            }
        }.getOrDefault(Triple(false, -1, 0))
        val (modelsOk, modelsCode, modelCount) = modelsOutcome
        RelaySelfTestResult(
            healthOk = true,
            healthCode = healthCode,
            modelsOk = modelsOk,
            modelsCode = modelsCode,
            modelCount = modelCount,
            detail = if (modelsOk) {
                "本地回环可达，令牌鉴权通过，当前可调度模型数：$modelCount"
            } else {
                "健康检查通过，但 /v1/models 返回 HTTP $modelsCode"
            },
        )
    }

    fun relaySchedulerSnapshot(): Map<String, com.accounthub.app.gateway.AccountScheduler.AccountRuntimeStatus> =
        app.relay.schedulerSnapshot()

    fun clearRelayCooldown(accountId: String? = null) {
        app.relay.clearCooldown(accountId)
    }

    private suspend fun updateRelay(active: Boolean, port: Int) = relayLock.withLock {
        require(port in 1024..65535)
        val oldPort = app.relay.runningPort
        if (oldPort == port && active) {
            val fgsWarning = if (RelayForegroundService.start(app, oldPort).isFailure) {
                "后台保活通知启动受限，请允许通知权限以防后台冻结"
            } else {
                null
            }
            selection.update { it.copy(runningRelayPort = oldPort, relayForegroundWarning = fgsWarning) }
            return@withLock
        }
        if (!active) {
            if (oldPort != null) {
                app.relay.stop()
                RelayForegroundService.stop(app)
            }
            app.preferences.setRelay(false, port)
            selection.update { it.copy(runningRelayPort = null, relayForegroundWarning = null) }
            return@withLock
        }
        val token = app.preferences.relayToken()
        if (oldPort != null) {
            withContext(Dispatchers.IO) {
                java.net.ServerSocket().use { socket ->
                    socket.bind(java.net.InetSocketAddress("127.0.0.1", port))
                }
            }
            app.relay.stop()
            selection.update { it.copy(runningRelayPort = null, relayForegroundWarning = null) }
        }
        try {
            val running = app.relay.start(port, token)
            app.preferences.setRelay(true, running)
            val fgsWarning = if (RelayForegroundService.start(app, running).isFailure) {
                "后台保活通知启动受限，请允许通知权限以防后台冻结"
            } else {
                null
            }
            selection.update { it.copy(runningRelayPort = running, relayForegroundWarning = fgsWarning) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            var restoredPort: Int? = null
            var restoredWarning: String? = null
            if (oldPort != null) {
                restoredPort = com.accounthub.app.util.runSuspendCatching {
                    app.relay.start(oldPort, token)
                }.getOrNull()
                if (restoredPort != null) {
                    restoredWarning = if (RelayForegroundService.start(app, restoredPort).isFailure) {
                        "后台保活通知启动受限，请允许通知权限以防后台冻结"
                    } else {
                        null
                    }
                }
            }
            if (restoredPort != null) {
                app.preferences.setRelay(true, restoredPort)
                selection.update { it.copy(runningRelayPort = restoredPort, relayForegroundWarning = restoredWarning) }
            } else {
                if (oldPort != null) RelayForegroundService.stop(app)
                app.preferences.setRelay(false, oldPort ?: port)
                selection.update { it.copy(runningRelayPort = null, relayForegroundWarning = null) }
            }
            throw err
        }
    }

    // ---------------------------------------------------------- 订阅通道登录

    fun startChannelSignIn(id: String) = runChannelJob(id) {
        val (account, credentials) = app.repository.findWithCredentials(id) ?: return@runChannelJob
        val channel = Channel.of(account.presetId) ?: return@runChannelJob
        val step = withContext(Dispatchers.IO) { app.channelSignIn.begin(channel, credentials.channelRegion) }
        setChannelStep(id, step)
        val tokens = when (step) {
            is ChannelSignIn.AwaitingCode -> {
                val callback = CompletableDeferred<String>()
                channelCallbacks[id] = callback
                val raw = callback.await()
                setChannelStep(id, ChannelSignIn.Starting)
                withContext(Dispatchers.IO) { app.channelSignIn.finishPkce(channel, step, raw) }
            }

            is ChannelSignIn.AwaitingDevice -> app.channelAuth.pollDeviceToken(channel, step.challenge)
            is ChannelSignIn.AwaitingPoll -> app.channelAuth.pollPkceToken(channel, step.verifier, step.nonce, region = credentials.channelRegion)
            else -> return@runChannelJob
        }
        val saved = withContext(Dispatchers.IO) { app.channelSignIn.normalize(channel, tokens) }
        saveAndVerifyChannel(
            account,
            channel,
            credentials,
            credentials.copy(
                channelAccessToken = saved.accessToken,
                channelRefreshToken = saved.refreshToken,
                channelExpiresAt = saved.expiresAtEpochMs,
            ),
        )
    }

    fun submitChannelCode(id: String, raw: String) {
        channelCallbacks[id]?.complete(raw)
    }

    fun submitChannelToken(id: String, token: String) = runChannelJob(id) {
        val cleaned = token.trim().let { raw ->
            when {
                raw.startsWith("Bearer ", ignoreCase = true) -> raw.substring(7).trim()
                raw.startsWith("Cloud-IDE-JWT ", ignoreCase = true) -> raw.substring(14).trim()
                else -> raw
            }
        }
        require(com.accounthub.app.util.isValidHeaderSecret(cleaned)) {
            "Token 不能为空，也不能包含非法字符或换行"
        }
        val (account, credentials) = app.repository.findWithCredentials(id) ?: return@runChannelJob
        val channel = Channel.of(account.presetId) ?: return@runChannelJob
        saveAndVerifyChannel(
            account,
            channel,
            credentials,
            credentials.copy(
                channelAccessToken = cleaned,
                channelRefreshToken = null,
                channelExpiresAt = null,
            ),
        )
    }

    fun setChannelRegion(id: String, region: String?) = runChannelJob(id) {
        val (account, credentials) = app.repository.findWithCredentials(id) ?: return@runChannelJob
        if (credentials.channelRegion != region) {
            check(app.repository.replaceChannelCredentials(id, account.presetId, credentials, credentials.copy(channelRegion = region, channelAccessToken = null, channelRefreshToken = null, channelExpiresAt = null))) {
                "账号凭证已更改，请重新选择区域"
            }
            probeJobs.remove(id)?.cancel()
            clearDiscoveredModels(id)
            app.relay.removeAccountState(id)
            withContext(Dispatchers.IO) { app.channelUpstream.forgetQoderSession(id) }
        }
        selection.update {
            it.copy(
                probeErrors = it.probeErrors - id,
                channelSignIn = it.channelSignIn - id,
                channelRegions = if (region == null) it.channelRegions - id else it.channelRegions + (id to region),
            )
        }
    }

    fun verifySavedChannel(id: String) = runChannelJob(id) {
        val (account, credentials) = app.repository.findWithCredentials(id) ?: return@runChannelJob
        val channel = Channel.of(account.presetId) ?: return@runChannelJob
        check(!credentials.channelAccessToken.isNullOrBlank()) { "请先登录此通道" }
        verifyChannel(account, channel, credentials)
    }

    fun loadChannelRegion(id: String) {
        viewModelScope.launch {
            val region = com.accounthub.app.util.runSuspendCatching {
                app.repository.credentials(id)?.channelRegion
            }.getOrNull()
            selection.update {
                it.copy(channelRegions = if (region == null) it.channelRegions - id else it.channelRegions + (id to region))
            }
        }
    }

    fun cancelChannelSignIn(id: String) {
        cancelChannelJob(id)
        selection.update { it.copy(channelSignIn = it.channelSignIn - id) }
    }

    fun discardUnauthenticatedChannelDraft(id: String) {
        cancelChannelSignIn(id)
        viewModelScope.launch {
            com.accounthub.app.util.runSuspendCatching {
                val creds = app.repository.credentials(id)
                if (creds == null || (creds.channelAccessToken.isNullOrBlank() && creds.channelRefreshToken.isNullOrBlank())) {
                    app.relay.removeAccountState(id)
                    invalidateMailbox(id)
                    app.repository.delete(id)
                }
            }
            selection.update {
                it.copy(channelRegions = it.channelRegions - id, probeErrors = it.probeErrors - id)
            }
        }
    }

    private fun runChannelJob(id: String, block: suspend () -> Unit): Job {
        cancelChannelJob(id)
        setChannelStep(id, ChannelSignIn.Starting)
        selection.update { it.copy(probeErrors = it.probeErrors - id) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                coroutineContext.ensureActive()
                setChannelStep(id, ChannelSignIn.Failed(error.message ?: "登录失败"))
            } finally {
                if (channelSignInJobs[id] === coroutineContext[Job]) {
                    channelSignInJobs.remove(id)
                    channelCallbacks.remove(id)
                }
            }
        }
        channelSignInJobs[id] = job
        job.start()
        return job
    }

    private fun cancelChannelJob(id: String) {
        channelSignInJobs.remove(id)?.cancel()
        channelCallbacks.remove(id)?.cancel()
    }

    private fun setChannelStep(id: String, step: ChannelSignIn) = selection.update {
        it.copy(channelSignIn = it.channelSignIn + (id to step))
    }

    private suspend fun saveAndVerifyChannel(
        account: Account,
        channel: Channel,
        expected: Credentials,
        replacement: Credentials,
    ) {
        val id = account.id
        if (channel == Channel.QODER) {
            setChannelStep(id, ChannelSignIn.Starting)
            withContext(Dispatchers.IO) {
                app.channelUpstream.forgetQoderSession(id)
                app.channelUpstream.validateQoderCredential(id, replacement)
            }
        }
        val current = app.repository.find(id)
        coroutineContext.ensureActive()
        check(
            current != null && current.presetId == account.presetId &&
                app.repository.replaceChannelCredentials(id, account.presetId, expected, replacement),
        ) {
            "账号或凭证已更改，请重新发起登录"
        }
        clearDiscoveredModels(id)
        if (channel.upstream.modelsPath != null) {
            setChannelStep(id, ChannelSignIn.Done(replacement.channelExpiresAt, ChannelSignIn.Verification.NeedsModel))
            val discovery = com.accounthub.app.util.runSuspendCatching { refreshChannelModels(current, channel, replacement) }
            val failure = discovery.exceptionOrNull()
            if (failure != null) {
                val reason = failure.message ?: "模型列表获取失败"
                selection.update { it.copy(probeErrors = it.probeErrors + (id to reason)) }
            }
            if (!matchesChannelCredentials(current, replacement) || (current.modelAliases.isEmpty() && selection.value.quotaResults[id]?.modelIds.isNullOrEmpty())) return
        }
        setChannelStep(id, ChannelSignIn.Done(replacement.channelExpiresAt, ChannelSignIn.Verification.Pending))
    }

    private suspend fun refreshChannelModels(account: Account, channel: Channel, credentials: Credentials) {
        val models = try {
            app.channelUpstream.discoverModels(channel, account.id, credentials)
        } catch (error: Exception) {
            if (error.message == com.accounthub.app.domain.channel.QODER_LOGIN_EXPIRED) expireQoder(account, credentials)
            throw error
        }
        if (!matchesChannelCredentials(account, credentials)) return
        val result = QuotaProbeResult(BillingProbe.LOCAL, modelIds = models, isModelListAvailable = true)
        app.relay.updateDiscoveredModels(account.id, models)
        selection.update { it.copy(quotaResults = it.quotaResults + (account.id to result)) }
    }

    private suspend fun expireQoder(account: Account, expected: Credentials) {
        if (Channel.of(account.presetId) != Channel.QODER) return
        val expired = expected.copy(channelExpiresAt = 0L, channelAccessToken = null, channelRefreshToken = null)
        if (app.repository.replaceChannelCredentials(account.id, account.presetId, expected, expired)) {
            app.channelUpstream.forgetQoderSession(account.id)
            clearDiscoveredModels(account.id)
            app.relay.removeAccountState(account.id)
            setChannelStep(account.id, ChannelSignIn.Failed(com.accounthub.app.domain.channel.QODER_LOGIN_EXPIRED))
        }
    }

    private suspend fun matchesChannelCredentials(account: Account, credentials: Credentials): Boolean {
        val current = app.repository.findWithCredentials(account.id) ?: return false
        return current.first.presetId == account.presetId && current.second == credentials
    }

    private fun clearDiscoveredModels(id: String) {
        app.relay.updateDiscoveredModels(id, emptyList())
        selection.update { it.copy(quotaResults = it.quotaResults - id) }
    }

    private suspend fun verifyChannel(account: Account, channel: Channel, credentials: Credentials) {
        val id = account.id
        if (credentials.channelExpiresAt?.let { it <= System.currentTimeMillis() } == true) {
            setChannelStep(id, ChannelSignIn.Done(credentials.channelExpiresAt, ChannelSignIn.Verification.Failed("授权已过期，请重新登录")))
            return
        }
        val model = account.modelAliases.values.firstOrNull(String::isNotBlank)
            ?: selection.value.quotaResults[id]?.modelIds?.firstOrNull(String::isNotBlank)
        val endsAt = credentials.channelExpiresAt
        if (model == null) {
            setChannelStep(id, ChannelSignIn.Done(endsAt, ChannelSignIn.Verification.NeedsModel))
            return
        }
        setChannelStep(id, ChannelSignIn.Done(endsAt, ChannelSignIn.Verification.Checking))
        val reason = com.accounthub.app.util.runSuspendCatching {
            (
                kotlinx.coroutines.withTimeoutOrNull(45000) {
                    withContext(Dispatchers.IO) { app.channelUpstream.probe(channel, id, credentials, model) }.orEmpty()
                } ?: "验证超时"
                ).ifBlank { null }
        }.getOrElse { it.message ?: "连通性检查失败" }
        if (app.repository.credentials(id) != credentials) {
            selection.update { it.copy(channelSignIn = it.channelSignIn - id) }
            return
        }
        if (reason == com.accounthub.app.domain.channel.QODER_LOGIN_EXPIRED) {
            expireQoder(account, credentials)
            return
        }
        if (reason == null) app.repository.touch(id)
        val verification = if (reason == null) {
            ChannelSignIn.Verification.Passed
        } else {
            ChannelSignIn.Verification.Failed(reason)
        }
        setChannelStep(id, ChannelSignIn.Done(endsAt, verification))
        selection.update { current ->
            val errors = if (reason == null) current.probeErrors - id else current.probeErrors + (id to reason)
            current.copy(probeErrors = errors)
        }
    }

    private fun operation(message: String, block: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            selection.update { it.copy(message = message) }
        }
    }

    companion object {
        internal fun factory(app: AccountHubApplication) =
            viewModelFactory { initializer { AccountHubViewModel(app, createSavedStateHandle()) } }
    }
}
