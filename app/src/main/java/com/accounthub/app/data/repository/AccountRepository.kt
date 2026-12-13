package com.accounthub.app.data.repository

import androidx.room.withTransaction
import com.accounthub.app.data.local.AccountEntity
import com.accounthub.app.data.local.AppDatabase
import com.accounthub.app.data.local.CredentialCipher
import com.accounthub.app.data.local.NoOpCredentialCipher
import com.accounthub.app.data.local.RequestLogEntity
import com.accounthub.app.data.local.hasAnySecret
import com.accounthub.app.data.local.mergeCredentials
import com.accounthub.app.data.preset.appJson
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.mail.mailboxAddressKey
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.CustomBillingProbe
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrl

class CredentialDecryptionException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

interface AccountRepository {
    val accounts: Flow<List<Account>>
    val credentialPresence: Flow<Map<String, Boolean>>
        get() = emptyFlow()
    fun logs(limit: Int = 100): Flow<List<RelayLog>>
    suspend fun find(id: String): Account?
    suspend fun credentials(id: String): Credentials?
    suspend fun findWithCredentials(id: String): Pair<Account, Credentials>?
    suspend fun save(account: Account, credentials: Credentials? = null)
    suspend fun saveAll(items: List<Pair<Account, Credentials?>>) {
        for ((account, credentials) in items) {
            save(account, credentials)
        }
    }
    suspend fun replaceCredentials(id: String, expected: Credentials, replacement: Credentials): Boolean
    suspend fun replaceChannelCredentials(id: String, presetId: String, expected: Credentials, replacement: Credentials): Boolean =
        find(id)?.presetId == presetId && replaceCredentials(id, expected, replacement)
    suspend fun updateQuotas(
        id: String,
        checkedAt: Long,
        transform: suspend (Account) -> List<QuotaWindow>?,
    )
    suspend fun updateRelayWindows(id: String, windows: List<QuotaWindow>)
    suspend fun delete(id: String)
    suspend fun relayAccounts(): List<Account>
    suspend fun log(log: RelayLog)
    suspend fun tokensUsed(id: String, after: Long, until: Long, modelId: String?): Long
}

internal class RoomAccountRepository(
    private val database: AppDatabase,
    private val cipher: CredentialCipher = NoOpCredentialCipher,
) : AccountRepository {
    private val accountsDao = database.accounts()
    private val logsDao = database.logs()
    private val observedRows = accountsDao.observe()

    override val accounts: Flow<List<Account>> = observedRows
        .map { rows -> rows.map { it.toDomain() } }
        .flowOn(Dispatchers.IO)

    suspend fun touch(id: String) = accountsDao.touch(id, System.currentTimeMillis())

    suspend fun move(ids: List<String>, group: String) = database.withTransaction {
        ids.chunked(500).forEach { accountsDao.move(it, group.trim()) }
    }

    internal class Access(
        val present: Boolean,
        val expiry: Long?,
        val mail: com.accounthub.app.domain.mail.EffectiveMailConfig?,
        val totp: Boolean,
    )

    private val summaries = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Access>>()

    val access = observedRows
        .map { rows ->
            summaries.keys.retainAll(rows.mapTo(hashSetOf()) { it.id })
            rows.associate { row ->
                val key = row.authType + ":" + row.presetId + ":" + row.credentialsJson
                val cached = summaries[row.id]?.takeIf { it.first == key }?.second
                val access = cached ?: run {
                    val creds = runCatching { decodeCredentials(row.credentialsJson) }.getOrNull()
                    val channel = Channel.of(row.presetId) != null
                    val mail = if (row.category == Category.EMAIL.name) {
                        com.accounthub.app.domain.mail.resolveMail(row.toDomain().authType, creds, null)
                    } else {
                        null
                    }
                    Access(
                        when {
                            channel -> !creds?.channelAccessToken.isNullOrBlank()
                            mail != null -> mail.authorized
                            else -> creds?.hasAnySecret() == true
                        },
                        if (channel) creds?.channelExpiresAt else null,
                        mail,
                        !creds?.totpSecret.isNullOrBlank(),
                    ).also { summaries[row.id] = key to it }
                }
                row.id to access
            }
        }
        .flowOn(Dispatchers.IO)

    override val credentialPresence = access.map { map ->
        map.mapValues { (_, access) -> access.present && access.expiry?.let { it > System.currentTimeMillis() } != false }
    }

    override fun logs(limit: Int) = logsDao.observe(limit.coerceIn(1, 1000)).map { rows ->
        rows.map { row ->
            RelayLog(
                row.traceId, row.timestamp, row.route, row.requestedAlias, row.resolvedModel,
                row.accountId, row.latencyMs, row.promptTokens, row.completionTokens, row.statusCode,
            )
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun find(id: String) = accountsDao.find(id)?.toDomain()

    override suspend fun credentials(id: String): Credentials? =
        accountsDao.find(id)?.let { decodeCredentials(it.credentialsJson) }

    override suspend fun findWithCredentials(id: String): Pair<Account, Credentials>? =
        accountsDao.find(id)?.let { row ->
            row.toDomain() to decodeCredentials(row.credentialsJson)
        }

    suspend fun mailboxAddresses(): Set<String> = buildSet {
        accountsDao.mailboxAccounts().forEach { row ->
            mailboxAddressKey(row.title)?.let(::add)
            val username = runCatching { decodeCredentials(row.credentialsJson).username }.getOrNull()
            mailboxAddressKey(username)?.let(::add)
        }
    }

    internal suspend fun updateMailboxDetails(row: com.accounthub.app.domain.mail.MailboxImportRow): Boolean = database.withTransaction {
        val key = requireNotNull(mailboxAddressKey(row.address))
        val existing = accountsDao.mailboxAccounts().singleOrNull {
            runCatching { mailboxAddressKey(decodeCredentials(it.credentialsJson).username) }.getOrNull() == key
        } ?: return@withTransaction false
        accountsDao.upsert(
            existing.copy(
                title = row.displayName.ifBlank { existing.title },
                customGroup = row.group.ifBlank { existing.customGroup },
                customNote = row.note.ifBlank { existing.customNote },
            ),
        )
        true
    }

    suspend fun addMailboxBatch(entries: List<Pair<Account, Credentials>>): Set<String> = database.withTransaction {
        val known = mailboxAddresses().toMutableSet()
        buildSet {
            for ((account, credentials) in entries) {
                require(account.category == Category.EMAIL)
                if (known.add(requireNotNull(mailboxAddressKey(credentials.username)))) {
                    save(account, credentials)
                    add(account.id)
                }
            }
        }
    }

    suspend fun insertImportedMailbox(account: Account, credentials: Credentials): Boolean {
        require(account.category == Category.EMAIL)
        val address = requireNotNull(mailboxAddressKey(credentials.username))
        return database.withTransaction {
            if (address in mailboxAddresses()) return@withTransaction false
            save(account, credentials)
            true
        }
    }

    override suspend fun save(account: Account, credentials: Credentials?) {
        validateForSave(account)
        database.withTransaction {
            saveUnlocked(account, credentials)
        }
    }

    override suspend fun saveAll(items: List<Pair<Account, Credentials?>>) {
        if (items.isEmpty()) return
        items.forEach { (account, _) -> validateForSave(account) }
        database.withTransaction {
            items.forEach { (account, credentials) ->
                saveUnlocked(account, credentials)
            }
        }
    }

    private fun validateForSave(account: Account) {
        require(account.id.isNotBlank() && account.presetId.isNotBlank() && account.title.isNotBlank())
        require(account.concurrencyLimit > 0)
        require(account.billingProbeType != BillingProbe.CUSTOM || account.customBillingProbe != null)
        account.customBillingProbe?.validate()
        require(account.requestType in setOf("standard", "agent"))
        require(account.poolIds.all(String::isNotBlank) && (!account.relayEnabled || account.poolIds.isNotEmpty()))
    }

    private suspend fun saveUnlocked(account: Account, credentials: Credentials?) {
        val current = accountsDao.find(account.id)
        val stored = if (current != null && current.lastCheckedAt >= account.lastCheckedAt) {
            account.copy(lastCheckedAt = current.lastCheckedAt, quotas = current.toDomain().quotas)
        } else {
            account
        }
        val existingCreds = current?.let { row ->
            if (row.credentialsJson.isBlank()) {
                Credentials()
            } else {
                try {
                    decodeCredentials(row.credentialsJson)
                } catch (err: Exception) {
                    if (credentials != null) {
                        throw CredentialDecryptionException("无法读取已有加密凭证，已中止覆盖保存", err)
                    }
                    null
                }
            }
        }
        val changedMailbox = current != null && account.category == Category.EMAIL &&
            (current.authType != account.authType.name || current.presetId != account.presetId)
        if (changedMailbox && existingCreds == null) error("凭证读取失败，已取消修改")
        val previous = if (changedMailbox) {
            Credentials(username = existingCreds?.username, customMail = existingCreds?.customMail?.takeIf { current?.presetId == account.presetId })
        } else {
            existingCreds
        }
        val nextCredentialsJson = when {
            credentials != null -> encodeCredentials(mergeCredentials(previous, credentials))
            changedMailbox -> encodeCredentials(requireNotNull(previous))
            current != null -> current.credentialsJson
            else -> encodeCredentials(Credentials())
        }
        accountsDao.upsert(
            stored.toEntity(nextCredentialsJson).copy(
                createdAt = current?.createdAt ?: System.currentTimeMillis(),
                lastUsedAt = current?.lastUsedAt ?: 0,
            ),
        )
    }

    override suspend fun replaceCredentials(id: String, expected: Credentials, replacement: Credentials): Boolean =
        replaceCredentials(id, expected, replacement, presetId = null)

    override suspend fun replaceChannelCredentials(id: String, presetId: String, expected: Credentials, replacement: Credentials): Boolean =
        replaceCredentials(id, expected, replacement, presetId)

    private suspend fun replaceCredentials(id: String, expected: Credentials, replacement: Credentials, presetId: String?): Boolean =
        database.withTransaction {
            val row = accountsDao.find(id) ?: return@withTransaction false
            if (presetId != null && row.presetId != presetId) return@withTransaction false
            val current = runCatching { decodeCredentials(row.credentialsJson) }.getOrNull()
                ?: return@withTransaction false
            if (current != expected) return@withTransaction false
            accountsDao.replaceCredentials(id, row.credentialsJson, encodeCredentials(replacement)) != 0
        }

    private fun encodeCredentials(credentials: Credentials): String =
        cipher.encrypt(appJson.encodeToString(credentials))

    private fun decodeCredentials(stored: String): Credentials =
        appJson.decodeFromString(cipher.decrypt(stored))

    override suspend fun updateQuotas(
        id: String,
        checkedAt: Long,
        transform: suspend (Account) -> List<QuotaWindow>?,
    ) {
        database.withTransaction {
            val current = accountsDao.find(id)?.toDomain() ?: return@withTransaction
            if (checkedAt >= current.lastCheckedAt) {
                val next = transform(current) ?: return@withTransaction
                accountsDao.updateQuotas(id, appJson.encodeToString(next), checkedAt)
            }
        }
    }

    override suspend fun updateRelayWindows(id: String, windows: List<QuotaWindow>) {
        if (windows.isEmpty()) return
        database.withTransaction {
            val current = accountsDao.find(id)?.toDomain() ?: return@withTransaction
            val ids = windows.map(QuotaWindow::id).toSet()
            val merged = current.quotas.filterNot { it.id in ids } + windows
            accountsDao.replaceQuotaWindows(id, appJson.encodeToString(merged))
        }
    }

    override suspend fun delete(id: String) = accountsDao.delete(id)

    override suspend fun relayAccounts() = accountsDao.relayAccounts().map { it.toDomain() }

    override suspend fun log(log: RelayLog) {
        database.withTransaction {
            if (log.statusCode in 200..299) accountsDao.touch(log.accountId, log.timestamp)
            logsDao.insert(
                RequestLogEntity(
                    log.traceId, log.timestamp, log.route, log.requestedAlias, log.resolvedModel,
                    log.accountId, log.latencyMs, log.promptTokens, log.completionTokens, log.statusCode,
                ),
            )
            logsDao.prune(log.timestamp - 30L * 24 * 60 * 60 * 1000)
        }
    }

    override suspend fun tokensUsed(id: String, after: Long, until: Long, modelId: String?): Long =
        logsDao.tokensUsed(id, after, until, modelId)
}

internal fun normalizeBaseUrl(value: String): String {
    if (value.isBlank()) return ""
    val url = value.trim().toHttpUrl()
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
        "Enter an HTTPS API base URL without credentials, query or fragment"
    }
    return url.toString().trimEnd('/')
}

private fun Account.toEntity(credentialsJson: String) = AccountEntity(
    id, presetId, title.trim(), category.name, authType.name, normalizeBaseUrl(baseUrl), credentialsJson,
    planTier, expiryDateEpochMs, customNote, customGroup, popularityRank, lastCheckedAt, relayEnabled,
    appJson.encodeToString(poolIds), appJson.encodeToString(enabledRoutes), appJson.encodeToString(modelAliases),
    billingProbeType.name, concurrencyLimit, http400TriggersCooldown, requestType, appJson.encodeToString(quotas), appJson.encodeToString(upstreamRoutes),
    customBillingProbe?.let { appJson.encodeToString(it) },
)

private inline fun <reified T> decodeOrDefault(raw: String, fallback: T): T =
    runCatching { appJson.decodeFromString<T>(raw) }.getOrDefault(fallback)

private fun AccountEntity.toDomain() = Account(
    id = id,
    presetId = presetId,
    title = title,
    category = Category.entries.firstOrNull { it.name == category } ?: Category.API,
    authType = AuthType.entries.firstOrNull { it.name == authType } ?: AuthType.API_KEY,
    baseUrl = baseUrl,
    planTier = planTier,
    expiryDateEpochMs = expiryDateEpochMs,
    customNote = customNote,
    customGroup = customGroup,
    popularityRank = popularityRank,
    lastCheckedAt = lastCheckedAt,
    createdAt = createdAt,
    lastUsedAt = lastUsedAt,
    relayEnabled = relayEnabled,
    poolIds = decodeOrDefault(poolIdsJson, setOf("default")).filter(String::isNotBlank).toSet().ifEmpty { setOf("default") },
    enabledRoutes = decodeOrDefault(enabledRoutesJson, emptySet()),
    modelAliases = decodeOrDefault<Map<String, String>>(modelAliasesJson, emptyMap())
        .filterKeys(String::isNotBlank)
        .filterValues(String::isNotBlank),
    billingProbeType = BillingProbe.entries.firstOrNull { it.name == billingProbeType } ?: BillingProbe.LOCAL,
    concurrencyLimit = concurrencyLimit.coerceAtLeast(1),
    http400TriggersCooldown = http400TriggersCooldown,
    requestType = requestType.takeIf { it in setOf("standard", "agent") } ?: "standard",
    quotas = decodeOrDefault(quotasJson, emptyList()),
    upstreamRoutes = decodeOrDefault(upstreamRoutesJson, emptySet()),
    customBillingProbe = customBillingProbeJson?.let { raw ->
        runCatching { appJson.decodeFromString<CustomBillingProbe>(raw) }.getOrNull()
    },
)
