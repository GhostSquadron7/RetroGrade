package com.example.ui.gallery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.PhotoEntity
import com.example.performance.PerformanceConfig
import com.example.ui.theme.CaveatHandwritingFamily
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
    onPhotoClick: (Long) -> Unit,
    onOpenEditor: (Long) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val performanceConfig by viewModel.performanceConfig.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    val shouldLoadMore by remember(uiState.hasMore, uiState.photos.size) {
        derivedStateOf {
            if (!uiState.hasMore) false
            else {
                val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= (uiState.photos.size - 8).coerceAtLeast(0)
            }
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            viewModel.loadNextPage()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importFromPicker(uri) { importedId ->
                onOpenEditor(importedId)
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.displayCutout),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
                        modifier = Modifier.testTag("gallery_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.gallery_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        val count = uiState.totalCount
                        Text(
                            text = "$count ${if (count == 1) "PRINT" else "PRINTS"} ON DEVICE",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = {
                        viewModel.soundAndHaptics.playButtonTap()
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.testTag("gallery_import_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.camera_import_photo),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Filter & Sort row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !uiState.favoritesOnly,
                        onClick = { viewModel.setFavoritesOnly(false) },
                        label = { Text(stringResource(R.string.gallery_filter_all)) },
                        modifier = Modifier.testTag("gallery_filter_all")
                    )
                    FilterChip(
                        selected = uiState.favoritesOnly,
                        onClick = { viewModel.setFavoritesOnly(true) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = if (uiState.favoritesOnly) TerracottaCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.gallery_filter_favorites)) },
                        modifier = Modifier.testTag("gallery_filter_favorites")
                    )
                }

                FilterChip(
                    selected = true,
                    onClick = {
                        val next = if (uiState.sortOrder == GallerySortOrder.NEWEST) {
                            GallerySortOrder.OLDEST
                        } else {
                            GallerySortOrder.NEWEST
                        }
                        viewModel.setSortOrder(next)
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.SwapVert,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            stringResource(
                                if (uiState.sortOrder == GallerySortOrder.NEWEST) R.string.gallery_sort_newest
                                else R.string.gallery_sort_oldest
                            )
                        )
                    },
                    modifier = Modifier.testTag("gallery_sort_toggle")
                )
            }

            if (uiState.photos.isEmpty()) {
                EmptyGalleryState(
                    isFavoritesFilter = uiState.favoritesOnly,
                    onTakePhoto = onBack,
                    onImportPhoto = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = uiState.photos,
                        key = { it.id },
                        contentType = { "polaroid_tile" }
                    ) { photo ->
                        GalleryPolaroidTile(
                            photo = photo,
                            performanceConfig = performanceConfig,
                            onClick = {
                                viewModel.soundAndHaptics.playButtonTap()
                                onPhotoClick(photo.id)
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(photo.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryPolaroidTile(
    photo: PhotoEntity,
    performanceConfig: PerformanceConfig,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val context = LocalContext.current
    val dateLabel = remember(photo.createdAt) {
        SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date(photo.createdAt))
    }
    val thumbRequest = remember(
        photo.renderedPath,
        photo.updatedAt,
        performanceConfig.galleryThumbnailPx,
        performanceConfig.enableCrossfade
    ) {
        ImageRequest.Builder(context)
            .data(File(photo.renderedPath))
            .size(performanceConfig.galleryThumbnailPx)
            .allowRgb565(!photo.renderedPath.endsWith(".png", ignoreCase = true))
            .crossfade(performanceConfig.enableCrossfade)
            .build()
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = PaperIvory,
        shadowElevation = performanceConfig.galleryTileShadowDp.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gallery_photo_card_${photo.id}")
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.84f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFECE5DA))
            ) {
                AsyncImage(
                    model = thumbRequest,
                    contentDescription = photo.caption.ifBlank { "Captured Polaroid print" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Favorite heart toggle with full 48dp touch target
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("gallery_fav_${photo.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.36f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (photo.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorite photo",
                            tint = if (photo.isFavorite) TerracottaCoral else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (photo.caption.isNotBlank()) {
                Text(
                    text = photo.caption,
                    fontFamily = CaveatHandwritingFamily,
                    fontSize = 18.sp,
                    color = EspressoCharcoal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = dateLabel,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = Color(0xFF7D7268),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun EmptyGalleryState(
    isFavoritesFilter: Boolean,
    onTakePhoto: () -> Unit,
    onImportPhoto: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val previewPainter = if (LocalInspectionMode.current) {
            painterResource(R.drawable.img_empty_gallery_1798303793370)
        } else null

        Surface(
            shape = RoundedCornerShape(22.dp),
            shadowElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(4f / 3f)
        ) {
            AsyncImage(
                model = R.drawable.img_empty_gallery_1798303793370,
                contentDescription = stringResource(R.string.gallery_empty_title),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = if (isFavoritesFilter) "No favorite prints yet" else stringResource(R.string.gallery_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isFavoritesFilter) {
                "Tap the heart icon on any print to keep it in your favorites collection."
            } else {
                stringResource(R.string.gallery_empty_desc)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (!isFavoritesFilter) {
            Spacer(modifier = Modifier.height(22.dp))
            Button(
                onClick = onTakePhoto,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .height(52.dp)
                    .testTag("gallery_take_first_button")
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.gallery_take_first), color = Color.White)
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onImportPhoto,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .height(48.dp)
            ) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.camera_import_photo))
            }
        }
    }
}
