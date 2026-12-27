package com.example.ui.camera

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.CameraSelector
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraDeviceDescriptor
import com.example.camera.CameraFacingKind
import com.example.camera.CameraHardwareInspector
import com.example.camera.CameraHardwareStateStore
import com.example.camera.DeviceHardwareProfile
import com.example.camera.EmulatorDemoLens
import com.example.camera.EmulatorDemoLensRegistry
import com.example.camera.LensDisplayMode
import com.example.camera.LensVerificationState
import com.example.camera.ManualCameraControls
import com.example.camera.PhysicalCameraLens
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.UserSettings
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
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

@Immutable
data class CameraUiState(
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val preferredCameraId: String? = null,
    val availableCameras: List<CameraDeviceDescriptor> = emptyList(),
    val activeCamera: CameraDeviceDescriptor? = null,
    val flashEnabled: Boolean = false,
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
    val isSwitchingLens: Boolean = false,
    val showProControls: Boolean = false,
    val manualControls: ManualCameraControls = ManualCameraControls(),
    // Developer-only Emulator Lens Selector Demonstration state (NEVER active on physical phones or release builds)
    val emulatorLensDemoSettingEnabled: Boolean = true,
    val selectedEmulatorDemoLensId: String = EmulatorDemoLensRegistry.defaultLens.id
) {
    val selectedPreset: FilmPreset
        get() = PresetRegistry.findById(selectedPresetId)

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

    /**
     * Hardware-Only Optical Zoom Policy:
     * When running on the Native Hardware Camera2 engine, continuous zoom is enabled ONLY
     * for genuine variable-focal-length optical lenses (never digital zoom).
     */
    val supportsZoom: Boolean
        get() = if (hardwareProfile != null) {
            activePhysicalLens?.isVariableOpticalZoom == true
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
    private val hardwareStateStore: CameraHardwareStateStore? = null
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
                    val nextPreset = if (!state.hasPresetBeenManuallyChanged) {
                        PresetRegistry.findById(userSettings.selectedCameraPresetId)
                    } else {
                        PresetRegistry.findById(state.selectedPresetId)
                    }
                    val nextPreferredId = if (BuildConfig.DEBUG && userSettings.cameraTestingModeEnabled) {
                        userSettings.selectedTestCameraId
                    } else if (BuildConfig.DEBUG && !userSettings.cameraTestingModeEnabled && state.preferredCameraId != null) {
                        // Return to normal camera selection when testing mode is disabled
                        null
                    } else {
                        state.preferredCameraId
                    }
                    state.copy(
                        selectedFormat = nextFormat,
                        selectedPresetId = nextPreset.id,
                        selectedFilter = nextPreset.legacyFilter,
                        preferredCameraId = nextPreferredId,
                        lensDisplayMode = userSettings.lensDisplayMode,
                        emulatorLensDemoSettingEnabled = userSettings.emulatorLensDemoEnabled
                    )
                }
            }
        }
    }

    // --- Dynamic Island Lifecycle & State Machine ---

    fun onCameraScreenResumed() {
        isLifecyclePaused = false
        val current = _dynamicIsland.value
        if (current.stage == DynamicIslandStage.CLOSED) {
            _dynamicIsland.update {
                it.copy(
                    stage = DynamicIslandStage.EXPANDED,
                    format = _uiState.value.selectedFormat,
                    filter = _uiState.value.selectedFilter,
                    presetId = _uiState.value.selectedPresetId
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
        // Recover cleanly if paused mid-shutter delay (e.g. during front screen-flash delay)
        if (_uiState.value.isCapturing || _dynamicIsland.value.stage == DynamicIslandStage.CAPTURING) {
            _uiState.update { it.copy(isCapturing = false, timerCountdownSeconds = 0) }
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
        if (_uiState.value.isCapturing || _uiState.value.timerCountdownSeconds > 0) {
            _uiState.update { it.copy(isCapturing = false, timerCountdownSeconds = 0) }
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
        _uiState.update { it.copy(isCapturing = true) }
        _dynamicIsland.update {
            it.copy(
                stage = DynamicIslandStage.CAPTURING,
                format = _uiState.value.selectedFormat,
                filter = _uiState.value.selectedFilter,
                presetId = _uiState.value.selectedPresetId,
                errorMessage = null
            )
        }
        return true
    }

    /**
     * Receives the real CameraX JPEG file, prepares the graded hardware preview bitmap,
     * and launches the physical Dynamic Island Polaroid ejection sequence.
     */
    fun onRealCaptureSaved(captureFile: File) {
        val chosenFormat = _uiState.value.selectedFormat
        val chosenPreset = _uiState.value.selectedPreset
        val chosenFilter = chosenPreset.legacyFilter
        val showDateStamp = settings.value.showDateStamp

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
                        showDateStamp = showDateStamp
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

            _uiState.update { it.copy(isCapturing = false) }
            _dynamicIsland.value = DynamicIslandSession(
                stage = DynamicIslandStage.EJECTING,
                capturePath = captureFile.absolutePath,
                format = chosenFormat,
                filter = chosenFilter,
                presetId = chosenPreset.id,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                previewBitmap = gradedPreview,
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
                caption = session.caption,
                showDateStamp = currentSettings.showDateStamp
            )
            return photoRepository.saveEditedPhoto(existingId, editState)
        }

        val result = photoRepository.saveCapturedPhoto(
            originalFile = File(session.capturePath),
            format = session.format,
            filter = session.filter,
            frameStyle = session.frameStyle,
            caption = session.caption,
            showDateStamp = currentSettings.showDateStamp,
            autoExportToGallery = currentSettings.autoSaveToDeviceGallery,
            presetId = session.presetId
        )
        result.onSuccess { entity ->
            _dynamicIsland.update { it.copy(savedPhotoId = entity.id) }
        }
        return result
    }

    fun saveAndDismissPrint() {
        if (_dynamicIsland.value.isSavingAction) return
        viewModelScope.launch {
            _dynamicIsland.update { it.copy(isSavingAction = true, errorMessage = null) }
            val result = ensureCurrentPrintSaved()
            result.onSuccess {
                soundAndHaptics.playDevelopComplete()
                resetIslandToExpanded(discardUnsavedFile = false)
                _uiState.update { it.copy(statusBanner = "Polaroid print saved to Print Box") }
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
        val discardFile = session.savedPhotoId == null && session.capturePath.isNotBlank()
        resetIslandToExpanded(discardUnsavedFile = discardFile)
    }

    private fun resetIslandToExpanded(discardUnsavedFile: Boolean) {
        developLoopJob?.cancel()
        developLoopJob = null
        val old = _dynamicIsland.value
        val oldPath = old.capturePath

        _dynamicIsland.value = DynamicIslandSession(
            stage = DynamicIslandStage.EXPANDED,
            format = _uiState.value.selectedFormat,
            filter = _uiState.value.selectedFilter,
            presetId = _uiState.value.selectedPresetId
        )

        if (discardUnsavedFile && oldPath.isNotBlank()) {
            viewModelScope.launch {
                photoRepository.discardCaptureFile(oldPath)
            }
        }
    }

    // --- Camera Hardware Controls ---

    fun selectFormat(format: PhotoFormat) {
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                selectedFormat = format,
                hasFormatBeenManuallyChanged = true
            )
        }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) it.copy(format = format) else it
        }
        viewModelScope.launch {
            settingsRepository.setDefaultFormat(format)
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
        _uiState.update { it.copy(flashEnabled = !it.flashEnabled) }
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

            // Respect debug Camera Testing Mode preferred camera ID when active
            val testCameraId = if (BuildConfig.DEBUG && settings.value.cameraTestingModeEnabled) {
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
                zoomRatio = 1f,
                minZoomRatio = 1f,
                maxZoomRatio = if (resolved?.isVariableOpticalZoom == true) {
                    (resolved.maxOpticalFocalLengthMm / resolved.minOpticalFocalLengthMm.coerceAtLeast(0.1f)).coerceAtLeast(1f)
                } else 1f,
                cameraUnavailableError = if (resolved != null) null else state.cameraUnavailableError
            )
        }
    }

    fun selectPhysicalLens(lens: PhysicalCameraLens) {
        val current = _uiState.value
        if (current.activePhysicalLens?.id == lens.id || current.isCapturing) return
        if (!lens.isVerifiedForSelector || lens.id in current.restrictedLensIds) return

        soundAndHaptics.playButtonTap()
        hardwareStateStore?.updateActiveLens(lens)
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
            state.copy(
                activePhysicalLens = lens,
                activeCamera = lens.toLegacyDescriptor(state.hardwareProfile?.isEmulator == true),
                lensFacing = nextFacing,
                isSwitchingLens = true,
                zoomRatio = 1f,
                minZoomRatio = 1f,
                maxZoomRatio = if (lens.isVariableOpticalZoom) {
                    (lens.maxOpticalFocalLengthMm / lens.minOpticalFocalLengthMm.coerceAtLeast(0.1f)).coerceAtLeast(1f)
                } else 1f,
                exposureIndex = 0,
                minExposureIndex = caps.aeCompensationRange.lower,
                maxExposureIndex = caps.aeCompensationRange.upper,
                exposureStepEv = caps.aeCompensationStepEv,
                manualControls = resetControls,
                verificationState = LensVerificationState(
                    requestedLensId = lens.id,
                    requestedPhysicalId = lens.physicalCameraId,
                    status = lens.verificationStatus,
                    detailMessage = "Switching to ${lens.summaryTitle}…"
                ),
                cameraUnavailableError = null
            )
        }
    }

    fun onLensOpening(lens: PhysicalCameraLens) {
        _uiState.update { state ->
            if (state.activePhysicalLens?.id == lens.id) {
                state.copy(isSwitchingLens = true)
            } else {
                state
            }
        }
    }

    fun onLensStreamReady(lens: PhysicalCameraLens) {
        hardwareStateStore?.updateActiveLens(lens)
        _uiState.update { state ->
            if (state.activePhysicalLens?.id == lens.id) {
                state.copy(isSwitchingLens = false, cameraUnavailableError = null)
            } else {
                state.copy(isSwitchingLens = false)
            }
        }
    }

    fun onLensVerificationUpdated(verification: LensVerificationState) {
        hardwareStateStore?.updateVerification(verification)
        _uiState.update { it.copy(verificationState = verification) }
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
        val clamped = focalMm.coerceIn(lens.minOpticalFocalLengthMm, lens.maxOpticalFocalLengthMm)
        _uiState.update { state ->
            state.copy(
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
                profile.verifiedFrontLenses.firstOrNull { it.id !in restricted }?.let { add(it) }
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

    fun updateZoomBounds(minZoom: Float, maxZoom: Float, currentZoom: Float) {
        _uiState.update {
            it.copy(
                minZoomRatio = minZoom.coerceAtLeast(0.5f),
                maxZoomRatio = maxZoom.coerceAtLeast(1f),
                zoomRatio = currentZoom.coerceIn(minZoom, maxZoom)
            )
        }
    }

    fun setZoomRatio(zoom: Float) {
        if (!zoom.isFinite()) return
        // Strict hardware-only optical mode: never digitally zoom fixed-focal physical lenses
        if (_uiState.value.hardwareProfile != null && _uiState.value.activePhysicalLens?.isVariableOpticalZoom != true) {
            return
        }
        _uiState.update {
            it.copy(zoomRatio = zoom.coerceIn(it.minZoomRatio, it.maxZoomRatio))
        }
    }

    /**
     * Strict Hardware-Only Optical Zoom:
     * When the universal hardware Camera2 engine is active, pinch scaling is disabled for
     * fixed-focal lenses and ONLY adjusts optical focal length on genuine variable-optical lenses.
     */
    fun scaleZoomBy(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        val state = _uiState.value
        if (state.hardwareProfile != null) {
            val activeLens = state.activePhysicalLens ?: return
            if (!activeLens.isVariableOpticalZoom) return
            val curFocal = state.manualControls.selectedOpticalFocalLengthMm ?: activeLens.primaryFocalLengthMm
            updateVariableOpticalFocalLength(curFocal * scaleFactor)
            return
        }
        _uiState.update {
            if (!it.supportsZoom) return@update it
            val next = (it.zoomRatio * scaleFactor).coerceIn(it.minZoomRatio, it.maxZoomRatio)
            it.copy(zoomRatio = next)
        }
    }

    fun setCameraError(message: String?) {
        _uiState.update { it.copy(cameraUnavailableError = message, isSwitchingLens = false) }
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
                presetId = _uiState.value.selectedPresetId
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
