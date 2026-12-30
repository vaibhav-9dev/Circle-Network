package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val bioCiphertextB64: String,
    val bioIvB64: String,
    val bioAad: String,
    val role: String, // "OWNER" | "MEMBER"
    val publicKeyB64: String,
    val fingerprint: String,
    val isVerified: Boolean,
    val isCurrentUser: Boolean,
    val avatarDrawableKey: String,
    val joinedAtMs: Long,
)

@Entity(tableName = "invitations")
data class InvitationEntity(
    @PrimaryKey val inviteId: String,
    val tokenHashHex: String,
    val tokenPreview: String, // Only prefix shown in list after generation
    val rawTokenEncryptedB64: String,
    val rawTokenIvB64: String,
    val rawTokenAad: String,
    val createdByUserId: String,
    val expiresAtMs: Long,
    val usedByUserId: String? = null,
    val isRevoked: Boolean = false,
    val createdAtMs: Long,
)

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val deviceId: String,
    val userId: String,
    val deviceName: String,
    val platform: String,
    val publicKeyFingerprint: String,
    val isCurrentDevice: Boolean,
    val isRevoked: Boolean = false,
    val lastActiveMs: Long,
)

@Entity(tableName = "friend_requests")
data class FriendRequestEntity(
    @PrimaryKey val requestId: String,
    val fromUserId: String,
    val fromUsername: String,
    val fromFingerprint: String,
    val noteCiphertextB64: String,
    val noteIvB64: String,
    val noteAad: String,
    val status: String, // "PENDING" | "ACCEPTED" | "DECLINED"
    val createdAtMs: Long,
)

@Entity(tableName = "posts")
data class PostEntity(
    @PrimaryKey val postId: String,
    val authorUserId: String,
    val captionCiphertextB64: String,
    val captionIvB64: String,
    val captionAad: String,
    val mediaType: String, // "NONE" | "PHOTO_DRAWABLE" | "PHOTO_FILE" | "VIDEO"
    val mediaRef: String? = null,
    val mediaSha256Hex: String? = null,
    val likesCount: Int = 0,
    val likedByMe: Boolean = false,
    val createdAtMs: Long,
)

@Entity(tableName = "comments")
data class CommentEntity(
    @PrimaryKey val commentId: String,
    val postId: String,
    val authorUserId: String,
    val bodyCiphertextB64: String,
    val bodyIvB64: String,
    val bodyAad: String,
    val createdAtMs: Long,
)

@Entity(tableName = "stories")
data class StoryEntity(
    @PrimaryKey val storyId: String,
    val authorUserId: String,
    val captionCiphertextB64: String,
    val captionIvB64: String,
    val captionAad: String,
    val mediaRef: String? = null,
    val isViewed: Boolean = false,
    val createdAtMs: Long,
    val expiresAtMs: Long,
)

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    val title: String,
    val isGroup: Boolean,
    val memberUserIdsCsv: String,
    val mlsEpoch: Int = 1,
    val unreadCount: Int = 0,
    val updatedAtMs: Long,
)

@Entity(tableName = "local_messages")
data class LocalMessageEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val senderId: String,
    val bodyCiphertextB64: String,
    val bodyIvB64: String,
    val bodyAad: String,
    val messageType: String, // "TEXT" | "PHOTO_FILE" | "VOICE_NOTE"
    val mediaRef: String? = null,
    val mediaSha256Hex: String? = null,
    val durationSec: Int = 0,
    val relayStatus: String, // "QUEUED_RELAY" | "DELIVERED_ACKED" | "FAILED"
    val createdAtMs: Long,
)

@Entity(tableName = "recovery_metadata")
data class RecoveryMetadataEntity(
    @PrimaryKey val id: String = "primary_vault",
    val encryptedVaultJson: String,
    val keyFingerprint: String,
    val createdAtMs: Long,
)
