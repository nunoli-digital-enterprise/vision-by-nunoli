package com.nunoli.vision.voice

import android.media.AudioManager
import android.media.ToneGenerator
import com.nunoli.vision.model.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface WakeWordDetector {
    val isListening: StateFlow<Boolean>
    val wakeEvents: Flow<Unit>
    fun startListening()
    fun stopListening()
    fun pauseForSpeech()
    fun resumeAfterSpeech()
}

interface SpeechToTextClient {
    suspend fun transcribe(
        wavBytes: ByteArray,
        language: AppLanguage,
        keyterms: List<String> = emptyList()
    ): Result<String>
}

interface TextToSpeechClient {
    val isSpeaking: StateFlow<Boolean>
    suspend fun speak(text: String, language: AppLanguage, pace: Float = 1.0f): Result<Unit>
    fun stopSpeaking()
}

class ToneFeedbackPlayer {
    private var toneGenerator: ToneGenerator? = null

    private fun ensureGenerator(): ToneGenerator? {
        if (toneGenerator == null) {
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_ACCESSIBILITY, 85)
            }.getOrNull()
        }
        return toneGenerator
    }

    fun playListeningTone() {
        ensureGenerator()?.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
    }

    fun playSuccessTone() {
        ensureGenerator()?.startTone(ToneGenerator.TONE_PROP_ACK, 140)
    }

    fun playErrorTone() {
        ensureGenerator()?.startTone(ToneGenerator.TONE_PROP_NACK, 240)
    }

    fun release() {
        toneGenerator?.release()
        toneGenerator = null
    }
}
