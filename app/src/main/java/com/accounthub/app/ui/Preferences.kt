package com.accounthub.app.ui

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.accounthub.app.data.local.CredentialCipher
import com.accounthub.app.data.local.NoOpCredentialCipher
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.update.UpdateDownloadSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.UUID

enum class ThemePreference { SYSTEM, LIGHT, DARK }

data class HubPreferences(
    val fontScale: FontScale = FontScale.DEFAULT,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val relayEnabled: Boolean = false,
    val relayPort: Int = 18765,
    val hasGithubUpdateToken: Boolean = false,
    val updateDownloadSource: UpdateDownloadSource = UpdateDownloadSource.DIRECT,
    val customUpdateMirror: String = "",
)

private val Context.hubDataStore by preferencesDataStore(
    name = "account_hub",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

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
    private val updateSource = stringPreferencesKey("update_download_source")
    private val updateMirror = stringPreferencesKey("custom_update_mirror")

    val values: Flow<HubPreferences> = store.data.map { data ->
        HubPreferences(
            fontScale = FontScale.entries.firstOrNull { it.name == data[font] } ?: FontScale.DEFAULT,
            theme = ThemePreference.entries.firstOrNull { it.name == data[theme] } ?: ThemePreference.SYSTEM,
            relayEnabled = data[enabled] ?: false,
            relayPort = data[port] ?: 18765,
            hasGithubUpdateToken = !data[githubToken].isNullOrBlank(),
            updateDownloadSource = UpdateDownloadSource.entries.firstOrNull { it.name == data[updateSource] }
                ?: UpdateDownloadSource.DIRECT,
            customUpdateMirror = data[updateMirror].orEmpty(),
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

    suspend fun setUpdateDownloadSource(source: UpdateDownloadSource) {
        store.edit { it[updateSource] = source.name }
    }

    suspend fun setCustomUpdateMirror(raw: String) {
        val cleaned = raw.trim()
        store.edit {
            if (cleaned.isEmpty()) {
                it.remove(updateMirror)
            } else {
                it[updateMirror] = cleaned
            }
        }
    }

    suspend fun relayToken(): String {
        var plaintext: String? = null
        store.edit { prefs ->
            val current = prefs[token]
            val decrypted = current?.let { stored ->
                try {
                    cipher.decrypt(stored).takeIf(String::isNotBlank)
                } catch (_: GeneralSecurityException) {
                    null
                } catch (_: ProviderException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            if (decrypted != null) {
                plaintext = decrypted
            } else {
                val generated = UUID.randomUUID().toString() + UUID.randomUUID().toString()
                prefs[token] = cipher.encrypt(generated)
                plaintext = generated
            }
        }
        return requireNotNull(plaintext)
    }

    suspend fun githubUpdateToken(): String? {
        val encrypted = store.data.first()[githubToken]?.takeIf(String::isNotBlank) ?: return null
        return try {
            cipher.decrypt(encrypted).takeIf(String::isNotBlank)
        } catch (_: GeneralSecurityException) {
            store.edit { it.remove(githubToken) }
            null
        } catch (_: ProviderException) {
            store.edit { it.remove(githubToken) }
            null
        } catch (_: IllegalArgumentException) {
            store.edit { it.remove(githubToken) }
            null
        }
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
