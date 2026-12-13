package com.accounthub.app

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.accounthub.app.data.local.AppDatabase
import com.accounthub.app.data.repository.RoomAccountRepository
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.CustomBillingProbe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BillingMigrationTest {
    @get:Rule
    val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun upgradingPreservesAccountsCredentialsQuotasAndLogs() = runBlocking {
        val name = "billing-migration-${UUID.randomUUID()}.db"
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            migrations.createDatabase(name, 1).use { old ->
                old.execSQL(
                    """
                    INSERT INTO accounts (
                        id, presetId, title, category, authType, baseUrl, credentialsJson, planTier, expiryDateEpochMs,
                        customNote, customGroup, popularityRank, lastCheckedAt, relayEnabled, poolIdsJson,
                        enabledRoutesJson, modelAliasesJson, billingProbeType, concurrencyLimit, http400TriggersCooldown,
                        requestType, quotasJson, upstreamRoutesJson
                    ) VALUES (
                        'legacy', 'custom', 'Legacy account', 'API', 'API_KEY', 'https://example.test/v1',
                        '{"apiKey":"migration-test-key"}', 'Custom', NULL, 'keep note', 'group', 0, 123, 1,
                        '["default"]', '["CHAT"]', '{"alias":"model"}', 'AUTO', 2, 0, 'standard',
                        '[{"label":"Weekly","percent":57}]', '["CHAT"]'
                    )
                    """.trimIndent(),
                )
                old.execSQL(
                    """
                    INSERT INTO request_logs (
                        traceId, timestamp, route, requestedAlias, resolvedModel, accountId,
                        latencyMs, promptTokens, completionTokens, statusCode
                    ) VALUES ('trace', 123, '/v1/chat/completions', 'alias', 'model', 'legacy', 3, 4, 5, 200)
                    """.trimIndent(),
                )
            }
            migrations.runMigrationsAndValidate(name, 3, true).close()

            val database = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
            try {
                val repository = RoomAccountRepository(database)
                val old = requireNotNull(repository.find("legacy"))
                assertNull(old.customBillingProbe)
                assertEquals(0L, old.createdAt)
                assertEquals(0L, old.lastUsedAt)
                assertEquals("keep note", old.customNote)
                assertEquals("model", old.modelAliases["alias"])
                assertEquals(57, old.quotas.single().percent)
                assertEquals("migration-test-key", repository.credentials("legacy")?.apiKey)
                assertEquals(4, repository.logs().first().single().promptTokens)

                val config = CustomBillingProbe("/v2/account", "/balance", currency = "USD")
                repository.save(old.copy(billingProbeType = BillingProbe.CUSTOM, customBillingProbe = config))
                assertEquals(config, repository.find("legacy")?.customBillingProbe)
                assertEquals("migration-test-key", repository.credentials("legacy")?.apiKey)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
