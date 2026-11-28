package com.nunoli.vision.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dedicated wake-phrase detector ("Hey VISION") kept separate from Sarvam Saaras v4
 * command transcription. Automatically pauses while VISION is speaking.
 */
class WakeWordDetectorImpl(
    private val context: Context
) : WakeWordDetector {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var pausedForSpeech = false
    private var userEnabled = false

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    override val wakeEvents: Flow<Unit> = _wakeEvents.asSharedFlow()

    override fun startListening() {
        userEnabled = true
        pausedForSpeech = false
        mainHandler.post { startRecognizerSession() }
    }

    override fun stopListening() {
        userEnabled = false
        pausedForSpeech = false
        mainHandler.post {
            recognizer?.destroy()
            recognizer = null
            _isListening.value = false
        }
    }

    override fun pauseForSpeech() {
        pausedForSpeech = true
        mainHandler.post {
            recognizer?.cancel()
            _isListening.value = false
        }
    }

    override fun resumeAfterSpeech() {
        pausedForSpeech = false
        if (userEnabled) {
            mainHandler.postDelayed({ startRecognizerSession() }, 250L)
        }
    }

    private fun startRecognizerSession() {
        if (!userEnabled || pausedForSpeech) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _isListening.value = false
            return
        }

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(listener)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
        }

        runCatching {
            recognizer?.startListening(intent)
            _isListening.value = true
        }.onFailure {
            _isListening.value = false
        }
    }

    private fun containsWakePhrase(candidates: List<String>): Boolean {
        return candidates.any { raw ->
            val norm = raw.lowercase().trim()
            norm.contains("hey vision") ||
                norm.contains("hey vishnu") ||
                norm.contains("a vision") ||
                norm.contains("ok vision") ||
                norm == "vision"
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _isListening.value = true
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            _isListening.value = false
            if (userEnabled && !pausedForSpeech) {
                mainHandler.postDelayed({ startRecognizerSession() }, 450L)
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (containsWakePhrase(matches)) {
                _wakeEvents.tryEmit(Unit)
            } else if (userEnabled && !pausedForSpeech) {
                mainHandler.postDelayed({ startRecognizerSession() }, 250L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (containsWakePhrase(matches)) {
                recognizer?.cancel()
                _isListening.value = false
                _wakeEvents.tryEmit(Unit)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
