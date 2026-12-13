package com.alba.assistant.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alba.assistant.AppGraph
import com.alba.assistant.R
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.alba.assistant.theme.NebulaAccent
import com.alba.assistant.theme.NebulaGlow
import com.alba.assistant.theme.NebulaPrimary
import com.alba.assistant.theme.holoLinearBrush
import com.alba.assistant.theme.holoSweepBrush
import com.alba.assistant.ui.common.surfaceBlock
import com.alba.voice.session.VoicePhase
import kotlin.math.abs
import kotlin.math.sin

/**
 * Voice screen (approved v5 design): ALBA's portrait inside a
 * glowing nebula ring, driven end-to-end by the real voice
 * session — the ring follows the recognizer's live level, the
 * caption shows what she hears and says, Push-to-Talk runs a
 * full turn (listen → engine → speech), Live runs turns until
 * stopped, and talking over her interrupts her (barge-in).
 * Errors appear as themselves; nothing is staged.
 */
@Composable
fun VoiceScreen(onClose: () -> Unit, onOpenSettings: () -> Unit) {
    // Wake ears yield the microphone while this screen is open:
    // two recognizers at once loop on error 8 (busy).
    androidx.compose.runtime.DisposableEffect(Unit) {
        com.alba.assistant.voice.MicrophoneOwnership.acquire(
            com.alba.assistant.voice.MicrophoneOwnership.Owner.FOREGROUND_VOICE,
        )
        onDispose {
            com.alba.assistant.voice.MicrophoneOwnership.release(
                com.alba.assistant.voice.MicrophoneOwnership.Owner.FOREGROUND_VOICE,
            )
        }
    }
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    val voiceViewModel: VoiceViewModel = viewModel { VoiceViewModel(context, graph) }
    val state by voiceViewModel.state.collectAsState()
    val amplitude = state.amplitude

    // The holographic ring turns once every 24 seconds — a
    // single layer rotation, the cheapest motion there is.
    val ringTransition = rememberInfiniteTransition(label = "holo-ring")
    val ringRotation by ringTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing)),
        label = "holo-ring-rotation",
    )

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        permissionDenied = !granted
    }

    fun ensurePermission(): Boolean {
        if (hasPermission) return true
        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        return false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.voice_settings),
                )
            }
            IconButton(onClick = {
                voiceViewModel.stopAll()
                onClose()
            }) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.voice_close),
                )
            }
        }

        Text(
            text = stringResource(R.string.voice_title),
            style = MaterialTheme.typography.headlineSmall,
        )

        Spacer(Modifier.height(32.dp))

        // Her portrait inside the nebula ring; glow, arcs and bars
        // scale with the recognizer's real measured level.
        Box(
            modifier = Modifier.size(280.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension / 2.4f
                val pulse = 1f + amplitude * 0.12f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NebulaPrimary.copy(alpha = 0.22f + amplitude * 0.16f),
                            NebulaGlow.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                    ),
                    radius = baseRadius * 1.45f * pulse,
                    center = center,
                )
                for (i in 0 until 3) {
                    val r = baseRadius * (1.08f + i * 0.09f) * pulse
                    val start = (i * 47f) + amplitude * 120f
                    drawArc(
                        color = listOf(NebulaPrimary, NebulaGlow, NebulaAccent)[i]
                            .copy(alpha = 0.58f),
                        startAngle = start,
                        sweepAngle = 100f + amplitude * 80f,
                        useCenter = false,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.5f),
                    )
                }
                // Her signature: one thin holographic ring,
                // turning slowly around the portrait.
                withTransform({ rotate(ringRotation, center) }) {
                    drawCircle(
                        brush = holoSweepBrush(),
                        radius = baseRadius * 1.24f * pulse,
                        center = center,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f),
                        alpha = 0.72f,
                    )
                }
                val bars = 24
                val barAreaWidth = size.width * 0.72f
                val barWidth = barAreaWidth / bars
                val baseline = center.y + baseRadius * 1.28f
                for (i in 0 until bars) {
                    val wave = abs(sin(i * 0.7 + amplitude * 9.0)).toFloat()
                    val h = 4f + amplitude * 46f * wave
                    val x = center.x - barAreaWidth / 2f + i * barWidth + barWidth / 2f
                    drawLine(
                        color = NebulaGlow.copy(alpha = 0.66f),
                        start = Offset(x, baseline - h / 2f),
                        end = Offset(x, baseline + h / 2f),
                        strokeWidth = barWidth * 0.45f,
                    )
                }
            }
            Image(
                painter = painterResource(R.drawable.alba_portrait),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .size(190.dp)
                    .clip(CircleShape),
            )
        }

        Spacer(Modifier.height(24.dp))

        // Status and live caption live on one NeonMatte block.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .surfaceBlock(radius = 18.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val phaseColor = when (state.phase) {
                VoicePhase.LISTENING -> MaterialTheme.colorScheme.secondary
                VoicePhase.THINKING -> MaterialTheme.colorScheme.tertiary
                VoicePhase.SPEAKING -> MaterialTheme.colorScheme.primary
                VoicePhase.IDLE -> MaterialTheme.colorScheme.onSurface
            }
            // Neon Matte state pill: dot + phase, one glance.
            Row(
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(phaseColor.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(phaseColor),
                )
                Text(
                    text = state.phase.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = phaseColor,
                    modifier = Modifier.padding(start = 7.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    permissionDenied && state.phase == VoicePhase.IDLE ->
                        stringResource(R.string.voice_permission_denied)
                    else -> when (state.phase) {
                        VoicePhase.LISTENING -> stringResource(R.string.voice_listening)
                        VoicePhase.THINKING -> stringResource(R.string.voice_thinking)
                        VoicePhase.SPEAKING -> stringResource(R.string.voice_speaking)
                        VoicePhase.IDLE -> stringResource(R.string.voice_hold_to_talk)
                    }
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (permissionDenied && state.phase == VoicePhase.IDLE) {
                    MaterialTheme.colorScheme.error
                } else {
                    phaseColor
                },
            )

            if (state.caption.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = state.caption,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                )
            }

            state.error?.let { error ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        // Push-to-Talk: press starts a turn, release finalizes it.
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(
                    if (state.phase == VoicePhase.LISTENING) {
                        Brush.linearGradient(listOf(NebulaAccent, NebulaPrimary))
                    } else {
                        holoLinearBrush()
                    },
                )
                .border(
                    width = 1.dp,
                    color = when (state.phase) {
                        VoicePhase.LISTENING -> NebulaGlow.copy(alpha = 0.58f)
                        VoicePhase.THINKING -> NebulaAccent.copy(alpha = 0.48f)
                        VoicePhase.SPEAKING -> NebulaPrimary.copy(alpha = 0.48f)
                        VoicePhase.IDLE -> NebulaGlow.copy(alpha = 0.24f)
                    },
                    shape = CircleShape,
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            if (ensurePermission()) {
                                voiceViewModel.pushToTalk()
                                tryAwaitRelease()
                                voiceViewModel.finishListening()
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Mic,
                contentDescription = stringResource(R.string.voice_hold_to_talk),
                tint = Color.White,
                modifier = Modifier.size(44.dp),
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.voice_release_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
        )

        Spacer(Modifier.height(16.dp))

        // Live conversation: turns repeat until stopped.
        if (state.phase == VoicePhase.IDLE) {
            Button(onClick = { if (ensurePermission()) voiceViewModel.startLive() }) {
                Text(stringResource(R.string.voice_live_start))
            }
        } else {
            OutlinedButton(onClick = { voiceViewModel.stopAll() }) {
                Text(stringResource(R.string.voice_live_stop))
            }
        }

        Spacer(Modifier.height(14.dp))

        // Wake by name: while this screen is open, "Alba"
        // starts the live conversation hands-free.
        val wakeEnabled by voiceViewModel.wakeEnabled.collectAsState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .surfaceBlock(radius = 16.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.voice_wake_word),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(R.string.voice_wake_word_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                )
            }
            androidx.compose.material3.Switch(
                checked = wakeEnabled,
                onCheckedChange = { on ->
                    if (!on || ensurePermission()) {
                        voiceViewModel.setWakeEnabled(on)
                    }
                },
            )
        }
    }
}
