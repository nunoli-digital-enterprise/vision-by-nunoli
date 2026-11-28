package com.nunoli.vision.integrations

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.nunoli.vision.security.KeystoreTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class IntegrationProvider(val title: String) {
    SPEECH("Speech (Sarvam Saaras v4 & Bulbul)"),
    VISION("Vision (Glasses / VLM)"),
    NAVIGATION("Navigation (GPS & Google Nav SDK)"),
    WEATHER("Weather (Open-Meteo)"),
    SPOTIFY("Media (Spotify)"),
    ALERTS("Alerts (SOS SMS)")
}

enum class IntegrationStatusKind {
    UNTESTED,
    OK,
    AUTH_ERROR,
    PERMISSION_ERROR,
    CONNECTION_ERROR,
    QUOTA_ERROR
}

data class IntegrationCheckResult(
    val provider: IntegrationProvider,
    val status: IntegrationStatusKind,
    val message: String
)

@Serializable
private data class HealthResponse(
    val status: String = "",
    val sarvam_configured: Boolean = false,
    val vision_configured: Boolean = false,
    val quota_ok: Boolean = true
)

/**
 * Runs provider-specific capability checks for Settings -> Integrations.
 * Classifies authorization, permission, connection, and quota errors without logging secrets.
 */
class IntegrationsManager(
    private val context: Context,
    private val tokenStore: KeystoreTokenStore,
    private val backendBaseUrlProvider: () -> String
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun testProvider(provider: IntegrationProvider): IntegrationCheckResult =
        withContext(Dispatchers.IO) {
            when (provider) {
                IntegrationProvider.SPEECH -> testBackendCapability(provider, checkSarvam = true)
                IntegrationProvider.VISION -> testBackendCapability(provider, checkVision = true)
                IntegrationProvider.WEATHER -> testWeather()
                IntegrationProvider.NAVIGATION -> testNavigation()
                IntegrationProvider.SPOTIFY -> testSpotify()
                IntegrationProvider.ALERTS -> testAlerts()
            }
        }

    private fun testBackendCapability(
        provider: IntegrationProvider,
        checkSarvam: Boolean = false,
        checkVision: Boolean = false
    ): IntegrationCheckResult {
        val baseUrl = backendBaseUrlProvider().trimEnd('/')
        val sessionToken = tokenStore.getToken(KeystoreTokenStore.KEY_TEST_SESSION_TOKEN)
        return runCatching {
            val req = Request.Builder()
                .url("$baseUrl/health")
                .apply {
                    if (!sessionToken.isNullOrBlank()) {
                        addHeader("Authorization", "Bearer $sessionToken")
                    }
                }
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    401, 403 -> return IntegrationCheckResult(
                        provider,
                        IntegrationStatusKind.AUTH_ERROR,
                        "Authorization failed (HTTP ${resp.code}). Check test-session token or backend key."
                    )
                    429 -> return IntegrationCheckResult(
                        provider,
                        IntegrationStatusKind.QUOTA_ERROR,
                        "Quota or rate limit exceeded (HTTP 429)."
                    )
                }
                if (!resp.isSuccessful) {
                    return IntegrationCheckResult(
                        provider,
                        IntegrationStatusKind.CONNECTION_ERROR,
                        "Backend returned HTTP ${resp.code}."
                    )
                }
                val health = json.decodeFromString<HealthResponse>(resp.body?.string().orEmpty())
                if (!health.quota_ok) {
                    return IntegrationCheckResult(
                        provider,
                        IntegrationStatusKind.QUOTA_ERROR,
                        "Provider quota exhausted on backend."
                    )
                }
                if (checkSarvam && !health.sarvam_configured) {
                    return IntegrationCheckResult(
                        provider,
                        IntegrationStatusKind.AUTH_ERROR,
                        "Backend reachable, but SARVAM_API_KEY is not configured."
                    )
                }
                if (checkVision && !health.vision_configured) {
                    return IntegrationCheckResult(
                        provider,
                        IntegrationStatusKind.AUTH_ERROR,
                        "Backend reachable, but GEMINI_API_KEY is not configured (offline OCR still works)."
                    )
                }
                IntegrationCheckResult(
                    provider,
                    IntegrationStatusKind.OK,
                    "Connected and authorized."
                )
            }
        }.getOrElse { err ->
            IntegrationCheckResult(
                provider,
                IntegrationStatusKind.CONNECTION_ERROR,
                "Cannot reach backend at $baseUrl (${err.javaClass.simpleName})."
            )
        }
    }

    private fun testWeather(): IntegrationCheckResult {
        val baseUrl = backendBaseUrlProvider().trimEnd('/')
        return runCatching {
            val req = Request.Builder()
                .url("$baseUrl/api/weather?lat=12.9915&lon=80.2337&lang=ta-IN")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    IntegrationCheckResult(
                        IntegrationProvider.WEATHER,
                        IntegrationStatusKind.OK,
                        "Weather endpoint reachable."
                    )
                } else {
                    IntegrationCheckResult(
                        IntegrationProvider.WEATHER,
                        IntegrationStatusKind.CONNECTION_ERROR,
                        "Weather HTTP ${resp.code}."
                    )
                }
            }
        }.getOrElse {
            IntegrationCheckResult(
                IntegrationProvider.WEATHER,
                IntegrationStatusKind.CONNECTION_ERROR,
                "Weather backend unreachable."
            )
        }
    }

    private fun testNavigation(): IntegrationCheckResult {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) {
            return IntegrationCheckResult(
                IntegrationProvider.NAVIGATION,
                IntegrationStatusKind.PERMISSION_ERROR,
                "ACCESS_FINE_LOCATION permission not granted."
            )
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val gpsEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        return if (gpsEnabled) {
            IntegrationCheckResult(
                IntegrationProvider.NAVIGATION,
                IntegrationStatusKind.OK,
                "Location permission granted and GPS enabled."
            )
        } else {
            IntegrationCheckResult(
                IntegrationProvider.NAVIGATION,
                IntegrationStatusKind.CONNECTION_ERROR,
                "GPS provider is disabled in phone settings."
            )
        }
    }

    private fun testSpotify(): IntegrationCheckResult {
        val token = tokenStore.getToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN)
        if (token.isNullOrBlank()) {
            return IntegrationCheckResult(
                IntegrationProvider.SPOTIFY,
                IntegrationStatusKind.AUTH_ERROR,
                "Spotify not authorized. Connect Spotify or paste an OAuth token in Settings."
            )
        }
        return runCatching {
            val req = Request.Builder()
                .url("https://api.spotify.com/v1/me/player")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200, 204 -> IntegrationCheckResult(
                        IntegrationProvider.SPOTIFY,
                        IntegrationStatusKind.OK,
                        "Spotify authorized and player reachable."
                    )
                    401 -> IntegrationCheckResult(
                        IntegrationProvider.SPOTIFY,
                        IntegrationStatusKind.AUTH_ERROR,
                        "Spotify token expired or unauthorized (HTTP 401)."
                    )
                    429 -> IntegrationCheckResult(
                        IntegrationProvider.SPOTIFY,
                        IntegrationStatusKind.QUOTA_ERROR,
                        "Spotify API rate limit reached (HTTP 429)."
                    )
                    else -> IntegrationCheckResult(
                        IntegrationProvider.SPOTIFY,
                        IntegrationStatusKind.CONNECTION_ERROR,
                        "Spotify API HTTP ${resp.code}."
                    )
                }
            }
        }.getOrElse {
            IntegrationCheckResult(
                IntegrationProvider.SPOTIFY,
                IntegrationStatusKind.CONNECTION_ERROR,
                "Network error reaching Spotify API."
            )
        }
    }

    private fun testAlerts(): IntegrationCheckResult {
        val hasSms = ContextCompat.checkSelfPermission(
            context, Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        return if (hasSms) {
            IntegrationCheckResult(
                IntegrationProvider.ALERTS,
                IntegrationStatusKind.OK,
                "SEND_SMS permission granted (ready for SOS delivery test)."
            )
        } else {
            IntegrationCheckResult(
                IntegrationProvider.ALERTS,
                IntegrationStatusKind.PERMISSION_ERROR,
                "SEND_SMS permission missing."
            )
        }
    }
}
