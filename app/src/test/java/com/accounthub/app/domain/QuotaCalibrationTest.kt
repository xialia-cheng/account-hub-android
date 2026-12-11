package com.accounthub.app.domain

import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.domain.adapter.QuotaProbeAdapter
import com.accounthub.app.domain.estimator.QuotaService
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.QuotaSource
import com.accounthub.app.domain.model.QuotaWindow
import com.accounthub.app.domain.model.RelayLog
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class QuotaCalibrationTest {
    @Test
    fun manualWindowsCalibrateFromTheirOwnObservationTimeAndActualModel() = runBlocking {
        val repository = FakeRepository()
        var now = 100L
        val service = QuotaService(repository, QuotaProbeAdapter(OkHttpClient()), emptyList(), clock = { now })
        val weekly = QuotaWindow("Weekly", 100, id = "week", modelId = "actual-model")
        service.recordManual("account", weekly)
        now = 200
        service.recordManual("account", QuotaWindow("Daily", 80, id = "day"))
        now = 300
        service.recordManual("account", weekly.copy(percent = 70))

        val result = repository.account.quotas.single { it.id == "week" }
        assertEquals(100L to 300L, repository.requestedInterval)
        assertEquals("actual-model", repository.requestedModel)
        assertEquals(700L, result.estimatedTokensRemaining)
        assertEquals(300L, result.lastObservedAtEpochMs)
        assertEquals(QuotaSource.ESTIMATED, result.confidenceSource)
        assertNull(repository.account.quotas.single { it.id == "day" }.estimatedTokensRemaining)
    }

    @Test
    fun anImageAllowanceDoesNotUseTextTokenLogs() = runBlocking {
        val repository = FakeRepository()
        var now = 100L
        val service = QuotaService(repository, QuotaProbeAdapter(OkHttpClient()), emptyList(), clock = { now })
        val images = QuotaWindow("Images", 100, tokenEstimateEnabled = false)
        service.recordManual("account", images)
        now = 200
        service.recordManual("account", images.copy(percent = 50))
        assertNull(repository.requestedInterval)
        assertNull(repository.account.quotas.single().estimatedTokensRemaining)
    }

    @Test
    fun draftDiscoveryIsReadOnlyAndDoesNotReuseSavedKeyAtNewAddress() = runBlocking {
        val repository = FakeRepository()
        repository.account = repository.account.copy(baseUrl = "https://saved.example.test/v1")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.method in setOf("GET", "OPTIONS"))
            check(request.url.encodedPath.endsWith("/models") || request.method == "OPTIONS")
            val key = if (request.url.host == "saved.example.test") "test-api-key" else "new-key"
            val presentedKey = request.header("Authorization")?.removePrefix("Bearer ")
                ?: request.header("x-goog-api-key") ?: request.header("x-api-key")
            assertEquals(key, presentedKey)
            val json = if (request.url.encodedPath == "/v1/models") """{"data":[{"id":"available"}]}""" else """{}"""
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("Test")
                .body(json.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val service = QuotaService(repository, QuotaProbeAdapter(client), emptyList())
        val saved = repository.account
        val edited = saved.copy(baseUrl = "https://new.example.test/v1")
        assertEquals(listOf("available"), service.discoverModels(saved, null).modelIds)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.discoverModels(edited, null) }
        }
        assertEquals(listOf("available"), service.discoverModels(edited, "new-key").modelIds)
        assertEquals(saved, repository.account)
    }

    private class FakeRepository : AccountRepository {
        var account = Account("account", "custom", "Test", Category.API, AuthType.API_KEY)
        var requestedInterval: Pair<Long, Long>? = null
        var requestedModel: String? = null

        override val accounts = flowOf(emptyList<Account>())
        override fun logs(limit: Int) = flowOf(emptyList<RelayLog>())
        override suspend fun find(id: String) = account.takeIf { it.id == id }
        override suspend fun credentials(id: String) = Credentials(apiKey = "test-api-key")
        override suspend fun findWithCredentials(id: String) = find(id)?.let { it to credentials(id) }
        override suspend fun save(account: Account, credentials: Credentials?) = error("Unexpected save")
        override suspend fun replaceCredentials(id: String, expected: Credentials, replacement: Credentials) = error("Unexpected credential update")
        override suspend fun updateQuotas(id: String, checkedAt: Long, transform: suspend (Account) -> List<QuotaWindow>?) {
            check(id == account.id && checkedAt > account.lastCheckedAt)
            account = account.copy(quotas = requireNotNull(transform(account)), lastCheckedAt = checkedAt)
        }
        override suspend fun updateRelayWindows(id: String, windows: List<QuotaWindow>) = error("Unexpected update")
        override suspend fun delete(id: String) = error("Unexpected delete")
        override suspend fun relayAccounts() = emptyList<Account>()
        override suspend fun log(log: RelayLog) = error("Unexpected log")
        override suspend fun tokensUsed(id: String, after: Long, until: Long, modelId: String?): Long {
            requestedInterval = after to until
            requestedModel = modelId
            return 300
        }
    }
}
