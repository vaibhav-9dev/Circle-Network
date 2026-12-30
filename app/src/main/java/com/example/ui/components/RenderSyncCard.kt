package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.CircleUiState
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer

@Composable
fun RenderSyncCard(
    state: CircleUiState,
    onCheckHealth: () -> Unit,
    onConnectOwner: (String) -> Unit,
    onConnectWithInvite: (String) -> Unit,
    onSyncPending: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tokenInput by rememberSaveable { mutableStateOf("") }

    val (badgeText, badgeFg, badgeBg) = when {
        state.renderChecking -> Triple("Checking…", AmberCaution, AmberContainer)
        state.renderOnline == true -> Triple("Online", VerifiedEmerald, VerifiedEmeraldContainer)
        state.renderOnline == false -> Triple("Offline", CrimsonAlert, CrimsonContainer)
        else -> Triple("Idle", AmberCaution, AmberContainer)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (state.renderOnline == true) VerifiedEmerald.copy(alpha = 0.40f) else HairlineBorder,
        ),
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 680.dp)
            .testTag("render_sync_card"),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudSync,
                    contentDescription = "Render live sync",
                    tint = if (state.renderOnline == true) VerifiedEmerald else AmethystPrimary,
                )
                Text(
                    text = "Render Live Sync",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = badgeBg.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Surface(
                color = ObsidianBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = state.renderBaseUrl,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = AmethystPrimary,
                    )
                    Text(
                        text = state.renderStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Queued: ${state.renderQueuedCount}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.renderWsAuthenticated) {
                            Text(
                                text = "· WS live",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = VerifiedEmerald,
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCheckHealth,
                    enabled = !state.renderChecking,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("render_check_health_button"),
                ) {
                    if (state.renderChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = AmethystPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Check health")
                }

                Button(
                    onClick = onSyncPending,
                    enabled = state.hasRenderSession && !state.renderSyncing,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("render_sync_pending_button"),
                ) {
                    if (state.renderSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sync pending")
                }
            }

            if (!state.hasRenderSession) {
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("Bootstrap or invite token (optional for owner)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("render_token_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onConnectOwner(tokenInput.trim()) },
                        enabled = !state.renderConnecting,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("render_connect_owner_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Connect owner")
                    }
                    OutlinedButton(
                        onClick = { onConnectWithInvite(tokenInput.trim()) },
                        enabled = !state.renderConnecting && tokenInput.trim().length >= 8,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("render_join_invite_button"),
                    ) {
                        Text("Join invite")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EncryptionPill(
                        label = if (state.renderWsAuthenticated) "Relay WS connected" else "Session encrypted locally",
                        verified = state.renderWsAuthenticated,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("render_disconnect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Disconnect")
                    }
                }
            }

            Text(
                text = "Free-tier notice: Render Free instances sleep after inactivity and wipe in-memory queues/sessions on restart. Your encrypted history stays on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
