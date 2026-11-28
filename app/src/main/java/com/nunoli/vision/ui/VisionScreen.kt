package com.nunoli.vision.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nunoli.vision.R
import com.nunoli.vision.VisionUiState
import com.nunoli.vision.integrations.IntegrationProvider
import com.nunoli.vision.integrations.IntegrationStatusKind
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.CameraFeedMode
import com.nunoli.vision.model.GlassesConnectionState
import com.nunoli.vision.model.NavigationPhase
import com.nunoli.vision.model.SosStatus
import com.nunoli.vision.notifications.WhatsAppReadMode

@Composable
fun VisionScreen(
    state: VisionUiState,
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleWakeListening: () -> Unit,
    onPushToTalk: () -> Unit,
    onSubmitTextCommand: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onSelectCameraMode: (CameraFeedMode) -> Unit,
    onConnectGlasses: () -> Unit,
    onManualStartGuidance: () -> Unit,
    onAdvanceDemoWaypoint: () -> Unit,
    onTriggerSos: () -> Unit,
    onCancelSos: () -> Unit,
    onSimulateFall: () -> Unit,
    onSaveTrustedContact: (String, String) -> Unit,
    onSetSosShareLocation: (Boolean) -> Unit,
    onSetAutoFallOptIn: (Boolean) -> Unit,
    onSetBackendUrl: (String) -> Unit,
    onSetWakeLockedVerified: (Boolean) -> Unit,
    onSetSpeechPace: (Float) -> Unit,
    onSetHighContrast: (Boolean) -> Unit,
    onSaveSessionToken: (String) -> Unit,
    onSaveSpotifyToken: (String) -> Unit,
    onSetSpotifyClientId: (String) -> Unit,
    onAuthorizeSpotify: () -> Unit,
    onTestIntegration: (IntegrationProvider) -> Unit,
    onResetConnections: () -> Unit,
    onSetWhatsAppReadMode: (WhatsAppReadMode) -> Unit,
    onSetWhatsAppGlassesOnly: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit
) {
    var showCaregiverSetup by remember { mutableStateOf(false) }
    val highContrast = state.prefs.highContrastLowVision
    val containerBg = if (highContrast) Color(0xFF070B12) else MaterialTheme.colorScheme.background
    val accentText = if (highContrast) Color(0xFF38BDF8) else Color.Unspecified

    Scaffold(containerColor = containerBg) { innerPadding ->
        if (!showCaregiverSetup) {
            EyesFreePrimaryScreen(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                state = state,
                accentText = accentText,
                onPushToTalk = onPushToTalk,
                onToggleWakeListening = onToggleWakeListening,
                onSubmitTextCommand = onSubmitTextCommand,
                onConfirmPending = onConfirmPending,
                onCancelPending = onCancelPending,
                onTriggerSos = onTriggerSos,
                onCancelSos = onCancelSos,
                onSelectLanguage = onSelectLanguage,
                onOpenCaregiverSetup = { showCaregiverSetup = true }
            )
        } else {
            CaregiverSetupScreen(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                state = state,
                onBackToEyesFree = { showCaregiverSetup = false },
                onSelectLanguage = onSelectLanguage,
                onSubmitTextCommand = onSubmitTextCommand,
                onSelectCameraMode = onSelectCameraMode,
                onConnectGlasses = onConnectGlasses,
                onManualStartGuidance = onManualStartGuidance,
                onAdvanceDemoWaypoint = onAdvanceDemoWaypoint,
                onSimulateFall = onSimulateFall,
                onSaveTrustedContact = onSaveTrustedContact,
                onSetSosShareLocation = onSetSosShareLocation,
                onSetAutoFallOptIn = onSetAutoFallOptIn,
                onSetBackendUrl = onSetBackendUrl,
                onSetWakeLockedVerified = onSetWakeLockedVerified,
                onSetSpeechPace = onSetSpeechPace,
                onSetHighContrast = onSetHighContrast,
                onSaveSessionToken = onSaveSessionToken,
                onSaveSpotifyToken = onSaveSpotifyToken,
                onSetSpotifyClientId = onSetSpotifyClientId,
                onAuthorizeSpotify = onAuthorizeSpotify,
                onTestIntegration = onTestIntegration,
                onResetConnections = onResetConnections,
                onSetWhatsAppReadMode = onSetWhatsAppReadMode,
                onSetWhatsAppGlassesOnly = onSetWhatsAppGlassesOnly,
                onOpenNotificationAccess = onOpenNotificationAccess
            )
        }
    }
}

/**
 * Clutter-free primary screen designed for blind and visionless users:
 * zero text fields, zero scrolling, huge tactile buttons, and live TalkBack announcements.
 */
@Composable
private fun EyesFreePrimaryScreen(
    modifier: Modifier,
    state: VisionUiState,
    accentText: Color,
    onPushToTalk: () -> Unit,
    onToggleWakeListening: () -> Unit,
    onSubmitTextCommand: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onTriggerSos: () -> Unit,
    onCancelSos: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onOpenCaregiverSetup: () -> Unit
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Brand Logo Header (VISION by NUNOLI)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.vision_logo),
                contentDescription = "VISION by NUNOLI",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(52.dp)
            )
        }

        // Live spoken status banner for TalkBack & low-vision users
        Text(
            text = state.lastReply.ifBlank { "VISION Ready — Tap below or say Hey VISION" },
            color = accentText,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
        )

        // Pending confirmation overlay (Confirm / Cancel with huge buttons)
        state.pendingConfirmation?.let { pending ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E20))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(pending.spokenPrompt, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = onConfirmPending,
                            modifier = Modifier.weight(1f).height(64.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                        ) { Text("YES / CONFIRM", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                        Button(
                            onClick = onCancelPending,
                            modifier = Modifier.weight(1f).height(64.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF424242))
                        ) { Text("NO / CANCEL", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }

        // 1. Giant Hero Button: Tap Anywhere to Speak (plus Volume Up long-press shortcut)
        Button(
            onClick = onPushToTalk,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.3f)
                .semantics {
                    contentDescription = "Tap to speak to VISION in ${state.prefs.language.displayName} or English"
                },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "SPEAK TO VISION",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Status: ${state.voiceStage.name} • Hold Volume Up anytime",
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 2. Wake-word toggle ("Hey VISION")
        Button(
            onClick = onToggleWakeListening,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .semantics {
                    contentDescription = if (state.wakeListeningActive) {
                        "Stop Hey VISION hands-free listening"
                    } else {
                        "Start Hey VISION hands-free listening"
                    }
                },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.wakeListeningActive) Color(0xFF1B5E20) else Color(0xFF263238)
            )
        ) {
            Text(
                text = if (state.wakeListeningActive) "Hey VISION: ON (Tap to Pause)" else "Start Listening ('Hey VISION')",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // 3. Two giant visual-assistance buttons
        Row(
            modifier = Modifier.fillMaxWidth().weight(0.9f),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { onSubmitTextCommand("Munnadi enna irukku?") },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .semantics { contentDescription = "Describe what is in front of me" },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
            ) {
                Text("WHAT'S AHEAD", fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            Button(
                onClick = { onSubmitTextCommand("Read this") },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .semantics { contentDescription = "Read printed text or medicine label offline" },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A))
            ) {
                Text("READ TEXT", fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        }

        // 4. Navigation / Light Check + Emergency SOS
        Row(
            modifier = Modifier.fillMaxWidth().weight(0.9f),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val navActive = state.navigationState.phase != NavigationPhase.IDLE
            Button(
                onClick = {
                    if (navActive) onSubmitTextCommand("Find the entrance")
                    else onSubmitTextCommand("Light on-aa irukka?")
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .semantics {
                        contentDescription = if (navActive) "Find the entrance" else "Check room light and color"
                    },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E7490))
            ) {
                Text(
                    text = if (navActive) "FIND ENTRANCE" else "LIGHT / COLOR",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }

            val sosActive = state.sosState.status == SosStatus.COUNTDOWN || state.sosState.status == SosStatus.FALL_CHECK
            Button(
                onClick = { if (sosActive) onCancelSos() else onTriggerSos() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .semantics {
                        contentDescription = if (sosActive) "Cancel SOS countdown" else "Emergency SOS help button"
                    },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (sosActive) Color(0xFF424242) else Color(0xFFC62828)
                )
            ) {
                Text(
                    text = if (sosActive) "CANCEL SOS (${state.sosState.countdownSecondsRemaining}s)" else "SOS HELP",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 5. Compact Bottom Bar: Language Toggle + Caregiver Setup
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val nextLang = if (state.prefs.language == AppLanguage.TAMIL) AppLanguage.HINDI else AppLanguage.TAMIL
            OutlinedButton(
                onClick = { onSelectLanguage(nextLang) },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .semantics { contentDescription = "Switch language to ${nextLang.displayName}" }
            ) {
                Text("${state.prefs.language.nativeLabel} → ${nextLang.displayName}")
            }
            OutlinedButton(
                onClick = onOpenCaregiverSetup,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .semantics { contentDescription = "Open Caregiver Setup and Testing" }
            ) {
                Text("Caregiver Setup")
            }
        }
    }
}

/**
 * Secondary configuration & testing screen for sighted caregivers or initial setup.
 */
@Composable
private fun CaregiverSetupScreen(
    modifier: Modifier,
    state: VisionUiState,
    onBackToEyesFree: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSubmitTextCommand: (String) -> Unit,
    onSelectCameraMode: (CameraFeedMode) -> Unit,
    onConnectGlasses: () -> Unit,
    onManualStartGuidance: () -> Unit,
    onAdvanceDemoWaypoint: () -> Unit,
    onSimulateFall: () -> Unit,
    onSaveTrustedContact: (String, String) -> Unit,
    onSetSosShareLocation: (Boolean) -> Unit,
    onSetAutoFallOptIn: (Boolean) -> Unit,
    onSetBackendUrl: (String) -> Unit,
    onSetWakeLockedVerified: (Boolean) -> Unit,
    onSetSpeechPace: (Float) -> Unit,
    onSetHighContrast: (Boolean) -> Unit,
    onSaveSessionToken: (String) -> Unit,
    onSaveSpotifyToken: (String) -> Unit,
    onSetSpotifyClientId: (String) -> Unit,
    onAuthorizeSpotify: () -> Unit,
    onTestIntegration: (IntegrationProvider) -> Unit,
    onResetConnections: () -> Unit,
    onSetWhatsAppReadMode: (WhatsAppReadMode) -> Unit,
    onSetWhatsAppGlassesOnly: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit
) {
    var typedCommand by remember { mutableStateOf("") }
    var contactNameInput by remember(state.prefs.trustedContactName) { mutableStateOf(state.prefs.trustedContactName) }
    var contactPhoneInput by remember(state.prefs.trustedContactPhone) { mutableStateOf(state.prefs.trustedContactPhone) }
    var backendUrlInput by remember(state.prefs.backendBaseUrl) { mutableStateOf(state.prefs.backendBaseUrl) }
    var sessionTokenInput by remember { mutableStateOf("") }
    var spotifyClientIdInput by remember(state.prefs.spotifyClientId) { mutableStateOf(state.prefs.spotifyClientId) }
    var spotifyTokenInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Button(
            onClick = onBackToEyesFree,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D47A1))
        ) {
            Text("← Back to Eyes-Free Blind Mode", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }

        Text("Caregiver Setup & Diagnostics", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })

        // Language & Accessibility Settings
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Language, Speech Speed & Display", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        Button(
                            onClick = { onSelectLanguage(lang) },
                            modifier = Modifier.weight(1f).height(50.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.prefs.language == lang) Color(0xFF00695C) else Color(0xFF37474F)
                            )
                        ) { Text("${lang.nativeLabel} (${lang.displayName})") }
                    }
                }
                Text("Speech Speed (${"%.2f".format(state.prefs.speechPace)}x)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.8f to "Slow", 1.0f to "Normal", 1.25f to "Fast").forEach { (pace, label) ->
                        val active = kotlin.math.abs(state.prefs.speechPace - pace) < 0.05f
                        OutlinedButton(onClick = { onSetSpeechPace(pace) }, modifier = Modifier.weight(1f)) {
                            Text(if (active) "✓ $label" else label)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = state.prefs.highContrastLowVision, onCheckedChange = onSetHighContrast)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("High-Contrast Low-Vision Mode (Black/Yellow)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.prefs.wakeWhileLockedVerified, onCheckedChange = onSetWakeLockedVerified)
                    Text("Verified 'Hey VISION' wake while phone locked", fontSize = 13.sp)
                }
            }
        }

        // Smart Glasses Feed Mode
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Smart Glasses Connection", fontWeight = FontWeight.SemiBold)
                val glassesLabel = when (val g = state.glassesState) {
                    GlassesConnectionState.Disconnected -> "Disconnected"
                    GlassesConnectionState.Connecting -> "Connecting..."
                    is GlassesConnectionState.Connected -> "Connected: ${g.deviceName}"
                    is GlassesConnectionState.Error -> "Error: ${g.reason}"
                }
                Text("Status: $glassesLabel")
                CameraFeedMode.entries.forEach { mode ->
                    OutlinedButton(onClick = { onSelectCameraMode(mode) }, modifier = Modifier.fillMaxWidth()) {
                        Text((if (state.prefs.cameraFeedMode == mode) "✓ " else "") + mode.label)
                    }
                }
                Button(onClick = onConnectGlasses, modifier = Modifier.fillMaxWidth()) { Text("Connect Selected Feed") }
            }
        }

        // Navigation Demo & Diagnostics
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val nav = state.navigationState
                Text("Navigation Status: ${nav.phase.name}" + if (nav.usingSampleRoute) " (Sample Route)" else "")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onManualStartGuidance,
                        enabled = nav.phase == NavigationPhase.ROUTE_READY_WAITING_MOTION,
                        modifier = Modifier.weight(1f)
                    ) { Text("Start Guidance") }
                    Button(
                        onClick = onAdvanceDemoWaypoint,
                        enabled = nav.phase != NavigationPhase.IDLE,
                        modifier = Modifier.weight(1f)
                    ) { Text("Next Waypoint") }
                }
                OutlinedTextField(
                    value = typedCommand,
                    onValueChange = { typedCommand = it },
                    label = { Text("Simulate spoken input (Tamil / English / Hindi)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (typedCommand.isNotBlank()) {
                            onSubmitTextCommand(typedCommand)
                            typedCommand = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Send Test Utterance") }
                Text("Last Transcript: ${state.lastTranscript.ifBlank { "—" }}")
                Text("Parsed Action: ${state.lastParsedIntent?.action ?: "—"}")
            }
        }

        // SOS Trusted Contact & Fall Simulation
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SOS Trusted Contact & Safety", fontWeight = FontWeight.SemiBold)
                Text("SOS Status: ${state.sosState.status.name} — ${state.sosState.statusMessage}")
                OutlinedTextField(
                    value = contactNameInput,
                    onValueChange = { contactNameInput = it },
                    label = { Text("Trusted Contact Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = contactPhoneInput,
                    onValueChange = { contactPhoneInput = it },
                    label = { Text("Trusted Contact Phone") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = { onSaveTrustedContact(contactNameInput, contactPhoneInput) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Save Trusted Contact")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = state.prefs.sosShareLocation, onCheckedChange = onSetSosShareLocation)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Share GPS location in SOS SMS")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = state.prefs.autoFallEscalationOptIn, onCheckedChange = onSetAutoFallOptIn)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Opt-in: auto-escalate fall if no reply")
                }
                OutlinedButton(onClick = onSimulateFall, modifier = Modifier.fillMaxWidth()) {
                    Text("Simulate Fall Check")
                }
            }
        }

        // Settings -> Integrations (Keystore-backed tokens, provider tests, reset/sign-out)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Settings → Integrations", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = backendUrlInput,
                    onValueChange = { backendUrlInput = it },
                    label = { Text("Backend URL (http://<mac-ip>:8787)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = { onSetBackendUrl(backendUrlInput) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Save Backend URL")
                }

                Text("Test-Session Token (Keystore-encrypted): ${state.maskedSessionToken}", fontSize = 13.sp)
                OutlinedTextField(
                    value = sessionTokenInput,
                    onValueChange = { sessionTokenInput = it },
                    label = { Text("Enter Test-Session Token (masked on save)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onSaveSessionToken(sessionTokenInput)
                        sessionTokenInput = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Masked Session Token") }

                Text("Spotify Playback: ${state.spotifyPlaybackState} (Token: ${state.maskedSpotifyToken})", fontSize = 13.sp)
                OutlinedTextField(
                    value = spotifyClientIdInput,
                    onValueChange = { spotifyClientIdInput = it },
                    label = { Text("Spotify Public Client ID") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onSetSpotifyClientId(spotifyClientIdInput)
                            onAuthorizeSpotify()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Authorize Spotify") }
                    OutlinedButton(onClick = { onSetSpotifyClientId(spotifyClientIdInput) }, modifier = Modifier.weight(1f)) {
                        Text("Save Client ID")
                    }
                }
                OutlinedTextField(
                    value = spotifyTokenInput,
                    onValueChange = { spotifyTokenInput = it },
                    label = { Text("Spotify OAuth Token (Keystore-encrypted)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onSaveSpotifyToken(spotifyTokenInput)
                        spotifyTokenInput = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Spotify Token") }

                Text("Provider Connection Tests", fontWeight = FontWeight.SemiBold)
                IntegrationProvider.entries.forEach { provider ->
                    val check = state.integrationChecks[provider]
                    val statusColor = when (check?.status) {
                        IntegrationStatusKind.OK -> Color(0xFF81C784)
                        IntegrationStatusKind.AUTH_ERROR,
                        IntegrationStatusKind.PERMISSION_ERROR,
                        IntegrationStatusKind.QUOTA_ERROR,
                        IntegrationStatusKind.CONNECTION_ERROR -> Color(0xFFFFAB91)
                        else -> Color.LightGray
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(provider.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(check?.message ?: "Not tested", fontSize = 12.sp, color = statusColor)
                        }
                        OutlinedButton(onClick = { onTestIntegration(provider) }) {
                            Text("Test")
                        }
                    }
                }

                Button(
                    onClick = onResetConnections,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C))
                ) { Text("Reset Connections & Sign Out") }
            }
        }

        // WhatsApp Hands-Free Read & Reply Settings
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("WhatsApp Hands-Free Reader", fontWeight = FontWeight.SemiBold)
                Text(
                    "Notification Listener: " +
                        if (state.whatsappListenerConnected) "Connected" else "Not enabled"
                )
                Button(onClick = onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant Notification Access")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WhatsAppReadMode.entries.forEach { mode ->
                        val active = state.prefs.whatsappReadMode == mode
                        OutlinedButton(
                            onClick = { onSetWhatsAppReadMode(mode) },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (active) "✓ ${mode.name}" else mode.name) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = state.prefs.whatsappGlassesOnly, onCheckedChange = onSetWhatsAppGlassesOnly)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Glasses-only WhatsApp playback (Bluetooth audio)")
                }
            }
        }
    }
}
