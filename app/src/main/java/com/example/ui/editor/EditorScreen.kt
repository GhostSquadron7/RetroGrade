package com.example.ui.editor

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.CropRotate
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.PhotoSizeSelectActual
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.imaging.PresetThumbnailCache
import com.example.ui.components.PresetBrowserBottomSheet
import com.example.ui.theme.TerracottaCoral

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    presetThumbnailCache: PresetThumbnailCache,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val userSettings by viewModel.settings.collectAsStateWithLifecycle()
    val performanceConfig by viewModel.performanceConfig.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPresetBrowser by remember { mutableStateOf(false) }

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
            .statusBarsPadding()
            .navigationBarsPadding()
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
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                    color = MaterialTheme.colorScheme.onBackground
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
                Button(
                    onClick = { viewModel.saveEdits(onSaved) },
                    enabled = !uiState.isLoading && !uiState.isSaving && uiState.photo != null,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_save_button")
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.editor_save), color = Color.White)
                    }
                }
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
                        originalBitmap = uiState.originalCompareBitmap,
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
                // Active Tool Panel
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 148.dp, max = 236.dp)
                ) {
                    when (uiState.activeTab) {
                        EditorTab.FILTERS -> PresetsToolPanel(
                            editState = uiState.editState,
                            activeCategory = uiState.activePresetCategory,
                            favoriteIds = userSettings.favoritePresetIds,
                            recentIds = userSettings.recentPresetIds,
                            thumbnailCache = presetThumbnailCache,
                            sourceKey = thumbSourceKey,
                            sourceBitmap = uiState.editorThumbBase,
                            onSelectCategory = { viewModel.selectPresetCategory(it) },
                            onSelectPreset = { viewModel.selectPreset(it) },
                            onIntensityChange = { v ->
                                viewModel.updateAdjustmentLive { it.copy(presetIntensity = v) }
                            },
                            onIntensityFinish = { viewModel.finishAdjustmentDrag() },
                            onOpenBrowser = { showPresetBrowser = true }
                        )
                        EditorTab.ADJUST -> AdjustToolPanel(
                            editState = uiState.editState,
                            onUpdateLive = { viewModel.updateAdjustmentLive(it) },
                            onFinishDrag = { viewModel.finishAdjustmentDrag() },
                            onReset = { viewModel.resetAdjustments() }
                        )
                        EditorTab.FRAMES -> FramesToolPanel(
                            selectedFormat = uiState.editState.format,
                            selectedFrame = uiState.editState.frameStyle,
                            showDateStamp = uiState.editState.showDateStamp,
                            onSelectFormat = { viewModel.selectFormat(it) },
                            onSelectFrame = { viewModel.selectFrameStyle(it) },
                            onToggleDateStamp = { viewModel.toggleDateStamp() }
                        )
                        EditorTab.CROP -> CropRotateToolPanel(
                            selectedCrop = uiState.editState.cropPreset,
                            rotationDegrees = uiState.editState.rotationDegrees,
                            onRotateLeft = { viewModel.rotateBy(-90) },
                            onRotateRight = { viewModel.rotateBy(90) },
                            onSelectCrop = { viewModel.selectCropPreset(it) }
                        )
                        EditorTab.TEXT -> TextAndCaptionToolPanel(
                            caption = uiState.editState.caption,
                            supportsCaption = uiState.editState.format.supportsCaption,
                            selectedTextId = uiState.selectedTextId,
                            onCaptionChange = { viewModel.updateCaption(it) },
                            onAddOverlayText = { text, color, pill ->
                                viewModel.addTextOverlay(text, color, pill)
                            },
                            onRemoveSelectedText = { viewModel.removeTextOverlay(it) }
                        )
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
            selectedPresetId = uiState.editState.resolvedPreset().id,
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

private fun tabIcon(tab: EditorTab): ImageVector = when (tab) {
    EditorTab.FILTERS -> Icons.Default.FilterVintage
    EditorTab.ADJUST -> Icons.Default.Tune
    EditorTab.FRAMES -> Icons.Default.PhotoSizeSelectActual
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
