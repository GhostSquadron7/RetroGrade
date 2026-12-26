package com.example.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.camera.CameraHardwareInspector
import com.example.performance.EffectivePerformanceProfile
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Timer10
import androidx.compose.material.icons.filled.Timer3
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoFormat
import com.example.sensors.ShakeDetector
import com.example.ui.components.SnaporaWordmark
import com.example.ui.components.VintageLedIndicator
import com.example.ui.theme.CameraChassisDark
import com.example.ui.theme.CameraSlotDark
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEditor: (photoId: Long) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val islandSession by viewModel.dynamicIsland.collectAsStateWithLifecycle()
    val userSettings by viewModel.settings.collectAsStateWithLifecycle()
    val performanceConfig by viewModel.performanceConfig.collectAsStateWithLifecycle()
    val latestPhoto by viewModel.latestPhoto.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var isLifecyclePaused by remember { mutableStateOf(false) }
    var rootContainerSize by remember { mutableStateOf(IntSize.Zero) }
    val isEmulatorEnv = remember { CameraHardwareInspector.isRunningOnEmulator() }
    var countdownJob by remember { mutableStateOf<Job?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    // CameraX handles
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var bindRetryTrigger by remember { mutableIntStateOf(0) }
    var screenFlashActive by remember { mutableStateOf(false) }

    // Intercept system back button to cancel timer countdown or dismiss ejected Polaroid
    BackHandler(enabled = islandSession.isPrintOverlayActive || uiState.isTimerCountingDown) {
        if (uiState.isTimerCountingDown) {
            countdownJob?.cancel()
            countdownJob = null
            viewModel.updateTimerCountdown(0)
        } else if (!islandSession.isSavingAction) {
            viewModel.retakePrint()
        }
    }

    // Lifecycle-aware Dynamic Island activation, permission revocation check, and safe teardown on pause
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isLifecyclePaused = false
                    val grantedNow = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (grantedNow != hasCameraPermission) {
                        hasCameraPermission = grantedNow
                        if (!grantedNow) {
                            countdownJob?.cancel()
                            countdownJob = null
                            boundCamera = null
                            imageCapture = null
                            viewModel.clearActiveCameraState()
                        }
                    }
                    viewModel.onCameraScreenResumed()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecyclePaused = true
                    screenFlashActive = false
                    countdownJob?.cancel()
                    countdownJob = null
                    viewModel.updateTimerCountdown(0)
                    viewModel.onCameraScreenPaused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            countdownJob?.cancel()
            countdownJob = null
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onCameraScreenDisposed()
        }
    }

    // Hardware accelerometer shake-to-develop during Dynamic Island DEVELOPING stage
    DisposableEffect(
        islandSession.stage,
        userSettings.shakeToDevelopEnabled,
        isLifecyclePaused,
        performanceConfig.effectiveProfile
    ) {
        val active = !isLifecyclePaused &&
            userSettings.shakeToDevelopEnabled &&
            islandSession.stage == DynamicIslandStage.DEVELOPING
        val detector = if (active) {
            ShakeDetector(
                context = context,
                lowPowerSampling = performanceConfig.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY
            ) { intensity ->
                viewModel.boostDevelopmentFromShake(intensity)
            }.also { it.start() }
        } else null

        onDispose {
            detector?.stop()
        }
    }

    // Listen for external / emulator webcam hotplug connection/reconnection only after permission is granted
    DisposableEffect(hasCameraPermission) {
        if (!hasCameraPermission) {
            return@DisposableEffect onDispose { }
        }
        val cameraManager = context.getSystemService(CameraManager::class.java)
        if (cameraManager == null) {
            return@DisposableEffect onDispose { }
        }
        val handler = Handler(Looper.getMainLooper())
        val callback = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(cameraId: String) {
                val state = viewModel.uiState.value
                val knownIds = state.availableCameras.map { it.cameraId }
                // Only rebind when recovering from an unavailable-camera error or when a brand-new
                // external/USB camera is hotplugged after initial camera discovery has completed.
                val recoveringFromError = state.cameraUnavailableError != null
                val hotpluggedNewCamera = knownIds.isNotEmpty() && cameraId !in knownIds
                if (recoveringFromError || hotpluggedNewCamera) {
                    bindRetryTrigger++
                }
            }
        }
        runCatching { cameraManager.registerAvailabilityCallback(callback, handler) }
        onDispose {
            runCatching { cameraManager.unregisterAvailabilityCallback(callback) }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importPhotoFromPicker(uri) { photoId ->
                onOpenEditor(photoId)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionRequestedOnce = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        uiState.statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    // Tactile viewfinder shutter animations
    val shutterCurtainProgress = remember { Animatable(1f) }
    val flashAlpha = remember { Animatable(0f) }
    var focusIndicatorOffset by remember { mutableStateOf<Offset?>(null) }
    var flipRotationTarget by remember { mutableFloatStateOf(0f) }
    val flipIconRotation by animateFloatAsState(
        targetValue = flipRotationTarget,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "flipRotation"
    )

    val effectiveTestingMode = BuildConfig.DEBUG && userSettings.cameraTestingModeEnabled
    val effectivePreferredCameraId = if (effectiveTestingMode) {
        userSettings.selectedTestCameraId ?: uiState.preferredCameraId
    } else {
        uiState.preferredCameraId
    }

    LaunchedEffect(hasCameraPermission, uiState.lensFacing, effectivePreferredCameraId, bindRetryTrigger) {
        if (hasCameraPermission) {
            shutterCurtainProgress.snapTo(1f)
            delay(160)
            shutterCurtainProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)
            )
        }
    }

    // Lifecycle-aware dynamic CameraX binding supporting physical phones, external webcams, and emulator laptop webcams
    DisposableEffect(
        hasCameraPermission,
        uiState.lensFacing,
        effectivePreferredCameraId,
        effectiveTestingMode,
        previewViewRef,
        bindRetryTrigger
    ) {
        val previewView = previewViewRef
        if (!hasCameraPermission || previewView == null) {
            boundCamera = null
            imageCapture = null
            return@DisposableEffect onDispose { }
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var providerRef: ProcessCameraProvider? = null
        var disposed = false

        val bindRunnable = Runnable {
            if (disposed) return@Runnable
            try {
                val cameraProvider = providerFuture.get()
                if (disposed) return@Runnable
                providerRef = cameraProvider

                val discoveredCameras = CameraHardwareInspector.inspectCameraXDevices(
                    cameraProvider = cameraProvider,
                    isEmulator = isEmulatorEnv
                )
                val targetCamera = CameraHardwareInspector.resolveTargetCamera(
                    available = discoveredCameras,
                    preferredCameraId = effectivePreferredCameraId,
                    preferredLensFacing = uiState.lensFacing,
                    testingModeEnabled = effectiveTestingMode
                )

                if (targetCamera == null) {
                    cameraProvider.unbindAll()
                    boundCamera = null
                    imageCapture = null
                    viewModel.updateDiscoveredCameras(emptyList(), null)
                    viewModel.setCameraError(
                        CameraHardwareInspector.buildNoCameraErrorMessage(
                            isEmulator = isEmulatorEnv,
                            isDebug = BuildConfig.DEBUG
                        )
                    )
                    return@Runnable
                }

                val displayManager = context.getSystemService(DisplayManager::class.java)
                val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                    ?: Surface.ROTATION_0

                val finalSelector = CameraHardwareInspector.buildCameraSelectorForId(targetCamera.cameraId)
                val initialFlashMode = if (uiState.flashEnabled && targetCamera.hasFlashUnit) {
                    ImageCapture.FLASH_MODE_ON
                } else {
                    ImageCapture.FLASH_MODE_OFF
                }

                // Attempt full-quality binding first; gracefully fall back to flexible emulator-safe use cases if the virtual/USB webcam rejects strict resolutions
                val (camera, capture) = try {
                    val previewResolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 960),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val preview = Preview.Builder()
                        .setResolutionSelector(previewResolutionSelector)
                        .setTargetRotation(rotation)
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }

                    val captureResolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .build()

                    val highQualityCapture = ImageCapture.Builder()
                        .setResolutionSelector(captureResolutionSelector)
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setTargetRotation(rotation)
                        .setFlashMode(initialFlashMode)
                        .build()

                    cameraProvider.unbindAll()
                    val bound = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        finalSelector,
                        preview,
                        highQualityCapture
                    )
                    bound to highQualityCapture
                } catch (_: IllegalArgumentException) {
                    val compatPreview = Preview.Builder()
                        .setTargetRotation(rotation)
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }

                    val compatCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setTargetRotation(rotation)
                        .setFlashMode(initialFlashMode)
                        .build()

                    cameraProvider.unbindAll()
                    val bound = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        finalSelector,
                        compatPreview,
                        compatCapture
                    )
                    bound to compatCapture
                }

                boundCamera = camera
                imageCapture = capture

                val zoomState = camera.cameraInfo.zoomState.value
                val minZ = (zoomState?.minZoomRatio ?: targetCamera.minZoomRatio).coerceAtLeast(0.5f)
                val maxZ = (zoomState?.maxZoomRatio ?: targetCamera.maxZoomRatio).coerceAtLeast(minZ).coerceAtMost(8f)
                val curZ = (zoomState?.zoomRatio ?: 1f).coerceIn(minZ, maxZ)

                val exposureState = camera.cameraInfo.exposureState
                val supportsEv = exposureState.isExposureCompensationSupported
                val boundDescriptor = targetCamera.copy(
                    hasFlashUnit = camera.cameraInfo.hasFlashUnit(),
                    supportsZoom = (maxZ - minZ) > 0.05f,
                    minZoomRatio = minZ,
                    maxZoomRatio = maxZ,
                    supportsExposure = supportsEv
                )

                viewModel.updateDiscoveredCameras(discoveredCameras, boundDescriptor)
                viewModel.setCameraError(null)
                viewModel.updateZoomBounds(minZoom = minZ, maxZoom = maxZ, currentZoom = curZ)

                if (supportsEv) {
                    val range = exposureState.exposureCompensationRange
                    val step = exposureState.exposureCompensationStep.toFloat()
                    viewModel.updateExposureBounds(range.lower, range.upper, step)
                } else {
                    viewModel.updateExposureBounds(0, 0, 0.5f)
                }
            } catch (e: Exception) {
                if (!disposed) {
                    boundCamera = null
                    imageCapture = null
                    viewModel.setCameraError(
                        e.localizedMessage ?: CameraHardwareInspector.buildNoCameraErrorMessage(
                            isEmulator = isEmulatorEnv,
                            isDebug = BuildConfig.DEBUG
                        )
                    )
                }
            }
        }

        providerFuture.addListener(bindRunnable, executor)

        onDispose {
            disposed = true
            boundCamera = null
            imageCapture = null
            try {
                providerRef?.unbindAll()
            } catch (_: Exception) {
                // Safe teardown on backgrounding or camera switch
            }
        }
    }

    LaunchedEffect(uiState.flashEnabled, uiState.hasHardwareFlash, imageCapture) {
        imageCapture?.flashMode = if (uiState.flashEnabled && uiState.hasHardwareFlash) {
            ImageCapture.FLASH_MODE_ON
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

    LaunchedEffect(uiState.zoomRatio, uiState.supportsZoom, boundCamera) {
        if (uiState.supportsZoom) {
            runCatching { boundCamera?.cameraControl?.setZoomRatio(uiState.zoomRatio) }
        }
    }

    LaunchedEffect(uiState.exposureIndex, uiState.supportsExposureCompensation, boundCamera) {
        if (uiState.supportsExposureCompensation) {
            runCatching { boundCamera?.cameraControl?.setExposureCompensationIndex(uiState.exposureIndex) }
        }
    }

    fun executeCaptureNow() {
        val capture = imageCapture ?: return
        if (!viewModel.tryStartShutterCapture()) return

        // Use screen-flash simulation whenever flash is ON and the active camera has no LED flash unit (front camera or laptop webcam)
        val useScreenFlashSimulation = uiState.flashEnabled && !uiState.hasHardwareFlash
        val mirrorSelfie = uiState.supportsSelfieMirror && userSettings.mirrorFrontCamera

        val outFile: File = try {
            viewModel.createCaptureOutputFile()
        } catch (e: Exception) {
            viewModel.onCaptureFailed("Storage error: ${e.localizedMessage ?: "cannot save photo"}")
            return
        }

        scope.launch {
            try {
                if (useScreenFlashSimulation) {
                    screenFlashActive = true
                    delay(180)
                }

                viewModel.soundAndHaptics.playShutter()

                launch {
                    flashAlpha.snapTo(0.88f)
                    flashAlpha.animateTo(0f, animationSpec = tween(240))
                }
                launch {
                    shutterCurtainProgress.animateTo(0.82f, animationSpec = tween(75))
                    shutterCurtainProgress.animateTo(0f, animationSpec = tween(200))
                }

                val displayManager = context.getSystemService(DisplayManager::class.java)
                capture.targetRotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                    ?: Surface.ROTATION_0

                val metadata = ImageCapture.Metadata().apply {
                    isReversedHorizontal = mirrorSelfie
                }
                val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile)
                    .setMetadata(metadata)
                    .build()

                capture.takePicture(
                    outputOptions,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            screenFlashActive = false
                            viewModel.onRealCaptureSaved(outFile)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            screenFlashActive = false
                            outFile.delete()
                            viewModel.onCaptureFailed(
                                "Capture failed: ${exception.localizedMessage ?: "please try again"}"
                            )
                        }
                    }
                )
            } catch (ce: CancellationException) {
                screenFlashActive = false
                outFile.delete()
                throw ce
            } catch (e: Exception) {
                screenFlashActive = false
                outFile.delete()
                viewModel.onCaptureFailed(
                    "Capture failed: ${e.localizedMessage ?: "please try again"}"
                )
            }
        }
    }

    fun triggerCapture() {
        if (imageCapture == null) return
        if (uiState.isTimerCountingDown) {
            countdownJob?.cancel()
            countdownJob = null
            viewModel.updateTimerCountdown(0)
            return
        }
        val timerSeconds = uiState.timerDuration.seconds
        if (timerSeconds <= 0) {
            executeCaptureNow()
            return
        }
        countdownJob?.cancel()
        countdownJob = scope.launch {
            for (remaining in timerSeconds downTo 1) {
                viewModel.updateTimerCountdown(remaining)
                viewModel.soundAndHaptics.playButtonTap()
                delay(1000L)
            }
            viewModel.updateTimerCountdown(0)
            executeCaptureNow()
        }
    }

    // Dynamic DisplayCutout metrics for the current screen size & cutout shape
    val cutoutMetrics = rememberCameraCutoutMetrics(
        containerWidthPx = rootContainerSize.width,
        containerHeightPx = rootContainerSize.height
    )
    val topClearanceDp = with(density) { cutoutMetrics.topClearancePx.toDp() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { rootContainerSize = it }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
    ) {
        // Main Camera Chrome positioned cleanly below the Dynamic Island cutout bar
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.Center)
                .padding(top = topClearanceDp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top vintage instant camera control bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SnaporaWordmark(fontSizeSp = 19f)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = { viewModel.cycleTimerDuration() },
                        modifier = Modifier.testTag("camera_timer_button")
                    ) {
                        Icon(
                            imageVector = when (uiState.timerDuration) {
                                CameraTimerDuration.OFF -> Icons.Default.Timer
                                CameraTimerDuration.THREE_SECONDS -> Icons.Default.Timer3
                                CameraTimerDuration.TEN_SECONDS -> Icons.Default.Timer10
                            },
                            contentDescription = stringResource(R.string.camera_timer_cd),
                            tint = if (uiState.timerDuration != CameraTimerDuration.OFF) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = { viewModel.toggleFlash() },
                        modifier = Modifier.testTag("camera_flash_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.flashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = stringResource(R.string.camera_flash_cd),
                            tint = if (uiState.flashEnabled) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = { viewModel.toggleSound() },
                        modifier = Modifier.testTag("camera_sound_button")
                    ) {
                        Icon(
                            imageVector = if (userSettings.soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = stringResource(R.string.camera_sound_cd),
                            tint = if (userSettings.soundEnabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            viewModel.soundAndHaptics.playButtonTap()
                            onOpenSettings()
                        },
                        modifier = Modifier.testTag("camera_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.camera_settings_cd),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Main Instant Camera Viewfinder Chassis
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = CameraChassisDark,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VintageLedIndicator(
                                active = hasCameraPermission && uiState.cameraUnavailableError == null,
                                activeColor = if (uiState.isCapturing) MustardGold else TerracottaCoral
                            )
                            Text(
                                text = "${uiState.selectedFormat.shortLabel.uppercase(Locale.US)} • ${uiState.selectedFilter.shortName.uppercase(Locale.US)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = Color(0xFFE7DDD1)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.supportsSelfieMirror) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (userSettings.mirrorFrontCamera) TerracottaCoral.copy(alpha = 0.28f)
                                            else Color.White.copy(alpha = 0.08f)
                                        )
                                        .clickable { viewModel.toggleMirrorFrontCamera() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("camera_mirror_toggle"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Flip,
                                            contentDescription = "Mirror front camera selfie",
                                            tint = if (userSettings.mirrorFrontCamera) MustardGold else Color(0xFFB5AA9E),
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = if (userSettings.mirrorFrontCamera) "MIRROR" else "TRUE",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 9.sp,
                                            color = if (userSettings.mirrorFrontCamera) MustardGold else Color(0xFFB5AA9E)
                                        )
                                    }
                                }
                            }
                            if (uiState.supportsExposureCompensation) {
                                val evValue = uiState.exposureIndex * uiState.exposureStepEv
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .clickable {
                                            val step = if (uiState.exposureIndex >= uiState.maxExposureIndex) {
                                                uiState.minExposureIndex - uiState.exposureIndex
                                            } else 2
                                            viewModel.adjustExposureStep(step)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("camera_ev_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Exposure,
                                            contentDescription = "Adjust camera exposure",
                                            tint = MustardGold,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "%+.1f", evValue),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 9.sp,
                                            color = MustardGold
                                        )
                                    }
                                }
                            }
                            if (uiState.supportsZoom) {
                                Text(
                                    text = String.format(Locale.US, "%.1fx", uiState.zoomRatio),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = MustardGold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(CameraSlotDark),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            !hasCameraPermission -> {
                                CameraPermissionCard(
                                    permissionRequestedOnce = permissionRequestedOnce,
                                    onRequestPermission = {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    },
                                    onOpenAppSettings = {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        )
                                        runCatching { context.startActivity(intent) }
                                    },
                                    onImportPhoto = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                            }

                            uiState.cameraUnavailableError != null -> {
                                CameraUnavailableCard(
                                    errorMessage = uiState.cameraUnavailableError ?: "",
                                    onRetry = {
                                        viewModel.setCameraError(null)
                                        bindRetryTrigger++
                                    },
                                    onImportPhoto = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                            }

                            else -> {
                                val previewAspect = when (uiState.selectedFormat) {
                                    PhotoFormat.CLASSIC_POLAROID,
                                    PhotoFormat.SQUARE_INSTANT -> 1f
                                    PhotoFormat.MINI_POLAROID,
                                    PhotoFormat.STANDARD_PHOTO -> 0.75f
                                    PhotoFormat.VERTICAL_STRIP -> 0.62f
                                }
                                val maxW = maxWidth
                                val maxH = maxHeight
                                val frameModifier = if (maxW / maxH > previewAspect) {
                                    Modifier
                                        .fillMaxHeight()
                                        .aspectRatio(previewAspect)
                                } else {
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(previewAspect)
                                }

                                Box(
                                    modifier = frameModifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .pointerInput(boundCamera, uiState.supportsZoom) {
                                            if (!uiState.supportsZoom) return@pointerInput
                                            detectTransformGestures { _, _, zoomChange, _ ->
                                                if (zoomChange != 1f) {
                                                    viewModel.scaleZoomBy(zoomChange)
                                                }
                                            }
                                        }
                                        .pointerInput(boundCamera, previewViewRef, uiState.supportsTapToFocus) {
                                            detectTapGestures { tapOffset ->
                                                if (!uiState.supportsTapToFocus) return@detectTapGestures
                                                val pv = previewViewRef ?: return@detectTapGestures
                                                val cam = boundCamera ?: return@detectTapGestures
                                                val point = pv.meteringPointFactory.createPoint(
                                                    tapOffset.x,
                                                    tapOffset.y
                                                )
                                                val action = FocusMeteringAction.Builder(point)
                                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                                    .build()
                                                if (!cam.cameraInfo.isFocusMeteringSupported(action)) {
                                                    return@detectTapGestures
                                                }
                                                focusIndicatorOffset = tapOffset
                                                runCatching { cam.cameraControl.startFocusAndMetering(action) }
                                                scope.launch {
                                                    delay(900)
                                                    focusIndicatorOffset = null
                                                }
                                            }
                                        }
                                ) {
                                    // Unmirrored ("TRUE") front-camera preview uses TextureView (COMPATIBLE) so horizontal flip transforms cleanly on all GPUs;
                                    // default mirrored selfies and rear camera use zero-copy SurfaceView (PERFORMANCE) on physical devices.
                                    val unmirrorFrontPreview = uiState.isFrontCamera && !userSettings.mirrorFrontCamera
                                    val useCompatibleMode = isEmulatorEnv || unmirrorFrontPreview
                                    key(useCompatibleMode) {
                                        AndroidView(
                                            factory = { ctx ->
                                                PreviewView(ctx).apply {
                                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                                    implementationMode = if (useCompatibleMode) {
                                                        PreviewView.ImplementationMode.COMPATIBLE
                                                    } else {
                                                        PreviewView.ImplementationMode.PERFORMANCE
                                                    }
                                                    scaleX = if (unmirrorFrontPreview) -1f else 1f
                                                    previewViewRef = this
                                                }
                                            },
                                            update = { pv ->
                                                pv.scaleX = if (unmirrorFrontPreview) -1f else 1f
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }

                                    ViewfinderReticleOverlay(
                                        focusOffset = focusIndicatorOffset,
                                        isStrip = uiState.selectedFormat.isStrip
                                    )

                                    // Development-only indicator when an emulator/external laptop webcam is active
                                    if (BuildConfig.DEBUG && uiState.isUsingEmulatorWebcam) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .padding(top = 10.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.Black.copy(alpha = 0.68f))
                                                .border(
                                                    width = 0.75.dp,
                                                    color = MustardGold.copy(alpha = 0.75f),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                                .testTag("emulator_webcam_indicator")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Videocam,
                                                contentDescription = null,
                                                tint = MustardGold,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.camera_emulator_webcam_badge),
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MustardGold
                                            )
                                        }
                                    }

                                    // Self-timer live countdown overlay
                                    if (uiState.isTimerCountingDown) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.28f))
                                                .testTag("camera_timer_countdown_overlay"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = uiState.timerCountdownSeconds.toString(),
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 72.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = PaperIvory
                                            )
                                        }
                                    }

                                    if (shutterCurtainProgress.value > 0.01f) {
                                        val p = shutterCurtainProgress.value
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val bladeHeight = (size.height / 2f) * p
                                            drawRect(
                                                color = Color(0xFF171412),
                                                topLeft = Offset.Zero,
                                                size = androidx.compose.ui.geometry.Size(size.width, bladeHeight)
                                            )
                                            drawRect(
                                                color = Color(0xFF171412),
                                                topLeft = Offset(0f, size.height - bladeHeight),
                                                size = androidx.compose.ui.geometry.Size(size.width, bladeHeight)
                                            )
                                        }
                                    }

                                    if (flashAlpha.value > 0.01f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(PaperIvory.copy(alpha = flashAlpha.value))
                                        )
                                    }
                                }

                                if (uiState.supportsZoom) {
                                    ZoomControlBar(
                                        currentZoom = uiState.zoomRatio,
                                        minZoom = uiState.minZoomRatio,
                                        maxZoom = uiState.maxZoomRatio,
                                        onZoomSelected = { z ->
                                            viewModel.soundAndHaptics.playButtonTap()
                                            viewModel.setZoomRatio(z)
                                        },
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val quickFilters = remember { FilmFilter.entries.take(7) }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(quickFilters, key = { it.name }) { filter ->
                            val selected = uiState.selectedFilter == filter
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) TerracottaCoral
                                        else Color.White.copy(alpha = 0.09f)
                                    )
                                    .clickable { viewModel.selectFilter(filter) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("camera_filter_${filter.name.lowercase(Locale.US)}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = filter.shortName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Color.White else Color(0xFFDCD3C8)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(CameraSlotDark)
                            .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Photo Format Selector Strip
            val formats = remember { PhotoFormat.entries }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(formats, key = { it.name }) { format ->
                    val selected = uiState.selectedFormat == format
                    Surface(
                        onClick = { viewModel.selectFormat(format) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) EspressoCharcoal else MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (selected) EspressoCharcoal else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.testTag("format_chip_${format.name.lowercase(Locale.US)}")
                    ) {
                        Text(
                            text = format.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) PaperIvory else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom Tactile Shutter Deck
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = {
                            viewModel.soundAndHaptics.playButtonTap()
                            onOpenGallery()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = PaperIvory,
                        shadowElevation = 4.dp,
                        border = androidx.compose.foundation.BorderStroke(
                            2.dp,
                            MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("camera_gallery_button")
                    ) {
                        val latestThumbPath = latestPhoto?.renderedPath
                        if (!latestThumbPath.isNullOrBlank()) {
                            val thumbRequest = remember(latestThumbPath, latestPhoto?.updatedAt) {
                                ImageRequest.Builder(context)
                                    .data(File(latestThumbPath))
                                    .size(160)
                                    .allowRgb565(true)
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = thumbRequest,
                                contentDescription = stringResource(R.string.camera_gallery_cd),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = stringResource(R.string.camera_gallery_cd),
                                    tint = EspressoCharcoal,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            viewModel.soundAndHaptics.playButtonTap()
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("camera_import_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = stringResource(R.string.camera_import_photo),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                ShutterButton(
                    enabled = hasCameraPermission &&
                        uiState.cameraUnavailableError == null &&
                        !uiState.isCapturing &&
                        !islandSession.isBusyWithCapture &&
                        !islandSession.isPrintOverlayActive,
                    isCapturing = uiState.isCapturing || islandSession.stage == DynamicIslandStage.CAPTURING,
                    onClick = { triggerCapture() },
                    modifier = Modifier.testTag("camera_shutter_button")
                )

                val switchEnabled = uiState.canSwitchCameras || uiState.availableCameras.isEmpty()
                Surface(
                    onClick = {
                        flipRotationTarget += 180f
                        viewModel.flipCamera()
                    },
                    enabled = switchEnabled,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(
                        alpha = if (switchEnabled) 1f else 0.45f
                    ),
                    shadowElevation = if (switchEnabled) 3.dp else 0.dp,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = if (switchEnabled) 1f else 0.45f)
                    ),
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("camera_flip_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Default.Cameraswitch,
                            contentDescription = stringResource(R.string.camera_flip_cd),
                            tint = MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (switchEnabled) 1f else 0.45f
                            ),
                            modifier = Modifier
                                .size(26.dp)
                                .rotate(flipIconRotation)
                        )
                    }
                }
            }
        }

        // Front-camera full-screen warm flash illumination when taking a flash selfie
        if (screenFlashActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFFBF2).copy(alpha = 0.94f))
                    .testTag("front_screen_flash_overlay")
            )
        }

        // SIGNATURE OVERLAY: Dynamic Island Camera Cutout Capsule & Physical Polaroid Ejection Layer
        DynamicIslandPolaroidOverlay(
            metrics = cutoutMetrics,
            session = islandSession,
            cameraReady = hasCameraPermission && uiState.cameraUnavailableError == null,
            isPaused = isLifecyclePaused,
            performanceConfig = performanceConfig,
            onEjectionFinished = { viewModel.onEjectionAnimationCompleted() },
            onSkipDevelopment = { viewModel.skipDevelopment() },
            onCaptionChanged = { viewModel.updateIslandCaption(it) },
            onSave = { viewModel.saveAndDismissPrint() },
            onEdit = { viewModel.saveAndOpenEditor(onOpenEditor) },
            onShare = {
                viewModel.saveAndSharePrint { shareIntent ->
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Share Snapora Print"))
                    }
                }
            },
            onRetake = { viewModel.retakePrint() },
            modifier = Modifier.fillMaxSize()
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        )
    }
}

@Composable
private fun ShutterButton(
    enabled: Boolean,
    isCapturing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "shutterScale"
    )

    Box(
        modifier = modifier
            .size(80.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(PaperIvory)
            .border(3.dp, EspressoCharcoal, CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClickLabel = stringResource(R.string.camera_shutter_cd),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .clip(CircleShape)
                .background(
                    if (enabled) TerracottaCoral else TerracottaCoral.copy(alpha = 0.45f)
                )
                .border(2.dp, Color.White.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (isCapturing) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
private fun ZoomControlBar(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onZoomSelected: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val stops = remember(minZoom, maxZoom) {
        buildList {
            if (minZoom <= 0.7f) add(0.6f)
            add(1f)
            if (maxZoom >= 2f) add(2f)
            if (maxZoom >= 3f) add(3f)
        }
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.48f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        stops.forEach { stop ->
            val isActive = kotlin.math.abs(currentZoom - stop) < 0.25f
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(if (isActive) TerracottaCoral else Color.Transparent)
                    .clickable { onZoomSelected(stop) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (stop == 1f) "1x" else if (stop < 1f) ".6x" else "${stop.toInt()}x",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun ViewfinderReticleOverlay(
    focusOffset: Offset?,
    isStrip: Boolean
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val corner = size.minDimension * 0.08f
        val pad = 16.dp.toPx()
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        val guideColor = Color.White.copy(alpha = 0.55f)

        drawLine(guideColor, Offset(pad, pad), Offset(pad + corner, pad), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(pad, pad), Offset(pad, pad + corner), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(size.width - pad, pad), Offset(size.width - pad - corner, pad), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(size.width - pad, pad), Offset(size.width - pad, pad + corner), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(pad, size.height - pad), Offset(pad + corner, size.height - pad), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(pad, size.height - pad), Offset(pad, size.height - pad - corner), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - corner, size.height - pad), strokeWidth = stroke.width)
        drawLine(guideColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - corner), strokeWidth = stroke.width)

        if (isStrip) {
            val lineColor = Color.White.copy(alpha = 0.25f)
            drawLine(lineColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), strokeWidth = 1.dp.toPx())
            drawLine(lineColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), strokeWidth = 1.dp.toPx())
        }

        focusOffset?.let { center ->
            val r = 24.dp.toPx()
            drawCircle(
                color = MustardGold,
                radius = r,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

@Composable
private fun CameraPermissionCard(
    permissionRequestedOnce: Boolean,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onImportPhoto: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.CameraAlt,
            contentDescription = null,
            tint = MustardGold,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.camera_permission_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PaperIvory,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.camera_permission_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFCFC6BB),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onRequestPermission,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("grant_camera_permission_button")
        ) {
            Text(stringResource(R.string.camera_permission_grant), color = Color.White)
        }
        if (permissionRequestedOnce) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenAppSettings,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.camera_permission_settings), color = PaperIvory)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onImportPhoto,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AddPhotoAlternate,
                contentDescription = null,
                tint = MustardGold,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.camera_import_photo), color = PaperIvory)
        }
    }
}

@Composable
private fun CameraUnavailableCard(
    errorMessage: String,
    onRetry: () -> Unit,
    onImportPhoto: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.CameraAlt,
            contentDescription = null,
            tint = TerracottaCoral,
            modifier = Modifier.size(44.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.camera_unavailable_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PaperIvory,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.camera_unavailable_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFCFC6BB),
            textAlign = TextAlign.Center
        )
        if (errorMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9F9488),
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = onRetry,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Retry Camera", color = Color.White)
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onImportPhoto,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(stringResource(R.string.camera_import_photo), color = PaperIvory)
        }
    }
}
