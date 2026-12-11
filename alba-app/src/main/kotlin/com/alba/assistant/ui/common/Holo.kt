package com.alba.assistant.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alba.assistant.theme.HoloBorder
import com.alba.assistant.theme.NebulaSurface

/**
 * Neon Matte surfaces: deep matte fill with a very restrained
 * cool edge. No large blurred shadows or expensive animated layers.
 */
fun Modifier.matteCard(
    radius: Dp = 20.dp,
    fill: Color = NebulaSurface,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(fill)
        .border(1.dp, HoloBorder, shape)
}

/**
 * Shared Neon Matte block: tonal separation plus a barely visible
 * cool edge so cards remain distinct without looking outlined.
 */
fun Modifier.surfaceBlock(
    radius: Dp = 22.dp,
    fill: Color = NebulaSurface,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(fill)
        .border(0.7.dp, HoloBorder, shape)
}
