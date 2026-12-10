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
 * The matte card surface of the Holo Matte design: a flat dark
 * fill, a hairline border, generous rounding — no shadows, no
 * blur, nothing the GPU has to work for.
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
 * The Dawn block (Phase 10): an elevated surface with NO
 * border — tone alone separates it from the background.
 * The default container now; matteCard survives for the few
 * places a hairline still earns its keep.
 */
fun Modifier.surfaceBlock(
    radius: Dp = 22.dp,
    fill: Color = NebulaSurface,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(fill)
}
