package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.core.SafetyGuard
import com.example.data.AssistantLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

class VoiceEngine(private val context: Context) {

    companion object {
        private const val TAG = "VoiceEngine"
    }

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _speakingMessageId = MutableStateFlow<String?>(null)
    val speakingMessageId: StateFlow<String?> = _speakingMessageId.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private var onFinalTranscriptCallback: ((String) -> Unit)? = null

    init {
        initTts()
    }

    private fun initTts() {
        try {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                            WakeWordEventBus.setInAppAudioActive(true)
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                            _speakingMessageId.value = null
                            if (!_isListening.value) {
                                WakeWordEventBus.setInAppAudioActive(false)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                            _speakingMessageId.value = null
                            if (!_isListening.value) {
                                WakeWordEventBus.setInAppAudioActive(false)
                            }
                        }
                    })
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "TTS initialization failed", e)
        }
    }

    fun startListening(
        language: AssistantLanguage,
        onFinalResult: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _voiceError.value = "Speech recognition is device par available nahi hai."
            return
        }
        stopSpeaking()
        _voiceError.value = null
        _partialText.value = ""
        onFinalTranscriptCallback = onFinalResult

        // Pause background wake listener while in-app mic is active
        WakeWordEventBus.setInAppAudioActive(true)

        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext).apply {
                    setRecognitionListener(recognitionListener)
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.speechLocale)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            _isListening.value = true
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "SpeechRecognizer start error", e)
            _isListening.value = false
            _rmsLevel.value = 0f
            _voiceError.value = "Mic start nahi ho paaya. Dobara try karein."
            WakeWordEventBus.setInAppAudioActive(false)
        }
    }

    fun stopListening() {
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {
        }
        _isListening.value = false
        _rmsLevel.value = 0f
        if (!_isSpeaking.value) {
            WakeWordEventBus.setInAppAudioActive(false)
        }
    }

    fun speak(
        text: String,
        language: AssistantLanguage = AssistantLanguage.AUTO,
        messageId: String? = null
    ) {
        if (!ttsReady) return
        val safeText = SafetyGuard.isSafeToSpeak(text)
            .replace(Regex("[*_`#>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (safeText.isBlank()) return

        stopListening()
        val hasDevanagari = safeText.any { it in '\u0900'..'\u097F' }
        val locale = when {
            hasDevanagari || language == AssistantLanguage.HINDI -> Locale.forLanguageTag("hi-IN")
            else -> Locale.forLanguageTag("en-IN")
        }
        textToSpeech?.language = locale
        textToSpeech?.setSpeechRate(1.02f)

        _speakingMessageId.value = messageId
        _isSpeaking.value = true
        WakeWordEventBus.setInAppAudioActive(true)

        val utteranceId = UUID.randomUUID().toString()
        textToSpeech?.speak(safeText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        try {
            textToSpeech?.stop()
        } catch (_: Exception) {
        }
        _isSpeaking.value = false
        _speakingMessageId.value = null
        if (!_isListening.value) {
            WakeWordEventBus.setInAppAudioActive(false)
        }
    }

    fun clearError() {
        _voiceError.value = null
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _isListening.value = true
            _voiceError.value = null
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            // Typical SpeechRecognizer RMS ranges roughly from -2 to 10 dB
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            _rmsLevel.value = normalized
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _rmsLevel.value = 0f
        }

        override fun onError(error: Int) {
            _isListening.value = false
            _rmsLevel.value = 0f
            if (!_isSpeaking.value) {
                WakeWordEventBus.setInAppAudioActive(false)
            }
            _voiceError.value = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission dein."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error — bolne ke liye internet check karein."
                else -> "Awaaz samajh nahi aayi. Dobara boliye."
            }
        }

        override fun onResults(results: Bundle?) {
            _isListening.value = false
            _rmsLevel.value = 0f
            val finalText = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            _partialText.value = ""
            if (!_isSpeaking.value) {
                WakeWordEventBus.setInAppAudioActive(false)
            }
            if (finalText.isNotEmpty()) {
                onFinalTranscriptCallback?.invoke(finalText)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotEmpty()) {
                _partialText.value = text
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    fun release() {
        stopListening()
        stopSpeaking()
        try {
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (_: Exception) {
        }
        try {
            textToSpeech?.shutdown()
            textToSpeech = null
        } catch (_: Exception) {
        }
        WakeWordEventBus.setInAppAudioActive(false)
    }
}
