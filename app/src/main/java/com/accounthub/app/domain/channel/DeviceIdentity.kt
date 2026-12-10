package com.accounthub.app.domain.channel

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 设备指纹派生。
 *
 * 上游风控会看「同一账号是否长期来自同一台设备」。随机生成机器码每次启动都变，
 * 反而更像机器人；因此这里按 `账号 + 通道 + 用途` 稳定派生，同一账号永远得到
 * 同一组值，不同账号之间天然隔离。
 */
object DeviceIdentity {
    private val random = SecureRandom()

    /** 派生一个稳定的 32 位十六进制标识。 */
    fun derive(seed: String, salt: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest("$salt:$seed".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    /** 生成 PKCE 的 code_verifier（43-128 位 URL 安全字符）。 */
    fun codeVerifier(): String {
        val bytes = ByteArray(48)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** code_challenge = BASE64URL(SHA256(verifier))，method=S256。 */
    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    /** 随机 state，用于 PKCE 流程校验回调来源。 */
    fun state(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
