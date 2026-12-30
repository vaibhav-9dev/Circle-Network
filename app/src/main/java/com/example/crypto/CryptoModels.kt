package com.example.crypto

import android.util.Base64

/**
 * Portable Base64 helper compatible with Android API 24+ and JVM unit tests (no API 26 java.util.Base64 dependency).
 */
object SafeBase64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in ALPHABET.indices) {
            this[ALPHABET[i].code] = i
        }
    }

    fun encode(bytes: ByteArray): String =
        try {
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: RuntimeException) {
            encodeFallback(bytes)
        }

    fun decode(value: String): ByteArray =
        try {
            Base64.decode(value, Base64.NO_WRAP)
        } catch (_: RuntimeException) {
            decodeFallback(value)
        }

    private fun encodeFallback(input: ByteArray): String {
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val hasB1 = i + 1 < input.size
            val hasB2 = i + 2 < input.size
            val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(ALPHABET[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) ALPHABET[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun decodeFallback(input: String): ByteArray {
        val clean = input.replace("\n", "").replace("\r", "").replace(" ", "")
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        if (clean.isEmpty()) return ByteArray(0)
        val padding = when {
            clean.endsWith("==") -> 2
            clean.endsWith("=") -> 1
            else -> 0
        }
        val out = ByteArray((clean.length / 4) * 3 - padding)
        var outIndex = 0
        var i = 0
        while (i < clean.length) {
            val c0 = DECODE_TABLE[clean[i].code]
            val c1 = DECODE_TABLE[clean[i + 1].code]
            val c2 = if (clean[i + 2] == '=') 0 else DECODE_TABLE[clean[i + 2].code]
            val c3 = if (clean[i + 3] == '=') 0 else DECODE_TABLE[clean[i + 3].code]
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIndex < out.size) out[outIndex++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIndex < out.size) out[outIndex++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIndex < out.size) out[outIndex++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }
}

/**
 * Authenticated ciphertext payload (AES-256-GCM with 128-bit auth tag).
 * Never contains plaintext or private keys.
 */
data class EncryptedBlob(
    val ciphertextB64: String,
    val ivB64: String,
    val aad: String,
    val algorithm: String = "AES-256-GCM",
)

/**
 * Encrypted media bundle produced strictly on the sender's device before upload.
 */
data class EncryptedMediaBundle(
    val mediaId: String,
    val mimeType: String,
    val originalSizeBytes: Int,
    val encryptedBlob: EncryptedBlob,
    val ciphertextSha256Hex: String,
    val wrappedContentKeyForSender: EncryptedBlob,
    val wrappedContentKeysByRecipient: Map<String, EncryptedBlob> = emptyMap(),
)

/**
 * Encrypted backup vault protected by a user-controlled 256-bit recovery key via PBKDF2-HMAC-SHA256.
 */
data class EncryptedRecoveryVault(
    val version: Int = 1,
    val kdfAlgorithm: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = 120_000,
    val saltB64: String,
    val encryptedBlob: EncryptedBlob,
    val createdAtMs: Long,
)

enum class ProtocolStatusLevel {
    IMPLEMENTED,
    BOUNDARY_INCOMPLETE,
}

data class ProtocolCapability(
    val id: String,
    val title: String,
    val detail: String,
    val status: ProtocolStatusLevel,
    val standard: String,
)
