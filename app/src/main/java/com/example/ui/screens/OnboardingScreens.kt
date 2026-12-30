package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.AuthMode
import com.example.ui.CircleUiState
import com.example.ui.OnboardingStep
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg

@Composable
fun OnboardingFlow(
    state: CircleUiState,
    onStartMode: (AuthMode) -> Unit,
    onBack: (OnboardingStep) -> Unit,
    onUsernameChange: (String) -> Unit,
    onDeviceNameChange: (String) -> Unit,
    onInviteTokenChange: (String) -> Unit,
    onProceedFromIdentity: () -> Unit,
    onRecoveryConfirmedChange: (Boolean) -> Unit,
    onFinish: () -> Unit,
    onCopied: () -> Unit,
) {
    when (state.onboardingStep) {
        OnboardingStep.WELCOME -> WelcomeScreen(
            onCreateCircle = { onStartMode(AuthMode.OWNER_BOOTSTRAP) },
            onJoinWithInvite = { onStartMode(AuthMode.INVITE_JOIN) },
        )
        OnboardingStep.IDENTITY -> IdentityStepScreen(
            state = state,
            onBack = { onBack(OnboardingStep.WELCOME) },
            onUsernameChange = onUsernameChange,
            onDeviceNameChange = onDeviceNameChange,
            onInviteTokenChange = onInviteTokenChange,
            onContinue = onProceedFromIdentity,
        )
        OnboardingStep.RECOVERY, OnboardingStep.COMPLETE -> RecoveryStepScreen(
            state = state,
            onBack = { onBack(OnboardingStep.IDENTITY) },
            onConfirmedChange = onRecoveryConfirmedChange,
            onFinish = onFinish,
            onCopied = onCopied,
        )
    }
}

@Composable
private fun WelcomeScreen(
    onCreateCircle: () -> Unit,
    onJoinWithInvite: () -> Unit,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_circle_hero_1798643040308)
    } else null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        AsyncImage(
            model = R.drawable.img_circle_hero_1798643040308,
            contentDescription = "Circle abstract glass rings",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to ObsidianBg.copy(alpha = 0.25f),
                        0.45f to ObsidianBg.copy(alpha = 0.65f),
                        0.82f to ObsidianBg.copy(alpha = 0.96f),
                        1.0f to ObsidianBg,
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp)
                .widthIn(max = 520.dp)
                .align(Alignment.BottomCenter),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, HairlineBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = AmethystPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Invite-only · Zero server history",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "CIRCLE",
                style = MaterialTheme.typography.displayLarge.copy(letterSpacing = 6.sp),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Your friends. Your space. Your privacy.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Messages encrypt on your device, pass through an ephemeral relay, and disappear after delivery. No ads. No public discovery.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            Spacer(modifier = Modifier.height(34.dp))

            Button(
                onClick = onCreateCircle,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("create_circle_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text("Create owner circle", style = MaterialTheme.typography.labelLarge)
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onJoinWithInvite,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("join_invite_button"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
            ) {
                Text(
                    "Join with invite token",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

@Composable
private fun IdentityStepScreen(
    state: CircleUiState,
    onBack: () -> Unit,
    onUsernameChange: (String) -> Unit,
    onDeviceNameChange: (String) -> Unit,
    onInviteTokenChange: (String) -> Unit,
    onContinue: () -> Unit,
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AmethystPrimary,
        unfocusedBorderColor = HairlineBorder,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        focusedTextColor = MaterialTheme.colorScheme.onBackground,
        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("onboarding_back_button"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "STEP 1 OF 2 · IDENTITY",
            style = MaterialTheme.typography.labelMedium,
            color = AmethystPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (state.authMode == AuthMode.OWNER_BOOTSTRAP) {
                "Set up your private circle"
            } else {
                "Redeem invitation token"
            },
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Choose a handle — real names are never required. Your identity keys are generated locally inside Android Keystore.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(28.dp))

        if (state.authMode == AuthMode.INVITE_JOIN) {
            OutlinedTextField(
                value = state.draftInviteToken,
                onValueChange = onInviteTokenChange,
                label = { Text("Single-use invite token") },
                placeholder = { Text("CRC-XXXX-XXXX-XXXX-XXXX") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                colors = fieldColors,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("invite_token_input"),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        OutlinedTextField(
            value = state.draftUsername,
            onValueChange = onUsernameChange,
            label = { Text("Username handle") },
            placeholder = { Text("your.handle") },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("username_input"),
        )

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = state.draftDeviceName,
            onValueChange = onDeviceNameChange,
            label = { Text("Device label (optional)") },
            placeholder = { Text("My Android phone") },
            singleLine = true,
            colors = fieldColors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("device_name_input"),
        )

        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = AmethystPrimary,
                    modifier = Modifier.size(20.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Hardware-isolated identity",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Private keys never leave this device. Cloud Auto Backup is disabled for your local encrypted SQLite database.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (state.onboardingError != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = state.onboardingError,
                style = MaterialTheme.typography.bodySmall,
                color = CrimsonAlert,
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("identity_continue_button"),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("Generate recovery key", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RecoveryStepScreen(
    state: CircleUiState,
    onBack: () -> Unit,
    onConfirmedChange: (Boolean) -> Unit,
    onFinish: () -> Unit,
    onCopied: () -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "STEP 2 OF 2 · RECOVERY KEY",
            style = MaterialTheme.typography.labelMedium,
            color = AmethystPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Save your 256-bit recovery key",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Your backup vault is encrypted locally using PBKDF2-HMAC-SHA256 (120,000 iterations) + AES-256-GCM. Circle administrators never receive this key.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(22.dp))

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, AmethystPrimary.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = AmethystPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Personal recovery key",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = state.draftRecoveryKey,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.testTag("recovery_key_text"),
                )
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Circle Recovery Key", state.draftRecoveryKey))
                        onCopied()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("copy_recovery_key_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Copy recovery key")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Surface(
            color = AmberContainer.copy(alpha = 0.7f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = "Warning",
                    tint = AmberCaution,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "If you lose all registered devices and this recovery key, your encrypted messages and backup cannot be recovered by anyone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onConfirmedChange(!state.recoveryConfirmed) }
                .padding(vertical = 8.dp)
                .testTag("confirm_recovery_checkbox"),
        ) {
            Checkbox(
                checked = state.recoveryConfirmed,
                onCheckedChange = onConfirmedChange,
                colors = CheckboxDefaults.colors(checkedColor = AmethystPrimary),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "I have securely saved my recovery key offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        if (state.onboardingError != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.onboardingError,
                style = MaterialTheme.typography.bodySmall,
                color = CrimsonAlert,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        Button(
            onClick = onFinish,
            enabled = !state.isFinishingOnboarding,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("enter_circle_button"),
            shape = RoundedCornerShape(16.dp),
        ) {
            if (state.isFinishingOnboarding) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (state.authMode == AuthMode.INVITE_JOIN) "Verifying invite…" else "Setting up…",
                    style = MaterialTheme.typography.labelLarge,
                )
            } else {
                Text("Enter Circle", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
