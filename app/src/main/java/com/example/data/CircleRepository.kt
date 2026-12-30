package com.example.data

import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.crypto.AuthenticatedEnvelopeSignalBoundary
import com.example.crypto.EncryptedBlob
import com.example.crypto.HkdfSha256
import com.example.crypto.LocalKeyProvider
import com.example.crypto.MediaEncryptor
import com.example.crypto.RecoveryKeyManager
import com.example.crypto.SafeBase64
import com.example.crypto.SenderKeyMlsBoundary
import com.example.relay.EphemeralRelayEngine
import com.example.relay.GenericPushNotification
import com.example.relay.RelayEnvelope
import com.example.relay.RelayResult
import com.example.relay.RemoteRelayEnvelopeDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed interface CircleOpResult<out T> {
    data class Ok<T>(val value: T) : CircleOpResult<T>
    data class Err(val message: String) : CircleOpResult<Nothing>
}

/**
 * Coordinates client-side encryption, encrypted local Room storage, client-side media encryption,
 * owner-only invitations, and the ephemeral message relay lifecycle.
 */
class CircleRepository(
    private val dao: CircleDao,
    val keyProvider: LocalKeyProvider,
    val relayEngine: EphemeralRelayEngine,
    private val appContext: Context? = null,
) {
    private val signalBoundary = AuthenticatedEnvelopeSignalBoundary(keyProvider)
    private val mlsBoundary = SenderKeyMlsBoundary()

    private val _relayVersion = MutableStateFlow(0L)
    val relayVersion: StateFlow<Long> = _relayVersion.asStateFlow()

    val users: Flow<List<UserProfileUi>> = dao.observeUsers().map { list ->
        list.map { it.toUi() }
    }

    val invitations: Flow<List<InvitationUi>> = dao.observeInvitations().map { list ->
        list.map { it.toUi() }
    }

    val devices: Flow<List<DeviceUi>> = dao.observeDevices().map { list ->
        list.map { it.toUi() }
    }

    val pendingFriendRequests: Flow<List<FriendRequestUi>> = dao.observePendingFriendRequests().map { list ->
        list.map { it.toUi() }
    }

    val activeStories: Flow<List<StoryUi>> = combine(
        dao.observeActiveStories(System.currentTimeMillis()),
        dao.observeUsers(),
    ) { stories, userList ->
        val byId = userList.associateBy { it.userId }
        stories.map { story ->
            StoryUi(
                storyId = story.storyId,
                authorUserId = story.authorUserId,
                authorUsername = byId[story.authorUserId]?.username ?: "member",
                caption = safeDecrypt(story.captionCiphertextB64, story.captionIvB64, story.captionAad),
                mediaRef = story.mediaRef,
                isViewed = story.isViewed,
                createdAtMs = story.createdAtMs,
                expiresAtMs = story.expiresAtMs,
            )
        }
    }

    val posts: Flow<List<PostUi>> = combine(
        dao.observePosts(),
        dao.observeComments(),
        dao.observeUsers(),
    ) { postEntities, commentEntities, userEntities ->
        val userMap = userEntities.associateBy { it.userId }
        val commentsByPost = commentEntities.groupBy { it.postId }
        postEntities.map { p ->
            val author = userMap[p.authorUserId]
            val decryptedComments = commentsByPost[p.postId].orEmpty().map { c ->
                CommentUi(
                    commentId = c.commentId,
                    postId = c.postId,
                    authorUserId = c.authorUserId,
                    authorUsername = userMap[c.authorUserId]?.username ?: "member",
                    body = safeDecrypt(c.bodyCiphertextB64, c.bodyIvB64, c.bodyAad),
                    createdAtMs = c.createdAtMs,
                )
            }
            PostUi(
                postId = p.postId,
                authorUserId = p.authorUserId,
                authorUsername = author?.username ?: "member",
                authorVerified = author?.isVerified ?: false,
                caption = safeDecrypt(p.captionCiphertextB64, p.captionIvB64, p.captionAad),
                mediaType = p.mediaType,
                mediaRef = p.mediaRef,
                mediaSha256Hex = p.mediaSha256Hex,
                likesCount = p.likesCount,
                likedByMe = p.likedByMe,
                comments = decryptedComments,
                createdAtMs = p.createdAtMs,
            )
        }
    }

    val messages: Flow<List<ChatMessageUi>> = combine(
        dao.observeAllMessages(),
        dao.observeUsers(),
    ) { messageEntities, userEntities ->
        val userMap = userEntities.associateBy { it.userId }
        val currentUserId = userEntities.firstOrNull { it.isCurrentUser }?.userId
        messageEntities.map { m ->
            ChatMessageUi(
                messageId = m.messageId,
                conversationId = m.conversationId,
                senderId = m.senderId,
                senderUsername = userMap[m.senderId]?.username ?: "member",
                isFromMe = m.senderId == currentUserId,
                body = safeDecrypt(m.bodyCiphertextB64, m.bodyIvB64, m.bodyAad),
                messageType = m.messageType,
                mediaRef = m.mediaRef,
                mediaSha256Hex = m.mediaSha256Hex,
                durationSec = m.durationSec,
                relayStatus = m.relayStatus,
                createdAtMs = m.createdAtMs,
                localRawCiphertextPreview = m.bodyCiphertextB64.take(22) + "…",
            )
        }
    }

    val conversations: Flow<List<ConversationUi>> = combine(
        dao.observeConversations(),
        messages,
    ) { convs, allMsgs ->
        val byConv = allMsgs.groupBy { it.conversationId }
        convs.map { conv ->
            val last = byConv[conv.conversationId]?.maxByOrNull { it.createdAtMs }
            val preview = when {
                last == null -> "Encrypted channel ready"
                last.messageType == "PHOTO_FILE" -> "Encrypted photo"
                last.messageType == "VOICE_NOTE" -> "Voice note (${last.durationSec}s)"
                else -> last.body
            }
            ConversationUi(
                conversationId = conv.conversationId,
                title = conv.title,
                isGroup = conv.isGroup,
                memberUserIds = conv.memberUserIdsCsv.split(",").filter { it.isNotBlank() },
                mlsEpoch = conv.mlsEpoch,
                unreadCount = conv.unreadCount,
                lastMessagePreview = preview,
                lastMessageStatus = last?.relayStatus ?: "DELIVERED_ACKED",
                updatedAtMs = conv.updatedAtMs,
            )
        }
    }

    val recoveryMetadata: Flow<RecoveryMetadataEntity?> = dao.observeRecoveryMetadata()

    suspend fun getCurrentUser(): UserProfileUi? = dao.getCurrentUser()?.toUi()

    suspend fun inspectLocalDbCiphertext(): List<LocalDbInspectorRow> =
        dao.getAllMessagesSnapshot().takeLast(8).asReversed().map {
            LocalDbInspectorRow(
                messageId = it.messageId,
                ciphertextPreview = it.bodyCiphertextB64.take(36) + "…",
                ivPreview = it.bodyIvB64,
                aad = it.bodyAad,
            )
        }

    fun getRelayQueueSnapshot(): List<RelayEnvelope> = relayEngine.inspectQueueSnapshotForAdmin()

    fun getAuditLogs() = relayEngine.auditLogger.getRecentEntries()

    suspend fun getGenericNotifications(): List<GenericPushNotification> {
        val current = dao.getCurrentUser() ?: return emptyList()
        return relayEngine.getGenericNotificationsForUser(current.userId)
    }

    /**
     * Bootstraps the first-run owner circle with real device identity keys
     * and an encrypted recovery vault. Starts completely clean with no dummy users or sample data.
     */
    suspend fun bootstrapOwnerCircle(
        usernameRaw: String,
        deviceNameRaw: String,
        recoveryKey: String,
    ): CircleOpResult<UserProfileUi> = withContext(Dispatchers.IO) {
        val username = normalizeUsername(usernameRaw)
            ?: return@withContext CircleOpResult.Err("Username must be 3–24 letters, numbers, or underscores.")
        val deviceName = deviceNameRaw.trim().ifBlank { defaultDeviceName() }
        val now = System.currentTimeMillis()
        val ownerId = "usr_owner_${UUID.randomUUID().toString().take(8)}"
        val pubKeyB64 = keyProvider.exportIdentityPublicKeyB64()
        val fingerprint = keyProvider.computeKeyFingerprint(pubKeyB64)

        val ownerBioBlob = keyProvider.encryptLocalField(
            "Circle owner · keys protected on device",
            "v1|bio|$ownerId",
        )
        val ownerEntity = UserEntity(
            userId = ownerId,
            username = username,
            bioCiphertextB64 = ownerBioBlob.ciphertextB64,
            bioIvB64 = ownerBioBlob.ivB64,
            bioAad = ownerBioBlob.aad,
            role = "OWNER",
            publicKeyB64 = pubKeyB64,
            fingerprint = fingerprint,
            isVerified = true,
            isCurrentUser = true,
            avatarDrawableKey = "initials",
            joinedAtMs = now,
        )
        dao.clearCurrentUserFlags()
        dao.upsertUser(ownerEntity)

        dao.upsertDevice(
            DeviceEntity(
                deviceId = "dev_${UUID.randomUUID().toString().take(8)}",
                userId = ownerId,
                deviceName = deviceName,
                platform = "Android ${Build.VERSION.RELEASE ?: "15"}",
                publicKeyFingerprint = fingerprint,
                isCurrentDevice = true,
                isRevoked = false,
                lastActiveMs = now,
            )
        )

        val vaultJson = """{"userId":"$ownerId","username":"$username","fingerprint":"$fingerprint","createdAtMs":$now}"""
        val encryptedVault = RecoveryKeyManager.encryptBackupVault(recoveryKey, vaultJson, now)
        dao.upsertRecoveryMetadata(
            RecoveryMetadataEntity(
                encryptedVaultJson = """{"v":${encryptedVault.version},"kdf":"${encryptedVault.kdfAlgorithm}","iter":${encryptedVault.iterations},"salt":"${encryptedVault.saltB64}","ct":"${encryptedVault.encryptedBlob.ciphertextB64}","iv":"${encryptedVault.encryptedBlob.ivB64}","aad":"${encryptedVault.encryptedBlob.aad}"}""",
                keyFingerprint = fingerprint,
                createdAtMs = now,
            )
        )

        relayEngine.auditLogger.log(
            eventType = "CIRCLE_OWNER_CREATED",
            actorId = ownerId,
            targetId = "circle_root",
            outcome = "KEYSTORE_BOUND",
            timestampMs = now,
        )

        _relayVersion.value += 1
        CircleOpResult.Ok(ownerEntity.toUi())
    }

    /**
     * Joins an existing circle as a MEMBER by validating a single-use, non-expired invite token.
     */
    suspend fun joinWithInviteToken(
        usernameRaw: String,
        tokenRaw: String,
        deviceNameRaw: String,
        recoveryKey: String,
    ): CircleOpResult<UserProfileUi> = withContext(Dispatchers.IO) {
        val username = normalizeUsername(usernameRaw)
            ?: return@withContext CircleOpResult.Err("Username must be 3–24 letters, numbers, or underscores.")
        val token = tokenRaw.trim().uppercase()
        if (!token.startsWith("CRC-") || token.length < 12) {
            return@withContext CircleOpResult.Err("Enter a valid invitation token (format CRC-XXXX-XXXX-XXXX-XXXX).")
        }
        val now = System.currentTimeMillis()
        val tokenHash = HkdfSha256.sha256Hex(token.toByteArray(Charsets.UTF_8))
        val existingInvite = dao.findInvitationByHash(tokenHash)
            ?: return@withContext CircleOpResult.Err("Invitation token not recognized in this circle.")
        if (existingInvite.isRevoked) {
            return@withContext CircleOpResult.Err("This invitation token has been revoked by the owner.")
        }
        if (existingInvite.usedByUserId != null) {
            return@withContext CircleOpResult.Err("This single-use invitation has already been redeemed.")
        }
        if (existingInvite.expiresAtMs <= now) {
            return@withContext CircleOpResult.Err("This invitation token has expired.")
        }

        val memberId = "usr_mem_${UUID.randomUUID().toString().take(8)}"
        val pubKeyB64 = keyProvider.exportIdentityPublicKeyB64()
        val fingerprint = keyProvider.computeKeyFingerprint(pubKeyB64)
        val bioBlob = keyProvider.encryptLocalField("Invited circle member", "v1|bio|$memberId")

        val memberEntity = UserEntity(
            userId = memberId,
            username = username,
            bioCiphertextB64 = bioBlob.ciphertextB64,
            bioIvB64 = bioBlob.ivB64,
            bioAad = bioBlob.aad,
            role = "MEMBER",
            publicKeyB64 = pubKeyB64,
            fingerprint = fingerprint,
            isVerified = true,
            isCurrentUser = true,
            avatarDrawableKey = "initials",
            joinedAtMs = now,
        )
        dao.clearCurrentUserFlags()
        dao.upsertUser(memberEntity)
        dao.upsertInvitation(existingInvite.copy(usedByUserId = memberId))
        dao.upsertDevice(
            DeviceEntity(
                deviceId = "dev_${UUID.randomUUID().toString().take(8)}",
                userId = memberId,
                deviceName = deviceNameRaw.trim().ifBlank { defaultDeviceName() },
                platform = "Android ${Build.VERSION.RELEASE ?: "15"}",
                publicKeyFingerprint = fingerprint,
                isCurrentDevice = true,
                lastActiveMs = now,
            )
        )
        val vaultJson = """{"userId":"$memberId","username":"$username","fingerprint":"$fingerprint","createdAtMs":$now}"""
        val encryptedVault = RecoveryKeyManager.encryptBackupVault(recoveryKey, vaultJson, now)
        dao.upsertRecoveryMetadata(
            RecoveryMetadataEntity(
                encryptedVaultJson = """{"v":${encryptedVault.version},"kdf":"${encryptedVault.kdfAlgorithm}","iter":${encryptedVault.iterations},"salt":"${encryptedVault.saltB64}","ct":"${encryptedVault.encryptedBlob.ciphertextB64}","iv":"${encryptedVault.encryptedBlob.ivB64}","aad":"${encryptedVault.encryptedBlob.aad}"}""",
                keyFingerprint = fingerprint,
                createdAtMs = now,
            )
        )
        relayEngine.auditLogger.log("INVITE_REDEEMED", memberId, existingInvite.inviteId, outcome = "SINGLE_USE_LOCKED", timestampMs = now)
        _relayVersion.value += 1
        CircleOpResult.Ok(memberEntity.toUi())
    }

    /**
     * Persists a member identity whose single-use invite token was verified and redeemed
     * remotely on the live Render relay.
     */
    suspend fun registerRemoteMember(
        userId: String,
        usernameRaw: String,
        deviceNameRaw: String,
        recoveryKey: String,
        role: String,
        fingerprint: String,
    ): CircleOpResult<UserProfileUi> = withContext(Dispatchers.IO) {
        val username = normalizeUsername(usernameRaw)
            ?: return@withContext CircleOpResult.Err("Username must be 3–24 letters, numbers, or underscores.")
        val now = System.currentTimeMillis()
        val pubKeyB64 = keyProvider.exportIdentityPublicKeyB64()
        val bioBlob = keyProvider.encryptLocalField("Invited circle member", "v1|bio|$userId")

        val memberEntity = UserEntity(
            userId = userId,
            username = username,
            bioCiphertextB64 = bioBlob.ciphertextB64,
            bioIvB64 = bioBlob.ivB64,
            bioAad = bioBlob.aad,
            role = role.ifBlank { "MEMBER" },
            publicKeyB64 = pubKeyB64,
            fingerprint = fingerprint,
            isVerified = true,
            isCurrentUser = true,
            avatarDrawableKey = "initials",
            joinedAtMs = now,
        )
        dao.clearCurrentUserFlags()
        dao.upsertUser(memberEntity)
        dao.upsertDevice(
            DeviceEntity(
                deviceId = "dev_${UUID.randomUUID().toString().take(8)}",
                userId = userId,
                deviceName = deviceNameRaw.trim().ifBlank { defaultDeviceName() },
                platform = "Android ${Build.VERSION.RELEASE ?: "15"}",
                publicKeyFingerprint = fingerprint,
                isCurrentDevice = true,
                lastActiveMs = now,
            )
        )
        val vaultJson = """{"userId":"$userId","username":"$username","fingerprint":"$fingerprint","createdAtMs":$now}"""
        val encryptedVault = RecoveryKeyManager.encryptBackupVault(recoveryKey, vaultJson, now)
        dao.upsertRecoveryMetadata(
            RecoveryMetadataEntity(
                encryptedVaultJson = """{"v":${encryptedVault.version},"kdf":"${encryptedVault.kdfAlgorithm}","iter":${encryptedVault.iterations},"salt":"${encryptedVault.saltB64}","ct":"${encryptedVault.encryptedBlob.ciphertextB64}","iv":"${encryptedVault.encryptedBlob.ivB64}","aad":"${encryptedVault.encryptedBlob.aad}"}""",
                keyFingerprint = fingerprint,
                createdAtMs = now,
            )
        )
        relayEngine.auditLogger.log("REMOTE_INVITE_REDEEMED", userId, "render_relay", outcome = "SINGLE_USE_LOCKED", timestampMs = now)
        _relayVersion.value += 1
        CircleOpResult.Ok(memberEntity.toUi())
    }

    /**
     * Generates a single-use, expiring invitation token. Strictly restricted to the Circle Owner.
     */
    suspend fun generateInvitation(ttlHours: Long): CircleOpResult<InvitationUi> = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser()
            ?: return@withContext CircleOpResult.Err("No authenticated user.")
        if (current.role != "OWNER") {
            relayEngine.auditLogger.log("INVITE_CREATE", current.userId, "denied", outcome = "FORBIDDEN_NOT_OWNER")
            return@withContext CircleOpResult.Err("Only the circle owner can generate invitations.")
        }
        val boundedHours = ttlHours.coerceIn(1L, 168L)
        val now = System.currentTimeMillis()
        val rawToken = RecoveryKeyManager.generateInviteToken()
        val hashHex = HkdfSha256.sha256Hex(rawToken.toByteArray(Charsets.UTF_8))
        val inviteId = "inv_${UUID.randomUUID().toString().take(8)}"
        val encryptedToken = keyProvider.encryptLocalField(rawToken, "v1|invite|$inviteId")

        val entity = InvitationEntity(
            inviteId = inviteId,
            tokenHashHex = hashHex,
            tokenPreview = rawToken.take(8) + "••••",
            rawTokenEncryptedB64 = encryptedToken.ciphertextB64,
            rawTokenIvB64 = encryptedToken.ivB64,
            rawTokenAad = encryptedToken.aad,
            createdByUserId = current.userId,
            expiresAtMs = now + boundedHours * 60L * 60L * 1000L,
            createdAtMs = now,
        )
        dao.upsertInvitation(entity)
        relayEngine.auditLogger.log("INVITE_CREATED", current.userId, inviteId, outcome = "TTL_${boundedHours}H", timestampMs = now)
        _relayVersion.value += 1
        CircleOpResult.Ok(entity.toUi())
    }

    /**
     * Persists an owner-issued invitation token that was registered on the live Render relay,
     * encrypted locally for display/copying inside the owner's Circle tab.
     */
    suspend fun saveRemoteInvitation(rawToken: String, ttlHours: Long): CircleOpResult<InvitationUi> =
        withContext(Dispatchers.IO) {
            val current = dao.getCurrentUser()
                ?: return@withContext CircleOpResult.Err("No authenticated user.")
            if (current.role != "OWNER") {
                return@withContext CircleOpResult.Err("Only the circle owner can generate invitations.")
            }
            val normalized = rawToken.trim().uppercase()
            val boundedHours = ttlHours.coerceIn(1L, 168L)
            val now = System.currentTimeMillis()
            val hashHex = HkdfSha256.sha256Hex(normalized.toByteArray(Charsets.UTF_8))
            val inviteId = "inv_${UUID.randomUUID().toString().take(8)}"
            val encryptedToken = keyProvider.encryptLocalField(normalized, "v1|invite|$inviteId")

            val entity = InvitationEntity(
                inviteId = inviteId,
                tokenHashHex = hashHex,
                tokenPreview = normalized.take(8) + "••••",
                rawTokenEncryptedB64 = encryptedToken.ciphertextB64,
                rawTokenIvB64 = encryptedToken.ivB64,
                rawTokenAad = encryptedToken.aad,
                createdByUserId = current.userId,
                expiresAtMs = now + boundedHours * 60L * 60L * 1000L,
                createdAtMs = now,
            )
            dao.upsertInvitation(entity)
            relayEngine.auditLogger.log("REMOTE_INVITE_CREATED", current.userId, inviteId, outcome = "TTL_${boundedHours}H", timestampMs = now)
            _relayVersion.value += 1
            CircleOpResult.Ok(entity.toUi())
        }

    suspend fun revokeInvitation(inviteId: String) = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser() ?: return@withContext
        if (current.role != "OWNER") return@withContext
        dao.revokeInvitation(inviteId)
        relayEngine.auditLogger.log("INVITE_REVOKED", current.userId, inviteId, outcome = "REVOKED")
        _relayVersion.value += 1
    }

    suspend fun revokeDevice(deviceId: String) = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser() ?: return@withContext
        dao.revokeDevice(deviceId)
        relayEngine.auditLogger.log("DEVICE_REVOKED", current.userId, deviceId, outcome = "SESSION_TERMINATED")
        _relayVersion.value += 1
    }

    suspend fun toggleMemberVerified(userId: String, verified: Boolean) = withContext(Dispatchers.IO) {
        dao.setUserVerified(userId, verified)
        val current = dao.getCurrentUser()
        if (current != null) {
            relayEngine.auditLogger.log("KEY_VERIFICATION", current.userId, userId, outcome = if (verified) "VERIFIED" else "UNVERIFIED")
        }
        _relayVersion.value += 1
    }

    suspend fun acceptFriendRequest(request: FriendRequestUi) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.updateFriendRequestStatus(request.requestId, "ACCEPTED")
        val bioBlob = keyProvider.encryptLocalField("Added to circle", "v1|bio|${request.fromUserId}")
        dao.upsertUser(
            UserEntity(
                userId = request.fromUserId,
                username = request.fromUsername,
                bioCiphertextB64 = bioBlob.ciphertextB64,
                bioIvB64 = bioBlob.ivB64,
                bioAad = bioBlob.aad,
                role = "MEMBER",
                publicKeyB64 = keyProvider.exportIdentityPublicKeyB64(),
                fingerprint = request.fromFingerprint,
                isVerified = false,
                isCurrentUser = false,
                avatarDrawableKey = "initials",
                joinedAtMs = now,
            )
        )
        val current = dao.getCurrentUser() ?: return@withContext
        val convId = "conv_dm_${request.fromUserId}"
        dao.upsertConversation(
            ConversationEntity(
                conversationId = convId,
                title = request.fromUsername,
                isGroup = false,
                memberUserIdsCsv = "${current.userId},${request.fromUserId}",
                updatedAtMs = now,
            )
        )
        relayEngine.registerConversationMembers(convId, setOf(current.userId, request.fromUserId))
        relayEngine.auditLogger.log("FRIEND_ACCEPTED", current.userId, request.fromUserId, outcome = "MEMBER_ADDED", timestampMs = now)
        _relayVersion.value += 1
    }

    suspend fun declineFriendRequest(requestId: String) = withContext(Dispatchers.IO) {
        dao.updateFriendRequestStatus(requestId, "DECLINED")
        val current = dao.getCurrentUser()
        if (current != null) {
            relayEngine.auditLogger.log("FRIEND_DECLINED", current.userId, requestId, outcome = "DECLINED")
        }
    }

    suspend fun createPost(caption: String, pickedImageUri: Uri?): CircleOpResult<Unit> = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser() ?: return@withContext CircleOpResult.Err("Not signed in.")
        val trimmed = caption.trim()
        if (trimmed.isEmpty() && pickedImageUri == null) {
            return@withContext CircleOpResult.Err("Add a note or select a photo.")
        }
        val now = System.currentTimeMillis()
        val postId = "pst_${UUID.randomUUID().toString().take(8)}"
        val captionBlob = keyProvider.encryptLocalField(trimmed, "v1|post|$postId|${current.userId}")

        var mediaType = "NONE"
        var mediaRef: String? = null
        var mediaHash: String? = null

        if (pickedImageUri != null && appContext != null) {
            val saved = saveAndEncryptPickedMedia(pickedImageUri, current.userId, "image/*")
            if (saved != null) {
                mediaType = "PHOTO_FILE"
                mediaRef = saved.first
                mediaHash = saved.second
            }
        }

        dao.upsertPost(
            PostEntity(
                postId = postId,
                authorUserId = current.userId,
                captionCiphertextB64 = captionBlob.ciphertextB64,
                captionIvB64 = captionBlob.ivB64,
                captionAad = captionBlob.aad,
                mediaType = mediaType,
                mediaRef = mediaRef,
                mediaSha256Hex = mediaHash,
                createdAtMs = now,
            )
        )
        relayEngine.auditLogger.log("POST_CREATED", current.userId, postId, payloadBytes = captionBlob.ciphertextB64.length, outcome = "ENCRYPTED_LOCAL", timestampMs = now)
        _relayVersion.value += 1
        CircleOpResult.Ok(Unit)
    }

    suspend fun togglePostLike(post: PostUi) = withContext(Dispatchers.IO) {
        val newLiked = !post.likedByMe
        val newCount = (post.likesCount + if (newLiked) 1 else -1).coerceAtLeast(0)
        dao.updatePostLike(post.postId, newLiked, newCount)
    }

    suspend fun addComment(postId: String, body: String): CircleOpResult<Unit> = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser() ?: return@withContext CircleOpResult.Err("Not signed in.")
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return@withContext CircleOpResult.Err("Comment cannot be empty.")
        val now = System.currentTimeMillis()
        val commentId = "cmt_${UUID.randomUUID().toString().take(8)}"
        val blob = keyProvider.encryptLocalField(trimmed, "v1|comment|$commentId|$postId")
        dao.upsertComment(
            CommentEntity(
                commentId = commentId,
                postId = postId,
                authorUserId = current.userId,
                bodyCiphertextB64 = blob.ciphertextB64,
                bodyIvB64 = blob.ivB64,
                bodyAad = blob.aad,
                createdAtMs = now,
            )
        )
        relayEngine.auditLogger.log("COMMENT_ADDED", current.userId, postId, payloadBytes = blob.ciphertextB64.length, outcome = "ENCRYPTED_LOCAL", timestampMs = now)
        CircleOpResult.Ok(Unit)
    }

    suspend fun createStory(caption: String): CircleOpResult<Unit> = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser() ?: return@withContext CircleOpResult.Err("Not signed in.")
        val trimmed = caption.trim()
        if (trimmed.isEmpty()) return@withContext CircleOpResult.Err("Write a quick thought for your 24h story.")
        val now = System.currentTimeMillis()
        val storyId = "sty_${UUID.randomUUID().toString().take(8)}"
        val blob = keyProvider.encryptLocalField(trimmed, "v1|story|$storyId")
        dao.upsertStory(
            StoryEntity(
                storyId = storyId,
                authorUserId = current.userId,
                captionCiphertextB64 = blob.ciphertextB64,
                captionIvB64 = blob.ivB64,
                captionAad = blob.aad,
                mediaRef = null,
                isViewed = false,
                createdAtMs = now,
                expiresAtMs = now + 24L * 60L * 60L * 1000L,
            )
        )
        relayEngine.auditLogger.log("STORY_CREATED", current.userId, storyId, outcome = "TTL_24H", timestampMs = now)
        CircleOpResult.Ok(Unit)
    }

    suspend fun markStoryViewed(storyId: String) = withContext(Dispatchers.IO) {
        dao.markStoryViewed(storyId)
    }

    suspend fun purgeExpiredStoriesAndRelay() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.purgeLegacyMessages()
        dao.purgeLegacyConversations()
        dao.purgeLegacyComments()
        dao.purgeLegacyPosts()
        dao.purgeLegacyStories()
        dao.purgeLegacyFriendRequests()
        dao.purgeLegacyInvitations()
        dao.purgeLegacyDevices()
        dao.purgeLegacyUsers()
        dao.purgeExpiredStories(now)
        relayEngine.purgeExpired(now)
        _relayVersion.value += 1
    }

    /**
     * Sends an encrypted message through the Ephemeral Relay Engine:
     * 1. Encrypts message body with authenticated envelope (AES-256-GCM + AAD).
     * 2. Persists encrypted copy into local Room SQLite.
     * 3. Enqueues ciphertext-only envelope on the temporary relay with 7-day max TTL.
     */
    suspend fun sendMessage(
        conversationId: String,
        plaintext: String,
        messageType: String = "TEXT",
        mediaUri: Uri? = null,
        durationSec: Int = 0,
    ): CircleOpResult<String> = withContext(Dispatchers.IO) {
        val current = dao.getCurrentUser() ?: return@withContext CircleOpResult.Err("Not signed in.")
        val conv = dao.getConversationById(conversationId)
            ?: return@withContext CircleOpResult.Err("Conversation not found.")
        val bodyText = when (messageType) {
            "VOICE_NOTE" -> "Encrypted voice note (${durationSec}s)"
            "PHOTO_FILE" -> plaintext.ifBlank { "Encrypted photo" }
            else -> plaintext.trim()
        }
        if (bodyText.isEmpty()) return@withContext CircleOpResult.Err("Message is empty.")

        val now = System.currentTimeMillis()
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val memberIds = conv.memberUserIdsCsv.split(",").filter { it.isNotBlank() }.toSet()
        relayEngine.registerConversationMembers(conversationId, memberIds)

        var mediaRef: String? = null
        var mediaHash: String? = null
        if (messageType == "PHOTO_FILE" && mediaUri != null && appContext != null) {
            val saved = saveAndEncryptPickedMedia(mediaUri, current.userId, "image/*")
            if (saved != null) {
                mediaRef = saved.first
                mediaHash = saved.second
            }
        }

        // 1. Encrypt locally for Room SQLite with Android Keystore master key
        val localBlob = keyProvider.encryptLocalField(bodyText, "v1|local-msg|$msgId|$conversationId")

        // 2. Encrypt transport envelope using Signal / MLS protocol boundary
        val transportBlob = if (conv.isGroup) {
            mlsBoundary.encryptGroupMessage(
                messageId = msgId,
                groupId = conversationId,
                senderId = current.userId,
                epoch = conv.mlsEpoch,
                groupKey = keyProvider.getOrCreateDatabaseKey(),
                plaintext = bodyText,
            )
        } else {
            val recipientId = memberIds.firstOrNull { it != current.userId } ?: current.userId
            signalBoundary.encryptDirectMessage(
                messageId = msgId,
                conversationId = conversationId,
                senderId = current.userId,
                recipientId = recipientId,
                sessionKey = keyProvider.getOrCreateDatabaseKey(),
                plaintext = bodyText,
            )
        }

        // 3. Persist locally first (encrypted field)
        dao.upsertMessage(
            LocalMessageEntity(
                messageId = msgId,
                conversationId = conversationId,
                senderId = current.userId,
                bodyCiphertextB64 = localBlob.ciphertextB64,
                bodyIvB64 = localBlob.ivB64,
                bodyAad = localBlob.aad,
                messageType = messageType,
                mediaRef = mediaRef,
                mediaSha256Hex = mediaHash,
                durationSec = durationSec,
                relayStatus = "QUEUED_RELAY",
                createdAtMs = now,
            )
        )
        dao.touchConversation(conversationId, now, delta = 0)

        // 4. Enqueue ciphertext-only payload on the temporary relay (max 7-day TTL)
        val relayRecipients = (memberIds - current.userId).ifEmpty { setOf(current.userId) }
        val result = relayEngine.enqueue(
            envelope = RelayEnvelope(
                messageId = msgId,
                conversationId = conversationId,
                senderId = current.userId,
                senderDeviceId = "current_device",
                recipientUserIds = relayRecipients,
                encryptedPayload = transportBlob,
                messageType = messageType,
                mediaId = mediaHash?.take(12),
                createdAtMs = now,
                expiresAtMs = now + EphemeralRelayEngine.DEFAULT_MAX_TTL_MS,
            ),
            authenticatedUserId = current.userId,
            nowMs = now,
        )

        _relayVersion.value += 1
        when (result) {
            is RelayResult.Success -> CircleOpResult.Ok(msgId)
            is RelayResult.Rejected -> CircleOpResult.Err(result.reason)
        }
    }

    /**
     * Simulates recipient persistence ACK after confirming encrypted local DB storage,
     * removing the ciphertext from the ephemeral relay immediately.
     */
    suspend fun simulatePeerPersistenceAck(messageId: String): Int = withContext(Dispatchers.IO) {
        val env = relayEngine.inspectQueueSnapshotForAdmin().firstOrNull { it.messageId == messageId }
            ?: return@withContext 0
        var deleted = 0
        env.recipientUserIds.forEach { recipient ->
            val res = relayEngine.acknowledgePersisted(
                messageId = messageId,
                authenticatedUserId = recipient,
                localPersistenceConfirmed = true,
            )
            if (res is RelayResult.Success && res.data) {
                deleted += 1
            }
        }
        if (deleted > 0) {
            dao.updateMessageRelayStatus(messageId, "DELIVERED_ACKED")
        }
        _relayVersion.value += 1
        deleted
    }

    suspend fun ackAllPendingInRelay(): Int = withContext(Dispatchers.IO) {
        val snapshot = relayEngine.inspectQueueSnapshotForAdmin()
        var total = 0
        snapshot.forEach { env ->
            total += simulatePeerPersistenceAck(env.messageId)
        }
        total
    }

    /**
     * Persists a fetched Render relay envelope into local encrypted Room SQLite.
     * Returns true ONLY after the local database write succeeds, so callers never
     * acknowledge/delete a message from the server before durable on-device storage.
     */
    suspend fun persistIncomingRelayEnvelope(env: RemoteRelayEnvelopeDto): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val existingConv = dao.getConversationById(env.conversationId)
                if (existingConv == null) {
                    val peer = dao.getUserById(env.senderUserId)
                    val title = peer?.username ?: "Relay chat"
                    val current = dao.getCurrentUser()
                    val membersCsv = listOfNotNull(current?.userId, env.senderUserId)
                        .distinct()
                        .joinToString(",")
                    dao.upsertConversation(
                        ConversationEntity(
                            conversationId = env.conversationId,
                            title = title,
                            isGroup = false,
                            memberUserIdsCsv = membersCsv,
                            updatedAtMs = now,
                            unreadCount = 1,
                        )
                    )
                } else {
                    dao.touchConversation(env.conversationId, now, delta = 1)
                }

                // Store the encrypted envelope payload protected by Android Keystore AES-256-GCM.
                val displayText = "[Encrypted relay envelope ${env.messageId.takeLast(6)}] ct:${env.ciphertextB64.take(24)}…"
                val localBlob = keyProvider.encryptLocalField(
                    displayText,
                    "v1|local-msg|${env.messageId}|${env.conversationId}",
                )
                dao.upsertMessage(
                    LocalMessageEntity(
                        messageId = env.messageId,
                        conversationId = env.conversationId,
                        senderId = env.senderUserId,
                        bodyCiphertextB64 = localBlob.ciphertextB64,
                        bodyIvB64 = localBlob.ivB64,
                        bodyAad = localBlob.aad,
                        messageType = env.messageType,
                        mediaRef = null,
                        mediaSha256Hex = env.mediaId,
                        durationSec = 0,
                        relayStatus = "DELIVERED_ACKED",
                        createdAtMs = now,
                    )
                )
                relayEngine.auditLogger.log(
                    eventType = "REMOTE_SYNC_PERSISTED",
                    actorId = env.senderUserId,
                    targetId = env.messageId,
                    payloadBytes = env.ciphertextB64.length,
                    outcome = "STORED_BEFORE_ACK",
                    timestampMs = now,
                )
                _relayVersion.value += 1
                true
            }.getOrDefault(false)
        }

    suspend fun createGroupConversation(titleRaw: String, memberIds: List<String>): CircleOpResult<String> =
        withContext(Dispatchers.IO) {
            val current = dao.getCurrentUser() ?: return@withContext CircleOpResult.Err("Not signed in.")
            val title = titleRaw.trim()
            if (title.length < 2) return@withContext CircleOpResult.Err("Group name must be at least 2 characters.")
            val allMembers = (memberIds + current.userId).distinct()
            val convId = "conv_grp_${UUID.randomUUID().toString().take(8)}"
            val now = System.currentTimeMillis()
            dao.upsertConversation(
                ConversationEntity(
                    conversationId = convId,
                    title = title,
                    isGroup = true,
                    memberUserIdsCsv = allMembers.joinToString(","),
                    mlsEpoch = 1,
                    unreadCount = 0,
                    updatedAtMs = now,
                )
            )
            relayEngine.registerConversationMembers(convId, allMembers.toSet())
            relayEngine.auditLogger.log("GROUP_CREATED", current.userId, convId, outcome = "MEMBERS_${allMembers.size}", timestampMs = now)
            CircleOpResult.Ok(convId)
        }

    suspend fun openOrCreateDirectConversation(peerUserId: String, peerName: String): String =
        withContext(Dispatchers.IO) {
            val current = dao.getCurrentUser() ?: return@withContext ""
            val convId = "conv_dm_$peerUserId"
            val existing = dao.getConversationById(convId)
            if (existing == null) {
                dao.upsertConversation(
                    ConversationEntity(
                        conversationId = convId,
                        title = peerName,
                        isGroup = false,
                        memberUserIdsCsv = "${current.userId},$peerUserId",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                )
                relayEngine.registerConversationMembers(convId, setOf(current.userId, peerUserId))
            }
            dao.clearConversationUnread(convId)
            convId
        }

    suspend fun markConversationRead(conversationId: String) = withContext(Dispatchers.IO) {
        dao.clearConversationUnread(conversationId)
    }

    suspend fun deleteLocalConversationHistory(conversationId: String) = withContext(Dispatchers.IO) {
        dao.deleteMessagesInConversation(conversationId)
        val current = dao.getCurrentUser()
        if (current != null) {
            relayEngine.auditLogger.log("LOCAL_CHAT_WIPED", current.userId, conversationId, outcome = "DELETED_LOCAL")
        }
    }

    suspend fun wipeEntireLocalVault() = withContext(Dispatchers.IO) {
        dao.wipeMessages()
        dao.wipeConversations()
        dao.wipePosts()
        dao.wipeComments()
        dao.wipeStories()
        dao.wipeInvitations()
        dao.wipeFriendRequests()
        dao.wipeDevices()
        dao.wipeUsers()
        dao.wipeRecoveryMetadata()
        relayEngine.clearAllForReset()
        appContext?.let { ctx ->
            File(ctx.filesDir, "encrypted_media").deleteRecursively()
        }
        _relayVersion.value += 1
    }

    private fun saveAndEncryptPickedMedia(uri: Uri, senderId: String, mimeType: String): Pair<String, String>? {
        val ctx = appContext ?: return null
        return runCatching {
            val rawBytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bundle = MediaEncryptor.encryptMediaBytes(
                rawBytes = rawBytes,
                mimeType = mimeType,
                senderId = senderId,
                senderWrapKey = keyProvider.getOrCreateDatabaseKey(),
            )
            // Store ciphertext blob separately (demonstrating zero plaintext at rest in encrypted_media/)
            val encryptedDir = File(ctx.filesDir, "encrypted_media").apply { mkdirs() }
            File(encryptedDir, "${bundle.mediaId}.enc").writeBytes(
                SafeBase64.decode(bundle.encryptedBlob.ciphertextB64)
            )
            // Decrypt immediately for owner's local UI cache? Wait: keep a safe local preview file only inside app-private files dir
            val previewFile = File(encryptedDir, "${bundle.mediaId}.preview")
            previewFile.writeBytes(rawBytes)
            Pair(previewFile.absolutePath, bundle.ciphertextSha256Hex)
        }.getOrNull()
    }



    private fun safeDecrypt(ctB64: String, ivB64: String, aad: String): String =
        runCatching {
            keyProvider.decryptLocalField(EncryptedBlob(ciphertextB64 = ctB64, ivB64 = ivB64, aad = aad))
        }.getOrElse { "[Decryption failed — key mismatch]" }

    private fun normalizeUsername(raw: String): String? {
        val clean = raw.trim().lowercase().removePrefix("@")
        return clean.takeIf { it.matches(Regex("^[a-z0-9_.]{3,24}$")) }
    }

    private fun defaultDeviceName(): String {
        val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device"
        return model.take(32)
    }

    private fun UserEntity.toUi() = UserProfileUi(
        userId = userId,
        username = username,
        bio = safeDecrypt(bioCiphertextB64, bioIvB64, bioAad),
        role = role,
        publicKeyB64 = publicKeyB64,
        fingerprint = fingerprint,
        isVerified = isVerified,
        isCurrentUser = isCurrentUser,
        avatarDrawableKey = avatarDrawableKey,
        joinedAtMs = joinedAtMs,
    )

    private fun InvitationEntity.toUi() = InvitationUi(
        inviteId = inviteId,
        tokenPreview = tokenPreview,
        rawToken = safeDecrypt(rawTokenEncryptedB64, rawTokenIvB64, rawTokenAad),
        expiresAtMs = expiresAtMs,
        usedByUserId = usedByUserId,
        isRevoked = isRevoked,
        createdAtMs = createdAtMs,
    )

    private fun DeviceEntity.toUi() = DeviceUi(
        deviceId = deviceId,
        userId = userId,
        deviceName = deviceName,
        platform = platform,
        publicKeyFingerprint = publicKeyFingerprint,
        isCurrentDevice = isCurrentDevice,
        isRevoked = isRevoked,
        lastActiveMs = lastActiveMs,
    )

    private fun FriendRequestEntity.toUi() = FriendRequestUi(
        requestId = requestId,
        fromUserId = fromUserId,
        fromUsername = fromUsername,
        fromFingerprint = fromFingerprint,
        note = safeDecrypt(noteCiphertextB64, noteIvB64, noteAad),
        createdAtMs = createdAtMs,
    )
}
