package com.accounthub.app.domain.adapter

import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class TotpAlgorithm(val mac: String) { SHA1("HmacSHA1"), SHA256("HmacSHA256"), SHA512("HmacSHA512") }

object TotpGenerator {
    fun generate(
        secret: String,
        epochSeconds: Long,
        periodSeconds: Long = 30,
        digits: Int = 6,
        algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
    ): String {
        require(epochSeconds >= 0 && periodSeconds > 0 && digits in 6..8)
        val key = decodeBase32(secret)
        val counter = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(epochSeconds / periodSeconds).array()
        val hash = Mac.getInstance(algorithm.mac).run {
            init(SecretKeySpec(key, algorithm.mac))
            doFinal(counter)
        }
        val offset = hash.last().toInt() and 0x0f
        val value = ByteBuffer.wrap(hash, offset, 4).int and Int.MAX_VALUE
        return value.toString().takeLast(digits).padStart(digits, '0')
    }

    private fun decodeBase32(secret: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val value = secret.filterNot(Char::isWhitespace).uppercase(Locale.ROOT).trimEnd('=')
        require(value.length % 8 in setOf(0, 2, 4, 5, 7)) { "Invalid Base32 length" }
        val decoded = ByteArray(value.length * 5 / 8)
        var bits = 0
        var index = 0
        var buffer = 0
        for (character in value) {
            val digit = alphabet.indexOf(character)
            require(digit >= 0) { "Invalid Base32 character" }
            buffer = (buffer shl 5) or digit
            bits += 5
            if (bits >= 8) {
                bits -= 8
                decoded[index++] = (buffer shr bits).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        require(decoded.isNotEmpty() && buffer == 0) { "Invalid Base32 secret" }
        return decoded
    }
}
