package com.example.ui.editor

import android.graphics.Bitmap
import android.net.Uri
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
import com.example.data.model.StandardAspectRatio
import com.example.data.model.StickerOverlay
import com.example.data.model.TextOverlay
import com.example.frame.FrameCustomizationState
import com.example.frame.PrintFrameCategory
import com.example.frame.PrintFrameDefinition
import com.example.frame.PrintFrameRegistry
import com.example.frame.SignaturePosition
import com.example.frame.SignatureSize
import com.example.frame.SignatureWatermarkConfig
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
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class EditorTab(val label: String) {
    FILTERS("Presets"),
    ADJUST("Adjust"),
    FRAMES("Frames"),
    SIGNATURE("Signature"),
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
    val stripPreviewBitmaps: List<Bitmap?> = emptyList(),
    val stripOriginalBitmaps: List<Bitmap?> = emptyList(),
    val selectedStripPanelIndex: Int? = null, // null = All Strip, 0..2 = specific panel
    val isReplacingPanel: Boolean = false,
    val editorThumbBase: Bitmap? = null,
    val isComparingOriginal: Boolean = false,
    val activeTab: EditorTab = EditorTab.FILTERS,
    val activePresetCategory: PresetCategory = PresetCategory.ALL,
    val activeFrameCategory: PrintFrameCategory = PrintFrameCategory.ORIGINAL,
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
) {
    val activePresetEditState: PhotoEditState
        get() = if (editState.isTripleShotStrip && selectedStripPanelIndex != null) {
            editState.editStateForStripPanel(selectedStripPanelIndex)
        } else {
            editState
        }
}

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
    private val stripSourceCache = HashMap<String, Bitmap>()
    private var lastGeometryKey: String? = null
    private val undoStack = ArrayDeque<PhotoEditState>()
    private val redoStack = ArrayDeque<PhotoEditState>()
    private var renderJob: Job? = null
    private val saveInFlight = AtomicBoolean(false)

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
            val parsedEdit = PhotoEditState.fromJsonOrDefaults(
                json = entity.editStateJson,
                fallbackFilterName = entity.filterName,
                fallbackFormatName = entity.formatName,
                fallbackFrameName = entity.frameStyleName,
                fallbackCaption = entity.caption
            )

            // Strictly preserve each photo's own saved signature configuration:
            // newly captured photos persist SignatureWatermarkConfig.DEFAULT (enabled = true),
            // manually edited photos preserve their individual enabled/position/size/opacity,
            // and legacy saved photos without signature metadata remain watermark-free.
            val initialEdit = parsedEdit

            if (initialEdit.isTripleShotStrip) {
                val panelMaxDim = perf.editorPreviewMaxDim.coerceAtMost(900)
                initialEdit.stripPanels.forEach { panel ->
                    if (!stripSourceCache.containsKey(panel.originalPath)) {
                        val panelBmp = if (panel.originalPath == entity.originalPath) {
                            decoded
                        } else {
                            imageProcessor.decodeBitmapSafely(
                                path = panel.originalPath,
                                maxDimension = panelMaxDim,
                                preferredConfig = previewConfig
                            )
                        }
                        if (panelBmp != null) {
                            stripSourceCache[panel.originalPath] = panelBmp
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    photo = entity,
                    editState = initialEdit,
                    editorThumbBase = thumbBase,
                    activeFrameCategory = initialEdit.frameCustomization.resolvedDefinition().category,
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

    fun updateAdjustmentLive(
        rerenderBitmap: Boolean = true,
        transform: (PhotoEditState) -> PhotoEditState
    ) {
        if (!sliderBaselinePushed) {
            val maxHistory = performanceConfig.value.maxUndoHistory
            undoStack.addLast(_uiState.value.editState)
            while (undoStack.size > maxHistory) undoStack.removeFirst()
            redoStack.clear()
            sliderBaselinePushed = true
        }
        commitEdit(pushHistory = false, rerenderBitmap = rerenderBitmap, transform = transform)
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

    fun selectStripPanel(index: Int?) {
        val current = _uiState.value
        if (!current.editState.isTripleShotStrip) return
        val clamped = index?.takeIf { it in 0..2 }
        if (clamped == current.selectedStripPanelIndex) return
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(selectedStripPanelIndex = clamped) }
    }

    fun selectPreset(preset: FilmPreset) {
        soundAndHaptics.playButtonTap()
        val selectedPanel = _uiState.value.selectedStripPanelIndex
        commitEdit { state ->
            if (state.isTripleShotStrip) {
                if (selectedPanel != null && selectedPanel in state.stripPanels.indices) {
                    val updatedPanels = state.stripPanels.mapIndexed { idx, panel ->
                        if (idx == selectedPanel) {
                            panel.copy(
                                presetId = preset.id,
                                presetIntensity = if (preset.isNatural) 1f else panel.presetIntensity.coerceIn(0f, 1f)
                            )
                        } else panel
                    }
                    state.copy(stripPanels = updatedPanels)
                } else {
                    // Apply preset across the entire Triple Shot strip
                    val nextIntensity = if (preset.isNatural) 1f else state.presetIntensity.coerceIn(0f, 1f)
                    state.copy(
                        presetId = preset.id,
                        filter = preset.legacyFilter,
                        presetIntensity = nextIntensity,
                        stripPanels = state.stripPanels.map { panel ->
                            panel.copy(presetId = preset.id, presetIntensity = nextIntensity)
                        }
                    )
                }
            } else {
                state.copy(
                    presetId = preset.id,
                    filter = preset.legacyFilter,
                    presetIntensity = if (preset.isNatural) 1f else state.presetIntensity.coerceIn(0f, 1f)
                )
            }
        }
        settingsRepository?.let { repo ->
            viewModelScope.launch {
                repo.recordRecentPreset(preset.id)
            }
        }
    }

    fun updatePresetIntensityLive(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        val selectedPanel = _uiState.value.selectedStripPanelIndex
        updateAdjustmentLive { state ->
            if (state.isTripleShotStrip) {
                if (selectedPanel != null && selectedPanel in state.stripPanels.indices) {
                    state.copy(
                        stripPanels = state.stripPanels.mapIndexed { idx, panel ->
                            if (idx == selectedPanel) panel.copy(presetIntensity = clamped) else panel
                        }
                    )
                } else {
                    state.copy(
                        presetIntensity = clamped,
                        stripPanels = state.stripPanels.map { it.copy(presetIntensity = clamped) }
                    )
                }
            } else {
                state.copy(presetIntensity = clamped)
            }
        }
    }

    fun moveStripPanel(index: Int, delta: Int) {
        val current = _uiState.value.editState
        if (!current.isTripleShotStrip) return
        val target = index + delta
        if (index !in 0..2 || target !in 0..2 || index == target) return
        soundAndHaptics.playButtonTap()
        commitEdit { state ->
            if (state.stripPanels.size != 3) return@commitEdit state
            val reordered = state.stripPanels.toMutableList()
            val item = reordered.removeAt(index)
            reordered.add(target, item)
            state.copy(stripPanels = reordered)
        }
        _uiState.update { it.copy(selectedStripPanelIndex = target) }
    }

    fun replaceStripPanelFromUri(index: Int, uri: Uri) {
        val currentState = _uiState.value
        if (!currentState.editState.isTripleShotStrip || index !in 0..2 || currentState.isReplacingPanel) return
        viewModelScope.launch {
            _uiState.update { it.copy(isReplacingPanel = true, errorMessage = null) }
            val result = photoRepository.importReplacementPanelFromUri(uri)
            result.onSuccess { importedFile ->
                val perf = performanceConfig.value
                val previewConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                    Bitmap.Config.RGB_565
                } else {
                    Bitmap.Config.ARGB_8888
                }
                val decoded = imageProcessor.decodeBitmapSafely(
                    path = importedFile.absolutePath,
                    maxDimension = perf.editorPreviewMaxDim.coerceAtMost(900),
                    preferredConfig = previewConfig
                )
                if (decoded != null) {
                    stripSourceCache[importedFile.absolutePath] = decoded
                    soundAndHaptics.playButtonTap()
                    commitEdit { state ->
                        if (index !in state.stripPanels.indices) return@commitEdit state
                        val updatedPanels = state.stripPanels.mapIndexed { idx, panel ->
                            if (idx == index) {
                                panel.copy(
                                    originalPath = importedFile.absolutePath,
                                    capturedAtMs = System.currentTimeMillis()
                                )
                            } else panel
                        }
                        state.copy(stripPanels = updatedPanels)
                    }
                } else {
                    photoRepository.discardCaptureFile(importedFile.absolutePath)
                    _uiState.update { it.copy(errorMessage = "Could not load selected replacement photo.") }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Failed to replace strip photo.")
                }
            }
            _uiState.update { it.copy(isReplacingPanel = false) }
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

    fun selectStandardAspectRatio(ratio: StandardAspectRatio) {
        soundAndHaptics.playButtonTap()
        commitEdit {
            it.copy(
                standardAspectRatio = ratio,
                cropPreset = CropPreset.ORIGINAL
            )
        }
    }

    fun selectFrameStyle(style: PolaroidFrameStyle) {
        soundAndHaptics.playButtonTap()
        val mapped = FrameCustomizationState.fromLegacyFrameStyle(style)
        commitEdit(rerenderBitmap = false) {
            it.copy(
                frameStyle = style,
                frameCustomization = mapped.copy(
                    borderThicknessScale = it.frameCustomization.borderThicknessScale,
                    showMemoryArea = it.frameCustomization.showMemoryArea,
                    addFrameToStandard = if (it.format == PhotoFormat.STANDARD_PHOTO) true else it.frameCustomization.addFrameToStandard
                )
            )
        }
        _uiState.update { it.copy(activeFrameCategory = mapped.resolvedDefinition().category) }
    }

    fun selectFrameCategory(category: PrintFrameCategory) {
        soundAndHaptics.playButtonTap()
        _uiState.update { it.copy(activeFrameCategory = category) }
    }

    fun selectPrintFrame(definition: PrintFrameDefinition) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(
                frameStyle = definition.legacyFrameStyle,
                frameCustomization = state.frameCustomization.copy(
                    frameId = definition.id,
                    customBorderColorArgb = null,
                    cornerRadiusOverride = null,
                    textureIntensityOverride = null,
                    addFrameToStandard = if (state.format == PhotoFormat.STANDARD_PHOTO) true else state.frameCustomization.addFrameToStandard
                )
            )
        }
        _uiState.update { it.copy(activeFrameCategory = definition.category) }
    }

    fun setCustomBorderColor(colorArgb: Int?) {
        val activeDef = _uiState.value.editState.frameCustomization.resolvedDefinition()
        if (activeDef.isFullBleedPoster || activeDef.decorationStyle == com.example.frame.FrameDecorationStyle.POSTER_FILM_POSTER) {
            return
        }
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(
                frameCustomization = state.frameCustomization.copy(
                    customBorderColorArgb = colorArgb,
                    addFrameToStandard = if (state.format == PhotoFormat.STANDARD_PHOTO && colorArgb != null) true else state.frameCustomization.addFrameToStandard
                )
            )
        }
    }

    fun updateBorderThicknessLive(scale: Float) {
        val clamped = scale.coerceIn(
            FrameCustomizationState.MIN_THICKNESS_SCALE,
            FrameCustomizationState.MAX_THICKNESS_SCALE
        )
        updateAdjustmentLive(rerenderBitmap = false) { state ->
            state.copy(
                frameCustomization = state.frameCustomization.copy(borderThicknessScale = clamped)
            )
        }
    }

    fun updateCornerRadiusLive(fraction: Float) {
        val clamped = fraction.coerceIn(0f, FrameCustomizationState.MAX_CORNER_RADIUS_FRACTION)
        updateAdjustmentLive(rerenderBitmap = false) { state ->
            state.copy(
                frameCustomization = state.frameCustomization.copy(cornerRadiusOverride = clamped)
            )
        }
    }

    fun updateTextureIntensityLive(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        updateAdjustmentLive(rerenderBitmap = false) { state ->
            state.copy(
                frameCustomization = state.frameCustomization.copy(textureIntensityOverride = clamped)
            )
        }
    }

    fun toggleMemoryArea() {
        val activeDef = _uiState.value.editState.frameCustomization.resolvedDefinition()
        if (!activeDef.supportsMemoryArea) return
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            val currentShown = state.frameCustomization.effectiveShowMemoryArea(
                state.format.frameConfig.memoryAreaSpec.supportsCaption
            )
            state.copy(
                frameCustomization = state.frameCustomization.copy(showMemoryArea = !currentShown)
            )
        }
    }

    fun toggleAddFrameToStandard() {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            if (state.format != PhotoFormat.STANDARD_PHOTO) return@commitEdit state
            val nextAdd = !state.frameCustomization.addFrameToStandard
            state.copy(
                frameCustomization = state.frameCustomization.copy(addFrameToStandard = nextAdd)
            )
        }
    }

    fun updateFrameEditableText(slotId: String, rawValue: String) {
        val activeDef = _uiState.value.editState.frameCustomization.resolvedDefinition()
        val slot = activeDef.editableTextSlots.firstOrNull { it.id == slotId } ?: return
        val sanitized = rawValue
            .replace("\r", "")
            .replace("\n", " ")
            .take(slot.maxLength)

        commitEdit(pushHistory = false, rerenderBitmap = false) { state ->
            val currentCust = state.frameCustomization
            val updatedMap = currentCust.customTextValues.toMutableMap()

            // When editing the Postcard destination ("Greetings from {Place}"), smoothly sync
            // the postage stamp text unless the user has already customized the stamp separately.
            if (activeDef.id == PrintFrameRegistry.POSTER_POSTCARD_ID &&
                slotId == PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY
            ) {
                val stampSlot = activeDef.editableTextSlots.firstOrNull {
                    it.id == PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY
                }
                if (stampSlot != null) {
                    val prevPlace = currentCust.resolvedEditableText(slot).trim()
                    val prevStamp = currentCust.resolvedEditableText(stampSlot).trim()
                    if (prevStamp.equals(prevPlace, ignoreCase = true)) {
                        updatedMap[stampSlot.id] = sanitized
                            .trim()
                            .uppercase(Locale.ROOT)
                            .take(stampSlot.maxLength)
                    }
                }
            }

            updatedMap[slotId] = sanitized
            state.copy(
                frameCustomization = currentCust.copy(
                    customTextValues = updatedMap.toMap()
                )
            )
        }
    }

    fun resetFrameEditableText() {
        val activeDef = _uiState.value.editState.frameCustomization.resolvedDefinition()
        if (!activeDef.hasEditableText) return
        soundAndHaptics.playButtonTap()
        val slotIds = activeDef.editableTextSlots.map { it.id }.toSet()
        commitEdit(pushHistory = true, rerenderBitmap = false) { state ->
            val cleaned = state.frameCustomization.customTextValues.filterKeys { it !in slotIds }
            state.copy(
                frameCustomization = state.frameCustomization.copy(customTextValues = cleaned)
            )
        }
    }

    fun resetFrameToOriginalWhite() {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                frameCustomization = FrameCustomizationState(
                    frameId = PrintFrameRegistry.ORIGINAL_WHITE_ID,
                    addFrameToStandard = false
                )
            )
        }
        _uiState.update { it.copy(activeFrameCategory = PrintFrameCategory.ORIGINAL) }
    }

    fun setSignatureEnabled(enabled: Boolean) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(signatureWatermark = state.signatureWatermark.copy(enabled = enabled))
        }
    }

    fun setSignaturePosition(position: SignaturePosition) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(signatureWatermark = state.signatureWatermark.copy(position = position))
        }
    }

    fun setSignatureSize(size: SignatureSize) {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(signatureWatermark = state.signatureWatermark.copy(size = size))
        }
    }

    fun updateSignatureOpacityLive(opacity: Float) {
        val clamped = opacity.coerceIn(
            SignatureWatermarkConfig.MIN_OPACITY,
            SignatureWatermarkConfig.MAX_OPACITY
        )
        updateAdjustmentLive(rerenderBitmap = false) { state ->
            state.copy(
                signatureWatermark = state.signatureWatermark.copy(opacity = clamped)
            )
        }
    }

    fun finishSignatureOpacityDrag() {
        finishAdjustmentDrag()
    }

    fun resetSignatureWatermark() {
        soundAndHaptics.playButtonTap()
        commitEdit(rerenderBitmap = false) { state ->
            state.copy(signatureWatermark = SignatureWatermarkConfig.DEFAULT)
        }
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

    fun selectCaptionFont(fontStyle: com.example.data.model.CaptionFontStyle) {
        if (_uiState.value.editState.captionFontStyle == fontStyle) return
        soundAndHaptics.playButtonTap()
        commitEdit(pushHistory = true, rerenderBitmap = false) { state ->
            state.copy(captionFontStyle = fontStyle)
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
        if (!saveInFlight.compareAndSet(false, true)) return
        val snapshotEditState = _uiState.value.editState
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            val result = try {
                photoRepository.saveEditedPhoto(
                    photoId = photoId,
                    editState = snapshotEditState
                )
            } finally {
                saveInFlight.set(false)
                _uiState.update { it.copy(isSaving = false) }
            }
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

            if (state.isTripleShotStrip) {
                val perf = performanceConfig.value
                val previewConfig = if (perf.effectiveProfile == EffectivePerformanceProfile.LOW_MEMORY) {
                    Bitmap.Config.RGB_565
                } else {
                    Bitmap.Config.ARGB_8888
                }
                val panelMaxDim = perf.editorPreviewMaxDim.coerceAtMost(900)
                val renderedPanels = ArrayList<Bitmap?>(3)
                val originalPanels = ArrayList<Bitmap?>(3)
                val panelKey = state.stripPanels.joinToString("|") { it.originalPath }
                val geometryKey = "triple_${state.format.name}_${state.cropPreset.name}_${state.rotationDegrees}_$panelKey"
                val needsOriginalRefresh = geometryKey != lastGeometryKey || _uiState.value.stripOriginalBitmaps.size != 3

                for (index in 0 until 3) {
                    val panel = state.stripPanels[index]
                    val panelSrc = stripSourceCache[panel.originalPath]?.takeUnless { it.isRecycled }
                        ?: imageProcessor.decodeBitmapSafely(
                            path = panel.originalPath,
                            maxDimension = panelMaxDim,
                            preferredConfig = previewConfig
                        )?.also { stripSourceCache[panel.originalPath] = it }
                        ?: source

                    val panelRendered = imageProcessor.renderEditedPhotoWindow(
                        source = panelSrc,
                        editState = state.editStateForStripPanel(index),
                        timestampMs = panel.capturedAtMs,
                        includeOverlays = false
                    )
                    renderedPanels.add(panelRendered)

                    if (needsOriginalRefresh) {
                        val panelOrig = imageProcessor.renderEditedPhotoWindow(
                            source = panelSrc,
                            editState = PhotoEditState(
                                filter = FilmFilter.ORIGINAL,
                                presetId = FilmPreset.NATURAL_ID,
                                format = state.format,
                                cropPreset = state.cropPreset,
                                rotationDegrees = state.rotationDegrees,
                                showDateStamp = false
                            ),
                            timestampMs = panel.capturedAtMs,
                            includeOverlays = false
                        )
                        originalPanels.add(panelOrig)
                    }
                }

                if (needsOriginalRefresh) {
                    lastGeometryKey = geometryKey
                }
                val finalOriginals = if (needsOriginalRefresh) originalPanels else _uiState.value.stripOriginalBitmaps

                _uiState.update {
                    it.copy(
                        previewBitmap = renderedPanels.firstOrNull(),
                        originalCompareBitmap = finalOriginals.firstOrNull(),
                        stripPreviewBitmaps = renderedPanels,
                        stripOriginalBitmaps = finalOriginals
                    )
                }
                return@launch
            }

            val rendered = imageProcessor.renderEditedPhotoWindow(
                source = source,
                editState = state,
                timestampMs = createdAt,
                includeOverlays = false // Overlays are rendered interactively in Compose above the photo
            )

            val geometryKey = "${state.format.name}_${state.standardAspectRatio.name}_${state.cropPreset.name}_${state.rotationDegrees}"
            val updatedOriginalCompare = if (geometryKey != lastGeometryKey || _uiState.value.originalCompareBitmap == null) {
                lastGeometryKey = geometryKey
                imageProcessor.renderEditedPhotoWindow(
                    source = source,
                    editState = PhotoEditState(
                        filter = FilmFilter.ORIGINAL,
                        presetId = FilmPreset.NATURAL_ID,
                        format = state.format,
                        standardAspectRatio = state.standardAspectRatio,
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
                    originalCompareBitmap = updatedOriginalCompare,
                    stripPreviewBitmaps = emptyList(),
                    stripOriginalBitmaps = emptyList()
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        renderJob?.cancel()
        renderJob = null
        // Clear references without synchronous recycle() so an in-flight Dispatchers.Default
        // grading pass or Compose exit transition can never hit a recycled-bitmap crash;
        // Android's NativeAllocationRegistry reclaims unreferenced Bitmaps safely via GC.
        stripSourceCache.clear()
        sourcePreviewBitmap = null
        _uiState.update {
            it.copy(
                previewBitmap = null,
                originalCompareBitmap = null,
                stripPreviewBitmaps = emptyList(),
                stripOriginalBitmaps = emptyList(),
                editorThumbBase = null
            )
        }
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
