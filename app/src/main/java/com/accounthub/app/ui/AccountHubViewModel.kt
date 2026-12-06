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
import kotlinx.coroutines.CancellationException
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
import java.util.UUID

data class ProviderCount(val id: String, val name: String, val count: Int)

data class AccountHubUiState(
    val accounts: List<Account> = emptyList(),
    val categoryFilter: Category? = null,
    val providerFilter: String? = null,
    val availableProviders: List<ProviderCount> = emptyList(),
    val groupBy: GroupBy = GroupBy.NONE,
    val searchQuery: String = "",
    val fontScale: FontScale = FontScale.DEFAULT,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val probingAccountId: String? = null,
    val quotaResults: Map<String, QuotaProbeResult> = emptyMap(),
    val runningRelayPort: Int? = null,
    val message: String? = null,
)

class AccountHubViewModel internal constructor(private val app: AccountHubApplication) : ViewModel() {
    private val selection = MutableStateFlow(AccountHubUiState())
    private val relayLock = Mutex()
    private var probeJob: Job? = null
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
        combine(app.repository.accounts, app.preferences.values, selection, clock) { accounts, preferences, selected, now ->
            val frequent = accounts.groupingBy(Account::presetId).eachCount()
                .filterValues { it >= 2 }
                .map { (id, count) -> ProviderCount(id, names[id] ?: id, count) }
            val provider = selected.providerFilter?.takeIf { id -> frequent.any { it.id == id } }
            val query = selected.searchQuery.trim()
            val visible = accounts.asSequence()
                .filter { provider == null || it.presetId == provider }
                .filter { selected.categoryFilter == null || it.category == selected.categoryFilter }
                .filter {
                    listOf(it.title, names[it.presetId] ?: it.presetId, it.planTier, it.customNote, it.customGroup)
                        .any { value -> value.contains(query, ignoreCase = true) }
                }
                .map { it.copy(quotas = it.quotas.map { window -> ResetDetector.project(window, now) }) }
                .toList()
            selected.copy(
                accounts = visible,
                availableProviders = frequent,
                providerFilter = provider,
                fontScale = preferences.fontScale,
                theme = preferences.theme,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AccountHubUiState())

    init {
        operation("启动本地网关失败") {
            val preferences = app.preferences.values.first()
            if (preferences.relayEnabled) updateRelay(true, preferences.relayPort)
        }
    }

    fun newAccount(preset: ProviderPreset, title: String): Account = Account(
        id = UUID.randomUUID().toString(),
        presetId = preset.id,
        title = title,
        category = preset.category,
        authType = preset.authType,
        baseUrl = preset.baseUrl,
        popularityRank = preset.popularityRank,
        enabledRoutes = preset.routes,
        billingProbeType = preset.probe,
    )

    fun setCategory(category: Category?) = selection.update { it.copy(categoryFilter = category) }
    fun setProvider(id: String?) = selection.update { it.copy(providerFilter = id) }
    fun setSearch(query: String) = selection.update { it.copy(searchQuery = query) }
    fun setGrouping(group: GroupBy) = selection.update { it.copy(groupBy = group) }
    fun clearMessage() = selection.update { it.copy(message = null) }
    fun setFontScale(scale: FontScale) = operation("无法保存字号") { app.preferences.setFontScale(scale) }
    fun setTheme(theme: ThemePreference) = operation("无法保存主题") { app.preferences.setTheme(theme) }

    fun save(account: Account, credentials: Credentials? = null) = operation("无法保存账号，请检查必填项和 API 地址") {
        app.repository.save(account, credentials)
    }

    fun delete(id: String) = operation("无法删除账号") {
        app.repository.delete(id)
        selection.update { it.copy(quotaResults = it.quotaResults - id) }
    }

    fun probe(id: String, discoverModels: Boolean = false) {
        if (probeJob?.isActive == true) return
        probeJob = operation("查额失败，请检查账号设置") {
            selection.update { it.copy(probingAccountId = id) }
            try {
                val result = app.quota.probe(id, discoverModels)
                if (app.repository.find(id) != null) {
                    selection.update { it.copy(quotaResults = it.quotaResults + (id to result)) }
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

    fun setRelay(active: Boolean, port: Int = 18765) = operation("无法切换本地网关，请检查端口") {
        updateRelay(active, port)
    }

    suspend fun relayToken(): String = app.preferences.relayToken()

    private suspend fun updateRelay(active: Boolean, port: Int) = relayLock.withLock {
        require(port in 1024..65535)
        val oldPort = app.relay.runningPort
        if (oldPort == port && active) {
            selection.update { it.copy(runningRelayPort = oldPort) }
            return@withLock
        }
        if (oldPort != null) {
            app.relay.stop()
            selection.update { it.copy(runningRelayPort = null) }
        }
        app.preferences.setRelay(false, port)
        if (active) {
            val running = app.relay.start(port, app.preferences.relayToken())
            selection.update { it.copy(runningRelayPort = running) }
            app.preferences.setRelay(true, port)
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
            viewModelFactory { initializer { AccountHubViewModel(app) } }
    }
}
