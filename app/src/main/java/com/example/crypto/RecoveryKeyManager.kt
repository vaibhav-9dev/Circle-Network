package com.example.crypto

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Generates high-entropy 256-bit user-controlled recovery keys and creates/restores
 * encrypted key backup vaults via PBKDF2-HMAC-SHA256 + AES-256-GCM.
 */
object RecoveryKeyManager {
    private const val RECOVERY_ENTROPY_BYTES = 32
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256

    /**
     * Generates a formatted 256-bit recovery key (8 groups of 8 uppercase hex characters).
     */
    fun generateRecoveryKey(): String {
        val bytes = AesGcmCipher.randomBytes(RECOVERY_ENTROPY_BYTES)
        val hex = bytes.joinToString("") { "%02X".format(it) }
        return hex.chunked(8).joinToString("-")
    }

    /**
     * Generates a single-use CSPRNG invitation token prefixed with CRC-.
     */
    fun generateInviteToken(): String {
        val bytes = AesGcmCipher.randomBytes(16)
        val hex = bytes.joinToString("") { "%02X".format(it) }
        return "CRC-${hex.chunked(4).take(4).joinToString("-")}"
    }

    private fun deriveVaultKey(recoveryKey: String, salt: ByteArray, iterations: Int): ByteArray {
        val normalized = recoveryKey.replace("-", "").trim().uppercase()
        require(normalized.length >= 32) { "Recovery key entropy is too short" }
        val spec = PBEKeySpec(normalized.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    fun encryptBackupVault(
        recoveryKey: String,
        secretPayloadJson: String,
        nowMs: Long = System.currentTimeMillis(),
    ): EncryptedRecoveryVault {
        val salt = AesGcmCipher.randomBytes(16)
        val derivedKey = AesGcmCipher.secretKeyFromBytes(
            deriveVaultKey(recoveryKey, salt, PBKDF2_ITERATIONS)
        )
        val blob = AesGcmCipher.encrypt(
            key = derivedKey,
            plaintext = secretPayloadJson.toByteArray(Charsets.UTF_8),
            aad = "v1|recovery-vault|$nowMs",
        )
        return EncryptedRecoveryVault(
            saltB64 = SafeBase64.encode(salt),
            encryptedBlob = blob,
            createdAtMs = nowMs,
        )
    }

    fun decryptBackupVault(
        recoveryKey: String,
        vault: EncryptedRecoveryVault,
    ): String {
        val salt = SafeBase64.decode(vault.saltB64)
        val derivedKey = AesGcmCipher.secretKeyFromBytes(
            deriveVaultKey(recoveryKey, salt, vault.iterations)
        )
        return AesGcmCipher.decrypt(derivedKey, vault.encryptedBlob).toString(Charsets.UTF_8)
    }
}
