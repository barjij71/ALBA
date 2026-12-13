package com.alba.assistant.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.alba.assistant.MainActivity
import com.alba.assistant.R
import com.alba.assistant.diag.AlbaLog
import com.alba.voice.speech.AndroidSpeechToText
import com.alba.voice.speech.SttEvent
import com.alba.voice.speech.WakeWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Her always-present ears (Phase 16): a foreground service
 * with an honest persistent notification, listening for her
 * name while Hassan has the toggle on. Hearing «Alba» /
 * «ألبا» opens ALBA straight into the voice screen.
 *
 * Honest limits: the device recognizer has no ar-MA on his
 * phone, so name-hearing rides the recognizer language that
 * exists (en-US hears "Alba"); full Darija wake waits for an
 * on-device model pack. If no recognizer exists at all, the
 * service stops itself and says so in the log — it never
 * spins silently behind his back.
 */
class WakeListenerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            running = false
            com.alba.assistant.settings.VoiceStore(this).setWakeServiceEnabled(false)
            AlbaLog.warn("Voice", "wake ears not started: RECORD_AUDIO permission is not granted")
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        try {
            startForeground(NOTIFICATION_ID, buildNotification(), foregroundType())
        } catch (e: RuntimeException) {
            running = false
            com.alba.assistant.settings.VoiceStore(this).setWakeServiceEnabled(false)
            AlbaLog.error("Voice", "wake ears could not enter microphone foreground mode", e)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        running = true
        AlbaLog.info("Voice", "wake ears on — listening for her name")
        if (loop?.isActive != true) {
            loop = scope.launch { listenLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        AlbaLog.info("Voice", "wake ears off")
        super.onDestroy()
    }

    private suspend fun listenLoop() {
        var hardFailures = 0
        while (true) {
            // Foreground voice preempts background wake:
            // one microphone consumer at a time.
            while (!MicrophoneOwnership.acquire(
                    MicrophoneOwnership.Owner.BACKGROUND_WAKE,
                )
            ) {
                delay(500)
            }
            var heard: String? = null
            var failed = false
            try {
                AndroidSpeechToText(this, languageTag = "en-US").listen()
                    .collect { event ->
                        when (event) {
                            is SttEvent.Final -> heard = event.text
                            is SttEvent.Error -> {
                                failed = true
                                if (event.reason.contains("no speech recognizer")) {
                                    hardFailures += 3
                                }
                            }
                            else -> Unit
                        }
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
            MicrophoneOwnership.release(
                MicrophoneOwnership.Owner.BACKGROUND_WAKE,
            )
            if (hardFailures >= 3) {
                AlbaLog.warn("Voice", "wake ears stopped: no usable speech recognizer")
                // The toggle must tell the truth too.
                com.alba.assistant.settings.VoiceStore(this)
                    .setWakeServiceEnabled(false)
                stopSelf()
                return
            }
            if (!failed && heard != null && WakeWord.matches(heard)) {
                AlbaLog.info("Voice", "her name was called — opening voice screen")
                openVoiceScreen()
                // Give the conversation room; the voice screen's
                // own wake loop covers while she is open.
                delay(15_000)
            } else {
                // Back off on recognizer errors instead of
                // hammering a busy recognizer every 400ms.
                delay(if (failed) 2_500 else 400)
            }
        }
    }

    private fun openVoiceScreen() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_VOICE, true)
        }
        startActivity(intent)
    }

    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wake_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.wake_notification_title))
            .setContentText(getString(R.string.wake_notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "alba_wake_ears"
        private const val NOTIFICATION_ID = 1601

        /** True while the service lives; Doctor reports it. */
        @Volatile
        var running: Boolean = false
            private set


        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, WakeListenerService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeListenerService::class.java))
        }
    }
}
