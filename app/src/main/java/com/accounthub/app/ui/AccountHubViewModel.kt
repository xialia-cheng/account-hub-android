package com.accounthub.app.ui

import android.content.Intent
import androidx.lifecycle.ViewModel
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
import com.accounthub.app.domain.adapter.QuotaProbeResult
import com.accounthub.app.domain.adapter.TotpGenerator
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.channel.ChannelSignIn
import com.accounthub.app.domain.channel.ChannelTokens
import com.accounthub.app.domain.channel.DeviceCodeChallenge
import com.accounthub.app.domain.estimator.ModelRate
import com.accounthub.app.domain.estimator.ResetDetector
import com.accounthub.app.domain.estimator.TokenRunwayEstimator
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.domain.model.GroupBy
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import com.accounthub.app.gateway.RelayForegroundService
import com.accounthub.app.util.awaitResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.TimeUnit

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

@androidx.compose.runtime.Immutable
data class MailDetailSheetState(
    val accountId: String,
    val header: com.accounthub.app.domain.adapter.MailHeader,
    val loading: Boolean = true,
    val detail: com.accounthub.app.domain.adapter.MailDetail? = null,
    val error: String? = null,
)

@androidx.compose.runtime.Immutable
data class AccountHubUiState(
    val accounts: List<Account> = emptyList(),
    val allAccounts: List<Account> = emptyList(),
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
    val relayForegroundWarning: String? = null,
    val hasGithubUpdateToken: Boolean = false,
    val clockNowMs: Long = System.currentTimeMillis(),
    /** 订阅通道登录进行态：账号 id -> 当前步骤。 */
    val channelSignIn: Map<String, ChannelSignIn> = emptyMap(),
    /** 通道区域选择，仅用于界面回显；真实值存在加密凭据里。 */
    val channelRegions: Map<String, String> = emptyMap(),
    val message: String? = null,
)

class AccountHubViewModel internal constructor(private val app: AccountHubApplication) : ViewModel() {
    private val selection = MutableStateFlow(AccountHubUiState())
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
    private var mailDetailJob: Job? = null
    private var updateJob: Job? = null
    private val loopbackHttp = app.httpClient.newBuilder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    val presets: List<ProviderPreset> = app.presets
    val logs: StateFlow<List<RelayLog>> = app.repository.logs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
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
            app.repository.credentialPresence,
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
                    listOf(it.title, names[it.presetId] ?: it.presetId, it.planTier, it.customNote, it.customGroup)
                        .any { value -> value.contains(query, ignoreCase = true) }
                }
                .toList()
            selected.copy(
                accounts = visible,
                allAccounts = projectedAll,
                credentialPresence = presence,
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

    private val updateGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun setGithubUpdateToken(raw: String) {
        operation("无法保存 GitHub Token") {
            app.preferences.setGithubUpdateToken(raw)
            checkForUpdates(silent = false)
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

    fun downloadUpdate(release: com.accounthub.app.update.UpdateReleaseInfo) {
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
            com.accounthub.app.util.runSuspendCatching {
                val token = app.preferences.githubUpdateToken()
                com.accounthub.app.update.AppUpdater.downloadApk(app, release, githubToken = token) { downloaded, total ->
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
        selection.update { it.copy(probeErrors = it.probeErrors - account.id) }
    }

    suspend fun saveAndVerify(account: Account, credentials: Credentials? = null): Result<Unit> =
        try {
            app.repository.save(account, credentials)
            selection.update { it.copy(probeErrors = it.probeErrors - account.id) }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }

    fun delete(id: String) = operation("无法删除账号") {
        probeJobs.remove(id)?.cancel()
        inboxJobs.remove(id)?.cancel()
        capacityJobs.remove(id)?.cancel()
        channelSignInJobs.remove(id)?.cancel()
        if (_mailDetailState.value?.accountId == id) {
            closeMailDetail()
        }
        _mailboxStates.update { it - id }
        synchronized(mailDetailCacheLock) {
            mailDetailCache.keys.removeAll { it.first == id }
        }
        app.relay.removeAccountState(id)
        app.auth.cancel(id)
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
                val result = app.quota.probe(id, discoverModels)
                if (app.repository.find(id) != null) {
                    app.relay.updateDiscoveredModels(id, result.modelIds)
                    selection.update { it.copy(quotaResults = it.quotaResults + (id to result)) }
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
                selection.update { it.copy(message = "OAuth 授权成功") }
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
                    inbox(accountId, cursorToFetch)
                }.onSuccess { page ->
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
                    _mailboxStates.update { map ->
                        val cur = map[accountId] ?: MailboxUiState()
                        val stillBusy = capacityJobs[accountId]?.isActive == true
                        map + (
                            accountId to cur.copy(
                                loading = stillBusy,
                                loadedOnce = true,
                                error = err.message ?: "拉取邮件失败，请检查授权码或 OAuth 令牌",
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
        return app.mail.inbox(connection.preset, connection.credentials, cursor, oauthAccessToken = connection.token)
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
    }

    private suspend fun mailConnection(id: String): MailConnection {
        val (account, credentials) = app.repository.findWithCredentials(id) ?: error("Account missing")
        val mailPreset = presets.firstOrNull { it.id == account.presetId }?.mail ?: error("Mail protocol unavailable")
        val token = if (account.authType == AuthType.OAUTH2) app.auth.accessToken(id) else null
        return MailConnection(mailPreset, credentials, token, account.title)
    }

    private class MailConnection(
        val preset: MailPreset,
        val credentials: Credentials,
        val token: String?,
        val accountTitle: String,
    )

    fun setRelay(active: Boolean, port: Int = 18765) = operation("无法切换本地网关，请检查端口是否冲突") {
        updateRelay(active, port)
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
        if (oldPort != null) {
            app.relay.stop()
            selection.update { it.copy(runningRelayPort = null, relayForegroundWarning = null) }
        }
        val token = app.preferences.relayToken()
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

    /**
     * 发起一次订阅通道登录。
     *
     * 三种流程的第一步不同，但都写进 [AccountHubUiState.channelSignIn]，界面按类型渲染。
     */
    fun startChannelSignIn(id: String) = operation("无法发起登录，请检查网络") {
        channelSignInJobs.remove(id)?.cancel()
        val account = app.repository.find(id) ?: return@operation
        val channel = Channel.of(account.presetId) ?: return@operation
        selection.update { it.copy(channelSignIn = it.channelSignIn - id) }
        val step = withContext(Dispatchers.IO) { app.channelSignIn.begin(channel) }
        selection.update { it.copy(channelSignIn = it.channelSignIn + (id to step)) }
        when (step) {
            is ChannelSignIn.AwaitingDevice -> pollChannelDevice(id, channel, step.challenge)
            is ChannelSignIn.AwaitingPoll -> pollChannelPkce(id, channel, step)
            else -> Unit
        }
    }

    /** 轮询式 PKCE（Qoder）：用户在网页授权，这边等 token 落地。 */
    private fun pollChannelPkce(id: String, channel: Channel, step: ChannelSignIn.AwaitingPoll) {
        channelSignInJobs.remove(id)?.cancel()
        val job = viewModelScope.launch {
            try {
                val tokens = withContext(Dispatchers.IO) {
                    app.channelAuth.pollPkceToken(channel, step.verifier, step.nonce)
                }
                persistChannelTokens(id, channel, tokens)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = error.message?.takeIf(String::isNotBlank) ?: "登录失败"
                selection.update { it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Failed(reason))) }
            } finally {
                val self = coroutineContext[kotlinx.coroutines.Job]
                if (channelSignInJobs[id] === self) {
                    channelSignInJobs.remove(id)
                }
            }
        }
        channelSignInJobs[id] = job
    }

    /** 设备码轮询在后台跑，成功即写库。 */
    private fun pollChannelDevice(id: String, channel: Channel, challenge: DeviceCodeChallenge) {
        channelSignInJobs.remove(id)?.cancel()
        val job = viewModelScope.launch {
            try {
                val tokens = withContext(Dispatchers.IO) {
                    app.channelAuth.pollDeviceToken(channel, challenge)
                }
                persistChannelTokens(id, channel, tokens)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = error.message?.takeIf(String::isNotBlank) ?: "登录失败"
                selection.update { it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Failed(reason))) }
            } finally {
                val self = coroutineContext[kotlinx.coroutines.Job]
                if (channelSignInJobs[id] === self) {
                    channelSignInJobs.remove(id)
                }
            }
        }
        channelSignInJobs[id] = job
    }

    /** PKCE：用户粘回回调地址或授权码。 */
    fun submitChannelCode(id: String, raw: String) = operation("授权码兑换失败，请重新发起登录") {
        val pending = selection.value.channelSignIn[id] as? ChannelSignIn.AwaitingCode ?: return@operation
        val account = app.repository.find(id) ?: return@operation
        val channel = Channel.of(account.presetId) ?: return@operation
        try {
            val tokens = withContext(Dispatchers.IO) {
                app.channelSignIn.finishPkce(channel, pending, raw)
            }
            persistChannelTokens(id, channel, tokens)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message?.takeIf(String::isNotBlank) ?: "授权码兑换失败，请重新发起登录"
            selection.update { it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Failed(reason))) }
        }
    }

    /** 手填 token 的通道。 */
    fun submitChannelToken(id: String, token: String, region: String?) = operation("Token 保存失败") {
        channelSignInJobs.remove(id)?.cancel()
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            selection.update { it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Failed("Token 不能为空"))) }
            return@operation
        }
        if (!com.accounthub.app.util.isValidHeaderSecret(cleaned)) {
            selection.update {
                it.copy(
                    channelSignIn = it.channelSignIn + (
                        id to ChannelSignIn.Failed("Token 包含非法字符或换行，请重新粘贴")
                        ),
                )
            }
            return@operation
        }
        val account = app.repository.find(id) ?: return@operation
        val channel = Channel.of(account.presetId) ?: return@operation
        val existing = runCatching { app.repository.credentials(id) }.getOrNull() ?: Credentials()
        val next = app.channelSignIn.manualCredentials(cleaned, region).let { manual ->
            existing.copy(
                channelAccessToken = manual.channelAccessToken ?: existing.channelAccessToken,
                channelRegion = region ?: existing.channelRegion,
            )
        }
        app.repository.save(account, next)
        selection.update {
            it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Done(null)))
        }
        // 填完立刻验一次，失败就把原因摊给用户，免得以为存上了。
        verifyChannel(id, channel)
    }

    /** 切换国内 / 国际区。 */
    fun setChannelRegion(id: String, region: String?) = operation("无法保存区域") {
        val account = app.repository.find(id) ?: return@operation
        val existing = runCatching { app.repository.credentials(id) }.getOrNull() ?: Credentials()
        app.repository.save(account, existing.copy(channelRegion = region))
        selection.update {
            it.copy(channelRegions = if (region == null) it.channelRegions - id else it.channelRegions + (id to region))
        }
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
        channelSignInJobs.remove(id)?.cancel()
        selection.update { it.copy(channelSignIn = it.channelSignIn - id) }
    }

    fun discardUnauthenticatedChannelDraft(id: String) {
        channelSignInJobs.remove(id)?.cancel()
        viewModelScope.launch {
            com.accounthub.app.util.runSuspendCatching {
                val creds = runCatching { app.repository.credentials(id) }.getOrNull()
                if (creds == null || (creds.channelAccessToken.isNullOrBlank() && creds.channelRefreshToken.isNullOrBlank())) {
                    app.relay.removeAccountState(id)
                    app.repository.delete(id)
                }
            }
            selection.update {
                it.copy(
                    channelSignIn = it.channelSignIn - id,
                    channelRegions = it.channelRegions - id,
                    probeErrors = it.probeErrors - id,
                )
            }
        }
    }

    /** 把换到的 token 写库，然后跑一次连通性检查。 */
    private suspend fun persistChannelTokens(id: String, channel: Channel, tokens: ChannelTokens) {
        val account = app.repository.find(id) ?: return
        val existing = runCatching { app.repository.credentials(id) }.getOrNull() ?: Credentials()
        val saved = withContext(Dispatchers.IO) { app.channelSignIn.normalize(channel, tokens) }
        val merged = existing.copy(
            channelAccessToken = saved.accessToken,
            channelRefreshToken = saved.refreshToken ?: existing.channelRefreshToken,
            channelExpiresAt = saved.expiresAtEpochMs,
        )
        app.repository.save(account, merged)
        selection.update {
            it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Done(saved.expiresAtEpochMs)))
        }
        verifyChannel(id, channel)
    }

    /** 用一次最小请求确认 token 真能用；错误写进 probeErrors。 */
    private fun verifyChannel(id: String, channel: Channel, model: String? = null) {
        viewModelScope.launch {
            try {
                val stored = app.repository.findWithCredentials(id)
                val credentials = stored?.second
                val target = model ?: stored?.first?.modelAliases?.values?.firstOrNull() ?: DEFAULT_PROBE_MODEL
                if (credentials == null || credentials.channelAccessToken.isNullOrBlank()) return@launch
                val reason = withContext(Dispatchers.IO) {
                    app.channelUpstream.probe(channel, id, credentials, target)
                }
                selection.update {
                    it.copy(
                        probeErrors = if (reason.isNullOrBlank()) {
                            it.probeErrors - id
                        } else {
                            it.probeErrors + (id to reason)
                        },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = error.message?.takeIf(String::isNotBlank) ?: "连通性检查失败"
                selection.update { it.copy(probeErrors = it.probeErrors + (id to reason)) }
            }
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
        private const val DEFAULT_PROBE_MODEL = "gpt-4o-mini"

        internal fun factory(app: AccountHubApplication) =
            viewModelFactory { initializer { AccountHubViewModel(app) } }
    }
}
