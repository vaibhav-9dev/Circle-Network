package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.AuditLogEntry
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
    val onboardingError: String? = null,
    // Live Relay & Local DB Inspector
    val relaySnapshot: List<RelayEnvelope> = emptyList(),
    val localDbInspectorRows: List<LocalDbInspectorRow> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val notifications: List<GenericPushNotification> = emptyList(),
    val isHardwareKeystoreBacked: Boolean = true,
    val relayPendingCount: Int = 0,
    val recoveryVaultExists: Boolean = false,
)

class CircleViewModel(application: Application) : AndroidViewModel(application) {
    private val keyProvider = KeyProviderFactory.createDefault()
    private val relayEngine = EphemeralRelayEngine()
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
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isOnboarded = current != null,
                currentUser = current,
            )
            refreshInspector()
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
        if (!state.recoveryConfirmed) {
            _uiState.value = state.copy(onboardingError = "Confirm you saved your recovery key to continue.")
            return
        }
        viewModelScope.launch {
            val result = if (state.authMode == AuthMode.OWNER_BOOTSTRAP) {
                repository.bootstrapOwnerCircle(
                    usernameRaw = state.draftUsername,
                    deviceNameRaw = state.draftDeviceName,
                    recoveryKey = state.draftRecoveryKey,
                )
            } else {
                repository.joinWithInviteToken(
                    usernameRaw = state.draftUsername,
                    tokenRaw = state.draftInviteToken,
                    deviceNameRaw = state.draftDeviceName,
                    recoveryKey = state.draftRecoveryKey,
                )
            }
            when (result) {
                is CircleOpResult.Ok -> {
                    _uiState.value = _uiState.value.copy(
                        isOnboarded = true,
                        currentUser = result.value,
                        onboardingError = null,
                        selectedTab = AppTab.FEED,
                        snackbarMessage = "Device keys generated and locked inside Android Keystore.",
                    )
                    refreshInspector()
                }
                is CircleOpResult.Err -> {
                    _uiState.value = _uiState.value.copy(onboardingError = result.message)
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
            when (val res = repository.generateInvitation(ttlHours)) {
                is CircleOpResult.Ok -> {
                    showMessage("Single-use invite generated (expires in ${ttlHours}h).")
                    refreshInspector()
                }
                is CircleOpResult.Err -> showMessage(res.message)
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

    fun wipeAllLocalData() {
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
}
