package com.nunoli.vision.vision

import android.graphics.BitmapFactory
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.CameraFeedMode
import com.nunoli.vision.model.GlassesFrame
import com.nunoli.vision.model.TextRegion
import com.nunoli.vision.voice.BilingualResponses
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Serializable
private data class VisionProxyRequest(
    val image_base64: String,
    val prompt: String,
    val language_code: String
)

@Serializable
private data class VisionProxyResponse(
    val description: String = "",
    val error: String? = null
)

class SceneAnalyzer(
    private val backendBaseUrlProvider: () -> String
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val ocrRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /**
     * Briefly describes visible objects, landmarks, and signs from a transient frame,
     * or answers a follow-up question using the cached frame.
     */
    suspend fun describeFrame(
        frame: GlassesFrame?,
        followUpQuery: String?,
        language: AppLanguage
    ): String = withContext(Dispatchers.IO) {
        if (frame == null) {
            return@withContext BilingualResponses.viewUnclear(language)
        }

        // Labeled recorded-feed responses for deterministic testing without hardware
        if (frame.sourceMode == CameraFeedMode.RECORDED_FEED) {
            return@withContext describeSampleFrame(frame, followUpQuery, language)
        }

        val jpeg = frame.jpegBytes
        if (jpeg == null || jpeg.isEmpty()) {
            return@withContext BilingualResponses.viewUnclear(language)
        }

        // Send transient JPEG to backend VLM proxy (never saved to disk)
        val prompt = if (!followUpQuery.isNullOrBlank()) {
            "Answer briefly for a blind pedestrian in ${language.displayName} native script: $followUpQuery"
        } else {
            "Briefly describe visible objects, landmarks, obstacles, and signs in front of the wearer in ${language.displayName} native script (under 35 words)."
        }

        runCatching {
            val payload = json.encodeToString(
                VisionProxyRequest(
                    image_base64 = Base64.encodeToString(jpeg, Base64.NO_WRAP),
                    prompt = prompt,
                    language_code = language.code
                )
            )
            val request = Request.Builder()
                .url("${backendBaseUrlProvider().trimEnd('/')}/api/vision")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Vision HTTP ${resp.code}")
                val parsed = json.decodeFromString<VisionProxyResponse>(body)
                parsed.description.ifBlank { BilingualResponses.viewUnclear(language) }
            }
        }.getOrElse {
            BilingualResponses.serviceFailure(language, "Vision backend unavailable")
        }
    }

    private fun describeSampleFrame(
        frame: GlassesFrame,
        query: String?,
        language: AppLanguage
    ): String {
        val lowerQ = query?.lowercase().orEmpty()
        val askingSign = lowerQ.contains("sign") || lowerQ.contains("board") || lowerQ.contains("likha")
        if (askingSign) {
            val signs = frame.detectedTextBlocks.joinToString(", ") { it.text }
            return when (language) {
                AppLanguage.TAMIL -> "பலகையில் '$signs' என்று எழுதியிருக்கு. (Sample Test Feed)"
                AppLanguage.HINDI -> "बोर्ड पर '$signs' लिखा है। (Sample Test Feed)"
            }
        }
        return when (frame.sampleSceneTag) {
            "campus_walkway" -> when (language) {
                AppLanguage.TAMIL -> "முன்னாடி நடைபாதை இருக்கு. வலது பக்கம் 'CANTEEN' பலகை தெரியுது. பாதை தெளிவா இருக்கு. (Sample Test Feed)"
                AppLanguage.HINDI -> "सामने पैदल रास्ता है। दाईं तरफ 'CANTEEN' का बोर्ड दिख रहा है। रास्ता साफ है। (Sample Test Feed)"
            }
            "library_sign_off_center_left" -> when (language) {
                AppLanguage.TAMIL -> "இடது பக்கம் 'LIBRARY ENTRANCE' பலகை தெரியுது, முன்னாடி ரெண்டு படிக்கட்டு இருக்கு. (Sample Test Feed)"
                AppLanguage.HINDI -> "बाईं तरफ 'LIBRARY ENTRANCE' का बोर्ड दिख रहा है और आगे दो सीढ़ियाँ हैं। (Sample Test Feed)"
            }
            else -> when (language) {
                AppLanguage.TAMIL -> "நேரா முன்னாடி 'LIBRARY ENTRANCE' மற்றும் 'PUSH TO OPEN' கண்ணாடி கதவு இருக்கு. (Sample Test Feed)"
                AppLanguage.HINDI -> "बिल्कुल सामने 'LIBRARY ENTRANCE' और 'PUSH TO OPEN' का कांच का दरवाज़ा है। (Sample Test Feed)"
            }
        }
    }

    /**
     * Extracts text regions from a live frame (via ML Kit) or uses sample text blocks,
     * then compares visible signs with the confirmed destination and emits short aiming cues.
     */
    suspend fun evaluateEntranceAim(
        frame: GlassesFrame?,
        destination: String,
        language: AppLanguage
    ): EntranceAimResult {
        if (frame == null) {
            return EntranceAimResult(
                foundMatch = false,
                centered = false,
                cue = BilingualResponses.viewUnclear(language)
            )
        }

        val regions = if (frame.detectedTextBlocks.isNotEmpty()) {
            frame.detectedTextBlocks
        } else {
            extractTextRegionsWithMlKit(frame)
        }

        if (regions.isEmpty()) {
            return EntranceAimResult(
                foundMatch = false,
                centered = false,
                cue = when (language) {
                    AppLanguage.TAMIL -> "பலகை எதுவும் தெரியல. தலையை மெதுவா திருப்புங்க."
                    AppLanguage.HINDI -> "कोई बोर्ड नहीं दिख रहा। सिर को धीरे-धीरे घुमाएँ।"
                }
            )
        }

        val tokens = destination.lowercase()
            .split(" ", "-", "_")
            .filter { it.length >= 3 && it !in setOf("near", "the", "and") }

        val match = regions.firstOrNull { region ->
            val t = region.text.lowercase()
            tokens.any { t.contains(it) } || t.contains("entrance") || t.contains("gate")
        }

        if (match == null) {
            val seen = regions.first().text
            return EntranceAimResult(
                foundMatch = false,
                centered = false,
                cue = when (language) {
                    AppLanguage.TAMIL -> "'$seen' தெரியுது, ஆனா $destination பலகை இன்னும் தெரியல. மெதுவா திருப்புங்க."
                    AppLanguage.HINDI -> "'$seen' दिख रहा है, लेकिन $destination का बोर्ड अभी नहीं दिखा। धीरे-धीरे घूमें।"
                }
            )
        }

        return when {
            match.centerXNormalized < 0.36f -> EntranceAimResult(
                foundMatch = true,
                centered = false,
                matchedSign = match.text,
                cue = when (language) {
                    AppLanguage.TAMIL -> "'${match.text}' இடது பக்கம் தெரியுது. கொஞ்சம் இடது பக்கம் திரும்புங்க."
                    AppLanguage.HINDI -> "'${match.text}' बाईं तरफ है। थोड़ा बाएँ मुड़ें।"
                }
            )
            match.centerXNormalized > 0.64f -> EntranceAimResult(
                foundMatch = true,
                centered = false,
                matchedSign = match.text,
                cue = when (language) {
                    AppLanguage.TAMIL -> "'${match.text}' வலது பக்கம் தெரியுது. கொஞ்சம் வலது பக்கம் திரும்புங்க."
                    AppLanguage.HINDI -> "'${match.text}' दाईं तरफ है। थोड़ा दाएँ मुड़ें।"
                }
            )
            else -> EntranceAimResult(
                foundMatch = true,
                centered = true,
                matchedSign = match.text,
                cue = when (language) {
                    AppLanguage.TAMIL -> "கண்டுபிடிச்சாச்சு! '${match.text}' நேரா உங்க முன்னாடி இருக்கு."
                    AppLanguage.HINDI -> "मिल गया! '${match.text}' बिल्कुल आपके सामने है।"
                }
            )
        }
    }

    /**
     * Reads visible printed text (signs, medicine labels, menus) using on-device ML Kit OCR
     * without requiring internet connectivity.
     */
    suspend fun readVisibleText(frame: GlassesFrame?, language: AppLanguage): String {
        if (frame == null) return BilingualResponses.viewUnclear(language)
        val regions = if (frame.detectedTextBlocks.isNotEmpty()) {
            frame.detectedTextBlocks
        } else {
            extractTextRegionsWithMlKit(frame)
        }
        if (regions.isEmpty()) {
            return when (language) {
                AppLanguage.TAMIL -> "படத்துல எழுத்து எதுவும் தெளிவா தெரியல. கொஞ்சம் கிட்ட காட்டுங்க."
                AppLanguage.HINDI -> "तस्वीर में कोई लिखावट साफ नहीं दिख रही। थोड़ा पास लाएँ।"
            }
        }
        val combined = regions.joinToString(". ") { it.text }
        return when (language) {
            AppLanguage.TAMIL -> "இதில் எழுதியிருப்பது: $combined."
            AppLanguage.HINDI -> "इसमें लिखा है: $combined।"
        }
    }

    /**
     * Checks ambient brightness and dominant color from a transient camera frame offline.
     */
    fun checkLightAndColor(frame: GlassesFrame?, language: AppLanguage): String {
        if (frame == null) return BilingualResponses.viewUnclear(language)
        if (frame.sourceMode == CameraFeedMode.RECORDED_FEED) {
            return when (language) {
                AppLanguage.TAMIL -> "இப்போ வெளிச்சம் நன்றாக இருக்கு (பகல்). முக்கிய நிறம்: சாம்பல் மற்றும் பச்சை. (Sample Test Feed)"
                AppLanguage.HINDI -> "अभी रोशनी अच्छी है (दिन का समय)। मुख्य रंग: ग्रे और हरा। (Sample Test Feed)"
            }
        }
        val bytes = frame.jpegBytes ?: return BilingualResponses.viewUnclear(language)
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return BilingualResponses.viewUnclear(language)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0
        val stepX = (bmp.width / 16).coerceAtLeast(1)
        val stepY = (bmp.height / 16).coerceAtLeast(1)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val px = bmp.getPixel(x, y)
                rSum += (px shr 16) and 0xFF
                gSum += (px shr 8) and 0xFF
                bSum += px and 0xFF
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0) return BilingualResponses.viewUnclear(language)
        val r = (rSum / count).toInt()
        val g = (gSum / count).toInt()
        val b = (bSum / count).toInt()
        val luma = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
        val lightLabel = when {
            luma < 45 -> if (language == AppLanguage.TAMIL) "இருட்டா இருக்கு (Light off)" else "अंधेरा है (Light बंद है)"
            luma < 110 -> if (language == AppLanguage.TAMIL) "மங்கலான வெளிச்சம்" else "हल्की रोशनी है"
            else -> if (language == AppLanguage.TAMIL) "நல்ல வெளிச்சம் இருக்கு (Light on)" else "अच्छी रोशनी है (Light चालू है)"
        }
        val colorLabel = classifyColor(r, g, b, language)
        return when (language) {
            AppLanguage.TAMIL -> "$lightLabel. முக்கிய நிறம்: $colorLabel."
            AppLanguage.HINDI -> "$lightLabel। मुख्य रंग: $colorLabel।"
        }
    }

    private fun classifyColor(r: Int, g: Int, b: Int, language: AppLanguage): String {
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (max - min < 25) {
            return when {
                max < 65 -> if (language == AppLanguage.TAMIL) "கருப்பு" else "काला"
                max > 190 -> if (language == AppLanguage.TAMIL) "வெள்ளை" else "सफेद"
                else -> if (language == AppLanguage.TAMIL) "சாம்பல்" else "ग्रे"
            }
        }
        return when {
            r >= g && r >= b -> if (language == AppLanguage.TAMIL) "சிவப்பு" else "लाल"
            g >= r && g >= b -> if (language == AppLanguage.TAMIL) "பச்சை" else "हरा"
            else -> if (language == AppLanguage.TAMIL) "நீலம்" else "नीला"
        }
    }

    private suspend fun extractTextRegionsWithMlKit(frame: GlassesFrame): List<TextRegion> {
        val bytes = frame.jpegBytes ?: return emptyList()
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return emptyList()
        val deferred = CompletableDeferred<List<TextRegion>>()
        val image = InputImage.fromBitmap(bitmap, 0)
        ocrRecognizer.process(image)
            .addOnSuccessListener { visionText ->
                val list = visionText.textBlocks.mapNotNull { block ->
                    val box = block.boundingBox ?: return@mapNotNull null
                    TextRegion(
                        text = block.text.replace("\n", " "),
                        centerXNormalized = box.exactCenterX() / bitmap.width.coerceAtLeast(1),
                        centerYNormalized = box.exactCenterY() / bitmap.height.coerceAtLeast(1),
                        areaNormalized = (box.width() * box.height()).toFloat() /
                            (bitmap.width * bitmap.height).coerceAtLeast(1)
                    )
                }
                deferred.complete(list)
            }
            .addOnFailureListener {
                deferred.complete(emptyList())
            }
        return deferred.await()
    }
}

data class EntranceAimResult(
    val foundMatch: Boolean,
    val centered: Boolean,
    val matchedSign: String? = null,
    val cue: String
)
