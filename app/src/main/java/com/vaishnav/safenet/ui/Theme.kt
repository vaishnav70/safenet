package com.vaishnav.safenet.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

val Teal = Color(0xFF0E7C7B)
val TealDark = Color(0xFF0A5E5D)
val TealSoft = Color(0xFFE3F2F1)
val Ink = Color(0xFF12312F)
val Danger = Color(0xFFC62828)
val Amber = Color(0xFFEF8F00)

private val LightColors = lightColorScheme(
    primary = Teal, onPrimary = Color.White,
    primaryContainer = TealSoft, onPrimaryContainer = Ink,
    secondary = TealDark, background = Color(0xFFF7FAFA),
    surface = Color.White, onSurface = Ink, onBackground = Ink,
    error = Danger
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FC3C0), onPrimary = Color(0xFF062B2A),
    primaryContainer = Color(0xFF0E3B3A), onPrimaryContainer = Color(0xFFD7F0EE),
    background = Color(0xFF0C1716), surface = Color(0xFF132120),
    onSurface = Color(0xFFE6F2F1), onBackground = Color(0xFFE6F2F1),
    error = Color(0xFFFF8A80)
)
private val HighContrastColors = lightColorScheme(
    primary = Color(0xFF004D4C), onPrimary = Color.White,
    primaryContainer = Color.White, onPrimaryContainer = Color.Black,
    background = Color.White, surface = Color.White,
    onSurface = Color.Black, onBackground = Color.Black, error = Color(0xFFB71C1C)
)

@Composable
fun SafeNetTheme(largeText: Boolean, highContrast: Boolean, content: @Composable () -> Unit) {
    val colors = when {
        highContrast -> HighContrastColors
        isSystemInDarkTheme() -> DarkColors
        else -> LightColors
    }
    val scale = if (largeText) 1.25f else 1f
    val base = Typography()
    fun TextStyle.scaled() = copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)
    val typography = Typography(
        displaySmall = base.displaySmall.scaled(), headlineMedium = base.headlineMedium.scaled(),
        headlineSmall = base.headlineSmall.scaled(), titleLarge = base.titleLarge.scaled(),
        titleMedium = base.titleMedium.scaled(), bodyLarge = base.bodyLarge.scaled(),
        bodyMedium = base.bodyMedium.scaled(), labelLarge = base.labelLarge.scaled()
    )
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
