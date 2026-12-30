package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.imaging.PresetThumbnailCache
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.util.Locale

/**
 * Compact horizontal preset strip with real photographic thumbnails for both
 * the Camera viewfinder chassis and the Photo Editor preset drawer.
 */
@Composable
fun PresetThumbnailCarousel(
    presets: List<FilmPreset>,
    selectedPresetId: String,
    favoriteIds: Set<String>,
    thumbnailCache: PresetThumbnailCache,
    onSelectPreset: (FilmPreset) -> Unit,
    onOpenBrowser: () -> Unit,
    modifier: Modifier = Modifier,
    activeCategory: PresetCategory = PresetCategory.ALL,
    sourceKey: String = "camera_default",
    sourceBitmap: Bitmap? = null,
    darkChassis: Boolean = true,
    thumbSize: Dp = 54.dp,
    listState: LazyListState = rememberLazyListState(),
    onUserInteraction: () -> Unit = {}
) {
    // Ensure Natural / Original is always quickly reachable at the front of the carousel
    val displayPresets = remember(presets) {
        if (presets.any { it.isNatural }) {
            presets
        } else {
            listOf(PresetRegistry.naturalPreset) + presets
        }
    }

    LaunchedEffect(selectedPresetId, displayPresets.size) {
        val idx = displayPresets.indexOfFirst { it.id == selectedPresetId }
        if (idx >= 0) {
            // +1 accounts for the leading "Library / Browse" tile
            listState.animateScrollToItem((idx + 1).coerceAtLeast(0), scrollOffset = -80)
        }
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .testTag(if (darkChassis) "camera_preset_carousel" else "editor_preset_carousel")
    ) {
        item(key = "browse_all_presets") {
            PresetLibraryTriggerTile(
                activeCategory = activeCategory,
                totalCount = PresetRegistry.allPresets.size,
                thumbSize = thumbSize,
                darkChassis = darkChassis,
                onClick = {
                    onUserInteraction()
                    onOpenBrowser()
                }
            )
        }

        items(displayPresets, key = { it.id }) { preset ->
            CompactPresetThumbnailTile(
                preset = preset,
                selected = preset.id == selectedPresetId,
                isFavorite = preset.id in favoriteIds,
                thumbnailCache = thumbnailCache,
                sourceKey = sourceKey,
                sourceBitmap = sourceBitmap,
                thumbSize = thumbSize,
                darkChassis = darkChassis,
                onClick = {
                    onUserInteraction()
                    onSelectPreset(preset)
                }
            )
        }
    }
}

@Composable
private fun PresetLibraryTriggerTile(
    activeCategory: PresetCategory,
    totalCount: Int,
    thumbSize: Dp,
    darkChassis: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (darkChassis) Color.White.copy(alpha = 0.11f) else MaterialTheme.colorScheme.surfaceContainerHigh
    val borderColor = if (activeCategory != PresetCategory.ALL) {
        MustardGold.copy(alpha = 0.7f)
    } else if (darkChassis) {
        Color.White.copy(alpha = 0.2f)
    } else {
        MaterialTheme.colorScheme.outline
    }
    val textColor = if (darkChassis) Color(0xFFE7DDD1) else MaterialTheme.colorScheme.onSurface

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(thumbSize + 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag(if (darkChassis) "camera_open_preset_browser" else "editor_open_preset_browser")
    ) {
        Box(
            modifier = Modifier
                .size(thumbSize)
                .clip(RoundedCornerShape(12.dp))
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.GridView,
                    contentDescription = "Browse all film presets",
                    tint = MustardGold,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$totalCount",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = if (activeCategory == PresetCategory.ALL) "Library" else activeCategory.shortName,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = if (activeCategory == PresetCategory.ALL) textColor else MustardGold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun CompactPresetThumbnailTile(
    preset: FilmPreset,
    selected: Boolean,
    isFavorite: Boolean,
    thumbnailCache: PresetThumbnailCache,
    sourceKey: String,
    sourceBitmap: Bitmap?,
    thumbSize: Dp,
    darkChassis: Boolean,
    onClick: () -> Unit
) {
    val thumbBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = preset.id,
        key2 = sourceKey,
        key3 = sourceBitmap
    ) {
        value = thumbnailCache.getThumbnail(
            preset = preset,
            sourceKey = sourceKey,
            sourceBitmap = sourceBitmap
        )
    }

    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "presetThumbScale"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> TerracottaCoral
            darkChassis -> Color.White.copy(alpha = 0.16f)
            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        },
        label = "presetThumbBorder"
    )
    val labelColor = when {
        selected -> TerracottaCoral
        darkChassis -> Color(0xFFDCD3C8)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val swatchBrush = remember(preset.id) {
        val colors = preset.swatchColors.map { Color(it) }
        Brush.linearGradient(
            if (colors.size >= 2) colors else listOf(Color(0xFF4A423C), Color(0xFF9C8978))
        )
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(thumbSize + 8.dp)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag("preset_tile_${preset.id}")
    ) {
        Box(
            modifier = Modifier
                .size(thumbSize)
                .clip(RoundedCornerShape(12.dp))
                .background(swatchBrush)
                .border(
                    width = if (selected) 2.2.dp else 1.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(12.dp)
                )
        ) {
            val bmp = thumbBitmap
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = preset.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (preset.isPremium) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MustardGold)
                        .border(0.8.dp, Color.Black.copy(alpha = 0.5f), CircleShape)
                )
            }

            if (isFavorite) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = TerracottaCoral,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(11.dp)
                )
            }

            if (preset.isNatural) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 3.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = "ORIG",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Bold,
                        color = PaperIvory
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = preset.shortName,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Reusable category & smart collection filter chip strip.
 */
@Composable
fun PresetCategoryChipRow(
    selectedCategory: PresetCategory,
    onSelectCategory: (PresetCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    val categories = remember { PresetCategory.entries }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        items(categories, key = { it.name }) { category ->
            val selected = category == selectedCategory
            Surface(
                onClick = { onSelectCategory(category) },
                shape = RoundedCornerShape(12.dp),
                color = when {
                    selected && category == PresetCategory.PREMIUM -> MustardGold
                    selected -> EspressoCharcoal
                    else -> MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        selected && category == PresetCategory.PREMIUM -> MustardGold
                        selected -> EspressoCharcoal
                        else -> MaterialTheme.colorScheme.outline
                    }
                ),
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .testTag("preset_category_${category.name.lowercase(Locale.US)}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    when (category) {
                        PresetCategory.FAVORITES -> Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = if (selected) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        PresetCategory.RECENT -> Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = if (selected) PaperIvory else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        PresetCategory.PREMIUM -> Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = if (selected) EspressoCharcoal else MustardGold,
                            modifier = Modifier.size(14.dp)
                        )
                        PresetCategory.LIGHT_LEAKS -> Icon(
                            imageVector = Icons.Default.Flare,
                            contentDescription = null,
                            tint = if (selected) MustardGold else TerracottaCoral,
                            modifier = Modifier.size(14.dp)
                        )
                        else -> Unit
                    }
                    Text(
                        text = category.shortName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = when {
                            selected && category == PresetCategory.PREMIUM -> EspressoCharcoal
                            selected -> PaperIvory
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }
}

/**
 * Full-featured Film Stock Preset Discovery Bottom Sheet shared between
 * Camera and Photo Editor: Search, 10 film categories, Favorites, Recent,
 * Premium Collection, and live graded thumbnail cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetBrowserBottomSheet(
    selectedPresetId: String,
    activeCategory: PresetCategory,
    searchQuery: String,
    favoriteIds: Set<String>,
    recentIds: List<String>,
    thumbnailCache: PresetThumbnailCache,
    onSelectCategory: (PresetCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectPreset: (FilmPreset) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismiss: () -> Unit,
    sourceKey: String = "camera_default",
    sourceBitmap: Bitmap? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val filteredPresets = remember(activeCategory, searchQuery, favoriteIds, recentIds) {
        PresetRegistry.filterPresets(
            category = activeCategory,
            query = searchQuery,
            favoriteIds = favoriteIds,
            recentIds = recentIds
        )
    }
    val activePreset = remember(selectedPresetId) { PresetRegistry.findByIdIncludingLegacy(selectedPresetId) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("preset_browser_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Film Stock Library",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Active: ${activePreset.name} • ${PresetRegistry.allPresets.size} analog looks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("preset_browser_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close film library",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search Kodak, Portra, P600, Light Leaks, B&W...") },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.testTag("preset_search_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TerracottaCoral,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preset_search_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Categories & Smart Collections
            PresetCategoryChipRow(
                selectedCategory = activeCategory,
                onSelectCategory = onSelectCategory
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (filteredPresets.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when {
                                searchQuery.isNotBlank() -> "No film presets match \"$searchQuery\""
                                activeCategory == PresetCategory.FAVORITES -> "No favorite film presets yet"
                                activeCategory == PresetCategory.RECENT -> "No recently used presets yet"
                                else -> "No presets in this collection"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when {
                                activeCategory == PresetCategory.FAVORITES ->
                                    "Tap the heart on any film look to pin it here."
                                activeCategory == PresetCategory.RECENT ->
                                    "Select presets while shooting or editing to see them here."
                                else ->
                                    "Try another film stock, camera series, or tone."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 440.dp)
                        .testTag("preset_browser_grid")
                ) {
                    items(filteredPresets, key = { it.id }) { preset ->
                        PresetBrowserGridCard(
                            preset = preset,
                            selected = preset.id == selectedPresetId,
                            isFavorite = preset.id in favoriteIds,
                            thumbnailCache = thumbnailCache,
                            sourceKey = sourceKey,
                            sourceBitmap = sourceBitmap,
                            onSelect = {
                                onSelectPreset(preset)
                                onDismiss()
                            },
                            onToggleFavorite = { onToggleFavorite(preset.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetBrowserGridCard(
    preset: FilmPreset,
    selected: Boolean,
    isFavorite: Boolean,
    thumbnailCache: PresetThumbnailCache,
    sourceKey: String,
    sourceBitmap: Bitmap?,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val thumbBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = preset.id,
        key2 = sourceKey,
        key3 = sourceBitmap
    ) {
        value = thumbnailCache.getThumbnail(
            preset = preset,
            sourceKey = sourceKey,
            sourceBitmap = sourceBitmap
        )
    }

    val swatchBrush = remember(preset.id) {
        val colors = preset.swatchColors.map { Color(it) }
        Brush.linearGradient(
            if (colors.size >= 2) colors else listOf(Color(0xFF4A423C), Color(0xFF9C8978))
        )
    }

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) TerracottaCoral.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("preset_grid_card_${preset.id}")
    ) {
        Column(modifier = Modifier.padding(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(swatchBrush)
            ) {
                val bmp = thumbBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = preset.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (preset.isPremium) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Premium film preset",
                            tint = MustardGold,
                            modifier = Modifier.size(10.dp)
                        )
                    }
                }

                // Full 48dp touch target for accessible favorite toggle
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("preset_favorite_${preset.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (isFavorite) "Remove ${preset.name} from favorites" else "Add ${preset.name} to favorites",
                            tint = if (isFavorite) TerracottaCoral else Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = preset.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) TerracottaCoral else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = preset.collection,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
