package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.AuditLogEntry
import com.example.crypto.EncryptedBlob
import com.example.crypto.KeyProviderFactory
import com.example.crypto.RecoveryKeyManager
import com.example.data.ChatMessageUi
import com.example.data.CircleDatabase
import com.example.data.CircleOpResult
import com.example.data.CircleRepository
import com.example.data.ConversationUi
import com.example.data.DeviceUi
import com.example.data.FriendRequestUi
import com.example.data.InvitationUi
import com.example.data.LocalDbInspectorRow
import com.example.data.PostUi
import com.example.data.StoryUi
import com.example.data.UserProfileUi
import com.example.relay.EphemeralRelayEngine
import com.example.relay.GenericPushNotification
import com.example.relay.RelayEnvelope
import com.example.relay.RenderApiResult
import com.example.relay.RenderRelayClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    FEED("Feed"),
    MESSAGES("Messages"),
    CIRCLE("Circle"),
    VAULT("Vault"),
}

enum class OnboardingStep {
    WELCOME,
    IDENTITY,
    RECOVERY,
    COMPLETE,
}

enum class AuthMode {
    OWNER_BOOTSTRAP,
    INVITE_JOIN,
}

data class CircleUiState(
    val isLoading: Boolean = true,
    val isOnboarded: Boolean = false,
    val currentUser: UserProfileUi? = null,
    val selectedTab: AppTab = AppTab.FEED,
    val activeConversationId: String? = null,
    val snackbarMessage: String? = null,
    val genericNotificationsOnly: Boolean = true,
    val screenshotNoticeEnabled: Boolean = true,
    // Onboarding draft state
    val onboardingStep: OnboardingStep = OnboardingStep.WELCOME,
    val authMode: AuthMode = AuthMode.OWNER_BOOTSTRAP,
    val draftUsername: String = "",
    val draftDeviceName: String = "",
    val draftInviteToken: String = "",
    val draftRecoveryKey: String = RecoveryKeyManager.generateRecoveryKey(),
    val recoveryConfirmed: Boolean = false,
    val isFinishingOnboarding: Boolean = false,
    val onboardingError: String? = null,
    // Live Relay & Local DB Inspector
    val relaySnapshot: List<RelayEnvelope> = emptyList(),
    val localDbInspectorRows: List<LocalDbInspectorRow> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val notifications: List<GenericPushNotification> = emptyList(),
    val isHardwareKeystoreBacked: Boolean = true,
    val relayPendingCount: Int = 0,
    val recoveryVaultExists: Boolean = false,
    // Live Render ephemeral relay sync state (never exposes session tokens to UI)
    val renderBaseUrl: String = RenderRelayClient.DEFAULT_BASE_URL,
    val renderOnline: Boolean? = null,
    val renderChecking: Boolean = false,
    val renderConnecting: Boolean = false,
    val renderSyncing: Boolean = false,
    val hasRenderSession: Boolean = false,
    val renderWsAuthenticated: Boolean = false,
    val renderQueuedCount: Int = 0,
    val renderStatusMessage: String = "Tap Check health to connect",
)

class CircleViewModel(application: Application) : AndroidViewModel(application) {
    private val keyProvider = KeyProviderFactory.createDefault()
    private val relayEngine = EphemeralRelayEngine()
    private val renderClient = RenderRelayClient()
    private val renderPrefs = application.getSharedPreferences(RENDER_PREFS_NAME, Context.MODE_PRIVATE)
    private var renderSessionToken: String? = null
    private val database = CircleDatabase.getInstance(application)
    val repository = CircleRepository(
        dao = database.circleDao(),
        keyProvider = keyProvider,
        relayEngine = relayEngine,
        appContext = application.applicationContext,
    )

    private val _uiState = MutableStateFlow(
        CircleUiState(isHardwareKeystoreBacked = keyProvider.isHardwareBacked)
    )
    val uiState: StateFlow<CircleUiState> = _uiState.asStateFlow()

    companion object {
        private const val RENDER_PREFS_NAME = "circle_render_prefs"
        private const val KEY_SESSION_CT = "render_session_ct"
        private const val KEY_SESSION_IV = "render_session_iv"
        private const val KEY_SESSION_AAD = "render_session_aad"
    }

    val users: StateFlow<List<UserProfileUi>> = repository.users
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val posts: StateFlow<List<PostUi>> = repository.posts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stories: StateFlow<List<StoryUi>> = repository.activeStories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversations: StateFlow<List<ConversationUi>> = repository.conversations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allMessages: StateFlow<List<ChatMessageUi>> = repository.messages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val invitations: StateFlow<List<InvitationUi>> = repository.invitations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val devices: StateFlow<List<DeviceUi>> = repository.devices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val friendRequests: StateFlow<List<FriendRequestUi>> = repository.pendingFriendRequests
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeConversationMessages: StateFlow<List<ChatMessageUi>> = combine(
        allMessages,
        _uiState,
    ) { msgs, state ->
        val convId = state.activeConversationId ?: return@combine emptyList()
        msgs.filter { it.conversationId == convId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            repository.purgeExpiredStoriesAndRelay()
            val current = repository.getCurrentUser()
            val restoredToken = restoreEncryptedRenderSession()
            renderSessionToken = restoredToken
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isOnboarded = current != null,
                currentUser = current,
                hasRenderSession = !restoredToken.isNullOrBlank(),
            )
            refreshInspector()
            checkRenderHealth()
            if (!restoredToken.isNullOrBlank()) {
                openRenderWakeupSocket(restoredToken)
            }
        }
        viewModelScope.launch {
            repository.users.collect { list ->
                val me = list.firstOrNull { it.isCurrentUser }
                _uiState.value = _uiState.value.copy(
                    currentUser = me,
                    isOnboarded = me != null || _uiState.value.isOnboarded,
                )
            }
        }
        viewModelScope.launch {
            repository.recoveryMetadata.collect { meta ->
                _uiState.value = _uiState.value.copy(recoveryVaultExists = meta != null)
            }
        }
        viewModelScope.launch {
            repository.relayVersion.collect {
                refreshInspector()
            }
        }
    }

    fun refreshInspector() {
        viewModelScope.launch {
            val localRows = repository.inspectLocalDbCiphertext()
            val notifications = repository.getGenericNotifications()
            val snapshot = repository.getRelayQueueSnapshot()
            _uiState.value = _uiState.value.copy(
                relaySnapshot = snapshot,
                relayPendingCount = snapshot.size,
                localDbInspectorRows = localRows,
                auditLogs = repository.getAuditLogs(),
                notifications = notifications,
            )
        }
    }

    // Onboarding
    fun startOnboarding(mode: AuthMode) {
        _uiState.value = _uiState.value.copy(
            authMode = mode,
            onboardingStep = OnboardingStep.IDENTITY,
            onboardingError = null,
            draftRecoveryKey = RecoveryKeyManager.generateRecoveryKey(),
            recoveryConfirmed = false,
        )
    }

    fun updateOnboardingStep(step: OnboardingStep) {
        _uiState.value = _uiState.value.copy(onboardingStep = step, onboardingError = null)
    }

    fun updateDraftUsername(value: String) {
        _uiState.value = _uiState.value.copy(draftUsername = value, onboardingError = null)
    }

    fun updateDraftDeviceName(value: String) {
        _uiState.value = _uiState.value.copy(draftDeviceName = value)
    }

    fun updateDraftInviteToken(value: String) {
        _uiState.value = _uiState.value.copy(draftInviteToken = value, onboardingError = null)
    }

    fun updateRecoveryConfirmed(confirmed: Boolean) {
        _uiState.value = _uiState.value.copy(recoveryConfirmed = confirmed, onboardingError = null)
    }

    fun proceedFromIdentity() {
        val state = _uiState.value
        val clean = state.draftUsername.trim().lowercase().removePrefix("@")
        if (!clean.matches(Regex("^[a-z0-9_.]{3,24}$"))) {
            _uiState.value = state.copy(onboardingError = "Use 3–24 letters, numbers, dots, or underscores.")
            return
        }
        if (state.authMode == AuthMode.INVITE_JOIN && state.draftInviteToken.trim().length < 8) {
            _uiState.value = state.copy(onboardingError = "Enter your owner-issued invitation token.")
            return
        }
        _uiState.value = state.copy(onboardingStep = OnboardingStep.RECOVERY, onboardingError = null)
    }

    fun finishOnboarding() {
        val state = _uiState.value
        if (state.isFinishingOnboarding) return
        if (!state.recoveryConfirmed) {
            _uiState.value = state.copy(onboardingError = "Confirm you saved your recovery key to continue.")
            return
        }
        _uiState.value = state.copy(isFinishingOnboarding = true, onboardingError = null)

        viewModelScope.launch {
            if (state.authMode == AuthMode.OWNER_BOOTSTRAP) {
                val result = repository.bootstrapOwnerCircle(
                    usernameRaw = state.draftUsername,
                    deviceNameRaw = state.draftDeviceName,
                    recoveryKey = state.draftRecoveryKey,
                )
                when (result) {
                    is CircleOpResult.Ok -> {
                        _uiState.value = _uiState.value.copy(
                            isOnboarded = true,
                            currentUser = result.value,
                            isFinishingOnboarding = false,
                            onboardingError = null,
                            selectedTab = AppTab.FEED,
                            snackbarMessage = "Device keys generated and locked inside Android Keystore.",
                        )
                        refreshInspector()
                        // Best-effort auto-connect owner to Render so shareable invites work immediately
                        if (renderSessionToken.isNullOrBlank()) {
                            connectRenderAsOwner("")
                        }
                    }
                    is CircleOpResult.Err -> {
                        _uiState.value = _uiState.value.copy(
                            isFinishingOnboarding = false,
                            onboardingError = result.message,
                        )
                    }
                }
            } else {
                // Verify & redeem the single-use invite token against the live Render relay
                // so friends on separate devices can join seamlessly.
                val cleanUsername = state.draftUsername.trim().lowercase().removePrefix("@")
                val cleanToken = state.draftInviteToken.trim().uppercase()
                val deviceLabel = state.draftDeviceName.trim()
                    .ifBlank { Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device" }
                val remoteResult = renderClient.redeemInvite(
                    username = cleanUsername,
                    inviteToken = cleanToken,
                    deviceLabel = deviceLabel,
                    publicKeyB64 = keyProvider.exportIdentityPublicKeyB64(),
                )
                when (remoteResult) {
                    is RenderApiResult.Ok -> {
                        val session = remoteResult.value
                        val localResult = repository.registerRemoteMember(
                            userId = session.userId,
                            usernameRaw = cleanUsername,
                            deviceNameRaw = deviceLabel,
                            recoveryKey = state.draftRecoveryKey,
                            role = session.role,
                            fingerprint = session.fingerprint,
                        )
                        when (localResult) {
                            is CircleOpResult.Ok -> {
                                saveEncryptedRenderSession(session.sessionToken)
                                renderSessionToken = session.sessionToken
                                _uiState.value = _uiState.value.copy(
                                    isOnboarded = true,
                                    currentUser = localResult.value,
                                    isFinishingOnboarding = false,
                                    onboardingError = null,
                                    hasRenderSession = true,
                                    renderOnline = true,
                                    selectedTab = AppTab.FEED,
                                    snackbarMessage = "Joined circle via Render relay. Keys locked on device.",
                                )
                                openRenderWakeupSocket(session.sessionToken)
                                refreshInspector()
                            }
                            is CircleOpResult.Err -> {
                                _uiState.value = _uiState.value.copy(
                                    isFinishingOnboarding = false,
                                    onboardingError = localResult.message,
                                )
                            }
                        }
                    }
                    is RenderApiResult.Err -> {
                        if (remoteResult.httpCode == 0) {
                            // Offline fallback for same-device testing only
                            val localFallback = repository.joinWithInviteToken(
                                usernameRaw = state.draftUsername,
                                tokenRaw = state.draftInviteToken,
                                deviceNameRaw = state.draftDeviceName,
                                recoveryKey = state.draftRecoveryKey,
                            )
                            when (localFallback) {
                                is CircleOpResult.Ok -> {
                                    _uiState.value = _uiState.value.copy(
                                        isOnboarded = true,
                                        currentUser = localFallback.value,
                                        isFinishingOnboarding = false,
                                        onboardingError = null,
                                        selectedTab = AppTab.FEED,
                                        snackbarMessage = "Joined local circle (relay unreachable).",
                                    )
                                    refreshInspector()
                                }
                                is CircleOpResult.Err -> {
                                    _uiState.value = _uiState.value.copy(
                                        isFinishingOnboarding = false,
                                        onboardingError = "Could not reach Render relay (free tier may take ~20s to wake). Check internet and tap Enter Circle again.",
                                    )
                                }
                            }
                        } else {
                            val friendly = when (remoteResult.httpCode) {
                                404 -> "Invitation token not found on relay. Ask the owner to connect in Vault → Render Live Sync and send a fresh invite."
                                403 -> "This invitation token was revoked by the owner."
                                409 -> "This invite was already used, or your username is already taken."
                                410 -> "This invitation token has expired."
                                400 -> "Enter a valid invite token and username (3–24 letters, numbers, dots, or underscores)."
                                else -> remoteResult.message
                            }
                            _uiState.value = _uiState.value.copy(
                                isFinishingOnboarding = false,
                                onboardingError = friendly,
                            )
                        }
                    }
                }
            }
        }
    }

    // Navigation
    fun selectTab(tab: AppTab) {
        _uiState.value = _uiState.value.copy(selectedTab = tab, activeConversationId = null)
    }

    fun openConversation(conversationId: String) {
        _uiState.value = _uiState.value.copy(
            selectedTab = AppTab.MESSAGES,
            activeConversationId = conversationId,
        )
        viewModelScope.launch {
            repository.markConversationRead(conversationId)
        }
    }

    fun closeConversation() {
        _uiState.value = _uiState.value.copy(activeConversationId = null)
    }

    fun openDirectChatWith(member: UserProfileUi) {
        viewModelScope.launch {
            val convId = repository.openOrCreateDirectConversation(member.userId, member.username)
            if (convId.isNotBlank()) {
                _uiState.value = _uiState.value.copy(
                    selectedTab = AppTab.MESSAGES,
                    activeConversationId = convId,
                )
            }
        }
    }

    fun clearSnackbar() {
        _uiState.value = _uiState.value.copy(snackbarMessage = null)
    }

    fun showMessage(msg: String) {
        _uiState.value = _uiState.value.copy(snackbarMessage = msg)
    }

    // Feed & Stories
    fun createPost(caption: String, imageUri: Uri?) {
        viewModelScope.launch {
            when (val res = repository.createPost(caption, imageUri)) {
                is CircleOpResult.Ok -> showMessage("Post encrypted locally and shared with your circle.")
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun toggleLike(post: PostUi) {
        viewModelScope.launch { repository.togglePostLike(post) }
    }

    fun addComment(postId: String, text: String) {
        viewModelScope.launch {
            when (val res = repository.addComment(postId, text)) {
                is CircleOpResult.Ok -> showMessage("Encrypted comment added.")
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun createStory(caption: String) {
        viewModelScope.launch {
            when (val res = repository.createStory(caption)) {
                is CircleOpResult.Ok -> showMessage("24-hour story published.")
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun markStoryViewed(storyId: String) {
        viewModelScope.launch { repository.markStoryViewed(storyId) }
    }

    // Messaging & Relay
    fun sendTextMessage(conversationId: String, text: String) {
        viewModelScope.launch {
            when (val res = repository.sendMessage(conversationId, text, messageType = "TEXT")) {
                is CircleOpResult.Ok -> {
                    showMessage("Queued on ephemeral relay as ciphertext (7-day TTL).")
                    refreshInspector()
                }
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun sendPhotoMessage(conversationId: String, uri: Uri, caption: String) {
        viewModelScope.launch {
            when (val res = repository.sendMessage(conversationId, caption, messageType = "PHOTO_FILE", mediaUri = uri)) {
                is CircleOpResult.Ok -> {
                    showMessage("Photo encrypted with random 256-bit CEK before relay.")
                    refreshInspector()
                }
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun sendVoiceNote(conversationId: String, durationSec: Int) {
        viewModelScope.launch {
            when (val res = repository.sendMessage(conversationId, "", messageType = "VOICE_NOTE", durationSec = durationSec)) {
                is CircleOpResult.Ok -> {
                    showMessage("Voice note encrypted and queued on relay.")
                    refreshInspector()
                }
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun acknowledgeRelayMessage(messageId: String) {
        viewModelScope.launch {
            val deleted = repository.simulatePeerPersistenceAck(messageId)
            showMessage(
                if (deleted > 0) "Persistence ACK received — ciphertext purged from relay."
                else "Message already removed from relay."
            )
            refreshInspector()
        }
    }

    fun acknowledgeAllRelayMessages() {
        viewModelScope.launch {
            val count = repository.ackAllPendingInRelay()
            showMessage(
                if (count > 0) "Purged $count acknowledged envelope(s) from ephemeral relay."
                else "Relay queue is already empty."
            )
            refreshInspector()
        }
    }

    fun createGroup(name: String, memberIds: List<String>) {
        viewModelScope.launch {
            when (val res = repository.createGroupConversation(name, memberIds)) {
                is CircleOpResult.Ok -> {
                    showMessage("Private group created.")
                    openConversation(res.value)
                }
                is CircleOpResult.Err -> showMessage(res.message)
            }
        }
    }

    fun deleteLocalChatHistory(conversationId: String) {
        viewModelScope.launch {
            repository.deleteLocalConversationHistory(conversationId)
            showMessage("Local encrypted chat history deleted.")
            refreshInspector()
        }
    }

    // Invites, Members, Devices
    fun generateInvite(ttlHours: Long) {
        viewModelScope.launch {
            val sessionToken = renderSessionToken
            if (sessionToken.isNullOrBlank()) {
                showMessage("Connect in Vault → Render Live Sync first so friends on other phones can redeem your invite.")
                return@launch
            }
            when (val remoteRes = renderClient.createInvite(sessionToken, ttlHours.toInt())) {
                is RenderApiResult.Ok -> {
                    when (val saved = repository.saveRemoteInvitation(remoteRes.value, ttlHours)) {
                        is CircleOpResult.Ok -> {
                            showMessage("Shareable invite created on Render relay (expires in ${ttlHours}h).")
                            refreshInspector()
                        }
                        is CircleOpResult.Err -> showMessage(saved.message)
                    }
                }
                is RenderApiResult.Err -> {
                    if (remoteRes.httpCode == 401) {
                        clearRenderSession("Session expired (free-tier relay may have restarted) — reconnect.")
                        showMessage("Render session expired after restart. Reconnect in Vault → Render Live Sync, then create the invite.")
                    } else if (remoteRes.httpCode == 403) {
                        showMessage("Only the circle owner connected on Render can create invites.")
                    } else {
                        showMessage("Could not create invite on relay: ${remoteRes.message}")
                    }
                }
            }
        }
    }

    fun revokeInvite(inviteId: String) {
        viewModelScope.launch {
            repository.revokeInvitation(inviteId)
            showMessage("Invitation token revoked.")
        }
    }

    fun revokeDevice(deviceId: String) {
        viewModelScope.launch {
            repository.revokeDevice(deviceId)
            showMessage("Device session revoked.")
        }
    }

    fun toggleVerified(userId: String, verified: Boolean) {
        viewModelScope.launch {
            repository.toggleMemberVerified(userId, verified)
            showMessage(if (verified) "Safety number marked verified." else "Verification cleared.")
        }
    }

    fun acceptRequest(req: FriendRequestUi) {
        viewModelScope.launch {
            repository.acceptFriendRequest(req)
            showMessage("@${req.fromUsername} joined your circle.")
        }
    }

    fun declineRequest(requestId: String) {
        viewModelScope.launch {
            repository.declineFriendRequest(requestId)
            showMessage("Friend request declined.")
        }
    }

    fun toggleGenericNotifications(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(genericNotificationsOnly = enabled)
    }

    fun toggleScreenshotNotice(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(screenshotNoticeEnabled = enabled)
    }

    fun purgeExpiredNow() {
        viewModelScope.launch {
            repository.purgeExpiredStoriesAndRelay()
            showMessage("Expired stories and TTL relay envelopes purged.")
            refreshInspector()
        }
    }

    // Live Render Ephemeral Relay Sync
    fun checkRenderHealth() {
        if (_uiState.value.renderChecking) return
        _uiState.value = _uiState.value.copy(
            renderChecking = true,
            renderStatusMessage = "Checking relay (free tier may take ~20s to wake)…",
        )
        viewModelScope.launch {
            val status = renderClient.checkHealth()
            _uiState.value = _uiState.value.copy(
                renderChecking = false,
                renderOnline = status.isOnline,
                renderQueuedCount = status.queuedEnvelopes,
                renderStatusMessage = if (status.isOnline) {
                    "Online · ${status.storageMode} · max TTL ${status.maxTtlSeconds / 86400L}d"
                } else {
                    "Offline: ${status.error ?: "Unreachable"}"
                },
            )
        }
    }

    fun connectRenderAsOwner(bootstrapToken: String) {
        val current = _uiState.value.currentUser
        if (current == null) {
            showMessage("Complete onboarding before connecting to the relay.")
            return
        }
        if (_uiState.value.renderConnecting) return
        _uiState.value = _uiState.value.copy(
            renderConnecting = true,
            renderStatusMessage = "Registering owner device on Render relay…",
        )
        viewModelScope.launch {
            val result = renderClient.bootstrapOwner(
                username = current.username,
                deviceLabel = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device",
                publicKeyB64 = keyProvider.exportIdentityPublicKeyB64(),
                bootstrapToken = bootstrapToken,
            )
            when (result) {
                is RenderApiResult.Ok -> {
                    val token = result.value.sessionToken
                    saveEncryptedRenderSession(token)
                    renderSessionToken = token
                    _uiState.value = _uiState.value.copy(
                        renderConnecting = false,
                        renderOnline = true,
                        hasRenderSession = true,
                        renderStatusMessage = "Connected as owner · opening wakeup socket…",
                    )
                    showMessage("Connected to Render relay as owner.")
                    openRenderWakeupSocket(token)
                }
                is RenderApiResult.Err -> {
                    val friendly = when (result.httpCode) {
                        409 -> "Owner already claimed on relay — use an invite token, or reconnect after a free-tier restart."
                        401, 403 -> "Invalid OWNER_BOOTSTRAP_TOKEN."
                        else -> result.message
                    }
                    _uiState.value = _uiState.value.copy(
                        renderConnecting = false,
                        renderStatusMessage = friendly,
                    )
                    showMessage(friendly)
                }
            }
        }
    }

    fun connectRenderWithInvite(inviteToken: String) {
        val current = _uiState.value.currentUser
        if (current == null) {
            showMessage("Complete onboarding before connecting to the relay.")
            return
        }
        val cleanInvite = inviteToken.trim()
        if (cleanInvite.length < 8) {
            showMessage("Enter an owner-issued invite token first.")
            return
        }
        if (_uiState.value.renderConnecting) return
        _uiState.value = _uiState.value.copy(
            renderConnecting = true,
            renderStatusMessage = "Redeeming invite on Render relay…",
        )
        viewModelScope.launch {
            val result = renderClient.redeemInvite(
                username = current.username,
                inviteToken = cleanInvite,
                deviceLabel = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device",
                publicKeyB64 = keyProvider.exportIdentityPublicKeyB64(),
            )
            when (result) {
                is RenderApiResult.Ok -> {
                    val token = result.value.sessionToken
                    saveEncryptedRenderSession(token)
                    renderSessionToken = token
                    _uiState.value = _uiState.value.copy(
                        renderConnecting = false,
                        renderOnline = true,
                        hasRenderSession = true,
                        renderStatusMessage = "Joined relay via invite · opening wakeup socket…",
                    )
                    showMessage("Connected to Render relay with invite.")
                    openRenderWakeupSocket(token)
                }
                is RenderApiResult.Err -> {
                    val friendly = when (result.httpCode) {
                        401, 403, 404 -> "Invite token invalid, expired, or already used."
                        else -> result.message
                    }
                    _uiState.value = _uiState.value.copy(
                        renderConnecting = false,
                        renderStatusMessage = friendly,
                    )
                    showMessage(friendly)
                }
            }
        }
    }

    fun syncRenderPending() {
        val token = renderSessionToken
        if (token.isNullOrBlank()) {
            showMessage("Connect to Render as owner or with an invite token first.")
            return
        }
        if (_uiState.value.renderSyncing) return
        _uiState.value = _uiState.value.copy(
            renderSyncing = true,
            renderStatusMessage = "Fetching pending encrypted envelopes…",
        )
        viewModelScope.launch {
            when (val res = renderClient.fetchPending(token)) {
                is RenderApiResult.Ok -> {
                    var acked = 0
                    for (env in res.value) {
                        val persistedLocally = repository.persistIncomingRelayEnvelope(env)
                        if (persistedLocally) {
                            val ackRes = renderClient.acknowledgePersisted(token, env.messageId)
                            if (ackRes is RenderApiResult.Ok && ackRes.value) {
                                acked += 1
                            }
                        }
                    }
                    val health = renderClient.checkHealth()
                    _uiState.value = _uiState.value.copy(
                        renderSyncing = false,
                        renderOnline = health.isOnline,
                        renderQueuedCount = health.queuedEnvelopes,
                        renderStatusMessage = if (res.value.isEmpty()) {
                            "Synced · 0 pending envelopes on relay"
                        } else {
                            "Saved ${res.value.size} locally · purged $acked from relay"
                        },
                    )
                    showMessage(
                        if (res.value.isEmpty()) "Already up to date with Render relay."
                        else "Synced ${res.value.size} encrypted envelope(s) and acknowledged deletion."
                    )
                    refreshInspector()
                }
                is RenderApiResult.Err -> {
                    if (res.httpCode == 401) {
                        clearRenderSession("Session expired (free-tier relay may have restarted) — reconnect.")
                        showMessage("Relay session expired after restart. Reconnect to sync.")
                    } else {
                        _uiState.value = _uiState.value.copy(
                            renderSyncing = false,
                            renderStatusMessage = "Sync failed: ${res.message}",
                        )
                        showMessage("Sync failed: ${res.message}")
                    }
                }
            }
        }
    }

    fun disconnectRender() {
        renderClient.disconnectWakeupSocket()
        clearRenderSession("Disconnected from Render relay.")
        showMessage("Disconnected from Render relay.")
    }

    private fun openRenderWakeupSocket(token: String) {
        renderClient.connectWakeupSocket(
            sessionToken = token,
            onAuthenticated = {
                viewModelScope.launch {
                    _uiState.value = _uiState.value.copy(
                        renderOnline = true,
                        renderWsAuthenticated = true,
                        renderStatusMessage = "WebSocket live · ready for instant wakeup",
                    )
                }
            },
            onWakeup = {
                viewModelScope.launch {
                    syncRenderPending()
                }
            },
            onDisconnected = { reason ->
                viewModelScope.launch {
                    _uiState.value = _uiState.value.copy(
                        renderWsAuthenticated = false,
                        renderStatusMessage = "Socket closed ($reason) · tap Sync pending or reconnect",
                    )
                }
            },
        )
    }

    private fun saveEncryptedRenderSession(token: String) {
        runCatching {
            val blob = keyProvider.encryptLocalField(token, "v1|render-session")
            renderPrefs.edit()
                .putString(KEY_SESSION_CT, blob.ciphertextB64)
                .putString(KEY_SESSION_IV, blob.ivB64)
                .putString(KEY_SESSION_AAD, blob.aad)
                .apply()
        }
    }

    private fun restoreEncryptedRenderSession(): String? {
        val ct = renderPrefs.getString(KEY_SESSION_CT, null) ?: return null
        val iv = renderPrefs.getString(KEY_SESSION_IV, null) ?: return null
        val aad = renderPrefs.getString(KEY_SESSION_AAD, null) ?: return null
        return runCatching {
            keyProvider.decryptLocalField(EncryptedBlob(ciphertextB64 = ct, ivB64 = iv, aad = aad))
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun clearRenderSession(statusMessage: String) {
        renderSessionToken = null
        renderPrefs.edit().clear().apply()
        _uiState.value = _uiState.value.copy(
            renderSyncing = false,
            renderConnecting = false,
            hasRenderSession = false,
            renderWsAuthenticated = false,
            renderStatusMessage = statusMessage,
        )
    }

    fun wipeAllLocalData() {
        renderClient.disconnectWakeupSocket()
        renderSessionToken = null
        renderPrefs.edit().clear().apply()
        viewModelScope.launch {
            repository.wipeEntireLocalVault()
            _uiState.value = CircleUiState(
                isLoading = false,
                isOnboarded = false,
                isHardwareKeystoreBacked = keyProvider.isHardwareBacked,
                draftRecoveryKey = RecoveryKeyManager.generateRecoveryKey(),
                snackbarMessage = "Local encrypted database and session cleared.",
            )
        }
    }

    override fun onCleared() {
        renderClient.disconnectWakeupSocket()
        super.onCleared()
    }
}
