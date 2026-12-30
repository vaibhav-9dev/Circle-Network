package com.example

import com.example.crypto.AesGcmCipher
import com.example.crypto.AuthenticatedEnvelopeSignalBoundary
import com.example.crypto.MediaEncryptor
import com.example.crypto.PrivacySafeAuditLogger
import com.example.crypto.RecoveryKeyManager
import com.example.crypto.SafeBase64
import com.example.crypto.SoftwareTestKeyProvider
import com.example.relay.EphemeralRelayEngine
import com.example.relay.RelayEnvelope
import com.example.relay.RelayResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class CircleSecurityTest {

    @Test
    fun `admin inspecting relay snapshot cannot decrypt message or see plaintext`() {
        val alice = SoftwareTestKeyProvider()
        val bob = SoftwareTestKeyProvider()
        val sharedKey = alice.deriveSharedKey(bob.exportIdentityPublicKeyB64(), "circle|dm|c1")
        val bobSharedKey = bob.deriveSharedKey(alice.exportIdentityPublicKeyB64(), "circle|dm|c1")

        val secretPlaintext = "TOP_SECRET_COORDINATES_47_6062"
        val signal = AuthenticatedEnvelopeSignalBoundary(alice)
        val encrypted = signal.encryptDirectMessage("msg_001", "c1", "alice", "bob", sharedKey, secretPlaintext)

        val relay = EphemeralRelayEngine()
        relay.registerConversationMembers("c1", setOf("alice", "bob"))
        val now = 1_700_000_000_000L
        val res = relay.enqueue(
            RelayEnvelope(
                messageId = "msg_001",
                conversationId = "c1",
                senderId = "alice",
                senderDeviceId = "dev_a",
                recipientUserIds = setOf("bob"),
                encryptedPayload = encrypted,
                messageType = "TEXT",
                createdAtMs = now,
                expiresAtMs = now + EphemeralRelayEngine.DEFAULT_MAX_TTL_MS,
            ),
            authenticatedUserId = "alice",
            nowMs = now,
        )
        assertTrue(res is RelayResult.Success)

        // Admin inspects relay snapshot
        val snapshot = relay.inspectQueueSnapshotForAdmin()
        assertEquals(1, snapshot.size)
        val stored = snapshot.first()
        assertFalse(stored.encryptedPayload.ciphertextB64.contains(secretPlaintext))
        assertFalse(stored.encryptedPayload.aad.contains(secretPlaintext))

        // Admin tries decrypting with an unrelated server key -> fails
        val randomAdminKey = AesGcmCipher.generateAes256Key()
        var adminDecryptionFailed = false
        try {
            signal.decryptDirectMessage(stored.encryptedPayload, randomAdminKey)
        } catch (_: AEADBadTagException) {
            adminDecryptionFailed = true
        }
        assertTrue(adminDecryptionFailed)

        // Audit logs & generic notifications contain ZERO plaintext
        assertFalse(relay.auditLogger.exportAllText().contains(secretPlaintext))
        val notifications = relay.getGenericNotificationsForUser("bob")
        assertEquals(1, notifications.size)
        assertEquals("You have a new private message.", notifications.first().body)
        assertFalse(notifications.first().body.contains(secretPlaintext))

        // Authorized recipient decrypts cleanly
        val decrypted = signal.decryptDirectMessage(stored.encryptedPayload, bobSharedKey)
        assertEquals(secretPlaintext, decrypted)
    }

    @Test
    fun `delivered message is removed from relay ONLY after local persistence ACK`() {
        val alice = SoftwareTestKeyProvider()
        val relay = EphemeralRelayEngine(PrivacySafeAuditLogger())
        relay.registerConversationMembers("dm_ab", setOf("alice", "bob"))
        val now = 1_700_000_000_000L
        val blob = alice.encryptLocalField("Meet at 9", "v1|dm|msg_ack|dm_ab")

        relay.enqueue(
            RelayEnvelope("msg_ack", "dm_ab", "alice", "d1", setOf("bob"), blob, "TEXT", createdAtMs = now, expiresAtMs = now + 86_400_000L),
            authenticatedUserId = "alice",
            nowMs = now,
        )

        // Fetching pending messages MUST NOT remove message from relay
        val fetched = relay.fetchPendingForUser("bob", nowMs = now + 1000)
        assertEquals(1, fetched.size)
        assertEquals(1, relay.pendingCount())

        // Attempting ACK with localPersistenceConfirmed=false MUST be rejected
        val rejectedAck = relay.acknowledgePersisted("msg_ack", "bob", localPersistenceConfirmed = false)
        assertTrue(rejectedAck is RelayResult.Rejected)
        assertEquals(1, relay.pendingCount())

        // Confirmed persistence ACK removes ciphertext permanently
        val confirmedAck = relay.acknowledgePersisted("msg_ack", "bob", localPersistenceConfirmed = true)
        assertTrue(confirmedAck is RelayResult.Success && confirmedAck.data)
        assertEquals(0, relay.pendingCount())
    }

    @Test
    fun `expired undelivered messages are purged after 7 day TTL`() {
        val alice = SoftwareTestKeyProvider()
        val relay = EphemeralRelayEngine()
        relay.registerConversationMembers("dm_exp", setOf("alice", "bob"))
        val now = 1_700_000_000_000L
        val blob = alice.encryptLocalField("Offline note", "v1|dm|msg_ttl|dm_exp")

        relay.enqueue(
            RelayEnvelope("msg_ttl", "dm_exp", "alice", "d1", setOf("bob"), blob, "TEXT", createdAtMs = now, expiresAtMs = now + 30L * 86_400_000L), // tries 30d
            authenticatedUserId = "alice",
            nowMs = now,
        )
        assertEquals(1, relay.pendingCount())

        // TTL must be hard-capped at 7 days
        val purged = relay.purgeExpired(nowMs = now + EphemeralRelayEngine.DEFAULT_MAX_TTL_MS + 1L)
        assertEquals(1, purged)
        assertEquals(0, relay.pendingCount())
    }

    @Test
    fun `unauthorized user cannot enqueue fetch or ack ciphertext`() {
        val alice = SoftwareTestKeyProvider()
        val relay = EphemeralRelayEngine()
        relay.registerConversationMembers("dm_priv", setOf("alice", "bob"))
        val now = 1_700_000_000_000L
        val blob = alice.encryptLocalField("Private", "v1|dm|msg_idor|dm_priv")

        // Eve tries to impersonate Alice
        val spoofed = relay.enqueue(
            RelayEnvelope("msg_idor", "dm_priv", "alice", "d1", setOf("bob"), blob, "TEXT", createdAtMs = now, expiresAtMs = now + 60_000L),
            authenticatedUserId = "eve",
            nowMs = now,
        )
        assertTrue(spoofed is RelayResult.Rejected)

        // Valid enqueue from Alice
        assertTrue(
            relay.enqueue(
                RelayEnvelope("msg_idor", "dm_priv", "alice", "d1", setOf("bob"), blob, "TEXT", createdAtMs = now, expiresAtMs = now + 60_000L),
                authenticatedUserId = "alice",
                nowMs = now,
            ) is RelayResult.Success
        )

        // Eve fetches nothing & cannot ACK
        assertTrue(relay.fetchPendingForUser("eve", nowMs = now).isEmpty())
        assertTrue(relay.acknowledgePersisted("msg_idor", "eve", localPersistenceConfirmed = true) is RelayResult.Rejected)
        assertEquals(1, relay.pendingCount())
    }

    @Test
    fun `duplicate messageId is handled idempotently`() {
        val alice = SoftwareTestKeyProvider()
        val relay = EphemeralRelayEngine()
        relay.registerConversationMembers("dm_dup", setOf("alice", "bob"))
        val now = 1_700_000_000_000L
        val blob = alice.encryptLocalField("Retry safe", "v1|dm|msg_dup|dm_dup")
        val env = RelayEnvelope("msg_dup", "dm_dup", "alice", "d1", setOf("bob"), blob, "TEXT", createdAtMs = now, expiresAtMs = now + 60_000L)

        relay.enqueue(env, "alice", now)
        relay.enqueue(env, "alice", now + 500)
        assertEquals(1, relay.pendingCount())
    }

    @Test
    fun `client side media encryption verifies integrity and rejects tampered bytes`() {
        val alice = SoftwareTestKeyProvider()
        val bob = SoftwareTestKeyProvider()
        val senderWrap = alice.deriveSharedKey(bob.exportIdentityPublicKeyB64(), "wrap|bob")
        val recipientWrap = bob.deriveSharedKey(alice.exportIdentityPublicKeyB64(), "wrap|bob")

        val fakePhoto = "JPEG_BINARY_CONTENT_SECRET_PHOTO".toByteArray()
        val bundle = MediaEncryptor.encryptMediaBytes(
            rawBytes = fakePhoto,
            mimeType = "image/jpeg",
            senderId = "alice",
            senderWrapKey = alice.getOrCreateDatabaseKey(),
            recipientWrapKeys = mapOf("bob" to senderWrap),
        )

        // Recipient decrypts cleanly
        val decrypted = MediaEncryptor.decryptMediaBytes(bundle, bundle.wrappedContentKeysByRecipient["bob"]!!, recipientWrap)
        assertArrayEquals(fakePhoto, decrypted)

        // Tampered ciphertext fails SHA-256 integrity check
        val rawCt = SafeBase64.decode(bundle.encryptedBlob.ciphertextB64)
        rawCt[0] = (rawCt[0].toInt() xor 0xFF).toByte()
        val tampered = bundle.copy(encryptedBlob = bundle.encryptedBlob.copy(ciphertextB64 = SafeBase64.encode(rawCt)))
        var failed = false
        try {
            MediaEncryptor.decryptMediaBytes(tampered, bundle.wrappedContentKeysByRecipient["bob"]!!, recipientWrap)
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `recovery key encrypts and decrypts backup vault and rejects wrong key`() {
        val key = RecoveryKeyManager.generateRecoveryKey()
        val wrongKey = RecoveryKeyManager.generateRecoveryKey()
        val payload = """{"userId":"usr_1","username":"alex.r"}"""

        val vault = RecoveryKeyManager.encryptBackupVault(key, payload)
        assertFalse(vault.encryptedBlob.ciphertextB64.contains("alex.r"))
        assertEquals(payload, RecoveryKeyManager.decryptBackupVault(key, vault))

        var failed = false
        try {
            RecoveryKeyManager.decryptBackupVault(wrongKey, vault)
        } catch (_: AEADBadTagException) {
            failed = true
        }
        assertTrue(failed)
    }
}
