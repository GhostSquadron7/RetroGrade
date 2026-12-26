package com.example.ui.editor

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
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.CropPreset
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.TerracottaCoral
import java.util.Locale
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
fun FiltersToolPanel(
    selectedFilter: FilmFilter,
    onSelectFilter: (FilmFilter) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    ) {
        items(FilmFilter.entries) { filter ->
            val selected = filter == selectedFilter
            val swatchColor = when (filter) {
                FilmFilter.ORIGINAL -> Color(0xFFE7DFD3)
                FilmFilter.POLAROID_600 -> Color(0xFFE5D8C1)
                FilmFilter.KODACHROME_64 -> Color(0xFFD98A68)
                FilmFilter.PORTRA_WARM -> Color(0xFFEAC7A6)
                FilmFilter.FADED_FILM -> Color(0xFFD5CFC4)
                FilmFilter.RETRO_CHROME -> Color(0xFFC98B7C)
                FilmFilter.FUJI_MINT -> Color(0xFFBBD1C0)
                FilmFilter.NOIR_BW -> Color(0xFF33302E)
                FilmFilter.SOFT_MONO -> Color(0xFF7B7670)
                FilmFilter.SEPIA_HEIRLOOM -> Color(0xFFB5946F)
                FilmFilter.GOLDEN_HOUR -> Color(0xFFE3B167)
                FilmFilter.CINEMATIC -> Color(0xFF56747D)
                FilmFilter.PASTEL_HAZE -> Color(0xFFDAD2E2)
            }
            Surface(
                onClick = { onSelectFilter(filter) },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.testTag("editor_filter_${filter.name.lowercase()}")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 56.dp, height = 42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(swatchColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = filter.category,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = if (filter == FilmFilter.NOIR_BW) Color.White else EspressoCharcoal
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = filter.shortName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun AdjustToolPanel(
    editState: PhotoEditState,
    onUpdateLive: ((PhotoEditState) -> PhotoEditState) -> Unit,
    onFinishDrag: () -> Unit,
    onReset: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Fine-Tune Tone & Film",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onReset, modifier = Modifier.testTag("editor_reset_adjust")) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.editor_reset))
            }
        }

        AdjustmentSliderRow(
            label = "Brightness",
            value = editState.brightness,
            valueRange = -1f..1f,
            displayText = "${(editState.brightness * 100).roundToInt()}",
            onValueChange = { v -> onUpdateLive { it.copy(brightness = v) } },
            onValueChangeFinished = onFinishDrag
        )
        AdjustmentSliderRow(
            label = "Contrast",
            value = editState.contrast,
            valueRange = 0.5f..1.8f,
            displayText = "${(editState.contrast * 100).roundToInt()}%",
            onValueChange = { v -> onUpdateLive { it.copy(contrast = v) } },
            onValueChangeFinished = onFinishDrag
        )
        AdjustmentSliderRow(
            label = "Saturation",
            value = editState.saturation,
            valueRange = 0f..2f,
            displayText = "${(editState.saturation * 100).roundToInt()}%",
            onValueChange = { v -> onUpdateLive { it.copy(saturation = v) } },
            onValueChangeFinished = onFinishDrag
        )
        AdjustmentSliderRow(
            label = "Exposure",
            value = editState.exposure,
            valueRange = -1f..1f,
            displayText = String.format(Locale.US, "%+.1f", editState.exposure),
            onValueChange = { v -> onUpdateLive { it.copy(exposure = v) } },
            onValueChangeFinished = onFinishDrag
        )
        AdjustmentSliderRow(
            label = "Temperature",
            value = editState.temperature,
            valueRange = -1f..1f,
            displayText = String.format(Locale.US, "%+d", (editState.temperature * 100).roundToInt()),
            onValueChange = { v -> onUpdateLive { it.copy(temperature = v) } },
            onValueChangeFinished = onFinishDrag
        )
        AdjustmentSliderRow(
            label = "Film Grain",
            value = editState.grain,
            valueRange = 0f..1f,
            displayText = "${(editState.grain * 100).roundToInt()}%",
            onValueChange = { v -> onUpdateLive { it.copy(grain = v) } },
            onValueChangeFinished = onFinishDrag
        )
        AdjustmentSliderRow(
            label = "Vignette",
            value = editState.vignette,
            valueRange = 0f..1f,
            displayText = "${(editState.vignette * 100).roundToInt()}%",
            onValueChange = { v -> onUpdateLive { it.copy(vignette = v) } },
            onValueChangeFinished = onFinishDrag
        )
    }
}

@Composable
private fun AdjustmentSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayText: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = displayText,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = TerracottaCoral,
                activeTrackColor = TerracottaCoral,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun FramesToolPanel(
    selectedFormat: PhotoFormat,
    selectedFrame: PolaroidFrameStyle,
    showDateStamp: Boolean,
    onSelectFormat: (PhotoFormat) -> Unit,
    onSelectFrame: (PolaroidFrameStyle) -> Unit,
    onToggleDateStamp: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Print Format",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(PhotoFormat.entries) { format ->
                FilterChip(
                    selected = format == selectedFormat,
                    onClick = { onSelectFormat(format) },
                    label = { Text(format.displayName) }
                )
            }
        }

        Text(
            text = "Polaroid Paper Frame",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(PolaroidFrameStyle.entries) { style ->
                val selected = style == selectedFrame
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectFrame(style) }
                        .padding(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(style.paperComposeColor)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = style.displayName.substringBefore(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CalendarToday,
                    contentDescription = null,
                    tint = MustardGold,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Retro Date Stamp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Switch(
                checked = showDateStamp,
                onCheckedChange = { onToggleDateStamp() }
            )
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
    supportsCaption: Boolean,
    selectedTextId: String?,
    onCaptionChange: (String) -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
