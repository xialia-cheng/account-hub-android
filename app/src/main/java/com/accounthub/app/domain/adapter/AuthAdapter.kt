package com.accounthub.app.domain.adapter

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.accounthub.app.data.repository.AccountRepository
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.ImportedOutlookSession
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.GrantTypeValues
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OAuthConfiguration(
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val scopes: Set<String>,
)

internal const val MICROSOFT_OAUTH_AUTHORIZATION = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
internal const val MICROSOFT_OAUTH_TOKEN = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
internal const val MICROSOFT_IMAP_SCOPE = "https://outlook.office.com/IMAP.AccessAsUser.All"

internal class OutlookAuthorizationException(message: String) : IllegalStateException(message)

class AuthAdapter(context: Context, private val repository: AccountRepository) {
    private val appContext = context.applicationContext
    private val service = AuthorizationService(appContext)
    private val pendingPrefs = appContext.getSharedPreferences("account_hub_oauth_pending", Context.MODE_PRIVATE)
    private val pending = ConcurrentHashMap<String, String>()
    private val refreshLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun authorizationIntent(accountId: String, configuration: OAuthConfiguration): Intent {
        val credentials = repository.credentials(accountId) ?: error("Account missing")
        val clientId = credentials.oauthClientId?.takeIf(String::isNotBlank) ?: error("Configure an OAuth client ID")
        val request = AuthorizationRequest.Builder(
            AuthorizationServiceConfiguration(
                httpsUri(configuration.authorizationEndpoint),
                httpsUri(configuration.tokenEndpoint),
            ),
            clientId,
            ResponseTypeValues.CODE,
            Uri.parse("com.accounthub.app:/oauth2redirect"),
        ).setScopes(configuration.scopes).build()
        val intent = service.getAuthorizationRequestIntent(request)
        val state = requireNotNull(request.state)
        pending[accountId] = state
        pendingPrefs.edit().putString(accountId, state).apply()
        return intent
    }

    suspend fun finish(accountId: String, result: Intent) {
        val expectedState = (pending.remove(accountId) ?: pendingPrefs.getString(accountId, null))
            .also { pendingPrefs.edit().remove(accountId).apply() }
            ?: error("Start the sign-in again")
        val response = AuthorizationResponse.fromIntent(result)
            ?: throw (AuthorizationException.fromIntent(result) ?: IllegalStateException("Sign-in was cancelled"))
        require(response.state == expectedState) { "Authorization state mismatch" }
        refreshLocks.getOrPut(accountId) { Mutex() }.withLock {
            val before = repository.credentials(accountId) ?: error("Account missing")
            require(response.request.clientId == before.oauthClientId) { "OAuth client ID changed" }
            val state = AuthState(response, null)
            suspendCancellableCoroutine { continuation ->
                service.performTokenRequest(response.createTokenExchangeRequest()) { token, error ->
                    if (token != null) {
                        state.update(token, null)
                        continuation.resume(Unit)
                    } else {
                        continuation.resumeWithException(error ?: IllegalStateException("Token exchange failed"))
                    }
                }
            }
            withContext(NonCancellable) {
                val updated = before.copy(oauthState = state.jsonSerializeString(), importedOutlookSession = null)
                check(repository.replaceCredentials(accountId, before, updated)) {
                    "Credentials changed during sign-in"
                }
            }
        }
    }

    suspend fun accessToken(accountId: String): String = refreshLocks.getOrPut(accountId) { Mutex() }.withLock {
        val (account, before) = repository.findWithCredentials(accountId) ?: error("Account missing")
        val imported = before.importedOutlookSession
        if (before.oauthState == null && account.category == Category.EMAIL && account.presetId == "outlook" && imported != null) {
            if (imported.expiresAt?.let { it > System.currentTimeMillis() + 60_000 } == true) {
                return@withLock imported.accessToken
            }
            val clientId = before.oauthClientId ?: error("请重新授权 Outlook 邮箱")
            val updated = exchangeImportedOutlookToken(clientId, imported.refreshToken)
            withContext(NonCancellable) {
                check(repository.replaceChannelCredentials(accountId, account.presetId, before, before.copy(importedOutlookSession = updated))) {
                    "授权设置已更改，请重新打开收件箱"
                }
            }
            return@withLock updated.accessToken
        }
        val serialized = before.oauthState ?: error("请先连接或授权此邮箱")
        val state = AuthState.jsonDeserialize(serialized)
        val accessToken = suspendCancellableCoroutine { continuation ->
            state.performActionWithFreshTokens(service) { token, _, error ->
                if (token != null && error == null) {
                    continuation.resume(token)
                } else {
                    continuation.resumeWithException(error ?: IllegalStateException("OAuth token unavailable"))
                }
            }
        }
        val updated = state.jsonSerializeString()
        if (updated != serialized) {
            withContext(NonCancellable) {
                check(repository.replaceCredentials(accountId, before, before.copy(oauthState = updated))) {
                    "Credentials changed during refresh"
                }
            }
        }
        accessToken
    }

    internal suspend fun exchangeImportedOutlookToken(clientId: String, refreshToken: String): ImportedOutlookSession {
        val request = TokenRequest.Builder(
            AuthorizationServiceConfiguration(httpsUri(MICROSOFT_OAUTH_AUTHORIZATION), httpsUri(MICROSOFT_OAUTH_TOKEN)),
            clientId,
        )
            .setGrantType(GrantTypeValues.REFRESH_TOKEN)
            .setRefreshToken(refreshToken)
            .setScope(MICROSOFT_IMAP_SCOPE)
            .build()
        return suspendCancellableCoroutine { continuation ->
            service.performTokenRequest(request) { token, error ->
                if (!continuation.isActive) return@performTokenRequest
                val accessToken = token?.accessToken
                if (token != null && !accessToken.isNullOrBlank()) {
                    continuation.resume(
                        ImportedOutlookSession(token.refreshToken ?: refreshToken, accessToken, token.accessTokenExpirationTime),
                    )
                } else {
                    val message = when (error?.error) {
                        "invalid_grant", "interaction_required", "consent_required" -> "Microsoft 授权已失效或未授予收件权限，请重新授权"
                        "invalid_client", "unauthorized_client" -> "Microsoft 拒绝此 Client ID，请核对后重试"
                        "invalid_scope" -> "Microsoft 未授予 IMAP 收件权限，请重新授权"
                        else -> "Microsoft 授权验证失败，请检查网络或重新授权"
                    }
                    continuation.resumeWithException(OutlookAuthorizationException(message))
                }
            }
        }
    }

    fun cancel(accountId: String) {
        pending.remove(accountId)
        pendingPrefs.edit().remove(accountId).apply()
    }

    private fun httpsUri(value: String): Uri = Uri.parse(value).also {
        require(it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null && it.fragment == null)
    }

    companion object {
        const val MICROSOFT_AUTH_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
        const val MICROSOFT_TOKEN_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/token"

        /**
         * 为批量导入的 Outlook/Hotmail `refresh_token` 合成 AppAuth [AuthState] JSON，
         * 使得后续 `accessToken()` 可直接静默换取 access token 并走 XOAUTH2。
         */
        fun buildMicrosoftOAuthState(
            clientId: String,
            refreshToken: String,
            authEndpoint: String = MICROSOFT_AUTH_ENDPOINT,
            tokenEndpoint: String = MICROSOFT_TOKEN_ENDPOINT,
        ): String {
            val cleanClientId = clientId.trim()
            val cleanRefresh = refreshToken.trim()
            require(cleanClientId.isNotBlank() && cleanRefresh.isNotBlank()) {
                "OAuth client_id 和 refresh_token 不能为空"
            }
            val config = AuthorizationServiceConfiguration(
                Uri.parse(authEndpoint),
                Uri.parse(tokenEndpoint),
            )
            val tokenRequest = net.openid.appauth.TokenRequest.Builder(config, cleanClientId)
                .setGrantType(net.openid.appauth.GrantTypeValues.REFRESH_TOKEN)
                .setRefreshToken(cleanRefresh)
                .build()
            val tokenResponse = net.openid.appauth.TokenResponse.Builder(tokenRequest)
                .setRefreshToken(cleanRefresh)
                .build()
            val state = AuthState(config)
            state.update(tokenResponse, null)
            return state.jsonSerializeString()
        }
    }
}
