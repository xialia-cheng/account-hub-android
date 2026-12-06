package com.accounthub.app.ui

import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.accounthub.app.AccountHubApplication
import com.accounthub.app.R
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val hub: AccountHubViewModel by viewModels {
        AccountHubViewModel.factory(application as AccountHubApplication)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val placeholder = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 20f
        }
        setContentView(placeholder)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                hub.state.collect { placeholder.text = getString(R.string.account_count, it.accounts.size) }
            }
        }
    }
}
