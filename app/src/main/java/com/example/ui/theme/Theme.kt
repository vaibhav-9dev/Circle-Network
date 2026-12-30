package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CircleDarkColorScheme = darkColorScheme(
    primary = AmethystPrimary,
    onPrimary = AmethystOnPrimary,
    primaryContainer = AmethystContainer,
    onPrimaryContainer = AmethystOnContainer,
    secondary = CipherBlue,
    onSecondary = ObsidianBg,
    secondaryContainer = CipherBlueContainer,
    onSecondaryContainer = ChalkText,
    tertiary = VerifiedEmerald,
    onTertiary = ObsidianBg,
    tertiaryContainer = VerifiedEmeraldContainer,
    onTertiaryContainer = ChalkText,
    error = CrimsonAlert,
    onError = ObsidianBg,
    errorContainer = CrimsonContainer,
    onErrorContainer = ChalkText,
    background = ObsidianBg,
    onBackground = ChalkText,
    surface = MidnightSurface,
    onSurface = ChalkText,
    surfaceVariant = SmokedSlate,
    onSurfaceVariant = MistText,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = GraphiteCard,
    surfaceContainerHigh = SmokedSlate,
    surfaceContainerHighest = HairlineBorder,
    outline = HairlineBorder,
    outlineVariant = HairlineSubtle,
)

val CircleShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CircleTheme(
    content: @Composable () -> Unit,
) {
    // Circle is intentionally dark-only minimalist charcoal per product identity.
    MaterialTheme(
        colorScheme = CircleDarkColorScheme,
        typography = CircleTypography,
        shapes = CircleShapes,
        content = content,
    )
}
