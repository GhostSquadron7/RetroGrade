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
    val selectedFormat: PhotoFormat = PhotoFormat.CLASSIC_POLAROID,
    val selectedFilter: FilmFilter = FilmFilter.POLAROID_600,
    val isCapturing: Boolean = false,
    val cameraUnavailableError: String? = null,
    val statusBanner: String? = null,
    val hasFormatBeenManuallyChanged: Boolean = false
) {
    val supportsExposureCompensation: Boolean
        get() = maxExposureIndex > minExposureIndex
    val isFrontCamera: Boolean
        get() = activeCamera?.facing == CameraFacingKind.FRONT ||
            (activeCamera == null && lensFacing == CameraSelector.LENS_FACING_FRONT)
    val supportsSelfieMirror: Boolean
        get() = activeCamera?.supportsSelfieMirror ?: isFrontCamera
    val supportsZoom: Boolean
        get() = activeCamera?.supportsZoom ?: (maxZoomRatio > minZoomRatio + 0.05f)
    val hasHardwareFlash: Boolean
        get() = activeCamera?.hasFlashUnit ?: (lensFacing == CameraSelector.LENS_FACING_BACK)
    val supportsTapToFocus: Boolean
        get() = activeCamera?.supportsTapToFocus ?: true
    val canSwitchCameras: Boolean
        get() = availableCameras.size > 1
    val isUsingEmulatorWebcam: Boolean
        get() = activeCamera?.isEmulatorWebcam == true
    val isTimerCountingDown: Boolean
        get() = timerCountdownSeconds > 0
}

class CameraViewModel(
    private val photoRepository: PhotoRepository,
    private val settingsRepository: SettingsRepository,
    private val imageProcessor: PolaroidImageProcessor,
    val soundAndHaptics: SoundAndHapticsEngine,
    private val performanceManager: PerformanceManager? = null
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
                        preferredCameraId = nextPreferredId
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
                    filter = _uiState.value.selectedFilter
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
        if (_dynamicIsland.value.stage == DynamicIslandStage.EXPANDED) {
            _dynamicIsland.update { it.copy(stage = DynamicIslandStage.CLOSED) }
        }
    }

    /**
     * Guards against rapid shutter presses or overlapping ejection animations.
     * Returns true if capture is allowed to proceed.
     */
    fun tryStartShutterCapture(): Boolean {
        val current = _dynamicIsland.value
        if (_uiState.value.isCapturing || current.isBusyWithCapture || current.isPrintOverlayActive) {
            return false
        }
        _uiState.update { it.copy(isCapturing = true) }
        _dynamicIsland.update {
            it.copy(
                stage = DynamicIslandStage.CAPTURING,
                format = _uiState.value.selectedFormat,
                filter = _uiState.value.selectedFilter,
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
        val chosenFilter = _uiState.value.selectedFilter
        val showDateStamp = settings.value.showDateStamp

        viewModelScope.launch {
            val perf = performanceConfig.value
            val decodeConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                Bitmap.Config.RGB_565
            } else {
                Bitmap.Config.ARGB_8888
            }
            val decoded = imageProcessor.decodeBitmapSafely(
                path = captureFile.absolutePath,
                maxDimension = perf.ejectionPreviewMaxDim,
                preferredConfig = decodeConfig
            )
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
                        format = chosenFormat,
                        showDateStamp = showDateStamp
                    ),
                    includeOverlays = false
                )
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
            }

            _uiState.update { it.copy(isCapturing = false) }
            _dynamicIsland.value = DynamicIslandSession(
                stage = DynamicIslandStage.EJECTING,
                capturePath = captureFile.absolutePath,
                format = chosenFormat,
                filter = chosenFilter,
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
            autoExportToGallery = currentSettings.autoSaveToDeviceGallery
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
            filter = _uiState.value.selectedFilter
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
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(selectedFilter = filter) }
        _dynamicIsland.update {
            if (!it.isPrintOverlayActive) it.copy(filter = filter) else it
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
        _uiState.update {
            it.copy(
                activeCamera = null,
                availableCameras = emptyList(),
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

    fun flipCamera() {
        val current = _uiState.value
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
            _uiState.update { it.copy(exposureIndex = next) }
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
        _uiState.update {
            it.copy(zoomRatio = zoom.coerceIn(it.minZoomRatio, it.maxZoomRatio))
        }
    }

    /**
     * Applies an incremental pinch-to-zoom scale factor atomically against the latest zoom ratio,
     * preventing stale closure snaps during continuous multi-touch pinch gestures.
     */
    fun scaleZoomBy(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        _uiState.update {
            if (!it.supportsZoom) return@update it
            val next = (it.zoomRatio * scaleFactor).coerceIn(it.minZoomRatio, it.maxZoomRatio)
            it.copy(zoomRatio = next)
        }
    }

    fun setCameraError(message: String?) {
        _uiState.update { it.copy(cameraUnavailableError = message) }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun createCaptureOutputFile(): File = photoRepository.createTempCaptureFile()

    fun importPhotoFromPicker(uri: Uri, onImported: (Long) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturing = true, statusBanner = null) }
            val result = photoRepository.importFromUri(
                uri = uri,
                format = _uiState.value.selectedFormat,
                showDateStamp = settings.value.showDateStamp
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
            performanceManager: PerformanceManager? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return CameraViewModel(
                    photoRepository = photoRepository,
                    settingsRepository = settingsRepository,
                    imageProcessor = imageProcessor,
                    soundAndHaptics = soundAndHaptics,
                    performanceManager = performanceManager
                ) as T
            }
        }
    }
}
