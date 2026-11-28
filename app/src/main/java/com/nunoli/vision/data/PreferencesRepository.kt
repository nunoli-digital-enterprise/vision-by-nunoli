package com.nunoli.vision.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nunoli.vision.BuildConfig
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.CameraFeedMode
import com.nunoli.vision.notifications.WhatsAppReadMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "vision_prefs")

data class UserPreferences(
    val language: AppLanguage = AppLanguage.TAMIL,
    val setupCompleted: Boolean = false,
    val wakeWhileLockedVerified: Boolean = false,
    val backendBaseUrl: String = BuildConfig.BACKEND_BASE_URL,
    val cameraFeedMode: CameraFeedMode = CameraFeedMode.META_GLASSES,
    val trustedContactName: String = "",
    val trustedContactPhone: String = "",
    val sosShareLocation: Boolean = true,
    val autoFallEscalationOptIn: Boolean = false,
    val sosDeliveryVerified: Boolean = false,
    val speechPace: Float = 1.0f,
    val highContrastLowVision: Boolean = true,
    val whatsappReadMode: WhatsAppReadMode = WhatsAppReadMode.READ_ALOUD,
    val whatsappGlassesOnly: Boolean = false,
    val spotifyClientId: String = ""
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("preferred_language")
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        val WAKE_LOCKED_VERIFIED = booleanPreferencesKey("wake_locked_verified")
        val BACKEND_BASE_URL = stringPreferencesKey("backend_base_url")
        val CAMERA_FEED_MODE = stringPreferencesKey("camera_feed_mode")
        val TRUSTED_CONTACT_NAME = stringPreferencesKey("trusted_contact_name")
        val TRUSTED_CONTACT_PHONE = stringPreferencesKey("trusted_contact_phone")
        val SOS_SHARE_LOCATION = booleanPreferencesKey("sos_share_location")
        val AUTO_FALL_OPT_IN = booleanPreferencesKey("auto_fall_escalation_opt_in")
        val SOS_DELIVERY_VERIFIED = booleanPreferencesKey("sos_delivery_verified")
        val SPEECH_PACE = floatPreferencesKey("speech_pace")
        val HIGH_CONTRAST_LOW_VISION = booleanPreferencesKey("high_contrast_low_vision")
        val WHATSAPP_READ_MODE = stringPreferencesKey("whatsapp_read_mode")
        val WHATSAPP_GLASSES_ONLY = booleanPreferencesKey("whatsapp_glasses_only")
        val SPOTIFY_CLIENT_ID = stringPreferencesKey("spotify_client_id")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
            wakeWhileLockedVerified = prefs[Keys.WAKE_LOCKED_VERIFIED] ?: false,
            backendBaseUrl = prefs[Keys.BACKEND_BASE_URL] ?: BuildConfig.BACKEND_BASE_URL,
            cameraFeedMode = prefs[Keys.CAMERA_FEED_MODE]?.let { raw ->
                CameraFeedMode.entries.firstOrNull { it.name == raw }
            } ?: CameraFeedMode.META_GLASSES,
            trustedContactName = prefs[Keys.TRUSTED_CONTACT_NAME] ?: "",
            trustedContactPhone = prefs[Keys.TRUSTED_CONTACT_PHONE] ?: "",
            sosShareLocation = prefs[Keys.SOS_SHARE_LOCATION] ?: true,
            autoFallEscalationOptIn = prefs[Keys.AUTO_FALL_OPT_IN] ?: false,
            sosDeliveryVerified = prefs[Keys.SOS_DELIVERY_VERIFIED] ?: false,
            speechPace = prefs[Keys.SPEECH_PACE] ?: 1.0f,
            highContrastLowVision = prefs[Keys.HIGH_CONTRAST_LOW_VISION] ?: true,
            whatsappReadMode = prefs[Keys.WHATSAPP_READ_MODE]?.let { raw ->
                WhatsAppReadMode.entries.firstOrNull { it.name == raw }
            } ?: WhatsAppReadMode.READ_ALOUD,
            whatsappGlassesOnly = prefs[Keys.WHATSAPP_GLASSES_ONLY] ?: false,
            spotifyClientId = prefs[Keys.SPOTIFY_CLIENT_ID] ?: ""
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setSetupCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.SETUP_COMPLETED] = completed }
    }

    suspend fun setWakeWhileLockedVerified(verified: Boolean) {
        context.dataStore.edit { it[Keys.WAKE_LOCKED_VERIFIED] = verified }
    }

    suspend fun setBackendBaseUrl(url: String) {
        context.dataStore.edit { it[Keys.BACKEND_BASE_URL] = url.trim() }
    }

    suspend fun setCameraFeedMode(mode: CameraFeedMode) {
        context.dataStore.edit { it[Keys.CAMERA_FEED_MODE] = mode.name }
    }

    suspend fun setTrustedContact(name: String, phone: String) {
        context.dataStore.edit {
            it[Keys.TRUSTED_CONTACT_NAME] = name.trim()
            it[Keys.TRUSTED_CONTACT_PHONE] = phone.trim()
        }
    }

    suspend fun setSosShareLocation(share: Boolean) {
        context.dataStore.edit { it[Keys.SOS_SHARE_LOCATION] = share }
    }

    suspend fun setAutoFallEscalationOptIn(optIn: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_FALL_OPT_IN] = optIn }
    }

    suspend fun setSpeechPace(pace: Float) {
        context.dataStore.edit { it[Keys.SPEECH_PACE] = pace.coerceIn(0.75f, 1.5f) }
    }

    suspend fun setHighContrastLowVision(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIGH_CONTRAST_LOW_VISION] = enabled }
    }

    suspend fun setSosDeliveryVerified(verified: Boolean) {
        context.dataStore.edit { it[Keys.SOS_DELIVERY_VERIFIED] = verified }
    }

    suspend fun setWhatsAppReadMode(mode: WhatsAppReadMode) {
        context.dataStore.edit { it[Keys.WHATSAPP_READ_MODE] = mode.name }
    }

    suspend fun setWhatsAppGlassesOnly(glassesOnly: Boolean) {
        context.dataStore.edit { it[Keys.WHATSAPP_GLASSES_ONLY] = glassesOnly }
    }

    suspend fun setSpotifyClientId(clientId: String) {
        context.dataStore.edit { it[Keys.SPOTIFY_CLIENT_ID] = clientId.trim() }
    }
}
