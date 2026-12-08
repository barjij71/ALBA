package com.alba.assistant.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ALBA's nebula palette: deep space violet with a warm glow accent.
val NebulaBackground = Color(0xFF0D0A1A)
val NebulaSurface = Color(0xFF1A1430)
val NebulaPrimary = Color(0xFF9D7BFF)
val NebulaGlow = Color(0xFFB388FF)
val NebulaAccent = Color(0xFFFF8A9E)
val NebulaOnSurface = Color(0xFFEDE7FF)

private val AlbaColorScheme = darkColorScheme(
    primary = NebulaPrimary,
    onPrimary = Color(0xFF1A1033),
    secondary = NebulaAccent,
    background = NebulaBackground,
    onBackground = NebulaOnSurface,
    surface = NebulaSurface,
    onSurface = NebulaOnSurface,
)

@Composable
fun AlbaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AlbaColorScheme, content = content)
}
