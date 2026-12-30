package com.example.data

import com.example.crypto.EncryptedBlob

data class UserProfileUi(
    val userId: String,
    val username: String,
    val bio: String,
    val role: String,
    val publicKeyB64: String,
    val fingerprint: String,
    val isVerified: Boolean,
    val isCurrentUser: Boolean,
    val avatarDrawableKey: String,
    val joinedAtMs: Long,
)

data class InvitationUi(
    val inviteId: String,
    val tokenPreview: String,
    val rawToken: String,
    val expiresAtMs: Long,
    val usedByUserId: String?,
    val isRevoked: Boolean,
    val createdAtMs: Long,
) {
    fun statusLabel(nowMs: Long): String = when {
        isRevoked -> "Revoked"
        usedByUserId != null -> "Used"
        expiresAtMs <= nowMs -> "Expired"
        else -> "Active"
    }
}

data class DeviceUi(
    val deviceId: String,
    val userId: String,
    val deviceName: String,
    val platform: String,
    val publicKeyFingerprint: String,
    val isCurrentDevice: Boolean,
    val isRevoked: Boolean,
    val lastActiveMs: Long,
)

data class FriendRequestUi(
    val requestId: String,
    val fromUserId: String,
    val fromUsername: String,
    val fromFingerprint: String,
    val note: String,
    val createdAtMs: Long,
)

data class CommentUi(
    val commentId: String,
    val postId: String,
    val authorUserId: String,
    val authorUsername: String,
    val body: String,
    val createdAtMs: Long,
)

data class PostUi(
    val postId: String,
    val authorUserId: String,
    val authorUsername: String,
    val authorVerified: Boolean,
    val caption: String,
    val mediaType: String,
    val mediaRef: String?,
    val mediaSha256Hex: String?,
    val likesCount: Int,
    val likedByMe: Boolean,
    val comments: List<CommentUi>,
    val createdAtMs: Long,
)

data class StoryUi(
    val storyId: String,
    val authorUserId: String,
    val authorUsername: String,
    val caption: String,
    val mediaRef: String?,
    val isViewed: Boolean,
    val createdAtMs: Long,
    val expiresAtMs: Long,
)

data class ChatMessageUi(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val senderUsername: String,
    val isFromMe: Boolean,
    val body: String,
    val messageType: String,
    val mediaRef: String?,
    val mediaSha256Hex: String?,
    val durationSec: Int,
    val relayStatus: String,
    val createdAtMs: Long,
    val localRawCiphertextPreview: String,
)

data class ConversationUi(
    val conversationId: String,
    val title: String,
    val isGroup: Boolean,
    val memberUserIds: List<String>,
    val mlsEpoch: Int,
    val unreadCount: Int,
    val lastMessagePreview: String,
    val lastMessageStatus: String,
    val updatedAtMs: Long,
)

data class LocalDbInspectorRow(
    val messageId: String,
    val ciphertextPreview: String,
    val ivPreview: String,
    val aad: String,
)

fun EncryptedBlob.preview(): String = ciphertextB64.take(28) + if (ciphertextB64.length > 28) "…" else ""
