package com.example.crypto

import java.util.UUID
import javax.crypto.SecretKey

/**
 * Client-side media encryptor implementing:
 * 1. Generate fresh random 256-bit CEK (Content Encryption Key).
 * 2. Encrypt original media bytes locally with AES-256-GCM.
 * 3. Compute SHA-256 integrity hash over ciphertext.
 * 4. Wrap CEK separately for sender & authorized recipient devices.
 *
 * The backend never receives unencrypted photos, videos, or voice notes.
 */
object MediaEncryptor {

    fun encryptMediaBytes(
        rawBytes: ByteArray,
        mimeType: String,
        senderId: String,
        senderWrapKey: SecretKey,
        recipientWrapKeys: Map<String, SecretKey> = emptyMap(),
        mediaId: String = "med_${UUID.randomUUID().toString().replace("-", "").take(16)}",
    ): EncryptedMediaBundle {
        val cek = AesGcmCipher.generateAes256Key()
        val mediaAad = "v1|media|$mediaId|$senderId|$mimeType"
        val encryptedPayload = AesGcmCipher.encrypt(cek, rawBytes, mediaAad)
        val ciphertextBytes = SafeBase64.decode(encryptedPayload.ciphertextB64)
        val sha256Hex = HkdfSha256.sha256Hex(ciphertextBytes)

        val wrappedForSender = AesGcmCipher.encrypt(
            key = senderWrapKey,
            plaintext = cek.encoded,
            aad = "v1|cek|$mediaId|$senderId",
        )

        val wrappedForRecipients = recipientWrapKeys.mapValues { (recipientId, key) ->
            AesGcmCipher.encrypt(
                key = key,
                plaintext = cek.encoded,
                aad = "v1|cek|$mediaId|$recipientId",
            )
        }

        return EncryptedMediaBundle(
            mediaId = mediaId,
            mimeType = mimeType,
            originalSizeBytes = rawBytes.size,
            encryptedBlob = encryptedPayload,
            ciphertextSha256Hex = sha256Hex,
            wrappedContentKeyForSender = wrappedForSender,
            wrappedContentKeysByRecipient = wrappedForRecipients,
        )
    }

    fun decryptMediaBytes(
        bundle: EncryptedMediaBundle,
        wrappedKey: EncryptedBlob,
        unwrapKey: SecretKey,
    ): ByteArray {
        val ciphertextBytes = SafeBase64.decode(bundle.encryptedBlob.ciphertextB64)
        val actualHash = HkdfSha256.sha256Hex(ciphertextBytes)
        check(actualHash == bundle.ciphertextSha256Hex) {
            "Ciphertext integrity verification failed"
        }
        val rawCek = AesGcmCipher.decrypt(unwrapKey, wrappedKey)
        val cek = AesGcmCipher.secretKeyFromBytes(rawCek)
        return AesGcmCipher.decrypt(cek, bundle.encryptedBlob)
    }
}
