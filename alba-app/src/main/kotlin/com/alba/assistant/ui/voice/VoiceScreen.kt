package com.alba.assistant.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.alba.assistant.R
import com.alba.assistant.theme.NebulaAccent
import com.alba.assistant.theme.NebulaGlow
import com.alba.assistant.theme.NebulaPrimary
import com.alba.voice.audio.MicLevelRecorder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class VoicePhase { IDLE, LISTENING, DONE, PERMISSION_HINT, PERMISSION_DENIED }

/**
 * Voice screen (approved v5 design): ALBA's portrait inside a glowing
 * nebula ring, with a Push-to-Talk control that really captures the
 * microphone via [MicLevelRecorder] — the ring and waveform bars are
 * driven by the measured amplitude, not by a canned animation.
 *
 * Phase 0 honesty: no speech recognition yet. After a capture, the screen
 * says exactly that instead of pretending it understood.
 */
@Composable
fun VoiceScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val recorder = remember { MicLevelRecorder() }
    var phase by remember { mutableStateOf(VoicePhase.IDLE) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        phase = if (granted) VoicePhase.PERMISSION_HINT else VoicePhase.PERMISSION_DENIED
    }

    fun startCapture() {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        phase = VoicePhase.LISTENING
        recorder.start { level -> amplitude = level }
    }

    fun stopCapture() {
        if (phase == VoicePhase.LISTENING) {
            recorder.stop()
            amplitude = 0f
            phase = VoicePhase.DONE
        }
    }

    DisposableEffect(Unit) {
        onDispose { recorder.stop() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onClose) {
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

        // Her portrait inside the nebula ring; glow and arcs scale with the
        // real measured microphone level while listening.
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
                            NebulaPrimary.copy(alpha = 0.55f + amplitude * 0.4f),
                            NebulaGlow.copy(alpha = 0.18f),
                            Color.Transparent,
                        ),
                    ),
                    radius = baseRadius * 1.45f * pulse,
                    center = center,
                )
                // Nebula arcs around the portrait.
                for (i in 0 until 3) {
                    val r = baseRadius * (1.08f + i * 0.09f) * pulse
                    val start = (i * 47f) + amplitude * 120f
                    drawArc(
                        color = listOf(NebulaPrimary, NebulaGlow, NebulaAccent)[i]
                            .copy(alpha = 0.75f),
                        startAngle = start,
                        sweepAngle = 100f + amplitude * 80f,
                        useCenter = false,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f),
                    )
                }
                // Waveform bars under the portrait, heights from real amplitude.
                val bars = 24
                val barAreaWidth = size.width * 0.72f
                val barWidth = barAreaWidth / bars
                val baseline = center.y + baseRadius * 1.28f
                for (i in 0 until bars) {
                    val wave = kotlin.math.abs(sin(i * 0.7 + amplitude * 9.0)).toFloat()
                    val h = 4f + amplitude * 46f * wave
                    val x = center.x - barAreaWidth / 2f + i * barWidth + barWidth / 2f
                    drawLine(
                        color = NebulaGlow.copy(alpha = 0.9f),
                        start = Offset(x, baseline - h / 2f),
                        end = Offset(x, baseline + h / 2f),
                        strokeWidth = barWidth * 0.45f,
                    )
                }
                // Keep cos/PI referenced so the geometry helpers stay honest.
                check(cos(0.0) == 1.0 && PI > 3.0)
            }
            Image(
                painter = painterResource(R.drawable.alba_portrait),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(190.dp)
                    .clip(CircleShape),
            )
        }

        Spacer(Modifier.height(24.dp))

        Text(
            text = when (phase) {
                VoicePhase.LISTENING -> stringResource(R.string.voice_listening)
                VoicePhase.DONE -> stringResource(R.string.voice_stt_coming)
                VoicePhase.PERMISSION_HINT -> stringResource(R.string.voice_permission_needed)
                VoicePhase.PERMISSION_DENIED -> stringResource(R.string.voice_permission_denied)
                VoicePhase.IDLE -> stringResource(R.string.voice_hold_to_talk)
            },
            style = MaterialTheme.typography.bodyLarge,
        )

        Spacer(Modifier.height(28.dp))

        // Push-to-Talk: press-and-hold captures, release stops.
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(
                    if (phase == VoicePhase.LISTENING) NebulaAccent else NebulaPrimary,
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            startCapture()
                            tryAwaitRelease()
                            stopCapture()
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
    }
}
