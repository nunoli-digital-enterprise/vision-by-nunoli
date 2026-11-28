package com.nunoli.vision.sos

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.SosState
import com.nunoli.vision.model.SosStatus
import com.nunoli.vision.voice.BilingualResponses
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages SOS countdown, cancellation, SMS dispatch with real carrier delivery callbacks,
 * and simulated fall check with explicit opt-in gate before any automatic escalation.
 */
class SosManager(
    private val context: Context,
    private val onDeliveryVerified: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var countdownJob: Job? = null

    private val _state = MutableStateFlow(SosState())
    val state: StateFlow<SosState> = _state.asStateFlow()

    private val _announcements = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val announcements: SharedFlow<String> = _announcements.asSharedFlow()

    private var receiverRegistered = false
    private var activeLang = AppLanguage.TAMIL

    private val smsStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_SMS_SENT -> {
                    if (resultCode == Activity.RESULT_OK) {
                        _state.value = _state.value.copy(
                            status = SosStatus.SENDING,
                            statusMessage = "SMS sent to carrier, awaiting delivery confirmation..."
                        )
                    } else {
                        val msg = when (activeLang) {
                            AppLanguage.TAMIL -> "SOS SMS அனுப்ப முடியல (Error $resultCode)."
                            AppLanguage.HINDI -> "SOS SMS नहीं भेजा जा सका (Error $resultCode)।"
                        }
                        _state.value = _state.value.copy(status = SosStatus.FAILED, statusMessage = msg)
                        _announcements.tryEmit(msg)
                    }
                }
                ACTION_SMS_DELIVERED -> {
                    if (resultCode == Activity.RESULT_OK) {
                        onDeliveryVerified()
                        val msg = when (activeLang) {
                            AppLanguage.TAMIL -> "SOS தகவல் நம்பகமான நபருக்கு சேர்ந்துவிட்டது."
                            AppLanguage.HINDI -> "SOS संदेश आपके विश्वसनीय संपर्क को मिल गया है।"
                        }
                        _state.value = _state.value.copy(status = SosStatus.DELIVERED_SMS, statusMessage = msg)
                        _announcements.tryEmit(msg)
                    } else {
                        val msg = when (activeLang) {
                            AppLanguage.TAMIL -> "SOS SMS delivery உறுதி செய்யப்படல."
                            AppLanguage.HINDI -> "SOS SMS की delivery की पुष्टि नहीं हुई।"
                        }
                        _state.value = _state.value.copy(status = SosStatus.FAILED, statusMessage = msg)
                        _announcements.tryEmit(msg)
                    }
                }
            }
        }
    }

    fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_SMS_SENT)
            addAction(ACTION_SMS_DELIVERED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(smsStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(smsStatusReceiver, filter)
        }
        receiverRegistered = true
    }

    fun unregisterReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(smsStatusReceiver) }
        receiverRegistered = false
    }

    fun triggerSos(
        contactName: String,
        contactPhone: String,
        shareLocation: Boolean,
        location: Location?,
        language: AppLanguage
    ) {
        activeLang = language
        if (contactPhone.isBlank()) {
            val msg = when (language) {
                AppLanguage.TAMIL -> "முதல்ல நம்பகமான நபர் எண் SOS settings-ல சேருங்க."
                AppLanguage.HINDI -> "कृपया पहले SOS settings में विश्वसनीय संपर्क नंबर जोड़ें।"
            }
            _state.value = SosState(SosStatus.FAILED, 0, msg)
            _announcements.tryEmit(msg)
            return
        }

        countdownJob?.cancel()
        countdownJob = scope.launch {
            val label = contactName.ifBlank { contactPhone }
            for (sec in 5 downTo 1) {
                _state.value = SosState(
                    status = SosStatus.COUNTDOWN,
                    countdownSecondsRemaining = sec,
                    statusMessage = "Sending SOS to $label in ${sec}s..."
                )
                if (sec == 5 || sec == 2) {
                    _announcements.tryEmit(BilingualResponses.sosCountdown(language, sec, label))
                }
                delay(1000L)
            }
            dispatchSosSms(contactPhone, shareLocation, location, language)
        }
    }

    fun simulateFallDetected(
        contactName: String,
        contactPhone: String,
        shareLocation: Boolean,
        location: Location?,
        autoEscalationOptIn: Boolean,
        deliveryVerified: Boolean,
        safeTestCannotDispatch: Boolean = true,
        language: AppLanguage
    ) {
        activeLang = language
        countdownJob?.cancel()
        countdownJob = scope.launch {
            _state.value = SosState(
                status = SosStatus.FALL_CHECK,
                countdownSecondsRemaining = 10,
                statusMessage = "Simulated fall check (safe test mode): asking 'Are you okay?'"
            )
            _announcements.tryEmit(BilingualResponses.fallCheckPrompt(language))

            for (sec in 10 downTo 1) {
                _state.value = _state.value.copy(countdownSecondsRemaining = sec)
                delay(1000L)
            }

            if (!safeTestCannotDispatch && autoEscalationOptIn && deliveryVerified && contactPhone.isNotBlank()) {
                dispatchSosSms(contactPhone, shareLocation, location, language)
            } else {
                val msg = when (language) {
                    AppLanguage.TAMIL -> "பதில் இல்ல. Test mode / opt-in அல்லது delivery verification இல்லாததால் SOS அனுப்பப்படல."
                    AppLanguage.HINDI -> "कोई जवाब नहीं मिला। Test mode या opt-in/delivery verification न होने से SOS नहीं भेजा गया।"
                }
                _state.value = SosState(SosStatus.CANCELLED, 0, msg)
                _announcements.tryEmit(msg)
            }
        }
    }

    fun cancelSos(language: AppLanguage) {
        countdownJob?.cancel()
        _state.value = SosState(
            status = SosStatus.CANCELLED,
            countdownSecondsRemaining = 0,
            statusMessage = "SOS cancelled."
        )
        _announcements.tryEmit(BilingualResponses.cancelled(language))
    }

    private fun dispatchSosSms(
        phone: String,
        shareLocation: Boolean,
        location: Location?,
        language: AppLanguage
    ) {
        val hasSms = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasSms) {
            val msg = when (language) {
                AppLanguage.TAMIL -> "SMS permission இல்ல. Phone settings-ல SMS அனுமதி கொடுங்க."
                AppLanguage.HINDI -> "SMS अनुमति नहीं है। कृपया settings में SMS अनुमति दें।"
            }
            _state.value = SosState(SosStatus.FAILED, 0, msg)
            _announcements.tryEmit(msg)
            return
        }

        val locPart = if (shareLocation && location != null) {
            " Location: https://maps.google.com/?q=${location.latitude},${location.longitude}"
        } else ""
        val smsBody = "SOS from VISION by NUNOLI: I need help.$locPart"

        runCatching {
            val sentIntent = Intent(ACTION_SMS_SENT).setPackage(context.packageName)
            val deliveredIntent = Intent(ACTION_SMS_DELIVERED).setPackage(context.packageName)
            val sentPi = PendingIntent.getBroadcast(
                context, 0, sentIntent, PendingIntent.FLAG_IMMUTABLE
            )
            val deliveredPi = PendingIntent.getBroadcast(
                context, 1, deliveredIntent, PendingIntent.FLAG_IMMUTABLE
            )
            val smsManager = context.getSystemService(SmsManager::class.java)
            smsManager.sendTextMessage(phone, null, smsBody, sentPi, deliveredPi)
            _state.value = SosState(
                status = SosStatus.SENDING,
                countdownSecondsRemaining = 0,
                statusMessage = "Dispatching SOS SMS to $phone..."
            )
        }.onFailure { e ->
            val msg = "SOS SMS failed: ${e.message ?: "unknown error"}"
            _state.value = SosState(SosStatus.FAILED, 0, msg)
            _announcements.tryEmit(msg)
        }
    }

    companion object {
        private const val ACTION_SMS_SENT = "com.nunoli.vision.SOS_SMS_SENT"
        private const val ACTION_SMS_DELIVERED = "com.nunoli.vision.SOS_SMS_DELIVERED"
    }
}
