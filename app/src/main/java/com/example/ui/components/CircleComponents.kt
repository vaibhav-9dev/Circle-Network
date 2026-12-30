package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmethystContainer
import com.example.ui.theme.AmethystPrimary
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.CipherBlue
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun InitialsAvatar(
    username: String,
    size: Dp = 42.dp,
    highlightRing: Boolean = false,
    accent: Color = AmethystPrimary,
) {
    val initials = username
        .removePrefix("@")
        .split(".", "_", " ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "C" }

    val ringModifier = if (highlightRing) {
        Modifier
            .border(
                width = 2.dp,
                brush = Brush.linearGradient(listOf(AmethystPrimary, CipherBlue)),
                shape = CircleShape,
            )
            .padding(3.dp)
    } else {
        Modifier
            .border(width = 1.dp, color = HairlineBorder, shape = CircleShape)
    }

    Box(
        modifier = Modifier
            .size(size)
            .then(ringModifier)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.28f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
    }
}

@Composable
fun EncryptionPill(
    modifier: Modifier = Modifier,
    label: String = "E2EE",
    verified: Boolean = true,
) {
    val bg = if (verified) VerifiedEmeraldContainer else AmethystContainer
    val fg = if (verified) VerifiedEmerald else AmethystPrimary
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (verified) Icons.Outlined.VerifiedUser else Icons.Outlined.Lock,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun RelayStatusChip(
    pendingCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isClear = pendingCount == 0
    val bg = if (isClear) VerifiedEmeraldContainer else AmberContainer
    val fg = if (isClear) VerifiedEmerald else AmberCaution
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = bg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (isClear) Icons.Outlined.VerifiedUser else Icons.Rounded.HourglassTop,
                contentDescription = "Ephemeral relay status",
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (isClear) {
                    "Relay queue clear · Zero history on server"
                } else {
                    "$pendingCount encrypted payload(s) queued · 7d max TTL"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Inspect",
                style = MaterialTheme.typography.labelSmall,
                color = fg,
            )
        }
    }
}

fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val diff = (nowMs - timestampMs).coerceAtLeast(0L)
    val mins = diff / 60_000L
    val hours = diff / 3_600_000L
    val days = diff / 86_400_000L
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m"
        hours < 24 -> "${hours}h"
        days < 7 -> "${days}d"
        else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
    }
}

fun formatRemainingTtl(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val remaining = (expiresAtMs - nowMs).coerceAtLeast(0L)
    val hours = remaining / 3_600_000L
    val days = hours / 24L
    return when {
        remaining == 0L -> "Expired"
        days >= 1 -> "${days}d ${hours % 24}h left"
        hours >= 1 -> "${hours}h left"
        else -> "${(remaining / 60_000L).coerceAtLeast(1)}m left"
    }
}
