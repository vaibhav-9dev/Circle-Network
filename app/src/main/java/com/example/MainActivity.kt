package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppTab
import com.example.ui.CircleViewModel
import com.example.ui.screens.CircleMembersScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.OnboardingFlow
import com.example.ui.screens.VaultSecurityScreen
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CircleTheme
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.ObsidianBg

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CircleTheme {
                CircleApp()
            }
        }
    }
}

private fun AppTab.icon(selected: Boolean): ImageVector = when (this) {
    AppTab.FEED -> if (selected) Icons.Rounded.DynamicFeed else Icons.Outlined.DynamicFeed
    AppTab.MESSAGES -> if (selected) Icons.Rounded.ChatBubble else Icons.Outlined.ChatBubbleOutline
    AppTab.CIRCLE -> if (selected) Icons.Rounded.Groups else Icons.Outlined.Groups
    AppTab.VAULT -> if (selected) Icons.Rounded.Shield else Icons.Outlined.Shield
}

@Composable
fun CircleApp(vm: CircleViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val posts by vm.posts.collectAsStateWithLifecycle()
    val stories by vm.stories.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val activeMessages by vm.activeConversationMessages.collectAsStateWithLifecycle()
    val invitations by vm.invitations.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val friendRequests by vm.friendRequests.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearSnackbar()
        }
    }

    if (state.isLoading) {
        Surface(color = ObsidianBg, modifier = Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AmethystPrimary)
            }
        }
        return
    }

    if (!state.isOnboarded) {
        Scaffold(
            containerColor = ObsidianBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                OnboardingFlow(
                    state = state,
                    onStartMode = vm::startOnboarding,
                    onBack = vm::updateOnboardingStep,
                    onUsernameChange = vm::updateDraftUsername,
                    onDeviceNameChange = vm::updateDraftDeviceName,
                    onInviteTokenChange = vm::updateDraftInviteToken,
                    onProceedFromIdentity = vm::proceedFromIdentity,
                    onRecoveryConfirmedChange = vm::updateRecoveryConfirmed,
                    onFinish = vm::finishOnboarding,
                    onCopied = { vm.showMessage("Recovery key copied — store it offline.") },
                )
            }
        }
        return
    }

    val totalUnread = conversations.sumOf { it.unreadCount }
    val showBottomChrome = state.activeConversationId == null

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = ObsidianBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && showBottomChrome) {
                    NavigationBar(
                        containerColor = MidnightSurface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = state.selectedTab == tab
                            val badgeCount = when (tab) {
                                AppTab.MESSAGES -> totalUnread
                                AppTab.CIRCLE -> friendRequests.size
                                AppTab.VAULT -> state.relayPendingCount
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { vm.selectTab(tab) },
                                icon = {
                                    if (badgeCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$badgeCount") } }) {
                                            Icon(tab.icon(selected), contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(tab.icon(selected), contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = AmethystPrimary,
                                    selectedTextColor = AmethystPrimary,
                                    indicatorColor = AmethystContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MidnightSurface) {
                        AppTab.entries.forEach { tab ->
                            val selected = state.selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { vm.selectTab(tab) },
                                icon = { Icon(tab.icon(selected), contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = AmethystPrimary,
                                    selectedTextColor = AmethystPrimary,
                                    indicatorColor = AmethystContainer,
                                ),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (state.selectedTab) {
                        AppTab.FEED -> FeedScreen(
                            currentUsername = state.currentUser?.username ?: "owner",
                            posts = posts,
                            stories = stories,
                            notifications = state.notifications,
                            onCreatePost = vm::createPost,
                            onCreateStory = vm::createStory,
                            onToggleLike = vm::toggleLike,
                            onAddComment = vm::addComment,
                            onMarkStoryViewed = vm::markStoryViewed,
                            onOpenVault = { vm.selectTab(AppTab.VAULT) },
                        )
                        AppTab.MESSAGES -> MessagesScreen(
                            conversations = conversations,
                            activeConversationId = state.activeConversationId,
                            activeMessages = activeMessages,
                            members = users,
                            relayPendingCount = state.relayPendingCount,
                            onOpenConversation = vm::openConversation,
                            onCloseConversation = vm::closeConversation,
                            onOpenVault = { vm.selectTab(AppTab.VAULT) },
                            onSendText = vm::sendTextMessage,
                            onSendPhoto = vm::sendPhotoMessage,
                            onSendVoiceNote = vm::sendVoiceNote,
                            onAckMessage = vm::acknowledgeRelayMessage,
                            onCreateGroup = vm::createGroup,
                            onDeleteLocalHistory = vm::deleteLocalChatHistory,
                            onShowMessage = vm::showMessage,
                        )
                        AppTab.CIRCLE -> CircleMembersScreen(
                            currentUser = state.currentUser,
                            members = users,
                            invitations = invitations,
                            friendRequests = friendRequests,
                            onGenerateInvite = vm::generateInvite,
                            onRevokeInvite = vm::revokeInvite,
                            onAcceptRequest = vm::acceptRequest,
                            onDeclineRequest = vm::declineRequest,
                            onToggleVerified = vm::toggleVerified,
                            onMessageMember = vm::openDirectChatWith,
                            onRefreshMembers = { vm.syncRenderMembers(showFeedback = true) },
                            onCopied = { vm.showMessage("Invitation token copied.") },
                        )
                        AppTab.VAULT -> VaultSecurityScreen(
                            state = state,
                            devices = devices,
                            onAckAllRelay = vm::acknowledgeAllRelayMessages,
                            onPurgeExpired = vm::purgeExpiredNow,
                            onRevokeDevice = vm::revokeDevice,
                            onToggleGenericNotifications = vm::toggleGenericNotifications,
                            onToggleScreenshotNotice = vm::toggleScreenshotNotice,
                            onWipeAllData = vm::wipeAllLocalData,
                            onCheckRenderHealth = vm::checkRenderHealth,
                            onConnectRenderOwner = vm::connectRenderAsOwner,
                            onConnectRenderInvite = vm::connectRenderWithInvite,
                            onSyncRenderPending = vm::syncRenderPending,
                            onDisconnectRender = vm::disconnectRender,
                        )
                    }
                }
            }
        }
    }
}
