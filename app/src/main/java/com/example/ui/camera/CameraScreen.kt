package com.example.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Size
import android.view.Display
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import com.example.imaging.ImageOrientationNormalizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.camera.CameraEngineState
import com.example.camera.CameraFlashMode
import com.example.camera.CameraHardwareInspector
import com.example.camera.FlashCaptureDiagnostics
import com.example.camera.LensVerificationState
import com.example.camera.LiveFilterCameraView
import com.example.camera.NativeCamera2Callbacks
import com.example.camera.NativeCamera2Engine
import com.example.camera.PhysicalCameraLens
import com.example.camera.TapFocusStatus
import com.example.camera.TapFocusTelemetry
import com.example.camera.UniversalCameraDiscoveryEngine
import com.example.imaging.AnalogGradingEngine
import com.example.imaging.PresetThumbnailCache
import com.example.performance.EffectivePerformanceProfile
import com.example.preset.ColorGradingParams
import com.example.preset.PresetRegistry
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.material3.ripple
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.data.model.PhotoFormat
import com.example.sensors.ShakeDetector
import com.example.ui.components.DiscardTripleShotDialog
import com.example.ui.components.OpticalLensSelectorBar
import com.example.ui.components.PresetBrowserBottomSheet
import com.example.ui.components.ProManualControlsBar
import com.example.ui.components.SnaporaWordmark
import com.example.ui.components.StandardAspectRatioSelector
import com.example.ui.components.StripCaptureModePillSelector
import com.example.ui.components.TripleShotBoothHud
import com.example.ui.components.VintageLedIndicator
import com.example.ui.system.ImmersiveFullscreenController
import com.example.ui.system.RestoreImmersiveFullscreenEffect
import com.example.ui.system.findActivity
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

import androidx.compose.runtime.rememberUpdatedState
import com.example.camera.CameraHardwareKeyTarget
import com.example.camera.HybridZoomEngine
import com.example.camera.VolumeButtonShutterController

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    presetThumbnailCache: PresetThumbnailCache,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEditor: (photoId: Long) -> Unit,
    volumeButtonController: VolumeButtonShutterController? = null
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

    // Native Hardware Camera2 Engine + GPU live-shader handles (CameraX kept strictly as GL fallback)
    val nativeCameraEngine = remember(context) { NativeCamera2Engine(context) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var liveFilterViewRef by remember { mutableStateOf<LiveFilterCameraView?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var fallbackToPreviewView by remember { mutableStateOf(false) }
    var isLiveAgslActive by remember {
        mutableStateOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
    }
    var bindRetryTrigger by remember { mutableIntStateOf(0) }
    var screenFlashActive by remember { mutableStateOf(false) }
    var savedWindowBrightness by remember { mutableStateOf<Float?>(null) }

    // Safely maximize Activity window brightness ONLY while front screen-flash is active
    // and immediately restore the user's previous window brightness afterward (never touching Settings.System).
    LaunchedEffect(screenFlashActive) {
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        val lp = window.attributes
        if (screenFlashActive) {
            if (savedWindowBrightness == null) {
                savedWindowBrightness = lp.screenBrightness
            }
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                window.attributes = lp
            }
        } else if (savedWindowBrightness != null) {
            lp.screenBrightness = savedWindowBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
            savedWindowBrightness = null
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val prev = savedWindowBrightness
            if (prev != null) {
                context.findActivity()?.window?.let { window ->
                    val lp = window.attributes
                    lp.screenBrightness = prev
                    window.attributes = lp
                }
                savedWindowBrightness = null
            }
        }
    }
    var showPresetBrowser by remember { mutableStateOf(false) }
    val presetCarouselState = remember { PresetCarouselAutoHideState(initialExpanded = false) }
    val carouselListState = rememberLazyListState()
    var showPresetBadgeOverlay by remember { mutableStateOf(false) }
    var presetBadgeInitialized by remember { mutableStateOf(false) }
    var viewfinderSizePx by remember { mutableStateOf(IntSize.Zero) }
    var displayRotation by remember {
        mutableIntStateOf(
            context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                ?: Surface.ROTATION_0
        )
    }

    DisposableEffect(nativeCameraEngine) {
        onDispose {
            nativeCameraEngine.release()
        }
    }

    // Foldable & orientation-safe live display rotation tracking via DisplayManager (unregistered in background)
    DisposableEffect(context, isLifecyclePaused) {
        if (isLifecyclePaused) {
            return@DisposableEffect onDispose { }
        }
        val displayManager = context.getSystemService(DisplayManager::class.java)
        if (displayManager == null) return@DisposableEffect onDispose { }
        val currentRot = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        if (currentRot != displayRotation) {
            displayRotation = currentRot
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    val rot = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
                    if (rot != displayRotation) {
                        displayRotation = rot
                    }
                }
            }
        }
        displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose {
            displayManager.unregisterDisplayListener(listener)
        }
    }

    // Push live preset grading directly to the OpenGL ES shader with zero CameraX rebinding
    LaunchedEffect(uiState.selectedPresetId, liveFilterViewRef) {
        liveFilterViewRef?.updateGrading(uiState.selectedPreset.grading)
        if (presetBadgeInitialized) {
            // Reset inactivity timer only if carousel is already expanded (never auto-expands)
            presetCarouselState.recordUserInteraction()
            showPresetBadgeOverlay = true
            delay(1150)
            showPresetBadgeOverlay = false
        } else {
            presetBadgeInitialized = true
        }
    }

    // Intercept system back button to cancel timer countdown, dismiss ejected Polaroid, collapse expanded preset carousel, or prompt on unfinished Triple Shot
    BackHandler(
        enabled = islandSession.isPrintOverlayActive ||
            uiState.isTimerCountingDown ||
            presetCarouselState.isExpanded ||
            uiState.hasUnfinishedTripleShot
    ) {
        if (uiState.isTimerCountingDown) {
            countdownJob?.cancel()
            countdownJob = null
            viewModel.updateTimerCountdown(0)
        } else if (islandSession.isPrintOverlayActive && !islandSession.isSavingAction) {
            viewModel.retakePrint()
        } else if (presetCarouselState.isExpanded) {
            presetCarouselState.collapse()
        } else if (uiState.hasUnfinishedTripleShot) {
            viewModel.requestCancelTripleShot()
        }
    }

    // Lifecycle-aware Dynamic Island activation, GLSurfaceView pause/resume, and permission checks
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isLifecyclePaused = false
                    context.findActivity()?.window?.let {
                        ImmersiveFullscreenController.applyImmersiveMode(it)
                    }
                    liveFilterViewRef?.onResume()
                    val grantedNow = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (grantedNow != hasCameraPermission) {
                        hasCameraPermission = grantedNow
                        if (!grantedNow) {
                            countdownJob?.cancel()
                            countdownJob = null
                            nativeCameraEngine.closeCamera()
                            boundCamera = null
                            imageCapture = null
                            viewModel.clearActiveCameraState()
                        }
                    }
                    viewModel.onCameraScreenResumed()
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isLifecyclePaused = true
                    // Aggressively release flash, stop preview, finish any post-exposure save safely, and quit Camera2 thread
                    nativeCameraEngine.suspendForBackground()
                    liveFilterViewRef?.onPause()
                    screenFlashActive = false
                    savedWindowBrightness?.let { prev ->
                        context.findActivity()?.window?.let { window ->
                            val lp = window.attributes
                            lp.screenBrightness = prev
                            window.attributes = lp
                        }
                        savedWindowBrightness = null
                    }
                    countdownJob?.cancel()
                    countdownJob = null
                    presetCarouselState.onBackgrounded()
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

    // Track physical device orientation (0/90/180/270 CW) via OrientationEventListener with hysteresis
    // so landscape and reverse-portrait photos remain upright even when portrait orientation lock is on.
    var physicalDeviceOrientationDegrees by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(context, isLifecyclePaused) {
        if (isLifecyclePaused) {
            // Reset stale orientation when backgrounded/locked so the first capture after resume
            // falls back to live DisplayManager rotation until fresh accelerometer data arrives.
            physicalDeviceOrientationDegrees = null
            return@DisposableEffect onDispose { }
        }
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val baseline = physicalDeviceOrientationDegrees
                    ?: ImageOrientationNormalizer.surfaceRotationToDeviceCwDegrees(displayRotation)
                val quantized = ImageOrientationNormalizer.quantizeDeviceOrientationDegrees(
                    rawDegrees = orientation,
                    previousQuantized = baseline
                )
                if (physicalDeviceOrientationDegrees != quantized) {
                    physicalDeviceOrientationDegrees = quantized
                }
            }
        }
        if (listener.canDetectOrientation()) {
            listener.enable()
        }
        onDispose {
            listener.disable()
        }
    }

    DisposableEffect(liveFilterViewRef) {
        val view = liveFilterViewRef
        onDispose {
            view?.releaseResources()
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

    // Listen for external / emulator webcam hotplug connection/reconnection ONLY in foreground after permission is granted
    DisposableEffect(hasCameraPermission, isLifecyclePaused) {
        if (!hasCameraPermission || isLifecyclePaused) {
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
                val knownIds = state.hardwareProfile?.accessibleCameraIds
                    ?: state.availableCameras.map { it.cameraId }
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
    var focusIndicatorDismissJob by remember { mutableStateOf<Job?>(null) }
    var cameraXFocusRequestId by remember { mutableStateOf(0L) }
    var flipRotationTarget by remember { mutableFloatStateOf(0f) }
    val flipIconRotation by animateFloatAsState(
        targetValue = flipRotationTarget,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "flipRotation"
    )

    // Keep focus reticle visibility synchronized honestly with real Camera2 / CameraX focus status
    LaunchedEffect(uiState.tapFocusTelemetry.requestId, uiState.tapFocusTelemetry.status) {
        when (uiState.tapFocusTelemetry.status) {
            TapFocusStatus.IDLE -> {
                focusIndicatorDismissJob?.cancel()
                focusIndicatorOffset = null
            }
            TapFocusStatus.FOCUSING -> {
                focusIndicatorDismissJob?.cancel()
            }
            TapFocusStatus.LOCKED_SUCCESS -> {
                focusIndicatorDismissJob?.cancel()
                focusIndicatorDismissJob = scope.launch {
                    delay(1_150L)
                    focusIndicatorOffset = null
                }
            }
            TapFocusStatus.LOCKED_FAILED -> {
                focusIndicatorDismissJob?.cancel()
                focusIndicatorDismissJob = scope.launch {
                    delay(850L)
                    focusIndicatorOffset = null
                }
            }
        }
    }

    LaunchedEffect(isLifecyclePaused, uiState.activePhysicalLens?.id, uiState.lensFacing) {
        if (isLifecyclePaused || uiState.isSwitchingLens) {
            focusIndicatorDismissJob?.cancel()
            focusIndicatorOffset = null
        }
    }

    val effectiveTestingMode = BuildConfig.DEBUG && isEmulatorEnv && userSettings.cameraTestingModeEnabled
    val effectivePreferredCameraId = if (effectiveTestingMode) {
        userSettings.selectedTestCameraId ?: uiState.preferredCameraId
    } else {
        uiState.preferredCameraId
    }

    // Dynamic Runtime Hardware Discovery (zero hardcoded models, IDs, or zoom levels; re-enumerates on facing changes)
    LaunchedEffect(
        hasCameraPermission,
        bindRetryTrigger,
        uiState.lensFacing,
        effectiveTestingMode,
        userSettings.selectedTestCameraId
    ) {
        if (!hasCameraPermission) return@LaunchedEffect
        val profile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            UniversalCameraDiscoveryEngine.discoverHardwareProfile(
                context = context,
                isEmulator = isEmulatorEnv
            )
        }
        if (profile != null) {
            viewModel.onHardwareProfileDiscovered(profile)
            if (profile.allLenses.none { it.isVerifiedForSelector }) {
                viewModel.setCameraError(
                    CameraHardwareInspector.buildNoCameraErrorMessage(
                        isEmulator = isEmulatorEnv,
                        isDebug = BuildConfig.DEBUG
                    )
                )
            }
        } else {
            viewModel.setCameraError(
                CameraHardwareInspector.buildNoCameraErrorMessage(
                    isEmulator = isEmulatorEnv,
                    isDebug = BuildConfig.DEBUG
                )
            )
        }
    }

    LaunchedEffect(hasCameraPermission, uiState.lensFacing, bindRetryTrigger) {
        if (hasCameraPermission) {
            shutterCurtainProgress.snapTo(1f)
            delay(140)
            shutterCurtainProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
            )
        }
    }

    // PRIMARY ENGINE: Native Camera2 Multi-Camera & Physical Lens Switching bound directly to OpenGL ES viewfinder.
    // Intentionally NOT keyed on selectedPresetId so film presets stay active seamlessly across lens switches.
    val activeLens = uiState.activePhysicalLens
    DisposableEffect(
        hasCameraPermission,
        activeLens?.id,
        uiState.manualControls.captureRawDng,
        uiState.manualControls.preferHeif,
        liveFilterViewRef,
        fallbackToPreviewView,
        isLifecyclePaused,
        displayRotation,
        bindRetryTrigger,
        performanceConfig.effectiveProfile
    ) {
        val glView = liveFilterViewRef
        if (!hasCameraPermission || fallbackToPreviewView || isLifecyclePaused || glView == null || activeLens == null) {
            if (!hasCameraPermission) {
                nativeCameraEngine.closeCamera()
            } else if (isLifecyclePaused) {
                nativeCameraEngine.suspendForBackground()
            }
            return@DisposableEffect onDispose { }
        }

        nativeCameraEngine.openLens(
            lens = activeLens,
            liveView = glView,
            displayRotation = displayRotation,
            performanceProfile = performanceConfig.effectiveProfile,
            manualControls = uiState.manualControls,
            flashMode = uiState.flashMode,
            zoomMode = uiState.zoomMode,
            requestedOverallZoom = uiState.zoomRatio,
            sensorRelativeZoom = uiState.sensorRelativeZoom,
            useLogicalZoom = uiState.useLogicalZoom,
            zoomSelectionReason = uiState.zoomSelectionReason,
            callbacks = object : NativeCamera2Callbacks {
                override fun onLensOpening(lens: PhysicalCameraLens) {
                    viewModel.onLensOpening(lens)
                }

                override fun onLensReady(lens: PhysicalCameraLens, previewSize: Size, stillSize: Size) {
                    viewModel.onLensStreamReady(lens, stillSize)
                }

                override fun onVerificationUpdated(state: LensVerificationState) {
                    viewModel.onLensVerificationUpdated(state)
                }

                override fun onLensFallbackRestricted(lens: PhysicalCameraLens, reason: String) {
                    viewModel.onLensFallbackRestricted(lens, reason)
                }

                override fun onSessionConfigurationError(lens: PhysicalCameraLens, error: String) {
                    viewModel.onSessionConfigurationError(lens, error)
                }

                override fun onFlashDiagnosticsUpdated(diagnostics: FlashCaptureDiagnostics) {
                    viewModel.onFlashDiagnosticsUpdated(diagnostics)
                }

                override fun onEngineStateChanged(state: CameraEngineState) {
                    viewModel.onEngineStateChanged(state)
                }

                override fun onTapFocusStatusChanged(telemetry: TapFocusTelemetry) {
                    viewModel.onTapFocusStatusChanged(telemetry)
                }

                override fun onCameraError(message: String) {
                    viewModel.setCameraError(message)
                }
            }
        )

        onDispose {
            // Note: do not destroy EGL SurfaceTexture between lens switches — openLens() cleanly closes the old session first
        }
    }

    // Live-apply Pro hardware controls (EV, ISO, Shutter, MF, WB, OIS, variable optical focal length) without reopening camera
    LaunchedEffect(
        uiState.manualControls.exposureIndex,
        uiState.manualControls.manualFocusNormalized,
        uiState.manualControls.manualIso,
        uiState.manualControls.manualExposureTimeNs,
        uiState.manualControls.awbMode,
        uiState.manualControls.oisEnabled,
        uiState.manualControls.useMaxResolutionMode,
        uiState.manualControls.selectedOpticalFocalLengthMm,
        uiState.flashMode,
        fallbackToPreviewView
    ) {
        if (!fallbackToPreviewView && hasCameraPermission && activeLens != null) {
            nativeCameraEngine.updateControls(
                controls = uiState.manualControls,
                flashMode = uiState.flashMode
            )
        }
    }

    // Live-apply Smart Hybrid / Digital zoom updates on the open sensor without session teardown
    LaunchedEffect(
        uiState.zoomMode,
        uiState.zoomRatio,
        uiState.sensorRelativeZoom,
        uiState.useLogicalZoom,
        uiState.zoomSelectionReason,
        fallbackToPreviewView
    ) {
        if (!fallbackToPreviewView && hasCameraPermission && activeLens != null && !uiState.isSwitchingLens) {
            nativeCameraEngine.updateZoom(
                zoomMode = uiState.zoomMode,
                requestedOverallZoom = uiState.zoomRatio,
                sensorRelativeZoom = uiState.sensorRelativeZoom,
                useLogicalZoom = uiState.useLogicalZoom,
                selectionReason = uiState.zoomSelectionReason
            )
        }
    }

    // FALLBACK ONLY: CameraX PreviewView binding used ONLY if OpenGL ES initialization fails on an exotic GPU/emulator.
    DisposableEffect(
        hasCameraPermission,
        uiState.lensFacing,
        effectivePreferredCameraId,
        effectiveTestingMode,
        previewViewRef,
        fallbackToPreviewView,
        bindRetryTrigger
    ) {
        val activeSurfaceProvider = if (fallbackToPreviewView) {
            previewViewRef?.surfaceProvider
        } else {
            null
        }
        if (!hasCameraPermission || !fallbackToPreviewView || activeSurfaceProvider == null) {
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

                val finalSelector = CameraHardwareInspector.buildCameraSelectorForId(targetCamera.cameraId)
                val initialFlashMode = if (targetCamera.hasFlashUnit) {
                    when (uiState.flashMode) {
                        CameraFlashMode.ON -> ImageCapture.FLASH_MODE_ON
                        CameraFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                        CameraFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                    }
                } else {
                    ImageCapture.FLASH_MODE_OFF
                }

                val compatPreview = Preview.Builder()
                    .setTargetRotation(displayRotation)
                    .build()
                    .also { it.surfaceProvider = activeSurfaceProvider }

                val compatCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setTargetRotation(displayRotation)
                    .setFlashMode(initialFlashMode)
                    .build()

                cameraProvider.unbindAll()
                val bound = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    finalSelector,
                    compatPreview,
                    compatCapture
                )

                boundCamera = bound
                imageCapture = compatCapture
                viewModel.updateDiscoveredCameras(discoveredCameras, targetCamera)
                viewModel.setCameraError(null)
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
            runCatching { providerRef?.unbindAll() }
        }
    }

    LaunchedEffect(uiState.flashMode, uiState.hasHardwareFlash, imageCapture) {
        imageCapture?.flashMode = if (uiState.hasHardwareFlash) {
            when (uiState.flashMode) {
                CameraFlashMode.ON -> ImageCapture.FLASH_MODE_ON
                CameraFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                CameraFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            }
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

    LaunchedEffect(uiState.exposureIndex, uiState.supportsExposureCompensation, boundCamera) {
        if (fallbackToPreviewView && uiState.supportsExposureCompensation) {
            runCatching { boundCamera?.cameraControl?.setExposureCompensationIndex(uiState.exposureIndex) }
        }
    }

    LaunchedEffect(uiState.zoomRatio, fallbackToPreviewView, boundCamera) {
        val cam = boundCamera
        if (fallbackToPreviewView && cam != null) {
            val zState = cam.cameraInfo.zoomState.value
            val minZ = (zState?.minZoomRatio ?: 1f).coerceAtLeast(0.5f)
            val maxZ = (zState?.maxZoomRatio ?: 1f)
                .coerceAtLeast(minZ)
                .coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            val clamped = uiState.zoomRatio.coerceIn(minZ, maxZ)
            runCatching { cam.cameraControl.setZoomRatio(clamped) }
        }
    }

    fun executeCaptureNow() {
        val usingNativeEngine = !fallbackToPreviewView
        if (usingNativeEngine && uiState.activePhysicalLens == null) return
        if (!usingNativeEngine && imageCapture == null) return
        if (!viewModel.tryStartShutterCapture()) return

        // Use screen-flash simulation whenever flash is ON and the active sensor has no LED flash unit
        val useScreenFlashSimulation = uiState.flashEnabled && !uiState.hasHardwareFlash
        val mirrorSelfie = uiState.supportsSelfieMirror && userSettings.mirrorFrontCamera

        val outFile: File = try {
            viewModel.createCaptureOutputFile()
        } catch (e: Exception) {
            viewModel.onCaptureFailed("Storage error: ${e.localizedMessage ?: "cannot save photo"}")
            return
        }
        val rawFile: File? = if (
            usingNativeEngine &&
            uiState.manualControls.captureRawDng &&
            uiState.activePhysicalLens?.capabilities?.supportsRawDng == true
        ) {
            runCatching { viewModel.createRawDngOutputFile(outFile) }.getOrNull()
        } else {
            null
        }

        scope.launch {
            fun fireShutterFeedback() {
                viewModel.soundAndHaptics.playShutter()
                scope.launch {
                    flashAlpha.snapTo(0.88f)
                    flashAlpha.animateTo(0f, animationSpec = tween(240))
                }
                scope.launch {
                    shutterCurtainProgress.animateTo(0.82f, animationSpec = tween(75))
                    shutterCurtainProgress.animateTo(0f, animationSpec = tween(200))
                }
            }

            try {
                val currentRot = context.getSystemService(DisplayManager::class.java)
                    ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
                val effectiveDeviceCwDegrees = physicalDeviceOrientationDegrees
                    ?: ImageOrientationNormalizer.surfaceRotationToDeviceCwDegrees(currentRot)
                val capturedInLandscape = effectiveDeviceCwDegrees == 90 || effectiveDeviceCwDegrees == 270
                val effectiveCaptureRotation = ImageOrientationNormalizer.deviceCwDegreesToSurfaceRotation(
                    effectiveDeviceCwDegrees
                )

                if (usingNativeEngine) {
                    // NativeCamera2Engine manages capture-synchronized LED torch metering,
                    // native AE precapture, and front external-flash AE convergence directly
                    // from live Camera2 CaptureResult metadata and releases flash immediately
                    // on sensor capture completion.
                    nativeCameraEngine.captureStillPhoto(
                        outputFile = outFile,
                        rawDngFile = rawFile,
                        flashMode = uiState.flashMode,
                        mirrorHorizontal = mirrorSelfie,
                        displayRotation = currentRot,
                        deviceOrientationDegrees = physicalDeviceOrientationDegrees,
                        onShutterCapturing = { fireShutterFeedback() },
                        onScreenFlashChanged = { active -> screenFlashActive = active },
                        onSuccess = { outcome ->
                            screenFlashActive = false
                            viewModel.onRealCaptureSaved(outcome.jpegFile, capturedInLandscape)
                        },
                        onError = { errMsg ->
                            screenFlashActive = false
                            outFile.delete()
                            rawFile?.delete()
                            viewModel.onCaptureFailed(errMsg)
                        }
                    )
                } else {
                    val capture = imageCapture ?: run {
                        screenFlashActive = false
                        outFile.delete()
                        viewModel.onCaptureFailed("Camera not ready.")
                        return@launch
                    }
                    if (useScreenFlashSimulation) {
                        screenFlashActive = true
                        // Allow screen brightness ramp & CameraX AE settle before fallback capture
                        delay(300)
                    }
                    fireShutterFeedback()
                    capture.targetRotation = effectiveCaptureRotation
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
                                viewModel.onRealCaptureSaved(outFile, capturedInLandscape)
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
                }
            } catch (ce: CancellationException) {
                screenFlashActive = false
                outFile.delete()
                rawFile?.delete()
                viewModel.onCaptureFailed("Capture cancelled.")
                throw ce
            } catch (e: Exception) {
                screenFlashActive = false
                outFile.delete()
                rawFile?.delete()
                viewModel.onCaptureFailed(
                    "Capture failed: ${e.localizedMessage ?: "please try again"}"
                )
            }
        }
    }

    fun triggerCapture() {
        if (uiState.isCapturing || islandSession.isBusyWithCapture || islandSession.isPrintOverlayActive) {
            return
        }
        val ready = if (!fallbackToPreviewView) {
            uiState.activePhysicalLens != null && !uiState.isSwitchingLens
        } else {
            imageCapture != null
        }
        if (!ready) return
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

    // Bind physical Volume Up / Down hardware keys directly to the exact same shutter and zoom pipeline.
    // Keep camera interactive across brief optical lens transitions so volume keys never leak to the system volume HUD.
    val latestIsCameraInteractive by rememberUpdatedState(
        hasCameraPermission &&
            !isLifecyclePaused &&
            uiState.cameraUnavailableError == null &&
            !islandSession.isPrintOverlayActive &&
            !showPresetBrowser &&
            uiState.pendingStripDiscardAction == null &&
            ((!fallbackToPreviewView && uiState.activePhysicalLens != null) ||
                (fallbackToPreviewView && imageCapture != null))
    )
    val latestTriggerCapture by rememberUpdatedState { triggerCapture() }
    val latestStepZoom by rememberUpdatedState<(Boolean) -> Unit> { zoomIn ->
        viewModel.stepZoomByHardwareButton(zoomIn = zoomIn)
    }

    DisposableEffect(volumeButtonController) {
        val controller = volumeButtonController ?: return@DisposableEffect onDispose { }
        val target = CameraHardwareKeyTarget(
            isCameraInteractiveAndReady = { latestIsCameraInteractive },
            onTriggerShutter = { latestTriggerCapture() },
            onStepZoom = { zoomIn -> latestStepZoom(zoomIn) }
        )
        controller.registerCameraTarget(target)
        onDispose {
            controller.unregisterCameraTarget(target)
        }
    }

    // Restore immersive fullscreen cleanly after sheet dismissal, permission dialog, lens/frame switch, or rotation
    RestoreImmersiveFullscreenEffect(
        showPresetBrowser,
        hasCameraPermission,
        uiState.activePhysicalLens?.id,
        uiState.selectedFormat,
        displayRotation
    )

    // Dynamic DisplayCutout metrics for true immersive fullscreen (zero status-bar overlap & zero transient jump)
    val cutoutMetrics = rememberCameraCutoutMetrics(
        containerWidthPx = rootContainerSize.width,
        containerHeightPx = rootContainerSize.height,
        immersiveFullscreen = true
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
        // Main Camera Chrome positioned cleanly below the compact Dynamic Island cutout bar
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.Center)
                .padding(top = topClearanceDp)
                .windowInsetsPadding(
                    WindowInsets.displayCutout.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                    )
                )
                .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top vintage instant camera control bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 3.dp),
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
                            imageVector = when (uiState.flashMode) {
                                CameraFlashMode.OFF -> Icons.Default.FlashOff
                                CameraFlashMode.ON -> Icons.Default.FlashOn
                                CameraFlashMode.AUTO -> Icons.Default.FlashAuto
                            },
                            contentDescription = "${stringResource(R.string.camera_flash_cd)}: ${uiState.flashMode.label}",
                            tint = if (uiState.flashMode.isArmed) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant,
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
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { presetCarouselState.toggle() }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("camera_active_preset_readout")
                        ) {
                            VintageLedIndicator(
                                active = hasCameraPermission && uiState.cameraUnavailableError == null,
                                activeColor = if (uiState.isCapturing) MustardGold else TerracottaCoral
                            )
                            val isCameraUiLandscape = displayRotation == Surface.ROTATION_90 ||
                                displayRotation == Surface.ROTATION_270
                            val formatReadoutLabel = if (uiState.selectedFormat == PhotoFormat.STANDARD_PHOTO) {
                                "${uiState.selectedFormat.shortLabel.uppercase(Locale.US)} ${uiState.standardAspectRatio.readoutLabel(isCameraUiLandscape)}"
                            } else {
                                uiState.selectedFormat.shortLabel.uppercase(Locale.US)
                            }
                            Text(
                                text = "$formatReadoutLabel • ${uiState.selectedPreset.name.uppercase(Locale.US)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = Color(0xFFE7DDD1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = if (presetCarouselState.isExpanded) {
                                    Icons.Default.KeyboardArrowDown
                                } else {
                                    Icons.Default.KeyboardArrowUp
                                },
                                contentDescription = stringResource(
                                    if (presetCarouselState.isExpanded) {
                                        R.string.camera_film_presets_collapse_cd
                                    } else {
                                        R.string.camera_film_presets_expand_cd
                                    }
                                ),
                                tint = MustardGold,
                                modifier = Modifier.size(14.dp)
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
                            if (uiState.hasProCapabilities && !fallbackToPreviewView) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (uiState.showProControls || uiState.manualControls.hasCustomProSettings) {
                                                TerracottaCoral.copy(alpha = 0.34f)
                                            } else {
                                                Color.White.copy(alpha = 0.10f)
                                            }
                                        )
                                        .clickable { viewModel.toggleProControls() }
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                        .testTag("camera_pro_toggle"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (uiState.manualControls.captureRawDng) "PRO•RAW" else "PRO",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (uiState.showProControls || uiState.manualControls.hasCustomProSettings) {
                                            MustardGold
                                        } else {
                                            Color(0xFFE7DDD1)
                                        }
                                    )
                                }
                            }
                            uiState.activePhysicalLens?.let {
                                Text(
                                    text = uiState.currentZoomReadout,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MustardGold,
                                    modifier = Modifier
                                        .clickable { viewModel.toggleLensDisplayMode() }
                                        .padding(horizontal = 2.dp)
                                        .testTag("camera_active_lens_readout")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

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
                                val isCameraUiLandscape = displayRotation == Surface.ROTATION_90 ||
                                    displayRotation == Surface.ROTATION_270
                                val targetPreviewAspect = uiState.selectedFormat.frameConfig.resolveViewfinderAspectRatio(
                                    standardAspectRatio = uiState.standardAspectRatio,
                                    nativeSensorAspectRatio = uiState.activeNativeSensorAspectRatio,
                                    isLandscape = isCameraUiLandscape
                                )
                                val previewAspect by animateFloatAsState(
                                    targetValue = targetPreviewAspect,
                                    animationSpec = spring(
                                        dampingRatio = 0.85f,
                                        stiffness = Spring.StiffnessMediumLow
                                    ),
                                    label = "viewfinderAspectRatio"
                                )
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

                                val swipeThresholdPx = with(density) { 64.dp.toPx() }
                                val allowPinchZoom = uiState.supportsZoom
                                Box(
                                    modifier = frameModifier
                                        .onSizeChanged { viewfinderSizePx = it }
                                        .clip(RoundedCornerShape(14.dp))
                                        .pointerInput(allowPinchZoom, uiState.zoomMode, uiState.activeFacingKind) {
                                            // Adaptive Hybrid Zoom: smooth continuous pinch-to-zoom in Smart Hybrid mode
                                            // (front & rear independently), or strictly optical variable zoom in Optical Only mode.
                                            if (!allowPinchZoom) return@pointerInput
                                            detectTransformGestures { _, _, zoomChange, _ ->
                                                if (zoomChange != 1f) {
                                                    viewModel.scaleZoomBy(zoomChange)
                                                }
                                            }
                                        }
                                        .pointerInput(swipeThresholdPx) {
                                            var dragTotal = 0f
                                            detectHorizontalDragGestures(
                                                onDragStart = { dragTotal = 0f },
                                                onDragCancel = { dragTotal = 0f },
                                                onDragEnd = {
                                                    if (dragTotal <= -swipeThresholdPx) {
                                                        viewModel.stepPreset(1)
                                                    } else if (dragTotal >= swipeThresholdPx) {
                                                        viewModel.stepPreset(-1)
                                                    }
                                                    dragTotal = 0f
                                                },
                                                onHorizontalDrag = { _, dragAmount ->
                                                    dragTotal += dragAmount
                                                }
                                            )
                                        }
                                        .pointerInput(
                                            boundCamera,
                                            liveFilterViewRef,
                                            previewViewRef,
                                            fallbackToPreviewView,
                                            uiState.supportsTapToFocus,
                                            uiState.isFrontCamera,
                                            userSettings.mirrorFrontCamera,
                                            viewfinderSizePx
                                        ) {
                                            detectTapGestures { tapOffset ->
                                                if (!uiState.supportsTapToFocus) return@detectTapGestures
                                                if (uiState.isCapturing || uiState.isSwitchingLens) return@detectTapGestures
                                                val unmirrorFront = uiState.isFrontCamera && !userSettings.mirrorFrontCamera
                                                if (!fallbackToPreviewView) {
                                                    val w = viewfinderSizePx.width.coerceAtLeast(1)
                                                    val h = viewfinderSizePx.height.coerceAtLeast(1)
                                                    focusIndicatorDismissJob?.cancel()
                                                    focusIndicatorOffset = tapOffset
                                                    nativeCameraEngine.triggerTapToFocus(
                                                        tapX = tapOffset.x,
                                                        tapY = tapOffset.y,
                                                        viewWidth = w,
                                                        viewHeight = h,
                                                        isPreviewHorizontallyFlipped = unmirrorFront
                                                    )
                                                } else {
                                                    val factory = previewViewRef?.meteringPointFactory ?: return@detectTapGestures
                                                    val cam = boundCamera ?: return@detectTapGestures
                                                    val point = factory.createPoint(tapOffset.x, tapOffset.y)
                                                    val action = FocusMeteringAction.Builder(
                                                        point,
                                                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                                    )
                                                        .setAutoCancelDuration(4, TimeUnit.SECONDS)
                                                        .build()
                                                    if (!cam.cameraInfo.isFocusMeteringSupported(action)) {
                                                        return@detectTapGestures
                                                    }
                                                    val reqId = ++cameraXFocusRequestId
                                                    focusIndicatorDismissJob?.cancel()
                                                    focusIndicatorOffset = tapOffset
                                                    viewModel.onTapFocusStatusChanged(
                                                        TapFocusTelemetry(
                                                            requestId = reqId,
                                                            status = TapFocusStatus.FOCUSING
                                                        )
                                                    )
                                                    runCatching { cam.cameraControl.cancelFocusAndMetering() }
                                                    val future = runCatching {
                                                        cam.cameraControl.startFocusAndMetering(action)
                                                    }.getOrNull()
                                                    if (future != null) {
                                                        future.addListener(
                                                            {
                                                                if (reqId != cameraXFocusRequestId) return@addListener
                                                                val succeeded = runCatching { future.get().isFocusSuccessful }
                                                                    .getOrDefault(false)
                                                                viewModel.onTapFocusStatusChanged(
                                                                    TapFocusTelemetry(
                                                                        requestId = reqId,
                                                                        status = if (succeeded) {
                                                                            TapFocusStatus.LOCKED_SUCCESS
                                                                        } else {
                                                                            TapFocusStatus.LOCKED_FAILED
                                                                        }
                                                                    )
                                                                )
                                                            },
                                                            ContextCompat.getMainExecutor(context)
                                                        )
                                                    } else {
                                                        viewModel.onTapFocusStatusChanged(
                                                            TapFocusTelemetry(
                                                                requestId = reqId,
                                                                status = TapFocusStatus.LOCKED_FAILED
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                ) {
                                    // GPU-accelerated real-time film shader preview via OpenGL ES 2.0
                                    // (with automatic PreviewView fallback if GL initialization fails on exotic devices).
                                    val unmirrorFrontPreview = uiState.isFrontCamera && !userSettings.mirrorFrontCamera
                                    if (!fallbackToPreviewView) {
                                        AndroidView(
                                            factory = { ctx ->
                                                LiveFilterCameraView(ctx).apply {
                                                    onGlInitializationFailed = {
                                                        fallbackToPreviewView = true
                                                    }
                                                    onAgslAvailabilityChanged = { active ->
                                                        isLiveAgslActive = active
                                                    }
                                                    isLiveAgslActive = isAgslActive
                                                    setHorizontalFlip(unmirrorFrontPreview)
                                                    updateGrading(uiState.selectedPreset.grading, immediate = true)
                                                    liveFilterViewRef = this
                                                }
                                            },
                                            update = { glView ->
                                                isLiveAgslActive = glView.isAgslActive
                                                glView.setHorizontalFlip(unmirrorFrontPreview)
                                                glView.updateGrading(uiState.selectedPreset.grading)
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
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
                                    }

                                    if ((!isLiveAgslActive || fallbackToPreviewView) &&
                                        uiState.selectedPreset.grading.hasLightLeakMasks
                                    ) {
                                        LegacyLightLeakPreviewOverlay(
                                            grading = uiState.selectedPreset.grading,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }

                                    ViewfinderReticleOverlay(
                                        focusOffset = focusIndicatorOffset,
                                        focusStatus = uiState.tapFocusTelemetry.status,
                                        isStrip = uiState.selectedFormat.isStrip
                                    )

                                    // Floating film preset name pill shown briefly on tap or swipe
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = showPresetBadgeOverlay,
                                        enter = fadeIn(tween(150)),
                                        exit = fadeOut(tween(260)),
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = Color.Black.copy(alpha = 0.68f),
                                            border = androidx.compose.foundation.BorderStroke(
                                                0.8.dp,
                                                PaperIvory.copy(alpha = 0.28f)
                                            ),
                                            modifier = Modifier.testTag("camera_preset_toast_badge")
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                            ) {
                                                Text(
                                                    text = uiState.selectedPreset.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = PaperIvory,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = uiState.selectedPreset.collection.uppercase(Locale.US),
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 9.sp,
                                                    color = MustardGold
                                                )
                                            }
                                        }
                                    }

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
                            }
                        }
                    }

                    // Collapsible Capability-Aware Hardware Pro Controls (EV, ISO, Shutter, MF, WB, OIS, RAW, HEIF)
                    AnimatedVisibility(
                        visible = !fallbackToPreviewView &&
                            uiState.showProControls &&
                            uiState.activePhysicalLens != null &&
                            uiState.hasProCapabilities
                    ) {
                        uiState.activePhysicalLens?.let { currentLens ->
                            ProManualControlsBar(
                                lens = currentLens,
                                controls = uiState.manualControls,
                                onUpdateControls = { viewModel.updateManualControls(it) },
                                onResetControls = { viewModel.resetManualControls() },
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }

                    // Triple Shot Photo Booth compact progress bar & shot controls (strictly non-obstructive below live viewfinder)
                    AnimatedVisibility(visible = uiState.isTripleShotModeActive) {
                        TripleShotBoothHud(
                            slots = uiState.tripleShotSlots,
                            activeTargetSlotIndex = uiState.nextTripleShotSlotIndex,
                            retakeSlotIndex = uiState.activeRetakeSlotIndex,
                            isCapturing = uiState.isCapturing,
                            onTapSlot = { viewModel.toggleRetakeTripleShotSlot(it) },
                            onRetakeLast = { viewModel.retakeLastTripleShot() },
                            onRequestRestart = { viewModel.requestRestartTripleShot() },
                            onRequestCancel = { viewModel.requestCancelTripleShot() },
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    // Single shared Adaptive Optical-First Hybrid Zoom & Lens Selector:
                    // sits cleanly BELOW the live photographic preview (zero overlap) and glides
                    // smoothly upward when the Film Preset Carousel expands beneath it.
                    if (hasCameraPermission &&
                        uiState.cameraUnavailableError == null &&
                        !fallbackToPreviewView &&
                        (uiState.visibleOpticalLenses.isNotEmpty() || uiState.isEmulatorLensDemoActive)
                    ) {
                        OpticalLensSelectorBar(
                            verifiedLenses = uiState.visibleOpticalLenses,
                            activeLens = uiState.activePhysicalLens,
                            displayMode = uiState.lensDisplayMode,
                            verificationState = uiState.verificationState,
                            isSwitchingLens = uiState.isSwitchingLens,
                            selectedVariableFocalMm = uiState.manualControls.selectedOpticalFocalLengthMm,
                            onSelectLens = { viewModel.selectPhysicalLens(it) },
                            onToggleDisplayMode = { viewModel.toggleLensDisplayMode() },
                            onVariableFocalChanged = { viewModel.updateVariableOpticalFocalLength(it) },
                            zoomStops = uiState.zoomStops,
                            currentZoomRatio = uiState.zoomRatio,
                            minZoomRatio = uiState.activeZoomRange.minZoom,
                            maxZoomRatio = uiState.activeZoomRange.maxZoom,
                            zoomMode = uiState.zoomMode,
                            activeZoomKind = uiState.activeZoomKind,
                            effectiveEquivalentFocalMm = uiState.effectiveEquivalentFocalMm,
                            isZoomDialExpanded = uiState.isZoomDialExpanded,
                            onSelectZoomStop = { viewModel.selectZoomStop(it) },
                            onZoomSliderChanged = { viewModel.selectZoomLevel(it, playFeedback = false) },
                            onToggleZoomDial = { viewModel.toggleZoomDialExpanded() },
                            isEmulatorDemoActive = uiState.isEmulatorLensDemoActive,
                            selectedEmulatorDemoLens = uiState.selectedEmulatorDemoLens,
                            onSelectEmulatorDemoLens = { viewModel.selectEmulatorDemoLens(it) },
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .testTag("camera_adaptive_zoom_bar")
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    val carouselPresets = remember(
                        uiState.activePresetCategory,
                        userSettings.favoritePresetIds,
                        userSettings.recentPresetIds
                    ) {
                        val filtered = PresetRegistry.filterPresets(
                            category = uiState.activePresetCategory,
                            query = "",
                            favoriteIds = userSettings.favoritePresetIds,
                            recentIds = userSettings.recentPresetIds
                        )
                        if (filtered.isEmpty()) PresetRegistry.allPresets else filtered
                    }
                    CollapsibleFilmPresetDock(
                        state = presetCarouselState,
                        presets = carouselPresets,
                        selectedPreset = uiState.selectedPreset,
                        activeCategory = uiState.activePresetCategory,
                        favoriteIds = userSettings.favoritePresetIds,
                        thumbnailCache = presetThumbnailCache,
                        carouselListState = carouselListState,
                        isLibraryOpen = showPresetBrowser,
                        isDialogOpen = uiState.pendingStripDiscardAction != null,
                        isCaptureOrCameraBusy = uiState.isCapturing ||
                            uiState.isSwitchingLens ||
                            uiState.isTimerCountingDown ||
                            islandSession.isBusyWithCapture,
                        onSelectPreset = { viewModel.selectPreset(it) },
                        onOpenBrowser = { showPresetBrowser = true }
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(CameraSlotDark)
                            .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                    )
                }
            }

            Spacer(modifier = Modifier.height(3.dp))

            // Contextual Strip Capture Mode selector (Single Shot | Triple Shot) shown ONLY when Strip frame is active
            AnimatedVisibility(visible = uiState.selectedFormat == PhotoFormat.VERTICAL_STRIP) {
                StripCaptureModePillSelector(
                    selectedMode = uiState.stripCaptureMode,
                    onSelectMode = { viewModel.selectStripCaptureMode(it) },
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            // Contextual Standard Aspect Ratio selector (3:4 | 9:16 | 2:3 | 1:1 | Original) shown ONLY in Standard mode
            AnimatedVisibility(visible = uiState.selectedFormat.frameConfig.supportsStandardAspectRatioSelector) {
                StandardAspectRatioSelector(
                    selectedRatio = uiState.standardAspectRatio,
                    onSelectRatio = { viewModel.selectStandardAspectRatio(it) },
                    enabled = !uiState.isCapturing,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            // Evenly distributed 5-pill Photo Format Selector Bar (Classic, Mini, Square, Strip, Standard)
            val formats = remember { PhotoFormat.entries }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isCompactSelectorWidth = maxWidth < 360.dp
                val pillSpacing = if (isCompactSelectorWidth) 4.dp else 5.dp
                val pillTextSize = if (isCompactSelectorWidth) 10.5.sp else 11.5.sp
                val pillHorizontalPadding = if (isCompactSelectorWidth) 2.dp else 4.dp
                Row(
                    horizontalArrangement = Arrangement.spacedBy(pillSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    formats.forEach { format ->
                        val selected = uiState.selectedFormat == format
                        val interactionSource = remember(format.name) { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val pillScale by animateFloatAsState(
                            targetValue = if (isPressed) 0.95f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "formatPillScale_${format.name}"
                        )
                        val containerColor by animateColorAsState(
                            targetValue = if (selected) EspressoCharcoal else MaterialTheme.colorScheme.surfaceContainerLowest,
                            animationSpec = tween(durationMillis = 180),
                            label = "formatPillBg_${format.name}"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) PaperIvory else MaterialTheme.colorScheme.onSurface,
                            animationSpec = tween(durationMillis = 180),
                            label = "formatPillText_${format.name}"
                        )
                        val borderColor by animateColorAsState(
                            targetValue = if (selected) EspressoCharcoal else MaterialTheme.colorScheme.outline,
                            animationSpec = tween(durationMillis = 180),
                            label = "formatPillBorder_${format.name}"
                        )

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    onClick = { viewModel.selectFormat(format) }
                                )
                                .testTag("format_chip_${format.name.lowercase(Locale.US)}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .scale(pillScale)
                                    .clip(RoundedCornerShape(50))
                                    .background(containerColor)
                                    .border(
                                        width = 1.dp,
                                        color = borderColor,
                                        shape = RoundedCornerShape(50)
                                    )
                                    .indication(interactionSource, ripple(bounded = true))
                                    .padding(horizontal = pillHorizontalPadding)
                            ) {
                                Text(
                                    text = format.shortLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = pillTextSize,
                                        letterSpacing = (-0.2).sp
                                    ),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Bottom Tactile Shutter Deck
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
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
                                    .allowRgb565(!latestThumbPath.endsWith(".png", ignoreCase = true))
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
                        !uiState.isSwitchingLens &&
                        !islandSession.isBusyWithCapture &&
                        !islandSession.isPrintOverlayActive,
                    isCapturing = uiState.isCapturing ||
                        uiState.isSwitchingLens ||
                        islandSession.stage == DynamicIslandStage.CAPTURING,
                    onClick = {
                        val allowed = volumeButtonController?.tryAcquireExternalShutter() ?: true
                        if (allowed) {
                            triggerCapture()
                        }
                    },
                    modifier = Modifier.testTag("camera_shutter_button")
                )

                val switchEnabled = !uiState.isSwitchingLens &&
                    (uiState.canSwitchCameras || uiState.availableCameras.isEmpty())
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

        // Front-camera full-screen neutral light illumination during screen-flash metering & capture
        if (screenFlashActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFFDF7))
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
                        context.startActivity(Intent.createChooser(shareIntent, "Share RetroGrade Print"))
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
                .padding(bottom = 16.dp)
        )

        if (showPresetBrowser) {
            PresetBrowserBottomSheet(
                selectedPresetId = uiState.selectedPresetId,
                activeCategory = uiState.activePresetCategory,
                searchQuery = uiState.presetSearchQuery,
                favoriteIds = userSettings.favoritePresetIds,
                recentIds = userSettings.recentPresetIds,
                thumbnailCache = presetThumbnailCache,
                onSelectCategory = { viewModel.selectPresetCategory(it) },
                onSearchQueryChange = { viewModel.updatePresetSearchQuery(it) },
                onSelectPreset = { viewModel.selectPreset(it) },
                onToggleFavorite = { viewModel.toggleFavoritePreset(it) },
                onDismiss = {
                    showPresetBrowser = false
                    presetCarouselState.recordUserInteraction()
                }
            )
        }

        if (uiState.pendingStripDiscardAction != null) {
            DiscardTripleShotDialog(
                capturedCount = uiState.tripleShotCapturedCount,
                onConfirmDiscard = { viewModel.confirmPendingStripDiscard() },
                onDismiss = { viewModel.dismissPendingStripDiscard() }
            )
        }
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
private fun ViewfinderReticleOverlay(
    focusOffset: Offset?,
    focusStatus: TapFocusStatus = TapFocusStatus.IDLE,
    isStrip: Boolean
) {
    val ringScale by animateFloatAsState(
        targetValue = when (focusStatus) {
            TapFocusStatus.FOCUSING -> 1.12f
            TapFocusStatus.LOCKED_SUCCESS -> 0.94f
            TapFocusStatus.LOCKED_FAILED -> 1.04f
            TapFocusStatus.IDLE -> 1f
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "focusRingScale"
    )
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
            val ringColor = when (focusStatus) {
                TapFocusStatus.LOCKED_SUCCESS -> PaperIvory
                TapFocusStatus.LOCKED_FAILED -> TerracottaCoral.copy(alpha = 0.85f)
                TapFocusStatus.FOCUSING, TapFocusStatus.IDLE -> MustardGold
            }
            val r = 24.dp.toPx() * ringScale
            drawCircle(
                color = ringColor,
                radius = r,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
            if (focusStatus == TapFocusStatus.LOCKED_SUCCESS) {
                drawCircle(
                    color = MustardGold,
                    radius = 2.5.dp.toPx(),
                    center = center
                )
            }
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

/**
 * Lightweight live-preview light-leak overlay used exclusively on Android 8–12 (API 26–32)
 * or when [LiveFilterCameraView] falls back to [PreviewView] without AGSL RuntimeShader support.
 * On Android 13+ (API 33+), the GPU AGSL shader renders the exact localized light leak masks
 * directly on the camera texture, so this overlay is never rendered there (zero double-application).
 */
@Composable
private fun LegacyLightLeakPreviewOverlay(
    grading: ColorGradingParams,
    modifier: Modifier = Modifier
) {
    val lin = grading.linearLeak
    val rad = grading.radialLeak
    if (!lin.isEffectivelyActive && !rad.isEffectivelyActive) return

    Canvas(
        modifier = modifier.testTag("camera_legacy_light_leak_overlay")
    ) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        // 1. Secondary linear stray-light wash
        if (lin.isEffectivelyActive) {
            val strength = lin.effectiveStrength
            val (hr, hg, hb) = AnalogGradingEngine.hueDegreesToRgb(lin.toningHueDeg)
            val tintWarmth = (lin.localTemperature * 0.25f).coerceIn(0f, 0.25f)
            val cr = (hr + tintWarmth).coerceIn(0f, 1f)
            val cg = (hg + tintWarmth * 0.45f).coerceIn(0f, 1f)
            val cb = (hb * (1f - tintWarmth * 0.6f)).coerceIn(0f, 1f)
            val peakAlpha = (strength * (0.28f + lin.toningSaturation * 0.44f + lin.localExposure.coerceAtLeast(0f) * 0.30f))
                .coerceIn(0f, 0.72f)
            val leakColor = Color(cr, cg, cb, peakAlpha)
            val midColor = Color(cr, cg, cb, peakAlpha * 0.48f)
            val zeroColor = Color(cr, cg, cb, 0f)

            val startOffset = Offset(lin.zeroX * w, lin.zeroY * h)
            val endOffset = Offset(lin.fullX * w, lin.fullY * h)
            val colors = if (lin.inverted) {
                listOf(leakColor, midColor, zeroColor)
            } else {
                listOf(zeroColor, midColor, leakColor)
            }
            drawRect(
                brush = Brush.linearGradient(
                    colors = colors,
                    start = startOffset,
                    end = endOffset
                ),
                blendMode = BlendMode.Screen
            )
        }

        // 2. Primary elliptical radial light-leak flare hotspot
        if (rad.isEffectivelyActive) {
            val strength = rad.effectiveStrength
            val (hr, hg, hb) = AnalogGradingEngine.hueDegreesToRgb(rad.toningHueDeg)
            val tintWarmth = (rad.localTemperature * 0.28f).coerceIn(0f, 0.28f)
            val cr = (hr + tintWarmth).coerceIn(0f, 1f)
            val cg = (hg + tintWarmth * 0.50f).coerceIn(0f, 1f)
            val cb = (hb * (1f - tintWarmth * 0.65f)).coerceIn(0f, 1f)
            val cx = ((rad.left + rad.right) * 0.5f) * w
            val cy = ((rad.top + rad.bottom) * 0.5f) * h
            val rx = (((rad.right - rad.left) * 0.5f).coerceAtLeast(0.05f)) * w
            val ry = (((rad.bottom - rad.top) * 0.5f).coerceAtLeast(0.05f)) * h
            val peakAlpha = (strength * (0.34f + rad.toningSaturation * 0.52f + rad.localExposure.coerceAtLeast(0f) * 0.36f))
                .coerceIn(0f, 0.88f)
            val coreColor = Color(
                red = (cr + (1f - cr) * 0.35f).coerceIn(0f, 1f),
                green = (cg + (0.94f - cg) * 0.30f).coerceIn(0f, 1f),
                blue = (cb + (0.72f - cb) * 0.22f).coerceIn(0f, 1f),
                alpha = peakAlpha
            )
            val haloColor = Color(cr, cg, cb, peakAlpha * 0.62f)
            val edgeColor = Color(cr, cg, cb, 0f)
            val baseRadius = rx.coerceAtLeast(1f)
            val scaleY = (ry / baseRadius).coerceIn(0.25f, 4.0f)
            val featherFrac = (rad.feather / 100f).coerceIn(0.01f, 1f)
            val outerFactor = 1f + featherFrac * 0.45f
            val outerRadius = (baseRadius * outerFactor).coerceAtLeast(1f)
            val innerStop = ((1f - featherFrac).coerceAtLeast(0f) / outerFactor).coerceIn(0.05f, 0.70f)
            val midStop = ((innerStop + 1f) * 0.5f).coerceIn(innerStop + 0.05f, 0.92f)

            withTransform({
                translate(left = cx, top = cy)
                // Positive clockwise canvas rotation matches inverse point rotation (-angleDegrees) in CPU & AGSL
                rotate(degrees = rad.angleDegrees, pivot = Offset.Zero)
                scale(scaleX = 1f, scaleY = scaleY, pivot = Offset.Zero)
            }) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to coreColor,
                        innerStop to coreColor,
                        midStop to haloColor,
                        1.0f to edgeColor,
                        center = Offset.Zero,
                        radius = outerRadius
                    ),
                    radius = outerRadius,
                    center = Offset.Zero,
                    blendMode = BlendMode.Screen
                )
            }
        }
    }
}

