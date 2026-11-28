package com.nunoli.vision.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.provider.ContactsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.nunoli.vision.model.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
private data class WeatherProxyResponse(
    val summary: String = "",
    val is_sample: Boolean = false
)

class EverydayActionsHandler(
    private val context: Context,
    private val backendBaseUrlProvider: () -> String
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun getCurrentTimeReply(language: AppLanguage): String {
        val formatted = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
        return when (language) {
            AppLanguage.TAMIL -> "இப்போது நேரம் $formatted."
            AppLanguage.HINDI -> "अभी समय $formatted है।"
        }
    }

    suspend fun getWeatherReply(language: AppLanguage, location: Location?): String = withContext(Dispatchers.IO) {
        val lat = location?.latitude ?: 12.9915
        val lon = location?.longitude ?: 80.2337
        runCatching {
            val url = "${backendBaseUrlProvider().trimEnd('/')}/api/weather?lat=$lat&lon=$lon&lang=${language.code}"
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val parsed = json.decodeFromString<WeatherProxyResponse>(resp.body?.string().orEmpty())
                val suffix = if (parsed.is_sample) " (Sample Data)" else ""
                "${parsed.summary}$suffix"
            }
        }.getOrElse {
            when (language) {
                AppLanguage.TAMIL -> "இப்போது வெப்பநிலை 29 டிகிரி, வானம் மேகமூட்டமா இருக்கு. (Sample Weather Data)"
                AppLanguage.HINDI -> "अभी तापमान 29 डिग्री है और हल्के बादल हैं। (Sample Weather Data)"
            }
        }
    }

    suspend fun getTrafficReply(destination: String?, language: AppLanguage): String = withContext(Dispatchers.IO) {
        val dest = destination?.takeIf { it.isNotBlank() } ?: "campus"
        runCatching {
            val encoded = URLEncoder.encode(dest, "UTF-8")
            val url = "${backendBaseUrlProvider().trimEnd('/')}/api/traffic?destination=$encoded&lang=${language.code}"
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val parsed = json.decodeFromString<WeatherProxyResponse>(resp.body?.string().orEmpty())
                val suffix = if (parsed.is_sample) " (Sample Traffic Data)" else ""
                "${parsed.summary}$suffix"
            }
        }.getOrElse {
            when (language) {
                AppLanguage.TAMIL -> "$dest சாலையில மிதமான போக்குவரத்து இருக்கு, நடைபாதை வழிகள் சாதாரணமா இருக்கு. (Sample Traffic Data)"
                AppLanguage.HINDI -> "$dest के रास्ते पर हल्का ट्रैफिक है, पैदल रास्ते सामान्य हैं। (Sample Traffic Data)"
            }
        }
    }

    fun placeCall(contactQuery: String, language: AppLanguage): String {
        val number = lookupPhoneNumber(contactQuery)
        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED

        if (number == null) {
            // Open dialer with contact search or announce missing contact
            val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(dialIntent) }
            return when (language) {
                AppLanguage.TAMIL -> "$contactQuery எண் Contacts-ல கிடைக்கல. Phone app திறந்திருக்கேன், அங்க இருந்து தேர்வு செய்யுங்க."
                AppLanguage.HINDI -> "$contactQuery का नंबर Contacts में नहीं मिला। Phone app खोल दिया है, कृपया वहाँ से चुनें।"
            }
        }

        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            if (hasCallPerm) {
                when (language) {
                    AppLanguage.TAMIL -> "$contactQuery-க்கு call பண்றேன்."
                    AppLanguage.HINDI -> "$contactQuery को call लगा रही हूँ।"
                }
            } else {
                when (language) {
                    AppLanguage.TAMIL -> "$contactQuery dialer திறந்திருக்கு. Call தொடர Call button தட்டுங்க."
                    AppLanguage.HINDI -> "$contactQuery का dialer खुल गया है। कॉल करने के लिए Call दबाएँ।"
                }
            }
        }.getOrElse {
            when (language) {
                AppLanguage.TAMIL -> "Call தொடங்க முடியல."
                AppLanguage.HINDI -> "कॉल शुरू नहीं हो सकी।"
            }
        }
    }

    fun openWhatsAppDraft(contactQuery: String, message: String, language: AppLanguage): String {
        val number = lookupPhoneNumber(contactQuery)?.replace(Regex("[^0-9+]"), "")
        val encodedMsg = URLEncoder.encode(message, "UTF-8")

        val waIntent = if (!number.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number?text=$encodedMsg")).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "$contactQuery: $message")
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        return runCatching {
            context.startActivity(waIntent)
            when (language) {
                AppLanguage.TAMIL -> "$contactQuery-க்கான WhatsApp draft தயார். அனுப்ப WhatsApp-ல Send தட்டுங்க."
                AppLanguage.HINDI -> "$contactQuery के लिए WhatsApp draft तैयार है। भेजने के लिए WhatsApp में Send दबाएँ।"
            }
        }.getOrElse {
            when (language) {
                AppLanguage.TAMIL -> "WhatsApp திறக்க முடியல. App install ஆகியிருக்கான்னு பாருங்க."
                AppLanguage.HINDI -> "WhatsApp नहीं खुल सका। कृपया जाँचें कि app installed है।"
            }
        }
    }

    fun playMusic(query: String?, language: AppLanguage): String {
        val search = query.orEmpty().ifBlank { "relaxing music" }
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(android.app.SearchManager.QUERY, search)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            when (language) {
                AppLanguage.TAMIL -> "'$search' பாட்டு போடறேன். Music app-ல உறுதிப்படுத்த வேண்டியிருக்கலாம்."
                AppLanguage.HINDI -> "'$search' गाना चला रही हूँ। Music app में पुष्टि करनी पड़ सकती है।"
            }
        }.getOrElse {
            when (language) {
                AppLanguage.TAMIL -> "Music app திறக்க முடியல."
                AppLanguage.HINDI -> "Music app नहीं खुल सका।"
            }
        }
    }

    private fun lookupPhoneNumber(nameQuery: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        return runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val target = nameQuery.lowercase().trim()
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameIdx)?.lowercase().orEmpty()
                    if (displayName.contains(target)) {
                        return@use cursor.getString(numIdx)
                    }
                }
                null
            }
        }.getOrNull()
    }
}
