package com.accounthub.app

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.accounthub.app.ui.AccountHubViewModel
import com.accounthub.app.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket

@RunWith(AndroidJUnit4::class)
class RelayUiStateTest {
    @Test
    fun portConflictPreservesRunningGatewayAndIgnoresDuplicateAction() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AccountHubApplication
        val preferences = runBlocking { app.preferences.values.first() }
        val loopback = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, loopback).use { it.localPort }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var hub: AccountHubViewModel
            scenario.onActivity { activity ->
                hub = ViewModelProvider(activity, AccountHubViewModel.factory(app))[AccountHubViewModel::class.java]
                hub.setRelay(true, port)
            }
            try {
                runBlocking {
                    withTimeout(22_000) { hub.state.first { it.runningRelayPort == port && it.relayProgress == null } }
                }
                ServerSocket(0, 1, loopback).use { conflict ->
                    scenario.onActivity {
                        hub.setRelay(true, conflict.localPort)
                        hub.setRelay(false, port)
                    }
                    val restored = runBlocking {
                        withTimeout(22_000) { hub.state.first { it.relayError != null && it.relayProgress == null } }
                    }
                    assertEquals(port, restored.runningRelayPort)
                }
            } finally {
                scenario.onActivity { hub.setRelay(preferences.relayEnabled, preferences.relayPort) }
                runBlocking {
                    withTimeout(22_000) {
                        hub.state.first {
                            it.relayProgress == null &&
                                it.runningRelayPort == preferences.relayPort.takeIf { preferences.relayEnabled }
                        }
                    }
                }
            }
        }
    }
}
