package com.alba.assistant.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ALBA Neon Matte identity: deep ink surfaces, calm off-white text,
 * and restrained electric violet/cyan accents. Neon is an accent
 * treatment, not a full-screen effect: reserve glow for active
 * controls, voice feedback and selected navigation. Keep surfaces
 * matte, text contrast high, and gradients low-intensity.
 */
val NebulaBackground = Color(0xFF07090F)
val NebulaSurface = Color(0xFF10141D)
val NebulaSurfaceVariant = Color(0xFF1A202E)
val NebulaPrimary = Color(0xFFAA91FF)
val NebulaGlow = Color(0xFF75D9EE)
val NebulaAccent = Color(0xFFCE91F5)
val NebulaOnSurface = Color(0xFFF4F1EA)

val NeonMatteSuccess = Color(0xFF69DDA8)
val NeonMatteWarning = Color(0xFFECC477)
val NeonMatteError = Color(0xFFFF858F)

/** Divider tone — separators only, never card edges. */
val HoloBorder = Color(0x187D9CFF)

/** Restrained neon trio — ring and signature gradients only. */
val HoloGradientColors = listOf(NebulaPrimary, NebulaGlow, NebulaAccent, NebulaPrimary)

/** Sweep brush for her ring: violet → cyan → lilac → violet. */
fun holoSweepBrush(): Brush = Brush.sweepGradient(HoloGradientColors)

/** Linear brush for signature fills (the voice orb, her talk button). */
fun holoLinearBrush(): Brush = Brush.linearGradient(
    listOf(NebulaPrimary, NebulaGlow, NebulaAccent),
)

private val AlbaDarkColorScheme = darkColorScheme(
    primary = NebulaPrimary,
    onPrimary = Color(0xFF241632),
    secondary = NebulaGlow,
    onSecondary = Color(0xFF08232A),
    tertiary = NebulaAccent,
    background = NebulaBackground,
    onBackground = NebulaOnSurface,
    surface = NebulaSurface,
    onSurface = NebulaOnSurface,
    surfaceVariant = NebulaSurfaceVariant,
    onSurfaceVariant = Color(0xFFD0CADB),
    outline = Color(0xFF596174),
    outlineVariant = Color(0xFF303849),
    error = NeonMatteError,
    onError = Color(0xFF3B0710),
)

private val AlbaLightColorScheme = lightColorScheme(
    primary = Color(0xFF6846B1),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF087E91),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF9655B7),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F5FA),
    onBackground = Color(0xFF201C29),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF201C29),
    surfaceVariant = Color(0xFFEEEAF5),
    onSurfaceVariant = Color(0xFF4D4658),
    outline = Color(0xFF827A8C),
    outlineVariant = Color(0xFFD8D2E2),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
)

/** The NeonMatte type scale: fewer sizes, clearer weights, air around titles. */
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
    val colorScheme = if (isSystemInDarkTheme()) {
        AlbaDarkColorScheme
    } else {
        AlbaLightColorScheme
    }
    MaterialTheme(
        colorScheme = colorScheme,
        shapes = AlbaShapes,
        typography = AlbaTypography,
        content = content,
    )
}

/** Neon Matte page backdrop: deep ink with a violet-to-cyan
 *  breath at the top, matte everywhere else (Hassan 2026-12-14). */
@Composable
fun neonMatteBackdrop(): Brush {
    val dark = isSystemInDarkTheme()
    return if (dark) {
        Brush.verticalGradient(
            listOf(Color(0xFF14102B), NebulaBackground, Color(0xFF05070C)),
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0xFFEEE7FF), Color(0xFFF7F5FA), Color(0xFFEFF6FA)),
        )
    }
}
