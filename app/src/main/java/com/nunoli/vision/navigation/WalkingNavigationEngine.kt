package com.nunoli.vision.navigation

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Geocoder
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.libraries.navigation.NavigationApi
import com.google.android.libraries.navigation.Navigator
import com.google.android.libraries.navigation.RoutingOptions
import com.google.android.libraries.navigation.Waypoint
import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.NavigationPhase
import com.nunoli.vision.model.NavigationState
import com.nunoli.vision.voice.BilingualResponses
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.sqrt

/**
 * In-app pedestrian navigation powered by phone GPS + Google Navigation SDK (TravelMode.WALKING).
 * Detects walking motion to start spoken guidance automatically, supports manual start,
 * pauses precise cues when GPS is unreliable, and offers an entrance check near arrival.
 */
class WalkingNavigationEngine(
    private val context: Context
) : SensorEventListener {

    private val fusedLocation = LocationServices.getFusedLocationProviderClient(context)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val stepSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    private var navigator: Navigator? = null
    private var currentLanguage: AppLanguage = AppLanguage.TAMIL
    private var lastLocation: Location? = null
    private var stepBurstCount = 0

    private val _state = MutableStateFlow(NavigationState())
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    private val _spokenCues = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val spokenCues: SharedFlow<String> = _spokenCues.asSharedFlow()

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            lastLocation = loc
            val accuracy = loc.accuracy
            val current = _state.value
            if (current.phase == NavigationPhase.GUIDING && accuracy > 30f) {
                _state.value = current.copy(
                    phase = NavigationPhase.GPS_UNRELIABLE_PAUSED,
                    gpsAccuracyMeters = accuracy
                )
                _spokenCues.tryEmit(BilingualResponses.gpsUnreliablePaused(currentLanguage))
            } else if (current.phase == NavigationPhase.GPS_UNRELIABLE_PAUSED && accuracy <= 22f) {
                _state.value = current.copy(
                    phase = NavigationPhase.GUIDING,
                    gpsAccuracyMeters = accuracy
                )
            } else {
                _state.value = current.copy(gpsAccuracyMeters = accuracy)
            }
        }
    }

    fun initializeNavigator(activity: Activity) {
        NavigationApi.getNavigator(activity, object : NavigationApi.NavigatorListener {
            override fun onNavigatorReady(nav: Navigator) {
                navigator = nav
                nav.addArrivalListener {
                    val dest = _state.value.destinationName ?: "destination"
                    _state.value = _state.value.copy(phase = NavigationPhase.ARRIVED, distanceMeters = 0)
                    _spokenCues.tryEmit(BilingualResponses.nearArrivalEntranceOffer(currentLanguage, dest))
                }
            }

            override fun onError(@NavigationApi.ErrorCode errorCode: Int) {
                // Keep navigator null; sample campus route fallback will be clearly labeled if used.
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .build()
        runCatching {
            fusedLocation.requestLocationUpdates(req, locationCallback, Looper.getMainLooper())
        }
    }

    fun stopLocationUpdates() {
        runCatching { fusedLocation.removeLocationUpdates(locationCallback) }
    }

    fun prepareWalkingRoute(destination: String, language: AppLanguage) {
        currentLanguage = language
        val nav = navigator
        val sampleCoords = resolveCampusCoords(destination)

        if (nav != null && sampleCoords != null) {
            val waypoint = Waypoint.builder()
                .setLatLng(sampleCoords.first, sampleCoords.second)
                .setTitle(destination)
                .build()
            val options = RoutingOptions().apply {
                travelMode(RoutingOptions.TravelMode.WALKING)
            }
            val pending = nav.setDestination(waypoint, options)
            pending.setOnResultListener { status ->
                if (status == Navigator.RouteStatus.OK) {
                    val etaMin = (nav.currentTimeAndDistance?.seconds ?: 240) / 60
                    val distM = nav.currentTimeAndDistance?.meters ?: 180
                    _state.value = NavigationState(
                        phase = NavigationPhase.ROUTE_READY_WAITING_MOTION,
                        destinationName = destination,
                        nextManeuver = defaultInitialManeuver(language),
                        distanceMeters = distM,
                        etaMinutes = etaMin.coerceAtLeast(1),
                        gpsAccuracyMeters = lastLocation?.accuracy,
                        usingSampleRoute = false
                    )
                    registerMotionTrigger()
                    _spokenCues.tryEmit(
                        BilingualResponses.routeReadyWaitingMotion(language, destination, etaMin.coerceAtLeast(1))
                    )
                } else {
                    activateSampleCampusRoute(destination, language)
                }
            }
        } else {
            activateSampleCampusRoute(destination, language)
        }
    }

    private fun activateSampleCampusRoute(destination: String, language: AppLanguage) {
        _state.value = NavigationState(
            phase = NavigationPhase.ROUTE_READY_WAITING_MOTION,
            destinationName = destination,
            nextManeuver = defaultInitialManeuver(language),
            distanceMeters = 140,
            etaMinutes = 2,
            gpsAccuracyMeters = lastLocation?.accuracy,
            usingSampleRoute = true
        )
        registerMotionTrigger()
        _spokenCues.tryEmit(BilingualResponses.routeReadyWaitingMotion(language, destination, 2))
    }

    fun manualStartGuidance() {
        val current = _state.value
        if (current.phase == NavigationPhase.ROUTE_READY_WAITING_MOTION ||
            current.phase == NavigationPhase.GPS_UNRELIABLE_PAUSED
        ) {
            unregisterMotionTrigger()
            navigator?.startGuidance()
            val maneuver = current.nextManeuver ?: defaultInitialManeuver(currentLanguage)
            val dist = current.distanceMeters ?: 120
            _state.value = current.copy(phase = NavigationPhase.GUIDING)
            _spokenCues.tryEmit(BilingualResponses.walkingGuidanceCue(currentLanguage, maneuver, dist))
        }
    }

    fun advanceSampleWaypointForDemo() {
        val current = _state.value
        val dest = current.destinationName ?: return
        val nextDist = ((current.distanceMeters ?: 140) - 60).coerceAtLeast(0)
        if (nextDist <= 20) {
            _state.value = current.copy(
                phase = NavigationPhase.ARRIVING_ENTRANCE_CHECK,
                distanceMeters = nextDist,
                nextManeuver = when (currentLanguage) {
                    AppLanguage.TAMIL -> "$dest இடது பக்கம் 15 மீட்டர்ல இருக்கு"
                    AppLanguage.HINDI -> "$dest बाईं तरफ 15 मीटर दूर है"
                }
            )
            _spokenCues.tryEmit(BilingualResponses.nearArrivalEntranceOffer(currentLanguage, dest))
        } else {
            val maneuver = when (currentLanguage) {
                AppLanguage.TAMIL -> "கேண்டீன் தாண்டி இடது பக்கம் திரும்புங்க"
                AppLanguage.HINDI -> "कैंटीन के बाद बाएँ मुड़ें"
            }
            _state.value = current.copy(
                phase = NavigationPhase.GUIDING,
                distanceMeters = nextDist,
                nextManeuver = maneuver
            )
            _spokenCues.tryEmit(BilingualResponses.walkingGuidanceCue(currentLanguage, maneuver, nextDist))
        }
    }

    fun getWhereAmIReply(language: AppLanguage): String {
        val loc = lastLocation
        if (loc == null) {
            return when (language) {
                AppLanguage.TAMIL -> "GPS location இன்னும் கிடைக்கல. திறந்த வெளியில நின்னு மறுபடியும் கேளுங்க."
                AppLanguage.HINDI -> "GPS location अभी नहीं मिली है। कृपया खुले स्थान पर फिर पूछें।"
            }
        }
        val address = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.getDefault())
                .getFromLocation(loc.latitude, loc.longitude, 1)
                ?.firstOrNull()
                ?.getAddressLine(0)
        }.getOrNull()

        return if (!address.isNullOrBlank()) {
            when (language) {
                AppLanguage.TAMIL -> "நீங்க இப்போ $address பக்கத்துல இருக்கீங்க."
                AppLanguage.HINDI -> "आप अभी $address के पास हैं।"
            }
        } else {
            when (language) {
                AppLanguage.TAMIL -> "உங்க GPS coordinate ${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)}."
                AppLanguage.HINDI -> "आपका GPS स्थान ${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)} है।"
            }
        }
    }

    fun getNextTurnReply(language: AppLanguage): String {
        val s = _state.value
        if (s.phase == NavigationPhase.IDLE) {
            return BilingualResponses.askDestination(language)
        }
        if (s.phase == NavigationPhase.GPS_UNRELIABLE_PAUSED) {
            return BilingualResponses.gpsUnreliablePaused(language)
        }
        val maneuver = s.nextManeuver ?: defaultInitialManeuver(language)
        val dist = s.distanceMeters ?: 50
        return BilingualResponses.walkingGuidanceCue(language, maneuver, dist)
    }

    fun stopNavigation() {
        unregisterMotionTrigger()
        runCatching { navigator?.stopGuidance() }
        _state.value = NavigationState()
    }

    fun getLastLocation(): Location? = lastLocation

    private fun registerMotionTrigger() {
        stepBurstCount = 0
        stepSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        accelSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    private fun unregisterMotionTrigger() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (_state.value.phase != NavigationPhase.ROUTE_READY_WAITING_MOTION) return
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                stepBurstCount++
                if (stepBurstCount >= 2) {
                    manualStartGuidance()
                }
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                if (mag > 1.8f) {
                    stepBurstCount++
                    if (stepBurstCount >= 4) {
                        manualStartGuidance()
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun defaultInitialManeuver(language: AppLanguage): String = when (language) {
        AppLanguage.TAMIL -> "நேரா நடங்க"
        AppLanguage.HINDI -> "सीधे चलिए"
    }

    private fun resolveCampusCoords(destination: String): Pair<Double, Double>? {
        val base = lastLocation
        val lat = base?.latitude ?: 12.9915
        val lon = base?.longitude ?: 80.2337
        return when {
            destination.lowercase().contains("canteen") -> (lat + 0.0008) to (lon + 0.0006)
            destination.lowercase().contains("library") -> (lat + 0.0012) to (lon + 0.0009)
            else -> (lat + 0.0010) to (lon + 0.0005)
        }
    }
}
