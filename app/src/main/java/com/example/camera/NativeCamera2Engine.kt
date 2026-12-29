package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.Surface
import com.example.BuildConfig
import com.example.performance.EffectivePerformanceProfile
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import android.os.SystemClock

data class NativeCaptureOutcome(
    val jpegFile: File,
    val rawDngFile: File?,
    val verificationState: LensVerificationState,
    val lens: PhysicalCameraLens,
    val flashDiagnostics: FlashCaptureDiagnostics? = null
)

interface NativeCamera2Callbacks {
    fun onLensOpening(lens: PhysicalCameraLens)
    fun onLensReady(lens: PhysicalCameraLens, previewSize: Size, stillSize: Size)
    fun onVerificationUpdated(state: LensVerificationState)
    fun onLensFallbackRestricted(lens: PhysicalCameraLens, reason: String)
    fun onSessionConfigurationError(lens: PhysicalCameraLens, error: String) {}
    fun onFlashDiagnosticsUpdated(diagnostics: FlashCaptureDiagnostics) {}
    fun onEngineStateChanged(state: CameraEngineState) {}
    fun onTapFocusStatusChanged(telemetry: TapFocusTelemetry) {}
    fun onCameraError(message: String)
}

/**
 * Production native Android Camera2 multi-camera engine.
 *
 * - Opens physical sensors directly (`DIRECT_PHYSICAL`) or routes Preview + Still Capture streams
 *   explicitly via `OutputConfiguration.setPhysicalCameraId()` (`LOGICAL_PHYSICAL_STREAM`).
 * - Strictly enforces Hardware-Only Optical Zoom: never digitally crops or upscales to imitate optics.
 * - Verifies active physical sensor ID, focal length, and crop region on every frame via
 *   [PhysicalCameraVerifier] and detects silent OEM low-light/macro fallbacks.
 * - Captures full-resolution native JPEG/HEIF + optional RAW DNG via [ImageReader] & [DngCreator]
 *   with accurate EXIF metadata.
 */
class NativeCamera2Engine(
    context: Context
) {
    companion object {
        private const val TAG = "RetroGradeCamera2"
        private const val CAPTURE_TIMEOUT_MS = 8_000L
        private const val FLASH_METERING_POLL_MS = 80L
        private const val BACKGROUND_CAPTURE_GRACE_MS = 1_500L
    }

    private val appContext = context.applicationContext
    private val cameraManager = appContext.getSystemService(CameraManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val flashSyncController = CameraFlashSyncController()

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraExecutor: Executor? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var stillImageReader: ImageReader? = null
    private var rawImageReader: ImageReader? = null
    private var activePreviewSurface: Surface? = null

    private data class PendingZoomPayload(
        val zoomMode: CameraZoomMode,
        val requestedOverallZoom: Float,
        val sensorRelativeZoom: Float,
        val useLogicalZoom: Boolean,
        val selectionReason: String
    )

    private var currentLens: PhysicalCameraLens? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var currentActiveArraySize: Rect? = null
    private var currentSensorOrientation: Int = 90
    private var currentIsFrontFacing: Boolean = false
    private var currentPreviewSize: Size = Size(1280, 960)
    private var currentStillSize: Size? = null
    private var currentDisplayRotation: Int = Surface.ROTATION_0
    private var currentRawEnabled: Boolean = false
    private var currentHeifEnabled: Boolean = false
    private var currentManualControls: ManualCameraControls = ManualCameraControls()
    private var currentFlashMode: CameraFlashMode = CameraFlashMode.OFF
    private var activeFlashOverrides: FlashRequestOverrides? = null
    private var latestPreview3ATelemetry: Flash3ATelemetry = Flash3ATelemetry()
    private var currentPerformanceProfile: EffectivePerformanceProfile = EffectivePerformanceProfile.BALANCED
    private var currentCallbacks: NativeCamera2Callbacks? = null
    private var lastVerificationState: LensVerificationState = LensVerificationState()
    private var currentZoomMode: CameraZoomMode = CameraZoomMode.SMART_HYBRID
    private var currentRequestedOverallZoom: Float = 1f
    private var currentSensorRelativeZoom: Float = 1f
    private var currentUseLogicalZoom: Boolean = false
    private var currentZoomSelectionReason: String = ""
    private var currentActiveCropRect: Rect? = null

    @Volatile
    private var _engineState: CameraEngineState = CameraEngineState.INITIALIZING
    val engineState: CameraEngineState
        get() = _engineState

    private val openGeneration = AtomicInteger(0)
    private val isReleased = AtomicBoolean(false)
    private val isCaptureInFlight = AtomicBoolean(false)
    private val pendingBackgroundTeardown = AtomicBoolean(false)
    private val pendingZoomPayload = AtomicReference<PendingZoomPayload?>(null)
    private val tapFocusCounter = AtomicLong(0L)
    private var frameCounter = 0

    // Tap-to-focus & AE metering state (session-scoped, automatically restored to continuous AF)
    private var activeTapFocusRequestId: Long = 0L
    private var activeTapFocusStatus: TapFocusStatus = TapFocusStatus.IDLE
    private var activeTapFocusMetering: Array<MeteringRectangle>? = null
    private var activeTapFocusFramesSeen: Int = 0

    // Bounded shutter-time AF convergence wait (for non-flash captures when AF is mid-scan)
    private var pendingAfWaitDirective: FlashSyncDirective.SubmitStillCapture? = null
    private var pendingAfWaitStartedMs: Long = 0L

    // Smooth logarithmic hardware zoom glide for discrete quick-stop taps (e.g. 1x -> 6x -> 8x)
    private var zoomGlideStartOverall: Float = 1f
    private var zoomGlideTargetOverall: Float = 1f
    private var zoomGlideStartSensorRel: Float = 1f
    private var zoomGlideTargetSensorRel: Float = 1f
    private var zoomGlideStep: Int = 0
    private var zoomGlideTotalSteps: Int = 0

    /** True while a CameraDevice or CaptureSession is open. */
    val isCameraActive: Boolean
        get() = cameraDevice != null || captureSession != null

    /** True while the dedicated Camera2 HandlerThread is alive. */
    val isCameraThreadAlive: Boolean
        get() = cameraThread?.isAlive == true

    /** True while a still image capture is actively finalizing to disk. */
    val hasInFlightCapture: Boolean
        get() = isCaptureInFlight.get()

    /** Current flash synchronization state machine phase. */
    val flashCaptureState: FlashCaptureState
        get() = flashSyncController.state

    // Pending still capture coordination
    private var pendingCaptureToken: Long = 0L
    private var pendingCaptureFile: File? = null
    private var pendingRawFile: File? = null
    private var pendingMirrorHorizontal: Boolean = false
    private var pendingJpegRotation: Int = 0
    private var pendingCaptureResult: TotalCaptureResult? = null
    private var pendingStillBytes: ByteArray? = null
    private var pendingRawImage: Image? = null
    private var pendingOnSuccess: ((NativeCaptureOutcome) -> Unit)? = null
    private var pendingOnError: ((String) -> Unit)? = null
    private var pendingOnShutterCapturing: (() -> Unit)? = null
    private var pendingOnScreenFlashChanged: ((Boolean) -> Unit)? = null

    private val coalescedZoomRunnable = Runnable {
        val payload = pendingZoomPayload.getAndSet(null) ?: return@Runnable
        applyCoalescedZoomInternal(payload)
    }

    private val zoomGlideStepRunnable = object : Runnable {
        override fun run() {
            if (zoomGlideTotalSteps <= 0 || zoomGlideStep >= zoomGlideTotalSteps) {
                zoomGlideTotalSteps = 0
                return
            }
            if (isCaptureInFlight.get()) {
                snapZoomGlideToTarget()
                return
            }
            zoomGlideStep++
            val tLinear = (zoomGlideStep.toFloat() / zoomGlideTotalSteps.toFloat()).coerceIn(0f, 1f)
            // Ease-out cubic in log-space for natural optical zoom feel
            val eased = 1f - (1f - tLinear) * (1f - tLinear) * (1f - tLinear)
            val nextOverall = if (zoomGlideStep >= zoomGlideTotalSteps) {
                zoomGlideTargetOverall
            } else {
                lerpLogZoom(zoomGlideStartOverall, zoomGlideTargetOverall, eased)
            }
            val nextSensorRel = if (zoomGlideStep >= zoomGlideTotalSteps) {
                zoomGlideTargetSensorRel
            } else {
                lerpLogZoom(zoomGlideStartSensorRel, zoomGlideTargetSensorRel, eased)
            }
            currentRequestedOverallZoom = nextOverall
            currentSensorRelativeZoom = nextSensorRel
            val session = captureSession
            val device = cameraDevice
            val lens = currentLens
            val surface = activePreviewSurface
            if (session != null && device != null && lens != null && surface != null) {
                startRepeatingPreview(session, device, lens, surface)
            }
            if (zoomGlideStep < zoomGlideTotalSteps) {
                cameraHandler?.postDelayed(this, 16L)
            } else {
                zoomGlideTotalSteps = 0
            }
        }
    }

    private fun lerpLogZoom(start: Float, end: Float, fraction: Float): Float {
        val s = start.coerceAtLeast(0.25f)
        val e = end.coerceAtLeast(0.25f)
        val ratio = e / s
        return (s * Math.pow(ratio.toDouble(), fraction.toDouble())).toFloat()
            .coerceIn(minOf(s, e), maxOf(s, e))
    }

    private fun cancelZoomGlideInternal() {
        cameraHandler?.removeCallbacks(zoomGlideStepRunnable)
        zoomGlideTotalSteps = 0
        zoomGlideStep = 0
    }

    private fun snapZoomGlideToTarget() {
        if (zoomGlideTotalSteps <= 0) return
        val targetOverall = zoomGlideTargetOverall
        val targetSensorRel = zoomGlideTargetSensorRel
        cancelZoomGlideInternal()
        currentRequestedOverallZoom = targetOverall
        currentSensorRelativeZoom = targetSensorRel
    }

    private val tapFocusTimeoutRunnable = Runnable {
        val reqId = activeTapFocusRequestId
        if (reqId != 0L && activeTapFocusStatus == TapFocusStatus.FOCUSING) {
            activeTapFocusStatus = TapFocusStatus.LOCKED_FAILED
            emitTapFocusTelemetry(
                TapFocusTelemetry(
                    requestId = reqId,
                    status = TapFocusStatus.LOCKED_FAILED,
                    afState = latestPreview3ATelemetry.afState,
                    aeState = latestPreview3ATelemetry.aeState,
                    awbState = latestPreview3ATelemetry.awbState
                )
            )
            if (!isCaptureInFlight.get()) {
                updateEngineState(CameraEngineState.PREVIEW_READY)
            }
            cameraHandler?.removeCallbacks(tapFocusResetRunnable)
            cameraHandler?.postDelayed(tapFocusResetRunnable, 900L)
        }
    }

    private val tapFocusResetRunnable = Runnable {
        clearTapFocusLockAndResumeContinuousAf(sendCancelTrigger = true)
    }

    private val shutterAfWaitRunnable = object : Runnable {
        override fun run() {
            val directive = pendingAfWaitDirective ?: return
            if (!isCaptureInFlight.get() || directive.token != pendingCaptureToken) {
                pendingAfWaitDirective = null
                return
            }
            val lens = currentLens ?: run {
                pendingAfWaitDirective = null
                return
            }
            val waited = (SystemClock.elapsedRealtime() - pendingAfWaitStartedMs).coerceAtLeast(0L)
            when (
                ShutterFocusPolicy.evaluateReadiness(
                    capabilities = lens.capabilities,
                    manualControls = currentManualControls,
                    afState = latestPreview3ATelemetry.afState,
                    waitedMs = waited
                )
            ) {
                is ShutterAfReadinessDecision.WaitForConvergence -> {
                    cameraHandler?.postDelayed(this, ShutterFocusPolicy.SHUTTER_AF_POLL_MS)
                }
                ShutterAfReadinessDecision.ReadyImmediately,
                ShutterAfReadinessDecision.TimedOutProceed -> {
                    pendingAfWaitDirective = null
                    cameraHandler?.removeCallbacks(this)
                    submitStillCaptureRequestInternal(directive)
                }
            }
        }
    }

    private val flashMeteringTickRunnable = object : Runnable {
        override fun run() {
            val token = pendingCaptureToken
            if (!isCaptureInFlight.get() || token == 0L || !flashSyncController.isBusy) return
            val directive = flashSyncController.evaluateTimeout(token)
            executeFlashDirective(directive)
            if (isCaptureInFlight.get() && flashSyncController.state in setOf(
                    FlashCaptureState.FLASH_INITIALIZING,
                    FlashCaptureState.FLASH_METERING,
                    FlashCaptureState.WAITING_FOR_CAMERA_READY,
                    FlashCaptureState.CAPTURING
                )
            ) {
                cameraHandler?.postDelayed(this, FLASH_METERING_POLL_MS)
            }
        }
    }
    private val captureTimeoutRunnable = Runnable {
        if (isCaptureInFlight.get()) {
            runCatching { Log.w(TAG, "Still capture timed out after ${CAPTURE_TIMEOUT_MS}ms; aborting pending capture.") }
            abortPendingCapture("Photo capture timed out. Please try again.")
            if (pendingBackgroundTeardown.getAndSet(false)) {
                shutdownCameraAndThreadInternal()
            }
        }
    }
    private val backgroundGraceRunnable = Runnable {
        if (pendingBackgroundTeardown.getAndSet(false)) {
            runCatching { Log.w(TAG, "Background capture grace window elapsed; forcing full camera teardown.") }
            shutdownCameraAndThreadInternal()
        }
    }

    private fun updateEngineState(next: CameraEngineState) {
        if (_engineState != next) {
            _engineState = next
            postMain { currentCallbacks?.onEngineStateChanged(next) }
        }
    }

    private fun emitTapFocusTelemetry(telemetry: TapFocusTelemetry) {
        postMain { currentCallbacks?.onTapFocusStatusChanged(telemetry) }
    }

    private fun ensureCameraThread(): Handler {
        val existing = cameraHandler
        if (existing != null && cameraThread?.isAlive == true) return existing
        val thread = HandlerThread("RetroGrade-Camera2").apply { start() }
        val handler = Handler(thread.looper)
        cameraThread = thread
        cameraHandler = handler
        cameraExecutor = Executor { runnable -> handler.post(runnable) }
        return handler
    }

    /**
     * Opens the requested [PhysicalCameraLens] and binds Preview + full-resolution Still Capture
     * streams to [liveView] using verified native Camera2 routing.
     */
    @SuppressLint("MissingPermission")
    fun openLens(
        lens: PhysicalCameraLens,
        liveView: LiveFilterCameraView,
        displayRotation: Int,
        performanceProfile: EffectivePerformanceProfile,
        manualControls: ManualCameraControls,
        flashMode: CameraFlashMode,
        callbacks: NativeCamera2Callbacks,
        zoomMode: CameraZoomMode = CameraZoomMode.SMART_HYBRID,
        requestedOverallZoom: Float = lens.opticalMagnification,
        sensorRelativeZoom: Float = 1f,
        useLogicalZoom: Boolean = lens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
        zoomSelectionReason: String = ""
    ) {
        if (isReleased.get()) return
        pendingBackgroundTeardown.set(false)
        val manager = cameraManager ?: run {
            postMain { callbacks.onCameraError("Camera2 service unavailable on this device.") }
            return
        }

        val generation = openGeneration.incrementAndGet()
        val handler = ensureCameraThread()
        handler.removeCallbacks(backgroundGraceRunnable)

        handler.post {
            if (generation != openGeneration.get() || isReleased.get()) return@post
            val previousLens = currentLens
            val existingDevice = cameraDevice
            val existingSession = captureSession
            val existingPreviewSurface = activePreviewSurface
            val requestedRaw = manualControls.captureRawDng && lens.capabilities.supportsRawDng
            val requestedHeif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                manualControls.preferHeif &&
                lens.capabilities.supportsHeif
            val streamConfigChanged =
                requestedRaw != currentRawEnabled ||
                    requestedHeif != currentHeifEnabled ||
                    displayRotation != currentDisplayRotation ||
                    performanceProfile != currentPerformanceProfile

            val switchStrategy = CameraSwitchPlanner.planLensSwitch(
                previousLens = previousLens,
                targetLens = lens,
                hasOpenDevice = existingDevice != null,
                hasActiveSession = existingSession != null,
                hasMatchingPreviewSurface = existingPreviewSurface?.isValid == true,
                streamConfigChanged = streamConfigChanged
            )

            currentCallbacks = callbacks
            currentLens = lens
            currentManualControls = manualControls
            currentFlashMode = flashMode
            activeFlashOverrides = null
            latestPreview3ATelemetry = Flash3ATelemetry(activePhysicalCameraId = lens.physicalCameraId)
            currentPerformanceProfile = performanceProfile
            currentDisplayRotation = displayRotation
            currentRawEnabled = requestedRaw
            currentHeifEnabled = requestedHeif
            currentZoomMode = zoomMode
            val maxSensorRel = HybridZoomEngine.maxPermittedSensorRelativeZoom(lens)
            currentRequestedOverallZoom = requestedOverallZoom
                .takeIf { it.isFinite() && it > 0f }
                ?.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
                ?: lens.opticalMagnification.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            currentSensorRelativeZoom = sensorRelativeZoom
                .takeIf { it.isFinite() && it > 0f }
                ?.coerceAtMost(maxSensorRel)
                ?: 1f
            currentUseLogicalZoom = useLogicalZoom
            currentZoomSelectionReason = zoomSelectionReason
            currentActiveCropRect = null
            cancelZoomGlideInternal()
            pendingZoomPayload.set(null)
            handler.removeCallbacks(coalescedZoomRunnable)
            clearTapFocusStateInternal(notifyIdle = true)

            val openChars = runCatching { manager.getCameraCharacteristics(lens.openCameraId) }.getOrNull()
            val physChars = runCatching { manager.getCameraCharacteristics(lens.physicalCameraId) }.getOrNull()
                ?: openChars

            if (openChars == null || physChars == null) {
                updateEngineState(CameraEngineState.ERROR_RECOVERY)
                postMain { callbacks.onCameraError("Unable to read characteristics for camera ID ${lens.physicalCameraId}.") }
                return@post
            }

            currentCharacteristics = physChars
            currentActiveArraySize = physChars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val resolvedSensorOrientation = physChars.get(CameraCharacteristics.SENSOR_ORIENTATION)
                ?: openChars.get(CameraCharacteristics.SENSOR_ORIENTATION)
                ?: lens.sensorOrientation
            val resolvedLensFacing = physChars.get(CameraCharacteristics.LENS_FACING)
                ?: openChars.get(CameraCharacteristics.LENS_FACING)
            currentSensorOrientation = resolvedSensorOrientation
            currentIsFrontFacing = if (resolvedLensFacing != null) {
                resolvedLensFacing == CameraCharacteristics.LENS_FACING_FRONT
            } else {
                lens.facing == CameraFacingKind.FRONT
            }

            // FAST PATH 1: Zero-rebind logical multi-camera optical switch via CONTROL_ZOOM_RATIO
            if (switchStrategy == LensSwitchStrategy.LIVE_LOGICAL_ZOOM_UPDATE &&
                existingSession != null &&
                existingDevice != null &&
                existingPreviewSurface != null
            ) {
                frameCounter = 0
                postMain {
                    liveView.updateSensorColorNorm(
                        lens.colorNormGainR,
                        lens.colorNormGainG,
                        lens.colorNormGainB
                    )
                }
                startRepeatingPreview(existingSession, existingDevice, lens, existingPreviewSurface)
                updateEngineState(CameraEngineState.PREVIEW_READY)
                val readyStill = currentStillSize ?: lens.capabilities.maxJpegSize ?: Size(1920, 1440)
                postMain { callbacks.onLensReady(lens, currentPreviewSize, readyStill) }
                return@post
            }

            frameCounter = 0
            updateEngineState(
                if (previousLens == null) CameraEngineState.INITIALIZING else CameraEngineState.LENS_SWITCHING
            )
            postMain {
                if (previousLens != null) {
                    liveView.beginLensTransition()
                }
                callbacks.onLensOpening(lens)
            }

            val physStreamMap = physChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val openStreamMap = openChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)

            // Some OEMs host SurfaceTexture/JPEG stream maps on the logical parent rather than physical sub-ID
            val previewChoices = physStreamMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
                .ifEmpty { openStreamMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty() }
            val previewSize = DeviceCompatibilityLayer.selectOptimalPreviewSize(
                availableSizes = previewChoices,
                profile = performanceProfile,
                targetAspectRatio = 4f / 3f
            )
            currentPreviewSize = previewSize

            // Still capture resolution is ALWAYS maximum native sensor quality, independent of preview size
            val stillFormat = if (requestedHeif) ImageFormat.HEIC else ImageFormat.JPEG
            val stillChoices = physStreamMap?.getOutputSizes(stillFormat)?.toList().orEmpty()
                .ifEmpty { physStreamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty() }
                .ifEmpty { openStreamMap?.getOutputSizes(stillFormat)?.toList().orEmpty() }
                .ifEmpty { openStreamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty() }
            val actualStillFormat = if (stillChoices.isNotEmpty() && requestedHeif &&
                (physStreamMap?.getOutputSizes(ImageFormat.HEIC)?.isNotEmpty() == true ||
                    openStreamMap?.getOutputSizes(ImageFormat.HEIC)?.isNotEmpty() == true)
            ) {
                ImageFormat.HEIC
            } else {
                ImageFormat.JPEG
            }
            val stillSize = DeviceCompatibilityLayer.selectMaxStillCaptureSize(stillChoices) ?: Size(1920, 1440)
            currentStillSize = stillSize
            val streamMap = physStreamMap ?: openStreamMap

            runCatching {
                Log.i(
                    TAG,
                    "Opening lens=${lens.summaryTitle} strategy=$switchStrategy openId=${lens.openCameraId} " +
                        "physId=${lens.physicalCameraId} routing=${lens.routingMode} " +
                        "sensorOrient=$resolvedSensorOrientation front=$currentIsFrontFacing " +
                        "preview=${previewSize.width}x${previewSize.height} still=${stillSize.width}x${stillSize.height}"
                )
            }

            val rawSize = if (requestedRaw) {
                DeviceCompatibilityLayer.selectMaxStillCaptureSize(
                    streamMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
                )
            } else {
                null
            }

            // Apply subtle lens-specific sensor color normalization on GPU
            postMain {
                liveView.updateSensorColorNorm(
                    lens.colorNormGainR,
                    lens.colorNormGainG,
                    lens.colorNormGainB
                )
            }

            // FAST PATH 2: Reuse open CameraDevice (same openCameraId), reconfigure CaptureSession only
            if (switchStrategy == LensSwitchStrategy.REUSE_CAMERA_DEVICE_NEW_SESSION && existingDevice != null) {
                closeSessionOnlyInternal()
                liveView.attachCamera2Target(
                    bufferWidth = previewSize.width,
                    bufferHeight = previewSize.height,
                    sensorOrientation = resolvedSensorOrientation,
                    displayRotation = displayRotation
                ) { previewSurface ->
                    handler.post {
                        if (generation != openGeneration.get() || isReleased.get()) return@post
                        val activeDevice = cameraDevice
                        activePreviewSurface = previewSurface
                        if (activeDevice === existingDevice) {
                            createCaptureSessionInternal(
                                device = activeDevice,
                                lens = lens,
                                previewSurface = previewSurface,
                                previewSize = previewSize,
                                stillSize = stillSize,
                                stillFormat = actualStillFormat,
                                rawSize = rawSize,
                                generation = generation
                            )
                        } else {
                            openCameraDeviceInternal(
                                manager = manager,
                                lens = lens,
                                previewSurface = previewSurface,
                                previewSize = previewSize,
                                stillSize = stillSize,
                                stillFormat = actualStillFormat,
                                rawSize = rawSize,
                                generation = generation
                            )
                        }
                    }
                }
                return@post
            }

            // STANDARD PATH: Cleanly close previous camera/session first to prevent MAX_CAMERAS_IN_USE crashes
            closeCameraInternal()

            // Wait for TextureView's HWUI-managed SurfaceTexture to be ready at the exact preview size
            liveView.attachCamera2Target(
                bufferWidth = previewSize.width,
                bufferHeight = previewSize.height,
                sensorOrientation = resolvedSensorOrientation,
                displayRotation = displayRotation
            ) { previewSurface ->
                handler.post {
                    if (generation != openGeneration.get() || isReleased.get()) return@post
                    activePreviewSurface = previewSurface
                    openCameraDeviceInternal(
                        manager = manager,
                        lens = lens,
                        previewSurface = previewSurface,
                        previewSize = previewSize,
                        stillSize = stillSize,
                        stillFormat = actualStillFormat,
                        rawSize = rawSize,
                        generation = generation
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCameraDeviceInternal(
        manager: CameraManager,
        lens: PhysicalCameraLens,
        previewSurface: Surface,
        previewSize: Size,
        stillSize: Size,
        stillFormat: Int,
        rawSize: Size?,
        generation: Int
    ) {
        val handler = cameraHandler ?: return
        try {
            manager.openCamera(
                lens.openCameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        if (generation != openGeneration.get() || isReleased.get()) {
                            runCatching { device.close() }
                            return
                        }
                        cameraDevice = device
                        createCaptureSessionInternal(
                            device = device,
                            lens = lens,
                            previewSurface = previewSurface,
                            previewSize = previewSize,
                            stillSize = stillSize,
                            stillFormat = stillFormat,
                            rawSize = rawSize,
                            generation = generation
                        )
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        val wasActive = cameraDevice === device
                        if (wasActive) {
                            closeCameraInternal()
                        } else {
                            runCatching { device.close() }
                        }
                        if (wasActive && generation == openGeneration.get() && !isReleased.get()) {
                            val msg = "Camera was disconnected or claimed by another app. Tap retry to reconnect."
                            runCatching { Log.w(TAG, "CameraDevice.onDisconnected openId=${lens.openCameraId} physId=${lens.physicalCameraId}") }
                            postMain {
                                currentCallbacks?.onSessionConfigurationError(lens, msg)
                                currentCallbacks?.onCameraError(msg)
                            }
                        }
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        val msg = when (error) {
                            ERROR_CAMERA_IN_USE -> "Camera is currently in use by another app."
                            ERROR_MAX_CAMERAS_IN_USE -> "Maximum concurrent cameras in use. Retrying…"
                            ERROR_CAMERA_DISABLED -> "Camera disabled by device policy."
                            ERROR_CAMERA_DEVICE -> "Camera hardware encountered an error."
                            ERROR_CAMERA_SERVICE -> "Android camera service error."
                            else -> "Camera error code $error."
                        }
                        if (cameraDevice === device) {
                            closeCameraInternal()
                        } else {
                            runCatching { device.close() }
                        }
                        if (generation == openGeneration.get()) {
                            runCatching { Log.e(TAG, "CameraDevice.onError openId=${lens.openCameraId} physId=${lens.physicalCameraId}: $msg") }
                            postMain {
                                currentCallbacks?.onSessionConfigurationError(lens, msg)
                                currentCallbacks?.onCameraError(msg)
                            }
                        }
                    }
                },
                handler
            )
        } catch (e: SecurityException) {
            val msg = "Camera permission required: ${e.localizedMessage ?: "denied"}"
            runCatching { Log.e(TAG, "openCamera SecurityException: $msg") }
            postMain {
                currentCallbacks?.onSessionConfigurationError(lens, msg)
                currentCallbacks?.onCameraError(msg)
            }
        } catch (e: CameraAccessException) {
            val msg = "Camera hardware access failed: ${e.localizedMessage ?: e.reason}"
            runCatching { Log.e(TAG, "openCamera CameraAccessException: $msg") }
            postMain {
                currentCallbacks?.onSessionConfigurationError(lens, msg)
                currentCallbacks?.onCameraError(msg)
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Unable to open camera ${lens.physicalCameraId}"
            runCatching { Log.e(TAG, "openCamera Exception: $msg", e) }
            postMain {
                currentCallbacks?.onSessionConfigurationError(lens, msg)
                currentCallbacks?.onCameraError(msg)
            }
        }
    }

    private fun createCaptureSessionInternal(
        device: CameraDevice,
        lens: PhysicalCameraLens,
        previewSurface: Surface,
        previewSize: Size,
        stillSize: Size,
        stillFormat: Int,
        rawSize: Size?,
        generation: Int
    ) {
        val handler = cameraHandler ?: return
        val executor = cameraExecutor ?: return

        // Setup high-resolution still ImageReader (JPEG/HEIC)
        stillImageReader?.close()
        stillImageReader = ImageReader.newInstance(stillSize.width, stillSize.height, stillFormat, 2).apply {
            setOnImageAvailableListener({ reader ->
                val img = runCatching { reader.acquireNextImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    pendingStillBytes = bytes
                    tryFinalizePendingCapture()
                } finally {
                    img.close()
                }
            }, handler)
        }

        // Optional RAW_SENSOR ImageReader when user enables RAW DNG on supported lens
        rawImageReader?.close()
        rawImageReader = if (rawSize != null) {
            ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = runCatching { reader.acquireNextImage() }.getOrNull() ?: return@setOnImageAvailableListener
                    pendingRawImage?.close()
                    pendingRawImage = img
                    tryFinalizePendingCapture()
                }, handler)
            }
        } else {
            null
        }

        val stillSurface = stillImageReader?.surface ?: return
        val rawSurface = rawImageReader?.surface

        val sessionStateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (generation != openGeneration.get() || isReleased.get() || cameraDevice == null) {
                    runCatching { session.close() }
                    return
                }
                captureSession = session
                runCatching {
                    Log.i(TAG, "CaptureSession configured for openId=${lens.openCameraId} physId=${lens.physicalCameraId} (${lens.routingMode})")
                }
                startRepeatingPreview(session, device, lens, previewSurface)
                updateEngineState(CameraEngineState.PREVIEW_READY)
                postMain { currentCallbacks?.onLensReady(lens, previewSize, stillSize) }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                if (generation != openGeneration.get()) return
                // If explicit physical stream routing was rejected by a restrictive OEM HAL,
                // never silently fake zoom — report restriction honestly so selector can adapt!
                if (lens.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM) {
                    val msg = "Physical stream routing rejected by HAL for sensor ID ${lens.physicalCameraId} (onConfigureFailed)."
                    runCatching { Log.w(TAG, msg) }
                    postMain {
                        currentCallbacks?.onSessionConfigurationError(lens, msg)
                        currentCallbacks?.onLensFallbackRestricted(lens, msg)
                    }
                } else {
                    val msg = "Failed to configure capture session for ${lens.summaryTitle} (camera ID ${lens.physicalCameraId})."
                    runCatching { Log.e(TAG, msg) }
                    postMain {
                        currentCallbacks?.onSessionConfigurationError(lens, msg)
                        currentCallbacks?.onCameraError(msg)
                    }
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val previewConfig = OutputConfiguration(previewSurface)
                val stillConfig = OutputConfiguration(stillSurface)
                val rawConfig = rawSurface?.let { OutputConfiguration(it) }

                // Explicitly bind both preview and still outputs to the selected physical sensor
                if (lens.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM) {
                    previewConfig.setPhysicalCameraId(lens.physicalCameraId)
                    stillConfig.setPhysicalCameraId(lens.physicalCameraId)
                    rawConfig?.setPhysicalCameraId(lens.physicalCameraId)
                }

                val outputs = buildList {
                    add(previewConfig)
                    add(stillConfig)
                    if (rawConfig != null) add(rawConfig)
                }
                val sessionConfig = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    outputs,
                    executor,
                    sessionStateCallback
                )
                device.createCaptureSession(sessionConfig)
            } else {
                @Suppress("DEPRECATION")
                val surfaces = buildList {
                    add(previewSurface)
                    add(stillSurface)
                    if (rawSurface != null) add(rawSurface)
                }
                @Suppress("DEPRECATION")
                device.createCaptureSession(surfaces, sessionStateCallback, handler)
            }
        } catch (e: IllegalArgumentException) {
            if (lens.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM) {
                val msg = "HAL rejected physical ID ${lens.physicalCameraId}: ${e.localizedMessage ?: "unsupported"}"
                runCatching { Log.w(TAG, msg) }
                postMain {
                    currentCallbacks?.onSessionConfigurationError(lens, msg)
                    currentCallbacks?.onLensFallbackRestricted(lens, msg)
                }
            } else {
                val msg = e.localizedMessage ?: "Session configuration rejected."
                runCatching { Log.e(TAG, "createCaptureSession IllegalArgumentException: $msg") }
                postMain {
                    currentCallbacks?.onSessionConfigurationError(lens, msg)
                    currentCallbacks?.onCameraError(msg)
                }
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Could not create camera session."
            runCatching { Log.e(TAG, "createCaptureSession Exception: $msg", e) }
            postMain {
                currentCallbacks?.onSessionConfigurationError(lens, msg)
                currentCallbacks?.onCameraError(msg)
            }
        }
    }

    private fun startRepeatingPreview(
        session: CameraCaptureSession,
        device: CameraDevice,
        lens: PhysicalCameraLens,
        previewSurface: Surface,
        flashOverrides: FlashRequestOverrides? = activeFlashOverrides
    ) {
        val handler = cameraHandler ?: return
        runCatching {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                applyHardwareRequestControls(
                    builder = this,
                    lens = lens,
                    controls = currentManualControls,
                    isStillCapture = false,
                    flashOverrides = flashOverrides
                )
            }
            session.setRepeatingRequest(builder.build(), repeatingCaptureCallback, handler)
        }.onFailure { err ->
            postMain { currentCallbacks?.onCameraError("Preview stream error: ${err.localizedMessage ?: "failed"}") }
        }
    }

    private fun applyHardwareRequestControls(
        builder: CaptureRequest.Builder,
        lens: PhysicalCameraLens,
        controls: ManualCameraControls,
        isStillCapture: Boolean,
        flashOverrides: FlashRequestOverrides? = null
    ) {
        val caps = lens.capabilities

        // 1. Intelligent Optical-First Hybrid Zoom (mutually exclusive CONTROL_ZOOM_RATIO vs SCALER_CROP_REGION)
        //    Guarantees Preview and Still Capture receive identical magnification without ever double-zooming!
        val zoomPlan = HybridZoomEngine.buildZoomControlPlan(
            lens = lens,
            requestedOverallZoom = currentRequestedOverallZoom,
            sensorRelativeZoom = currentSensorRelativeZoom,
            useLogicalMultiCameraZoom = currentUseLogicalZoom,
            zoomMode = currentZoomMode,
            activeArraySize = currentActiveArraySize
        )
        when (zoomPlan) {
            is ZoomControlPlan.ControlZoomRatio -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomPlan.ratio)
                }
                currentActiveCropRect = currentActiveArraySize
            }
            is ZoomControlPlan.ScalerCropRegion -> {
                builder.set(CaptureRequest.SCALER_CROP_REGION, zoomPlan.cropRect)
                currentActiveCropRect = zoomPlan.cropRect
            }
            ZoomControlPlan.NativeUnzoomed -> {
                currentActiveArraySize?.let { fullRect ->
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !caps.supportsLogicalZoomRatio) {
                        builder.set(CaptureRequest.SCALER_CROP_REGION, fullRect)
                    }
                    currentActiveCropRect = fullRect
                }
            }
        }

        if (lens.isVariableOpticalZoom && controls.selectedOpticalFocalLengthMm != null) {
            val maxFocalFor10x = if (lens.opticalMagnification > 0.1f) {
                lens.primaryFocalLengthMm * (HybridZoomEngine.MAX_OVERALL_ZOOM / lens.opticalMagnification)
            } else {
                lens.maxOpticalFocalLengthMm
            }
            val upperFocal = minOf(lens.maxOpticalFocalLengthMm, maxFocalFor10x)
                .coerceAtLeast(lens.minOpticalFocalLengthMm)
            val clamped = controls.selectedOpticalFocalLengthMm.coerceIn(
                lens.minOpticalFocalLengthMm,
                upperFocal
            )
            builder.set(CaptureRequest.LENS_FOCAL_LENGTH, clamped)
        }

        // 2. Optical Image Stabilization (OIS) when supported + explicit EIS OFF for still photography
        //    so OIS and EIS never conflict and digital video stabilization never crops still frames.
        if (caps.supportsVideoStabilization) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }
        if (caps.supportsOis) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (controls.oisEnabled) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }

        // 3. Focus & Metering Regions (Manual Focus vs Active Tap-to-Focus vs Continuous Picture AF)
        val activeTapMetering = activeTapFocusMetering
        val preserveTapFocusLock = activeTapFocusRequestId != 0L &&
            activeTapMetering != null &&
            controls.manualFocusNormalized == null &&
            caps.supportsAutofocus

        if (controls.manualFocusNormalized != null && caps.supportsManualFocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            val diopters = (controls.manualFocusNormalized.coerceIn(0f, 1f)) * caps.minFocusDistanceDiopters
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
        } else if (preserveTapFocusLock) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, activeTapMetering)
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, activeTapMetering)
        } else if (caps.supportsAutofocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }

        // 4. Exposure & Synchronized Flash Control
        //    Normal preview keeps FLASH_MODE_OFF and CONTROL_AE_MODE_ON (or OFF in manual PRO mode).
        //    During capture-scoped flash sequences, explicit [flashOverrides] enforce compatible AE + Flash pairings.
        val isoRange = caps.isoRange
        val exposureRange = caps.exposureTimeRangeNs
        val effectiveManualExposure = controls.isManualExposureActive &&
            caps.supportsManualSensor &&
            isoRange != null &&
            exposureRange != null

        if (effectiveManualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val iso = (controls.manualIso ?: 200).coerceIn(isoRange.lower, isoRange.upper)
            val expNs = (controls.manualExposureTimeNs ?: 16_666_666L)
                .coerceIn(exposureRange.lower, exposureRange.upper)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, expNs)
            val requestedFlash = if (caps.hasFlashUnit) {
                flashOverrides?.flashMode ?: CameraMetadata.FLASH_MODE_OFF
            } else {
                CameraMetadata.FLASH_MODE_OFF
            }
            builder.set(CaptureRequest.FLASH_MODE, requestedFlash)
            applyOptionalFlashStrength(builder, caps, requestedFlash, flashOverrides?.flashStrengthLevel)
        } else {
            val targetAeMode = flashOverrides?.aeMode?.takeIf { mode ->
                mode == CameraMetadata.CONTROL_AE_MODE_ON || mode in caps.supportedAeModes
            } ?: CameraMetadata.CONTROL_AE_MODE_ON

            val requestedFlash = if (caps.hasFlashUnit) {
                val desiredFlash = flashOverrides?.flashMode ?: CameraMetadata.FLASH_MODE_OFF
                // Camera2 invariant: never pair TORCH/SINGLE with ON_ALWAYS_FLASH / ON_AUTO_FLASH
                if (targetAeMode == CameraMetadata.CONTROL_AE_MODE_ON) desiredFlash
                else CameraMetadata.FLASH_MODE_OFF
            } else {
                CameraMetadata.FLASH_MODE_OFF
            }

            builder.set(CaptureRequest.CONTROL_AE_MODE, targetAeMode)
            builder.set(CaptureRequest.FLASH_MODE, requestedFlash)
            applyOptionalFlashStrength(builder, caps, requestedFlash, flashOverrides?.flashStrengthLevel)

            if (caps.supportsAeLock) {
                builder.set(CaptureRequest.CONTROL_AE_LOCK, flashOverrides?.aeLock == true)
            }
            if (caps.supportsExposureCompensation) {
                val clampedEv = controls.exposureIndex.coerceIn(
                    caps.aeCompensationRange.lower,
                    caps.aeCompensationRange.upper
                )
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
            }
        }

        // 5. White balance + optional AWB lock during flash still transfer
        val awb = if (controls.awbMode in caps.supportedAwbModes) {
            controls.awbMode
        } else {
            CaptureRequest.CONTROL_AWB_MODE_AUTO
        }
        builder.set(CaptureRequest.CONTROL_AWB_MODE, awb)
        if (caps.supportsAwbLock) {
            builder.set(CaptureRequest.CONTROL_AWB_LOCK, flashOverrides?.awbLock == true)
        }

        // 6. Preview FPS targeting (for smooth 30/60 FPS without overheating)
        if (!isStillCapture) {
            DeviceCompatibilityLayer.selectOptimalFpsRange(
                availableRanges = caps.supportedFpsRanges,
                profile = currentPerformanceProfile
            )?.let { fpsRange ->
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
            }
        }

        // 7. Maximum resolution sensor mode on API 31+ when supported & enabled
        if (isStillCapture && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            caps.supportsUltraHighResolution && controls.useMaxResolutionMode
        ) {
            builder.set(
                CaptureRequest.SENSOR_PIXEL_MODE,
                CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
            )
        }
    }

    private fun applyOptionalFlashStrength(
        builder: CaptureRequest.Builder,
        caps: LensCapabilities,
        flashMode: Int,
        strengthLevel: Int?
    ) {
        if (flashMode == CameraMetadata.FLASH_MODE_OFF) return
        if (strengthLevel == null || !caps.supportsCaptureFlashStrengthControl) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val clamped = strengthLevel.coerceIn(1, caps.flashMaxStrengthLevel.coerceAtLeast(1))
            runCatching {
                builder.set(CaptureRequest.FLASH_STRENGTH_LEVEL, clamped)
            }
        }
    }

    private fun extractFlash3ATelemetry(result: CaptureResult): Flash3ATelemetry {
        val activePhys = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID) }.getOrNull()
        } else {
            null
        } ?: currentLens?.physicalCameraId
        return Flash3ATelemetry(
            aeState = runCatching { result.get(CaptureResult.CONTROL_AE_STATE) }.getOrNull(),
            afState = runCatching { result.get(CaptureResult.CONTROL_AF_STATE) }.getOrNull(),
            awbState = runCatching { result.get(CaptureResult.CONTROL_AWB_STATE) }.getOrNull(),
            flashState = runCatching { result.get(CaptureResult.FLASH_STATE) }.getOrNull(),
            iso = runCatching { result.get(CaptureResult.SENSOR_SENSITIVITY) }.getOrNull(),
            exposureTimeNs = runCatching { result.get(CaptureResult.SENSOR_EXPOSURE_TIME) }.getOrNull(),
            activePhysicalCameraId = activePhys,
            sensorTimestampNs = runCatching { result.get(CaptureResult.SENSOR_TIMESTAMP) }.getOrNull()
        )
    }

    private val repeatingCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            frameCounter++
            val telemetry = extractFlash3ATelemetry(result)
            latestPreview3ATelemetry = telemetry

            // Track real hardware tap-to-focus convergence from CaptureResult.CONTROL_AF_STATE
            if (activeTapFocusRequestId != 0L && activeTapFocusStatus == TapFocusStatus.FOCUSING) {
                activeTapFocusFramesSeen++
                val terminalStatus = ShutterFocusPolicy.classifyTapFocusResult(telemetry.afState)
                // Require at least 2 frames after trigger so stale pre-tap PASSIVE_FOCUSED results don't false-lock
                if (terminalStatus != null && activeTapFocusFramesSeen >= 2) {
                    activeTapFocusStatus = terminalStatus
                    cameraHandler?.removeCallbacks(tapFocusTimeoutRunnable)
                    emitTapFocusTelemetry(
                        TapFocusTelemetry(
                            requestId = activeTapFocusRequestId,
                            status = terminalStatus,
                            afState = telemetry.afState,
                            aeState = telemetry.aeState,
                            awbState = telemetry.awbState
                        )
                    )
                    if (!isCaptureInFlight.get()) {
                        updateEngineState(
                            if (terminalStatus == TapFocusStatus.LOCKED_SUCCESS) {
                                CameraEngineState.FOCUS_LOCKED
                            } else {
                                CameraEngineState.PREVIEW_READY
                            }
                        )
                    }
                    cameraHandler?.removeCallbacks(tapFocusResetRunnable)
                    val holdMs = if (terminalStatus == TapFocusStatus.LOCKED_SUCCESS) {
                        ShutterFocusPolicy.TAP_FOCUS_HOLD_MS
                    } else {
                        1_000L
                    }
                    cameraHandler?.postDelayed(tapFocusResetRunnable, holdMs)
                }
            }

            // If a non-flash still capture is briefly waiting for in-progress AF scan convergence,
            // fire the instant AF converges without waiting for the next polling tick.
            val waitingDirective = pendingAfWaitDirective
            if (waitingDirective != null && isCaptureInFlight.get() && waitingDirective.token == pendingCaptureToken) {
                val lens = currentLens
                if (lens != null) {
                    val waited = (SystemClock.elapsedRealtime() - pendingAfWaitStartedMs).coerceAtLeast(0L)
                    val decision = ShutterFocusPolicy.evaluateReadiness(
                        capabilities = lens.capabilities,
                        manualControls = currentManualControls,
                        afState = telemetry.afState,
                        waitedMs = waited
                    )
                    if (decision !is ShutterAfReadinessDecision.WaitForConvergence) {
                        pendingAfWaitDirective = null
                        cameraHandler?.removeCallbacks(shutterAfWaitRunnable)
                        submitStillCaptureRequestInternal(waitingDirective)
                    }
                }
            }

            // Drive capture-synchronized flash metering & 3A convergence directly from live CaptureResult
            val activeToken = pendingCaptureToken
            if (isCaptureInFlight.get() && activeToken != 0L && flashSyncController.isBusy) {
                val directive = flashSyncController.onPreviewFrameTelemetry(activeToken, telemetry)
                if (directive !is FlashSyncDirective.None) {
                    executeFlashDirective(directive)
                }
            }

            // Verify physical sensor telemetry on first few frames and periodically every ~15 frames
            if (frameCounter <= 4 || frameCounter % 15 == 0) {
                val lens = currentLens ?: return
                val verification = PhysicalCameraVerifier.verifyCaptureResult(
                    requestedLens = lens,
                    result = result,
                    activeArraySize = currentActiveArraySize,
                    zoomMode = currentZoomMode,
                    requestedOverallZoom = currentRequestedOverallZoom,
                    sensorRelativeZoom = currentSensorRelativeZoom,
                    useLogicalZoom = currentUseLogicalZoom,
                    selectionReason = currentZoomSelectionReason
                )
                if (verification != lastVerificationState) {
                    lastVerificationState = verification
                    if (BuildConfig.DEBUG) {
                        runCatching {
                            Log.d(
                                TAG,
                                "Verification update | reqPhysId=${verification.requestedPhysicalId} " +
                                    "activePhysId=${verification.activePhysicalId} focal=${verification.reportedFocalLengthMm} " +
                                    "zoom=${verification.effectiveZoomRatio} kind=${verification.activeZoomKind} " +
                                    "verified=${verification.isVerifiedActive} detail=${verification.detailMessage}"
                            )
                        }
                    }
                    postMain { currentCallbacks?.onVerificationUpdated(verification) }
                }
            }
        }
    }

    /**
     * Live-updates hardware exposure, manual ISO/shutter, manual focus, AWB, OIS, flash mode,
     * or optical variable focal length without tearing down the camera session.
     */
    fun updateControls(controls: ManualCameraControls, flashMode: CameraFlashMode) {
        val handler = cameraHandler ?: return
        handler.post {
            if (controls.manualFocusNormalized != null && activeTapFocusRequestId != 0L) {
                clearTapFocusStateInternal(notifyIdle = true)
            }
            currentManualControls = controls
            currentFlashMode = flashMode
            // Never interrupt an active flash metering/capture sequence with a preview refresh
            if (isCaptureInFlight.get() && flashSyncController.isBusy) return@post
            val session = captureSession ?: return@post
            val device = cameraDevice ?: return@post
            val lens = currentLens ?: return@post
            val surface = activePreviewSurface ?: return@post
            startRepeatingPreview(session, device, lens, surface)
        }
    }

    /**
     * Coalesced live update of hybrid/digital zoom ratio on the currently open sensor
     * without recreating the CameraCaptureSession or resetting continuous AF / AE / AWB.
     * Rapid pinch gestures coalesce cleanly onto the latest zoom ratio to keep preview FPS fluid.
     */
    fun updateZoom(
        zoomMode: CameraZoomMode,
        requestedOverallZoom: Float,
        sensorRelativeZoom: Float,
        useLogicalZoom: Boolean,
        selectionReason: String = ""
    ) {
        val handler = cameraHandler ?: return
        pendingZoomPayload.set(
            PendingZoomPayload(
                zoomMode = zoomMode,
                requestedOverallZoom = requestedOverallZoom,
                sensorRelativeZoom = sensorRelativeZoom,
                useLogicalZoom = useLogicalZoom,
                selectionReason = selectionReason
            )
        )
        handler.removeCallbacks(coalescedZoomRunnable)
        handler.post(coalescedZoomRunnable)
    }

    private fun applyCoalescedZoomInternal(payload: PendingZoomPayload) {
        val activeLens = currentLens
        val maxSensorRel = activeLens?.let { HybridZoomEngine.maxPermittedSensorRelativeZoom(it) }
            ?: HybridZoomEngine.MAX_OVERALL_ZOOM
        val clampedOverall = payload.requestedOverallZoom
            .takeIf { it.isFinite() && it > 0f }
            ?.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            ?: 1f
        val clampedSensorRel = payload.sensorRelativeZoom
            .takeIf { it.isFinite() && it > 0f }
            ?.coerceAtMost(maxSensorRel)
            ?: 1f
        val prevOverall = currentRequestedOverallZoom
        val prevSensorRel = currentSensorRelativeZoom
        val zoomUnchanged = currentZoomMode == payload.zoomMode &&
            kotlin.math.abs(prevOverall - clampedOverall) < 0.002f &&
            kotlin.math.abs(prevSensorRel - clampedSensorRel) < 0.002f &&
            currentUseLogicalZoom == payload.useLogicalZoom
        currentZoomMode = payload.zoomMode
        currentUseLogicalZoom = payload.useLogicalZoom
        currentZoomSelectionReason = payload.selectionReason
        if (zoomUnchanged) return
        if (isCaptureInFlight.get() && flashSyncController.isBusy) {
            currentRequestedOverallZoom = clampedOverall
            currentSensorRelativeZoom = clampedSensorRel
            return
        }
        val session = captureSession ?: run {
            currentRequestedOverallZoom = clampedOverall
            currentSensorRelativeZoom = clampedSensorRel
            return
        }
        val device = cameraDevice ?: run {
            currentRequestedOverallZoom = clampedOverall
            currentSensorRelativeZoom = clampedSensorRel
            return
        }
        val lens = activeLens ?: run {
            currentRequestedOverallZoom = clampedOverall
            currentSensorRelativeZoom = clampedSensorRel
            return
        }
        val surface = activePreviewSurface ?: run {
            currentRequestedOverallZoom = clampedOverall
            currentSensorRelativeZoom = clampedSensorRel
            return
        }

        // Smooth logarithmic glide for discrete quick-stop jumps (>= 28% magnification jump);
        // continuous pinch gestures (small incremental steps) apply directly with zero added latency.
        val relativeJump = kotlin.math.abs(clampedOverall - prevOverall) / prevOverall.coerceAtLeast(0.5f)
        if (relativeJump >= 0.28f && payload.zoomMode == CameraZoomMode.SMART_HYBRID && !isCaptureInFlight.get()) {
            cancelZoomGlideInternal()
            zoomGlideStartOverall = prevOverall
            zoomGlideTargetOverall = clampedOverall
            zoomGlideStartSensorRel = prevSensorRel
            zoomGlideTargetSensorRel = clampedSensorRel
            zoomGlideStep = 0
            zoomGlideTotalSteps = 6
            cameraHandler?.post(zoomGlideStepRunnable)
            return
        }

        cancelZoomGlideInternal()
        currentRequestedOverallZoom = clampedOverall
        currentSensorRelativeZoom = clampedSensorRel
        startRepeatingPreview(session, device, lens, surface)
    }

    /**
     * Hardware tap-to-focus & AE metering mapped accurately through viewfinder aspect-ratio crop,
     * display rotation, sensor orientation, front-camera mirroring, and active zoom crop region.
     *
     * Cancels obsolete overlapping focus triggers, keeps metering regions active while focusing,
     * reports honest hardware AF convergence via [NativeCamera2Callbacks.onTapFocusStatusChanged],
     * and smoothly returns to `CONTROL_AF_MODE_CONTINUOUS_PICTURE` after holding lock.
     */
    fun triggerTapToFocus(
        tapX: Float,
        tapY: Float,
        viewWidth: Int,
        viewHeight: Int,
        isPreviewHorizontallyFlipped: Boolean = false
    ) {
        val handler = cameraHandler ?: return
        handler.post {
            val session = captureSession ?: return@post
            val device = cameraDevice ?: return@post
            val lens = currentLens ?: return@post
            val surface = activePreviewSurface ?: return@post
            val activeBounds = currentActiveCropRect ?: currentActiveArraySize ?: return@post
            if (!lens.capabilities.supportsTapToFocus) return@post
            if (isCaptureInFlight.get()) return@post

            val meterRect = CameraFocusCoordinateMapper.mapViewTapToSensorRect(
                tapX = tapX,
                tapY = tapY,
                viewWidth = viewWidth,
                viewHeight = viewHeight,
                bufferWidth = currentPreviewSize.width,
                bufferHeight = currentPreviewSize.height,
                sensorOrientation = currentSensorOrientation,
                displayRotation = currentDisplayRotation,
                isFrontFacing = currentIsFrontFacing,
                isPreviewHorizontallyFlipped = isPreviewHorizontallyFlipped,
                activeSensorBounds = activeBounds
            )
            val metering = arrayOf(MeteringRectangle(meterRect, MeteringRectangle.METERING_WEIGHT_MAX - 1))

            // Cancel any previous focus timers and obsolete AF trigger before issuing the new request
            handler.removeCallbacks(tapFocusTimeoutRunnable)
            handler.removeCallbacks(tapFocusResetRunnable)
            val hadPreviousTap = activeTapFocusRequestId != 0L
            val requestId = tapFocusCounter.incrementAndGet()
            activeTapFocusRequestId = requestId
            activeTapFocusStatus = TapFocusStatus.FOCUSING
            activeTapFocusMetering = metering
            activeTapFocusFramesSeen = 0
            // Exiting manual focus cleanly if user explicitly tapped to focus
            if (currentManualControls.manualFocusNormalized != null) {
                currentManualControls = currentManualControls.copy(manualFocusNormalized = null)
            }

            updateEngineState(CameraEngineState.FOCUSING)
            emitTapFocusTelemetry(
                TapFocusTelemetry(
                    requestId = requestId,
                    status = TapFocusStatus.FOCUSING,
                    afState = latestPreview3ATelemetry.afState,
                    aeState = latestPreview3ATelemetry.aeState,
                    awbState = latestPreview3ATelemetry.awbState
                )
            )

            runCatching {
                if (hadPreviousTap) {
                    val cancelBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface)
                        applyHardwareRequestControls(this, lens, currentManualControls, isStillCapture = false)
                        set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
                    }
                    session.capture(cancelBuilder.build(), null, handler)
                }

                // 1. Update repeating preview so CONTROL_AF_REGIONS + CONTROL_AE_REGIONS + AF_MODE_AUTO persist
                startRepeatingPreview(session, device, lens, surface)

                // 2. Submit single-shot AF start trigger targeting the exact mapped metering rectangle
                val triggerBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    applyHardwareRequestControls(this, lens, currentManualControls, isStillCapture = false)
                    set(CaptureRequest.CONTROL_AF_REGIONS, metering)
                    set(CaptureRequest.CONTROL_AE_REGIONS, metering)
                    set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                    setTag(requestId)
                }
                session.capture(triggerBuilder.build(), null, handler)
                handler.postDelayed(tapFocusTimeoutRunnable, ShutterFocusPolicy.TAP_FOCUS_TIMEOUT_MS)
            }.onFailure {
                clearTapFocusStateInternal(notifyIdle = true)
                updateEngineState(CameraEngineState.PREVIEW_READY)
            }
        }
    }

    /** Backwards-compatible normalized coordinate overload. */
    fun triggerTapToFocus(normalizedX: Float, normalizedY: Float) {
        triggerTapToFocus(
            tapX = normalizedX.coerceIn(0f, 1f) * 1000f,
            tapY = normalizedY.coerceIn(0f, 1f) * 1000f,
            viewWidth = 1000,
            viewHeight = 1000,
            isPreviewHorizontallyFlipped = false
        )
    }

    private fun clearTapFocusStateInternal(notifyIdle: Boolean) {
        cameraHandler?.removeCallbacks(tapFocusTimeoutRunnable)
        cameraHandler?.removeCallbacks(tapFocusResetRunnable)
        val prevId = activeTapFocusRequestId
        activeTapFocusRequestId = 0L
        activeTapFocusStatus = TapFocusStatus.IDLE
        activeTapFocusMetering = null
        activeTapFocusFramesSeen = 0
        if (notifyIdle && prevId != 0L) {
            emitTapFocusTelemetry(TapFocusTelemetry(requestId = prevId, status = TapFocusStatus.IDLE))
        }
    }

    private fun clearTapFocusLockAndResumeContinuousAf(sendCancelTrigger: Boolean) {
        val hadActive = activeTapFocusRequestId != 0L
        clearTapFocusStateInternal(notifyIdle = true)
        if (!hadActive || isCaptureInFlight.get()) return
        val session = captureSession ?: return
        val device = cameraDevice ?: return
        val lens = currentLens ?: return
        val surface = activePreviewSurface ?: return
        val handler = cameraHandler ?: return

        if (sendCancelTrigger && lens.capabilities.supportsAutofocus && currentManualControls.manualFocusNormalized == null) {
            runCatching {
                val cancelBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    applyHardwareRequestControls(this, lens, currentManualControls, isStillCapture = false)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
                }
                session.capture(cancelBuilder.build(), null, handler)
            }
        }
        startRepeatingPreview(session, device, lens, surface)
        updateEngineState(CameraEngineState.PREVIEW_READY)
    }

    /**
     * Captures a full-resolution native photograph from the selected physical sensor via ImageReader
     * using capture-synchronized flash illumination and real 3A (AE/AF/AWB) convergence metering
     * whenever flash is required.
     */
    fun captureStillPhoto(
        outputFile: File,
        rawDngFile: File?,
        flashMode: CameraFlashMode,
        mirrorHorizontal: Boolean,
        displayRotation: Int,
        deviceOrientationDegrees: Int? = null,
        onShutterCapturing: (() -> Unit)? = null,
        onScreenFlashChanged: ((Boolean) -> Unit)? = null,
        onSuccess: (NativeCaptureOutcome) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isCaptureInFlight.compareAndSet(false, true)) {
            postMain { onError("Capture already in progress.") }
            return
        }
        val handler = cameraHandler ?: run {
            isCaptureInFlight.set(false)
            postMain { onError("Camera thread not active.") }
            return
        }
        handler.post {
            val session = captureSession
            val device = cameraDevice
            val lens = currentLens
            val stillSurface = stillImageReader?.surface
            if (session == null || device == null || lens == null || stillSurface == null) {
                isCaptureInFlight.set(false)
                postMain { onError("Camera is still initializing. Please try again.") }
                return@post
            }
            // If a quick-stop zoom glide is still finishing, snap immediately to final target magnification
            snapZoomGlideToTarget()

            currentFlashMode = flashMode
            pendingCaptureFile = outputFile
            pendingRawFile = if (rawImageReader != null && rawDngFile != null) rawDngFile else null
            pendingMirrorHorizontal = mirrorHorizontal
            pendingJpegRotation = if (deviceOrientationDegrees != null) {
                com.example.imaging.ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(
                    sensorOrientation = currentSensorOrientation,
                    deviceCwDegrees = deviceOrientationDegrees,
                    isFrontFacing = currentIsFrontFacing
                )
            } else {
                com.example.imaging.ImageOrientationNormalizer.computeJpegOrientationFromSurfaceRotation(
                    sensorOrientation = currentSensorOrientation,
                    surfaceRotation = displayRotation,
                    isFrontFacing = currentIsFrontFacing
                )
            }
            pendingCaptureResult = null
            pendingStillBytes = null
            pendingRawImage?.close()
            pendingRawImage = null
            pendingOnSuccess = onSuccess
            pendingOnError = onError
            pendingOnShutterCapturing = onShutterCapturing
            pendingOnScreenFlashChanged = onScreenFlashChanged

            val directive = flashSyncController.beginCapture(
                flashMode = flashMode,
                capabilities = lens.capabilities,
                manualControls = currentManualControls,
                latestPreviewTelemetry = latestPreview3ATelemetry
            )
            if (directive == null) {
                isCaptureInFlight.set(false)
                postMain { onError("Capture already in progress.") }
                return@post
            }

            pendingCaptureToken = flashSyncController.activeToken
            handler.removeCallbacks(captureTimeoutRunnable)
            handler.removeCallbacks(flashMeteringTickRunnable)
            handler.postDelayed(captureTimeoutRunnable, CAPTURE_TIMEOUT_MS)

            executeFlashDirective(directive)
        }
    }

    private fun executeFlashDirective(directive: FlashSyncDirective) {
        val handler = cameraHandler ?: return
        val session = captureSession
        val device = cameraDevice
        val lens = currentLens
        val previewSurface = activePreviewSurface
        val stillSurface = stillImageReader?.surface

        when (directive) {
            FlashSyncDirective.None -> Unit

            is FlashSyncDirective.ApplyIlluminationPreview -> {
                if (session == null || device == null || lens == null || previewSurface == null) {
                    abortPendingCapture("Camera session closed before flash activation.")
                    return
                }
                updateEngineState(CameraEngineState.EXPOSURE_METERING)
                activeFlashOverrides = directive.overrides
                if (directive.enableScreenFlash) {
                    val cb = pendingOnScreenFlashChanged
                    postMain { cb?.invoke(true) }
                }
                startRepeatingPreview(session, device, lens, previewSurface, directive.overrides)
                handler.removeCallbacks(flashMeteringTickRunnable)
                handler.postDelayed(flashMeteringTickRunnable, FLASH_METERING_POLL_MS)
            }

            is FlashSyncDirective.TriggerPrecaptureMetering -> {
                if (session == null || device == null || lens == null || previewSurface == null) {
                    abortPendingCapture("Camera session closed during flash metering.")
                    return
                }
                updateEngineState(CameraEngineState.EXPOSURE_METERING)
                activeFlashOverrides = directive.overrides
                startRepeatingPreview(session, device, lens, previewSurface, directive.overrides)

                runCatching {
                    val triggerBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(previewSurface)
                        applyHardwareRequestControls(
                            builder = this,
                            lens = lens,
                            controls = currentManualControls,
                            isStillCapture = false,
                            flashOverrides = directive.overrides
                        )
                        set(
                            CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                            CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START
                        )
                        if (directive.triggerAf && lens.capabilities.supportsAutofocus) {
                            set(
                                CaptureRequest.CONTROL_AF_TRIGGER,
                                CameraMetadata.CONTROL_AF_TRIGGER_START
                            )
                        }
                        setTag(directive.token)
                    }
                    session.capture(
                        triggerBuilder.build(),
                        object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(
                                session: CameraCaptureSession,
                                request: CaptureRequest,
                                result: TotalCaptureResult
                            ) {
                                flashSyncController.onPrecaptureTriggerSubmitted(directive.token)
                            }
                        },
                        handler
                    )
                }.onFailure { err ->
                    // Proceed smoothly to polling/timeout rather than hanging if trigger capture fails
                    if (BuildConfig.DEBUG) {
                        runCatching { Log.w(TAG, "AE precapture trigger submission warning: ${err.localizedMessage}") }
                    }
                    flashSyncController.onPrecaptureTriggerSubmitted(directive.token)
                }

                handler.removeCallbacks(flashMeteringTickRunnable)
                handler.postDelayed(flashMeteringTickRunnable, FLASH_METERING_POLL_MS)
            }

            is FlashSyncDirective.SubmitStillCapture -> {
                if (session == null || device == null || lens == null || stillSurface == null) {
                    abortPendingCapture("Camera not ready for still capture.")
                    return
                }
                // For non-flash captures, if continuous/tap AF is actively mid-scan, wait up to a short
                // bounded timeout (<= 450ms) for focus convergence before releasing the shutter.
                // Already-converged, fixed-focus, manual-focus, and flash-metered shots fire immediately.
                if (flashSyncController.activeStrategy == FlashExecutionStrategy.NO_FLASH) {
                    val afDecision = ShutterFocusPolicy.evaluateReadiness(
                        capabilities = lens.capabilities,
                        manualControls = currentManualControls,
                        afState = latestPreview3ATelemetry.afState,
                        waitedMs = 0L
                    )
                    if (afDecision is ShutterAfReadinessDecision.WaitForConvergence) {
                        updateEngineState(CameraEngineState.FOCUSING)
                        pendingAfWaitDirective = directive
                        pendingAfWaitStartedMs = SystemClock.elapsedRealtime()
                        handler.removeCallbacks(shutterAfWaitRunnable)
                        handler.postDelayed(shutterAfWaitRunnable, ShutterFocusPolicy.SHUTTER_AF_POLL_MS)
                        return
                    }
                }
                submitStillCaptureRequestInternal(directive)
            }

            is FlashSyncDirective.ReleaseFlashAndRestorePreview -> {
                releaseFlashHardwareImmediate(
                    cancelTriggers = directive.cancelTriggers,
                    disableScreenFlash = directive.disableScreenFlash,
                    restoreRepeatingPreview = !pendingBackgroundTeardown.get()
                )
            }

            is FlashSyncDirective.AbortCapture -> {
                releaseFlashHardwareImmediate(
                    cancelTriggers = true,
                    disableScreenFlash = directive.disableScreenFlash,
                    restoreRepeatingPreview = !pendingBackgroundTeardown.get()
                )
                abortPendingCapture(directive.reason)
            }
        }
    }

    private fun submitStillCaptureRequestInternal(directive: FlashSyncDirective.SubmitStillCapture) {
        val handler = cameraHandler ?: return
        val session = captureSession
        val device = cameraDevice
        val lens = currentLens
        val previewSurface = activePreviewSurface
        val stillSurface = stillImageReader?.surface
        if (session == null || device == null || lens == null || stillSurface == null) {
            abortPendingCapture("Camera not ready for still capture.")
            return
        }

        updateEngineState(CameraEngineState.CAPTURING)
        activeFlashOverrides = directive.overrides
        // Lock converged 3A on the repeating preview stream during still transfer if supported
        if (directive.lock3ABeforeStill && previewSurface != null) {
            startRepeatingPreview(session, device, lens, previewSurface, directive.overrides)
        }

        val shutterCallback = pendingOnShutterCapturing
        postMain { shutterCallback?.invoke() }

        try {
            val stillBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(stillSurface)
                rawImageReader?.surface?.let { addTarget(it) }
                applyHardwareRequestControls(
                    builder = this,
                    lens = lens,
                    controls = currentManualControls,
                    isStillCapture = true,
                    flashOverrides = directive.overrides
                )
                set(CaptureRequest.JPEG_QUALITY, 96.toByte())
                set(CaptureRequest.JPEG_ORIENTATION, pendingJpegRotation)
                setTag(directive.token)
            }

            session.capture(
                stillBuilder.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        val reqToken = request.tag as? Long ?: directive.token
                        if (reqToken != pendingCaptureToken) return
                        updateEngineState(CameraEngineState.PROCESSING)
                        val resultTelemetry = extractFlash3ATelemetry(result)
                        // IMMEDIATELY release continuous flash illumination right here,
                        // BEFORE slow JPEG disk I/O, EXIF stamping, DNG write, or film grading!
                        val releaseDirective = flashSyncController.onSensorCaptureCompleted(
                            token = reqToken,
                            resultTelemetry = resultTelemetry
                        )
                        executeFlashDirective(releaseDirective)
                        pendingCaptureResult = result
                        tryFinalizePendingCapture()
                    }

                    override fun onCaptureFailed(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        failure: CaptureFailure
                    ) {
                        val reqToken = request.tag as? Long ?: directive.token
                        if (reqToken != pendingCaptureToken) return
                        abortPendingCapture("Capture failed (HAL reason ${failure.reason}).")
                    }

                    override fun onCaptureSequenceAborted(
                        session: CameraCaptureSession,
                        sequenceId: Int
                    ) {
                        if (isCaptureInFlight.get() && pendingCaptureToken == directive.token) {
                            abortPendingCapture("Capture sequence aborted by camera hardware.")
                        }
                    }
                },
                handler
            )
        } catch (e: Exception) {
            abortPendingCapture("Capture failed: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    /**
     * Immediately turns off LED torch illumination, unlocks AE/AWB, cancels active 3A triggers,
     * turns off screen-flash overlay, and restores clean normal preview (`FLASH_MODE_OFF`).
     * Guaranteed safe even if session/device is already closing.
     */
    private fun releaseFlashHardwareImmediate(
        cancelTriggers: Boolean,
        disableScreenFlash: Boolean,
        restoreRepeatingPreview: Boolean
    ) {
        cameraHandler?.removeCallbacks(flashMeteringTickRunnable)
        activeFlashOverrides = null

        if (disableScreenFlash) {
            val screenFlashCb = pendingOnScreenFlashChanged
            postMain { screenFlashCb?.invoke(false) }
        }

        val session = captureSession ?: return
        val device = cameraDevice ?: return
        val lens = currentLens ?: return
        val surface = activePreviewSurface ?: return
        val handler = cameraHandler ?: return

        if (cancelTriggers) {
            runCatching {
                val cancelBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    applyHardwareRequestControls(
                        builder = this,
                        lens = lens,
                        controls = currentManualControls,
                        isStillCapture = false,
                        flashOverrides = null
                    )
                    set(
                        CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                        CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_CANCEL
                    )
                    if (lens.capabilities.supportsAutofocus && currentManualControls.manualFocusNormalized == null) {
                        set(
                            CaptureRequest.CONTROL_AF_TRIGGER,
                            CameraMetadata.CONTROL_AF_TRIGGER_CANCEL
                        )
                    }
                }
                session.capture(cancelBuilder.build(), null, handler)
            }
        }

        if (restoreRepeatingPreview) {
            startRepeatingPreview(session, device, lens, surface, flashOverrides = null)
        } else {
            // Even when suspending/closing, issue a one-shot FLASH_MODE_OFF request so LED never sticks ON
            runCatching {
                val offBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
                }
                session.capture(offBuilder.build(), null, handler)
            }
        }
    }

    private fun tryFinalizePendingCapture() {
        val bytes = pendingStillBytes ?: return
        val result = pendingCaptureResult ?: return
        val expectsRaw = pendingRawFile != null
        if (expectsRaw && pendingRawImage == null) return

        val outFile = pendingCaptureFile ?: return
        val rawFile = pendingRawFile
        val rawImg = pendingRawImage
        val lens = currentLens ?: return
        val chars = currentCharacteristics
        val onSuccess = pendingOnSuccess
        val onError = pendingOnError

        // Clear pending state and cancel timeout immediately before disk I/O
        cameraHandler?.removeCallbacks(captureTimeoutRunnable)
        pendingStillBytes = null
        pendingCaptureResult = null
        pendingRawImage = null
        pendingCaptureFile = null
        pendingRawFile = null
        pendingOnSuccess = null
        pendingOnError = null

        try {
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }

            val verification = PhysicalCameraVerifier.verifyCaptureResult(
                requestedLens = lens,
                result = result,
                activeArraySize = currentActiveArraySize,
                zoomMode = currentZoomMode,
                requestedOverallZoom = currentRequestedOverallZoom,
                sensorRelativeZoom = currentSensorRelativeZoom,
                useLogicalZoom = currentUseLogicalZoom,
                selectionReason = currentZoomSelectionReason
            )
            lastVerificationState = verification

            val rawPixelDimensions = com.example.imaging.ImageOrientationNormalizer.readRawImageDimensions(bytes)
            PhysicalCameraVerifier.stampVerifiedExif(
                file = outFile,
                lens = lens,
                captureResult = result,
                jpegRotationDegrees = pendingJpegRotation,
                mirrorHorizontal = pendingMirrorHorizontal,
                verificationState = verification,
                sensorBufferSize = currentStillSize,
                rawPixelDimensions = rawPixelDimensions
            )

            var savedRawFile: File? = null
            if (rawFile != null && rawImg != null && chars != null) {
                try {
                    DngCreator(chars, result).use { dngCreator ->
                        FileOutputStream(rawFile).use { rawFos ->
                            dngCreator.writeImage(rawFos, rawImg)
                        }
                    }
                    savedRawFile = rawFile
                } catch (_: Exception) {
                    rawFile.delete()
                } finally {
                    rawImg.close()
                }
            } else {
                rawImg?.close()
            }

            val completedToken = pendingCaptureToken
            flashSyncController.onImageProcessingFinished(completedToken)
            val flashDiag = flashSyncController.latestDiagnostics
            if (BuildConfig.DEBUG && flashDiag.flashMode != CameraFlashMode.OFF) {
                runCatching { Log.d(TAG, flashDiag.formatCompactSummary()) }
            }
            pendingCaptureToken = 0L
            pendingOnShutterCapturing = null
            pendingOnScreenFlashChanged = null
            isCaptureInFlight.set(false)
            if (!pendingBackgroundTeardown.get()) {
                updateEngineState(CameraEngineState.PREVIEW_READY)
            }
            postMain {
                currentCallbacks?.onVerificationUpdated(verification)
                currentCallbacks?.onFlashDiagnosticsUpdated(flashDiag)
                onSuccess?.invoke(
                    NativeCaptureOutcome(
                        jpegFile = outFile,
                        rawDngFile = savedRawFile,
                        verificationState = verification,
                        lens = lens,
                        flashDiagnostics = flashDiag
                    )
                )
            }
            if (pendingBackgroundTeardown.getAndSet(false)) {
                shutdownCameraAndThreadInternal()
            }
        } catch (e: Exception) {
            rawImg?.close()
            outFile.delete()
            val failedToken = pendingCaptureToken
            flashSyncController.onErrorOrCancelled("I/O error", failedToken)
            val flashDiag = flashSyncController.latestDiagnostics
            pendingCaptureToken = 0L
            pendingOnShutterCapturing = null
            pendingOnScreenFlashChanged = null
            isCaptureInFlight.set(false)
            postMain {
                currentCallbacks?.onFlashDiagnosticsUpdated(flashDiag)
                onError?.invoke("Failed to write captured photo: ${e.localizedMessage ?: "I/O error"}")
            }
            if (pendingBackgroundTeardown.getAndSet(false)) {
                shutdownCameraAndThreadInternal()
            }
        }
    }

    private fun abortPendingCapture(message: String) {
        cameraHandler?.removeCallbacks(captureTimeoutRunnable)
        cameraHandler?.removeCallbacks(flashMeteringTickRunnable)
        cameraHandler?.removeCallbacks(shutterAfWaitRunnable)
        pendingAfWaitDirective = null
        val token = pendingCaptureToken
        val hadScreenFlash = flashSyncController.isScreenFlashActive
        val hadIllumination = flashSyncController.isContinuousIlluminationActive || activeFlashOverrides != null
        flashSyncController.onErrorOrCancelled(message, token.takeIf { it != 0L })
        val flashDiag = flashSyncController.latestDiagnostics
        if (BuildConfig.DEBUG) {
            runCatching { Log.w(TAG, "Capture aborted: ${flashDiag.formatCompactSummary()}") }
        }
        if (hadIllumination || hadScreenFlash) {
            releaseFlashHardwareImmediate(
                cancelTriggers = true,
                disableScreenFlash = hadScreenFlash,
                restoreRepeatingPreview = !pendingBackgroundTeardown.get()
            )
        } else {
            activeFlashOverrides = null
        }

        pendingRawImage?.close()
        pendingRawImage = null
        pendingStillBytes = null
        pendingCaptureResult = null
        pendingCaptureFile?.delete()
        pendingCaptureFile = null
        pendingRawFile?.delete()
        pendingRawFile = null
        pendingCaptureToken = 0L
        val onError = pendingOnError
        pendingOnSuccess = null
        pendingOnError = null
        pendingOnShutterCapturing = null
        pendingOnScreenFlashChanged = null
        isCaptureInFlight.set(false)
        updateEngineState(
            if (captureSession != null && !pendingBackgroundTeardown.get()) {
                CameraEngineState.PREVIEW_READY
            } else {
                CameraEngineState.ERROR_RECOVERY
            }
        )
        postMain {
            currentCallbacks?.onFlashDiagnosticsUpdated(flashDiag)
            onError?.invoke(message)
        }
    }

    /**
     * Closes the active camera stream cleanly (e.g., lens switch or permission loss)
     * without killing the reusable background thread.
     */
    fun closeCamera() {
        openGeneration.incrementAndGet()
        val handler = cameraHandler ?: return
        handler.post {
            closeCameraInternal()
        }
    }

    /**
     * Strict background battery-preservation teardown called on ON_PAUSE / ON_STOP / screen lock:
     * - Immediately turns off any active LED torch / screen flash so illumination can NEVER remain stuck on.
     * - Immediately stops repeating camera preview to halt sensor/ISP power draw at once.
     * - If an essential still capture is actively finalizing to disk (already past sensor capture),
     *   allows a brief bounded grace window so the photograph is never lost, then immediately closes
     *   hardware and quits the thread.
     * - Otherwise immediately closes CameraDevice, CaptureSession, ImageReaders, and quits the
     *   Camera2 HandlerThread so ZERO background threads or camera sensors remain active.
     */
    fun suspendForBackground() {
        openGeneration.incrementAndGet()
        val handler = cameraHandler ?: return
        handler.post {
            // Immediately release any active flash illumination before pausing preview or closing
            if (activeFlashOverrides != null || flashSyncController.isContinuousIlluminationActive || flashSyncController.isScreenFlashActive) {
                val hadScreen = flashSyncController.isScreenFlashActive
                releaseFlashHardwareImmediate(
                    cancelTriggers = true,
                    disableScreenFlash = hadScreen,
                    restoreRepeatingPreview = false
                )
            }
            runCatching { captureSession?.stopRepeating() }

            // Only grant the background grace window if sensor capture is already complete and
            // bytes are actively finalizing to disk; if we were still metering flash, cancel immediately!
            val alreadyFinalizingToDisk = isCaptureInFlight.get() &&
                flashSyncController.state in setOf(
                    FlashCaptureState.CAPTURE_COMPLETED,
                    FlashCaptureState.FLASH_RELEASED,
                    FlashCaptureState.IMAGE_PROCESSING
                )
            if (alreadyFinalizingToDisk) {
                pendingBackgroundTeardown.set(true)
                handler.removeCallbacks(backgroundGraceRunnable)
                handler.postDelayed(backgroundGraceRunnable, BACKGROUND_CAPTURE_GRACE_MS)
            } else {
                pendingBackgroundTeardown.set(false)
                shutdownCameraAndThreadInternal()
            }
        }
    }

    private fun shutdownCameraAndThreadInternal() {
        cameraHandler?.removeCallbacks(backgroundGraceRunnable)
        closeCameraInternal()
        val thread = cameraThread
        cameraHandler = null
        cameraThread = null
        cameraExecutor = null
        activePreviewSurface = null
        runCatching { thread?.quitSafely() }
    }

    private fun closeSessionOnlyInternal() {
        cameraHandler?.removeCallbacks(flashMeteringTickRunnable)
        cameraHandler?.removeCallbacks(captureTimeoutRunnable)
        cameraHandler?.removeCallbacks(shutterAfWaitRunnable)
        cameraHandler?.removeCallbacks(coalescedZoomRunnable)
        cancelZoomGlideInternal()
        pendingZoomPayload.set(null)
        pendingAfWaitDirective = null
        clearTapFocusStateInternal(notifyIdle = true)

        if (activeFlashOverrides != null || flashSyncController.isContinuousIlluminationActive || flashSyncController.isScreenFlashActive) {
            val hadScreen = flashSyncController.isScreenFlashActive
            flashSyncController.onErrorOrCancelled("Camera session reconfigured")
            releaseFlashHardwareImmediate(
                cancelTriggers = false,
                disableScreenFlash = hadScreen,
                restoreRepeatingPreview = false
            )
        } else {
            activeFlashOverrides = null
            flashSyncController.onErrorOrCancelled("Camera session reconfigured")
        }

        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.close() }
        captureSession = null

        runCatching { stillImageReader?.close() }
        stillImageReader = null

        runCatching { rawImageReader?.close() }
        rawImageReader = null

        pendingRawImage?.close()
        pendingRawImage = null
        val interruptedOnError = pendingOnError
        val wasCaptureInFlight = isCaptureInFlight.getAndSet(false)
        if (wasCaptureInFlight) {
            pendingCaptureFile?.delete()
            pendingRawFile?.delete()
        }
        pendingCaptureToken = 0L
        pendingStillBytes = null
        pendingCaptureResult = null
        pendingCaptureFile = null
        pendingRawFile = null
        pendingOnSuccess = null
        pendingOnError = null
        pendingOnShutterCapturing = null
        pendingOnScreenFlashChanged = null
        if (wasCaptureInFlight && interruptedOnError != null) {
            postMain { interruptedOnError.invoke("Camera capture interrupted.") }
        }
    }

    private fun closeCameraInternal() {
        cameraHandler?.removeCallbacks(backgroundGraceRunnable)
        closeSessionOnlyInternal()

        runCatching { cameraDevice?.close() }
        cameraDevice = null
    }

    /**
     * Final teardown when leaving the Camera screen permanently.
     */
    fun release() {
        if (!isReleased.compareAndSet(false, true)) return
        pendingBackgroundTeardown.set(false)
        openGeneration.incrementAndGet()
        val handler = cameraHandler
        val thread = cameraThread
        if (handler != null) {
            handler.post {
                shutdownCameraAndThreadInternal()
            }
        } else {
            runCatching { thread?.quitSafely() }
        }
        cameraHandler = null
        cameraThread = null
        cameraExecutor = null
        currentCallbacks = null
    }

    private fun postMain(block: () -> Unit) {
        mainHandler.post(block)
    }
}
