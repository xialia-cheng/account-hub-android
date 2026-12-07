package com.accounthub.app.ui

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.accounthub.app.data.local.CredentialCipher
import com.accounthub.app.data.local.NoOpCredentialCipher
import com.accounthub.app.domain.model.FontScale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

enum class ThemePreference { SYSTEM, LIGHT, DARK }

data class HubPreferences(
    val fontScale: FontScale = FontScale.DEFAULT,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val relayEnabled: Boolean = false,
    val relayPort: Int = 18765,
    val hasGithubUpdateToken: Boolean = false,
)

private val Context.hubDataStore by preferencesDataStore("account_hub")

internal class Preferences(
    context: Context,
    private val cipher: CredentialCipher = NoOpCredentialCipher,
) {
    private val store = context.applicationContext.hubDataStore
    private val font = stringPreferencesKey("font_scale")
    private val theme = stringPreferencesKey("theme")
    private val enabled = booleanPreferencesKey("relay_enabled")
    private val port = intPreferencesKey("relay_port")
    private val token = stringPreferencesKey("relay_token")
    private val githubToken = stringPreferencesKey("github_update_token")

    val values: Flow<HubPreferences> = store.data.map { data ->
        HubPreferences(
            fontScale = FontScale.entries.firstOrNull { it.name == data[font] } ?: FontScale.DEFAULT,
            theme = ThemePreference.entries.firstOrNull { it.name == data[theme] } ?: ThemePreference.SYSTEM,
            relayEnabled = data[enabled] ?: false,
            relayPort = data[port] ?: 18765,
            hasGithubUpdateToken = !data[githubToken].isNullOrBlank(),
        )
    }

    suspend fun setFontScale(scale: FontScale) {
        store.edit { it[font] = scale.name }
    }

    suspend fun setTheme(preference: ThemePreference) {
        store.edit { it[theme] = preference.name }
    }

    suspend fun setRelay(active: Boolean, localPort: Int) {
        store.edit {
            it[enabled] = active
            it[port] = localPort
        }
    }

    suspend fun relayToken(): String {
        val data = store.edit { prefs ->
            val current = prefs[token]
            if (current == null) {
                val generated = UUID.randomUUID().toString() + UUID.randomUUID().toString()
                prefs[token] = cipher.encrypt(generated)
            }
        }
        return cipher.decrypt(requireNotNull(data[token]))
    }

    suspend fun githubUpdateToken(): String? {
        val encrypted = store.data.first()[githubToken]
        return encrypted?.takeIf(String::isNotBlank)?.let { runCatching { cipher.decrypt(it) }.getOrNull() }
    }

    suspend fun setGithubUpdateToken(raw: String?) {
        val trimmed = raw?.trim().orEmpty()
        store.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(githubToken)
            } else {
                prefs[githubToken] = cipher.encrypt(trimmed)
            }
        }
    }
}
