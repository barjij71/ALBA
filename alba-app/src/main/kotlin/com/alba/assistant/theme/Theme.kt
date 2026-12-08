package com.alba.assistant.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * ALBA "Holo Matte" — the 2026-12-08 redesign (Hassan's order):
 * a calm premium dark dashboard — deep navy-charcoal MATTE
 * surfaces, hairline borders, ONE restrained teal accent — with
 * holographic gradient reserved for signature moments (her
 * ring, the talk button). Animations stay on the compositor
 * (alpha, translation, one slow ring rotation) so the phone
 * never pays for beauty with jank.
 */
val NebulaBackground = Color(0xFF0A0E17)
val NebulaSurface = Color(0xFF131A29)
val NebulaSurfaceVariant = Color(0xFF1B2438)
val NebulaPrimary = Color(0xFF2FD8C8)
val NebulaGlow = Color(0xFF4FC3F7)
val NebulaAccent = Color(0xFF8B7CFF)
val NebulaOnSurface = Color(0xFFE9EEF8)

/** Hairline border that gives matte cards their edge. */
val HoloBorder = Color(0x14FFFFFF)

/** The holographic trio — ring and signature gradients only. */
val HoloGradientColors = listOf(NebulaPrimary, NebulaGlow, NebulaAccent, NebulaPrimary)

/** Sweep brush for her ring: teal → sky → violet → teal. */
fun holoSweepBrush(): Brush = Brush.sweepGradient(HoloGradientColors)

/** Linear brush for the talk button and small signature fills. */
fun holoLinearBrush(): Brush = Brush.linearGradient(
    listOf(NebulaPrimary, NebulaGlow, NebulaAccent),
)

private val AlbaColorScheme = darkColorScheme(
    primary = NebulaPrimary,
    onPrimary = Color(0xFF06231F),
    secondary = NebulaAccent,
    background = NebulaBackground,
    onBackground = NebulaOnSurface,
    surface = NebulaSurface,
    onSurface = NebulaOnSurface,
    surfaceVariant = NebulaSurfaceVariant,
)

private val AlbaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun AlbaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AlbaColorScheme,
        shapes = AlbaShapes,
        content = content,
    )
}
