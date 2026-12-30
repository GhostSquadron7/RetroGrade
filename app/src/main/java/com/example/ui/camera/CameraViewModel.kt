package com.example.ui.camera

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.SoundAndHapticsEngine
import android.os.SystemClock
import com.example.camera.ActiveZoomKind
import com.example.camera.CameraDeviceDescriptor
import com.example.camera.CameraEngineState
import com.example.camera.CameraFacingKind
import com.example.camera.CameraFlashMode
import com.example.camera.CameraFlashSyncController
import com.example.camera.CameraHardwareInspector
import com.example.camera.CameraHardwareStateStore
import com.example.camera.CameraZoomMode
import com.example.camera.DeviceHardwareProfile
import com.example.camera.EmulatorDemoLens
import com.example.camera.EmulatorDemoLensRegistry
import com.example.camera.FlashCaptureDiagnostics
import com.example.camera.HybridZoomEngine
import com.example.camera.LensDisplayMode
import com.example.camera.LensVerificationState
import com.example.camera.ManualCameraControls
import com.example.camera.PhysicalCameraLens
import com.example.camera.TapFocusStatus
import com.example.camera.TapFocusTelemetry
import com.example.camera.ZoomRangeSummary
import com.example.camera.ZoomStopOption
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.UserSettings
import com.example.data.model.FilmFilter
import com.example.data.model.FrameAnimationStyle
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StandardAspectRatio
import com.example.data.model.StripCaptureMode
import com.example.data.model.StripPanelEditState
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import com.example.performance.EffectivePerformanceProfile
import com.example.performance.PerformanceConfig
import com.example.performance.PerformanceManager
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class CameraTimerDuration(val seconds: Int, val shortLabel: String) {
    OFF(0, "OFF"),
    THREE_SECONDS(3, "3s"),
    TEN_SECONDS(10, "10s");

    fun next(): CameraTimerDuration = when (this) {
        OFF -> THREE_SECONDS
        THREE_SECONDS -> TEN_SECONDS
        TEN_SECONDS -> OFF
    }
}

data class TripleShotSlot(
    val panel: StripPanelEditState,
    val thumbnailBitmap: Bitmap? = null
)

sealed interface PendingStripDiscardAction {
    data class SwitchFormat(val targetFormat: PhotoFormat) : PendingStripDiscardAction
    data class SwitchStripMode(val targetMode: StripCaptureMode) : PendingStripDiscardAction
    data object RestartStrip : PendingStripDiscardAction
    data object CancelStrip : PendingStripDiscardAction
}

@Immutable
data class CameraUiState(
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val preferredCameraId: String? = null,
    val availableCameras: List<CameraDeviceDescriptor> = emptyList(),
    val activeCamera: CameraDeviceDescriptor? = null,
    val flashMode: CameraFlashMode = CameraFlashMode.OFF,
    val timerDuration: CameraTimerDuration = CameraTimerDuration.OFF,
    val timerCountdownSeconds: Int = 0,
    val zoomRatio: Float = 1f,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 4f,
    val exposureIndex: Int = 0,
    val minExposureIndex: Int = 0,
    val maxExposureIndex: Int = 0,
    val exposureStepEv: Float = 0.5f,
    val selectedFormat: PhotoFormat = PhotoFormat.SQUARE_INSTANT,
    val standardAspectRatio: StandardAspectRatio = StandardAspectRatio.DEFAULT,
    val hasStandardRatioBeenManuallyChanged: Boolean = false,
    val activeNativeSensorAspectRatio: Float? = null,
    val stripCaptureMode: StripCaptureMode = StripCaptureMode.SINGLE_SHOT,
    val hasStripModeBeenManuallyChanged: Boolean = false,
    val tripleShotSlots: List<TripleShotSlot?> = listOf(null, null, null),
    val activeRetakeSlotIndex: Int? = null,
    val pendingStripDiscardAction: PendingStripDiscardAction? = null,
    val selectedFilter: FilmFilter = FilmFilter.POLAROID_600,
    val selectedPresetId: String = PresetRegistry.defaultCameraPreset.id,
    val activePresetCategory: PresetCategory = PresetCategory.ALL,
    val presetSearchQuery: String = "",
    val isCapturing: Boolean = false,
    val cameraUnavailableError: String? = null,
    val statusBanner: String? = null,
    val hasFormatBeenManuallyChanged: Boolean = false,
    val hasPresetBeenManuallyChanged: Boolean = false,
    // Universal Native Hardware Camera2 & Optical Lens Switching Engine state
    val hardwareProfile: DeviceHardwareProfile? = null,
    val activePhysicalLens: PhysicalCameraLens? = null,
    val restrictedLensIds: Set<String> = emptySet(),
    val verificationState: LensVerificationState = LensVerificationState(),
    val lensDisplayMode: LensDisplayMode = LensDisplayMode.MAGNIFICATION,
    val zoomMode: CameraZoomMode = CameraZoomMode.SMART_HYBRID,
    val sensorRelativeZoom: Float = 1f,
    val useLogicalZoom: Boolean = false,
    val activeZoomKind: ActiveZoomKind = ActiveZoomKind.OPTICAL,
    val effectiveEquivalentFocalMm: Float? = null,
    val zoomSelectionReason: String = "",
    val isZoomDialExpanded: Boolean = false,
    val isSwitchingLens: Boolean = false,
    val cameraEngineState: CameraEngineState = CameraEngineState.INITIALIZING,
    val tapFocusTelemetry: TapFocusTelemetry = TapFocusTelemetry(),
    val showProControls: Boolean = false,
    val manualControls: ManualCameraControls = ManualCameraControls(),
    // Developer-only Emulator Lens Selector Demonstration state (NEVER active on physical phones or release builds)
    val emulatorLensDemoSettingEnabled: Boolean = true,
    val selectedEmulatorDemoLensId: String = EmulatorDemoLensRegistry.defaultLens.id
) {
    val flashEnabled: Boolean
        get() = flashMode.isArmed

    val manualFlashRiskAdvisory: String?
        get() = activePhysicalLens?.let { lens ->
            CameraFlashSyncController.assessManualFlashRisk(
                flashMode = flashMode,
                controls = manualControls,
                capabilities = lens.capabilities
            ).advisoryMessage
        }

    val selectedPreset: FilmPreset
        get() = PresetRegistry.findById(selectedPresetId)

    val isTripleShotModeActive: Boolean
        get() = selectedFormat == PhotoFormat.VERTICAL_STRIP &&
            stripCaptureMode == StripCaptureMode.TRIPLE_SHOT

    val tripleShotCapturedCount: Int
        get() = tripleShotSlots.count { it != null }

    val hasUnfinishedTripleShot: Boolean
        get() = tripleShotCapturedCount in 1..2

    val nextTripleShotSlotIndex: Int
        get() = activeRetakeSlotIndex?.takeIf { it in 0..2 }
            ?: tripleShotSlots.indexOfFirst { it == null }.takeIf { it >= 0 }
            ?: 2

    val tripleShotProgressText: String
        get() = "$tripleShotCapturedCount/3"

    /**
     * Strictly true ONLY when running a debug build inside an Android Emulator AND the developer
     * demonstration toggle is enabled. Always false on physical smartphones and in release builds.
     */
    val isEmulatorLensDemoActive: Boolean
        get() = EmulatorDemoLensRegistry.isDemoModeAllowed(
            isDebugBuild = BuildConfig.DEBUG,
            isEmulator = hardwareProfile?.isEmulator == true,
            settingEnabled = emulatorLensDemoSettingEnabled
        )

    val selectedEmulatorDemoLens: EmulatorDemoLens
        get() = EmulatorDemoLensRegistry.findById(selectedEmulatorDemoLensId)

    val activeFacingKind: CameraFacingKind
        get() = activePhysicalLens?.facing
            ?: activeCamera?.facing
            ?: if (lensFacing == CameraSelector.LENS_FACING_FRONT) CameraFacingKind.FRONT else CameraFacingKind.BACK

    /**
     * Strictly verified native physical lenses for the currently active camera facing,
     * excluding any sensors that were rejected or silently fell back at runtime.
     */
    val visibleOpticalLenses: List<PhysicalCameraLens>
        get() {
            val profile = hardwareProfile ?: return emptyList()
            return profile.verifiedLensesForFacing(activeFacingKind)
                .filter { it.id !in restrictedLensIds }
        }

    val hasProCapabilities: Boolean
        get() {
            val caps = activePhysicalLens?.capabilities ?: return false
            return caps.supportsExposureCompensation ||
                caps.supportsManualSensor ||
                caps.supportsManualFocus ||
                caps.supportedAwbModes.size > 1 ||
                caps.supportsOis ||
                caps.supportsRawDng ||
                caps.supportsHeif ||
                caps.supportsUltraHighResolution
        }

    val supportsExposureCompensation: Boolean
        get() = activePhysicalLens?.capabilities?.supportsExposureCompensation
            ?: (maxExposureIndex > minExposureIndex)

    val isFrontCamera: Boolean
        get() = activePhysicalLens?.facing == CameraFacingKind.FRONT ||
            activeCamera?.facing == CameraFacingKind.FRONT ||
            (activePhysicalLens == null && activeCamera == null && lensFacing == CameraSelector.LENS_FACING_FRONT)

    val supportsSelfieMirror: Boolean
        get() = activeCamera?.supportsSelfieMirror ?: isFrontCamera

    val activeZoomRange: ZoomRangeSummary
        get() {
            val profile = hardwareProfile
            return if (profile != null) {
                profile.zoomRangeForFacing(
                    facing = activeFacingKind,
                    zoomMode = zoomMode,
                    restrictedLensIds = restrictedLensIds
                )
            } else {
                ZoomRangeSummary(
                    minZoom = minZoomRatio,
                    maxZoom = maxZoomRatio,
                    maxHardwareDigitalZoom = maxZoomRatio,
                    supportsContinuousZoom = maxZoomRatio > minZoomRatio + 0.05f,
                    hasMultipleOpticalLenses = false
                )
            }
        }

    val zoomStops: List<ZoomStopOption>
        get() {
            val profile = hardwareProfile ?: return emptyList()
            return HybridZoomEngine.buildZoomStops(
                profile = profile,
                facing = activeFacingKind,
                zoomMode = zoomMode,
                restrictedLensIds = restrictedLensIds
            )
        }

    val currentZoomReadout: String
        get() = HybridZoomEngine.formatZoomReadout(
            zoom = zoomRatio,
            displayMode = lensDisplayMode,
            effectiveEqMm = effectiveEquivalentFocalMm ?: activePhysicalLens?.equivalentFocalLengthMm,
            isNativeOptical = activeZoomKind == ActiveZoomKind.OPTICAL
        )

    /**
     * Adaptive Zoom Policy:
     * - In [CameraZoomMode.SMART_HYBRID]: enables smooth continuous pinch & slider zoom across
     *   the active facing's true public Camera2 hardware range (front & rear independently).
     * - In [CameraZoomMode.OPTICAL_ONLY]: restricts continuous zoom strictly to genuine
     *   variable-focal-length optical lenses (zero digital zoom).
     */
    val supportsZoom: Boolean
        get() = if (hardwareProfile != null) {
            when (zoomMode) {
                CameraZoomMode.SMART_HYBRID -> activeZoomRange.supportsContinuousZoom
                CameraZoomMode.OPTICAL_ONLY -> activePhysicalLens?.isVariableOpticalZoom == true
            }
        } else {
            activeCamera?.supportsZoom ?: (maxZoomRatio > minZoomRatio + 0.05f)
        }

    val hasHardwareFlash: Boolean
        get() = activePhysicalLens?.capabilities?.hasFlashUnit
            ?: activeCamera?.hasFlashUnit
            ?: (lensFacing == CameraSelector.LENS_FACING_BACK)

    val supportsTapToFocus: Boolean
        get() = activePhysicalLens?.capabilities?.supportsTapToFocus
            ?: activeCamera?.supportsTapToFocus
            ?: true

    val canSwitchCameras: Boolean
        get() {
            val profile = hardwareProfile
            if (profile != null) {
                val distinctFacings = buildSet {
                    if (profile.verifiedRearLenses.any { it.id !in restrictedLensIds }) add(CameraFacingKind.BACK)
                    if (profile.verifiedFrontLenses.any { it.id !in restrictedLensIds }) add(CameraFacingKind.FRONT)
                    if (profile.verifiedExternalLenses.any { it.id !in restrictedLensIds }) add(CameraFacingKind.EXTERNAL)
                }
                if (distinctFacings.size > 1) return true
            }
            return availableCameras.size > 1
        }

    val isUsingEmulatorWebcam: Boolean
        get() = (hardwareProfile?.isEmulator == true && activePhysicalLens != null) ||
            activeCamera?.isEmulatorWebcam == true

    val isTimerCountingDown: Boolean
        get() = timerCountdownSeconds > 0
}

class CameraViewModel(
    private val photoRepository: PhotoRepository,
    private val settingsRepository: SettingsRepository,
    private val imageProcessor: PolaroidImageProcessor,
    val soundAndHaptics: SoundAndHapticsEngine,
    private val performanceManager: PerformanceManager? = null,
    private val hardwareStateStore: CameraHardwareStateStore? = null,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val _dynamicIsland = MutableStateFlow(DynamicIslandSession(stage = DynamicIslandStage.CLOSED))
    val dynamicIsland: StateFlow<DynamicIslandSession> = _dynamicIsland.asStateFlow()

    val performanceConfig: StateFlow<PerformanceConfig> =
        performanceManager?.config ?: MutableStateFlow(PerformanceConfig()).asStateFlow()

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserSettings()
    )

    val latestPhoto: StateFlow<PhotoEntity?> = photoRepository.observeLatest().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    private var developLoopJob: Job? = null
    @Volatile
    private var isLifecyclePaused: Boolean = false
    private var hasRestoredUnfinishedStrip: Boolean = false
    @Volatile
    private var pendingLocalZoomMode: CameraZoomMode? = null
    private var lastLensSwitchElapsedMs: Long = 0L

    init {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { userSettings ->
                soundAndHaptics.soundEnabled = userSettings.soundEnabled
                soundAndHaptics.hapticsEnabled = userSettings.hapticsEnabled
                performanceManager?.updateMode(userSettings.performanceMode)
                _uiState.update { state ->
                    val nextFormat = if (!state.hasFormatBeenManuallyChanged) {
                        userSettings.defaultFormat
                    } else {
                        state.selectedFormat
                    }
                    val nextStandardRatio = if (!state.hasStandardRatioBeenManuallyChanged) {
                        userSettings.standardAspectRatio
                    } else {
                        state.standardAspectRatio
                    }
                    val nextStripMode = if (!state.hasStripModeBeenManuallyChanged) {
                        userSettings.stripCaptureMode
                    } else {
                        state.stripCaptureMode
                    }
                    val nextPreset = if (!state.hasPresetBeenManuallyChanged) {
                        PresetRegistry.findById(userSettings.selectedCameraPresetId)
                    } else {
                        PresetRegistry.findById(state.selectedPresetId)
                    }
                    val isEmulatorProfile = state.hardwareProfile?.isEmulator == true
                    val nextPreferredId = if (BuildConfig.DEBUG && isEmulatorProfile && userSettings.cameraTestingModeEnabled) {
                        userSettings.selectedTestCameraId
                    } else if (BuildConfig.DEBUG && (!isEmulatorProfile || !userSettings.cameraTestingModeEnabled) && state.preferredCameraId != null) {
                        // Return to normal camera selection on physical devices or when testing mode is disabled
                        null
                    } else {
                        state.preferredCameraId
                    }
                    val pendingZoom = pendingLocalZoomMode
                    val nextZoomMode = when {
                        pendingZoom == null -> userSettings.zoomMode
                        userSettings.zoomMode == pendingZoom -> {
                            pendingLocalZoomMode = null
                            userSettings.zoomMode
                        }
                        else -> state.zoomMode
                    }
                    val zoomModeChanged = state.zoomMode != nextZoomMode
                    hardwareStateStore?.updateZoomMode(nextZoomMode)
                    val activeProfile = state.hardwareProfile
                    val nextRange = activeProfile?.zoomRangeForFacing(
                        facing = state.activeFacingKind,
                        zoomMode = nextZoomMode,
                        restrictedLensIds = state.restrictedLensIds
                    )
                    val snappedZoom = if (zoomModeChanged && nextZoomMode == CameraZoomMode.OPTICAL_ONLY) {
                        state.activePhysicalLens?.opticalMagnification ?: 1f
                    } else if (nextRange != null) {
                        state.zoomRatio.coerceIn(nextRange.minZoom, nextRange.maxZoom)
                    } else {
                        state.zoomRatio
                    }
                    state.copy(
                        selectedFormat = nextFormat,
                        standardAspectRatio = nextStandardRatio,
                        stripCaptureMode = nextStripMode,
                        selectedPresetId = nextPreset.id,
                        selectedFilter = nextPreset.legacyFilter,
                        preferredCameraId = nextPreferredId,
                        lensDisplayMode = userSettings.lensDisplayMode,
                        zoomMode = nextZoomMode,
                        minZoomRatio = nextRange?.minZoom ?: state.minZoomRatio,
                        maxZoomRatio = nextRange?.maxZoom ?: state.maxZoomRatio,
                        zoomRatio = snappedZoom,
                        sensorRelativeZoom = if (zoomModeChanged && nextZoomMode == CameraZoomMode.OPTICAL_ONLY) {
                            1f
                        } else {
                            state.sensorRelativeZoom
                        },
                        activeZoomKind = if (zoomModeChanged && nextZoomMode == CameraZoomMode.OPTICAL_ONLY) {
                            ActiveZoomKind.OPTICAL
                        } else {
                            state.activeZoomKind
                        },
                        isZoomDialExpanded = if (nextZoomMode == CameraZoomMode.OPTICAL_ONLY) {
                            false
                        } else {
                            state.isZoomDialExpanded
                        },
                        emulatorLensDemoSettingEnabled = userSettings.emulatorLensDemoEnabled
                    )
                }
                _dynamicIsland.update { island ->
                    if (!island.isPrintOverlayActive) {
                        val currentState = _uiState.value
                        island.copy(
                            format = currentState.selectedFormat,
                            standardAspectRatio = currentState.standardAspectRatio,
                            stripCaptureMode = currentState.stripCaptureMode,
                            tripleShotCapturedCount = currentState.tripleShotCapturedCount
                        )
                    } else {
                        island
                    }
                }
                if (!hasRestoredUnfinishedStrip) {
                    hasRestoredUnfinishedStrip = true
                    restoreUnfinishedTripleShotIfNeeded(userSettings.unfinishedTripleShotJson)
                }
            }
        }
    }

    private fun restoreUnfinishedTripleShotIfNeeded(json: String) {
        if (json.isBlank()) return
        viewModelScope.launch {
            val parsedSlots = PhotoEditState.parseStripPanelsSlotsJson(json)
            val validSlots = MutableList<TripleShotSlot?>(3) { null }
            var foundAny = false
            for (index in 0 until 3) {
                val panel = parsedSlots.getOrNull(index) ?: continue
                if (!photoRepository.isAllowedCapturePath(panel.originalPath)) continue
                val file = File(panel.originalPath)
                if (!file.exists()) continue
                val thumb = buildSlotThumbnail(file.absolutePath, panel.presetId)
                validSlots[index] = TripleShotSlot(panel = panel, thumbnailBitmap = thumb)
                foundAny = true
            }
            if (foundAny) {
                val count = validSlots.count { it != null }
                _uiState.update {
                    it.copy(
                        selectedFormat = PhotoFormat.VERTICAL_STRIP,
                        stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
                        hasFormatBeenManuallyChanged = true,
                        hasStripModeBeenManuallyChanged = true,
                        tripleShotSlots = validSlots
                    )
                }
                _dynamicIsland.update { island ->
                    if (!island.isPrintOverlayActive) {
                        island.copy(
                            format = PhotoFormat.VERTICAL_STRIP,
                            stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
                            tripleShotCapturedCount = count
                        )
                    } else island
                }
            } else {
                settingsRepository.setUnfinishedTripleShotJson("")
            }
        }
    }

    private suspend fun buildSlotThumbnail(filePath: String, presetId: String): Bitmap? {
        val decoded = runCatching {
            imageProcessor.decodeBitmapSafely(
                path = filePath,
                maxDimension = 260,
                preferredConfig = Bitmap.Config.RGB_565
            )
        }.getOrNull() ?: return null
        return try {
            val preset = PresetRegistry.findById(presetId)
            imageProcessor.renderEditedPhotoWindow(
                source = decoded,
                editState = PhotoEditState(
                    filter = preset.legacyFilter,
                    presetId = preset.id,
                    format = PhotoFormat.VERTICAL_STRIP,
                    showDateStamp = false
                ),
                includeOverlays = false
            )
        } catch (_: Throwable) {
            null
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    private fun persistUnfinishedTripleShot(slots: List<TripleShotSlot?>) {
        val panels = slots.map { it?.panel }
        val json = if (panels.any { it != null }) {
            PhotoEditState.serializeStripPanelsJson(panels)
        } else {
            ""
        }
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                settingsRepository.setUnfinishedTripleShotJson(json)
            }
        }
    }

    // --- Dynamic Island Lifecycle & State Machine ---

    fun onCameraScreenResumed() {
        isLifecyclePaused = false
        val current = _dynamicIsland.value
        val state = _uiState.value
        if (current.stage == DynamicIslandStage.CLOSED) {
            _dynamicIsland.update {
                it.copy(
                    stage = DynamicIslandStage.EXPANDED,
                    format = state.selectedFormat,
                    standardAspectRatio = state.standardAspectRatio,
                    filter = state.selectedFilter,
                    presetId = state.selectedPresetId,
                    stripCaptureMode = state.stripCaptureMode,
                    tripleShotCapturedCount = state.tripleShotCapturedCount
                )
            }
        } else if (current.stage == DynamicIslandStage.DEVELOPING && current.developProgress < 1f) {
            startDevelopingLoop()
        }
    }

    fun onCameraScreenPaused() {
        isLifecyclePaused = true
        developLoopJob?.cancel()
        developLoopJob = null
        // Collapse transient zoom dial, clear transient tap-focus indicator, and recover cleanly if paused mid-shutter delay
        _uiState.update { state ->
            val wasCapturing = state.isCapturing || _dynamicIsland.value.stage == DynamicIslandStage.CAPTURING
            state.copy(
                isZoomDialExpanded = false,
                isCapturing = if (wasCapturing) false else state.isCapturing,
                timerCountdownSeconds = if (wasCapturing) 0 else state.timerCountdownSeconds,
                tapFocusTelemetry = TapFocusTelemetry(),
                cameraEngineState = if (wasCapturing) CameraEngineState.INITIALIZING else state.cameraEngineState
            )
        }
        if (_dynamicIsland.value.stage == DynamicIslandStage.CAPTURING) {
            _dynamicIsland.update {
                if (it.stage == DynamicIslandStage.CAPTURING) {
                    it.copy(stage = DynamicIslandStage.EXPANDED)
                } else {
                    it
                }
            }
        }
    }

    fun onCameraScreenDisposed() {
        developLoopJob?.cancel()
        developLoopJob = null
        if (_uiState.value.isCapturing || _uiState.value.timerCountdownSeconds > 0 ||
            _uiState.value.tapFocusTelemetry.status != TapFocusStatus.IDLE
        ) {
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    timerCountdownSeconds = 0,
                    tapFocusTelemetry = TapFocusTelemetry()
                )
            }
        }
        if (_dynamicIsland.value.stage == DynamicIslandStage.EXPANDED ||
            _dynamicIsland.value.stage == DynamicIslandStage.CAPTURING
        ) {
            _dynamicIsland.update { it.copy(stage = DynamicIslandStage.CLOSED) }
        }
    }

    /**
     * Guards against rapid shutter presses or overlapping ejection animations.
     * Returns true if capture is allowed to proceed.
     */
    fun tryStartShutterCapture(): Boolean {
        val current = _dynamicIsland.value
        val state = _uiState.value
        if (state.isCapturing || state.isSwitchingLens || current.isBusyWithCapture || current.isPrintOverlayActive) {
            return false
        }
        _uiState.update {
            it.copy(
                isCapturing = true,
                cameraEngineState = CameraEngineState.CAPTURING
            )
        }
        _dynamicIsland.update {
            it.copy(
                stage = DynamicIslandStage.CAPTURING,
                format = state.selectedFormat,
                standardAspectRatio = state.standardAspectRatio,
                filter = state.selectedFilter,
                presetId = state.selectedPresetId,
                stripCaptureMode = state.stripCaptureMode,
                tripleShotCapturedCount = state.tripleShotCapturedCount,
                errorMessage = null
            )
        }
        return true
    }

    /**
     * Receives the real Camera2/CameraX JPEG file.
     * - For Single Shot Strip, Classic, Mini, Square, and Standard: prepares graded preview bitmap and ejects/reveals immediately.
     * - For Triple Shot Strip: stores raw capture + shot preset in the current booth slot; keeps camera open
     *   for shots 1 & 2, and builds the 3-photo strip + launches Dynamic Island ejection upon shot 3.
     */
    fun onRealCaptureSaved(
        captureFile: File,
        capturedInLandscape: Boolean? = null
    ) {
        val stateSnapshot = _uiState.value
        val chosenFormat = stateSnapshot.selectedFormat
        val chosenStandardRatio = stateSnapshot.standardAspectRatio
        val chosenPreset = stateSnapshot.selectedPreset
        val chosenFilter = chosenPreset.legacyFilter
        val showDateStamp = settings.value.showDateStamp
        val isTripleShot = chosenFormat == PhotoFormat.VERTICAL_STRIP &&
            stateSnapshot.stripCaptureMode == StripCaptureMode.TRIPLE_SHOT

        if (isTripleShot) {
            val shotLensLabel = buildString {
                stateSnapshot.activePhysicalLens?.summaryTitle?.let { append(it) }
                if (stateSnapshot.zoomRatio > 1.04f || stateSnapshot.zoomRatio < 0.96f) {
                    if (isNotEmpty()) append(" • ")
                    append(HybridZoomEngine.formatLiveMagnification(stateSnapshot.zoomRatio))
                    append(" ")
                    append(stateSnapshot.activeZoomKind.badge)
                }
            }
            handleTripleShotCaptureSaved(
                captureFile = captureFile,
                chosenPreset = chosenPreset,
                showDateStamp = showDateStamp,
                lensLabel = shotLensLabel
            )
            return
        }

        viewModelScope.launch {
            val perf = performanceConfig.value
            val decodeConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                Bitmap.Config.RGB_565
            } else {
                Bitmap.Config.ARGB_8888
            }
            val decoded = runCatching {
                imageProcessor.decodeBitmapSafely(
                    path = captureFile.absolutePath,
                    maxDimension = perf.ejectionPreviewMaxDim,
                    preferredConfig = decodeConfig
                )
            }.getOrNull()
            if (decoded == null) {
                captureFile.delete()
                onCaptureFailed("Could not decode captured photograph.")
                return@launch
            }

            val gradedPreview = try {
                imageProcessor.renderEditedPhotoWindow(
                    source = decoded,
                    editState = PhotoEditState(
                        filter = chosenFilter,
                        presetId = chosenPreset.id,
                        format = chosenFormat,
                        showDateStamp = showDateStamp,
                        standardAspectRatio = chosenStandardRatio,
                        capturedInLandscape = capturedInLandscape
                    ),
                    includeOverlays = false
                )
            } catch (t: Throwable) {
                captureFile.delete()
                onCaptureFailed("Unable to process captured photo: ${t.localizedMessage ?: "memory limit reached"}")
                return@launch
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
            }

            val isBorderlessReveal = chosenFormat.frameConfig.animationStyle == FrameAnimationStyle.BORDERLESS_FILM_REVEAL
            _uiState.update { it.copy(isCapturing = false) }
            _dynamicIsland.value = DynamicIslandSession(
                stage = DynamicIslandStage.EJECTING,
                capturePath = captureFile.absolutePath,
                format = chosenFormat,
                standardAspectRatio = chosenStandardRatio,
                capturedInLandscape = capturedInLandscape,
                filter = chosenFilter,
                presetId = chosenPreset.id,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                showDateStamp = showDateStamp,
                signatureWatermark = SignatureWatermarkConfig.DEFAULT,
                previewBitmap = gradedPreview,
                stripCaptureMode = StripCaptureMode.SINGLE_SHOT,
                stripPanels = emptyList(),
                stripPreviewBitmaps = emptyList(),
                tripleShotCapturedCount = 0,
                caption = "",
                developProgress = if (isBorderlessReveal) 1f else 0.08f,
                shakeCount = 0,
                savedPhotoId = null,
                isSavingAction = false,
                errorMessage = null
            )
            if (isBorderlessReveal) {
                soundAndHaptics.playButtonTap()
            } else {
                soundAndHaptics.playPolaroidEject()
            }
        }
    }

    private fun handleTripleShotCaptureSaved(
        captureFile: File,
        chosenPreset: FilmPreset,
        showDateStamp: Boolean,
        lensLabel: String
    ) {
        viewModelScope.launch {
            val slotThumb = buildSlotThumbnail(captureFile.absolutePath, chosenPreset.id)
            if (slotThumb == null) {
                captureFile.delete()
                onCaptureFailed("Could not decode captured strip photograph. Please retake this shot.")
                return@launch
            }

            val currentState = _uiState.value
            val targetSlotIndex = currentState.nextTripleShotSlotIndex.coerceIn(0, 2)
            val replacedOldPath = currentState.tripleShotSlots.getOrNull(targetSlotIndex)?.panel?.originalPath
            val newPanel = StripPanelEditState(
                originalPath = captureFile.absolutePath,
                presetId = chosenPreset.id,
                presetIntensity = 1f,
                capturedAtMs = System.currentTimeMillis(),
                lensLabel = lensLabel
            )
            val updatedSlots = currentState.tripleShotSlots.toMutableList().apply {
                while (size < 3) add(null)
                this[targetSlotIndex] = TripleShotSlot(panel = newPanel, thumbnailBitmap = slotThumb)
            }

            // Clean up any replaced capture file if the user retoke a specific slot
            if (!replacedOldPath.isNullOrBlank() && replacedOldPath != captureFile.absolutePath) {
                photoRepository.discardCaptureFile(replacedOldPath)
            }

            val filledCount = updatedSlots.count { it != null }
            if (filledCount < 3) {
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        tripleShotSlots = updatedSlots,
                        activeRetakeSlotIndex = null
                    )
                }
                _dynamicIsland.update {
                    it.copy(
                        stage = DynamicIslandStage.EXPANDED,
                        format = PhotoFormat.VERTICAL_STRIP,
                        stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
                        tripleShotCapturedCount = filledCount
                    )
                }
                persistUnfinishedTripleShot(updatedSlots)
                soundAndHaptics.playButtonTap()
                return@launch
            }

            // All 3 manual shots captured: build independent preview bitmaps (graded ONCE per shot) and eject strip
            val panels = updatedSlots.mapNotNull { it?.panel }
            val perf = performanceConfig.value
            val decodeConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                Bitmap.Config.RGB_565
            } else {
                Bitmap.Config.ARGB_8888
            }
            val panelMaxDim = perf.ejectionPreviewMaxDim.coerceAtMost(840)
            val gradedPreviews = ArrayList<Bitmap>(3)
            var previewError: String? = null
            for (panel in panels) {
                val decoded = runCatching {
                    imageProcessor.decodeBitmapSafely(
                        path = panel.originalPath,
                        maxDimension = panelMaxDim,
                        preferredConfig = decodeConfig
                    )
                }.getOrNull()
                if (decoded == null) {
                    previewError = "Could not assemble strip preview for one of the captured shots."
                    break
                }
                val panelPreset = panel.resolvedPreset()
                val graded = try {
                    imageProcessor.renderEditedPhotoWindow(
                        source = decoded,
                        editState = PhotoEditState(
                            filter = panelPreset.legacyFilter,
                            presetId = panelPreset.id,
                            presetIntensity = panel.presetIntensity,
                            format = PhotoFormat.VERTICAL_STRIP,
                            showDateStamp = showDateStamp
                        ),
                        timestampMs = panel.capturedAtMs,
                        includeOverlays = false
                    )
                } catch (t: Throwable) {
                    previewError = "Unable to process Triple Shot strip: ${t.localizedMessage ?: "memory limit reached"}"
                    null
                } finally {
                    if (!decoded.isRecycled) decoded.recycle()
                }
                if (graded == null) break
                gradedPreviews.add(graded)
            }

            if (previewError != null || gradedPreviews.size != 3) {
                gradedPreviews.forEach { if (!it.isRecycled) it.recycle() }
                // Preserve slots 1 & 2 if shot 3 failed assembly, keep camera usable
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        tripleShotSlots = updatedSlots,
                        activeRetakeSlotIndex = null,
                        statusBanner = previewError ?: "Could not assemble Triple Shot strip."
                    )
                }
                _dynamicIsland.update {
                    it.copy(
                        stage = DynamicIslandStage.EXPANDED,
                        tripleShotCapturedCount = filledCount
                    )
                }
                return@launch
            }

            // Clear unfinished booth slots now that the completed 3-shot strip enters Dynamic Island ejection
            val clearedSlots = listOf<TripleShotSlot?>(null, null, null)
            settingsRepository.setUnfinishedTripleShotJson("")
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    tripleShotSlots = clearedSlots,
                    activeRetakeSlotIndex = null
                )
            }
            val firstPreset = panels.first().resolvedPreset()
            _dynamicIsland.value = DynamicIslandSession(
                stage = DynamicIslandStage.EJECTING,
                capturePath = panels.first().originalPath,
                format = PhotoFormat.VERTICAL_STRIP,
                filter = firstPreset.legacyFilter,
                presetId = firstPreset.id,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                showDateStamp = showDateStamp,
                signatureWatermark = SignatureWatermarkConfig.DEFAULT,
                previewBitmap = gradedPreviews.first(),
                stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
                stripPanels = panels,
                stripPreviewBitmaps = gradedPreviews,
                tripleShotCapturedCount = 3,
                caption = "",
                developProgress = 0.08f,
                shakeCount = 0,
                savedPhotoId = null,
                isSavingAction = false,
                errorMessage = null
            )
            soundAndHaptics.playPolaroidEject()
        }
    }

    fun onCaptureFailed(message: String) {
        _uiState.update {
            it.copy(
                isCapturing = false,
                cameraEngineState = if (it.cameraUnavailableError == null) {
                    CameraEngineState.PREVIEW_READY
                } else {
                    CameraEngineState.ERROR_RECOVERY
                },
                statusBanner = message
            )
        }
        _dynamicIsland.update {
            if (it.stage == DynamicIslandStage.CAPTURING) {
                it.copy(stage = DynamicIslandStage.EXPANDED)
            } else it
        }
    }

    fun onEjectionAnimationCompleted() {
        val current = _dynamicIsland.value
        if (current.stage != DynamicIslandStage.EJECTING) return
        if (current.isBorderlessStandardReveal) {
            developLoopJob?.cancel()
            developLoopJob = null
            _dynamicIsland.update {
                it.copy(
                    stage = DynamicIslandStage.COMPLETED,
                    developProgress = 1f
                )
            }
            soundAndHaptics.playDevelopComplete()
            return
        }
        _dynamicIsland.update {
            it.copy(
                stage = DynamicIslandStage.DEVELOPING,
                developProgress = it.developProgress.coerceAtLeast(0.12f)
            )
        }
        startDevelopingLoop()
    }

    private fun startDevelopingLoop() {
        developLoopJob?.cancel()
        developLoopJob = viewModelScope.launch {
            var ticks = 0
            while (!isLifecyclePaused && _dynamicIsland.value.stage == DynamicIslandStage.DEVELOPING) {
                delay(50)
                val nextProgress = (_dynamicIsland.value.developProgress + 0.012f).coerceIn(0f, 1f)
                ticks++
                if (ticks % 24 == 0 && nextProgress < 0.96f) {
                    soundAndHaptics.playDevelopShimmer()
                }
                if (nextProgress >= 0.995f) {
                    _dynamicIsland.update {
                        it.copy(
                            developProgress = 1f,
                            stage = DynamicIslandStage.COMPLETED
                        )
                    }
                    soundAndHaptics.playDevelopComplete()
                    break
                } else {
                    _dynamicIsland.update { it.copy(developProgress = nextProgress) }
                }
            }
        }
    }

    fun boostDevelopmentFromShake(intensity: Float) {
        val current = _dynamicIsland.value
        if (current.stage != DynamicIslandStage.DEVELOPING) return
        soundAndHaptics.playShakeFeedback()
        val nextProgress = (current.developProgress + 0.14f + intensity * 0.09f).coerceIn(0f, 1f)
        if (nextProgress >= 0.995f) {
            developLoopJob?.cancel()
            _dynamicIsland.update {
                it.copy(
                    developProgress = 1f,
                    shakeCount = it.shakeCount + 1,
                    stage = DynamicIslandStage.COMPLETED
                )
            }
            soundAndHaptics.playDevelopComplete()
        } else {
            _dynamicIsland.update {
                it.copy(
                    developProgress = nextProgress,
                    shakeCount = it.shakeCount + 1
                )
            }
        }
    }

    fun skipDevelopment() {
        val current = _dynamicIsland.value
        if (current.stage != DynamicIslandStage.DEVELOPING && current.stage != DynamicIslandStage.EJECTING) return
        developLoopJob?.cancel()
        soundAndHaptics.playButtonTap()
        _dynamicIsland.update {
            it.copy(
                developProgress = 1f,
                stage = DynamicIslandStage.COMPLETED
            )
        }
        soundAndHaptics.playDevelopComplete()
    }

    fun updateIslandCaption(caption: String) {
        _dynamicIsland.update { it.copy(caption = caption.take(48)) }
    }

    /**
     * Persists the full-resolution Polaroid print locally into Room (and optionally MediaStore)
     * without duplicating records if Share was tapped before Save/Edit.
     */
    private suspend fun ensureCurrentPrintSaved(): Result<PhotoEntity> {
        val session = _dynamicIsland.value
        val existingId = session.savedPhotoId
        val currentSettings = settings.value

        if (existingId != null) {
            // Re-render if user updated caption after initial save
            val editState = PhotoEditState(
                filter = session.filter,
                presetId = session.presetId,
                format = session.format,
                frameStyle = session.frameStyle,
                caption = if (session.format.frameConfig.memoryAreaSpec.supportsCaption) session.caption else "",
                showDateStamp = currentSettings.showDateStamp,
                standardAspectRatio = session.standardAspectRatio,
                capturedInLandscape = session.capturedInLandscape,
                stripCaptureMode = session.stripCaptureMode,
                stripPanels = session.stripPanels,
                signatureWatermark = session.signatureWatermark
            )
            return photoRepository.saveEditedPhoto(existingId, editState)
        }

        val result = if (session.isTripleShotPrint) {
            photoRepository.saveTripleShotStrip(
                panels = session.stripPanels,
                frameStyle = session.frameStyle,
                caption = session.caption,
                showDateStamp = currentSettings.showDateStamp,
                autoExportToGallery = currentSettings.autoSaveToDeviceGallery,
                signatureWatermark = session.signatureWatermark
            )
        } else {
            photoRepository.saveCapturedPhoto(
                originalFile = File(session.capturePath),
                format = session.format,
                filter = session.filter,
                frameStyle = session.frameStyle,
                caption = session.caption,
                showDateStamp = currentSettings.showDateStamp,
                autoExportToGallery = currentSettings.autoSaveToDeviceGallery,
                presetId = session.presetId,
                standardAspectRatio = session.standardAspectRatio,
                capturedInLandscape = session.capturedInLandscape,
                signatureWatermark = session.signatureWatermark
            )
        }
        result.onSuccess { entity ->
            _dynamicIsland.update { it.copy(savedPhotoId = entity.id) }
        }
        return result
    }

    fun saveAndDismissPrint() {
        if (_dynamicIsland.value.isSavingAction) return
        val wasBorderlessStandard = _dynamicIsland.value.isBorderlessStandardReveal
        viewModelScope.launch {
            _dynamicIsland.update { it.copy(isSavingAction = true, errorMessage = null) }
            val result = ensureCurrentPrintSaved()
            result.onSuccess {
                soundAndHaptics.playDevelopComplete()
                resetIslandToExpanded(discardUnsavedFile = false)
                _uiState.update {
                    it.copy(
                        statusBanner = if (wasBorderlessStandard) {
                            "Standard photo saved to Print Box"
                        } else {
                            "Polaroid print saved to Print Box"
                        }
                    )
                }
            }.onFailure { err ->
                _dynamicIsland.update {
                    it.copy(
                        isSavingAction = false,
                        errorMessage = err.message ?: "Failed to save print."
                    )
                }
            }
        }
    }

    fun saveAndOpenEditor(onOpenEditor: (Long) -> Unit) {
        if (_dynamicIsland.value.isSavingAction) return
        viewModelScope.launch {
            _dynamicIsland.update { it.copy(isSavingAction = true, errorMessage = null) }
            val result = ensureCurrentPrintSaved()
            result.onSuccess { entity ->
                soundAndHaptics.playButtonTap()
                resetIslandToExpanded(discardUnsavedFile = false)
                onOpenEditor(entity.id)
            }.onFailure { err ->
                _dynamicIsland.update {
                    it.copy(
                        isSavingAction = false,
                        errorMessage = err.message ?: "Could not open editor."
                    )
                }
            }
        }
    }

    fun saveAndSharePrint(onShareIntentReady: (Intent) -> Unit) {
        if (_dynamicIsland.value.isSavingAction) return
        viewModelScope.launch {
            _dynamicIsland.update { it.copy(isSavingAction = true, errorMessage = null) }
            val result = ensureCurrentPrintSaved()
            _dynamicIsland.update { it.copy(isSavingAction = false) }
            result.onSuccess { entity ->
                soundAndHaptics.playButtonTap()
                val intent = photoRepository.buildShareIntent(entity)
                if (intent != null) {
                    onShareIntentReady(intent)
                } else {
                    _dynamicIsland.update { it.copy(errorMessage = "Unable to prepare share file.") }
                }
            }.onFailure { err ->
                _dynamicIsland.update {
                    it.copy(errorMessage = err.message ?: "Failed to save print for sharing.")
                }
            }
        }
    }

    fun retakePrint() {
        soundAndHaptics.playButtonTap()
        val session = _dynamicIsland.value
        val discardFile = session.savedPhotoId == null &&
            (session.capturePath.isNotBlank() || session.stripPanels.isNotEmpty())
        resetIslandToExpanded(discardUnsavedFile = discardFile)
    }

    private fun resetIslandToExpanded(discardUnsavedFile: Boolean) {
        developLoopJob?.cancel()
        developLoopJob = null
        val old = _dynamicIsland.value
        val pathsToDiscard = if (discardUnsavedFile) {
            buildSet {
                if (old.capturePath.isNotBlank()) add(old.capturePath)
                old.stripPanels.forEach { if (it.originalPath.isNotBlank()) add(it.originalPath) }
            }
        } else {
            emptySet()
        }

        val currentState = _uiState.value
        _dynamicIsland.value = DynamicIslandSession(
            stage = DynamicIslandStage.EXPANDED,
            format = currentState.selectedFormat,
            standardAspectRatio = currentState.standardAspectRatio,
            filter = currentState.selectedFilter,
            presetId = currentState.selectedPresetId,
            stripCaptureMode = currentState.stripCaptureMode,
            tripleShotCapturedCount = currentState.tripleShotCapturedCount
        )

        if (pathsToDiscard.isNotEmpty()) {
            viewModelScope.launch {
                pathsToDiscard.forEach { path ->
                    photoRepository.discardCaptureFile(path)
                }
            }
        }
    }

    // --- Camera Hardware Controls & Dual Strip Management ---

    fun selectFormat(format: PhotoFormat) {
        val current = _uiState.value
        if (format == current.selectedFormat) return
        if (format != PhotoFormat.VERTICAL_STRIP && current.hasUnfinishedTripleShot) {
            soundAndHaptics.playButtonTap()
            _uiState.update {
                it.copy(pendingStripDiscardAction = PendingStripDiscardAction.SwitchFormat(format))
            }
            return
        }
        applyFormatChange(format)
    }

    private fun applyFormatChange(format: PhotoFormat) {
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                selectedFormat = format,
                hasFormatBeenManuallyChanged = true,
                pendingStripDiscardAction = null
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) {
                val cur = _uiState.value
                it.copy(
                    format = format,
                    standardAspectRatio = cur.standardAspectRatio,
                    stripCaptureMode = cur.stripCaptureMode,
                    tripleShotCapturedCount = cur.tripleShotCapturedCount
                )
            } else it
        }
        viewModelScope.launch {
            settingsRepository.setDefaultFormat(format)
        }
    }

    /**
     * Switches the active Standard-mode photographic aspect ratio cleanly and persists it
     * without altering the active physical lens, active film preset, zoom level, or camera session.
     */
    fun selectStandardAspectRatio(ratio: StandardAspectRatio) {
        val current = _uiState.value
        if (ratio == current.standardAspectRatio) return
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                standardAspectRatio = ratio,
                hasStandardRatioBeenManuallyChanged = true
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) {
                it.copy(standardAspectRatio = ratio)
            } else it
        }
        viewModelScope.launch {
            settingsRepository.setStandardAspectRatio(ratio)
        }
    }

    fun selectStripCaptureMode(mode: StripCaptureMode) {
        val current = _uiState.value
        if (mode == current.stripCaptureMode) return
        if (mode == StripCaptureMode.SINGLE_SHOT && current.hasUnfinishedTripleShot) {
            soundAndHaptics.playButtonTap()
            _uiState.update {
                it.copy(pendingStripDiscardAction = PendingStripDiscardAction.SwitchStripMode(mode))
            }
            return
        }
        applyStripCaptureModeChange(mode)
    }

    private fun applyStripCaptureModeChange(mode: StripCaptureMode) {
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                stripCaptureMode = mode,
                hasStripModeBeenManuallyChanged = true,
                activeRetakeSlotIndex = null,
                pendingStripDiscardAction = null
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) {
                it.copy(
                    stripCaptureMode = mode,
                    tripleShotCapturedCount = _uiState.value.tripleShotCapturedCount
                )
            } else it
        }
        viewModelScope.launch {
            settingsRepository.setStripCaptureMode(mode)
        }
    }

    /**
     * Retakes the most recently captured Triple Shot slot and removes its temporary file.
     */
    fun retakeLastTripleShot() {
        val current = _uiState.value
        if (current.isCapturing) return
        val lastIndex = current.tripleShotSlots.indexOfLast { it != null }
        if (lastIndex < 0) return

        soundAndHaptics.playButtonTap()
        val removedPath = current.tripleShotSlots[lastIndex]?.panel?.originalPath
        val updatedSlots = current.tripleShotSlots.toMutableList().apply {
            this[lastIndex] = null
        }
        val remainingCount = updatedSlots.count { it != null }
        _uiState.update {
            it.copy(
                tripleShotSlots = updatedSlots,
                activeRetakeSlotIndex = null,
                statusBanner = "Shot ${lastIndex + 1} cleared — ready to retake"
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) it.copy(tripleShotCapturedCount = remainingCount) else it
        }
        persistUnfinishedTripleShot(updatedSlots)
        if (!removedPath.isNullOrBlank()) {
            viewModelScope.launch { photoRepository.discardCaptureFile(removedPath) }
        }
    }

    /**
     * Toggles targeting a specific captured slot (0, 1, or 2) so the next manual shutter press
     * replaces only that slot without touching the other captured shots.
     */
    fun toggleRetakeTripleShotSlot(slotIndex: Int) {
        val current = _uiState.value
        if (slotIndex !in 0..2 || current.isCapturing) return
        if (current.tripleShotSlots.getOrNull(slotIndex) == null) return
        soundAndHaptics.playButtonTap()
        val nextTarget = if (current.activeRetakeSlotIndex == slotIndex) null else slotIndex
        _uiState.update {
            it.copy(
                activeRetakeSlotIndex = nextTarget,
                statusBanner = if (nextTarget != null) "Next shutter will retake shot ${slotIndex + 1}" else null
            )
        }
    }

    fun requestRestartTripleShot() {
        val current = _uiState.value
        if (current.tripleShotCapturedCount == 0 || current.isCapturing) return
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(pendingStripDiscardAction = PendingStripDiscardAction.RestartStrip) }
    }

    fun requestCancelTripleShot() {
        val current = _uiState.value
        if (current.tripleShotCapturedCount == 0 || current.isCapturing) return
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(pendingStripDiscardAction = PendingStripDiscardAction.CancelStrip) }
    }

    fun dismissPendingStripDiscard() {
        _uiState.update { it.copy(pendingStripDiscardAction = null) }
    }

    fun confirmPendingStripDiscard() {
        val current = _uiState.value
        val pending = current.pendingStripDiscardAction ?: return
        soundAndHaptics.playButtonTap()

        val tempPaths = current.tripleShotSlots.mapNotNull { it?.panel?.originalPath }
        val clearedSlots = listOf<TripleShotSlot?>(null, null, null)
        _uiState.update {
            it.copy(
                tripleShotSlots = clearedSlots,
                activeRetakeSlotIndex = null,
                pendingStripDiscardAction = null
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) it.copy(tripleShotCapturedCount = 0) else it
        }
        viewModelScope.launch {
            settingsRepository.setUnfinishedTripleShotJson("")
            tempPaths.forEach { path -> photoRepository.discardCaptureFile(path) }
        }

        when (pending) {
            is PendingStripDiscardAction.SwitchFormat -> applyFormatChange(pending.targetFormat)
            is PendingStripDiscardAction.SwitchStripMode -> applyStripCaptureModeChange(pending.targetMode)
            PendingStripDiscardAction.RestartStrip -> {
                _uiState.update { it.copy(statusBanner = "Triple Shot strip restarted (0/3)") }
            }
            PendingStripDiscardAction.CancelStrip -> {
                _uiState.update { it.copy(statusBanner = "Unfinished Triple Shot strip discarded") }
            }
        }
    }

    fun selectFilter(filter: FilmFilter) {
        selectPreset(PresetRegistry.fromLegacyFilter(filter))
    }

    fun selectPreset(preset: FilmPreset) {
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                selectedPresetId = preset.id,
                selectedFilter = preset.legacyFilter,
                hasPresetBeenManuallyChanged = true
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) {
                it.copy(filter = preset.legacyFilter, presetId = preset.id)
            } else it
        }
        viewModelScope.launch {
            settingsRepository.setSelectedCameraPresetId(preset.id)
        }
    }

    /**
     * Smoothly steps to the previous (-1) or next (+1) film preset in the active collection
     * when the user swipes horizontally across the live viewfinder.
     */
    fun stepPreset(delta: Int) {
        val currentSettings = settings.value
        val activeList = PresetRegistry.filterPresets(
            category = _uiState.value.activePresetCategory,
            query = "",
            favoriteIds = currentSettings.favoritePresetIds,
            recentIds = currentSettings.recentPresetIds
        ).let { list ->
            if (list.isEmpty()) PresetRegistry.allPresets
            else if (list.any { it.isNatural }) list
            else listOf(PresetRegistry.naturalPreset) + list
        }
        if (activeList.size <= 1) return
        val curIdx = activeList.indexOfFirst { it.id == _uiState.value.selectedPresetId }
        val nextIdx = if (curIdx < 0) {
            0
        } else {
            Math.floorMod(curIdx + delta, activeList.size)
        }
        selectPreset(activeList[nextIdx])
    }

    fun selectPresetCategory(category: PresetCategory) {
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(activePresetCategory = category) }
    }

    fun updatePresetSearchQuery(query: String) {
        _uiState.update { it.copy(presetSearchQuery = query) }
    }

    fun toggleFavoritePreset(presetId: String) {
        soundAndHaptics.playButtonTap()
        viewModelScope.launch {
            settingsRepository.toggleFavoritePreset(presetId)
        }
    }

    fun toggleFlash() {
        soundAndHaptics.playButtonTap()
        _uiState.update { state ->
            val nextMode = state.flashMode.next()
            val advisory = state.activePhysicalLens?.let { lens ->
                CameraFlashSyncController.assessManualFlashRisk(
                    flashMode = nextMode,
                    controls = state.manualControls,
                    capabilities = lens.capabilities
                ).advisoryMessage
            }
            state.copy(
                flashMode = nextMode,
                statusBanner = advisory ?: state.statusBanner
            )
        }
    }

    fun setFlashMode(mode: CameraFlashMode) {
        soundAndHaptics.playButtonTap()
        _uiState.update { state ->
            val advisory = state.activePhysicalLens?.let { lens ->
                CameraFlashSyncController.assessManualFlashRisk(
                    flashMode = mode,
                    controls = state.manualControls,
                    capabilities = lens.capabilities
                ).advisoryMessage
            }
            state.copy(
                flashMode = mode,
                statusBanner = advisory ?: state.statusBanner
            )
        }
    }

    fun cycleTimerDuration() {
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                timerDuration = it.timerDuration.next(),
                timerCountdownSeconds = 0
            )
        }
    }

    fun updateTimerCountdown(secondsRemaining: Int) {
        _uiState.update { it.copy(timerCountdownSeconds = secondsRemaining.coerceAtLeast(0)) }
    }

    fun toggleSound() {
        val next = !settings.value.soundEnabled
        soundAndHaptics.soundEnabled = next
        if (next) soundAndHaptics.playButtonTap()
        viewModelScope.launch {
            settingsRepository.setSoundEnabled(next)
        }
    }

    fun updateDiscoveredCameras(
        cameras: List<CameraDeviceDescriptor>,
        active: CameraDeviceDescriptor?
    ) {
        _uiState.update { state ->
            val resolvedLens = when (active?.facing) {
                CameraFacingKind.FRONT -> CameraSelector.LENS_FACING_FRONT
                CameraFacingKind.BACK -> CameraSelector.LENS_FACING_BACK
                else -> state.lensFacing
            }
            state.copy(
                availableCameras = cameras,
                activeCamera = active,
                lensFacing = resolvedLens,
                cameraUnavailableError = if (active != null) null else state.cameraUnavailableError
            )
        }
    }

    fun clearActiveCameraState() {
        hardwareStateStore?.updateActiveLens(null)
        _uiState.update {
            it.copy(
                activeCamera = null,
                availableCameras = emptyList(),
                activePhysicalLens = null,
                hardwareProfile = null,
                isSwitchingLens = false,
                isCapturing = false,
                timerCountdownSeconds = 0
            )
        }
    }

    fun selectCameraById(cameraId: String) {
        soundAndHaptics.playButtonTap()
        _uiState.update { state ->
            val target = state.availableCameras.firstOrNull { it.cameraId == cameraId }
            val nextLens = when (target?.facing) {
                CameraFacingKind.FRONT -> CameraSelector.LENS_FACING_FRONT
                CameraFacingKind.BACK -> CameraSelector.LENS_FACING_BACK
                else -> state.lensFacing
            }
            state.copy(
                preferredCameraId = cameraId,
                lensFacing = nextLens,
                zoomRatio = 1f,
                exposureIndex = 0,
                cameraUnavailableError = null
            )
        }
        if (BuildConfig.DEBUG && settings.value.cameraTestingModeEnabled) {
            viewModelScope.launch {
                settingsRepository.setSelectedTestCameraId(cameraId)
            }
        }
    }

    // --- Universal Native Hardware Camera2 & Optical Lens Switching ---

    fun onHardwareProfileDiscovered(profile: DeviceHardwareProfile) {
        hardwareStateStore?.updateProfile(profile)
        _uiState.update { state ->
            val restricted = state.restrictedLensIds
            val validAll = profile.allLenses.filter { it.isVerifiedForSelector && it.id !in restricted }

            // Respect debug Camera Testing Mode preferred camera ID strictly inside emulator environments
            val testCameraId = if (BuildConfig.DEBUG && profile.isEmulator && settings.value.cameraTestingModeEnabled) {
                settings.value.selectedTestCameraId
            } else {
                null
            }

            val retained = state.activePhysicalLens?.let { prev ->
                validAll.firstOrNull { it.id == prev.id }
            }

            val facingFallback = if (state.lensFacing == CameraSelector.LENS_FACING_FRONT) {
                profile.verifiedFrontLenses.firstOrNull { it.id !in restricted }
                    ?: profile.primaryRearLens?.takeIf { it.id !in restricted }
            } else {
                profile.primaryRearLens?.takeIf { it.id !in restricted }
                    ?: profile.verifiedFrontLenses.firstOrNull { it.id !in restricted }
            }

            val resolved = when {
                testCameraId != null -> validAll.firstOrNull {
                    it.physicalCameraId == testCameraId || it.openCameraId == testCameraId
                } ?: retained
                retained != null -> retained
                else -> null
            } ?: facingFallback
                ?: profile.verifiedExternalLenses.firstOrNull { it.id !in restricted }
                ?: validAll.firstOrNull()

            val legacyList = validAll.map { it.toLegacyDescriptor(profile.isEmulator) }
            val activeLegacy = resolved?.toLegacyDescriptor(profile.isEmulator)
            val resolvedLensFacing = when (resolved?.facing) {
                CameraFacingKind.FRONT -> CameraSelector.LENS_FACING_FRONT
                CameraFacingKind.BACK -> CameraSelector.LENS_FACING_BACK
                else -> state.lensFacing
            }
            val caps = resolved?.capabilities
            val nextManual = state.manualControls.copy(
                exposureIndex = if (caps != null && caps.supportsExposureCompensation) {
                    state.manualControls.exposureIndex.coerceIn(
                        caps.aeCompensationRange.lower,
                        caps.aeCompensationRange.upper
                    )
                } else 0,
                captureRawDng = state.manualControls.captureRawDng && (caps?.supportsRawDng == true),
                preferHeif = state.manualControls.preferHeif && (caps?.supportsHeif == true),
                useMaxResolutionMode = state.manualControls.useMaxResolutionMode && (caps?.supportsUltraHighResolution == true),
                selectedOpticalFocalLengthMm = if (resolved?.isVariableOpticalZoom == true) {
                    resolved.primaryFocalLengthMm
                } else null
            )

            hardwareStateStore?.updateActiveLens(resolved)
            val resolvedFacing = resolved?.facing ?: state.activeFacingKind
            val zoomRange = profile.zoomRangeForFacing(
                facing = resolvedFacing,
                zoomMode = state.zoomMode,
                restrictedLensIds = restricted
            )
            val initialMag = resolved?.opticalMagnification ?: 1f
            val clampedInitialZoom = initialMag.coerceIn(zoomRange.minZoom, zoomRange.maxZoom)
            state.copy(
                hardwareProfile = profile,
                activePhysicalLens = resolved,
                availableCameras = legacyList,
                activeCamera = activeLegacy,
                lensFacing = resolvedLensFacing,
                minExposureIndex = caps?.aeCompensationRange?.lower ?: 0,
                maxExposureIndex = caps?.aeCompensationRange?.upper ?: 0,
                exposureStepEv = caps?.aeCompensationStepEv ?: 0.5f,
                exposureIndex = nextManual.exposureIndex,
                manualControls = nextManual,
                zoomRatio = clampedInitialZoom,
                minZoomRatio = zoomRange.minZoom,
                maxZoomRatio = zoomRange.maxZoom,
                sensorRelativeZoom = 1f,
                useLogicalZoom = resolved?.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
                activeZoomKind = ActiveZoomKind.OPTICAL,
                effectiveEquivalentFocalMm = resolved?.equivalentFocalLengthMm,
                zoomSelectionReason = resolved?.let { "Native optical ${it.summaryTitle}" }.orEmpty(),
                isZoomDialExpanded = false,
                cameraUnavailableError = if (resolved != null) null else state.cameraUnavailableError
            )
        }
    }

    fun selectPhysicalLens(lens: PhysicalCameraLens) {
        val current = _uiState.value
        if (current.isCapturing) return
        if (!lens.isVerifiedForSelector || lens.id in current.restrictedLensIds) return

        // If the same lens is already active, just reset digital crop back to 1.0x native optical
        if (current.activePhysicalLens?.id == lens.id) {
            if (current.sensorRelativeZoom > 1.01f || current.activeZoomKind != ActiveZoomKind.OPTICAL) {
                soundAndHaptics.playButtonTap()
                val nativeZoom = lens.opticalMagnification.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
                _uiState.update { state ->
                    state.copy(
                        zoomRatio = nativeZoom,
                        sensorRelativeZoom = 1f,
                        useLogicalZoom = lens.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
                        activeZoomKind = ActiveZoomKind.OPTICAL,
                        effectiveEquivalentFocalMm = lens.equivalentFocalLengthMm,
                        zoomSelectionReason = "Native optical ${lens.summaryTitle}"
                    )
                }
            }
            return
        }

        soundAndHaptics.playButtonTap()
        lastLensSwitchElapsedMs = clockMs()
        hardwareStateStore?.updateActiveLens(lens)
        val sameLogicalZoomSwitch =
            current.activePhysicalLens?.openCameraId == lens.openCameraId &&
                current.activePhysicalLens.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED &&
                lens.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED
        _uiState.update { state ->
            val caps = lens.capabilities
            val nextFacing = when (lens.facing) {
                CameraFacingKind.FRONT -> CameraSelector.LENS_FACING_FRONT
                CameraFacingKind.BACK -> CameraSelector.LENS_FACING_BACK
                else -> state.lensFacing
            }
            val resetControls = ManualCameraControls(
                oisEnabled = caps.supportsOis && state.manualControls.oisEnabled,
                captureRawDng = caps.supportsRawDng && state.manualControls.captureRawDng,
                preferHeif = caps.supportsHeif && state.manualControls.preferHeif,
                useMaxResolutionMode = caps.supportsUltraHighResolution && state.manualControls.useMaxResolutionMode,
                selectedOpticalFocalLengthMm = if (lens.isVariableOpticalZoom) lens.primaryFocalLengthMm else null
            )
            val zoomRange = state.hardwareProfile?.zoomRangeForFacing(
                facing = lens.facing,
                zoomMode = state.zoomMode,
                restrictedLensIds = state.restrictedLensIds
            )
            val nativeMag = lens.opticalMagnification.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            val fallbackMax = if (lens.isVariableOpticalZoom) {
                (lens.maxOpticalFocalLengthMm / lens.minOpticalFocalLengthMm.coerceAtLeast(0.1f))
                    .coerceIn(1f, HybridZoomEngine.MAX_OVERALL_ZOOM)
            } else 1f
            state.copy(
                activePhysicalLens = lens,
                activeCamera = lens.toLegacyDescriptor(state.hardwareProfile?.isEmulator == true),
                lensFacing = nextFacing,
                isSwitchingLens = !sameLogicalZoomSwitch,
                cameraEngineState = if (sameLogicalZoomSwitch) CameraEngineState.PREVIEW_READY else CameraEngineState.LENS_SWITCHING,
                tapFocusTelemetry = TapFocusTelemetry(),
                zoomRatio = nativeMag,
                minZoomRatio = zoomRange?.minZoom ?: 1f,
                maxZoomRatio = (zoomRange?.maxZoom ?: fallbackMax).coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM),
                sensorRelativeZoom = 1f,
                useLogicalZoom = lens.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
                activeZoomKind = ActiveZoomKind.OPTICAL,
                effectiveEquivalentFocalMm = lens.equivalentFocalLengthMm,
                zoomSelectionReason = "Native optical ${lens.summaryTitle}",
                isZoomDialExpanded = if (lens.facing != state.activeFacingKind) false else state.isZoomDialExpanded,
                exposureIndex = 0,
                minExposureIndex = caps.aeCompensationRange.lower,
                maxExposureIndex = caps.aeCompensationRange.upper,
                exposureStepEv = caps.aeCompensationStepEv,
                manualControls = resetControls,
                verificationState = LensVerificationState(
                    requestedLensId = lens.id,
                    requestedPhysicalId = lens.physicalCameraId,
                    status = lens.verificationStatus,
                    detailMessage = "Switching to ${lens.summaryTitle}…",
                    requestedZoomRatio = nativeMag,
                    effectiveZoomRatio = nativeMag,
                    activeZoomKind = ActiveZoomKind.OPTICAL,
                    effectiveEquivalentFocalMm = lens.equivalentFocalLengthMm
                ),
                cameraUnavailableError = null
            )
        }
    }

    fun onLensOpening(lens: PhysicalCameraLens) {
        _uiState.update { state ->
            if (state.activePhysicalLens?.id == lens.id) {
                state.copy(
                    isSwitchingLens = true,
                    cameraEngineState = CameraEngineState.LENS_SWITCHING,
                    tapFocusTelemetry = TapFocusTelemetry()
                )
            } else {
                state
            }
        }
    }

    fun onLensStreamReady(lens: PhysicalCameraLens, stillSize: Size? = null) {
        hardwareStateStore?.updateActiveLens(lens)
        val sensorLongOverShort = stillSize
            ?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { size ->
                val longSide = maxOf(size.width, size.height).toFloat()
                val shortSide = minOf(size.width, size.height).toFloat()
                (longSide / shortSide).coerceIn(1f, 2.4f)
            }
        _uiState.update { state ->
            val updatedSensorRatio = sensorLongOverShort ?: state.activeNativeSensorAspectRatio
            if (state.activePhysicalLens?.id == lens.id) {
                state.copy(
                    isSwitchingLens = false,
                    cameraEngineState = CameraEngineState.PREVIEW_READY,
                    cameraUnavailableError = null,
                    activeNativeSensorAspectRatio = updatedSensorRatio
                )
            } else {
                state.copy(
                    isSwitchingLens = false,
                    activeNativeSensorAspectRatio = updatedSensorRatio
                )
            }
        }
    }

    fun onEngineStateChanged(engineState: CameraEngineState) {
        _uiState.update { state ->
            if (state.cameraEngineState == engineState) state
            else state.copy(cameraEngineState = engineState)
        }
    }

    fun onTapFocusStatusChanged(telemetry: TapFocusTelemetry) {
        _uiState.update { state ->
            // Ignore stale focus status packets from earlier requests
            if (telemetry.requestId != 0L &&
                state.tapFocusTelemetry.requestId > telemetry.requestId &&
                telemetry.status != TapFocusStatus.IDLE
            ) {
                state
            } else {
                state.copy(tapFocusTelemetry = telemetry)
            }
        }
    }

    fun onLensVerificationUpdated(verification: LensVerificationState) {
        hardwareStateStore?.updateVerification(verification)
        _uiState.update { state ->
            state.copy(
                verificationState = verification,
                activeZoomKind = if (state.hardwareProfile != null) verification.activeZoomKind else state.activeZoomKind
            )
        }
    }

    fun onFlashDiagnosticsUpdated(diagnostics: FlashCaptureDiagnostics) {
        hardwareStateStore?.updateFlashDiagnostics(diagnostics)
    }

    /**
     * Invoked when the OEM HAL rejects direct physical stream routing for a sub-camera.
     * Strictly removes the restricted lens from the optical selector and falls back cleanly
     * to the verified primary sensor without ever simulating optical zoom.
     */
    fun onLensFallbackRestricted(restrictedLens: PhysicalCameraLens, reason: String) {
        hardwareStateStore?.recordSessionError(
            cameraId = restrictedLens.physicalCameraId,
            lensSummary = restrictedLens.summaryTitle,
            message = reason
        )
        _uiState.update { state ->
            val updatedRestricted = state.restrictedLensIds + restrictedLens.id
            val profile = state.hardwareProfile
            val fallbackLens = profile?.primaryRearLens?.takeIf { it.id !in updatedRestricted }
                ?: profile?.allLenses?.firstOrNull {
                    it.isVerifiedForSelector && it.id !in updatedRestricted
                }
            hardwareStateStore?.updateActiveLens(fallbackLens)
            state.copy(
                restrictedLensIds = updatedRestricted,
                activePhysicalLens = fallbackLens,
                isSwitchingLens = false,
                statusBanner = "${restrictedLens.summaryTitle} restricted by device HAL; switched to ${fallbackLens?.summaryTitle ?: "primary sensor"}."
            )
        }
    }

    fun onSessionConfigurationError(lens: PhysicalCameraLens, error: String) {
        hardwareStateStore?.recordSessionError(
            cameraId = lens.physicalCameraId,
            lensSummary = lens.summaryTitle,
            message = error
        )
    }

    /**
     * Developer-only UI selection handler for Emulator Preview Mode.
     * Updates ONLY the demonstration selector state for layout/animation testing;
     * never alters [activePhysicalLens], Camera2 sensor routing, or EXIF metadata.
     */
    fun selectEmulatorDemoLens(demoLens: EmulatorDemoLens) {
        if (!_uiState.value.isEmulatorLensDemoActive) return
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(selectedEmulatorDemoLensId = demoLens.id) }
    }

    fun toggleLensDisplayMode() {
        val next = if (_uiState.value.lensDisplayMode == LensDisplayMode.MAGNIFICATION) {
            LensDisplayMode.FOCAL_LENGTH_MM
        } else {
            LensDisplayMode.MAGNIFICATION
        }
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(lensDisplayMode = next) }
        viewModelScope.launch {
            settingsRepository.setLensDisplayMode(next)
        }
    }

    fun toggleProControls() {
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(showProControls = !it.showProControls) }
    }

    fun updateManualControls(controls: ManualCameraControls) {
        _uiState.update { state ->
            state.copy(
                manualControls = controls,
                exposureIndex = controls.exposureIndex
            )
        }
    }

    fun resetManualControls() {
        soundAndHaptics.playButtonTap()
        val lens = _uiState.value.activePhysicalLens
        _uiState.update { state ->
            state.copy(
                manualControls = ManualCameraControls(
                    oisEnabled = lens?.capabilities?.supportsOis == true,
                    selectedOpticalFocalLengthMm = if (lens?.isVariableOpticalZoom == true) {
                        lens.primaryFocalLengthMm
                    } else null
                ),
                exposureIndex = 0
            )
        }
    }

    fun updateVariableOpticalFocalLength(focalMm: Float) {
        val lens = _uiState.value.activePhysicalLens ?: return
        if (!lens.isVariableOpticalZoom || !focalMm.isFinite()) return
        val maxAllowedFocalFor10x = if (lens.opticalMagnification > 0.1f) {
            lens.primaryFocalLengthMm * (HybridZoomEngine.MAX_OVERALL_ZOOM / lens.opticalMagnification)
        } else {
            lens.maxOpticalFocalLengthMm
        }
        val upperFocal = minOf(lens.maxOpticalFocalLengthMm, maxAllowedFocalFor10x)
            .coerceAtLeast(lens.minOpticalFocalLengthMm)
        val clamped = focalMm.coerceIn(lens.minOpticalFocalLengthMm, upperFocal)
        val effectiveMag = (lens.opticalMagnification * (clamped / lens.primaryFocalLengthMm.coerceAtLeast(0.1f)))
            .coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
        _uiState.update { state ->
            state.copy(
                zoomRatio = effectiveMag,
                manualControls = state.manualControls.copy(selectedOpticalFocalLengthMm = clamped)
            )
        }
    }

    fun flipCamera() {
        val current = _uiState.value
        val profile = current.hardwareProfile
        if (profile != null) {
            val restricted = current.restrictedLensIds
            val facingOrder = buildList {
                profile.primaryRearLens?.takeIf { it.id !in restricted }?.let { add(it) }
                profile.verifiedFrontLenses
                    .filter { it.id !in restricted }
                    .minByOrNull { kotlin.math.abs(it.opticalMagnification - 1f) }
                    ?.let { add(it) }
                profile.verifiedExternalLenses.firstOrNull { it.id !in restricted }?.let { add(it) }
            }
            if (facingOrder.size > 1) {
                val curFacing = current.activeFacingKind
                val curIdx = facingOrder.indexOfFirst { it.facing == curFacing }
                val nextLens = facingOrder[(curIdx + 1) % facingOrder.size]
                selectPhysicalLens(nextLens)
                return
            } else if (facingOrder.size == 1) {
                soundAndHaptics.playButtonTap()
                _uiState.update {
                    it.copy(statusBanner = "Only one camera facing detected (${facingOrder.first().summaryTitle})")
                }
                return
            }
        }

        val available = current.availableCameras

        if (available.size > 1) {
            val nextDevice = CameraHardwareInspector.nextCameraInCycle(
                available = available,
                currentCameraId = current.activeCamera?.cameraId ?: current.preferredCameraId
            ) ?: return
            selectCameraById(nextDevice.cameraId)
            return
        }

        if (available.size == 1) {
            soundAndHaptics.playButtonTap()
            _uiState.update {
                it.copy(statusBanner = "Only one camera input detected (${available.first().displayLabel})")
            }
            return
        }

        soundAndHaptics.playButtonTap()
        _uiState.update {
            val nextLens = if (it.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            it.copy(
                lensFacing = nextLens,
                preferredCameraId = null,
                zoomRatio = 1f,
                exposureIndex = 0,
                cameraUnavailableError = null
            )
        }
    }

    fun updateExposureBounds(minIndex: Int, maxIndex: Int, stepEv: Float) {
        _uiState.update {
            it.copy(
                minExposureIndex = minIndex,
                maxExposureIndex = maxIndex,
                exposureStepEv = stepEv.takeIf { s -> s > 0f } ?: 0.5f,
                exposureIndex = it.exposureIndex.coerceIn(minIndex, maxIndex)
            )
        }
    }

    fun adjustExposureStep(deltaSteps: Int) {
        val current = _uiState.value
        if (!current.supportsExposureCompensation) return
        val next = (current.exposureIndex + deltaSteps)
            .coerceIn(current.minExposureIndex, current.maxExposureIndex)
        if (next != current.exposureIndex) {
            soundAndHaptics.playButtonTap()
            _uiState.update {
                it.copy(
                    exposureIndex = next,
                    manualControls = it.manualControls.copy(
                        exposureIndex = next,
                        manualIso = null,
                        manualExposureTimeNs = null
                    )
                )
            }
        }
    }

    fun toggleMirrorFrontCamera() {
        val next = !settings.value.mirrorFrontCamera
        soundAndHaptics.playButtonTap()
        viewModelScope.launch {
            settingsRepository.setMirrorFrontCamera(next)
        }
    }

    fun setZoomMode(mode: CameraZoomMode) {
        soundAndHaptics.playButtonTap()
        pendingLocalZoomMode = mode
        hardwareStateStore?.updateZoomMode(mode)
        _uiState.update { state ->
            val range = state.hardwareProfile?.zoomRangeForFacing(
                facing = state.activeFacingKind,
                zoomMode = mode,
                restrictedLensIds = state.restrictedLensIds
            )
            val nextZoom = if (mode == CameraZoomMode.OPTICAL_ONLY) {
                state.activePhysicalLens?.opticalMagnification ?: 1f
            } else if (range != null) {
                state.zoomRatio.coerceIn(range.minZoom, range.maxZoom)
            } else {
                state.zoomRatio
            }
            state.copy(
                zoomMode = mode,
                minZoomRatio = range?.minZoom ?: state.minZoomRatio,
                maxZoomRatio = range?.maxZoom ?: state.maxZoomRatio,
                zoomRatio = nextZoom,
                sensorRelativeZoom = if (mode == CameraZoomMode.OPTICAL_ONLY) 1f else state.sensorRelativeZoom,
                activeZoomKind = if (mode == CameraZoomMode.OPTICAL_ONLY) ActiveZoomKind.OPTICAL else state.activeZoomKind,
                effectiveEquivalentFocalMm = if (mode == CameraZoomMode.OPTICAL_ONLY) {
                    state.activePhysicalLens?.equivalentFocalLengthMm
                } else {
                    state.effectiveEquivalentFocalMm
                },
                isZoomDialExpanded = if (mode == CameraZoomMode.OPTICAL_ONLY) false else state.isZoomDialExpanded
            )
        }
        viewModelScope.launch {
            settingsRepository.setZoomMode(mode)
        }
    }

    fun toggleZoomDialExpanded() {
        if (!_uiState.value.supportsZoom) return
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(isZoomDialExpanded = !it.isZoomDialExpanded) }
    }

    fun collapseZoomDial() {
        if (_uiState.value.isZoomDialExpanded) {
            _uiState.update { it.copy(isZoomDialExpanded = false) }
        }
    }

    /**
     * Selects a quick-tap zoom stop (native optical lens OR supported digital/hybrid stop).
     */
    fun selectZoomStop(stop: ZoomStopOption) {
        val state = _uiState.value
        if (state.isCapturing) return
        val profile = state.hardwareProfile ?: return

        if (stop.nativeLensId != null) {
            val targetLens = profile.allLenses.firstOrNull { it.id == stop.nativeLensId }
            if (targetLens != null && targetLens.isVerifiedForSelector && targetLens.id !in state.restrictedLensIds) {
                selectPhysicalLens(targetLens)
                return
            }
        }
        selectZoomLevel(targetZoom = stop.magnification, playFeedback = true)
    }

    /**
     * Intelligent Optical-First Hybrid Zoom selection for any continuous or tapped magnification.
     * Automatically selects the highest-detail physical sensor with hysteresis and updates either
     * the live sensor zoom ratio (no session restart) or switches physical sensors seamlessly
     * while preserving the active film preset, frame format, and aspect ratio.
     */
    fun selectZoomLevel(targetZoom: Float, playFeedback: Boolean = false) {
        if (!targetZoom.isFinite() || targetZoom <= 0f) return
        val state = _uiState.value
        if (state.isCapturing) return

        val profile = state.hardwareProfile
        if (profile == null) {
            if (!state.supportsZoom) return
            _uiState.update {
                val safeMax = it.maxZoomRatio.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
                it.copy(
                    maxZoomRatio = safeMax,
                    zoomRatio = HybridZoomEngine.clampOverallZoom(targetZoom, it.minZoomRatio, safeMax)
                )
            }
            return
        }

        if (state.zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            val activeLens = state.activePhysicalLens ?: return
            if (!activeLens.isVariableOpticalZoom) return
            val minMag = activeLens.opticalMagnification * (activeLens.minOpticalFocalLengthMm / activeLens.primaryFocalLengthMm.coerceAtLeast(0.1f))
            val ratio = (targetZoom / minMag.coerceAtLeast(0.1f)).coerceAtLeast(1f)
            updateVariableOpticalFocalLength(activeLens.minOpticalFocalLengthMm * ratio)
            return
        }

        val nowMs = clockMs()
        val msSinceLastSwitch = if (lastLensSwitchElapsedMs > 0L) {
            (nowMs - lastLensSwitchElapsedMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val decision = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = targetZoom,
            profile = profile,
            facing = state.activeFacingKind,
            zoomMode = state.zoomMode,
            currentLens = state.activePhysicalLens,
            currentZoom = state.zoomRatio,
            sceneTelemetry = state.verificationState.sceneTelemetry,
            restrictedLensIds = state.restrictedLensIds,
            msSinceLastLensSwitch = msSinceLastSwitch
        ) ?: return

        if (playFeedback) soundAndHaptics.playButtonTap()
        hardwareStateStore?.updateZoomDecision(decision)

        val switchingPhysicalSensor = state.activePhysicalLens?.id != decision.selectedLens.id
        val sameLogicalZoomSwitch = switchingPhysicalSensor &&
            state.activePhysicalLens?.openCameraId == decision.selectedLens.openCameraId &&
            state.activePhysicalLens.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED &&
            decision.selectedLens.routingMode == com.example.camera.CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED
        if (switchingPhysicalSensor) {
            lastLensSwitchElapsedMs = nowMs
            hardwareStateStore?.updateActiveLens(decision.selectedLens)
        }

        val range = profile.zoomRangeForFacing(
            facing = state.activeFacingKind,
            zoomMode = state.zoomMode,
            restrictedLensIds = state.restrictedLensIds
        )

        _uiState.update { cur ->
            val lens = decision.selectedLens
            val caps = lens.capabilities
            val nextManual = if (switchingPhysicalSensor) {
                ManualCameraControls(
                    oisEnabled = caps.supportsOis && cur.manualControls.oisEnabled,
                    captureRawDng = caps.supportsRawDng && cur.manualControls.captureRawDng,
                    preferHeif = caps.supportsHeif && cur.manualControls.preferHeif,
                    useMaxResolutionMode = caps.supportsUltraHighResolution && cur.manualControls.useMaxResolutionMode,
                    selectedOpticalFocalLengthMm = if (lens.isVariableOpticalZoom) lens.primaryFocalLengthMm else null
                )
            } else {
                cur.manualControls
            }

            cur.copy(
                activePhysicalLens = lens,
                activeCamera = lens.toLegacyDescriptor(profile.isEmulator),
                isSwitchingLens = switchingPhysicalSensor && !sameLogicalZoomSwitch,
                cameraEngineState = when {
                    switchingPhysicalSensor && !sameLogicalZoomSwitch -> CameraEngineState.LENS_SWITCHING
                    else -> cur.cameraEngineState
                },
                tapFocusTelemetry = if (switchingPhysicalSensor) TapFocusTelemetry() else cur.tapFocusTelemetry,
                zoomRatio = decision.effectiveOverallZoom,
                minZoomRatio = range.minZoom,
                maxZoomRatio = range.maxZoom,
                sensorRelativeZoom = decision.sensorRelativeZoom,
                useLogicalZoom = decision.useLogicalMultiCameraZoom,
                activeZoomKind = decision.activeZoomKind,
                effectiveEquivalentFocalMm = decision.effectiveEquivalentFocalMm,
                zoomSelectionReason = decision.selectionReason,
                manualControls = nextManual,
                minExposureIndex = caps.aeCompensationRange.lower,
                maxExposureIndex = caps.aeCompensationRange.upper,
                exposureStepEv = caps.aeCompensationStepEv,
                verificationState = if (switchingPhysicalSensor) {
                    LensVerificationState(
                        requestedLensId = lens.id,
                        requestedPhysicalId = lens.physicalCameraId,
                        status = lens.verificationStatus,
                        detailMessage = decision.selectionReason,
                        requestedZoomRatio = decision.requestedOverallZoom,
                        effectiveZoomRatio = decision.effectiveOverallZoom,
                        activeZoomKind = decision.activeZoomKind,
                        effectiveEquivalentFocalMm = decision.effectiveEquivalentFocalMm,
                        sceneTelemetry = cur.verificationState.sceneTelemetry,
                        selectionReason = decision.selectionReason
                    )
                } else {
                    cur.verificationState.copy(
                        requestedZoomRatio = decision.requestedOverallZoom,
                        effectiveZoomRatio = decision.effectiveOverallZoom,
                        activeZoomKind = decision.activeZoomKind,
                        effectiveEquivalentFocalMm = decision.effectiveEquivalentFocalMm,
                        selectionReason = decision.selectionReason
                    )
                }
            )
        }
    }

    fun updateZoomBounds(minZoom: Float, maxZoom: Float, currentZoom: Float) {
        val safeMin = minZoom.takeIf { it.isFinite() }
            ?.coerceIn(0.25f, HybridZoomEngine.MAX_OVERALL_ZOOM)
            ?: 1f
        val safeMax = maxZoom.takeIf { it.isFinite() }
            ?.coerceIn(safeMin.coerceAtLeast(1f), HybridZoomEngine.MAX_OVERALL_ZOOM)
            ?: safeMin.coerceAtLeast(1f)
        _uiState.update {
            it.copy(
                minZoomRatio = safeMin,
                maxZoomRatio = safeMax,
                zoomRatio = HybridZoomEngine.clampOverallZoom(currentZoom, safeMin, safeMax)
            )
        }
    }

    fun setZoomRatio(zoom: Float) {
        if (!zoom.isFinite()) return
        val state = _uiState.value
        val clampedInput = zoom.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
        if (state.hardwareProfile != null) {
            if (state.zoomMode == CameraZoomMode.OPTICAL_ONLY &&
                state.activePhysicalLens?.isVariableOpticalZoom != true
            ) {
                return
            }
            selectZoomLevel(targetZoom = clampedInput, playFeedback = false)
            return
        }
        _uiState.update {
            val safeMax = it.maxZoomRatio.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            it.copy(
                maxZoomRatio = safeMax,
                zoomRatio = HybridZoomEngine.clampOverallZoom(clampedInput, it.minZoomRatio, safeMax)
            )
        }
    }

    /**
     * Continuous pinch-to-zoom handler:
     * - In [CameraZoomMode.SMART_HYBRID]: smoothly scales magnification across native optical
     *   lenses and hardware-supported digital zoom (for both front & rear cameras), capped at 10×.
     * - In [CameraZoomMode.OPTICAL_ONLY]: strictly disabled for fixed-focal lenses and ONLY
     *   adjusts optical focal length on genuine variable-optical lenses.
     */
    fun scaleZoomBy(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        val state = _uiState.value
        if (state.hardwareProfile != null) {
            if (state.zoomMode == CameraZoomMode.OPTICAL_ONLY) {
                val activeLens = state.activePhysicalLens ?: return
                if (!activeLens.isVariableOpticalZoom) return
                val curFocal = state.manualControls.selectedOpticalFocalLengthMm ?: activeLens.primaryFocalLengthMm
                updateVariableOpticalFocalLength(curFocal * scaleFactor)
                return
            }
            if (!state.supportsZoom) return
            val rangeMax = state.activeZoomRange.maxZoom.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            val targetZoom = HybridZoomEngine.clampOverallZoom(
                zoom = state.zoomRatio * scaleFactor,
                minZoom = state.activeZoomRange.minZoom,
                maxZoom = rangeMax
            )
            if (kotlin.math.abs(targetZoom - state.zoomRatio) < 0.002f) return
            selectZoomLevel(targetZoom = targetZoom, playFeedback = false)
            return
        }
        _uiState.update {
            if (!it.supportsZoom) return@update it
            val safeMax = it.maxZoomRatio.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
            val next = HybridZoomEngine.clampOverallZoom(
                zoom = it.zoomRatio * scaleFactor,
                minZoom = it.minZoomRatio,
                maxZoom = safeMax
            )
            if (kotlin.math.abs(next - it.zoomRatio) < 0.002f) return@update it
            it.copy(maxZoomRatio = safeMax, zoomRatio = next)
        }
    }

    /**
     * Smooth, responsive hardware volume-button zoom step respecting:
     * - RetroGrade's 10× maximum overall zoom ceiling and the active facing's true hardware range.
     * - [CameraZoomMode.OPTICAL_ONLY]: steps strictly between verified optical lenses (or optical focal length).
     * - [CameraZoomMode.SMART_HYBRID]: steps smoothly on a logarithmic progression with gentle milestone snapping.
     */
    fun stepZoomByHardwareButton(zoomIn: Boolean): Boolean {
        val state = _uiState.value
        if (state.isCapturing) return false

        val profile = state.hardwareProfile
        if (profile != null && state.zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            val activeLens = state.activePhysicalLens
            if (activeLens?.isVariableOpticalZoom == true) {
                val curFocal = state.manualControls.selectedOpticalFocalLengthMm ?: activeLens.primaryFocalLengthMm
                val factor = if (zoomIn) 1.15f else 1f / 1.15f
                updateVariableOpticalFocalLength(curFocal * factor)
                soundAndHaptics.playButtonTap()
                return true
            }
            val opticalCandidates = state.visibleOpticalLenses
                .filter {
                    it.lensType != com.example.camera.LensType.MACRO &&
                        it.lensType != com.example.camera.LensType.MONOCHROME &&
                        it.opticalMagnification <= HybridZoomEngine.MAX_OVERALL_ZOOM + 0.05f
                }
                .sortedBy { it.opticalMagnification }
            if (opticalCandidates.size <= 1) return false
            val currentIdx = opticalCandidates.indexOfFirst { it.id == activeLens?.id }
                .takeIf { it >= 0 }
                ?: opticalCandidates.indexOfFirst { kotlin.math.abs(it.opticalMagnification - state.zoomRatio) < 0.15f }
                    .coerceAtLeast(0)
            val nextIdx = (currentIdx + if (zoomIn) 1 else -1).coerceIn(0, opticalCandidates.lastIndex)
            if (nextIdx == currentIdx) return false
            selectPhysicalLens(opticalCandidates[nextIdx])
            return true
        }

        val rangeMin = state.activeZoomRange.minZoom
        val rangeMax = state.activeZoomRange.maxZoom.coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
        if (!state.supportsZoom || rangeMax <= rangeMin + 0.05f) return false

        val current = state.zoomRatio.coerceIn(rangeMin, rangeMax)
        if (zoomIn && current >= rangeMax - 0.02f) return false
        if (!zoomIn && current <= rangeMin + 0.02f) return false

        val factor = if (zoomIn) 1.18f else 1f / 1.18f
        val rawNext = (current * factor).coerceIn(rangeMin, rangeMax)

        // Gently snap to a clean optical/hybrid stop when stepping right next to it
        val milestoneTarget = state.zoomStops
            .map { it.magnification }
            .filter { it in rangeMin..rangeMax }
            .firstOrNull { stopMag ->
                val isInStepDirection = if (zoomIn) stopMag > current + 0.03f else stopMag < current - 0.03f
                isInStepDirection && kotlin.math.abs(rawNext - stopMag) / stopMag.coerceAtLeast(0.5f) <= 0.09f
            }
        val snappedNext = (milestoneTarget ?: rawNext).coerceIn(rangeMin, rangeMax)
        if (kotlin.math.abs(snappedNext - current) < 0.01f) return false

        if (profile != null) {
            selectZoomLevel(targetZoom = snappedNext, playFeedback = true)
        } else {
            soundAndHaptics.playButtonTap()
            _uiState.update {
                it.copy(
                    maxZoomRatio = rangeMax,
                    zoomRatio = snappedNext
                )
            }
        }
        return true
    }

    fun setCameraError(message: String?) {
        _uiState.update {
            it.copy(
                cameraUnavailableError = message,
                isSwitchingLens = false,
                cameraEngineState = if (message != null) CameraEngineState.ERROR_RECOVERY else CameraEngineState.PREVIEW_READY
            )
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun createCaptureOutputFile(): File = photoRepository.createTempCaptureFile()

    fun createRawDngOutputFile(jpegFile: File): File {
        val rawDir = File(jpegFile.parentFile, "raw_dng").apply { mkdirs() }
        val base = jpegFile.nameWithoutExtension
        return File(rawDir, "${base}.dng")
    }

    fun importPhotoFromPicker(uri: Uri, onImported: (Long) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturing = true, statusBanner = null) }
            val result = photoRepository.importFromUri(
                uri = uri,
                format = _uiState.value.selectedFormat,
                showDateStamp = settings.value.showDateStamp,
                presetId = _uiState.value.selectedPresetId,
                standardAspectRatio = _uiState.value.standardAspectRatio
            )
            _uiState.update { it.copy(isCapturing = false) }
            result.onSuccess { entity ->
                soundAndHaptics.playButtonTap()
                onImported(entity.id)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusBanner = err.message ?: "Could not import photo.")
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        developLoopJob?.cancel()
    }

    companion object {
        fun factory(
            photoRepository: PhotoRepository,
            settingsRepository: SettingsRepository,
            imageProcessor: PolaroidImageProcessor,
            soundAndHaptics: SoundAndHapticsEngine,
            performanceManager: PerformanceManager? = null,
            hardwareStateStore: CameraHardwareStateStore? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return CameraViewModel(
                    photoRepository = photoRepository,
                    settingsRepository = settingsRepository,
                    imageProcessor = imageProcessor,
                    soundAndHaptics = soundAndHaptics,
                    performanceManager = performanceManager,
                    hardwareStateStore = hardwareStateStore
                ) as T
            }
        }
    }
}
