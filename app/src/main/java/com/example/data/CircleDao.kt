package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CircleDao {
    // Users
    @Query("SELECT * FROM users ORDER BY isCurrentUser DESC, username ASC")
    fun observeUsers(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE isCurrentUser = 1 LIMIT 1")
    suspend fun getCurrentUser(): UserEntity?

    @Query("SELECT * FROM users WHERE userId = :userId LIMIT 1")
    suspend fun getUserById(userId: String): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: UserEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsers(users: List<UserEntity>)

    @Query("UPDATE users SET isVerified = :verified WHERE userId = :userId")
    suspend fun setUserVerified(userId: String, verified: Boolean)

    @Query("UPDATE users SET isCurrentUser = 0")
    suspend fun clearCurrentUserFlags()

    @Query("DELETE FROM users WHERE (userId IN ('usr_maya','usr_kai','usr_elena','usr_sora') OR username IN ('maya.k','kai.dev','elena.m','sora.t')) AND isCurrentUser = 0")
    suspend fun purgeLegacyUsers()

    @Query("DELETE FROM devices WHERE deviceId = 'dev_tablet_sec'")
    suspend fun purgeLegacyDevices()

    @Query("DELETE FROM invitations WHERE inviteId = 'inv_welcome'")
    suspend fun purgeLegacyInvitations()

    @Query("DELETE FROM friend_requests WHERE requestId = 'req_sora' OR fromUserId = 'usr_sora' OR fromUsername = 'sora.t'")
    suspend fun purgeLegacyFriendRequests()

    @Query("DELETE FROM stories WHERE storyId IN ('sty_1','sty_2') OR authorUserId IN ('usr_maya','usr_kai','usr_elena')")
    suspend fun purgeLegacyStories()

    @Query("DELETE FROM comments WHERE commentId = 'cmt_1' OR postId IN ('pst_1','pst_2')")
    suspend fun purgeLegacyComments()

    @Query("DELETE FROM posts WHERE postId IN ('pst_1','pst_2') OR authorUserId IN ('usr_maya','usr_kai','usr_elena')")
    suspend fun purgeLegacyPosts()

    @Query("DELETE FROM local_messages WHERE messageId IN ('msg_seed_1','msg_seed_2','msg_seed_3') OR conversationId IN ('conv_dm_usr_maya','conv_grp_weekend')")
    suspend fun purgeLegacyMessages()

    @Query("DELETE FROM conversations WHERE conversationId IN ('conv_dm_usr_maya','conv_grp_weekend') OR title IN ('maya.k','Late Night Studio')")
    suspend fun purgeLegacyConversations()

    // Invitations
    @Query("SELECT * FROM invitations ORDER BY createdAtMs DESC")
    fun observeInvitations(): Flow<List<InvitationEntity>>

    @Query("SELECT * FROM invitations WHERE tokenHashHex = :hashHex LIMIT 1")
    suspend fun findInvitationByHash(hashHex: String): InvitationEntity?

    @Query("SELECT * FROM invitations WHERE inviteId = :inviteId LIMIT 1")
    suspend fun getInvitationById(inviteId: String): InvitationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInvitation(invite: InvitationEntity)

    @Query("UPDATE invitations SET isRevoked = 1 WHERE inviteId = :inviteId")
    suspend fun revokeInvitation(inviteId: String)

    // Devices
    @Query("SELECT * FROM devices ORDER BY isCurrentDevice DESC, lastActiveMs DESC")
    fun observeDevices(): Flow<List<DeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: DeviceEntity)

    @Query("UPDATE devices SET isRevoked = 1 WHERE deviceId = :deviceId AND isCurrentDevice = 0")
    suspend fun revokeDevice(deviceId: String)

    // Friend Requests
    @Query("SELECT * FROM friend_requests WHERE status = 'PENDING' ORDER BY createdAtMs DESC")
    fun observePendingFriendRequests(): Flow<List<FriendRequestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFriendRequest(request: FriendRequestEntity)

    @Query("UPDATE friend_requests SET status = :status WHERE requestId = :requestId")
    suspend fun updateFriendRequestStatus(requestId: String, status: String)

    // Posts
    @Query("SELECT * FROM posts ORDER BY createdAtMs DESC")
    fun observePosts(): Flow<List<PostEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPost(post: PostEntity)

    @Query("UPDATE posts SET likedByMe = :liked, likesCount = :likesCount WHERE postId = :postId")
    suspend fun updatePostLike(postId: String, liked: Boolean, likesCount: Int)

    @Query("DELETE FROM posts WHERE postId = :postId")
    suspend fun deletePost(postId: String)

    // Comments
    @Query("SELECT * FROM comments ORDER BY createdAtMs ASC")
    fun observeComments(): Flow<List<CommentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComment(comment: CommentEntity)

    // Stories (24h expiring)
    @Query("SELECT * FROM stories WHERE expiresAtMs > :nowMs ORDER BY createdAtMs DESC")
    fun observeActiveStories(nowMs: Long): Flow<List<StoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStory(story: StoryEntity)

    @Query("UPDATE stories SET isViewed = 1 WHERE storyId = :storyId")
    suspend fun markStoryViewed(storyId: String)

    @Query("DELETE FROM stories WHERE expiresAtMs <= :nowMs")
    suspend fun purgeExpiredStories(nowMs: Long)

    // Conversations & Local Messages
    @Query("SELECT * FROM conversations ORDER BY updatedAtMs DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE conversationId = :conversationId LIMIT 1")
    suspend fun getConversationById(conversationId: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE conversationId = :conversationId")
    suspend fun clearConversationUnread(conversationId: String)

    @Query("UPDATE conversations SET updatedAtMs = :updatedAtMs, unreadCount = unreadCount + :delta WHERE conversationId = :conversationId")
    suspend fun touchConversation(conversationId: String, updatedAtMs: Long, delta: Int)

    @Query("SELECT * FROM local_messages ORDER BY createdAtMs ASC")
    fun observeAllMessages(): Flow<List<LocalMessageEntity>>

    @Query("SELECT * FROM local_messages WHERE conversationId = :conversationId ORDER BY createdAtMs ASC")
    fun observeMessagesForConversation(conversationId: String): Flow<List<LocalMessageEntity>>

    @Query("SELECT * FROM local_messages")
    suspend fun getAllMessagesSnapshot(): List<LocalMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: LocalMessageEntity)

    @Query("UPDATE local_messages SET relayStatus = :status WHERE messageId = :messageId")
    suspend fun updateMessageRelayStatus(messageId: String, status: String)

    @Query("DELETE FROM local_messages WHERE conversationId = :conversationId")
    suspend fun deleteMessagesInConversation(conversationId: String)

    // Recovery Metadata
    @Query("SELECT * FROM recovery_metadata WHERE id = 'primary_vault' LIMIT 1")
    fun observeRecoveryMetadata(): Flow<RecoveryMetadataEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveryMetadata(metadata: RecoveryMetadataEntity)

    // Full Local Wipe
    @Query("DELETE FROM local_messages")
    suspend fun wipeMessages()

    @Query("DELETE FROM conversations")
    suspend fun wipeConversations()

    @Query("DELETE FROM posts")
    suspend fun wipePosts()

    @Query("DELETE FROM comments")
    suspend fun wipeComments()

    @Query("DELETE FROM stories")
    suspend fun wipeStories()

    @Query("DELETE FROM invitations")
    suspend fun wipeInvitations()

    @Query("DELETE FROM friend_requests")
    suspend fun wipeFriendRequests()

    @Query("DELETE FROM devices")
    suspend fun wipeDevices()

    @Query("DELETE FROM users")
    suspend fun wipeUsers()

    @Query("DELETE FROM recovery_metadata")
    suspend fun wipeRecoveryMetadata()
}
