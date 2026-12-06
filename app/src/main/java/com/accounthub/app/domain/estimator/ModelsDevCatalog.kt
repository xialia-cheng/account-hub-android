package com.accounthub.app.domain.estimator

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

internal class ModelsDevCatalog(
    httpClient: OkHttpClient,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val http = httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val lock = Mutex()
    private var snapshot: Snapshot? = null

    suspend fun rate(provider: String, model: String): ModelRate? = lock.withLock {
        val cached = snapshot?.takeIf { clock() - it.fetchedAt < CACHE_TTL_MS }
        val catalog = cached ?: fetch()?.let { Snapshot(it, clock()).also { fresh -> snapshot = fresh } }
        catalog?.let { TokenRunwayEstimator.modelsDevRate(it.json, provider, model) }
    }

    private suspend fun fetch(): JsonObject? = runInterruptible(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("https://models.dev/api.json").header("Accept", "application/json").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val source = response.body?.source() ?: return@use null
                if (source.request(MAX_CATALOG_BYTES + 1)) return@use null
                runCatching { Json.parseToJsonElement(source.readUtf8()) as? JsonObject }.getOrNull()
            }
        } catch (_: IOException) {
            null
        }
    }

    private data class Snapshot(val json: JsonObject, val fetchedAt: Long)

    private companion object {
        const val CACHE_TTL_MS = 60 * 60 * 1000L
        const val MAX_CATALOG_BYTES = 16L * 1024 * 1024
    }
}
