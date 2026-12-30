package com.example.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.example.ui.system.immersiveSafeAreaPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.CropRotate
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PhotoSizeSelectActual
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.frame.FrameThumbnailCache
import com.example.frame.PrintFrameRenderer
import com.example.imaging.PresetThumbnailCache
import com.example.ui.components.PresetBrowserBottomSheet
import com.example.ui.theme.TerracottaCoral

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    presetThumbnailCache: PresetThumbnailCache,
    frameRenderer: PrintFrameRenderer? = null,
    frameThumbnailCache: FrameThumbnailCache? = null,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val userSettings by viewModel.settings.collectAsStateWithLifecycle()
    val performanceConfig by viewModel.performanceConfig.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPresetBrowser by remember { mutableStateOf(false) }
    var pendingReplacePanelIndex by remember { mutableStateOf<Int?>(null) }

    val replacePanelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val idx = pendingReplacePanelIndex
        pendingReplacePanelIndex = null
        if (uri != null && idx != null) {
            viewModel.replaceStripPanelFromUri(idx, uri)
        }
    }

    val thumbSourceKey = remember(uiState.photo?.id, uiState.photo?.updatedAt) {
        "editor_${uiState.photo?.id ?: 0L}"
    }

    LaunchedEffect(uiState.errorMessage, uiState.photo) {
        val msg = uiState.errorMessage
        if (msg != null && uiState.photo != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .immersiveSafeAreaPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Toolbar: Back, Compare (Hold), Undo, Redo, Save
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = {
                        viewModel.soundAndHaptics.playButtonTap()
                        onBack()
                    },
                    modifier = Modifier.testTag("editor_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
                Text(
                    text = stringResource(R.string.editor_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Press-and-hold Original vs Edited compare control
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (uiState.isComparingOriginal) TerracottaCoral.copy(alpha = 0.16f)
                            else Color.Transparent
                        )
                        .pointerInput(uiState.originalCompareBitmap) {
                            detectTapGestures(
                                onPress = {
                                    viewModel.setComparingOriginal(true)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        viewModel.setComparingOriginal(false)
                                    }
                                }
                            )
                        }
                        .testTag("editor_compare_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Compare,
                        contentDescription = "Hold to compare original photo",
                        tint = if (uiState.isComparingOriginal) TerracottaCoral else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp)
                    )
                }

                IconButton(
                    onClick = { viewModel.undo() },
                    enabled = uiState.canUndo,
                    modifier = Modifier.testTag("editor_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.editor_undo_cd)
                    )
                }
                IconButton(
                    onClick = { viewModel.redo() },
                    enabled = uiState.canRedo,
                    modifier = Modifier.testTag("editor_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.editor_redo_cd)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                EditorSaveCheckButton(
                    enabled = !uiState.isLoading && !uiState.isSaving && uiState.photo != null,
                    isSaving = uiState.isSaving,
                    onClick = { viewModel.saveEdits(onSaved) }
                )
            }
        }

        // Interactive Polaroid Canvas Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                uiState.isLoading -> {
                    CircularProgressIndicator(color = TerracottaCoral)
                }
                uiState.errorMessage != null && uiState.photo == null -> {
                    Text(
                        text = uiState.errorMessage ?: "Unable to load photo.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                else -> {
                    EditorCanvasPreview(
                        bitmap = uiState.previewBitmap,
                        frameRenderer = frameRenderer,
                        photoTimestampMs = uiState.photo?.createdAt ?: System.currentTimeMillis(),
                        originalBitmap = uiState.originalCompareBitmap,
                        stripBitmaps = uiState.stripPreviewBitmaps,
                        stripOriginalBitmaps = uiState.stripOriginalBitmaps,
                        selectedStripPanelIndex = uiState.selectedStripPanelIndex,
                        onSelectStripPanel = { viewModel.selectStripPanel(it) },
                        isComparingOriginal = uiState.isComparingOriginal,
                        onCompareHoldChanged = { viewModel.setComparingOriginal(it) },
                        editState = uiState.editState,
                        activeTab = uiState.activeTab,
                        activeStroke = uiState.activeStroke,
                        selectedStickerId = uiState.selectedStickerId,
                        selectedTextId = uiState.selectedTextId,
                        onSelectSticker = { viewModel.selectSticker(it) },
                        onMoveSticker = { id, dx, dy -> viewModel.moveSticker(id, dx, dy) },
                        onSelectText = { viewModel.selectTextOverlay(it) },
                        onMoveText = { id, dx, dy -> viewModel.moveTextOverlay(id, dx, dy) },
                        onStartStroke = { viewModel.startStroke(it) },
                        onAppendStroke = { viewModel.appendStrokePoint(it) },
                        onFinishStroke = { viewModel.finishStroke() },
                        onOverlayDragStart = { viewModel.beginOverlayDrag() },
                        performanceConfig = performanceConfig
                    )
                }
            }
        }

        // Bottom Studio Tool Drawer
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Triple Shot Strip per-panel selector, reorder, and photo replacement bar
                if (uiState.editState.isTripleShotStrip) {
                    TripleShotStripEditorBar(
                        selectedPanelIndex = uiState.selectedStripPanelIndex,
                        isReplacingPanel = uiState.isReplacingPanel,
                        onSelectPanel = { viewModel.selectStripPanel(it) },
                        onMoveUp = { idx -> viewModel.moveStripPanel(idx, -1) },
                        onMoveDown = { idx -> viewModel.moveStripPanel(idx, +1) },
                        onReplacePhoto = { idx ->
                            pendingReplacePanelIndex = idx
                            replacePanelPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                // Active Tool Panel
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 148.dp, max = 236.dp)
                ) {
                    when (uiState.activeTab) {
                        EditorTab.FILTERS -> PresetsToolPanel(
                            editState = uiState.activePresetEditState,
                            activeCategory = uiState.activePresetCategory,
                            favoriteIds = userSettings.favoritePresetIds,
                            recentIds = userSettings.recentPresetIds,
                            thumbnailCache = presetThumbnailCache,
                            sourceKey = thumbSourceKey,
                            sourceBitmap = uiState.editorThumbBase,
                            onSelectCategory = { viewModel.selectPresetCategory(it) },
                            onSelectPreset = { viewModel.selectPreset(it) },
                            onIntensityChange = { v ->
                                viewModel.updatePresetIntensityLive(v)
                            },
                            onIntensityFinish = { viewModel.finishAdjustmentDrag() },
                            onOpenBrowser = { showPresetBrowser = true }
                        )
                        EditorTab.ADJUST -> AdjustToolPanel(
                            editState = uiState.editState,
                            onUpdateLive = { viewModel.updateAdjustmentLive(transform = it) },
                            onFinishDrag = { viewModel.finishAdjustmentDrag() },
                            onReset = { viewModel.resetAdjustments() }
                        )
                        EditorTab.FRAMES -> FramesToolPanel(
                            editState = uiState.editState,
                            activeCategory = uiState.activeFrameCategory,
                            frameThumbnailCache = frameThumbnailCache,
                            sourceKey = thumbSourceKey,
                            sourceBitmap = uiState.editorThumbBase,
                            onSelectCategory = { viewModel.selectFrameCategory(it) },
                            onSelectFrame = { viewModel.selectPrintFrame(it) },
                            onSelectFormat = { viewModel.selectFormat(it) },
                            onSelectStandardRatio = { viewModel.selectStandardAspectRatio(it) },
                            onToggleAddFrameToStandard = { viewModel.toggleAddFrameToStandard() },
                            onSetCustomBorderColor = { viewModel.setCustomBorderColor(it) },
                            onUpdateBorderThicknessLive = { viewModel.updateBorderThicknessLive(it) },
                            onUpdateCornerRadiusLive = { viewModel.updateCornerRadiusLive(it) },
                            onUpdateTextureIntensityLive = { viewModel.updateTextureIntensityLive(it) },
                            onFinishSliderDrag = { viewModel.finishAdjustmentDrag() },
                            onToggleMemoryArea = { viewModel.toggleMemoryArea() },
                            onCaptionChange = { viewModel.updateCaption(it) },
                            onCaptionFontChange = { viewModel.selectCaptionFont(it) },
                            onToggleDateStamp = { viewModel.toggleDateStamp() },
                            onResetToOriginalWhite = { viewModel.resetFrameToOriginalWhite() },
                            onUpdateFrameEditableText = { slotId, value ->
                                viewModel.updateFrameEditableText(slotId, value)
                            },
                            onResetFrameEditableText = { viewModel.resetFrameEditableText() }
                        )
                        EditorTab.SIGNATURE -> SignatureToolPanel(
                            editState = uiState.editState,
                            onSetEnabled = { viewModel.setSignatureEnabled(it) },
                            onSetPosition = { viewModel.setSignaturePosition(it) },
                            onSetSize = { viewModel.setSignatureSize(it) },
                            onUpdateOpacityLive = { viewModel.updateSignatureOpacityLive(it) },
                            onFinishOpacityDrag = { viewModel.finishSignatureOpacityDrag() },
                            onToggleAddFrameToStandard = { viewModel.toggleAddFrameToStandard() },
                            onResetSignature = { viewModel.resetSignatureWatermark() }
                        )
                        EditorTab.CROP -> CropRotateToolPanel(
                            selectedCrop = uiState.editState.cropPreset,
                            rotationDegrees = uiState.editState.rotationDegrees,
                            onRotateLeft = { viewModel.rotateBy(-90) },
                            onRotateRight = { viewModel.rotateBy(90) },
                            onSelectCrop = { viewModel.selectCropPreset(it) }
                        )
                        EditorTab.TEXT -> {
                            val activeFrameDef = uiState.editState.frameCustomization.resolvedDefinition()
                            val hasActiveBorder = uiState.editState.format != com.example.data.model.PhotoFormat.STANDARD_PHOTO ||
                                uiState.editState.frameCustomization.addFrameToStandard
                            val supportsMemoryCaption = hasActiveBorder &&
                                activeFrameDef.supportsMemoryArea &&
                                uiState.editState.frameCustomization.effectiveShowMemoryArea(
                                    uiState.editState.format.frameConfig.memoryAreaSpec.supportsCaption
                                )
                            TextAndCaptionToolPanel(
                                caption = uiState.editState.caption,
                                captionFontStyle = uiState.editState.captionFontStyle,
                                supportsCaption = supportsMemoryCaption,
                                selectedTextId = uiState.selectedTextId,
                                onCaptionChange = { viewModel.updateCaption(it) },
                                onCaptionFontChange = { viewModel.selectCaptionFont(it) },
                                onAddOverlayText = { text, color, pill ->
                                    viewModel.addTextOverlay(text, color, pill)
                                },
                                onRemoveSelectedText = { viewModel.removeTextOverlay(it) }
                            )
                        }
                        EditorTab.STICKERS -> StickersToolPanel(
                            selectedStickerId = uiState.selectedStickerId,
                            onAddSticker = { viewModel.addSticker(it) },
                            onScaleSticker = { viewModel.scaleSelectedSticker(it) },
                            onRemoveSticker = { viewModel.removeSticker(it) }
                        )
                        EditorTab.DRAW -> DrawToolPanel(
                            selectedColorArgb = uiState.selectedBrushColorArgb,
                            selectedWidthFraction = uiState.selectedBrushWidthFraction,
                            hasStrokes = uiState.editState.brushStrokes.isNotEmpty(),
                            onSelectColor = { viewModel.selectBrushColor(it) },
                            onSelectWidth = { viewModel.selectBrushWidth(it) },
                            onClearStrokes = { viewModel.clearBrushStrokes() }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Tool Category Tab Bar
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = EditorTab.entries,
                        key = { it.name }
                    ) { tab ->
                        val selected = tab == uiState.activeTab
                        EditorTabButton(
                            tab = tab,
                            icon = tabIcon(tab),
                            selected = selected,
                            onClick = { viewModel.selectTab(tab) }
                        )
                    }
                }
            }
        }
    }

    SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    )

    if (showPresetBrowser) {
        PresetBrowserBottomSheet(
            selectedPresetId = uiState.activePresetEditState.resolvedPreset().id,
            activeCategory = uiState.activePresetCategory,
            searchQuery = uiState.presetSearchQuery,
            favoriteIds = userSettings.favoritePresetIds,
            recentIds = userSettings.recentPresetIds,
            thumbnailCache = presetThumbnailCache,
            sourceKey = thumbSourceKey,
            sourceBitmap = uiState.editorThumbBase,
            onSelectCategory = { viewModel.selectPresetCategory(it) },
            onSearchQueryChange = { viewModel.updatePresetSearchQuery(it) },
            onSelectPreset = { viewModel.selectPreset(it) },
            onToggleFavorite = { viewModel.toggleFavoritePreset(it) },
            onDismiss = { showPresetBrowser = false }
        )
    }
    }
}

@Composable
private fun TripleShotStripEditorBar(
    selectedPanelIndex: Int?,
    isReplacingPanel: Boolean,
    onSelectPanel: (Int?) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onReplacePhoto: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("editor_triple_shot_panel_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StripPanelSelectorPill(
                label = stringResource(R.string.editor_strip_all_panels),
                selected = selectedPanelIndex == null,
                onClick = { onSelectPanel(null) },
                testTag = "editor_strip_panel_all"
            )
            for (idx in 0..2) {
                StripPanelSelectorPill(
                    label = "${idx + 1}",
                    selected = selectedPanelIndex == idx,
                    onClick = { onSelectPanel(idx) },
                    testTag = "editor_strip_panel_$idx"
                )
            }
        }

        if (selectedPanelIndex != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = { onMoveUp(selectedPanelIndex) },
                    enabled = selectedPanelIndex > 0 && !isReplacingPanel,
                    modifier = Modifier.testTag("editor_strip_move_up")
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowUpward,
                        contentDescription = stringResource(R.string.editor_strip_move_up_cd),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { onMoveDown(selectedPanelIndex) },
                    enabled = selectedPanelIndex < 2 && !isReplacingPanel,
                    modifier = Modifier.testTag("editor_strip_move_down")
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowDownward,
                        contentDescription = stringResource(R.string.editor_strip_move_down_cd),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Surface(
                    onClick = { onReplacePhoto(selectedPanelIndex) },
                    enabled = !isReplacingPanel,
                    shape = RoundedCornerShape(10.dp),
                    color = TerracottaCoral.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, TerracottaCoral.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_strip_replace_photo")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = TerracottaCoral,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.editor_strip_replace_panel),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TerracottaCoral
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StripPanelSelectorPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(
                1.dp,
                if (selected) TerracottaCoral else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

private fun tabIcon(tab: EditorTab): ImageVector = when (tab) {
    EditorTab.FILTERS -> Icons.Default.FilterVintage
    EditorTab.ADJUST -> Icons.Default.Tune
    EditorTab.FRAMES -> Icons.Default.PhotoSizeSelectActual
    EditorTab.SIGNATURE -> Icons.Default.Verified
    EditorTab.CROP -> Icons.Default.CropRotate
    EditorTab.TEXT -> Icons.Default.TextFields
    EditorTab.STICKERS -> Icons.Default.EmojiEmotions
    EditorTab.DRAW -> Icons.Default.Brush
}

@Composable
private fun EditorTabButton(
    tab: EditorTab,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("editor_tab_${tab.name.lowercase()}")
    ) {
        Icon(
            imageVector = icon,
            contentDescription = tab.label,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Compact 48dp rounded-square icon-only Save button for Photo Studio's top-right action bar.
 * Displays only a centered white checkmark on RetroGrade's TerracottaCoral orange surface,
 * with a "Save edits" accessibility content description and duplicate-tap protection while saving.
 */
@Composable
internal fun EditorSaveCheckButton(
    enabled: Boolean,
    isSaving: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val saveEditsCd = stringResource(R.string.editor_save_edits_cd)
    Button(
        onClick = onClick,
        enabled = enabled && !isSaving,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = TerracottaCoral,
            contentColor = Color.White,
            disabledContainerColor = TerracottaCoral.copy(alpha = 0.55f),
            disabledContentColor = Color.White.copy(alpha = 0.85f)
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .size(48.dp)
            .testTag("editor_save_button")
    ) {
        if (isSaving) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.2.dp,
                modifier = Modifier
                    .size(20.dp)
                    .testTag("editor_save_progress")
            )
        } else {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = saveEditsCd,
                tint = Color.White,
                modifier = Modifier.size(23.dp)
            )
        }
    }
}

