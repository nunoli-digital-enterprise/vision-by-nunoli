package com.nunoli.vision.vision

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import com.meta.wearable.dat.camera.Camera
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.VideoFrame
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.nunoli.vision.model.CameraFeedMode
import com.nunoli.vision.model.GlassesConnectionState
import com.nunoli.vision.model.GlassesFrame
import com.nunoli.vision.model.TextRegion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * Common camera abstraction so Ray-Ban Meta Gen 2 (MWDAT), lower-cost glasses SDKs,
 * and labeled recorded-feed testing share one pipeline.
 * Frames are kept transient in memory (never persisted to storage by default).
 */
interface GlassesCameraSource {
    val mode: CameraFeedMode
    val connectionState: StateFlow<GlassesConnectionState>
    val frames: Flow<GlassesFrame>

    suspend fun connect(activity: Activity? = null)
    suspend fun disconnect()
    suspend fun captureFreshFrame(): GlassesFrame?
}

/**
 * Official Meta Wearables Device Access Toolkit (MWDAT) implementation for Ray-Ban Meta Gen 2.
 */
class MetaWearablesCameraSource(
    private val context: Context
) : GlassesCameraSource {

    override val mode: CameraFeedMode = CameraFeedMode.META_GLASSES

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _connectionState = MutableStateFlow<GlassesConnectionState>(GlassesConnectionState.Disconnected)
    override val connectionState: StateFlow<GlassesConnectionState> = _connectionState.asStateFlow()

    private val _frames = MutableSharedFlow<GlassesFrame>(replay = 1, extraBufferCapacity = 4)
    override val frames: Flow<GlassesFrame> = _frames.asSharedFlow()

    @Volatile
    private var latestFrame: GlassesFrame? = null
    private var streamJob: Job? = null
    private var registrationJob: Job? = null
    private var deviceSession: DeviceSession? = null
    private var camera: Camera? = null

    override suspend fun connect(activity: Activity?) {
        _connectionState.value = GlassesConnectionState.Connecting
        runCatching {
            if (activity != null) {
                Wearables.startRegistration(activity)
            }
            registrationJob?.cancel()
            registrationJob = scope.launch {
                Wearables.registrationState.collect { regState ->
                    val stateName = regState.toString()
                    if (stateName.contains("REGISTERED", ignoreCase = true)) {
                        startStream()
                    }
                }
            }
            // Attempt to start stream immediately if already registered in Meta AI app
            startStream()
        }.onFailure { err ->
            _connectionState.value = GlassesConnectionState.Error(
                "Ray-Ban Meta Gen 2 connection failed: ${err.message ?: "Check Meta AI pairing"}"
            )
        }
    }

    private fun startStream() {
        streamJob?.cancel()
        val config = StreamConfiguration(
            videoQuality = VideoQuality.MEDIUM,
            frameRate = 15,
            compressVideo = false
        )
        runCatching {
            val session = Wearables.createSession(AutoDeviceSelector()).getOrNull()
                ?: error("No paired Ray-Ban Meta glasses session available")
            deviceSession = session
            val cam = session.addCamera(config).getOrNull()
                ?: error("Failed to attach camera capability on glasses session")
            camera = cam
            cam.stream.start()
            _connectionState.value = GlassesConnectionState.Connected(
                deviceName = "Ray-Ban Meta Gen 2",
                mode = CameraFeedMode.META_GLASSES
            )
            streamJob = cam.stream.videoStream
                .onEach { videoFrame ->
                    val jpeg = runCatching { videoFrameToJpeg(videoFrame) }.getOrNull()
                    val frame = GlassesFrame(
                        id = UUID.randomUUID().toString(),
                        width = videoFrame.width,
                        height = videoFrame.height,
                        timestampMs = System.currentTimeMillis(),
                        sourceMode = CameraFeedMode.META_GLASSES,
                        isTransient = true,
                        jpegBytes = jpeg
                    )
                    latestFrame = frame
                    _frames.tryEmit(frame)
                }
                .catch { e ->
                    _connectionState.value = GlassesConnectionState.Error(
                        "Glasses stream error: ${e.message ?: "Stream interrupted"}"
                    )
                }
                .launchIn(scope)
        }.onFailure { e ->
            _connectionState.value = GlassesConnectionState.Error(
                "Cannot start glasses stream: ${e.message ?: "Ensure glasses are awake and paired"}"
            )
        }
    }

    private fun videoFrameToJpeg(frame: VideoFrame): ByteArray? {
        val buffer = frame.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.duplicate().get(bytes)
        if (frame.isCompressed) return bytes
        val yuv = YuvImage(bytes, ImageFormat.NV21, frame.width, frame.height, null)
        val out = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, frame.width, frame.height), 80, out)
        return out.toByteArray()
    }

    override suspend fun disconnect() {
        streamJob?.cancel()
        registrationJob?.cancel()
        runCatching { camera?.stop() }
        runCatching { camera?.close() }
        camera = null
        deviceSession = null
        latestFrame = null
        _connectionState.value = GlassesConnectionState.Disconnected
    }

    override suspend fun captureFreshFrame(): GlassesFrame? = latestFrame
}

/**
 * Labeled recorded-feed mode for testing without physical glasses.
 * Simulates a campus walk from the hostel gate past the canteen toward the Library entrance.
 */
class RecordedFeedCameraSource : GlassesCameraSource {
    override val mode: CameraFeedMode = CameraFeedMode.RECORDED_FEED

    private val _connectionState = MutableStateFlow<GlassesConnectionState>(GlassesConnectionState.Disconnected)
    override val connectionState: StateFlow<GlassesConnectionState> = _connectionState.asStateFlow()

    private val _frames = MutableSharedFlow<GlassesFrame>(replay = 1, extraBufferCapacity = 4)
    override val frames: Flow<GlassesFrame> = _frames.asSharedFlow()

    private var cursor = 0

    private val sampleFrames = listOf(
        GlassesFrame(
            id = "sample_walkway",
            width = 1280,
            height = 720,
            timestampMs = System.currentTimeMillis(),
            sourceMode = CameraFeedMode.RECORDED_FEED,
            isTransient = true,
            sampleSceneTag = "campus_walkway",
            detectedTextBlocks = listOf(
                TextRegion("CANTEEN ->", centerXNormalized = 0.72f, centerYNormalized = 0.42f, areaNormalized = 0.04f)
            )
        ),
        GlassesFrame(
            id = "sample_library_left",
            width = 1280,
            height = 720,
            timestampMs = System.currentTimeMillis(),
            sourceMode = CameraFeedMode.RECORDED_FEED,
            isTransient = true,
            sampleSceneTag = "library_sign_off_center_left",
            detectedTextBlocks = listOf(
                TextRegion("LIBRARY ENTRANCE", centerXNormalized = 0.22f, centerYNormalized = 0.35f, areaNormalized = 0.08f)
            )
        ),
        GlassesFrame(
            id = "sample_library_centered",
            width = 1280,
            height = 720,
            timestampMs = System.currentTimeMillis(),
            sourceMode = CameraFeedMode.RECORDED_FEED,
            isTransient = true,
            sampleSceneTag = "library_entrance_centered",
            detectedTextBlocks = listOf(
                TextRegion("LIBRARY ENTRANCE", centerXNormalized = 0.50f, centerYNormalized = 0.36f, areaNormalized = 0.14f),
                TextRegion("PUSH TO OPEN", centerXNormalized = 0.51f, centerYNormalized = 0.58f, areaNormalized = 0.05f)
            )
        )
    )

    override suspend fun connect(activity: Activity?) {
        _connectionState.value = GlassesConnectionState.Connected(
            deviceName = "Recorded Campus Feed (Test Mode)",
            mode = CameraFeedMode.RECORDED_FEED
        )
        _frames.tryEmit(sampleFrames.first())
    }

    override suspend fun disconnect() {
        _connectionState.value = GlassesConnectionState.Disconnected
    }

    override suspend fun captureFreshFrame(): GlassesFrame {
        val frame = sampleFrames[cursor % sampleFrames.size].copy(
            timestampMs = System.currentTimeMillis()
        )
        cursor++
        _frames.tryEmit(frame)
        return frame
    }
}

/**
 * Extensible adapter for lower-cost smart glasses when a documented SDK or local stream URL is provided.
 */
class GenericStreamCameraSource(
    private val streamEndpoint: String = ""
) : GlassesCameraSource {
    override val mode: CameraFeedMode = CameraFeedMode.GENERIC_STREAM

    private val _connectionState = MutableStateFlow<GlassesConnectionState>(GlassesConnectionState.Disconnected)
    override val connectionState: StateFlow<GlassesConnectionState> = _connectionState.asStateFlow()

    private val _frames = MutableSharedFlow<GlassesFrame>(replay = 1)
    override val frames: Flow<GlassesFrame> = _frames.asSharedFlow()

    override suspend fun connect(activity: Activity?) {
        _connectionState.value = if (streamEndpoint.isBlank()) {
            GlassesConnectionState.Error("No documented SDK or local stream configured for generic glasses.")
        } else {
            GlassesConnectionState.Connected("Generic Stream Glasses", CameraFeedMode.GENERIC_STREAM)
        }
    }

    override suspend fun disconnect() {
        _connectionState.value = GlassesConnectionState.Disconnected
    }

    override suspend fun captureFreshFrame(): GlassesFrame? = null
}
