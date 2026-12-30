package com.example.ui.screens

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
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crypto.CryptoCapabilitiesCatalog
import com.example.crypto.ProtocolStatusLevel
import com.example.data.DeviceUi
import com.example.ui.CircleUiState
import com.example.ui.components.EncryptionPill
import com.example.ui.components.InitialsAvatar
import com.example.ui.components.RenderSyncCard
import com.example.ui.components.formatRelativeTime
import com.example.ui.components.formatRemainingTtl
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineSubtle
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer

@Composable
fun VaultSecurityScreen(
    state: CircleUiState,
    devices: List<DeviceUi>,
    onAckAllRelay: () -> Unit,
    onPurgeExpired: () -> Unit,
    onRevokeDevice: (String) -> Unit,
    onToggleGenericNotifications: (Boolean) -> Unit,
    onToggleScreenshotNotice: (Boolean) -> Unit,
    onWipeAllData: () -> Unit,
    onCheckRenderHealth: () -> Unit,
    onConnectRenderOwner: (String) -> Unit,
    onConnectRenderInvite: (String) -> Unit,
    onSyncRenderPending: () -> Unit,
    onDisconnectRender: () -> Unit,
) {
    var showWipeDialog by remember { mutableStateOf(false) }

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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Text(
                        text = "Vault & Security",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Keys, ephemeral relay inspector, devices & audit status",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Profile Identity Card
            state.currentUser?.let { me ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                InitialsAvatar(username = me.username, size = 50.dp, highlightRing = true)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("@${me.username}", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        text = if (state.isHardwareKeystoreBacked) "Role: ${me.role} · Android Keystore" else "Role: ${me.role} · Test Key Provider",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Surface(
                                color = ObsidianBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("Identity fingerprint", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = me.fingerprint,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = AmethystPrimary,
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EncryptionPill(
                                    label = if (state.recoveryVaultExists) "Recovery vault sealed" else "No recovery vault",
                                    verified = state.recoveryVaultExists,
                                )
                                EncryptionPill(
                                    label = "Cloud backup OFF",
                                    verified = true,
                                )
                            }
                        }
                    }
                }
            }

            // Render Live Sync Panel
            item {
                RenderSyncCard(
                    state = state,
                    onCheckHealth = onCheckRenderHealth,
                    onConnectOwner = onConnectRenderOwner,
                    onConnectWithInvite = onConnectRenderInvite,
                    onSyncPending = onSyncRenderPending,
                    onDisconnect = onDisconnectRender,
                )
            }

            // Live Ephemeral Relay Inspector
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
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.HourglassTop, contentDescription = null, tint = AmethystPrimary)
                            Text("Ephemeral relay inspector", style = MaterialTheme.typography.titleLarge)
                        }
                        Text(
                            "Live view of what the Render backend holds right now: strictly ciphertext envelopes with a 7-day max TTL and zero permanent history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            color = ObsidianBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state.relaySnapshot.isEmpty()) {
                                    Text(
                                        "0 pending envelopes in relay queue. All acknowledged messages have been permanently purged from server storage.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VerifiedEmerald,
                                    )
                                } else {
                                    state.relaySnapshot.forEach { env ->
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                "${env.messageId} · ${formatRemainingTtl(env.expiresAtMs)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = AmberCaution,
                                            )
                                            Text(
                                                "ct: ${env.encryptedPayload.ciphertextB64.take(36)}…",
                                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp, fontFamily = JetBrainsMonoFontFamily),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        HorizontalDivider(color = HairlineSubtle)
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onAckAllRelay,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("ack_all_relay_button"),
                            ) {
                                Icon(Icons.Outlined.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ACK & purge")
                            }
                            OutlinedButton(
                                onClick = onPurgeExpired,
                                modifier = Modifier.height(48.dp).testTag("purge_expired_button"),
                            ) {
                                Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Clean TTL")
                            }
                        }
                    }
                }
            }

            // Local Encrypted Room SQLite Inspector
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Storage, contentDescription = null, tint = VerifiedEmerald)
                            Text("Local encrypted SQLite rows", style = MaterialTheme.typography.titleLarge)
                        }
                        Text(
                            "Preview of raw message rows stored in Room — encrypted with your Android Keystore AES-256-GCM key before hitting disk.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        state.localDbInspectorRows.take(3).forEach { row ->
                            Surface(
                                color = ObsidianBg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, HairlineSubtle),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(row.messageId, style = MaterialTheme.typography.labelSmall, color = AmethystPrimary)
                                    Text(
                                        "ct: ${row.ciphertextPreview}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp, fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        "iv: ${row.ivPreview.take(18)} · aad: ${row.aad.take(28)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.5.sp, fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Devices & Sessions
            item {
                Text(
                    text = "Registered devices",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(top = 4.dp),
                )
            }
            items(devices, key = { it.deviceId }) { dev ->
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
                        Icon(
                            imageVector = Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = if (dev.isRevoked) CrimsonAlert else AmethystPrimary,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${dev.deviceName}${if (dev.isCurrentDevice) " (this device)" else ""}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = "${dev.platform} · ${if (dev.isRevoked) "Revoked" else "Active ${formatRelativeTime(dev.lastActiveMs)}"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dev.isRevoked) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!dev.isCurrentDevice && !dev.isRevoked) {
                            OutlinedButton(
                                onClick = { onRevokeDevice(dev.deviceId) },
                                modifier = Modifier.height(48.dp).testTag("revoke_device_${dev.deviceId}"),
                            ) { Text("Revoke", color = CrimsonAlert) }
                        }
                    }
                }
            }

            // Honest Cryptographic Protocol Status
            item {
                Text(
                    text = "Cryptographic protocol status",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(top = 6.dp),
                )
            }
            items(CryptoCapabilitiesCatalog.items, key = { it.id }) { cap ->
                val done = cap.status == ProtocolStatusLevel.IMPLEMENTED
                Surface(
                    color = if (done) VerifiedEmeraldContainer.copy(alpha = 0.45f) else AmberContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        if (done) VerifiedEmerald.copy(alpha = 0.30f) else AmberCaution.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = if (done) Icons.Outlined.VerifiedUser else Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = if (done) VerifiedEmerald else AmberCaution,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    cap.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (done) "ACTIVE" else "BOUNDARY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (done) VerifiedEmerald else AmberCaution,
                                )
                            }
                            Text(cap.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(cap.standard, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f))
                        }
                    }
                }
            }

            // Metadata-Only Audit Log Preview
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = AmethystPrimary, modifier = Modifier.size(18.dp))
                            Text("Zero-plaintext audit log", style = MaterialTheme.typography.titleMedium)
                        }
                        state.auditLogs.take(5).forEach { entry ->
                            Text(
                                text = "${entry.eventType} · actor=${entry.actorHashPrefix} · ${entry.outcome}",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp, fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Privacy Toggles & Vault Wipe
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Generic push notifications", style = MaterialTheme.typography.titleSmall)
                                Text("Show only \"You have a new private message.\"", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = state.genericNotificationsOnly, onCheckedChange = onToggleGenericNotifications)
                        }
                        HorizontalDivider(color = HairlineSubtle, modifier = Modifier.padding(vertical = 10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Screenshot notice", style = MaterialTheme.typography.titleSmall)
                                Text("Warn in chat when capturing sensitive screens", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = state.screenshotNoticeEnabled, onCheckedChange = onToggleScreenshotNotice)
                        }
                        HorizontalDivider(color = HairlineSubtle, modifier = Modifier.padding(vertical = 10.dp))
                        OutlinedButton(
                            onClick = { showWipeDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
                            border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("wipe_vault_button"),
                        ) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Wipe local vault & reset")
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(64.dp)) }
        }
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            containerColor = CrimsonContainer,
            title = { Text("Wipe local encrypted vault?") },
            text = { Text("This deletes all encrypted messages, posts, invites, and local records from this device and returns to onboarding.") },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeDialog = false
                        onWipeAllData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                ) { Text("Wipe everything") }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) { Text("Cancel") }
            },
        )
    }
}
