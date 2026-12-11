package com.accounthub.app

import android.app.Application
import android.os.SystemClock
import androidx.room.Room
import com.accounthub.app.data.local.AppDatabase
import com.accounthub.app.data.local.KeystoreCredentialCipher
import com.accounthub.app.data.preset.BenchmarkLoader
import com.accounthub.app.data.preset.ProviderPresetLoader
import com.accounthub.app.data.repository.RoomAccountRepository
import com.accounthub.app.domain.adapter.AuthAdapter
import com.accounthub.app.domain.adapter.MailAdapter
import com.accounthub.app.domain.adapter.QuotaProbeAdapter
import com.accounthub.app.domain.channel.ChannelAuth
import com.accounthub.app.domain.channel.ChannelSignInFlow
import com.accounthub.app.domain.channel.ChannelUpstream
import com.accounthub.app.domain.estimator.ModelsDevCatalog
import com.accounthub.app.domain.estimator.QuotaService
import com.accounthub.app.gateway.AccountScheduler
import com.accounthub.app.gateway.RelayServer
import com.accounthub.app.ui.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal class AccountHubApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val relayLock = Mutex()
    private val database by lazy { Room.databaseBuilder(this, AppDatabase::class.java, "account_hub.db").build() }
    private val credentialCipher by lazy { KeystoreCredentialCipher() }
    val repository by lazy { RoomAccountRepository(database, credentialCipher) }
    val preferences by lazy { Preferences(this, credentialCipher) }
    val presets by lazy { ProviderPresetLoader.parse(readAsset("providers.json")) }
    private val benchmarks by lazy { BenchmarkLoader.parse(readAsset("quota_benchmarks.json")) }
    val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    val quota by lazy {
        val probeHttp = httpClient.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
        QuotaService(repository, QuotaProbeAdapter(probeHttp), benchmarks)
    }
    val modelCatalog by lazy { ModelsDevCatalog(httpClient.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()) }
    val relay by lazy {
        RelayServer(
            repository = repository,
            httpClient = httpClient,
            scheduler = AccountScheduler(clock = { SystemClock.elapsedRealtime() }),
            channelAuth = channelAuth,
            channelUpstream = channelUpstream,
        )
    }
    val auth by lazy { AuthAdapter(this, repository) }
    val mail by lazy { MailAdapter() }

    fun stopRelayFromService(port: Int) {
        appScope.launch {
            relayLock.withLock {
                relay.stop()
                runCatching { preferences.setRelay(false, port) }
            }
        }
    }

    /** 订阅通道（CLIProxyAPI 反代）的 OAuth 与登录编排。 */
    private val channelHttp by lazy {
        httpClient.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    }
    val channelAuth by lazy { ChannelAuth(channelHttp) }
    val channelSignIn by lazy { ChannelSignInFlow(channelAuth) }
    val channelUpstream by lazy { ChannelUpstream(channelAuth) }

    private fun readAsset(filename: String) = assets.open(filename).bufferedReader().use { it.readText() }
}
