package com.alba.assistant.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ALBA "Dawn" — the Phase 10 identity (2026-12-10). Her name
 * IS the design language: a deep ink night, warm off-white
 * text, and one dawn-amber accent; rose and violet live only
 * in her ring and signature gradients, the way dawn colors
 * live only at the horizon. Surfaces are borderless and
 * elevated by tone, not by hairlines — the Linear/Notion
 * lesson Phase 9 missed. Motion stays compositor-only.
 *
 * The Nebula* names remain as the token handles the codebase
 * already speaks; their values are the Dawn palette now.
 */
val NebulaBackground = Color(0xFF07090F)
val NebulaSurface = Color(0xFF10141D)
val NebulaSurfaceVariant = Color(0xFF1A202E)
val NebulaPrimary = Color(0xFFFFB86B)
val NebulaGlow = Color(0xFFFF8FA3)
val NebulaAccent = Color(0xFF8B7CFF)
val NebulaOnSurface = Color(0xFFF4F1EA)

val DawnSuccess = Color(0xFF4ADE80)
val DawnWarning = Color(0xFFFBBF24)
val DawnError = Color(0xFFFF7A7A)

/** Divider tone — separators only, never card edges. */
val HoloBorder = Color(0x0FFFFFFF)

/** The dawn trio — ring and signature gradients only. */
val HoloGradientColors = listOf(NebulaPrimary, NebulaGlow, NebulaAccent, NebulaPrimary)

/** Sweep brush for her ring: amber → rose → violet → amber. */
fun holoSweepBrush(): Brush = Brush.sweepGradient(HoloGradientColors)

/** Linear brush for signature fills (the voice orb, her talk button). */
fun holoLinearBrush(): Brush = Brush.linearGradient(
    listOf(NebulaPrimary, NebulaGlow, NebulaAccent),
)

private val AlbaColorScheme = darkColorScheme(
    primary = NebulaPrimary,
    onPrimary = Color(0xFF2A1503),
    secondary = NebulaGlow,
    tertiary = NebulaAccent,
    background = NebulaBackground,
    onBackground = NebulaOnSurface,
    surface = NebulaSurface,
    onSurface = NebulaOnSurface,
    surfaceVariant = NebulaSurfaceVariant,
    error = DawnError,
)

/** The Dawn type scale: fewer sizes, clearer weights, air around titles. */
private val AlbaTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 21.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

private val AlbaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun AlbaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AlbaColorScheme,
        shapes = AlbaShapes,
        typography = AlbaTypography,
        content = content,
    )
}
