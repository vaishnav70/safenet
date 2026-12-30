package com.vaishnav.safenet.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

// SafeNet palette (2.0.0 contrast pass): navy + glass + teal/mint.
// Text pairs target WCAG AA (>=4.5:1 body, >=3:1 large/UI) in both themes.
val NavyDeep = Color(0xFF071A30)
val NavyMid = Color(0xFF0A2440)
val NavyTeal = Color(0xFF06202B)
val Teal = Color(0xFF14B8A6)
val TealDark = Color(0xFF0F766E)
val TealSoft = Color(0xFF123B3D)
val Mint = Color(0xFF5EEAD4)
val Ink = Color(0xFFEEF6FB)
val Muted = Color(0xFFC7DCEA)
val Danger = Color(0xFFD92D20)
val Amber = Color(0xFFFDB022)

/** Glass card fill (white ~10%) and hairline (white ~16%) from the prototype. */
val GlassFill = Color.White.copy(alpha = 0.14f)
val GlassFillStrong = Color.White.copy(alpha = 0.20f)
val GlassLine = Color.White.copy(alpha = 0.32f)
/** Stronger hairline for hero / map cards that must read over the gradient. */
val GlassBorderStrong = Mint.copy(alpha = 0.45f)
/** Soft danger / amber fills for alert chips and countdown cards. */
val DangerSoft = Danger.copy(alpha = 0.18f)
val AmberSoft = Amber.copy(alpha = 0.18f)
/** Teal accent gradient for primary action surfaces. */
val TealGradient = listOf(Teal, TealDark)
/** Hero gradient stops (slightly lifted navy into teal-navy). */
val HeroGradient = listOf(NavyMid, NavyTeal)

/** Prototype corner radii: soft glass cards, pill chips. */
val SafeNetShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Vertical navy gradient stops used behind every screen. */
val SafeNetGradient = listOf(NavyDeep, NavyMid, NavyTeal)

private val PrototypeColors = darkColorScheme(
    primary = Color(0xFF0B6B5E),
    onPrimary = Color.White,
    primaryContainer = TealDark,
    onPrimaryContainer = Ink,
    secondary = Mint,
    onSecondary = NavyDeep,
    secondaryContainer = Color(0xFF134E4A),
    onSecondaryContainer = Mint,
    tertiary = Amber,
    onTertiary = NavyDeep,
    background = NavyDeep,
    onBackground = Ink,
    // Solid glass-tinted surface so dialogs/menus stay readable over the gradient.
    surface = Color(0xFF0D2A44),
    onSurface = Ink,
    surfaceVariant = Color(0xFF12314D),
    onSurfaceVariant = Muted,
    surfaceTint = Teal,
    outline = GlassLine,
    outlineVariant = Color.White.copy(alpha = 0.22f),
    error = Danger,
    onError = Color.White,
    errorContainer = Color(0xFF5A1A16),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black.copy(alpha = 0.62f)
)

private val HighContrastColors = lightColorScheme(
    primary = Color(0xFF004D4C), onPrimary = Color.White,
    primaryContainer = Color.White, onPrimaryContainer = Color.Black,
    secondary = Color(0xFF004D4C), onSecondary = Color.White,
    background = Color.White, surface = Color.White,
    surfaceVariant = Color.White, onSurfaceVariant = Color.Black,
    onSurface = Color.Black, onBackground = Color.Black,
    outline = Color.Black, error = Color(0xFFB71C1C), onError = Color.White
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B5F57), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF04211D),
    secondary = TealDark, onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7F0EA), onSecondaryContainer = Color(0xFF06302B),
    tertiary = Color(0xFFB54708), onTertiary = Color.White,
    background = Color(0xFFF2F7F5), onBackground = Color(0xFF0B2530),
    surface = Color.White, onSurface = Color(0xFF0B2530),
    surfaceVariant = Color(0xFFDCEBE6), onSurfaceVariant = Color(0xFF2F4F5A),
    surfaceTint = TealDark,
    outline = Color(0xFF6FA89E), outlineVariant = Color(0xFFA8C8C0),
    error = Color(0xFFB42318), onError = Color.White,
    errorContainer = Color(0xFFFEE4E2), onErrorContainer = Color(0xFF7A271A)
)

@Composable
fun SafeNetTheme(
    largeText: Boolean,
    highContrast: Boolean,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    // User-chosen Light / Dark / System; high contrast overrides both.
    val colors = when {
        highContrast -> HighContrastColors
        darkTheme -> PrototypeColors
        else -> LightColors
    }
    val scale = if (largeText) 1.25f else 1f
    val base = Typography()
    fun TextStyle.scaled() = copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)
    val typography = Typography(
        displayLarge = base.displayLarge.scaled(),
        displayMedium = base.displayMedium.scaled(),
        displaySmall = base.displaySmall.scaled(),
        headlineLarge = base.headlineLarge.scaled(),
        headlineMedium = base.headlineMedium.scaled(),
        headlineSmall = base.headlineSmall.scaled(),
        titleLarge = base.titleLarge.scaled(),
        titleMedium = base.titleMedium.scaled(),
        titleSmall = base.titleSmall.scaled(),
        bodyLarge = base.bodyLarge.scaled(),
        bodyMedium = base.bodyMedium.scaled(),
        bodySmall = base.bodySmall.scaled(),
        labelLarge = base.labelLarge.scaled(),
        labelMedium = base.labelMedium.scaled(),
        labelSmall = base.labelSmall.scaled()
    )
    MaterialTheme(colorScheme = colors, typography = typography, shapes = SafeNetShapes, content = content)
}
