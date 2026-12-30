package com.example.crypto

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * RFC 5869 HKDF-SHA256 key derivation function using standard JCA HmacSHA256.
 */
object HkdfSha256 {
    private const val HMAC_ALGO = "HmacSHA256"
    private const val HASH_LEN = 32

    fun extract(salt: ByteArray?, ikm: ByteArray): ByteArray {
        val actualSalt = if (salt == null || salt.isEmpty()) ByteArray(HASH_LEN) else salt
        val mac = Mac.getInstance(HMAC_ALGO)
        mac.init(SecretKeySpec(actualSalt, HMAC_ALGO))
        return mac.doFinal(ikm)
    }

    fun expand(prk: ByteArray, info: ByteArray, outputLength: Int = 32): ByteArray {
        require(outputLength in 1..(255 * HASH_LEN)) { "Invalid HKDF output length" }
        val mac = Mac.getInstance(HMAC_ALGO)
        mac.init(SecretKeySpec(prk, HMAC_ALGO))
        val blocks = (outputLength + HASH_LEN - 1) / HASH_LEN
        val okm = ByteArray(blocks * HASH_LEN)
        var previous = ByteArray(0)
        for (i in 1..blocks) {
            mac.reset()
            mac.update(previous)
            mac.update(info)
            mac.update(i.toByte())
            previous = mac.doFinal()
            System.arraycopy(previous, 0, okm, (i - 1) * HASH_LEN, HASH_LEN)
        }
        return okm.copyOf(outputLength)
    }

    fun deriveKey(ikm: ByteArray, salt: ByteArray?, info: String, length: Int = 32): ByteArray {
        val prk = extract(salt, ikm)
        return expand(prk, info.toByteArray(Charsets.UTF_8), length)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
