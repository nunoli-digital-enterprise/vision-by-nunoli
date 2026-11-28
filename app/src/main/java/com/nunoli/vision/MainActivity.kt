package com.nunoli.vision

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.nunoli.vision.ui.VisionScreen

class MainActivity : ComponentActivity() {

    private val viewModel: VisionViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val locGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locGranted) {
            viewModel.navigationEngine.startLocationUpdates()
            viewModel.navigationEngine.initializeNavigator(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestCorePermissions()

        setContent {
            val state by viewModel.uiState.collectAsState()
            MaterialTheme(colorScheme = darkColorScheme()) {
                VisionScreen(
                    state = state,
                    onSelectLanguage = viewModel::selectLanguage,
                    onToggleWakeListening = viewModel::toggleWakeListening,
                    onPushToTalk = viewModel::pushToTalkCommand,
                    onSubmitTextCommand = viewModel::processTranscript,
                    onConfirmPending = viewModel::confirmPendingTouch,
                    onCancelPending = viewModel::cancelPendingTouch,
                    onSelectCameraMode = { mode -> viewModel.setCameraMode(mode, this) },
                    onConnectGlasses = { viewModel.connectGlasses(this) },
                    onManualStartGuidance = viewModel::startNavigationGuidanceManual,
                    onAdvanceDemoWaypoint = viewModel::advanceSampleWaypoint,
                    onTriggerSos = viewModel::triggerSosButton,
                    onCancelSos = viewModel::cancelSosButton,
                    onSimulateFall = viewModel::simulateFallButton,
                    onSaveTrustedContact = viewModel::saveTrustedContact,
                    onSetSosShareLocation = viewModel::setSosShareLocation,
                    onSetAutoFallOptIn = viewModel::setAutoFallOptIn,
                    onSetBackendUrl = viewModel::setBackendBaseUrl,
                    onSetWakeLockedVerified = viewModel::setWakeWhileLockedVerified,
                    onSetSpeechPace = viewModel::setSpeechPace,
                    onSetHighContrast = viewModel::setHighContrastLowVision,
                    onSaveSessionToken = viewModel::saveSessionToken,
                    onSaveSpotifyToken = viewModel::saveSpotifyToken,
                    onSetSpotifyClientId = viewModel::setSpotifyClientId,
                    onAuthorizeSpotify = viewModel::authorizeSpotify,
                    onTestIntegration = viewModel::testIntegration,
                    onResetConnections = viewModel::resetConnectionsAndSignOut,
                    onSetWhatsAppReadMode = viewModel::setWhatsAppReadMode,
                    onSetWhatsAppGlassesOnly = viewModel::setWhatsAppGlassesOnly,
                    onOpenNotificationAccess = viewModel::openNotificationAccessSettings
                )
            }
        }
    }

    // Eyes-free hardware button shortcut: long-press Volume Up triggers "Speak Command Now"
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            event?.startTracking()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            viewModel.pushToTalkCommand()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    private fun requestCorePermissions() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.SEND_SMS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}
