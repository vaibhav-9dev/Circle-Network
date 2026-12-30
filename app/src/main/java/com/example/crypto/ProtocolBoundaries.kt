package com.example.crypto

import javax.crypto.SecretKey

/**
 * Explicit cryptographic boundary for one-to-one Signal Protocol messaging (X3DH + Double Ratchet).
 *
 * STATUS: Boundary established with real ECDH(P-256) + HKDF-SHA256 + AES-256-GCM authenticated
 * envelopes and ECDSA sender signatures. Full libsignal Double Ratchet (per-message ratcheting
 * forward secrecy & post-compromise recovery) requires linking native libsignal-android for
 * production rollout and is intentionally marked incomplete here rather than faked.
 */
interface SignalProtocolBoundary {
    val isFullDoubleRatchetLinked: Boolean
    fun encryptDirectMessage(
        messageId: String,
        conversationId: String,
        senderId: String,
        recipientId: String,
        sessionKey: SecretKey,
        plaintext: String,
    ): EncryptedBlob

    fun decryptDirectMessage(
        blob: EncryptedBlob,
        sessionKey: SecretKey,
    ): String
}

class AuthenticatedEnvelopeSignalBoundary(
    private val keyProvider: LocalKeyProvider,
) : SignalProtocolBoundary {

    override val isFullDoubleRatchetLinked: Boolean = false

    override fun encryptDirectMessage(
        messageId: String,
        conversationId: String,
        senderId: String,
        recipientId: String,
        sessionKey: SecretKey,
        plaintext: String,
    ): EncryptedBlob {
        val aad = "v1|dm|$messageId|$conversationId|$senderId|$recipientId"
        return AesGcmCipher.encrypt(
            key = sessionKey,
            plaintext = plaintext.toByteArray(Charsets.UTF_8),
            aad = aad,
        )
    }

    override fun decryptDirectMessage(
        blob: EncryptedBlob,
        sessionKey: SecretKey,
    ): String = AesGcmCipher.decrypt(sessionKey, blob).toString(Charsets.UTF_8)

    fun signEnvelopeHeader(envelopeHash: String): String =
        keyProvider.signBytes(envelopeHash.toByteArray(Charsets.UTF_8))
}

/**
 * Explicit cryptographic boundary for group messaging using MLS (RFC 9420).
 *
 * STATUS: INCOMPLETE_NATIVE_MLS. Circle does NOT claim TreeKEM forward secrecy until OpenMLS
 * or a maintained MLS library is linked natively. This boundary provides authentic AES-256-GCM
 * sender-key envelope encryption so group payloads never touch the relay in plaintext.
 */
interface MlsGroupBoundary {
    val isNativeMlsTreeKemLinked: Boolean
    fun encryptGroupMessage(
        messageId: String,
        groupId: String,
        senderId: String,
        epoch: Int,
        groupKey: SecretKey,
        plaintext: String,
    ): EncryptedBlob

    fun decryptGroupMessage(
        blob: EncryptedBlob,
        groupKey: SecretKey,
    ): String
}

class SenderKeyMlsBoundary : MlsGroupBoundary {
    override val isNativeMlsTreeKemLinked: Boolean = false

    override fun encryptGroupMessage(
        messageId: String,
        groupId: String,
        senderId: String,
        epoch: Int,
        groupKey: SecretKey,
        plaintext: String,
    ): EncryptedBlob {
        val aad = "v1|grp|$messageId|$groupId|$senderId|epoch=$epoch"
        return AesGcmCipher.encrypt(
            key = groupKey,
            plaintext = plaintext.toByteArray(Charsets.UTF_8),
            aad = aad,
        )
    }

    override fun decryptGroupMessage(
        blob: EncryptedBlob,
        groupKey: SecretKey,
    ): String = AesGcmCipher.decrypt(groupKey, blob).toString(Charsets.UTF_8)
}

/**
 * Transparent cryptographic implementation status surfaced in the Vault screen.
 */
object CryptoCapabilitiesCatalog {
    val items: List<ProtocolCapability> = listOf(
        ProtocolCapability(
            id = "aead_envelope",
            title = "AES-256-GCM Message & Media Encryption",
            detail = "Per-payload random 96-bit IV, 128-bit auth tag, and AAD binding prevent tampering and ciphertext swapping.",
            status = ProtocolStatusLevel.IMPLEMENTED,
            standard = "NIST SP 800-38D",
        ),
        ProtocolCapability(
            id = "keystore_wrap",
            title = "Hardware-Backed Key Storage",
            detail = "Local encryption master key and identity signing key are protected inside Android Keystore. Private keys never leave this device.",
            status = ProtocolStatusLevel.IMPLEMENTED,
            standard = "Android Keystore",
        ),
        ProtocolCapability(
            id = "ephemeral_relay",
            title = "Ephemeral Relay with Persistence ACK",
            detail = "Server queue holds ciphertext only with a 7-day max TTL. Messages are deleted only after local encrypted Room DB persistence.",
            status = ProtocolStatusLevel.IMPLEMENTED,
            standard = "Zero-History Relay",
        ),
        ProtocolCapability(
            id = "media_cek",
            title = "Client-Side Media CEK Encryption",
            detail = "Photos, videos, and voice notes are encrypted locally with random 256-bit CEKs before storage. Original plaintext media is never uploaded.",
            status = ProtocolStatusLevel.IMPLEMENTED,
            standard = "AES-256-GCM + SHA-256",
        ),
        ProtocolCapability(
            id = "recovery_pbkdf2",
            title = "User-Controlled Recovery Vault",
            detail = "256-bit CSPRNG recovery key derives a backup key using PBKDF2-HMAC-SHA256 (120,000 iterations). Zero platform escrow.",
            status = ProtocolStatusLevel.IMPLEMENTED,
            standard = "RFC 8018 PBKDF2",
        ),
        ProtocolCapability(
            id = "backup_exclusion",
            title = "Local Backup Protection",
            detail = "android:allowBackup=false and strict extraction rules exclude local databases, preferences, and encrypted media from cloud backups.",
            status = ProtocolStatusLevel.IMPLEMENTED,
            standard = "Android Backup Policy",
        ),
        ProtocolCapability(
            id = "signal_ratchet",
            title = "Signal Double Ratchet (libsignal)",
            detail = "Interface boundary is active with ECDH P-256 + HKDF-SHA256 envelopes. Linking native libsignal for per-message ratcheting is pending.",
            status = ProtocolStatusLevel.BOUNDARY_INCOMPLETE,
            standard = "X3DH / Double Ratchet",
        ),
        ProtocolCapability(
            id = "mls_group",
            title = "MLS Group Messaging (RFC 9420)",
            detail = "Interface boundary is active with authenticated sender-key AES-256-GCM. Linking native OpenMLS TreeKEM is pending.",
            status = ProtocolStatusLevel.BOUNDARY_INCOMPLETE,
            standard = "RFC 9420",
        ),
        ProtocolCapability(
            id = "render_transport",
            title = "Live Render WebSocket & Push Gateway",
            detail = "Production Render Node.js/PostgreSQL relay server code and migrations are included in /services/api and /database. Android app currently runs against the in-process relay engine.",
            status = ProtocolStatusLevel.BOUNDARY_INCOMPLETE,
            standard = "TLS 1.3 / WSS",
        ),
    )
}
