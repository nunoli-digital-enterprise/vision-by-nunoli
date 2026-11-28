package com.nunoli.vision

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nunoli.vision.actions.EverydayActionsHandler
import com.nunoli.vision.data.PreferencesRepository
import com.nunoli.vision.data.UserPreferences
import com.nunoli.vision.integrations.IntegrationCheckResult
import com.nunoli.vision.integrations.IntegrationProvider
import com.nunoli.vision.integrations.IntegrationsManager
import com.nunoli.vision.media.SpotifyController
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.CameraFeedMode
import com.nunoli.vision.model.ConversationContext
import com.nunoli.vision.model.GlassesConnectionState
import com.nunoli.vision.model.GlassesFrame
import com.nunoli.vision.model.IntentAction
import com.nunoli.vision.model.NavigationState
import com.nunoli.vision.model.ParsedIntent
import com.nunoli.vision.model.PendingClarification
import com.nunoli.vision.model.PendingClarificationType
import com.nunoli.vision.model.PendingConfirmation
import com.nunoli.vision.model.PendingConfirmationType
import com.nunoli.vision.model.SosState
import com.nunoli.vision.model.VoiceStage
import com.nunoli.vision.navigation.WalkingNavigationEngine
import com.nunoli.vision.notifications.ReplySubmitResult
import com.nunoli.vision.notifications.WhatsAppMessageRecord
import com.nunoli.vision.notifications.WhatsAppNotificationStore
import com.nunoli.vision.notifications.WhatsAppReadMode
import com.nunoli.vision.security.KeystoreTokenStore
import com.nunoli.vision.sos.SosManager
import com.nunoli.vision.vision.GenericStreamCameraSource
import com.nunoli.vision.vision.GlassesCameraSource
import com.nunoli.vision.vision.MetaWearablesCameraSource
import com.nunoli.vision.vision.RecordedFeedCameraSource
import com.nunoli.vision.vision.SceneAnalyzer
import com.nunoli.vision.voice.BilingualResponses
import com.nunoli.vision.voice.ChatHistoryTurn
import com.nunoli.vision.voice.CommandAudioRecorder
import com.nunoli.vision.voice.ConversationalNluClient
import com.nunoli.vision.voice.HapticFeedbackManager
import com.nunoli.vision.voice.MultilingualIntentParser
import com.nunoli.vision.voice.SarvamSpeechClient
import com.nunoli.vision.voice.ToneFeedbackPlayer
import com.nunoli.vision.voice.WakeWordDetectorImpl
import com.nunoli.vision.voice.WakeWordForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class VisionUiState(
    val prefs: UserPreferences = UserPreferences(),
    val voiceStage: VoiceStage = VoiceStage.IDLE,
    val wakeListeningActive: Boolean = false,
    val lastTranscript: String = "",
    val lastReply: String = "",
    val lastError: String? = null,
    val glassesState: GlassesConnectionState = GlassesConnectionState.Disconnected,
    val navigationState: NavigationState = NavigationState(),
    val sosState: SosState = SosState(),
    val pendingConfirmation: PendingConfirmation? = null,
    val lastParsedIntent: ParsedIntent? = null,
    val integrationChecks: Map<IntegrationProvider, IntegrationCheckResult> = emptyMap(),
    val maskedSessionToken: String = "Not set",
    val maskedSpotifyToken: String = "Not set",
    val spotifyPlaybackState: String = "Not connected",
    val whatsappListenerConnected: Boolean = false
)

class VisionViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = PreferencesRepository(application)
    private val tokenStore = KeystoreTokenStore(application)
    private val integrationsManager = IntegrationsManager(application, tokenStore) {
        prefsState.value.backendBaseUrl
    }
    private val spotifyController = SpotifyController(application, tokenStore)
    private val speechClient = SarvamSpeechClient(application) { prefsState.value.backendBaseUrl }
    private val wakeDetector = WakeWordDetectorImpl(application)
    private val audioRecorder = CommandAudioRecorder()
    private val tonePlayer = ToneFeedbackPlayer()
    private val haptics = HapticFeedbackManager(application)
    private val intentParser = MultilingualIntentParser()
    private val conversationalNlu = ConversationalNluClient(
        backendBaseUrlProvider = { prefsState.value.backendBaseUrl },
        offlineFallbackParser = intentParser
    )
    private val sceneAnalyzer = SceneAnalyzer { prefsState.value.backendBaseUrl }
    val navigationEngine = WalkingNavigationEngine(application)
    private val everydayActions = EverydayActionsHandler(application) { prefsState.value.backendBaseUrl }
    private val sosManager = SosManager(application) {
        viewModelScope.launch { prefsRepo.setSosDeliveryVerified(true) }
    }

    private val prefsState: StateFlow<UserPreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    private var cameraSource: GlassesCameraSource = RecordedFeedCameraSource()
    private var lastTransientFrame: GlassesFrame? = null
    private var conversationContext = ConversationContext()
    private val conversationHistory = mutableListOf<ChatHistoryTurn>()

    private val _voiceStage = MutableStateFlow(VoiceStage.IDLE)
    private val _lastTranscript = MutableStateFlow("")
    private val _lastReply = MutableStateFlow("")
    private val _lastError = MutableStateFlow<String?>(null)
    private val _glassesState = MutableStateFlow<GlassesConnectionState>(GlassesConnectionState.Disconnected)
    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    private val _lastParsedIntent = MutableStateFlow<ParsedIntent?>(null)
    private val _integrationChecks = MutableStateFlow<Map<IntegrationProvider, IntegrationCheckResult>>(emptyMap())
    private val _maskedSessionToken = MutableStateFlow(tokenStore.getMaskedToken(KeystoreTokenStore.KEY_TEST_SESSION_TOKEN))
    private val _maskedSpotifyToken = MutableStateFlow(tokenStore.getMaskedToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN))

    val uiState: StateFlow<VisionUiState> = combine(
        prefsState,
        _voiceStage,
        wakeDetector.isListening,
        _lastTranscript,
        _lastReply,
        _lastError,
        _glassesState,
        navigationEngine.state,
        sosManager.state,
        _pendingConfirmation,
        _lastParsedIntent,
        _integrationChecks,
        _maskedSessionToken,
        _maskedSpotifyToken,
        spotifyController.observedPlaybackState,
        WhatsAppNotificationStore.listenerConnected
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        VisionUiState(
            prefs = values[0] as UserPreferences,
            voiceStage = values[1] as VoiceStage,
            wakeListeningActive = values[2] as Boolean,
            lastTranscript = values[3] as String,
            lastReply = values[4] as String,
            lastError = values[5] as String?,
            glassesState = values[6] as GlassesConnectionState,
            navigationState = values[7] as NavigationState,
            sosState = values[8] as SosState,
            pendingConfirmation = values[9] as PendingConfirmation?,
            lastParsedIntent = values[10] as ParsedIntent?,
            integrationChecks = values[11] as Map<IntegrationProvider, IntegrationCheckResult>,
            maskedSessionToken = values[12] as String,
            maskedSpotifyToken = values[13] as String,
            spotifyPlaybackState = values[14] as String,
            whatsappListenerConnected = values[15] as Boolean
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, VisionUiState())

    init {
        sosManager.registerReceiver()

        // Pause wake/command recognition while VISION is speaking
        viewModelScope.launch {
            speechClient.isSpeaking.collect { speaking ->
                if (speaking) {
                    _voiceStage.value = VoiceStage.SPEAKING
                    wakeDetector.pauseForSpeech()
                } else {
                    if (_voiceStage.value == VoiceStage.SPEAKING) {
                        _voiceStage.value = if (wakeDetector.isListening.value) {
                            VoiceStage.WAKE_LISTENING
                        } else {
                            VoiceStage.IDLE
                        }
                    }
                    wakeDetector.resumeAfterSpeech()
                }
            }
        }

        // Handle "Hey VISION" wake events -> listening tone -> Saaras v4 codemix transcription
        viewModelScope.launch {
            wakeDetector.wakeEvents.collect {
                handleWakeTriggered()
            }
        }

        viewModelScope.launch {
            navigationEngine.spokenCues.collect { cue ->
                speakReply(cue)
            }
        }

        viewModelScope.launch {
            sosManager.announcements.collect { msg ->
                speakReply(msg)
            }
        }

        // WhatsApp incoming notifications: read-aloud / sender-only / glasses-only playback
        viewModelScope.launch {
            WhatsAppNotificationStore.incomingEvents.collect { record ->
                handleIncomingWhatsApp(record)
            }
        }

        // Sync camera source with saved preference
        viewModelScope.launch {
            prefsState.collect { prefs ->
                if (cameraSource.mode != prefs.cameraFeedMode) {
                    cameraSource.disconnect()
                    cameraSource = createCameraSource(prefs.cameraFeedMode)
                }
                _glassesState.value = cameraSource.connectionState.value
            }
        }
    }

    private fun createCameraSource(mode: CameraFeedMode): GlassesCameraSource = when (mode) {
        CameraFeedMode.META_GLASSES -> MetaWearablesCameraSource(getApplication())
        CameraFeedMode.RECORDED_FEED -> RecordedFeedCameraSource()
        CameraFeedMode.GENERIC_STREAM -> GenericStreamCameraSource()
    }

    fun selectLanguage(language: AppLanguage) {
        viewModelScope.launch {
            prefsRepo.setLanguage(language)
            prefsRepo.setSetupCompleted(true)
            speakReply(BilingualResponses.languageSwitched(language), language)
        }
    }

    fun toggleWakeListening() {
        if (wakeDetector.isListening.value) {
            wakeDetector.stopListening()
            WakeWordForegroundService.stop(getApplication())
            _voiceStage.value = VoiceStage.IDLE
        } else {
            WakeWordForegroundService.start(getApplication())
            wakeDetector.startListening()
            _voiceStage.value = VoiceStage.WAKE_LISTENING
            viewModelScope.launch {
                speakReply(BilingualResponses.listeningReady(prefsState.value.language))
            }
        }
    }

    fun pushToTalkCommand() {
        viewModelScope.launch {
            handleWakeTriggered()
        }
    }

    private suspend fun handleWakeTriggered() {
        val lang = prefsState.value.language
        wakeDetector.pauseForSpeech()
        haptics.pulseWakeDetected()
        tonePlayer.playListeningTone()
        _voiceStage.value = VoiceStage.COMMAND_RECORDING
        _lastError.value = null

        val wav = runCatching { audioRecorder.recordCommandWav() }.getOrNull()
        if (wav == null || wav.size <= 44) {
            _voiceStage.value = VoiceStage.ERROR
            tonePlayer.playErrorTone()
            val err = BilingualResponses.serviceFailure(lang, "Microphone audio unavailable")
            _lastError.value = err
            speakReply(err, lang)
            return
        }

        _voiceStage.value = VoiceStage.TRANSCRIBING
        val keyterms = listOf("VISION", "Library", "Canteen", "Amma", "Mummy", "WhatsApp")
        val sttResult = speechClient.transcribe(wav, lang, keyterms)
        sttResult.onSuccess { transcript ->
            processTranscript(transcript)
        }.onFailure { err ->
            _voiceStage.value = VoiceStage.ERROR
            tonePlayer.playErrorTone()
            val msg = BilingualResponses.serviceFailure(lang, err.message ?: "Sarvam STT error")
            _lastError.value = msg
            speakReply(msg, lang)
        }
    }

    /**
     * Processes a transcribed or typed code-mixed command through the intent parser,
     * context/clarification state machine, confirmation gate, and action handlers.
     */
    fun processTranscript(transcript: String) {
        viewModelScope.launch {
            val lang = prefsState.value.language
            _lastTranscript.value = transcript
            conversationHistory.add(ChatHistoryTurn("user", transcript))
            if (conversationHistory.size > 16) conversationHistory.removeAt(0)

            val parsed = conversationalNlu.understand(
                transcript = transcript,
                language = lang,
                context = conversationContext,
                history = conversationHistory.toList(),
                activeDestination = navigationEngine.state.value.destinationName
            )
            _lastParsedIntent.value = parsed

            if (parsed.needsClarification) {
                val clarificationType = when (parsed.action) {
                    IntentAction.NAVIGATE -> {
                        if (parsed.destination.equals("library", ignoreCase = true)) {
                            PendingClarificationType.DESTINATION_DISAMBIGUATION
                        } else {
                            PendingClarificationType.DESTINATION
                        }
                    }
                    IntentAction.CALL -> PendingClarificationType.CONTACT
                    IntentAction.WHATSAPP_DRAFT -> PendingClarificationType.CONTACT
                    else -> null
                }
                if (clarificationType != null) {
                    conversationContext = conversationContext.copy(
                        pendingClarification = PendingClarification(clarificationType, parsed)
                    )
                }
                speakReply(parsed.clarificationPrompt ?: BilingualResponses.didNotUnderstand(lang), lang)
                return@launch
            }

            // Clear pending clarification once resolved
            conversationContext = conversationContext.copy(pendingClarification = null)

            when (parsed.action) {
                IntentAction.CONFIRM -> {
                    val pending = conversationContext.pendingConfirmation
                    if (pending != null) {
                        conversationContext = conversationContext.copy(pendingConfirmation = null)
                        _pendingConfirmation.value = null
                        executeConfirmedAction(pending, lang)
                    } else {
                        speakReply(BilingualResponses.didNotUnderstand(lang), lang)
                    }
                }
                IntentAction.CHANGE -> {
                    val pending = conversationContext.pendingConfirmation
                    if (pending != null && pending.type == PendingConfirmationType.WHATSAPP_REPLY) {
                        val base = pending.intent.copy(message = null)
                        conversationContext = conversationContext.copy(
                            pendingConfirmation = null,
                            pendingClarification = PendingClarification(PendingClarificationType.MESSAGE, base)
                        )
                        _pendingConfirmation.value = null
                        val prompt = if (lang == AppLanguage.TAMIL) {
                            "சரி, புதிய reply செய்தியை சொல்லுங்க."
                        } else {
                            "ठीक है, नया reply संदेश बोलिए।"
                        }
                        speakReply(prompt, lang)
                    } else {
                        conversationContext = conversationContext.copy(pendingConfirmation = null)
                        _pendingConfirmation.value = null
                        speakReply(BilingualResponses.askDestination(lang), lang)
                    }
                }
                IntentAction.CANCEL -> {
                    conversationContext = conversationContext.copy(
                        pendingConfirmation = null,
                        pendingClarification = null
                    )
                    _pendingConfirmation.value = null
                    if (sosManager.state.value.status.name in setOf("COUNTDOWN", "FALL_CHECK")) {
                        sosManager.cancelSos(lang)
                    } else {
                        speakReply(BilingualResponses.cancelled(lang), lang)
                    }
                }
                IntentAction.STOP -> {
                    speechClient.stopSpeaking()
                    navigationEngine.stopNavigation()
                    conversationContext = conversationContext.copy(
                        pendingConfirmation = null,
                        pendingClarification = null
                    )
                    _pendingConfirmation.value = null
                    speakReply(BilingualResponses.stopped(lang), lang)
                }
                IntentAction.REPEAT -> {
                    val last = conversationContext.lastSpokenReply ?: BilingualResponses.didNotUnderstand(lang)
                    speakReply(last, lang)
                }
                IntentAction.SWITCH_LANGUAGE -> {
                    val target = parsed.targetLanguage ?: lang
                    selectLanguage(target)
                }
                IntentAction.TIME -> {
                    speakReply(everydayActions.getCurrentTimeReply(lang), lang)
                }
                IntentAction.WEATHER -> {
                    val reply = everydayActions.getWeatherReply(lang, navigationEngine.getLastLocation())
                    speakReply(reply, lang)
                }
                IntentAction.TRAFFIC -> {
                    val dest = navigationEngine.state.value.destinationName ?: conversationContext.lastDestination
                    speakReply(everydayActions.getTrafficReply(dest, lang), lang)
                }
                IntentAction.LOCATION, IntentAction.WHERE_AM_I -> {
                    speakReply(navigationEngine.getWhereAmIReply(lang), lang)
                }
                IntentAction.NEXT_TURN -> {
                    speakReply(navigationEngine.getNextTurnReply(lang), lang)
                }
                IntentAction.NAVIGATE -> {
                    val dest = parsed.destination ?: return@launch
                    val prompt = BilingualResponses.confirmNavigation(lang, dest)
                    val pending = PendingConfirmation(PendingConfirmationType.NAVIGATE, parsed, prompt)
                    conversationContext = conversationContext.copy(pendingConfirmation = pending)
                    _pendingConfirmation.value = pending
                    speakReply(prompt, lang)
                }
                IntentAction.CALL -> {
                    val contact = parsed.contact ?: return@launch
                    val prompt = BilingualResponses.confirmCall(lang, contact)
                    val pending = PendingConfirmation(PendingConfirmationType.CALL, parsed, prompt)
                    conversationContext = conversationContext.copy(pendingConfirmation = pending)
                    _pendingConfirmation.value = pending
                    speakReply(prompt, lang)
                }
                IntentAction.READ_WHATSAPP -> {
                    val latest = WhatsAppNotificationStore.latestMessage.value
                    if (latest == null) {
                        val msg = when (lang) {
                            AppLanguage.TAMIL -> "புதிய WhatsApp செய்தி எதுவும் இல்ல. Notification access ஆன்-ல இருக்கான்னு பாருங்க."
                            AppLanguage.HINDI -> "कोई नया WhatsApp संदेश नहीं है। जाँचें कि Notification access चालू है।"
                        }
                        speakReply(msg, lang)
                    } else {
                        speakReply(formatWhatsAppAnnouncement(latest, WhatsAppReadMode.READ_ALOUD, lang), lang)
                    }
                }
                IntentAction.REPLY_WHATSAPP -> {
                    val target = WhatsAppNotificationStore.latestMessage.value
                    if (target == null || target.replyRemoteInput == null) {
                        val msg = when (lang) {
                            AppLanguage.TAMIL -> "Reply பண்ணக்கூடிய WhatsApp notification கிடைக்கல."
                            AppLanguage.HINDI -> "Reply करने के लिए कोई सक्रिय WhatsApp notification नहीं मिला।"
                        }
                        speakReply(msg, lang)
                        return@launch
                    }
                    val replyText = parsed.message ?: return@launch
                    val prompt = when (lang) {
                        AppLanguage.TAMIL -> "${target.sender}-க்கு '$replyText' அப்படின்னு reply அனுப்பவா? Send, Change it, அல்லது Cancel சொல்லுங்க."
                        AppLanguage.HINDI -> "${target.sender} को '$replyText' reply भेजें? Send, Change it, या Cancel बोलिए।"
                    }
                    val pending = PendingConfirmation(
                        type = PendingConfirmationType.WHATSAPP_REPLY,
                        intent = parsed.copy(contact = target.sender, message = replyText),
                        spokenPrompt = prompt,
                        boundNotificationKey = target.notificationKey
                    )
                    conversationContext = conversationContext.copy(pendingConfirmation = pending)
                    _pendingConfirmation.value = pending
                    speakReply(prompt, lang)
                }
                IntentAction.WHATSAPP_DRAFT -> {
                    // New WhatsApp chats require a verified hands-free send path; prefilled tap drafts do not pass.
                    val msg = when (lang) {
                        AppLanguage.TAMIL -> "புதிய WhatsApp chat-க்கு hands-free அனுப்பும் வசதி Android-ல இல்லை; வந்த செய்திகளுக்கு மட்டும் 'Reply to that message' மூலம் reply பண்ணலாம்."
                        AppLanguage.HINDI -> "नए WhatsApp chat के लिए hands-free भेजने की सुविधा उपलब्ध नहीं है; आए हुए संदेशों पर आप 'Reply to that message' से reply कर सकते हैं।"
                    }
                    speakReply(msg, lang)
                }
                IntentAction.DESCRIBE_SCENE -> {
                    val isFollowUp = !parsed.query.isNullOrBlank() && lastTransientFrame != null &&
                        !parsed.query.lowercase().contains("front") &&
                        !parsed.query.lowercase().contains("munnadi") &&
                        !parsed.query.lowercase().contains("saamne")
                    val frame = if (isFollowUp) lastTransientFrame else {
                        cameraSource.captureFreshFrame().also { lastTransientFrame = it }
                    }
                    val desc = sceneAnalyzer.describeFrame(frame, parsed.query, lang)
                    conversationContext = conversationContext.copy(lastSceneSummary = desc)
                    speakReply(desc, lang)
                }
                IntentAction.FIND_ENTRANCE -> {
                    val dest = parsed.destination
                        ?: navigationEngine.state.value.destinationName
                        ?: conversationContext.lastDestination
                        ?: "Library"
                    speakReply(BilingualResponses.askStopAndPanHead(lang, dest), lang)
                    val frame = cameraSource.captureFreshFrame()
                    lastTransientFrame = frame
                    val aim = sceneAnalyzer.evaluateEntranceAim(frame, dest, lang)
                    if (aim.centered) haptics.pulseEntranceCentered() else haptics.pulseEntranceOffCenter()
                    speakReply(aim.cue, lang)
                }
                IntentAction.READ_TEXT -> {
                    val frame = cameraSource.captureFreshFrame().also { lastTransientFrame = it }
                    val textReply = sceneAnalyzer.readVisibleText(frame, lang)
                    haptics.pulseSuccess()
                    speakReply(textReply, lang)
                }
                IntentAction.CHECK_LIGHT_OR_COLOR -> {
                    val frame = cameraSource.captureFreshFrame().also { lastTransientFrame = it }
                    val lightReply = sceneAnalyzer.checkLightAndColor(frame, lang)
                    haptics.pulseSuccess()
                    speakReply(lightReply, lang)
                }
                IntentAction.SPEECH_PACE -> {
                    val currentPace = prefsState.value.speechPace
                    val newPace = if (parsed.query == "slower") {
                        (currentPace - 0.15f).coerceAtLeast(0.75f)
                    } else {
                        (currentPace + 0.15f).coerceAtMost(1.5f)
                    }
                    prefsRepo.setSpeechPace(newPace)
                    val reply = when (lang) {
                        AppLanguage.TAMIL -> "பேசும் வேகம் ${"%.2f".format(newPace)} ஆக மாற்றப்பட்டது."
                        AppLanguage.HINDI -> "बोलने की गति ${"%.2f".format(newPace)} कर दी गई है।"
                    }
                    speakReply(reply, lang)
                }
                IntentAction.MUSIC -> {
                    speakReply(spotifyController.playSong(parsed.query, lang), lang)
                }
                IntentAction.SPOTIFY_PAUSE -> {
                    speakReply(spotifyController.pause(lang), lang)
                }
                IntentAction.SPOTIFY_RESUME -> {
                    speakReply(spotifyController.resume(lang), lang)
                }
                IntentAction.SOS -> {
                    haptics.pulseSosAlert()
                    val p = prefsState.value
                    sosManager.triggerSos(
                        contactName = p.trustedContactName,
                        contactPhone = p.trustedContactPhone,
                        shareLocation = p.sosShareLocation,
                        location = navigationEngine.getLastLocation(),
                        language = lang
                    )
                }
                IntentAction.CHAT -> {
                    val reply = parsed.spokenReply ?: BilingualResponses.didNotUnderstand(lang)
                    speakReply(reply, lang)
                }
                IntentAction.UNKNOWN -> {
                    speakReply(parsed.spokenReply ?: BilingualResponses.didNotUnderstand(lang), lang)
                }
            }
        }
    }

    private fun executeConfirmedAction(pending: PendingConfirmation, lang: AppLanguage) {
        when (pending.type) {
            PendingConfirmationType.NAVIGATE -> {
                val dest = pending.intent.destination ?: return
                conversationContext = conversationContext.copy(lastDestination = dest)
                navigationEngine.prepareWalkingRoute(dest, lang)
            }
            PendingConfirmationType.CALL -> {
                val contact = pending.intent.contact ?: return
                val reply = everydayActions.placeCall(contact, lang)
                viewModelScope.launch { speakReply(reply, lang) }
            }
            PendingConfirmationType.WHATSAPP_REPLY -> {
                val replyText = pending.intent.message ?: return
                val target = WhatsAppNotificationStore.getMessageForReply(pending.boundNotificationKey)
                val reply = if (target == null) {
                    when (lang) {
                        AppLanguage.TAMIL -> "அந்த WhatsApp notification காலாவதியாகிடுச்சு."
                        AppLanguage.HINDI -> "वह WhatsApp notification अब समाप्त हो गया है।"
                    }
                } else {
                    when (val res = WhatsAppNotificationStore.sendReply(getApplication(), target, replyText)) {
                        is ReplySubmitResult.Submitted -> when (lang) {
                            AppLanguage.TAMIL -> "Reply submitted: ${res.recipient}-க்கு அனுப்பப்பட்டது."
                            AppLanguage.HINDI -> "Reply submitted: ${res.recipient} को भेज दिया गया।"
                        }
                        ReplySubmitResult.DuplicateBlocked -> when (lang) {
                            AppLanguage.TAMIL -> "இந்த செய்திக்கு ஏற்கனவே reply அனுப்பியாச்சு."
                            AppLanguage.HINDI -> "इस संदेश पर पहले ही reply भेजा जा चुका है।"
                        }
                        ReplySubmitResult.ExpiredOrUnavailable -> when (lang) {
                            AppLanguage.TAMIL -> "Reply action காலாவதியாகிடுச்சு அல்லது கிடைக்கல."
                            AppLanguage.HINDI -> "Reply action समाप्त हो गया है या उपलब्ध नहीं है।"
                        }
                        is ReplySubmitResult.Failed -> "Reply failed: ${res.reason}"
                    }
                }
                viewModelScope.launch { speakReply(reply, lang) }
            }
        }
    }

    fun confirmPendingTouch() {
        val pending = conversationContext.pendingConfirmation ?: return
        conversationContext = conversationContext.copy(pendingConfirmation = null)
        _pendingConfirmation.value = null
        executeConfirmedAction(pending, prefsState.value.language)
    }

    fun cancelPendingTouch() {
        conversationContext = conversationContext.copy(pendingConfirmation = null)
        _pendingConfirmation.value = null
        viewModelScope.launch { speakReply(BilingualResponses.cancelled(prefsState.value.language)) }
    }

    fun setCameraMode(mode: CameraFeedMode, activity: Activity?) {
        viewModelScope.launch {
            prefsRepo.setCameraFeedMode(mode)
            cameraSource.disconnect()
            cameraSource = createCameraSource(mode)
            cameraSource.connect(activity)
            _glassesState.value = cameraSource.connectionState.value
        }
    }

    fun connectGlasses(activity: Activity?) {
        viewModelScope.launch {
            cameraSource.connect(activity)
            _glassesState.value = cameraSource.connectionState.value
        }
    }

    fun startNavigationGuidanceManual() = navigationEngine.manualStartGuidance()
    fun advanceSampleWaypoint() = navigationEngine.advanceSampleWaypointForDemo()

    fun triggerSosButton() {
        val p = prefsState.value
        sosManager.triggerSos(
            contactName = p.trustedContactName,
            contactPhone = p.trustedContactPhone,
            shareLocation = p.sosShareLocation,
            location = navigationEngine.getLastLocation(),
            language = p.language
        )
    }

    fun cancelSosButton() = sosManager.cancelSos(prefsState.value.language)

    fun simulateFallButton() {
        val p = prefsState.value
        sosManager.simulateFallDetected(
            contactName = p.trustedContactName,
            contactPhone = p.trustedContactPhone,
            shareLocation = p.sosShareLocation,
            location = navigationEngine.getLastLocation(),
            autoEscalationOptIn = p.autoFallEscalationOptIn,
            deliveryVerified = p.sosDeliveryVerified,
            safeTestCannotDispatch = true,
            language = p.language
        )
    }

    fun saveTrustedContact(name: String, phone: String) {
        viewModelScope.launch { prefsRepo.setTrustedContact(name, phone) }
    }

    fun setSosShareLocation(share: Boolean) {
        viewModelScope.launch { prefsRepo.setSosShareLocation(share) }
    }

    fun setAutoFallOptIn(optIn: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoFallEscalationOptIn(optIn) }
    }

    fun setBackendBaseUrl(url: String) {
        viewModelScope.launch { prefsRepo.setBackendBaseUrl(url) }
    }

    fun setWakeWhileLockedVerified(verified: Boolean) {
        viewModelScope.launch { prefsRepo.setWakeWhileLockedVerified(verified) }
    }

    fun setSpeechPace(pace: Float) {
        viewModelScope.launch { prefsRepo.setSpeechPace(pace) }
    }

    fun setHighContrastLowVision(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHighContrastLowVision(enabled) }
    }

    fun setWhatsAppReadMode(mode: WhatsAppReadMode) {
        viewModelScope.launch { prefsRepo.setWhatsAppReadMode(mode) }
    }

    fun setWhatsAppGlassesOnly(glassesOnly: Boolean) {
        viewModelScope.launch { prefsRepo.setWhatsAppGlassesOnly(glassesOnly) }
    }

    fun setSpotifyClientId(clientId: String) {
        viewModelScope.launch { prefsRepo.setSpotifyClientId(clientId) }
    }

    fun saveSessionToken(token: String) {
        tokenStore.saveToken(KeystoreTokenStore.KEY_TEST_SESSION_TOKEN, token)
        _maskedSessionToken.value = tokenStore.getMaskedToken(KeystoreTokenStore.KEY_TEST_SESSION_TOKEN)
    }

    fun saveSpotifyToken(token: String) {
        tokenStore.saveToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN, token)
        _maskedSpotifyToken.value = tokenStore.getMaskedToken(KeystoreTokenStore.KEY_SPOTIFY_ACCESS_TOKEN)
    }

    fun authorizeSpotify() {
        spotifyController.beginAuthorization(prefsState.value.spotifyClientId)
    }

    fun testIntegration(provider: IntegrationProvider) {
        viewModelScope.launch {
            val result = integrationsManager.testProvider(provider)
            _integrationChecks.value = _integrationChecks.value + (provider to result)
        }
    }

    fun resetConnectionsAndSignOut() {
        tokenStore.clearAll()
        spotifyController.signOut()
        _maskedSessionToken.value = "Not set"
        _maskedSpotifyToken.value = "Not set"
        _integrationChecks.value = emptyMap()
        viewModelScope.launch {
            prefsRepo.setWakeWhileLockedVerified(false)
            prefsRepo.setSosDeliveryVerified(false)
        }
    }

    fun openNotificationAccessSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { getApplication<Application>().startActivity(intent) }
    }

    private suspend fun handleIncomingWhatsApp(record: WhatsAppMessageRecord) {
        val p = prefsState.value
        if (p.whatsappReadMode == WhatsAppReadMode.OFF) return
        if (p.whatsappGlassesOnly && !isBluetoothAudioConnected()) return
        speakReply(formatWhatsAppAnnouncement(record, p.whatsappReadMode, p.language), p.language)
    }

    private fun formatWhatsAppAnnouncement(
        record: WhatsAppMessageRecord,
        mode: WhatsAppReadMode,
        lang: AppLanguage
    ): String {
        if (mode == WhatsAppReadMode.SENDER_ONLY) {
            return when (lang) {
                AppLanguage.TAMIL -> "${record.sender} கிட்ட இருந்து WhatsApp செய்தி வந்திருக்கு."
                AppLanguage.HINDI -> "${record.sender} का WhatsApp संदेश आया है।"
            }
        }
        if (record.previewHidden || record.messageText.isNullOrBlank()) {
            return when (lang) {
                AppLanguage.TAMIL -> "${record.sender} கிட்ட இருந்து WhatsApp செய்தி வந்திருக்கு, ஆனால் preview மறைக்கப்பட்டிருக்கு."
                AppLanguage.HINDI -> "${record.sender} का WhatsApp संदेश आया है, लेकिन preview छिपा हुआ है।"
            }
        }
        return when (lang) {
            AppLanguage.TAMIL -> "${record.sender} அனுப்பிய செய்தி: ${record.messageText}."
            AppLanguage.HINDI -> "${record.sender} ने लिखा है: ${record.messageText}।"
        }
    }

    private fun isBluetoothAudioConnected(): Boolean {
        val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    private suspend fun speakReply(text: String, language: AppLanguage = prefsState.value.language) {
        _lastReply.value = text
        conversationContext = conversationContext.copy(lastSpokenReply = text)
        conversationHistory.add(ChatHistoryTurn("assistant", text))
        if (conversationHistory.size > 16) conversationHistory.removeAt(0)
        val result = speechClient.speak(text, language, prefsState.value.speechPace)
        result.onFailure {
            // Local TTS fallback already ran inside SarvamSpeechClient
            _lastError.value = "Sarvam Bulbul unreachable; used on-device TTS fallback."
        }
    }

    override fun onCleared() {
        super.onCleared()
        wakeDetector.stopListening()
        speechClient.release()
        tonePlayer.release()
        navigationEngine.stopLocationUpdates()
        sosManager.unregisterReceiver()
    }
}
