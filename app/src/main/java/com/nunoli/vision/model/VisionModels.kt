package com.nunoli.vision.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String
) {
    TAMIL("ta-IN", "Tamil", "தமிழ்"),
    HINDI("hi-IN", "Hindi", "हिन्दी");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: TAMIL
    }
}

@Serializable
enum class IntentAction {
    TIME,
    LOCATION,
    WEATHER,
    TRAFFIC,
    NAVIGATE,
    WHERE_AM_I,
    NEXT_TURN,
    DESCRIBE_SCENE,
    FIND_ENTRANCE,
    READ_TEXT,
    CHECK_LIGHT_OR_COLOR,
    SPEECH_PACE,
    CALL,
    READ_WHATSAPP,
    REPLY_WHATSAPP,
    WHATSAPP_DRAFT,
    MUSIC,
    SPOTIFY_PAUSE,
    SPOTIFY_RESUME,
    SWITCH_LANGUAGE,
    CONFIRM,
    CHANGE,
    CANCEL,
    REPEAT,
    STOP,
    SOS,
    CHAT,
    UNKNOWN
}

@Serializable
data class ParsedIntent(
    val action: IntentAction,
    val destination: String? = null,
    val contact: String? = null,
    val message: String? = null,
    val query: String? = null,
    val targetLanguage: AppLanguage? = null,
    val spokenReply: String? = null,
    val confidence: Float = 0.0f,
    val needsClarification: Boolean = false,
    val clarificationPrompt: String? = null,
    val rawTranscript: String = ""
)

enum class PendingConfirmationType {
    NAVIGATE,
    CALL,
    WHATSAPP_REPLY
}

data class PendingConfirmation(
    val type: PendingConfirmationType,
    val intent: ParsedIntent,
    val spokenPrompt: String,
    val boundNotificationKey: String? = null
)

enum class PendingClarificationType {
    DESTINATION,
    DESTINATION_DISAMBIGUATION,
    CONTACT,
    MESSAGE
}

data class PendingClarification(
    val type: PendingClarificationType,
    val baseIntent: ParsedIntent,
    val options: List<String> = emptyList()
)

data class ConversationContext(
    val pendingClarification: PendingClarification? = null,
    val pendingConfirmation: PendingConfirmation? = null,
    val lastDestination: String? = null,
    val lastSpokenReply: String? = null,
    val lastSceneSummary: String? = null
)

enum class CameraFeedMode(val label: String) {
    META_GLASSES("Ray-Ban Meta Gen 2 (MWDAT)"),
    RECORDED_FEED("Recorded Test Feed (Labeled Sample)"),
    GENERIC_STREAM("Generic Camera Interface")
}

sealed interface GlassesConnectionState {
    data object Disconnected : GlassesConnectionState
    data object Connecting : GlassesConnectionState
    data class Connected(val deviceName: String, val mode: CameraFeedMode) : GlassesConnectionState
    data class Error(val reason: String) : GlassesConnectionState
}

data class GlassesFrame(
    val id: String,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val sourceMode: CameraFeedMode,
    val isTransient: Boolean = true,
    val jpegBytes: ByteArray? = null,
    val sampleSceneTag: String? = null,
    val detectedTextBlocks: List<TextRegion> = emptyList()
)

data class TextRegion(
    val text: String,
    val centerXNormalized: Float, // 0.0 = far left, 0.5 = center, 1.0 = far right
    val centerYNormalized: Float,
    val areaNormalized: Float
)

enum class VoiceStage {
    IDLE,
    WAKE_LISTENING,
    COMMAND_RECORDING,
    TRANSCRIBING,
    SPEAKING,
    ERROR
}

enum class NavigationPhase {
    IDLE,
    ROUTE_READY_WAITING_MOTION,
    GUIDING,
    GPS_UNRELIABLE_PAUSED,
    ARRIVING_ENTRANCE_CHECK,
    ARRIVED
}

data class NavigationState(
    val phase: NavigationPhase = NavigationPhase.IDLE,
    val destinationName: String? = null,
    val nextManeuver: String? = null,
    val distanceMeters: Int? = null,
    val etaMinutes: Int? = null,
    val gpsAccuracyMeters: Float? = null,
    val usingSampleRoute: Boolean = false
)

enum class SosStatus {
    IDLE,
    COUNTDOWN,
    FALL_CHECK,
    SENDING,
    DELIVERED_SMS,
    FAILED,
    CANCELLED
}

data class SosState(
    val status: SosStatus = SosStatus.IDLE,
    val countdownSecondsRemaining: Int = 0,
    val statusMessage: String = ""
)
