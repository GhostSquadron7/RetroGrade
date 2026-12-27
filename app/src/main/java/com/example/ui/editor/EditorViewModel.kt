package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.UserSettings
import com.example.data.model.BrushStroke
import com.example.data.model.CropPreset
import com.example.data.model.FilmFilter
import com.example.data.model.NormalizedPoint
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StickerOverlay
import com.example.data.model.TextOverlay
import com.example.imaging.PolaroidImageProcessor
import com.example.imaging.PresetThumbnailCache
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

enum class EditorTab(val label: String) {
    FILTERS("Presets"),
    ADJUST("Adjust"),
    FRAMES("Frames"),
    CROP("Crop"),
    TEXT("Text"),
    STICKERS("Stickers"),
    DRAW("Draw")
}

@Stable
data class EditorUiState(
    val photo: PhotoEntity? = null,
    val editState: PhotoEditState = PhotoEditState(),
    val previewBitmap: Bitmap? = null,
    val originalCompareBitmap: Bitmap? = null,
    val editorThumbBase: Bitmap? = null,
    val isComparingOriginal: Boolean = false,
    val activeTab: EditorTab = EditorTab.FILTERS,
    val activePresetCategory: PresetCategory = PresetCategory.ALL,
    val presetSearchQuery: String = "",
    val selectedBrushColorArgb: Int = 0xFFFCFBF8.toInt(),
    val selectedBrushWidthFraction: Float = 0.014f,
    val activeStroke: BrushStroke? = null,
    val selectedStickerId: String? = null,
    val selectedTextId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

class EditorViewModel(
    private val photoId: Long,
    private val photoRepository: PhotoRepository,
    private val imageProcessor: PolaroidImageProcessor,
    val soundAndHaptics: SoundAndHapticsEngine,
    private val performanceManager: PerformanceManager? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val presetThumbnailCache: PresetThumbnailCache? = null
) : ViewModel() {

    val performanceConfig: StateFlow<PerformanceConfig> =
        performanceManager?.config ?: MutableStateFlow(PerformanceConfig()).asStateFlow()

    val settings: StateFlow<UserSettings> = settingsRepository?.settingsFlow?.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserSettings()
    ) ?: MutableStateFlow(UserSettings()).asStateFlow()

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private var sourcePreviewBitmap: Bitmap? = null
    private var lastGeometryKey: String? = null
    private val undoStack = ArrayDeque<PhotoEditState>()
    private val redoStack = ArrayDeque<PhotoEditState>()
    private var renderJob: Job? = null

    init {
        loadPhoto()
    }

    private fun loadPhoto() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val entity = photoRepository.getById(photoId)
            if (entity == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Photo not found.") }
                return@launch
            }

            val perf = performanceConfig.value
            val previewConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                Bitmap.Config.RGB_565
            } else {
                Bitmap.Config.ARGB_8888
            }
            val decoded = imageProcessor.decodeBitmapSafely(
                path = entity.originalPath,
                maxDimension = perf.editorPreviewMaxDim,
                preferredConfig = previewConfig
            ) ?: imageProcessor.decodeBitmapSafely(
                path = entity.renderedPath,
                maxDimension = perf.editorPreviewMaxDim,
                preferredConfig = previewConfig
            )

            if (decoded == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Could not open image file.") }
                return@launch
            }

            sourcePreviewBitmap = decoded
            val thumbBase = presetThumbnailCache?.createCompactThumbBase(decoded, targetSize = 112)
            val initialEdit = PhotoEditState.fromJsonOrDefaults(
                json = entity.editStateJson,
                fallbackFilterName = entity.filterName,
                fallbackFormatName = entity.formatName,
                fallbackFrameName = entity.frameStyleName,
                fallbackCaption = entity.caption
            )
            _uiState.update {
                it.copy(
                    photo = entity,
                    editState = initialEdit,
                    editorThumbBase = thumbBase,
                    isLoading = false
                )
            }
            schedulePreviewRender(immediate = true)
        }
    }

    fun selectTab(tab: EditorTab) {
        soundAndHaptics.playButtonTap()
        _uiState.update {
            it.copy(
                activeTab = tab,
                selectedStickerId = if (tab == EditorTab.STICKERS) it.selectedStickerId else null,
                selectedTextId = if (tab == EditorTab.TEXT) it.selectedTextId else null
            )
        }
    }

    private fun commitEdit(
        pushHistory: Boolean = true,
        rerenderBitmap: Boolean = true,
        transform: (PhotoEditState) -> PhotoEditState
    ) {
        val current = _uiState.value.editState
        val updated = transform(current)
        if (updated == current) return

        if (pushHistory) {
            val maxHistory = performanceConfig.value.maxUndoHistory
            undoStack.addLast(current)
            while (undoStack.size > maxHistory) undoStack.removeFirst()
            redoStack.clear()
        }

        _uiState.update {
            it.copy(
                editState = updated,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }

        if (rerenderBitmap) {
            schedulePreviewRender(immediate = false)
        }
    }

    /**
     * Used during continuous slider drags so we update live without flooding the undo stack,
     * then call finishAdjustmentDrag() when the drag completes.
     */
    private var sliderBaselinePushed = false

    fun updateAdjustmentLive(transform: (PhotoEditState) -> PhotoEditState) {
        if (!sliderBaselinePushed) {
            val maxHistory = performanceConfig.value.maxUndoHistory
            undoStack.addLast(_uiState.value.editState)
            while (undoStack.size > maxHistory) undoStack.removeFirst()
            redoStack.clear()
            sliderBaselinePushed = true
        }
        commitEdit(pushHistory = false, rerenderBitmap = true, transform = transform)
    }

    fun finishAdjustmentDrag() {
        sliderBaselinePushed = false
    }

    /**
     * Captures a single Undo baseline right before dragging a sticker or text overlay so
     * moving overlays integrates cleanly with Undo/Redo without flooding history.
     */
    fun beginOverlayDrag() {
        val maxHistory = performanceConfig.value.maxUndoHistory
        val current = _uiState.value.editState
        if (undoStack.lastOrNull() != current) {
            undoStack.addLast(current)
            while (undoStack.size > maxHistory) undoStack.removeFirst()
            redoStack.clear()
            _uiState.update {
                it.copy(
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty()
                )
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        soundAndHaptics.playButtonTap()
        redoStack.addLast(_uiState.value.editState)
        _uiState.update {
            it.copy(
                editState = previous,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        soundAndHaptics.playButtonTap()
        undoStack.addLast(_uiState.value.editState)
        _uiState.update {
            it.copy(
                editState = next,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        schedulePreviewRender(immediate = true)
    }

    fun selectFilter(filter: FilmFilter) {
        soundAndHaptics.playButtonTap()
        commitEdit { it.copy(filter = filter, presetId = "") }
    }

    fun selectPreset(preset: FilmPreset) {
        soundAndHaptics.playButtonTap()
        commitEdit {
            it.copy(
                presetId = preset.id,
                filter = preset.legacyFilter,
                presetIntensity = if (preset.isNatural) 1f else it.presetIntensity.coerceIn(0f, 1f)
            )
        }
        settingsRepository?.let { repo ->
            viewModelScope.launch {
                repo.recordRecentPreset(preset.id)
            }
        }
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
        settingsRepository?.let { repo ->
            viewModelScope.launch {
                repo.toggleFavoritePreset(presetId)
            }
        }
    }

    fun setComparingOriginal(comparing: Boolean) {
        _uiState.update { it.copy(isComparingOriginal = comparing) }
    }

    fun selectFormat(format: PhotoFormat) {
        soundAndHaptics.playButtonTap()
        commitEdit { it.copy(format = format) }
    }

    fun selectFrameStyle(style: PolaroidFrameStyle) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { it.copy(frameStyle = style) }
    }

    fun toggleDateStamp() {
        soundAndHaptics.playButtonTap()
        commitEdit { it.copy(showDateStamp = !it.showDateStamp) }
    }

    fun rotateBy(deltaDegrees: Int) {
        soundAndHaptics.playButtonTap()
        commitEdit {
            val next = ((it.rotationDegrees + deltaDegrees) % 360 + 360) % 360
            it.copy(rotationDegrees = next)
        }
    }

    fun selectCropPreset(preset: CropPreset) {
        soundAndHaptics.playButtonTap()
        commitEdit { it.copy(cropPreset = preset) }
    }

    fun resetAdjustments() {
        soundAndHaptics.playButtonTap()
        commitEdit {
            it.copy(
                exposure = 0f,
                brightness = 0f,
                contrast = 1f,
                saturation = 1f,
                temperature = 0f,
                tint = 0f,
                highlights = 0f,
                shadows = 0f,
                fade = 0f,
                grain = 0f,
                vignette = 0f,
                sharpness = 0f
            )
        }
    }

    fun updateCaption(caption: String) {
        commitEdit(pushHistory = false, rerenderBitmap = false) {
            it.copy(caption = caption.take(48))
        }
    }

    fun addTextOverlay(text: String, colorArgb: Int, hasPill: Boolean) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        soundAndHaptics.playButtonTap()
        val overlay = TextOverlay(
            text = trimmed,
            colorArgb = colorArgb,
            xFraction = 0.5f,
            yFraction = 0.45f,
            hasPillBackground = hasPill
        )
        commitEdit(rerenderBitmap = false) {
            it.copy(textOverlays = it.textOverlays + overlay)
        }
        _uiState.update { it.copy(selectedTextId = overlay.id) }
    }

    fun moveTextOverlay(id: String, dxFraction: Float, dyFraction: Float) {
        commitEdit(pushHistory = false, rerenderBitmap = false) { state ->
            state.copy(
                textOverlays = state.textOverlays.map { item ->
                    if (item.id == id) {
                        item.copy(
                            xFraction = (item.xFraction + dxFraction).coerceIn(0.08f, 0.92f),
                            yFraction = (item.yFraction + dyFraction).coerceIn(0.08f, 0.92f)
                        )
                    } else item
                }
            )
        }
    }

    fun removeTextOverlay(id: String) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(textOverlays = state.textOverlays.filterNot { it.id == id })
        }
        _uiState.update { it.copy(selectedTextId = null) }
    }

    fun addSticker(emoji: String) {
        soundAndHaptics.playButtonTap()
        val sticker = StickerOverlay(
            emoji = emoji,
            xFraction = 0.5f,
            yFraction = 0.5f,
            scale = 1f
        )
        commitEdit(rerenderBitmap = false) {
            it.copy(stickers = it.stickers + sticker)
        }
        _uiState.update { it.copy(selectedStickerId = sticker.id) }
    }

    fun selectSticker(id: String?) {
        _uiState.update { it.copy(selectedStickerId = id) }
    }

    fun selectTextOverlay(id: String?) {
        _uiState.update { it.copy(selectedTextId = id) }
    }

    fun moveSticker(id: String, dxFraction: Float, dyFraction: Float) {
        commitEdit(pushHistory = false, rerenderBitmap = false) { state ->
            state.copy(
                stickers = state.stickers.map { item ->
                    if (item.id == id) {
                        item.copy(
                            xFraction = (item.xFraction + dxFraction).coerceIn(0.06f, 0.94f),
                            yFraction = (item.yFraction + dyFraction).coerceIn(0.06f, 0.94f)
                        )
                    } else item
                }
            )
        }
    }

    fun scaleSelectedSticker(delta: Float) {
        val targetId = _uiState.value.selectedStickerId ?: return
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(
                stickers = state.stickers.map { item ->
                    if (item.id == targetId) {
                        item.copy(scale = (item.scale + delta).coerceIn(0.55f, 2.2f))
                    } else item
                }
            )
        }
    }

    fun removeSticker(id: String) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(stickers = state.stickers.filterNot { it.id == id })
        }
        _uiState.update { it.copy(selectedStickerId = null) }
    }

    // Freehand drawing controls
    fun selectBrushColor(colorArgb: Int) {
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(selectedBrushColorArgb = colorArgb) }
    }

    fun selectBrushWidth(widthFraction: Float) {
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(selectedBrushWidthFraction = widthFraction) }
    }

    fun startStroke(point: NormalizedPoint) {
        val stroke = BrushStroke(
            points = listOf(point),
            colorArgb = _uiState.value.selectedBrushColorArgb,
            widthFraction = _uiState.value.selectedBrushWidthFraction
        )
        _uiState.update { it.copy(activeStroke = stroke) }
    }

    fun appendStrokePoint(point: NormalizedPoint) {
        _uiState.update { state ->
            val active = state.activeStroke ?: return@update state
            state.copy(activeStroke = active.copy(points = active.points + point))
        }
    }

    fun finishStroke() {
        val finished = _uiState.value.activeStroke ?: return
        _uiState.update { it.copy(activeStroke = null) }
        if (finished.points.isNotEmpty()) {
            commitEdit(rerenderBitmap = false) { state ->
                state.copy(brushStrokes = state.brushStrokes + finished)
            }
        }
    }

    fun clearBrushStrokes() {
        if (_uiState.value.editState.brushStrokes.isEmpty()) return
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { it.copy(brushStrokes = emptyList()) }
    }

    fun saveEdits(onSaved: () -> Unit) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            val result = photoRepository.saveEditedPhoto(
                photoId = photoId,
                editState = _uiState.value.editState
            )
            _uiState.update { it.copy(isSaving = false) }
            result.onSuccess {
                soundAndHaptics.playDevelopComplete()
                onSaved()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Failed to save edited photo.")
                }
            }
        }
    }

    private fun schedulePreviewRender(immediate: Boolean) {
        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            if (!immediate) delay(performanceConfig.value.editorDebounceMs)
            val source = sourcePreviewBitmap ?: return@launch
            val state = _uiState.value.editState
            val createdAt = _uiState.value.photo?.createdAt ?: System.currentTimeMillis()
            val rendered = imageProcessor.renderEditedPhotoWindow(
                source = source,
                editState = state,
                timestampMs = createdAt,
                includeOverlays = false // Overlays are rendered interactively in Compose above the photo
            )

            val geometryKey = "${state.format.name}_${state.cropPreset.name}_${state.rotationDegrees}"
            val updatedOriginalCompare = if (geometryKey != lastGeometryKey || _uiState.value.originalCompareBitmap == null) {
                lastGeometryKey = geometryKey
                imageProcessor.renderEditedPhotoWindow(
                    source = source,
                    editState = PhotoEditState(
                        filter = FilmFilter.ORIGINAL,
                        presetId = FilmPreset.NATURAL_ID,
                        format = state.format,
                        cropPreset = state.cropPreset,
                        rotationDegrees = state.rotationDegrees,
                        showDateStamp = false
                    ),
                    timestampMs = createdAt,
                    includeOverlays = false
                )
            } else {
                _uiState.value.originalCompareBitmap
            }

            _uiState.update {
                it.copy(
                    previewBitmap = rendered,
                    originalCompareBitmap = updatedOriginalCompare
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        renderJob?.cancel()
        sourcePreviewBitmap?.recycle()
        sourcePreviewBitmap = null
        _uiState.value.editorThumbBase?.takeIf { !it.isRecycled }?.recycle()
    }

    companion object {
        fun factory(
            photoId: Long,
            photoRepository: PhotoRepository,
            imageProcessor: PolaroidImageProcessor,
            soundAndHaptics: SoundAndHapticsEngine,
            performanceManager: PerformanceManager? = null,
            settingsRepository: SettingsRepository? = null,
            presetThumbnailCache: PresetThumbnailCache? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return EditorViewModel(
                    photoId = photoId,
                    photoRepository = photoRepository,
                    imageProcessor = imageProcessor,
                    soundAndHaptics = soundAndHaptics,
                    performanceManager = performanceManager,
                    settingsRepository = settingsRepository,
                    presetThumbnailCache = presetThumbnailCache
                ) as T
            }
        }
    }
}
