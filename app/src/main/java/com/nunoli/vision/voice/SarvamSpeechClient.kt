package com.nunoli.vision.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.nunoli.vision.model.AppLanguage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
private data class SttProxyResponse(
    val transcript: String = "",
    val language_code: String? = null,
    val error: String? = null
)

@Serializable
private data class TtsProxyRequest(
    val text: String,
    val language_code: String,
    val model: String = "bulbul:v4-flash",
    val pace: Double = 1.0
)

@Serializable
private data class TtsProxyResponse(
    val audios: List<String> = emptyList(),
    val error: String? = null
)

/**
 * Calls our backend proxy (which holds the Sarvam API key) for:
 * - Saaras v4 in `codemix` mode (/api/stt)
 * - Bulbul TTS in `ta-IN` or `hi-IN` (/api/tts)
 * Falls back to on-device Android TTS if the backend is unreachable so the wearer still gets spoken feedback.
 */
class SarvamSpeechClient(
    private val context: Context,
    private val backendBaseUrlProvider: () -> String
) : SpeechToTextClient, TextToSpeechClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var localTts: TextToSpeech? = null
    private var localTtsReady = false

    init {
        localTts = TextToSpeech(context.applicationContext) { status ->
            localTtsReady = (status == TextToSpeech.SUCCESS)
        }
    }

    override suspend fun transcribe(
        wavBytes: ByteArray,
        language: AppLanguage,
        keyterms: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = backendBaseUrlProvider().trimEnd('/')
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "command.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType())
                )
                .addFormDataPart("model", "saaras:v4")
                .addFormDataPart("mode", "codemix")
                .addFormDataPart("language_code", language.code)
                .apply {
                    if (keyterms.isNotEmpty()) {
                        addFormDataPart("keyterms", json.encodeToString(keyterms))
                    }
                }
                .build()

            val request = Request.Builder()
                .url("$baseUrl/api/stt")
                .post(multipart)
                .build()

            http.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Sarvam STT proxy HTTP ${response.code}: $bodyStr")
                }
                val parsed = json.decodeFromString<SttProxyResponse>(bodyStr)
                if (!parsed.error.isNullOrBlank()) {
                    error(parsed.error)
                }
                parsed.transcript
            }
        }
    }

    override suspend fun speak(text: String, language: AppLanguage, pace: Float): Result<Unit> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext Result.success(Unit)
        _isSpeaking.value = true
        try {
            val baseUrl = backendBaseUrlProvider().trimEnd('/')
            val payload = json.encodeToString(
                TtsProxyRequest(
                    text = text,
                    language_code = language.code,
                    model = "bulbul:v4-flash",
                    pace = pace.toDouble()
                )
            )
            val request = Request.Builder()
                .url("$baseUrl/api/tts")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            val wavBytes = http.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Sarvam Bulbul proxy HTTP ${response.code}")
                }
                val parsed = json.decodeFromString<TtsProxyResponse>(bodyStr)
                val b64 = parsed.audios.firstOrNull() ?: error("No audio returned from Bulbul")
                Base64.decode(b64, Base64.DEFAULT)
            }
            playWavBytes(wavBytes)
            Result.success(Unit)
        } catch (e: Exception) {
            // Graceful fallback to Android TTS so blind users are never left in silence
            speakWithLocalTts(text, language, pace)
            Result.failure(e)
        } finally {
            _isSpeaking.value = false
        }
    }

    private suspend fun playWavBytes(wavBytes: ByteArray) = withContext(Dispatchers.Main) {
        val tempFile = File.createTempFile("bulbul_", ".wav", context.cacheDir)
        try {
            tempFile.writeBytes(wavBytes)
            val done = CompletableDeferred<Unit>()
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    if (!done.isCompleted) done.complete(Unit)
                }
                setOnErrorListener { _, _, _ ->
                    if (!done.isCompleted) done.complete(Unit)
                    true
                }
                prepare()
                start()
            }
            done.await()
        } finally {
            tempFile.delete()
        }
    }

    private suspend fun speakWithLocalTts(text: String, language: AppLanguage, pace: Float) {
        val tts = localTts ?: return
        if (!localTtsReady) return
        val done = CompletableDeferred<Unit>()
        val utteranceId = "vision_${System.currentTimeMillis()}"
        tts.language = Locale.forLanguageTag(language.code)
        tts.setSpeechRate(pace.coerceIn(0.75f, 1.5f))
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (!done.isCompleted) done.complete(Unit)
            }
            @Deprecated("Deprecated in Java")
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String?) {
                if (!done.isCompleted) done.complete(Unit)
            }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        done.await()
    }

    override fun stopSpeaking() {
        runCatching { mediaPlayer?.stop() }
        runCatching { localTts?.stop() }
        _isSpeaking.value = false
    }

    fun release() {
        stopSpeaking()
        mediaPlayer?.release()
        localTts?.shutdown()
    }
}

/**
 * Records a short 16kHz mono PCM WAV clip for Sarvam Saaras v4 command transcription.
 */
class CommandAudioRecorder {

    @SuppressLint("MissingPermission")
    suspend fun recordCommandWav(maxDurationMs: Long = 4500L): ByteArray = withContext(Dispatchers.IO) {
        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
            .coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            channelConfig,
            encoding,
            minBuffer
        )

        val pcmStream = ByteArrayOutputStream()
        val buffer = ByteArray(minBuffer)
        val start = System.currentTimeMillis()
        var silenceFrames = 0
        var heardSpeech = false

        try {
            recorder.startRecording()
            while (System.currentTimeMillis() - start < maxDurationMs) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    pcmStream.write(buffer, 0, read)
                    val rms = computeRms(buffer, read)
                    if (rms > 650.0) {
                        heardSpeech = true
                        silenceFrames = 0
                    } else if (heardSpeech) {
                        silenceFrames++
                        if (silenceFrames > 14 && System.currentTimeMillis() - start > 1300L) {
                            break
                        }
                    }
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }

        wrapPcmAsWav(pcmStream.toByteArray(), sampleRate, 1, 16)
    }

    private fun computeRms(buffer: ByteArray, length: Int): Double {
        var sum = 0.0
        var i = 0
        while (i + 1 < length) {
            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
            sum += sample * sample
            i += 2
        }
        val count = (length / 2).coerceAtLeast(1)
        return kotlin.math.sqrt(sum / count)
    }

    private fun wrapPcmAsWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcmData.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(pcmData.size)
        }.array()
        return header + pcmData
    }
}
