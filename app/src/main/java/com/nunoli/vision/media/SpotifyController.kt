package com.nunoli.vision.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.security.KeystoreTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

@Serializable
private data class SpotifyTrackArtist(val name: String = "")

@Serializable
private data class SpotifyTrackItem(
    val name: String = "",
    val uri: String = "",
    val artists: List<SpotifyTrackArtist> = emptyList()
)

@Serializable
private data class SpotifyTracksPage(val items: List<SpotifyTrackItem> = emptyList())

@Serializable
private data class SpotifySearchResponse(val tracks: SpotifyTracksPage = SpotifyTracksPage())

@Serializable
private data class SpotifyPlayerState(
    val is_playing: Boolean = false,
    val item: SpotifyTrackItem? = null
)

/**
 * Supported Spotify Web API authorization & playback integration.
 * Tokens are stored in Android Keystore-backed storage; never logged.
 */
class SpotifyController(
    private val context: Context,
    private val tokenStore: KeystoreTokenStore
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _observedPlaybackState = MutableStateFlow("Not connected")
    val observedPlaybackState: StateFlow<String> = _observedPlaybackState.asStateFlow()

    fun beginAuthorization(clientId: String, redirectUri: String = "vision://spotify-callback"): Boolean {
        if (clientId.isBlank()) return false
        val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val scope = URLEncoder.encode(
            "user-read-playback-state user-modify-playback-state user-read-currently-playing",
            "UTF-8"
        )
        val url = "https://accounts.spotify.com/authorize" +
            "?client_id=${URLEncoder.encode(clientId, "UTF-8")}" +
            "&response_type=code" +
            "&redirect_uri=${URLEncoder.encode(redirectUri, "UTF-8")}" +
            "&code_challenge_method=S256" +
            "&code_challenge=$challenge" +
            "&scope=$scope"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun signOut() {
        tokenStore.clearToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN)
        _observedPlaybackState.value = "Signed out"
    }

    suspend fun playSong(query: String?, language: AppLanguage): String = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN)
        if (token.isNullOrBlank()) {
            _observedPlaybackState.value = "Authorization required"
            return@withContext when (language) {
                AppLanguage.TAMIL -> "Spotify இணைக்கப்படல. Settings → Integrations-ல Spotify authorize செய்யுங்க."
                AppLanguage.HINDI -> "Spotify जुड़ा नहीं है। कृपया Settings → Integrations में Spotify authorize करें।"
            }
        }
        val q = query?.takeIf { it.isNotBlank() } ?: return@withContext resume(language)

        runCatching {
            val searchReq = Request.Builder()
                .url("https://api.spotify.com/v1/search?q=${URLEncoder.encode(q, "UTF-8")}&type=track&limit=1")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            val track = http.newCall(searchReq).execute().use { resp ->
                if (resp.code == 401) {
                    _observedPlaybackState.value = "Token expired (HTTP 401)"
                    return@withContext authExpiredMessage(language)
                }
                if (!resp.isSuccessful) error("Spotify search HTTP ${resp.code}")
                json.decodeFromString<SpotifySearchResponse>(resp.body?.string().orEmpty())
                    .tracks.items.firstOrNull()
            } ?: return@withContext when (language) {
                AppLanguage.TAMIL -> "'$q' பாட்டு Spotify-ல கிடைக்கல."
                AppLanguage.HINDI -> "'$q' गाना Spotify पर नहीं मिला।"
            }

            val playBody = """{"uris":["${track.uri}"]}"""
                .toRequestBody("application/json".toMediaType())
            val playReq = Request.Builder()
                .url("https://api.spotify.com/v1/me/player/play")
                .addHeader("Authorization", "Bearer $token")
                .put(playBody)
                .build()

            http.newCall(playReq).execute().use { resp ->
                when (resp.code) {
                    200, 202, 204 -> refreshObservedState(token, language)
                    404 -> {
                        _observedPlaybackState.value = "No active Spotify device"
                        noActiveDeviceMessage(language)
                    }
                    401 -> authExpiredMessage(language)
                    else -> "Spotify playback HTTP ${resp.code}"
                }
            }
        }.getOrElse { err ->
            _observedPlaybackState.value = "Error: ${err.message}"
            when (language) {
                AppLanguage.TAMIL -> "Spotify இயக்க முடியல."
                AppLanguage.HINDI -> "Spotify चलाया नहीं जा सका।"
            }
        }
    }

    suspend fun pause(language: AppLanguage): String = controlPlayback("pause", "PUT", language)

    suspend fun resume(language: AppLanguage): String = controlPlayback("play", "PUT", language)

    private suspend fun controlPlayback(endpoint: String, method: String, language: AppLanguage): String =
        withContext(Dispatchers.IO) {
            val token = tokenStore.getToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN)
                ?: return@withContext authExpiredMessage(language)
            runCatching {
                val req = Request.Builder()
                    .url("https://api.spotify.com/v1/me/player/$endpoint")
                    .addHeader("Authorization", "Bearer $token")
                    .method(method, ByteArray(0).toRequestBody(null))
                    .build()
                http.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        200, 202, 204 -> refreshObservedState(token, language)
                        404 -> noActiveDeviceMessage(language)
                        401 -> authExpiredMessage(language)
                        else -> "Spotify HTTP ${resp.code}"
                    }
                }
            }.getOrElse {
                when (language) {
                    AppLanguage.TAMIL -> "Spotify கட்டுப்படுத்த முடியல."
                    AppLanguage.HINDI -> "Spotify नियंत्रित नहीं हो सका।"
                }
            }
        }

    private fun refreshObservedState(token: String, language: AppLanguage): String {
        val stateReq = Request.Builder()
            .url("https://api.spotify.com/v1/me/player")
            .addHeader("Authorization", "Bearer $token")
            .get()
            .build()
        return runCatching {
            http.newCall(stateReq).execute().use { resp ->
                if (resp.code == 204) {
                    _observedPlaybackState.value = "Idle (no active playback)"
                    return@use when (language) {
                        AppLanguage.TAMIL -> "Spotify தயார் நிலையில இருக்கு."
                        AppLanguage.HINDI -> "Spotify तैयार स्थिति में है।"
                    }
                }
                val state = json.decodeFromString<SpotifyPlayerState>(resp.body?.string().orEmpty())
                val title = state.item?.name ?: "track"
                val artist = state.item?.artists?.firstOrNull()?.name.orEmpty()
                if (state.is_playing) {
                    _observedPlaybackState.value = "Playing: $title"
                    when (language) {
                        AppLanguage.TAMIL -> "இப்போ '$title' ($artist) ஓடுது."
                        AppLanguage.HINDI -> "अभी '$title' ($artist) चल रहा है।"
                    }
                } else {
                    _observedPlaybackState.value = "Paused: $title"
                    when (language) {
                        AppLanguage.TAMIL -> "'$title' நிறுத்தப்பட்டிருக்கு (Paused)."
                        AppLanguage.HINDI -> "'$title' रोका गया है (Paused)।"
                    }
                }
            }
        }.getOrElse {
            _observedPlaybackState.value = "Playback command sent"
            when (language) {
                AppLanguage.TAMIL -> "Spotify கட்டளை அனுப்பப்பட்டது."
                AppLanguage.HINDI -> "Spotify आदेश भेजा गया।"
            }
        }
    }

    private fun authExpiredMessage(language: AppLanguage) = when (language) {
        AppLanguage.TAMIL -> "Spotify அனுமதி காலாவதியாச்சு. Settings → Integrations-ல மறுபடியும் இணைக்கவும்."
        AppLanguage.HINDI -> "Spotify अनुमति समाप्त हो गई है। Settings → Integrations में फिर से जोड़ें।"
    }

    private fun noActiveDeviceMessage(language: AppLanguage) = when (language) {
        AppLanguage.TAMIL -> "Spotify app-ல எந்த device-ம் active-ஆ இல்ல. முதல்ல Spotify திறந்து வையுங்க."
        AppLanguage.HINDI -> "Spotify पर कोई device active नहीं है। कृपया पहले Spotify खोलें।"
    }
}
