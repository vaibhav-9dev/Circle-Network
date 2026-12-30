package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.ChatMessageUi
import com.example.data.ConversationUi
import com.example.data.UserProfileUi
import com.example.ui.components.EncryptionPill
import com.example.ui.components.InitialsAvatar
import com.example.ui.components.RelayStatusChip
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CipherBlue
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineSubtle
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.VerifiedEmerald
import kotlinx.coroutines.delay
import java.io.File

private enum class ChatFilter(val label: String) {
    ALL("All"),
    DIRECT("Direct"),
    GROUPS("Groups"),
}

@Composable
fun MessagesScreen(
    conversations: List<ConversationUi>,
    activeConversationId: String?,
    activeMessages: List<ChatMessageUi>,
    members: List<UserProfileUi>,
    relayPendingCount: Int,
    onOpenConversation: (String) -> Unit,
    onCloseConversation: () -> Unit,
    onOpenVault: () -> Unit,
    onSendText: (String, String) -> Unit,
    onSendPhoto: (String, Uri, String) -> Unit,
    onSendVoiceNote: (String, Int) -> Unit,
    onAckMessage: (String) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit,
    onDeleteLocalHistory: (String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    if (activeConversationId != null) {
        val conv = conversations.firstOrNull { it.conversationId == activeConversationId }
        if (conv != null) {
            ChatDetailView(
                conversation = conv,
                messages = activeMessages,
                onBack = onCloseConversation,
                onSendText = { onSendText(conv.conversationId, it) },
                onSendPhoto = { uri -> onSendPhoto(conv.conversationId, uri, "") },
                onSendVoiceNote = { sec -> onSendVoiceNote(conv.conversationId, sec) },
                onAckMessage = onAckMessage,
                onDeleteHistory = { onDeleteLocalHistory(conv.conversationId) },
                onShowMessage = onShowMessage,
            )
            return
        }
    }

    var filter by remember { mutableStateOf(ChatFilter.ALL) }
    var showNewGroupDialog by remember { mutableStateOf(false) }

    val filtered = remember(conversations, filter) {
        when (filter) {
            ChatFilter.ALL -> conversations
            ChatFilter.DIRECT -> conversations.filter { !it.isGroup }
            ChatFilter.GROUPS -> conversations.filter { it.isGroup }
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewGroupDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("new_group_fab"),
            ) {
                Icon(Icons.Outlined.GroupAdd, contentDescription = "New encrypted group")
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Messages",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = "Stored encrypted on device · ephemeral relay",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        EncryptionPill(label = "Local DB", verified = true)
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    RelayStatusChip(
                        pendingCount = relayPendingCount,
                        onClick = onOpenVault,
                        modifier = Modifier.testTag("messages_relay_chip"),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChatFilter.entries.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmethystContainer,
                                    selectedLabelColor = AmethystPrimary,
                                ),
                                modifier = Modifier.testTag("chat_filter_${option.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyVaultCard(
                        title = "No conversations here yet",
                        subtitle = "Start a private chat from Circle or create an encrypted group.",
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .padding(vertical = 18.dp),
                    )
                }
            } else {
                items(filtered, key = { it.conversationId }) { conv ->
                    ConversationRow(
                        conversation = conv,
                        onClick = { onOpenConversation(conv.conversationId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp),
                    )
                }
            }
            item { Spacer(modifier = Modifier.height(80.dp)) }
        }
    }

    if (showNewGroupDialog) {
        NewGroupDialog(
            members = members.filter { !it.isCurrentUser },
            onDismiss = { showNewGroupDialog = false },
            onCreate = { name, ids ->
                onCreateGroup(name, ids)
                showNewGroupDialog = false
            },
        )
    }
}

@Composable
private fun ConversationRow(
    conversation: ConversationUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.testTag("conversation_row_${conversation.conversationId}"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, HairlineBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (conversation.isGroup) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(AmethystContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Groups,
                        contentDescription = "Group chat",
                        tint = AmethystPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            } else {
                InitialsAvatar(username = conversation.title, size = 46.dp)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (conversation.isGroup) conversation.title else "@${conversation.title}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatRelativeTime(conversation.updatedAtMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (conversation.lastMessageStatus == "QUEUED_RELAY") {
                            Icons.Outlined.HourglassTop
                        } else {
                            Icons.Outlined.DoneAll
                        },
                        contentDescription = null,
                        tint = if (conversation.lastMessageStatus == "QUEUED_RELAY") AmberCaution else VerifiedEmerald,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = conversation.lastMessagePreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (conversation.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(AmethystPrimary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${conversation.unreadCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatDetailView(
    conversation: ConversationUi,
    messages: List<ChatMessageUi>,
    onBack: () -> Unit,
    onSendText: (String) -> Unit,
    onSendPhoto: (Uri) -> Unit,
    onSendVoiceNote: (Int) -> Unit,
    onAckMessage: (String) -> Unit,
    onDeleteHistory: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var inspectCiphertext by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingSec by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingSec = 1
            while (isRecording) {
                delay(1000)
                recordingSec += 1
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) onSendPhoto(uri) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            isRecording = true
        } else {
            onShowMessage("Microphone permission denied — cannot record voice note.")
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to messages")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = if (conversation.isGroup) conversation.title else "@${conversation.title}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (conversation.isGroup) {
                                "MLS boundary · Sender-key AES-256-GCM · Epoch ${conversation.mlsEpoch}"
                            } else {
                                "Signal boundary · Ephemeral relay (7d TTL)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = AmethystPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { inspectCiphertext = !inspectCiphertext },
                        modifier = Modifier.testTag("toggle_ciphertext_view"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = "Toggle raw encrypted ciphertext view",
                            tint = if (inspectCiphertext) AmethystPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { showWipeConfirm = true },
                        modifier = Modifier.testTag("delete_local_chat_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete local chat history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.imePadding(),
            ) {
                Column {
                    HorizontalDivider(color = HairlineSubtle)
                    if (isRecording) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = CrimsonAlert)
                            Text(
                                text = "Recording voice note · ${recordingSec}s",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { isRecording = false }) { Text("Cancel") }
                            Button(
                                onClick = {
                                    val duration = recordingSec.coerceAtLeast(1)
                                    isRecording = false
                                    onSendVoiceNote(duration)
                                },
                                modifier = Modifier.testTag("send_voice_note_button"),
                            ) { Text("Encrypt & send") }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.testTag("attach_photo_button"),
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = "Attach encrypted photo")
                            }
                            IconButton(
                                onClick = {
                                    val hasMic = ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasMic) {
                                        isRecording = true
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier.testTag("record_voice_button"),
                            ) {
                                Icon(Icons.Outlined.Mic, contentDescription = "Record encrypted voice note")
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                placeholder = { Text("Encrypted message…") },
                                singleLine = true,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("message_input"),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(
                                onClick = {
                                    if (draft.isNotBlank()) {
                                        onSendText(draft)
                                        draft = ""
                                    }
                                },
                                enabled = draft.isNotBlank(),
                                modifier = Modifier.testTag("send_message_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send encrypted message",
                                    tint = if (draft.isNotBlank()) AmethystPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = VerifiedEmerald, modifier = Modifier.size(16.dp))
                        Text(
                            text = "History is stored only in encrypted local SQLite on this device. Messages leave the relay after persistence ACK.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(messages, key = { it.messageId }) { msg ->
                MessageBubble(
                    msg = msg,
                    showCiphertext = inspectCiphertext,
                    onAckClick = { onAckMessage(msg.messageId) },
                )
            }
        }
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Delete local history?") },
            text = { Text("This permanently deletes decrypted messages for this conversation from this device's encrypted SQLite database.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteHistory()
                        showWipeConfirm = false
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MessageBubble(
    msg: ChatMessageUi,
    showCiphertext: Boolean,
    onAckClick: () -> Unit,
) {
    val isQueued = msg.relayStatus == "QUEUED_RELAY"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isFromMe) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (msg.isFromMe) AmethystContainer else MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (msg.isFromMe) 18.dp else 4.dp,
                bottomEnd = if (msg.isFromMe) 4.dp else 18.dp,
            ),
            border = BorderStroke(
                1.dp,
                if (msg.isFromMe) AmethystPrimary.copy(alpha = 0.35f) else HairlineBorder,
            ),
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!msg.isFromMe) {
                    Text(
                        text = "@${msg.senderUsername}",
                        style = MaterialTheme.typography.labelSmall,
                        color = CipherBlue,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }

                if (msg.messageType == "PHOTO_FILE" && msg.mediaRef != null) {
                    val file = File(msg.mediaRef)
                    if (file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = "Encrypted photo message",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                if (msg.messageType == "VOICE_NOTE") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = AmethystPrimary)
                        Text(
                            text = "Voice note · ${msg.durationSec}s",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                } else {
                    Text(
                        text = if (showCiphertext) msg.localRawCiphertextPreview else msg.body,
                        style = if (showCiphertext) {
                            MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        color = if (showCiphertext) AmethystPrimary else MaterialTheme.colorScheme.onBackground,
                    )
                }

                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = formatRelativeTime(msg.createdAtMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = if (isQueued) Icons.Outlined.HourglassTop else Icons.Outlined.DoneAll,
                        contentDescription = null,
                        tint = if (isQueued) AmberCaution else VerifiedEmerald,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (isQueued) "Queued on relay" else "Purged from relay",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (isQueued) AmberCaution else VerifiedEmerald,
                    )
                }
            }
        }

        if (isQueued) {
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onAckClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, VerifiedEmerald.copy(alpha = 0.45f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("ack_msg_${msg.messageId}"),
            ) {
                Icon(Icons.Outlined.DoneAll, contentDescription = null, tint = VerifiedEmerald, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Simulate persistence ACK & purge",
                    style = MaterialTheme.typography.labelSmall,
                    color = VerifiedEmerald,
                )
            }
        }
    }
}

@Composable
private fun NewGroupDialog(
    members: List<UserProfileUi>,
    onDismiss: () -> Unit,
    onCreate: (String, List<String>) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text("New private group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("group_name_input"),
                )
                Text("Invite circle members:", style = MaterialTheme.typography.labelLarge)
                members.forEach { member ->
                    val checked = selectedIds.contains(member.userId)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedIds.remove(member.userId) else selectedIds.add(member.userId)
                            }
                            .padding(vertical = 4.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (it) selectedIds.add(member.userId) else selectedIds.remove(member.userId)
                            },
                        )
                        Text("@${member.username}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, selectedIds.toList()) },
                enabled = name.trim().length >= 2,
                modifier = Modifier.testTag("create_group_confirm"),
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
