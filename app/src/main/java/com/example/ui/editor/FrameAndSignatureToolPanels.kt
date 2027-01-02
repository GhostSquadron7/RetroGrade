package com.example.ui.editor

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.CaptionFontStyle
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.StandardAspectRatio
import com.example.frame.FrameCustomizationState
import com.example.frame.FrameThumbnailCache
import com.example.frame.PrintFrameCategory
import com.example.frame.PrintFrameDefinition
import com.example.frame.PrintFrameRegistry
import com.example.frame.SignaturePosition
import com.example.frame.SignatureSize
import com.example.frame.SignatureWatermarkConfig
import com.example.ui.components.SnaporaWordmark
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Post-capture Vintage & Modern Print Frame customization panel.
 * Supports:
 * - Original White + 5 Vintage Heritage + 6 Modern Minimalist frames with live user-photo thumbnails
 * - Border colour (curated 10-colour palette + custom RGB picker)
 * - Border thickness, corner radius, paper texture intensity, memory area toggle, handwritten caption, date stamp
 * - Standard mode remains borderless by default with an explicit opt-in "Add Frame Border" toggle
 * - Restore Original White with a single tap
 */
@Composable
fun FramesToolPanel(
    editState: PhotoEditState,
    activeCategory: PrintFrameCategory,
    frameThumbnailCache: FrameThumbnailCache?,
    sourceKey: String,
    sourceBitmap: Bitmap?,
    onSelectCategory: (PrintFrameCategory) -> Unit,
    onSelectFrame: (PrintFrameDefinition) -> Unit,
    onSelectFormat: (PhotoFormat) -> Unit,
    onSelectStandardRatio: (StandardAspectRatio) -> Unit,
    onToggleAddFrameToStandard: () -> Unit,
    onSetCustomBorderColor: (Int?) -> Unit,
    onUpdateBorderThicknessLive: (Float) -> Unit,
    onUpdateCornerRadiusLive: (Float) -> Unit,
    onUpdateTextureIntensityLive: (Float) -> Unit,
    onFinishSliderDrag: () -> Unit,
    onToggleMemoryArea: () -> Unit,
    onCaptionChange: (String) -> Unit,
    onCaptionFontChange: (CaptionFontStyle) -> Unit = {},
    onToggleDateStamp: () -> Unit,
    onResetToOriginalWhite: () -> Unit,
    onUpdateFrameEditableText: (slotId: String, value: String) -> Unit = { _, _ -> },
    onResetFrameEditableText: () -> Unit = {}
) {
    var showCustomizeControls by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }

    val frameCust = editState.frameCustomization
    val activeDef = frameCust.resolvedDefinition()
    val isStandard = editState.format == PhotoFormat.STANDARD_PHOTO
    val hasBorder = editState.format.frameConfig.borderSpec.hasPaperBorder ||
        (isStandard && frameCust.addFrameToStandard)
    val framesInCategory = remember(activeCategory) {
        PrintFrameRegistry.framesForCategory(activeCategory)
    }
    val categoryListState = rememberLazyListState()
    LaunchedEffect(activeCategory) {
        categoryListState.animateScrollToItem(activeCategory.ordinal)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header strip: Category Pills (Original / Vintage / Modern / Poster) + Customize Toggle + Reset
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(
                state = categoryListState,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_frame_category_row")
            ) {
                items(PrintFrameCategory.entries, key = { it.name }) { category ->
                    val selected = !showCustomizeControls && category == activeCategory
                    FrameCategoryPill(
                        label = category.displayName,
                        selected = selected,
                        onClick = {
                            showCustomizeControls = false
                            onSelectCategory(category)
                        },
                        testTag = "editor_frame_cat_${category.name.lowercase(Locale.US)}"
                    )
                }
                item(key = "customize_toggle") {
                    FrameCategoryPill(
                        label = stringResource(R.string.editor_frame_customize),
                        selected = showCustomizeControls,
                        icon = Icons.Default.Tune,
                        onClick = { showCustomizeControls = !showCustomizeControls },
                        testTag = "editor_frame_customize_toggle"
                    )
                }
            }

            if (!frameCust.isDefaultOriginalWhite()) {
                TextButton(
                    onClick = onResetToOriginalWhite,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_frame_reset_white")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = TerracottaCoral,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = stringResource(R.string.editor_reset),
                        style = MaterialTheme.typography.labelMedium,
                        color = TerracottaCoral
                    )
                }
            }
        }

        // Standard Mode: Borderless by default + opt-in Add Frame Border + Aspect Ratios
        if (isStandard) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.editor_standard_add_border_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (frameCust.addFrameToStandard) {
                            stringResource(R.string.editor_standard_border_active_desc)
                        } else {
                            stringResource(R.string.editor_standard_borderless_desc)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = frameCust.addFrameToStandard,
                    onCheckedChange = { onToggleAddFrameToStandard() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = TerracottaCoral
                    ),
                    modifier = Modifier.testTag("editor_standard_add_border_switch")
                )
            }
        }

        if (!showCustomizeControls) {
            // Horizontally scrollable lazy user-photo frame thumbnails
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_frame_thumbnail_row")
            ) {
                items(framesInCategory, key = { it.id }) { def ->
                    val selected = hasBorder && frameCust.frameId == def.id
                    FrameThumbnailCard(
                        definition = def,
                        selected = selected,
                        frameThumbnailCache = frameThumbnailCache,
                        sourceKey = sourceKey,
                        sourceBitmap = sourceBitmap,
                        format = editState.format,
                        onClick = { onSelectFrame(def) }
                    )
                }
            }

            // Active frame description + Print Format & Standard Aspect Ratio selector
            Text(
                text = if (hasBorder) {
                    "${activeDef.name} — ${activeDef.description}"
                } else {
                    stringResource(R.string.editor_standard_borderless_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            // Conditional editable text controls — shown ONLY for poster frames with editable slots
            // (Postcard destination/stamp & Art Print headline). All other frames remain strictly fixed.
            if (hasBorder && activeDef.hasEditableText) {
                PosterEditableTextCard(
                    definition = activeDef,
                    frameCustomization = frameCust,
                    onUpdateText = onUpdateFrameEditableText,
                    onResetText = onResetFrameEditableText
                )
            }

            // Print Format selector (preserves Classic, Mini, Square, Strip, Standard)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(PhotoFormat.entries, key = { it.name }) { format ->
                    FilterChip(
                        selected = format == editState.format,
                        onClick = { onSelectFormat(format) },
                        label = { Text(format.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TerracottaCoral.copy(alpha = 0.16f),
                            selectedLabelColor = TerracottaCoral
                        ),
                        modifier = Modifier.testTag("editor_format_chip_${format.name.lowercase(Locale.US)}")
                    )
                }
            }

            if (editState.format.frameConfig.supportsStandardAspectRatioSelector) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(StandardAspectRatio.entries, key = { it.name }) { ratio ->
                        FilterChip(
                            selected = ratio == editState.standardAspectRatio,
                            onClick = { onSelectStandardRatio(ratio) },
                            label = { Text(ratio.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TerracottaCoral.copy(alpha = 0.16f),
                                selectedLabelColor = TerracottaCoral
                            ),
                            modifier = Modifier.testTag("editor_standard_ratio_${ratio.tagSuffix}")
                        )
                    }
                }
            }

            // Retro Date Stamp toggle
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
                        text = stringResource(R.string.editor_retro_date_stamp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Switch(
                    checked = editState.showDateStamp,
                    onCheckedChange = { onToggleDateStamp() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = TerracottaCoral
                    ),
                    modifier = Modifier.testTag("editor_frame_date_stamp_switch")
                )
            }
        } else {
            // Customize Controls View: Colour, Thickness, Corner Radius, Paper Texture, Memory Area, Caption
            if (!hasBorder && isStandard) {
                OutlinedButton(
                    onClick = onToggleAddFrameToStandard,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .heightIn(min = 48.dp)
                        .testTag("editor_standard_enable_border_cta")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = null,
                        tint = TerracottaCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.editor_standard_enable_border_button),
                        color = TerracottaCoral
                    )
                }
            } else {
                // Editable text controls also accessible inside Customize view for Postcard & Art Print
                if (activeDef.hasEditableText) {
                    PosterEditableTextCard(
                        definition = activeDef,
                        frameCustomization = frameCust,
                        onUpdateText = onUpdateFrameEditableText,
                        onResetText = onResetFrameEditableText
                    )
                }

                val locksBorderColor = activeDef.isFullBleedPoster ||
                    activeDef.decorationStyle == com.example.frame.FrameDecorationStyle.POSTER_FILM_POSTER

                // 1. Border Colour Swatches + Custom RGB Picker (hidden on full-bleed Magazine Cover & matte-black Film Poster)
                if (!locksBorderColor) {
                    Text(
                        text = stringResource(R.string.editor_frame_border_color),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_frame_color_palette")
                    ) {
                        // Frame default swatch
                        item(key = "color_default") {
                            val isDefaultSelected = frameCust.customBorderColorArgb == null
                            BorderColorSwatch(
                                label = "Auto",
                                color = activeDef.defaultBorderComposeColor,
                                selected = isDefaultSelected,
                                onClick = { onSetCustomBorderColor(null) },
                                testTag = "editor_frame_color_auto"
                            )
                        }
                        items(FrameCustomizationState.CURATED_BORDER_COLORS, key = { it.first }) { (name, argb) ->
                            val selected = frameCust.customBorderColorArgb == argb
                            BorderColorSwatch(
                                label = name.substringAfterLast(" "),
                                color = Color(argb),
                                selected = selected,
                                onClick = { onSetCustomBorderColor(argb) },
                                testTag = "editor_frame_color_${name.lowercase(Locale.US).replace(' ', '_')}"
                            )
                        }
                        // Custom RGB picker trigger
                        item(key = "color_custom_rgb") {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showCustomColorDialog = true }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                    .testTag("editor_frame_color_custom_rgb")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .border(1.dp, TerracottaCoral, CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ColorLens,
                                        contentDescription = stringResource(R.string.editor_frame_custom_color),
                                        tint = TerracottaCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Custom",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // 2. Border Thickness Slider (hidden on full-bleed posters with 0px border)
                if (!activeDef.isFullBleedPoster) {
                    CompactFrameSlider(
                        label = stringResource(R.string.editor_frame_thickness),
                        valueText = "${(frameCust.borderThicknessScale * 100f).roundToInt()}%",
                        value = frameCust.borderThicknessScale,
                        range = FrameCustomizationState.MIN_THICKNESS_SCALE..FrameCustomizationState.MAX_THICKNESS_SCALE,
                        onValueChange = onUpdateBorderThicknessLive,
                        onValueChangeFinished = onFinishSliderDrag,
                        testTag = "editor_frame_thickness_slider"
                    )
                }

                // 3. Corner Radius Slider
                val cornerFraction = frameCust.effectiveCornerRadiusFraction()
                CompactFrameSlider(
                    label = stringResource(R.string.editor_frame_corner_radius),
                    valueText = "${((cornerFraction / FrameCustomizationState.MAX_CORNER_RADIUS_FRACTION) * 100f).roundToInt()}%",
                    value = cornerFraction,
                    range = 0f..FrameCustomizationState.MAX_CORNER_RADIUS_FRACTION,
                    onValueChange = onUpdateCornerRadiusLive,
                    onValueChangeFinished = onFinishSliderDrag,
                    testTag = "editor_frame_corner_slider"
                )

                // 4. Paper Texture Intensity Slider (hidden on full-bleed posters with no visible paper border)
                if (!activeDef.isFullBleedPoster) {
                    val textureVal = frameCust.effectiveTextureIntensity()
                    CompactFrameSlider(
                        label = stringResource(R.string.editor_frame_paper_texture),
                        valueText = "${(textureVal * 100f).roundToInt()}%",
                        value = textureVal,
                        range = 0f..1f,
                        onValueChange = onUpdateTextureIntensityLive,
                        onValueChangeFinished = onFinishSliderDrag,
                        testTag = "editor_frame_texture_slider"
                    )
                }

                // 5. Bottom Memory Area toggle & Handwritten Memory text field (shown only for frames supporting a memory area)
                if (activeDef.supportsMemoryArea) {
                    val memoryAreaVisible = frameCust.effectiveShowMemoryArea(
                        editState.format.frameConfig.memoryAreaSpec.supportsCaption
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.EditNote,
                                contentDescription = null,
                                tint = TerracottaCoral,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.editor_frame_memory_area),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Switch(
                            checked = memoryAreaVisible,
                            onCheckedChange = { onToggleMemoryArea() },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = TerracottaCoral
                            ),
                            modifier = Modifier.testTag("editor_frame_memory_area_switch")
                        )
                    }

                    if (memoryAreaVisible) {
                        OutlinedTextField(
                            value = editState.caption,
                            onValueChange = onCaptionChange,
                            singleLine = true,
                            label = { Text(stringResource(R.string.editor_frame_memory_caption_label)) },
                            placeholder = { Text("Summer in Kyoto, 1998") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("editor_frame_memory_caption_input")
                        )

                        CaptionFontSelectorRow(
                            selectedFont = editState.captionFontStyle,
                            onSelectFont = onCaptionFontChange,
                            tagPrefix = "editor_frame_caption_font",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        )
                    }
                }

                // 6. Date stamp toggle & Restore Original White action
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
                            text = stringResource(R.string.editor_retro_date_stamp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Switch(
                        checked = editState.showDateStamp,
                        onCheckedChange = { onToggleDateStamp() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = TerracottaCoral
                        ),
                        modifier = Modifier.testTag("editor_frame_customize_date_switch")
                    )
                }

                OutlinedButton(
                    onClick = onResetToOriginalWhite,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .heightIn(min = 48.dp)
                        .testTag("editor_frame_restore_original_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = EspressoCharcoal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.editor_frame_restore_original_white),
                        color = EspressoCharcoal
                    )
                }
            }
        }
    }

    if (showCustomColorDialog) {
        CustomBorderColorDialog(
            initialColorArgb = frameCust.effectiveBorderColorArgb(),
            onConfirm = { chosenArgb ->
                onSetCustomBorderColor(chosenArgb)
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }
}

@Composable
private fun PosterEditableTextCard(
    definition: PrintFrameDefinition,
    frameCustomization: FrameCustomizationState,
    onUpdateText: (slotId: String, value: String) -> Unit,
    onResetText: () -> Unit
) {
    val hintText = when (definition.id) {
        PrintFrameRegistry.POSTER_POSTCARD_ID -> stringResource(R.string.editor_poster_postcard_hint)
        PrintFrameRegistry.POSTER_ART_PRINT_ID -> stringResource(R.string.editor_poster_art_print_hint)
        else -> ""
    }
    val hasChanges = frameCustomization.hasCustomTextChanges(definition)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = 1.dp,
            color = TerracottaCoral.copy(alpha = 0.35f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("editor_poster_editable_text_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = null,
                        tint = TerracottaCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.editor_poster_editable_text_header),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (hintText.isNotEmpty()) {
                            Text(
                                text = hintText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (hasChanges) {
                    TextButton(
                        onClick = onResetText,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("editor_poster_reset_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = null,
                            tint = TerracottaCoral,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = stringResource(R.string.editor_poster_reset_text),
                            style = MaterialTheme.typography.labelMedium,
                            color = TerracottaCoral
                        )
                    }
                }
            }

            definition.editableTextSlots.forEach { slot ->
                val currentValue = frameCustomization.resolvedEditableText(slot)
                OutlinedTextField(
                    value = currentValue,
                    onValueChange = { onUpdateText(slot.id, it) },
                    singleLine = true,
                    label = { Text(slot.label) },
                    placeholder = { Text(slot.placeholder) },
                    prefix = if (slot.prefix.isNotEmpty()) {
                        {
                            Text(
                                text = slot.prefix,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        null
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_poster_text_input_${slot.id}")
                )
            }
        }
    }
}

/**
 * Optional RetroGrade Signature watermark panel.
 * Displays the authentic RetroGrade brand identity (4-bar colour stripe + Playfair Display Bold wordmark),
 * disabled by default, with Position, Size, and Opacity controls.
 */
@Composable
fun SignatureToolPanel(
    editState: PhotoEditState,
    onSetEnabled: (Boolean) -> Unit,
    onSetPosition: (SignaturePosition) -> Unit,
    onSetSize: (SignatureSize) -> Unit,
    onUpdateOpacityLive: (Float) -> Unit,
    onFinishOpacityDrag: () -> Unit,
    onToggleAddFrameToStandard: () -> Unit,
    onResetSignature: () -> Unit
) {
    val sig = editState.signatureWatermark
    val isStandardBorderless = editState.format == PhotoFormat.STANDARD_PHOTO &&
        !editState.frameCustomization.addFrameToStandard
    val activeFrameDef = editState.frameCustomization.resolvedDefinition()
    val isSuppressedByBrandedPoster = !isStandardBorderless && activeFrameDef.hasBuiltInBrandMark
    val isCustomPosterSignature = !isStandardBorderless && activeFrameDef.usesCustomPosterSignature
    val positionAndSizeEnabled = sig.enabled && !isSuppressedByBrandedPoster && !isCustomPosterSignature
    val opacityControlEnabled = sig.enabled && !isSuppressedByBrandedPoster

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Brand Identity Preview + Opt-in Toggle Switch
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(
                width = 1.dp,
                color = if (sig.enabled) TerracottaCoral.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    SnaporaWordmark(
                        fontSizeSp = 17f,
                        modifier = Modifier.alpha(if (sig.enabled) 1f else 0.65f)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isSuppressedByBrandedPoster) {
                            stringResource(R.string.editor_signature_poster_branded_note)
                        } else if (isCustomPosterSignature && sig.enabled) {
                            stringResource(R.string.editor_signature_film_poster_active_note)
                        } else if (sig.enabled) {
                            if (editState.format.isStrip) {
                                stringResource(R.string.editor_signature_strip_active_note)
                            } else if (isStandardBorderless) {
                                stringResource(R.string.editor_signature_borderless_active_note)
                            } else {
                                stringResource(R.string.editor_signature_active_note)
                            }
                        } else {
                            stringResource(R.string.editor_signature_off_note)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = sig.enabled,
                    onCheckedChange = onSetEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = TerracottaCoral
                    ),
                    modifier = Modifier.testTag("editor_signature_toggle_switch")
                )
            }
        }

        // Standard mode convenience option: optionally add print border for border-inset signature
        if (isStandardBorderless && sig.enabled) {
            Surface(
                onClick = onToggleAddFrameToStandard,
                shape = RoundedCornerShape(12.dp),
                color = TerracottaCoral.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, TerracottaCoral.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("editor_signature_add_standard_border")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoFixHigh,
                        contentDescription = null,
                        tint = TerracottaCoral,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.editor_signature_add_border_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = TerracottaCoral
                    )
                }
            }
        }

        // Position + Size controls (fixed centered on Film Poster, suppressed on built-in masthead posters)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.alpha(if (positionAndSizeEnabled) 1f else 0.48f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.editor_signature_position),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SignaturePosition.entries.forEach { pos ->
                        FilterChip(
                            selected = sig.position == pos,
                            enabled = positionAndSizeEnabled,
                            onClick = { onSetPosition(pos) },
                            label = { Text(pos.shortLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TerracottaCoral.copy(alpha = 0.16f),
                                selectedLabelColor = TerracottaCoral
                            ),
                            modifier = Modifier.testTag("editor_sig_pos_${pos.name.lowercase(Locale.US)}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.editor_signature_size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SignatureSize.entries.forEach { sz ->
                        FilterChip(
                            selected = sig.size == sz,
                            enabled = positionAndSizeEnabled,
                            onClick = { onSetSize(sz) },
                            label = { Text(sz.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TerracottaCoral.copy(alpha = 0.16f),
                                selectedLabelColor = TerracottaCoral
                            ),
                            modifier = Modifier.testTag("editor_sig_size_${sz.name.lowercase(Locale.US)}")
                        )
                    }
                }
            }
        }

        // Opacity Slider (active on Film Poster centered signature as well as standard frames)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (opacityControlEnabled) 1f else 0.48f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.editor_signature_opacity),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${(sig.clampedOpacity * 100f).roundToInt()}%",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (opacityControlEnabled) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Slider(
                value = sig.clampedOpacity,
                enabled = opacityControlEnabled,
                onValueChange = onUpdateOpacityLive,
                onValueChangeFinished = onFinishOpacityDrag,
                valueRange = SignatureWatermarkConfig.MIN_OPACITY..SignatureWatermarkConfig.MAX_OPACITY,
                colors = SliderDefaults.colors(
                    thumbColor = TerracottaCoral,
                    activeTrackColor = TerracottaCoral,
                    inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_sig_opacity_slider")
            )
        }

        if (sig != SignatureWatermarkConfig.DEFAULT) {
            TextButton(
                onClick = onResetSignature,
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = 48.dp)
                    .testTag("editor_sig_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.editor_signature_reset))
            }
        }
    }
}

@Composable
private fun FrameCategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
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
                width = 1.dp,
                color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun FrameThumbnailCard(
    definition: PrintFrameDefinition,
    selected: Boolean,
    frameThumbnailCache: FrameThumbnailCache?,
    sourceKey: String,
    sourceBitmap: Bitmap?,
    format: PhotoFormat,
    onClick: () -> Unit
) {
    var thumbBitmap by remember(definition.id, sourceKey, format) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(definition.id, sourceKey, sourceBitmap, format, frameThumbnailCache) {
        if (frameThumbnailCache != null && sourceBitmap != null && !sourceBitmap.isRecycled) {
            thumbBitmap = frameThumbnailCache.getFrameThumbnail(
                definition = definition,
                sourceKey = sourceKey,
                sourceBitmap = sourceBitmap,
                format = format
            )
        }
    }

    val imageBitmap = remember(thumbBitmap) {
        thumbBitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(74.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) TerracottaCoral.copy(alpha = 0.12f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(4.dp)
            .testTag("editor_frame_card_${definition.id}")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(4.dp)
        ) {
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = definition.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Lightweight mini paper-frame placeholder while thumbnail renders asynchronously
                Box(
                    modifier = Modifier
                        .size(44.dp, 52.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(definition.defaultBorderComposeColor)
                        .border(1.dp, definition.defaultStrokeComposeColor, RoundedCornerShape(3.dp))
                        .padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF3A3530))
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = definition.shortName,
            style = MaterialTheme.typography.labelSmall,
            fontSize = if (definition.shortName.length > 11) 10.sp else 11.sp,
            lineHeight = 12.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BorderColorSwatch(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(color)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactFrameSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TerracottaCoral
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = TerracottaCoral,
                activeTrackColor = TerracottaCoral,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}

@Composable
private fun CustomBorderColorDialog(
    initialColorArgb: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var red by remember { mutableFloatStateOf(AndroidColor.red(initialColorArgb).toFloat()) }
    var green by remember { mutableFloatStateOf(AndroidColor.green(initialColorArgb).toFloat()) }
    var blue by remember { mutableFloatStateOf(AndroidColor.blue(initialColorArgb).toFloat()) }

    val previewArgb = AndroidColor.rgb(red.roundToInt(), green.roundToInt(), blue.roundToInt())
    val hexLabel = String.format(Locale.US, "#%06X", previewArgb and 0xFFFFFF)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_frame_custom_color)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(previewArgb))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    )
                    Column {
                        Text(
                            text = hexLabel,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Border ink & signature contrast adapt automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                RgbChannelSlider("R", red, Color(0xFFD9534F)) { red = it }
                RgbChannelSlider("G", green, Color(0xFF5CB85C)) { green = it }
                RgbChannelSlider("B", blue, Color(0xFF4A78A8)) { blue = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(previewArgb) },
                modifier = Modifier.testTag("editor_custom_color_apply")
            ) {
                Text(stringResource(R.string.editor_apply), color = TerracottaCoral)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.strip_cancel))
            }
        }
    )
}

@Composable
private fun RgbChannelSlider(
    channel: String,
    value: Float,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = channel,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(18.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..255f,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value.roundToInt().toString(),
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            modifier = Modifier.width(30.dp)
        )
    }
}
