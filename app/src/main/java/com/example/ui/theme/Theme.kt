package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioCyan,
    onPrimary = StudioOnCyan,
    primaryContainer = StudioCyanContainer,
    onPrimaryContainer = StudioCyanBright,
    secondary = StudioAmber,
    onSecondary = StudioOnAmber,
    secondaryContainer = StudioAmberContainer,
    onSecondaryContainer = StudioAmber,
    tertiary = StudioEmerald,
    onTertiary = StudioMidnight,
    tertiaryContainer = StudioEmeraldContainer,
    onTertiaryContainer = StudioEmerald,
    background = StudioMidnight,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLow = StudioDeepNavy,
    surfaceContainer = StudioSurface,
    surfaceContainerHigh = StudioSurfaceElevated,
    surfaceContainerHighest = StudioSurfaceHighest,
    outline = StudioOutline,
    outlineVariant = StudioOutline.copy(alpha = 0.45f),
    error = StudioCoral,
    onError = StudioMidnight,
    errorContainer = StudioCoralContainer,
    onErrorContainer = StudioCoral,
)

private val StudioLightColorScheme = lightColorScheme(
    primary = StudioLightPrimary,
    onPrimary = StudioLightSurface,
    primaryContainer = StudioLightPrimaryContainer,
    onPrimaryContainer = StudioLightTextPrimary,
    secondary = StudioAmber,
    onSecondary = StudioOnAmber,
    secondaryContainer = StudioAmberContainer.copy(alpha = 0.14f),
    onSecondaryContainer = StudioOnAmber,
    tertiary = StudioEmerald,
    onTertiary = StudioLightSurface,
    background = StudioLightBg,
    onBackground = StudioLightTextPrimary,
    surface = StudioLightSurface,
    onSurface = StudioLightTextPrimary,
    surfaceVariant = StudioLightSurfaceVariant,
    onSurfaceVariant = StudioLightTextSecondary,
    surfaceContainerLow = StudioLightBg,
    surfaceContainer = StudioLightSurface,
    surfaceContainerHigh = StudioLightSurfaceVariant,
    outline = StudioLightOutline,
    outlineVariant = StudioLightOutline.copy(alpha = 0.5f),
    error = StudioCoral,
    onError = StudioLightSurface,
)

val ZirnevisShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ZirnevisTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ZirnevisTypography,
        shapes = ZirnevisShapes,
        content = content,
    )
}
