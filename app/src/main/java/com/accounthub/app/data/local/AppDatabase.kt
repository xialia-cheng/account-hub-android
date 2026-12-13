package com.accounthub.app.data.local

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "accounts")
internal data class AccountEntity(
    @PrimaryKey val id: String,
    val presetId: String,
    val title: String,
    val category: String,
    val authType: String,
    val baseUrl: String,
    val credentialsJson: String,
    val planTier: String,
    val expiryDateEpochMs: Long?,
    val customNote: String,
    val customGroup: String,
    val popularityRank: Int,
    val lastCheckedAt: Long,
    val relayEnabled: Boolean,
    val poolIdsJson: String,
    val enabledRoutesJson: String,
    val modelAliasesJson: String,
    val billingProbeType: String,
    val concurrencyLimit: Int,
    val http400TriggersCooldown: Boolean,
    val requestType: String,
    val quotasJson: String,
    val upstreamRoutesJson: String,
    val customBillingProbeJson: String?,
    @androidx.room.ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val lastUsedAt: Long = 0,
) {
    override fun toString(): String = "AccountEntity(id=$id)"
}

@Entity(tableName = "request_logs", indices = [Index("accountId", "timestamp")])
internal data class RequestLogEntity(
    @PrimaryKey val traceId: String,
    val timestamp: Long,
    val route: String,
    val requestedAlias: String,
    val resolvedModel: String,
    val accountId: String,
    val latencyMs: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val statusCode: Int,
)

@Dao
internal interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY popularityRank, title COLLATE NOCASE, id")
    fun observe(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun find(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE category = 'EMAIL'")
    suspend fun mailboxAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE relayEnabled = 1 ORDER BY popularityRank, id")
    suspend fun relayAccounts(): List<AccountEntity>

    @Query("UPDATE accounts SET lastUsedAt = :time WHERE id = :id AND lastUsedAt < :time")
    suspend fun touch(id: String, time: Long)

    @Query("UPDATE accounts SET customGroup = :name WHERE id IN (:ids)")
    suspend fun move(ids: List<String>, name: String)

    @Upsert
    suspend fun upsert(account: AccountEntity)

    @Query("UPDATE accounts SET credentialsJson = :credentials WHERE id = :id AND credentialsJson = :expected")
    suspend fun replaceCredentials(id: String, expected: String, credentials: String): Int

    @Query("UPDATE accounts SET quotasJson = :quotas, lastCheckedAt = :checkedAt WHERE id = :id")
    suspend fun updateQuotas(id: String, quotas: String, checkedAt: Long)

    @Query("UPDATE accounts SET quotasJson = :quotas WHERE id = :id")
    suspend fun replaceQuotaWindows(id: String, quotas: String)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
internal interface RequestLogDao {
    @Insert
    suspend fun insert(log: RequestLogEntity)

    @Query("SELECT * FROM request_logs ORDER BY timestamp DESC, traceId DESC LIMIT :limit")
    fun observe(limit: Int): Flow<List<RequestLogEntity>>

    @Query("SELECT COALESCE(SUM(CAST(promptTokens AS INTEGER) + completionTokens), 0) FROM request_logs WHERE accountId = :accountId AND timestamp > :after AND timestamp <= :until AND statusCode BETWEEN 200 AND 299 AND (:modelId IS NULL OR resolvedModel = :modelId)")
    suspend fun tokensUsed(accountId: String, after: Long, until: Long, modelId: String?): Long

    @Query("DELETE FROM request_logs WHERE timestamp < :before")
    suspend fun prune(before: Long)
}

@Database(
    entities = [AccountEntity::class, RequestLogEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun logs(): RequestLogDao
}
