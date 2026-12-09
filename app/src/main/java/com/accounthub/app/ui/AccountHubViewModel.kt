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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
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
    val quotaResults: Map<String, QuotaProbeResult> = emptyMap(),
    val probeErrors: Map<String, String> = emptyMap(),
    val runningRelayPort: Int? = null,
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
    private val relayLock = Mutex()
    private var probeJob: Job? = null
    private var updateJob: Job? = null
    private val loopbackHttp = OkHttpClient.Builder()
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
            clock,
        ) { accounts, presence, preferences, selected, now ->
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
            val runningPort = app.relay.runningPort
            selected.copy(
                accounts = visible,
                allAccounts = projectedAll,
                credentialPresence = presence,
                availableProviders = frequent,
                availableCustomGroups = customGroups,
                customGroupFilter = activeGroup,
                providerFilter = provider,
                fontScale = preferences.fontScale,
                theme = preferences.theme,
                runningRelayPort = runningPort,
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

    fun setGithubUpdateToken(raw: String) {
        operation("无法保存 GitHub Token") {
            app.preferences.setGithubUpdateToken(raw)
            checkForUpdates(silent = false)
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_updateState.value is com.accounthub.app.update.UpdateState.Downloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            if (!silent) {
                _updateState.value = com.accounthub.app.update.UpdateState.Checking
            }
            val token = app.preferences.githubUpdateToken()
            runCatching { com.accounthub.app.update.AppUpdater.fetchLatestRelease(githubToken = token) }
                .onSuccess { release ->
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
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    if (!silent) {
                        _updateState.value = com.accounthub.app.update.UpdateState.Error(
                            message = err.message ?: "无法连接 GitHub Releases，请检查网络",
                        )
                    }
                }
        }
    }

    fun downloadUpdate(release: com.accounthub.app.update.UpdateReleaseInfo) {
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = com.accounthub.app.update.UpdateState.Downloading(
                release = release,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
            )
            val token = app.preferences.githubUpdateToken()
            runCatching {
                com.accounthub.app.update.AppUpdater.downloadApk(app, release, githubToken = token) { downloaded, total ->
                    _updateState.value = com.accounthub.app.update.UpdateState.Downloading(
                        release = release,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                    )
                }
            }.onSuccess { apkFile ->
                _updateState.value = com.accounthub.app.update.UpdateState.ReadyToInstall(
                    release = release,
                    apkPath = apkFile.absolutePath,
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _updateState.value = com.accounthub.app.update.UpdateState.Error(
                    message = err.message ?: "安装包下载中断，请重试",
                    release = release,
                )
            }
        }
    }

    fun cancelUpdateDownload() {
        val current = _updateState.value
        updateJob?.cancel()
        updateJob = null
        if (current is com.accounthub.app.update.UpdateState.Downloading) {
            _updateState.value = com.accounthub.app.update.UpdateState.Available(current.release)
        }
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
        app.repository.delete(id)
        selection.update {
            it.copy(
                quotaResults = it.quotaResults - id,
                probeErrors = it.probeErrors - id,
            )
        }
    }

    fun probe(id: String, discoverModels: Boolean = false) {
        if (probeJob?.isActive == true) return
        probeJob = viewModelScope.launch {
            selection.update { it.copy(probingAccountId = id, probeErrors = it.probeErrors - id) }
            try {
                val result = app.quota.probe(id, discoverModels)
                if (app.repository.find(id) != null) {
                    app.relay.updateDiscoveredModels(id, result.modelIds)
                    selection.update { it.copy(quotaResults = it.quotaResults + (id to result)) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = error.message?.takeIf(String::isNotBlank) ?: "查额失败，请检查账号设置与网络"
                selection.update {
                    it.copy(
                        probeErrors = it.probeErrors + (id to reason),
                        message = reason,
                    )
                }
            } finally {
                selection.update { it.copy(probingAccountId = null) }
            }
        }
    }

    suspend fun authorizationIntent(id: String, configuration: OAuthConfiguration): Intent =
        app.auth.authorizationIntent(id, configuration)

    fun finishAuthorization(id: String, intent: Intent) = operation("授权未完成，请重试") {
        app.auth.finish(id, intent)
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

    suspend fun sendMail(id: String, recipients: List<String>, subject: String, body: String) {
        val connection = mailConnection(id)
        app.mail.send(connection.preset, connection.credentials, recipients, subject, body, connection.token)
    }

    private suspend fun mailConnection(id: String): MailConnection {
        val (account, credentials) = app.repository.findWithCredentials(id) ?: error("Account missing")
        val mailPreset = presets.firstOrNull { it.id == account.presetId }?.mail ?: error("Mail protocol unavailable")
        val token = if (account.authType == AuthType.OAUTH2) app.auth.accessToken(id) else null
        return MailConnection(mailPreset, credentials, token)
    }

    private class MailConnection(val preset: MailPreset, val credentials: Credentials, val token: String?)

    fun setRelay(active: Boolean, port: Int = 18765) = operation("无法切换本地网关，请检查端口是否冲突") {
        updateRelay(active, port)
    }

    suspend fun relayToken(): String = app.preferences.relayToken()

    suspend fun checkRelayHealth(port: Int): RelaySelfTestResult = withContext(Dispatchers.IO) {
        val token = app.preferences.relayToken()
        val origin = "http://127.0.0.1:$port"
        val healthCode = runCatching {
            loopbackHttp.newCall(Request.Builder().url("$origin/health").get().build()).execute().use { it.code }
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
        val modelsOutcome = runCatching {
            val req = Request.Builder()
                .url("$origin/v1/models")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            loopbackHttp.newCall(req).execute().use { resp ->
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
            selection.update { it.copy(runningRelayPort = oldPort) }
            RelayForegroundService.start(app, oldPort)
            return@withLock
        }
        if (oldPort != null) {
            app.relay.stop()
            RelayForegroundService.stop(app)
            selection.update { it.copy(runningRelayPort = null) }
        }
        app.preferences.setRelay(false, port)
        if (active) {
            val running = app.relay.start(port, app.preferences.relayToken())
            selection.update { it.copy(runningRelayPort = running) }
            app.preferences.setRelay(true, port)
            RelayForegroundService.start(app, running)
        }
    }

    // ---------------------------------------------------------- 订阅通道登录

    /**
     * 发起一次订阅通道登录。
     *
     * 三种流程的第一步不同，但都写进 [AccountHubUiState.channelSignIn]，界面按类型渲染。
     */
    fun startChannelSignIn(id: String) = operation("无法发起登录，请检查网络") {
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
        viewModelScope.launch {
            try {
                val tokens = app.channelAuth.pollPkceToken(channel, step.verifier, step.nonce)
                persistChannelTokens(id, channel, tokens)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = error.message?.takeIf(String::isNotBlank) ?: "登录失败"
                selection.update { it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Failed(reason))) }
            }
        }
    }

    /** 设备码轮询在后台跑，成功即写库。 */
    private fun pollChannelDevice(id: String, channel: Channel, challenge: DeviceCodeChallenge) {
        viewModelScope.launch {
            try {
                val tokens = app.channelAuth.pollDeviceToken(channel, challenge)
                persistChannelTokens(id, channel, tokens)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val reason = error.message?.takeIf(String::isNotBlank) ?: "登录失败"
                selection.update { it.copy(channelSignIn = it.channelSignIn + (id to ChannelSignIn.Failed(reason))) }
            }
        }
    }

    /** PKCE：用户粘回回调地址或授权码。 */
    fun submitChannelCode(id: String, raw: String) = operation("授权码兑换失败，请重新发起登录") {
        val pending = selection.value.channelSignIn[id] as? ChannelSignIn.AwaitingCode ?: return@operation
        val account = app.repository.find(id) ?: return@operation
        val channel = Channel.of(account.presetId) ?: return@operation
        val tokens = withContext(Dispatchers.IO) {
            app.channelSignIn.finishPkce(channel, pending, raw)
        }
        persistChannelTokens(id, channel, tokens)
    }

    /** 手填 token 的通道。 */
    fun submitChannelToken(id: String, token: String, region: String?) = operation("Token 保存失败") {
        val account = app.repository.find(id) ?: return@operation
        val channel = Channel.of(account.presetId) ?: return@operation
        val existing = app.repository.credentials(id) ?: Credentials()
        val next = app.channelSignIn.manualCredentials(token, region).let { manual ->
            existing.copy(
                channelAccessToken = manual.channelAccessToken ?: existing.channelAccessToken,
                channelRegion = region ?: existing.channelRegion,
            )
        }
        if (next.channelAccessToken.isNullOrBlank()) throw IllegalArgumentException("Token 不能为空")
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
        val existing = app.repository.credentials(id) ?: Credentials()
        app.repository.save(account, existing.copy(channelRegion = region))
        selection.update {
            it.copy(channelRegions = if (region == null) it.channelRegions - id else it.channelRegions + (id to region))
        }
    }

    fun cancelChannelSignIn(id: String) {
        selection.update { it.copy(channelSignIn = it.channelSignIn - id) }
    }

    /** 把换到的 token 写库，然后跑一次连通性检查。 */
    private suspend fun persistChannelTokens(id: String, channel: Channel, tokens: ChannelTokens) {
        val account = app.repository.find(id) ?: return
        val existing = app.repository.credentials(id) ?: Credentials()
        val saved = app.channelSignIn.normalize(channel, tokens)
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
