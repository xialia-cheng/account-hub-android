package com.accounthub.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.accounthub.app.AccountHubApplication

class MainActivity : ComponentActivity() {
    private val hub: AccountHubViewModel by viewModels {
        AccountHubViewModel.factory(application as AccountHubApplication)
    }

    var protectedScreen by androidx.compose.runtime.mutableStateOf(false)
        private set

    fun protectScreen(enabled: Boolean) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        if (enabled) window.addFlags(flag) else window.clearFlags(flag)
        protectedScreen = enabled
        getPreferences(MODE_PRIVATE).edit().putBoolean("secure", enabled).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        protectScreen(getPreferences(MODE_PRIVATE).getBoolean("secure", false))
        enableHighRefreshRate()
        enableEdgeToEdge()
        setContent {
            AccountHubApp(hub = hub)
        }
    }
}
