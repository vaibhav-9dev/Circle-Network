package com.example.crypto

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Privacy-preserving structured audit log entry.
 * Structurally incapable of holding plaintext message bodies, post captions, or private keys.
 */
data class AuditLogEntry(
    val id: String,
    val eventType: String,
    val actorHashPrefix: String,
    val targetId: String,
    val payloadBytes: Int,
    val outcome: String,
    val timestampMs: Long,
)

class PrivacySafeAuditLogger {
    private val entries = CopyOnWriteArrayList<AuditLogEntry>()

    fun log(
        eventType: String,
        actorId: String,
        targetId: String,
        payloadBytes: Int = 0,
        outcome: String = "OK",
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val actorHash = HkdfSha256.sha256Hex(actorId.toByteArray(Charsets.UTF_8)).take(10)
        val entry = AuditLogEntry(
            id = "aud_${timestampMs}_${entries.size + 1}",
            eventType = sanitizeToken(eventType),
            actorHashPrefix = actorHash,
            targetId = sanitizeToken(targetId),
            payloadBytes = payloadBytes.coerceAtLeast(0),
            outcome = sanitizeToken(outcome),
            timestampMs = timestampMs,
        )
        entries.add(entry)
        if (entries.size > 200) {
            entries.removeAt(0)
        }
    }

    fun getRecentEntries(): List<AuditLogEntry> = entries.toList().asReversed()

    fun exportAllText(): String =
        entries.joinToString("\n") {
            "${it.timestampMs}|${it.eventType}|actor=${it.actorHashPrefix}|target=${it.targetId}|bytes=${it.payloadBytes}|${it.outcome}"
        }

    fun clear() {
        entries.clear()
    }

    private fun sanitizeToken(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_.:-]"), "").take(48)
}
