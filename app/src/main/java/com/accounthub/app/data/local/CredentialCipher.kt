package com.accounthub.app.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import com.accounthub.app.domain.model.Credentials
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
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
    private val keyLock = Any()

    @Volatile
    private var cachedKey: SecretKey? = null

    override fun encrypt(plaintext: String): String {
        val (iv, ciphertext) = try {
            encryptWithKey(secretKey(), plaintext)
        } catch (_: UnrecoverableKeyException) {
            resetKeyEntry()
            encryptWithKey(secretKey(), plaintext)
        } catch (_: KeyPermanentlyInvalidatedException) {
            resetKeyEntry()
            encryptWithKey(secretKey(), plaintext)
        } catch (_: ProviderException) {
            resetKeyEntry()
            encryptWithKey(secretKey(), plaintext)
        }
        check(iv.size == GCM_IV_LENGTH) { "Unexpected GCM IV length" }
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String {
        if (!stored.startsWith(PREFIX)) return stored
        val combined = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        require(combined.size >= GCM_IV_LENGTH + GCM_TAG_BITS / 8) {
            "Corrupted encrypted credentials payload"
        }
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
        val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
        return try {
            decryptWithKey(secretKey(), iv, ciphertext)
        } catch (err: UnrecoverableKeyException) {
            invalidateCachedKey()
            throw err
        } catch (err: KeyPermanentlyInvalidatedException) {
            invalidateCachedKey()
            throw err
        } catch (err: ProviderException) {
            invalidateCachedKey()
            throw GeneralSecurityException("Keystore provider error during decryption", err)
        }
    }

    private fun encryptWithKey(key: SecretKey, plaintext: String): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return cipher.iv to ciphertext
    }

    private fun decryptWithKey(key: SecretKey, iv: ByteArray, ciphertext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun invalidateCachedKey() {
        synchronized(keyLock) {
            cachedKey = null
        }
    }

    private fun resetKeyEntry() {
        synchronized(keyLock) {
            cachedKey = null
            runCatching {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (keyStore.containsAlias(alias)) {
                    keyStore.deleteEntry(alias)
                }
            }
        }
    }

    private fun secretKey(): SecretKey {
        cachedKey?.let { return it }
        return synchronized(keyLock) {
            cachedKey?.let { return@synchronized it }
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(alias, null) as? SecretKey
            val resolved = if (existing != null) {
                existing
            } else {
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
                generator.generateKey()
            }
            cachedKey = resolved
            resolved
        }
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
        val changedUser = incoming.username != null && !incoming.username.equals(existing.username, true)
        val changedServer = incoming.customMail != null && incoming.customMail != existing.customMail
        val changedClient = incoming.oauthClientId != null && incoming.oauthClientId != existing.oauthClientId
        val invalidate = changedUser || changedServer || changedClient
        Credentials(
            apiKey = incoming.apiKey ?: existing.apiKey,
            username = incoming.username ?: existing.username,
            password = incoming.password ?: existing.password.takeUnless { changedUser || changedServer },
            oauthClientId = incoming.oauthClientId ?: existing.oauthClientId,
            oauthState = incoming.oauthState ?: existing.oauthState.takeUnless { invalidate || incoming.importedOutlookSession != null },
            totpSecret = incoming.totpSecret ?: existing.totpSecret,
            channelAccessToken = incoming.channelAccessToken ?: existing.channelAccessToken,
            channelRefreshToken = incoming.channelRefreshToken ?: existing.channelRefreshToken,
            channelExpiresAt = incoming.channelExpiresAt ?: existing.channelExpiresAt,
            channelRegion = incoming.channelRegion ?: existing.channelRegion,
            customMail = incoming.customMail ?: existing.customMail,
            importedOutlookSession = incoming.importedOutlookSession ?: existing.importedOutlookSession?.takeIf {
                !invalidate && incoming.oauthState == null &&
                    (incoming.username == null || incoming.username.equals(existing.username, ignoreCase = true))
            },
        )
    }

internal fun Credentials.hasAnySecret(): Boolean =
    !apiKey.isNullOrBlank() ||
        !password.isNullOrBlank() ||
        !oauthClientId.isNullOrBlank() ||
        !oauthState.isNullOrBlank() ||
        !totpSecret.isNullOrBlank() ||
        !channelAccessToken.isNullOrBlank() ||
        !channelRefreshToken.isNullOrBlank() ||
        importedOutlookSession != null
