package com.nunoli.vision.voice

import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.ConversationContext
import com.nunoli.vision.model.IntentAction
import com.nunoli.vision.model.ParsedIntent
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
data class ChatHistoryTurn(
    val role: String,
    val text: String
)

@Serializable
private data class ConverseProxyRequest(
    val transcript: String,
    val language_code: String,
    val history: List<ChatHistoryTurn> = emptyList(),
    val scene_summary: String? = null,
    val active_destination: String? = null,
    val pending_confirmation: String? = null
)

@Serializable
private data class ConverseProxyResponse(
    val action: String = "CHAT",
    val destination: String? = null,
    val contact: String? = null,
    val message: String? = null,
    val query: String? = null,
    val target_language: String? = null,
    val reply: String? = null,
    val error: String? = null
)

/**
 * Real-time conversational NLU client.
 * Sends natural Tamil/English/Hindi speech + rolling conversation history to /api/converse
 * so the wearer is never limited to pre-loaded phrases, and falls back to the local
 * MultilingualIntentParser when offline.
 */
class ConversationalNluClient(
    private val backendBaseUrlProvider: () -> String,
    private val offlineFallbackParser: MultilingualIntentParser = MultilingualIntentParser()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()

    suspend fun understand(
        transcript: String,
        language: AppLanguage,
        context: ConversationContext,
        history: List<ChatHistoryTurn>,
        activeDestination: String?
    ): ParsedIntent = withContext(Dispatchers.IO) {
        // Always check local parser first if waiting on a specific clarification/confirmation or urgent SOS/Stop
        val local = offlineFallbackParser.parse(transcript, language, context)
        if (local.action in setOf(IntentAction.SOS, IntentAction.STOP, IntentAction.CANCEL, IntentAction.CONFIRM) ||
            context.pendingClarification != null
        ) {
            return@withContext local
        }

        // Try real-time conversational LLM endpoint for arbitrary natural phrasing & open-ended chat
        val remote = runCatching {
            val payload = json.encodeToString(
                ConverseProxyRequest(
                    transcript = transcript,
                    language_code = language.code,
                    history = history.takeLast(8),
                    scene_summary = context.lastSceneSummary,
                    active_destination = activeDestination,
                    pending_confirmation = context.pendingConfirmation?.spokenPrompt
                )
            )
            val req = Request.Builder()
                .url("${backendBaseUrlProvider().trimEnd('/')}/api/converse")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                parseBackendJson(resp.body?.string().orEmpty(), transcript)
            }
        }.getOrNull()

        if (remote != null && remote.action != IntentAction.UNKNOWN) {
            return@withContext remote
        }

        // Fallback to local parser when backend/LLM is offline
        local
    }

    internal fun parseBackendJson(rawJson: String, rawTranscript: String): ParsedIntent {
        val dto = json.decodeFromString<ConverseProxyResponse>(rawJson)
        val allowlistedAction = IntentAction.entries.firstOrNull {
            it.name.equals(dto.action.trim(), ignoreCase = true)
        } ?: IntentAction.CHAT

        return ParsedIntent(
            action = allowlistedAction,
            destination = dto.destination?.takeIf { it.isNotBlank() },
            contact = dto.contact?.takeIf { it.isNotBlank() },
            message = dto.message?.takeIf { it.isNotBlank() },
            query = dto.query?.takeIf { it.isNotBlank() },
            targetLanguage = dto.target_language?.let { AppLanguage.fromCode(it) },
            spokenReply = dto.reply?.takeIf { it.isNotBlank() },
            confidence = 0.92f,
            needsClarification = false,
            rawTranscript = rawTranscript
        )
    }
}
