package com.example.relay

import com.example.crypto.EncryptedBlob
import com.example.crypto.PrivacySafeAuditLogger

/**
 * Ephemeral encrypted message envelope held temporarily on the relay until:
 * 1) The authorized recipient persists the decrypted message into their encrypted local SQLite DB
 *    and sends an explicit delivery ACK, OR
 * 2) The strict TTL expires (default 7 days).
 */
data class RelayEnvelope(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val senderDeviceId: String,
    val recipientUserIds: Set<String>,
    val encryptedPayload: EncryptedBlob,
    val messageType: String,
    val mediaId: String? = null,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val ackedByUserIds: Set<String> = emptySet(),
    val deliveryAttempts: Int = 0,
    val lastAttemptMs: Long? = null,
)

/**
 * Generic notification payload — strictly zero plaintext content, zero sender names if disabled.
 */
data class GenericPushNotification(
    val notificationId: String,
    val recipientUserId: String,
    val title: String = "Circle",
    val body: String = "You have a new private message.",
    val createdAtMs: Long,
)

sealed interface RelayResult<out T> {
    data class Success<T>(val data: T) : RelayResult<T>
    data class Rejected(val reason: String) : RelayResult<Nothing>
}

/**
 * Reference in-process implementation of the Render Ephemeral Message Relay contract.
 *
 * Guarantees enforced:
 * - Zero permanent server-side message history.
 * - Accepts ciphertext only; holds zero private keys.
 * - Strict authorization checks on enqueue, fetch, and ACK (prevents IDOR).
 * - Idempotent handling of duplicate message IDs.
 * - Deletion ONLY after explicit recipient persistence ACK.
 * - Automatic TTL cleanup (default max 7 days).
 * - Generic plaintext-free push notifications.
 * - Zero plaintext in audit logs.
 */
class EphemeralRelayEngine(
    val auditLogger: PrivacySafeAuditLogger = PrivacySafeAuditLogger(),
    val maxTtlMs: Long = DEFAULT_MAX_TTL_MS,
) {
    private val queue = LinkedHashMap<String, RelayEnvelope>()
    private val seenMessageIds = LinkedHashMap<String, Long>()
    private val memberDirectory = mutableMapOf<String, MutableSet<String>>() // conversationId -> userIds
    private val genericNotifications = mutableListOf<GenericPushNotification>()
    private val lock = Any()

    companion object {
        const val DEFAULT_MAX_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
        const val GENERIC_PUSH_BODY = "You have a new private message."
    }

    fun registerConversationMembers(conversationId: String, memberUserIds: Set<String>) {
        synchronized(lock) {
            memberDirectory[conversationId] = memberUserIds.toMutableSet()
        }
    }

    /**
     * Enqueues ciphertext temporarily for authorized recipients.
     * Returns duplicate-safe success if messageId was already accepted (idempotency).
     */
    fun enqueue(
        envelope: RelayEnvelope,
        authenticatedUserId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): RelayResult<RelayEnvelope> = synchronized(lock) {
        purgeExpiredLocked(nowMs)

        if (authenticatedUserId != envelope.senderId) {
            auditLogger.log("RELAY_ENQUEUE", authenticatedUserId, envelope.messageId, outcome = "FORBIDDEN_IMPERSONATION", timestampMs = nowMs)
            return RelayResult.Rejected("Authenticated caller does not match senderId")
        }

        val members = memberDirectory[envelope.conversationId]
            ?: return RelayResult.Rejected("Conversation not found")

        if (!members.contains(authenticatedUserId)) {
            auditLogger.log("RELAY_ENQUEUE", authenticatedUserId, envelope.messageId, outcome = "FORBIDDEN_NOT_MEMBER", timestampMs = nowMs)
            return RelayResult.Rejected("Sender is not an authorized conversation member")
        }

        val unauthorizedRecipients = envelope.recipientUserIds - members
        if (unauthorizedRecipients.isNotEmpty()) {
            auditLogger.log("RELAY_ENQUEUE", authenticatedUserId, envelope.messageId, outcome = "FORBIDDEN_RECIPIENT", timestampMs = nowMs)
            return RelayResult.Rejected("One or more recipients are not conversation members")
        }

        if (seenMessageIds.containsKey(envelope.messageId)) {
            auditLogger.log("RELAY_ENQUEUE_DUP", authenticatedUserId, envelope.messageId, outcome = "IDEMPOTENT_IGNORED", timestampMs = nowMs)
            val existing = queue[envelope.messageId] ?: envelope
            return RelayResult.Success(existing)
        }

        val boundedExpiry = minOf(envelope.expiresAtMs, nowMs + maxTtlMs)
        val boundedEnvelope = envelope.copy(
            createdAtMs = nowMs,
            expiresAtMs = boundedExpiry,
        )
        queue[boundedEnvelope.messageId] = boundedEnvelope
        seenMessageIds[boundedEnvelope.messageId] = nowMs

        // Queue strictly generic notifications without plaintext message content.
        boundedEnvelope.recipientUserIds
            .filter { it != authenticatedUserId }
            .forEach { recipient ->
                genericNotifications.add(
                    GenericPushNotification(
                        notificationId = "ntf_${boundedEnvelope.messageId}_$recipient",
                        recipientUserId = recipient,
                        title = "Circle",
                        body = GENERIC_PUSH_BODY,
                        createdAtMs = nowMs,
                    )
                )
            }

        auditLogger.log(
            eventType = "RELAY_ENQUEUED",
            actorId = authenticatedUserId,
            targetId = boundedEnvelope.messageId,
            payloadBytes = boundedEnvelope.encryptedPayload.ciphertextB64.length,
            outcome = "QUEUED_TTL",
            timestampMs = nowMs,
        )
        RelayResult.Success(boundedEnvelope)
    }

    /**
     * Fetches pending encrypted envelopes for an authorized user.
     * NOTE: Reading/fetching does NOT delete the message from the relay!
     * Deletion only occurs after acknowledgePersisted() confirms local encrypted DB persistence.
     */
    fun fetchPendingForUser(
        authenticatedUserId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<RelayEnvelope> = synchronized(lock) {
        purgeExpiredLocked(nowMs)
        val pending = mutableListOf<RelayEnvelope>()
        for ((id, env) in queue.toList()) {
            val isAuthorizedMember = memberDirectory[env.conversationId]?.contains(authenticatedUserId) == true
            if (isAuthorizedMember &&
                env.recipientUserIds.contains(authenticatedUserId) &&
                !env.ackedByUserIds.contains(authenticatedUserId)
            ) {
                val updated = env.copy(
                    deliveryAttempts = env.deliveryAttempts + 1,
                    lastAttemptMs = nowMs,
                )
                queue[id] = updated
                pending.add(updated)
            }
        }
        auditLogger.log(
            eventType = "RELAY_FETCH",
            actorId = authenticatedUserId,
            targetId = "pending:${pending.size}",
            outcome = "DELIVERED_AWAITING_ACK",
            timestampMs = nowMs,
        )
        pending
    }

    /**
     * Explicit recipient persistence acknowledgement.
     * Removes the envelope from the temporary relay once all intended recipients ACK.
     */
    fun acknowledgePersisted(
        messageId: String,
        authenticatedUserId: String,
        localPersistenceConfirmed: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): RelayResult<Boolean> = synchronized(lock) {
        if (!localPersistenceConfirmed) {
            return RelayResult.Rejected("Cannot acknowledge before local encrypted SQLite persistence")
        }
        val env = queue[messageId] ?: return RelayResult.Success(false) // idempotent ACK
        val isAuthorized = memberDirectory[env.conversationId]?.contains(authenticatedUserId) == true &&
            env.recipientUserIds.contains(authenticatedUserId)
        if (!isAuthorized) {
            auditLogger.log("RELAY_ACK", authenticatedUserId, messageId, outcome = "FORBIDDEN", timestampMs = nowMs)
            return RelayResult.Rejected("Unauthorized ACK attempt")
        }

        val updatedAcks = env.ackedByUserIds + authenticatedUserId
        val allAcked = updatedAcks.containsAll(env.recipientUserIds)
        if (allAcked) {
            queue.remove(messageId)
            auditLogger.log(
                eventType = "RELAY_DELETED_AFTER_ACK",
                actorId = authenticatedUserId,
                targetId = messageId,
                outcome = "PURGED",
                timestampMs = nowMs,
            )
            return RelayResult.Success(true)
        } else {
            queue[messageId] = env.copy(ackedByUserIds = updatedAcks)
            auditLogger.log(
                eventType = "RELAY_PARTIAL_ACK",
                actorId = authenticatedUserId,
                targetId = messageId,
                outcome = "PARTIAL",
                timestampMs = nowMs,
            )
            return RelayResult.Success(false)
        }
    }

    /**
     * Purges all undelivered envelopes past their strict TTL.
     */
    fun purgeExpired(nowMs: Long = System.currentTimeMillis()): Int = synchronized(lock) {
        purgeExpiredLocked(nowMs)
    }

    private fun purgeExpiredLocked(nowMs: Long): Int {
        val expiredKeys = queue.values.filter { it.expiresAtMs <= nowMs }.map { it.messageId }
        expiredKeys.forEach { key ->
            queue.remove(key)
            auditLogger.log("RELAY_EXPIRED_PURGE", "system_cron", key, outcome = "EXPIRED_DELETED", timestampMs = nowMs)
        }
        return expiredKeys.size
    }

    /**
     * Admin / Inspector snapshot proving the relay stores only ephemeral ciphertext & minimal metadata.
     */
    fun inspectQueueSnapshotForAdmin(): List<RelayEnvelope> = synchronized(lock) {
        queue.values.toList()
    }

    fun getGenericNotificationsForUser(userId: String): List<GenericPushNotification> = synchronized(lock) {
        genericNotifications.filter { it.recipientUserId == userId }.asReversed()
    }

    fun pendingCount(): Int = synchronized(lock) { queue.size }

    fun clearAllForReset() = synchronized(lock) {
        queue.clear()
        seenMessageIds.clear()
        genericNotifications.clear()
    }
}
