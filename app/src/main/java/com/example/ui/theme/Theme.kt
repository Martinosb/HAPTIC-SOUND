package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = BrightPurple,
    onPrimary = DeepIndigo,
    primaryContainer = NeonPurple,
    onPrimaryContainer = Color.White,
    secondary = SoftCyan,
    onSecondary = DeepCyan,
    secondaryContainer = NeonCyan,
    onSecondaryContainer = Color(0xFF00686F),
    tertiary = SoftPink,
    onTertiary = DeepPink,
    tertiaryContainer = AccentPink,
    onTertiaryContainer = Color.White,
    background = DarkCharcoal,
    onBackground = Color(0xFFE5E2E1),
    surface = DarkCharcoal,
    onSurface = Color(0xFFE5E2E1),
    surfaceVariant = SurfaceContainer,
    onSurfaceVariant = OnSurfaceVariantColor,
    outline = DetailOutline
)

private val LightColorScheme = DarkColorScheme // Default to premium dark theme for the music player experience

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Force premium dark mode for music experience
    dynamicColor: Boolean = false, // Use our highly artistic neon theme by default
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else DarkColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
