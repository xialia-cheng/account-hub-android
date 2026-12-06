package com.accounthub.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.accounthub.app.AccountHubApplication

class MainActivity : ComponentActivity() {
    private val hub: AccountHubViewModel by viewModels {
        AccountHubViewModel.factory(application as AccountHubApplication)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableHighRefreshRate()
        enableEdgeToEdge()
        setContent {
            AccountHubApp(hub = hub)
        }
    }
}
