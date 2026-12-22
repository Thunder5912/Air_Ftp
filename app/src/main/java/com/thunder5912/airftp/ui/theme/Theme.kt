package com.thunder5912.airftp.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class AirFtpSemanticColors(
    val signalLive: Color,
    val signalLiveContainer: Color,
    val onSignalLiveContainer: Color,
    val signalAmber: Color,
    val signalAmberContainer: Color,
    val onSignalAmberContainer: Color,
    val consoleSurface: Color,
    val hairline: Color
)

private val LightSemanticColors = AirFtpSemanticColors(
    signalLive = LightSignalLive,
    signalLiveContainer = LightSignalLiveContainer,
    onSignalLiveContainer = LightOnSignalLiveContainer,
    signalAmber = LightSignalAmber,
    signalAmberContainer = LightSignalAmberContainer,
    onSignalAmberContainer = LightOnSignalAmberContainer,
    consoleSurface = Color(0xFF0F172A),
    hairline = LightOutlineVariant
)

private val DarkSemanticColors = AirFtpSemanticColors(
    signalLive = DarkSignalLive,
    signalLiveContainer = DarkSignalLiveContainer,
    onSignalLiveContainer = DarkOnSignalLiveContainer,
    signalAmber = DarkSignalAmber,
    signalAmberContainer = DarkSignalAmberContainer,
    onSignalAmberContainer = DarkOnSignalAmberContainer,
    consoleSurface = Color(0xFF060A12),
    hairline = DarkOutlineVariant
)

val LocalAirFtpColors = staticCompositionLocalOf { DarkSemanticColors }

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

private val AirFtpShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AirFtpTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semantic = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalAirFtpColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AirFtpTypography,
            shapes = AirFtpShapes,
            content = content
        )
    }
}
