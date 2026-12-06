package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val VenushanDarkColorScheme = darkColorScheme(
    primary = CyberCyan,
    onPrimary = DarkOnPrimary,
    primaryContainer = ObsidianSurfaceVariant,
    onPrimaryContainer = CyberCyan,
    secondary = NeonEmerald,
    onSecondary = DarkOnPrimary,
    secondaryContainer = Color(0xFF0A2A20),
    onSecondaryContainer = NeonEmerald,
    tertiary = CyberViolet,
    onTertiary = DarkTextPrimary,
    background = ObsidianBg,
    onBackground = DarkTextPrimary,
    surface = ObsidianSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = ObsidianCardBorder,
    error = CoralAlert
)

private val VenushanLightColorScheme = lightColorScheme(
    primary = TealCyan,
    onPrimary = LightOnPrimary,
    primaryContainer = Color(0xFFD5F3F7),
    onPrimaryContainer = Color(0xFF00363E),
    secondary = EmeraldDeep,
    onSecondary = LightOnPrimary,
    secondaryContainer = Color(0xFFD7F7E5),
    onSecondaryContainer = Color(0xFF00381C),
    tertiary = IndigoAccent,
    onTertiary = LightOnPrimary,
    background = IceBg,
    onBackground = LightTextPrimary,
    surface = IceSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = IceSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = Color(0xFFCBD5E1),
    error = CoralAlert
)

val VenushanShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun VenushanTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) VenushanDarkColorScheme else VenushanLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VenushanTypography,
        shapes = VenushanShapes,
        content = content
    )
}
