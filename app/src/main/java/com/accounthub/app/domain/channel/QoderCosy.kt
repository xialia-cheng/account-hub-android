package com.accounthub.app.domain.channel

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Qoder 的 COSY 请求签名。
 *
 * Qoder 官方 CLI 的请求不只是 `Authorization: Bearer <token>`，还要带一组 cosy-* 头，
 * 其中 cosy-key / cosy-date / authorization 三者由一次会话密钥协商算出来：
 *
 *  1. 本地随机 16 字节 tempKey，用官方内置 RSA 公钥做 PKCS#1 v1.5 包裹 -> cosy-key
 *  2. 账号身份 JSON 用 AES-128-CBC（key == iv == tempKey）加密 -> info
 *  3. payload = 排序紧凑 JSON{cosyVersion, ideVersion, info, requestId, version} -> base64
 *  4. sig = md5(payload + "\n" + cosyKey + "\n" + date + "\n" + body + "\n" + path)
 *  5. Authorization = "Bearer COSY." + payload + "." + sig
 *
 * 请求体本身还要过一遍 Qoder 自定义的 Base64 变体（三段轮转 + 自定义字母表），
 * 这是 Encode=1 的含义。
 *
 * 签名覆盖 path，但不覆盖主机名，所以国际区的 api1/api2/api3 可以随时换。
 */
object QoderCosy {

    /** 对齐官方 qodercli 1.1.75。 */
    const val VERSION = "1.1.75"

    /** 官方 CLI 的推理请求没有 UA（undici 会补默认值），这里照抄。 */
    const val USER_AGENT = "undici"

    const val CLIENT_TYPE = "5"

    /** 默认账号类型，缺失时上游按这个记账。 */
    const val DEFAULT_USER_TYPE = "personal_professional_trial"

    private const val CUSTOM_ALPHABET =
        "_doRTgHZBKcGVjlvpC,@aFSx#DPuNJme&i*MzLOEn)sUrthbf%Y^w.(kIQyXqWA!"
    private const val STD_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val PAD = '$'

    private val stdToCustom = IntArray(128).also { table ->
        STD_ALPHABET.forEachIndexed { index, char -> table[char.code] = CUSTOM_ALPHABET[index].code }
        table['='.code] = PAD.code
    }

    /** 官方客户端硬编码的 SPKI 公钥（1024 位，PKCS#1 v1.5）。 */
    private const val SERVER_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDA8iMH5c02LilrsERw9t6Pv5Nc" +
            "4k6Pz1EaDicBMpdpxKduSZu5OANqUq8er4GM95omAGIOPOh+Nx0spthYA2BqGz+l" +
            "6HRkPJ7S236FZz73In/KVuLnwI8JJ2CbuJap8kvheCCZpmAWpb/cPx/3Vr/J6I17" +
            "XcW+ML9FoCI6AOvOzwIDAQAB"

    // ------------------------------------------------------------- 编码 / 解码

    /** 明文 -> Qoder 自定义 Base64 变体（出站请求体格式）。 */
    fun encode(plain: ByteArray): String {
        val standard = Base64.getEncoder().encodeToString(plain)
        val n = standard.length
        val a = n / 3
        // 三段轮转：尾 / 中 / 首
        val rearranged = standard.substring(n - a) + standard.substring(a, n - a) + standard.substring(0, a)
        val out = StringBuilder(rearranged.length)
        for (char in rearranged) {
            out.append(if (char.code < 128) stdToCustom[char.code].toChar() else char)
        }
        return out.toString()
    }

    /** 一次 COSY 会话的签名材料。同一 access token 生命周期内可复用。 */
    class Session(
        private val uid: String,
        nickname: String,
        private val accessToken: String,
        userType: String,
    ) {
        private val cosyKey: String
        private val info: String

        init {
            require(accessToken.isNotBlank()) { "Qoder: empty access token" }
            // 16 个十六进制字符 -> 16 字节 ASCII，同时充当 AES-128 的 key 与 iv。
            val tempKey = UUID.randomUUID().toString().replace("-", "").take(16)
            val keyBytes = tempKey.toByteArray()
            cosyKey = Base64.getEncoder().encodeToString(rsaEncrypt(keyBytes))
            val identity = sortedCompact(
                listOf(
                    "name" to nickname,
                    "aid" to uid,
                    "uid" to uid,
                    "yx_uid" to "",
                    "organization_id" to "",
                    "organization_name" to "",
                    "user_type" to userType.ifBlank { DEFAULT_USER_TYPE },
                    "security_oauth_token" to accessToken,
                    "refresh_token" to "",
                ),
            )
            info = Base64.getEncoder().encodeToString(aesCbcEncrypt(identity.toByteArray(), keyBytes))
        }

        /**
         * 生成整套推理头。
         *
         * @param body 已经过 [encode] 的请求体字符串
         * @param path 请求路径，签名前去掉 `/algo` 前缀
         */
        fun headers(body: String, path: String, modelKey: String, machineId: String, machineToken: String, machineType: String): Map<String, String> {
            val signedPath = path.removePrefix("/algo").ifEmpty { "/" }
            val payload = Base64.getEncoder().encodeToString(
                sortedCompact(
                    listOf(
                        "cosyVersion" to VERSION,
                        "ideVersion" to "",
                        "info" to info,
                        "requestId" to UUID.randomUUID().toString(),
                        "version" to "v1",
                    ),
                ).toByteArray(),
            )
            val date = (System.currentTimeMillis() / 1000).toString()
            val signature = md5Hex(listOf(payload, cosyKey, date, body, signedPath).joinToString("\n"))
            val headers = LinkedHashMap<String, String>()
            headers["cosy-data-policy"] = "agree"
            headers["content-type"] = "application/json"
            headers["cosy-business-product"] = "cli"
            headers["cosy-business-type"] = "agent"
            headers["cosy-scene"] = "assistant"
            headers["cosy-clienttype"] = CLIENT_TYPE
            headers["cosy-date"] = date
            headers["cosy-user"] = uid
            headers["cosy-key"] = cosyKey
            headers["accept"] = "text/event-stream"
            headers["authorization"] = "Bearer COSY.$payload.$signature"
            headers["accept-encoding"] = "identity"
            headers["cosy-version"] = VERSION
            headers["cosy-machineid"] = machineId
            headers["cosy-machinetoken"] = machineToken
            headers["cosy-machinetype"] = machineType
            headers["cosy-clientip"] = "169.254.198.161"
            headers["login-version"] = "v2"
            headers["user-agent"] = USER_AGENT
            headers["cosy-machineos"] = "x86_64_linux"
            headers["cosy-machinehostname"] = hostname(uid)
            headers["cache-control"] = "no-cache"
            if (modelKey.isNotBlank()) {
                headers["x-model-key"] = modelKey
                headers["x-model-source"] = "system"
            }
            return headers
        }
    }

    /** 按账号稳定派生的主机名，形如 DESKTOP-1A2B3C4。 */
    fun hostname(uid: String): String =
        "DESKTOP-" + md5Hex("hostname:$uid").take(7).uppercase()

    // ------------------------------------------------------------------ 内部

    /** 键排序 + 无空白的紧凑 JSON；服务端签名的字节与此强绑定。 */
    private fun sortedCompact(pairs: List<Pair<String, String>>): String =
        pairs.sortedBy { it.first }
            .joinToString(",", prefix = "{", postfix = "}") { (key, value) ->
                "${jsonString(key)}:${jsonString(value)}"
            }

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (char in value) {
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (char < ' ') append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    private fun rsaEncrypt(plain: ByteArray): ByteArray {
        val key = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(SERVER_PUBLIC_KEY)))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher.doFinal(plain)
    }

    private fun aesCbcEncrypt(plain: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(key))
        return cipher.doFinal(plain)
    }

    private fun md5Hex(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
