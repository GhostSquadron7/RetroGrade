package com.example.ui.develop

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.UserSettings
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import com.example.performance.EffectivePerformanceProfile
import com.example.performance.PerformanceConfig
import com.example.performance.PerformanceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

@Stable
data class DevelopUiState(
    val capturePath: String = "",
    val format: PhotoFormat = PhotoFormat.SQUARE_INSTANT,
    val filter: FilmFilter = FilmFilter.POLAROID_600,
    val frameStyle: PolaroidFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
    val showDateStamp: Boolean = true,
    val signatureWatermark: SignatureWatermarkConfig = SignatureWatermarkConfig.DEFAULT,
    val previewBitmap: Bitmap? = null,
    val caption: String = "",
    val developProgress: Float = 0f, // 0f -> 1f
    val shakeCount: Int = 0,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val isFullyDeveloped: Boolean get() = developProgress >= 0.995f
}

class DevelopViewModel(
    private val capturePath: String,
    private val initialFormat: PhotoFormat,
    private val initialFilter: FilmFilter,
    private val photoRepository: PhotoRepository,
    private val settingsRepository: SettingsRepository,
    private val imageProcessor: PolaroidImageProcessor,
    val soundAndHaptics: SoundAndHapticsEngine,
    private val performanceManager: PerformanceManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DevelopUiState(
            capturePath = capturePath,
            format = initialFormat,
            filter = initialFilter
        )
    )
    val uiState: StateFlow<DevelopUiState> = _uiState.asStateFlow()

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserSettings()
    )

    init {
        loadPreviewBitmap()
    }

    private fun loadPreviewBitmap() {
        viewModelScope.launch {
            if (!photoRepository.isAllowedCapturePath(capturePath)) {
                _uiState.update { it.copy(errorMessage = "Invalid or inaccessible photo path.") }
                return@launch
            }
            val perf = performanceManager?.current ?: PerformanceConfig()
            val previewConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                Bitmap.Config.RGB_565
            } else {
                Bitmap.Config.ARGB_8888
            }
            val currentSettings = runCatching { settingsRepository.settingsFlow.first() }
                .getOrElse { settings.value }
            val decoded = imageProcessor.decodeBitmapSafely(
                path = capturePath,
                maxDimension = perf.ejectionPreviewMaxDim,
                preferredConfig = previewConfig
            )
            if (decoded == null) {
                _uiState.update { it.copy(errorMessage = "Could not load captured photo.") }
                return@launch
            }
            val graded = try {
                imageProcessor.renderEditedPhotoWindow(
                    source = decoded,
                    editState = PhotoEditState(
                        filter = initialFilter,
                        format = initialFormat,
                        showDateStamp = currentSettings.showDateStamp
                    ),
                    includeOverlays = false
                )
            } catch (_: Throwable) {
                _uiState.update { it.copy(errorMessage = "Failed to develop photo preview.") }
                null
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
            }
            if (graded != null) {
                _uiState.update {
                    it.copy(
                        previewBitmap = graded,
                        showDateStamp = currentSettings.showDateStamp,
                        signatureWatermark = SignatureWatermarkConfig.DEFAULT
                    )
                }
            }
        }
    }

    fun advanceProgress(delta: Float) {
        _uiState.update { state ->
            if (state.isFullyDeveloped) state
            else state.copy(developProgress = (state.developProgress + delta).coerceIn(0f, 1f))
        }
    }

    fun boostFromShake(intensity: Float) {
        val current = _uiState.value
        if (current.isFullyDeveloped) return
        soundAndHaptics.playShakeFeedback()
        val boost = 0.14f + intensity * 0.09f
        _uiState.update {
            it.copy(
                developProgress = (it.developProgress + boost).coerceIn(0f, 1f),
                shakeCount = it.shakeCount + 1
            )
        }
    }

    fun skipAnimation() {
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(developProgress = 1f) }
    }

    fun updateCaption(text: String) {
        _uiState.update { it.copy(caption = text.take(48)) }
    }

    fun saveAndFinish(openEditor: Boolean, onSaved: (Long, Boolean) -> Unit) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            if (!photoRepository.isAllowedCapturePath(capturePath)) {
                _uiState.update { it.copy(errorMessage = "Invalid or inaccessible photo path.") }
                return@launch
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            val state = _uiState.value
            val currentSettings = runCatching { settingsRepository.settingsFlow.first() }
                .getOrElse { settings.value }
            val result = photoRepository.saveCapturedPhoto(
                originalFile = File(capturePath),
                format = state.format,
                filter = state.filter,
                frameStyle = state.frameStyle,
                caption = state.caption,
                showDateStamp = currentSettings.showDateStamp,
                autoExportToGallery = currentSettings.autoSaveToDeviceGallery,
                signatureWatermark = state.signatureWatermark
            )
            _uiState.update { it.copy(isSaving = false) }
            result.onSuccess { entity ->
                soundAndHaptics.playButtonTap()
                onSaved(entity.id, openEditor)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Failed to save Polaroid print.")
                }
            }
        }
    }

    fun discard(onDiscarded: () -> Unit) {
        viewModelScope.launch {
            soundAndHaptics.playButtonTap()
            photoRepository.discardCaptureFile(capturePath)
            onDiscarded()
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Allow GC to reclaim Compose-observed previewBitmap safely after composition detaches.
    }

    companion object {
        fun factory(
            capturePath: String,
            format: PhotoFormat,
            filter: FilmFilter,
            photoRepository: PhotoRepository,
            settingsRepository: SettingsRepository,
            imageProcessor: PolaroidImageProcessor,
            soundAndHaptics: SoundAndHapticsEngine,
            performanceManager: PerformanceManager? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DevelopViewModel(
                    capturePath = capturePath,
                    initialFormat = format,
                    initialFilter = filter,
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
