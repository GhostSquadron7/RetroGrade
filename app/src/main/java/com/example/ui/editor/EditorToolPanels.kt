package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Details
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.Vignette
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.CaptionFontStyle
import com.example.data.model.CropPreset
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StandardAspectRatio
import com.example.imaging.PresetThumbnailCache
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.ui.components.PresetCategoryChipRow
import com.example.ui.components.PresetThumbnailCarousel
import com.example.ui.theme.CaveatHandwritingFamily
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MrsSaintDelafieldCaptionFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.PinyonScriptCaptionFamily
import com.example.ui.theme.TerracottaCoral
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val VintageInkColors = listOf(
    0xFFFCFBF8.toInt(),
    0xFF231F1C.toInt(),
    0xFFD96B4B.toInt(),
    0xFFC89643.toInt(),
    0xFF6E8B74.toInt(),
    0xFF678091.toInt(),
    0xFFC7797B.toInt(),
    0xFFE8B4BC.toInt()
)

private val VintageStickers = listOf(
    "✨", "🌸", "☀️", "🎞️", "📸", "🌿", "💛", "🍒",
    "🦋", "🌙", "☕", "🌊", "🎈", "⭐", "💌", "🕊️",
    "🌼", "🍓", "💫", "🤎", "🎨", "🎶", "🌈", "🫶"
)

@Composable
fun PresetsToolPanel(
    editState: PhotoEditState,
    activeCategory: PresetCategory,
    favoriteIds: Set<String>,
    recentIds: List<String>,
    thumbnailCache: PresetThumbnailCache,
    sourceKey: String,
    sourceBitmap: Bitmap?,
    onSelectCategory: (PresetCategory) -> Unit,
    onSelectPreset: (FilmPreset) -> Unit,
    onIntensityChange: (Float) -> Unit,
    onIntensityFinish: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    val activePreset = remember(editState.presetId) { editState.resolvedPreset() }
    val filteredPresets = remember(activeCategory, favoriteIds, recentIds) {
        val list = PresetRegistry.filterPresets(
            category = activeCategory,
            query = "",
            favoriteIds = favoriteIds,
            recentIds = recentIds
        )
        if (list.isEmpty()) PresetRegistry.allPresets else list
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Active preset header + 0%..100% intensity slider
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = activePreset.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!activePreset.isNatural) {
                    Text(
                        text = "${(editState.presetIntensity * 100f).roundToInt()}%",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TerracottaCoral
                    )
                }
            }
            Text(
                text = "Hold photo to compare",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!activePreset.isNatural) {
            Slider(
                value = editState.presetIntensity,
                onValueChange = onIntensityChange,
                onValueChangeFinished = onIntensityFinish,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = TerracottaCoral,
                    activeTrackColor = TerracottaCoral,
                    inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("editor_preset_intensity_slider")
            )
        }

        // Category strip
        PresetCategoryChipRow(
            selectedCategory = activeCategory,
            onSelectCategory = onSelectCategory,
            modifier = Modifier.padding(horizontal = 12.dp)
        )

        // Real graded photo thumbnail carousel
        PresetThumbnailCarousel(
            presets = filteredPresets,
            selectedPresetId = activePreset.id,
            favoriteIds = favoriteIds,
            thumbnailCache = thumbnailCache,
            activeCategory = activeCategory,
            sourceKey = sourceKey,
            sourceBitmap = sourceBitmap,
            onSelectPreset = onSelectPreset,
            onOpenBrowser = onOpenBrowser,
            darkChassis = false,
            thumbSize = 54.dp,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

private enum class AdjustmentTool(
    val label: String,
    val icon: ImageVector,
    val range: ClosedFloatingPointRange<Float>,
    val defaultValue: Float
) {
    EXPOSURE("Exposure", Icons.Default.Exposure, -1f..1f, 0f),
    BRIGHTNESS("Brightness", Icons.Default.Brightness6, -1f..1f, 0f),
    CONTRAST("Contrast", Icons.Default.Contrast, 0.5f..1.8f, 1f),
    SATURATION("Saturation", Icons.Default.ColorLens, 0f..2f, 1f),
    TEMPERATURE("Warmth", Icons.Default.Thermostat, -1f..1f, 0f),
    TINT("Tint", Icons.Default.InvertColors, -1f..1f, 0f),
    HIGHLIGHTS("Highlights", Icons.Default.WbSunny, -1f..1f, 0f),
    SHADOWS("Shadows", Icons.Default.Tonality, -1f..1f, 0f),
    FADE("Fade", Icons.Default.Opacity, 0f..1f, 0f),
    GRAIN("Grain", Icons.Default.Grain, 0f..1f, 0f),
    VIGNETTE("Vignette", Icons.Default.Vignette, 0f..1f, 0f),
    SHARPNESS("Sharpness", Icons.Default.Details, 0f..1f, 0f)
}

private fun AdjustmentTool.valueOf(state: PhotoEditState): Float = when (this) {
    AdjustmentTool.EXPOSURE -> state.exposure
    AdjustmentTool.BRIGHTNESS -> state.brightness
    AdjustmentTool.CONTRAST -> state.contrast
    AdjustmentTool.SATURATION -> state.saturation
    AdjustmentTool.TEMPERATURE -> state.temperature
    AdjustmentTool.TINT -> state.tint
    AdjustmentTool.HIGHLIGHTS -> state.highlights
    AdjustmentTool.SHADOWS -> state.shadows
    AdjustmentTool.FADE -> state.fade
    AdjustmentTool.GRAIN -> state.grain
    AdjustmentTool.VIGNETTE -> state.vignette
    AdjustmentTool.SHARPNESS -> state.sharpness
}

private fun AdjustmentTool.applyTo(state: PhotoEditState, value: Float): PhotoEditState = when (this) {
    AdjustmentTool.EXPOSURE -> state.copy(exposure = value)
    AdjustmentTool.BRIGHTNESS -> state.copy(brightness = value)
    AdjustmentTool.CONTRAST -> state.copy(contrast = value)
    AdjustmentTool.SATURATION -> state.copy(saturation = value)
    AdjustmentTool.TEMPERATURE -> state.copy(temperature = value)
    AdjustmentTool.TINT -> state.copy(tint = value)
    AdjustmentTool.HIGHLIGHTS -> state.copy(highlights = value)
    AdjustmentTool.SHADOWS -> state.copy(shadows = value)
    AdjustmentTool.FADE -> state.copy(fade = value)
    AdjustmentTool.GRAIN -> state.copy(grain = value)
    AdjustmentTool.VIGNETTE -> state.copy(vignette = value)
    AdjustmentTool.SHARPNESS -> state.copy(sharpness = value)
}

private fun AdjustmentTool.formatValue(value: Float): String = when (this) {
    AdjustmentTool.EXPOSURE -> String.format(Locale.US, "%+.2f EV", value)
    AdjustmentTool.CONTRAST, AdjustmentTool.SATURATION -> "${(value * 100f).roundToInt()}%"
    AdjustmentTool.FADE, AdjustmentTool.GRAIN, AdjustmentTool.VIGNETTE, AdjustmentTool.SHARPNESS ->
        "${(value * 100f).roundToInt()}%"
    else -> String.format(Locale.US, "%+d", (value * 100f).roundToInt())
}

@Composable
fun AdjustToolPanel(
    editState: PhotoEditState,
    onUpdateLive: ((PhotoEditState) -> PhotoEditState) -> Unit,
    onFinishDrag: () -> Unit,
    onReset: () -> Unit
) {
    var selectedTool by remember { mutableStateOf(AdjustmentTool.EXPOSURE) }
    val currentValue = selectedTool.valueOf(editState)
    val isCurrentModified = abs(currentValue - selectedTool.defaultValue) > 0.01f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Active slider header + numeric readout + Reset controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = selectedTool.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = selectedTool.formatValue(currentValue),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCurrentModified) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrentModified) {
                    TextButton(
                        onClick = {
                            onUpdateLive { selectedTool.applyTo(it, selectedTool.defaultValue) }
                            onFinishDrag()
                        },
                        modifier = Modifier.testTag("editor_reset_single_adjust")
                    ) {
                        Text("Zero")
                    }
                }
                TextButton(
                    onClick = onReset,
                    modifier = Modifier.testTag("editor_reset_adjust")
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.editor_reset))
                }
            }
        }

        // Precision slider for the selected adjustment tool
        Slider(
            value = currentValue,
            onValueChange = { v -> onUpdateLive { selectedTool.applyTo(it, v) } },
            onValueChangeFinished = onFinishDrag,
            valueRange = selectedTool.range,
            colors = SliderDefaults.colors(
                thumbColor = TerracottaCoral,
                activeTrackColor = TerracottaCoral,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("editor_adjust_slider_${selectedTool.name.lowercase(Locale.US)}")
        )

        // Minimal horizontal selector for all 12 optional adjustment tools
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(AdjustmentTool.entries, key = { it.name }) { tool ->
                val selected = tool == selectedTool
                val modified = abs(tool.valueOf(editState) - tool.defaultValue) > 0.01f
                Surface(
                    onClick = { selectedTool = tool },
                    shape = RoundedCornerShape(14.dp),
                    color = when {
                        selected -> EspressoCharcoal
                        modified -> TerracottaCoral.copy(alpha = 0.12f)
                        else -> MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = when {
                            selected -> EspressoCharcoal
                            modified -> TerracottaCoral
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_adjust_tool_${tool.name.lowercase(Locale.US)}")
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = tool.label,
                                tint = when {
                                    selected -> PaperIvory
                                    modified -> TerracottaCoral
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            if (modified && !selected) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(TerracottaCoral)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = tool.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) PaperIvory else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CropRotateToolPanel(
    selectedCrop: CropPreset,
    rotationDegrees: Int,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onSelectCrop: (CropPreset) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onRotateLeft,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("editor_rotate_left")
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rotate -90°")
            }
            OutlinedButton(
                onClick = onRotateRight,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("editor_rotate_right")
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rotate +90°")
            }
        }

        Text(
            text = "Crop Ratio (Current rotation: $rotationDegrees°)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(CropPreset.entries) { preset ->
                FilterChip(
                    selected = preset == selectedCrop,
                    onClick = { onSelectCrop(preset) },
                    label = { Text(preset.label) }
                )
            }
        }
    }
}

@Composable
fun TextAndCaptionToolPanel(
    caption: String,
    captionFontStyle: CaptionFontStyle = CaptionFontStyle.CLASSIC,
    supportsCaption: Boolean,
    selectedTextId: String?,
    onCaptionChange: (String) -> Unit,
    onCaptionFontChange: (CaptionFontStyle) -> Unit = {},
    onAddOverlayText: (String, Int, Boolean) -> Unit,
    onRemoveSelectedText: (String) -> Unit
) {
    var draftOverlay by remember { mutableStateOf("") }
    var chosenColor by remember { mutableIntStateOf(0xFFFCFBF8.toInt()) }
    var usePillBg by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (supportsCaption) {
            OutlinedTextField(
                value = caption,
                onValueChange = onCaptionChange,
                label = { Text("Polaroid Border Caption") },
                placeholder = { Text("Handwritten note beneath photo…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_caption_input")
            )

            CaptionFontSelectorRow(
                selectedFont = captionFontStyle,
                onSelectFont = onCaptionFontChange,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draftOverlay,
                onValueChange = { draftOverlay = it.take(36) },
                label = { Text("Add Photo Label") },
                placeholder = { Text("Drag anywhere on photo") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (draftOverlay.isNotBlank()) {
                        onAddOverlayText(draftOverlay, chosenColor, usePillBg)
                        draftOverlay = ""
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("editor_add_text_button")
            ) {
                Text("Add", color = Color.White)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = usePillBg,
                onClick = { usePillBg = !usePillBg },
                label = { Text("Badge") },
                modifier = Modifier.testTag("editor_text_badge_toggle")
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(VintageInkColors) { argb ->
                    val selected = argb == chosenColor
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .clickable { chosenColor = argb }
                    )
                }
            }
            if (selectedTextId != null) {
                IconButton(onClick = { onRemoveSelectedText(selectedTextId) }) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Remove selected text",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

internal fun resolveCaptionComposeFontFamily(fontStyle: CaptionFontStyle): FontFamily = when (fontStyle) {
    CaptionFontStyle.CLASSIC -> CaveatHandwritingFamily
    CaptionFontStyle.ANTIQUE -> PinyonScriptCaptionFamily
    CaptionFontStyle.SIGNATURE -> MrsSaintDelafieldCaptionFamily
}

/**
 * Compact horizontal Polaroid border caption font selector displaying
 * Classic | Antique | Signature, each with an "Aa" glyph preview rendered
 * using its actual bundled offline font resource.
 */
@Composable
fun CaptionFontSelectorRow(
    selectedFont: CaptionFontStyle,
    onSelectFont: (CaptionFontStyle) -> Unit,
    modifier: Modifier = Modifier,
    tagPrefix: String = "editor_caption_font"
) {
    val sampleText = stringResource(R.string.editor_caption_font_sample)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .selectableGroup()
            .testTag("${tagPrefix}_selector")
    ) {
        CaptionFontStyle.entries.forEach { style ->
            val isSelected = style == selectedFont
            val label = when (style) {
                CaptionFontStyle.CLASSIC -> stringResource(R.string.editor_caption_font_classic)
                CaptionFontStyle.ANTIQUE -> stringResource(R.string.editor_caption_font_antique)
                CaptionFontStyle.SIGNATURE -> stringResource(R.string.editor_caption_font_signature)
            }
            val cd = stringResource(R.string.editor_caption_font_cd, label)
            val fontFamily = remember(style) { resolveCaptionComposeFontFamily(style) }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) {
                    TerracottaCoral.copy(alpha = 0.13f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) {
                        TerracottaCoral
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .selectable(
                        selected = isSelected,
                        onClick = { onSelectFont(style) },
                        role = Role.RadioButton
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = cd
                    }
                    .testTag("${tagPrefix}_${style.id}")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                ) {
                    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val dampedPreviewSp = (style.selectorPreviewSp / fontScale.coerceAtMost(1.45f) *
                        fontScale.coerceAtMost(1.18f))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.heightIn(min = 26.dp)
                    ) {
                        Text(
                            text = sampleText,
                            fontFamily = fontFamily,
                            fontSize = dampedPreviewSp.sp,
                            lineHeight = (dampedPreviewSp * 1.32f).sp,
                            color = if (isSelected) TerracottaCoral else EspressoCharcoal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun StickersToolPanel(
    selectedStickerId: String?,
    onAddSticker: (String) -> Unit,
    onScaleSticker: (Float) -> Unit,
    onRemoveSticker: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selectedStickerId != null) "Drag sticker on photo or resize:" else "Tap a sticker to place on photo:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (selectedStickerId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onScaleSticker(-0.18f) }) {
                        Icon(Icons.Default.Remove, contentDescription = "Shrink sticker")
                    }
                    IconButton(onClick = { onScaleSticker(0.18f) }) {
                        Icon(Icons.Default.Add, contentDescription = "Enlarge sticker")
                    }
                    IconButton(onClick = { onRemoveSticker(selectedStickerId) }) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Delete sticker",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(VintageStickers) { emoji ->
                Surface(
                    onClick = { onAddSticker(emoji) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        modifier = Modifier.size(50.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = emoji, fontSize = 26.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun DrawToolPanel(
    selectedColorArgb: Int,
    selectedWidthFraction: Float,
    hasStrokes: Boolean,
    onSelectColor: (Int) -> Unit,
    onSelectWidth: (Float) -> Unit,
    onClearStrokes: () -> Unit
) {
    val brushSizes = listOf(
        "Fine" to 0.007f,
        "Pen" to 0.014f,
        "Marker" to 0.026f,
        "Bold" to 0.042f
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Draw directly on the photo",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (hasStrokes) {
                TextButton(onClick = onClearStrokes) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(VintageInkColors) { argb ->
                val selected = argb == selectedColorArgb
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { onSelectColor(argb) }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            brushSizes.forEach { (label, widthFraction) ->
                val selected = kotlin.math.abs(selectedWidthFraction - widthFraction) < 0.002f
                FilterChip(
                    selected = selected,
                    onClick = { onSelectWidth(widthFraction) },
                    label = { Text(label) }
                )
            }
        }
    }
}
