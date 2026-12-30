package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VpnKeyOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.FriendRequestUi
import com.example.data.InvitationUi
import com.example.data.UserProfileUi
import com.example.ui.components.EncryptionPill
import com.example.ui.components.InitialsAvatar
import com.example.ui.components.formatRemainingTtl
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.VerifiedEmerald

@Composable
fun CircleMembersScreen(
    currentUser: UserProfileUi?,
    members: List<UserProfileUi>,
    invitations: List<InvitationUi>,
    friendRequests: List<FriendRequestUi>,
    onGenerateInvite: (Long) -> Unit,
    onRevokeInvite: (String) -> Unit,
    onAcceptRequest: (FriendRequestUi) -> Unit,
    onDeclineRequest: (String) -> Unit,
    onToggleVerified: (String, Boolean) -> Unit,
    onMessageMember: (UserProfileUi) -> Unit,
    onRefreshMembers: () -> Unit,
    onCopied: () -> Unit,
) {
    val context = LocalContext.current
    val isOwner = currentUser?.role == "OWNER"
    var selectedTtlHours by remember { mutableLongStateOf(24L) }
    var inspectMember by remember { mutableStateOf<UserProfileUi?>(null) }

    Scaffold(containerColor = ObsidianBg) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Circle",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Invitation-only membership · zero public discovery",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onRefreshMembers,
                        modifier = Modifier.testTag("refresh_members_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh members from Render relay",
                            tint = AmethystPrimary,
                        )
                    }
                }
            }

            // Owner-Only Invitation Manager
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, AmethystPrimary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Key, contentDescription = null, tint = AmethystPrimary)
                            Text(
                                text = "Single-use invitations",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        if (isOwner) {
                            Text(
                                text = "Only you (the circle owner) can generate expiring, single-use tokens.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(24L to "24h", 72L to "3 days", 168L to "7 days").forEach { (hours, label) ->
                                    FilterChip(
                                        selected = selectedTtlHours == hours,
                                        onClick = { selectedTtlHours = hours },
                                        label = { Text(label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AmethystContainer,
                                            selectedLabelColor = AmethystPrimary,
                                        ),
                                    )
                                }
                            }
                            Button(
                                onClick = { onGenerateInvite(selectedTtlHours) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("generate_invite_button"),
                            ) {
                                Text("Generate invite token")
                            }
                        } else {
                            Text(
                                text = "Invitation creation is restricted to the circle owner.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (invitations.isNotEmpty() && isOwner) {
                items(invitations, key = { it.inviteId }) { invite ->
                    val status = invite.statusLabel(System.currentTimeMillis())
                    val isActive = status == "Active"
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isActive) invite.rawToken else invite.tokenPreview,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (isActive) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isActive) "$status · ${formatRemainingTtl(invite.expiresAtMs)}" else status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (status) {
                                        "Active" -> VerifiedEmerald
                                        "Revoked" -> CrimsonAlert
                                        else -> AmberCaution
                                    },
                                )
                            }
                            if (isActive) {
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Circle Invite Token", invite.rawToken))
                                        onCopied()
                                    },
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy invite token", tint = AmethystPrimary)
                                }
                                IconButton(
                                    onClick = { onRevokeInvite(invite.inviteId) },
                                    modifier = Modifier.testTag("revoke_invite_${invite.inviteId}"),
                                ) {
                                    Icon(Icons.Outlined.VpnKeyOff, contentDescription = "Revoke invite", tint = CrimsonAlert)
                                }
                            }
                        }
                    }
                }
            }

            if (friendRequests.isNotEmpty()) {
                item {
                    Text(
                        text = "Friend requests (${friendRequests.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .padding(top = 6.dp),
                    )
                }
                items(friendRequests, key = { it.requestId }) { req ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = AmethystPrimary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("@${req.fromUsername}", style = MaterialTheme.typography.titleMedium)
                                    Text(req.fromFingerprint, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (req.note.isNotBlank()) {
                                Text(req.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onAcceptRequest(req) },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("accept_req_${req.requestId}"),
                                ) { Text("Accept") }
                                OutlinedButton(
                                    onClick = { onDeclineRequest(req.requestId) },
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) { Text("Decline") }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Members (${members.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(top = 6.dp),
                )
            }

            items(members, key = { it.userId }) { member ->
                Surface(
                    onClick = { inspectMember = member },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        InitialsAvatar(username = member.username, size = 44.dp, highlightRing = member.isCurrentUser)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "@${member.username}${if (member.isCurrentUser) " (you)" else ""}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                if (member.role == "OWNER") {
                                    Text(
                                        text = "OWNER",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = AmethystPrimary,
                                    )
                                }
                            }
                            Text(
                                text = member.bio,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            EncryptionPill(
                                label = if (member.isVerified) "Key verified" else "Unverified key",
                                verified = member.isVerified,
                            )
                        }
                        if (!member.isCurrentUser) {
                            IconButton(
                                onClick = { onMessageMember(member) },
                                modifier = Modifier.testTag("message_member_${member.userId}"),
                            ) {
                                Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = "Message member", tint = AmethystPrimary)
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(48.dp)) }
        }
    }

    inspectMember?.let { member ->
        AlertDialog(
            onDismissRequest = { inspectMember = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = if (member.isVerified) VerifiedEmerald else AmberCaution)
                    Text("Safety number · @${member.username}")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Compare this fingerprint out-of-band (in person or via a trusted call) before marking the device verified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = ObsidianBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = member.fingerprint,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = AmethystPrimary,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            },
            confirmButton = {
                if (!member.isCurrentUser) {
                    Button(
                        onClick = {
                            onToggleVerified(member.userId, !member.isVerified)
                            inspectMember = null
                        },
                    ) {
                        Text(if (member.isVerified) "Unverify" else "Mark verified")
                    }
                } else {
                    TextButton(onClick = { inspectMember = null }) { Text("Done") }
                }
            },
            dismissButton = {
                if (!member.isCurrentUser) {
                    TextButton(onClick = { inspectMember = null }) { Text("Close") }
                }
            },
        )
    }
}
