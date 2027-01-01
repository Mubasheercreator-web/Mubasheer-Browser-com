package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val MubasheerDarkColorScheme = darkColorScheme(
    primary = MubasheerBlue,
    onPrimary = TextPrimary,
    primaryContainer = MubasheerBlueContainer,
    onPrimaryContainer = OnMubasheerBlueContainer,
    secondary = OfflineEmerald,
    onSecondary = TextPrimary,
    secondaryContainer = OfflineEmeraldContainer,
    onSecondaryContainer = OnOfflineEmeraldContainer,
    tertiary = MubasheerCyan,
    onTertiary = SplashDeepNavy,
    tertiaryContainer = WarmAmberContainer,
    onTertiaryContainer = TextPrimary,
    background = MidnightBg,
    onBackground = TextPrimary,
    surface = SlateHeader,
    onSurface = TextPrimary,
    surfaceVariant = ReaderSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = SplashDeepNavy,
    surfaceContainerLow = SlateHeader,
    surfaceContainer = ReaderSurface,
    surfaceContainerHigh = InputSurface,
    surfaceContainerHighest = HighestSurface,
    outline = SubtleBorder,
    outlineVariant = StrongBorder,
    error = DangerCoral,
    onError = TextPrimary,
    errorContainer = DangerCoralContainer,
    onErrorContainer = TextPrimary,
)

private val MubasheerLightColorScheme = lightColorScheme(
    primary = MubasheerBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE9FF),
    onPrimaryContainer = Color(0xFF0A2E6E),
    secondary = OfflineEmerald,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2F3E3),
    onSecondaryContainer = Color(0xFF0A3F28),
    tertiary = MubasheerCobalt,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF0D1),
    onTertiaryContainer = Color(0xFF533A05),
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = LightInputSurface,
    surfaceContainerHighest = Color(0xFFDFE6F2),
    outline = LightBorder,
    outlineVariant = Color(0xFFBAC6D8),
    error = DangerCoral,
    onError = Color.White,
    errorContainer = Color(0xFFFDE2E2),
    onErrorContainer = Color(0xFF7A1E1E),
)

val MubasheerShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun MubasheerTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) MubasheerDarkColorScheme else MubasheerLightColorScheme,
        typography = MubasheerTypography,
        shapes = MubasheerShapes,
        content = content,
    )
}
