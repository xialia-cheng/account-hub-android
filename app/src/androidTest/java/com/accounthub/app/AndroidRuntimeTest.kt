package com.accounthub.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.accounthub.app.data.local.AppDatabase
import com.accounthub.app.data.repository.RoomAccountRepository
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.gateway.RelayServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.Socket

@RunWith(AndroidJUnit4::class)
class AndroidRuntimeTest {
    @Test
    fun roomAndCioRunOnAndroid() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val repository = RoomAccountRepository(database)
            val account = Account(
                "test", "custom", "测试账号", Category.API, AuthType.API_KEY, baseUrl = "https://example.test/v1///",
                customNote = "测试备注", customGroup = "测试分组", relayEnabled = true,
                enabledRoutes = setOf(RelayRoute.CHAT), modelAliases = mapOf("fast" to "real"),
            )
            val credentials = Credentials(apiKey = "mock-api-key")
            repository.save(account, credentials)
            assertEquals("https://example.test/v1", repository.find("test")?.baseUrl)
            assertEquals("测试备注", repository.find("test")?.customNote)
            assertEquals(credentials, repository.credentials("test"))
            val relay = RelayServer(repository, OkHttpClient())
            val token = "android-instrumentation-local-test-token"
            val port = relay.start(0, token)
            try {
                val response = withContext(Dispatchers.IO) {
                    Socket("127.0.0.1", port).use { socket ->
                        socket.soTimeout = 5000
                        val request = "GET /v1/models HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer $token\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().write(request.toByteArray())
                        socket.getInputStream().bufferedReader().readText()
                    }
                }
                assertTrue(response.startsWith("HTTP/1.1 200"))
                assertTrue(response.contains("\"id\":\"fast\""))
            } finally {
                relay.stop()
            }
        } finally {
            database.close()
        }
    }
}
