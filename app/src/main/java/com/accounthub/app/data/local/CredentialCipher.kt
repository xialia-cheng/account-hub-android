package com.accounthub.app.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.accounthub.app.domain.model.Credentials
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface CredentialCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(stored: String): String
}

object NoOpCredentialCipher : CredentialCipher {
    override fun encrypt(plaintext: String): String = plaintext
    override fun decrypt(stored: String): String = stored
}

internal class KeystoreCredentialCipher(
    private val alias: String = "account_hub_credentials_v1",
) : CredentialCipher {
    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String {
        if (!stored.startsWith(PREFIX)) return stored
        val combined = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        require(combined.size > GCM_IV_LENGTH) { "Corrupted encrypted credentials payload" }
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
        val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val PREFIX = "enc:v1:"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
    }
}

internal fun mergeCredentials(existing: Credentials?, incoming: Credentials): Credentials =
    if (existing == null) {
        incoming
    } else {
        Credentials(
            apiKey = incoming.apiKey ?: existing.apiKey,
            username = incoming.username ?: existing.username,
            password = incoming.password ?: existing.password,
            oauthClientId = incoming.oauthClientId ?: existing.oauthClientId,
            oauthState = incoming.oauthState ?: existing.oauthState,
            totpSecret = incoming.totpSecret ?: existing.totpSecret,
            channelAccessToken = incoming.channelAccessToken ?: existing.channelAccessToken,
            channelRefreshToken = incoming.channelRefreshToken ?: existing.channelRefreshToken,
            channelExpiresAt = incoming.channelExpiresAt ?: existing.channelExpiresAt,
            channelRegion = incoming.channelRegion ?: existing.channelRegion,
        )
    }

internal fun Credentials.hasAnySecret(): Boolean =
    !apiKey.isNullOrBlank() ||
        !password.isNullOrBlank() ||
        !oauthClientId.isNullOrBlank() ||
        !oauthState.isNullOrBlank() ||
        !totpSecret.isNullOrBlank() ||
        !channelAccessToken.isNullOrBlank() ||
        !channelRefreshToken.isNullOrBlank()
