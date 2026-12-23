package com.example.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.PreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class WakeWordService : Service() {

    companion object {
        private const val TAG = "WakeWordService"
        private const val CHANNEL_ID = "rj_wake_word_channel"
        private const val NOTIFICATION_ID = 7021

        const val ACTION_START = "com.example.voice.ACTION_WAKE_START"
        const val ACTION_STOP = "com.example.voice.ACTION_WAKE_STOP"
        const val EXTRA_PHRASE = "extra_wake_phrase"
        const val EXTRA_FLEXIBLE = "extra_wake_flexible"
        const val EXTRA_WAKE_COMMAND = "extra_wake_command"
        const val EXTRA_FROM_WAKE = "extra_from_wake"

        fun start(context: Context, phrase: String, flexible: Boolean) {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PHRASE, phrase)
                putExtra(EXTRA_FLEXIBLE, flexible)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var preferencesStore: PreferencesStore

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isPausedByInApp = false
    private var isStopping = false
    private var wakePhrase: String = "Hey RJ"
    private var flexibleMatch: Boolean = true
    private var restartBackoffMs: Long = 800L

    private val restartRunnable = Runnable {
        if (!isStopping && !isPausedByInApp) {
            startListeningInternal()
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferencesStore = PreferencesStore(applicationContext)
        createNotificationChannel()
        observePauseState()
        observeWakeSettings()
    }

    private fun observePauseState() {
        serviceScope.launch {
            WakeWordEventBus.pausedForInAppAudio.collectLatest { paused ->
                isPausedByInApp = paused
                if (paused) {
                    stopListeningInternal()
                } else if (!isStopping && WakeWordEventBus.serviceRunning.value) {
                    scheduleRestart(500L)
                }
            }
        }
    }

    private fun observeWakeSettings() {
        serviceScope.launch {
            preferencesStore.wakeSettingsFlow.collectLatest { settings ->
                wakePhrase = settings.phrase.ifBlank { "Hey RJ" }
                flexibleMatch = settings.flexibleMatch
                if (WakeWordEventBus.serviceRunning.value) {
                    updateNotification()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            isStopping = true
            serviceScope.launch {
                preferencesStore.setWakeEnabled(false)
            }
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            Log.w(TAG, "RECORD_AUDIO permission missing; stopping WakeWordService.")
            stopSelf()
            return START_NOT_STICKY
        }

        intent?.getStringExtra(EXTRA_PHRASE)?.takeIf { it.isNotBlank() }?.let { wakePhrase = it }
        if (intent?.hasExtra(EXTRA_FLEXIBLE) == true) {
            flexibleMatch = intent.getBooleanExtra(EXTRA_FLEXIBLE, true)
        }

        isStopping = false
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start foreground microphone service", e)
            stopSelf()
            return START_NOT_STICKY
        }

        WakeWordEventBus.setServiceRunning(true)
        if (!WakeWordEventBus.pausedForInAppAudio.value) {
            scheduleRestart(300L)
        }
        return START_STICKY
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun startListeningInternal() {
        if (isListening || isStopping || isPausedByInApp) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(TAG, "SpeechRecognizer is unavailable on this device.")
            return
        }

        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(listener)
                }
            }
            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            isListening = true
            speechRecognizer?.startListening(recognizerIntent)
        } catch (e: Exception) {
            isListening = false
            Log.w(TAG, "Wake listener start failed: ${e.message}")
            scheduleRestart(2500L)
        }
    }

    private fun stopListeningInternal() {
        mainHandler.removeCallbacks(restartRunnable)
        isListening = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            restartBackoffMs = 700L
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            if (!isStopping && !isPausedByInApp) {
                val delay = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_SERVER -> {
                        val current = restartBackoffMs
                        restartBackoffMs = (restartBackoffMs * 2).coerceAtMost(6000L)
                        current
                    }
                    else -> 650L
                }
                scheduleRestart(delay)
            }
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            handleCandidates(matches)
            if (!isStopping && !isPausedByInApp) {
                scheduleRestart(450L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            matches.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard ->
                WakeWordEventBus.updateLastHeard(heard)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun handleCandidates(candidates: List<String>) {
        val topHeard = candidates.firstOrNull().orEmpty()
        if (topHeard.isNotBlank()) {
            WakeWordEventBus.updateLastHeard(topHeard)
            serviceScope.launch {
                preferencesStore.setWakeLastHeard(topHeard)
            }
        }

        for (candidate in candidates) {
            val match = WakeWordMatcher.match(candidate, wakePhrase, flexibleMatch)
            if (match.matched) {
                WakeWordEventBus.emitTrigger(candidate, match.trailingCommand)
                bringAppToFront(match.trailingCommand)
                break
            }
        }
    }

    private fun bringAppToFront(trailingCommand: String) {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_FROM_WAKE, true)
            putExtra(EXTRA_WAKE_COMMAND, trailingCommand)
        }
        try {
            startActivity(launchIntent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to launch MainActivity from wake word: ${e.message}")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wake_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.wake_notif_channel_desc)
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, WakeWordService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.wake_notif_title, wakePhrase))
            .setContentText(getString(R.string.wake_notif_text))
            .setContentIntent(openPending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.action_stop),
                stopPending
            )
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun stopSelfCleanly() {
        stopListeningInternal()
        WakeWordEventBus.setServiceRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isStopping = true
        stopListeningInternal()
        WakeWordEventBus.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
