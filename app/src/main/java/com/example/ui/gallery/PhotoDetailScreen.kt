package com.example.ui.gallery

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.PhotoFormat
import com.example.preset.PresetRegistry
import com.example.ui.system.RestoreImmersiveFullscreenEffect
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TerracottaCoral
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PhotoDetailScreen(
    photoId: Long,
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit
) {
    val context = LocalContext.current
    val photo by viewModel.observePhoto(photoId).collectAsStateWithLifecycle(initialValue = null)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val performanceConfig by viewModel.performanceConfig.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    RestoreImmersiveFullscreenEffect(showDeleteDialog)

    // Legacy Android 8-9 WRITE_EXTERNAL_STORAGE request only when exporting on API <= 28
    val legacyWriteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            photo?.let { viewModel.saveToDeviceGallery(it) }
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
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        viewModel.soundAndHaptics.playButtonTap()
                        onBack()
                    },
                    modifier = Modifier.testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }

                photo?.let { p ->
                    val dateStr = remember(p.createdAt) {
                        SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.US).format(Date(p.createdAt))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = PhotoFormat.fromName(p.formatName).displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        val presetLabel = remember(p.filterName) {
                            PresetRegistry.findById(p.filterName).name
                        }
                        Text(
                            text = "$dateStr • $presetLabel",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.size(48.dp))
            }

            // Full-Screen Pinch-to-Zoom Print Viewer
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (zoomScale * zoom).coerceIn(1f, 3.5f)
                            zoomScale = newScale
                            panOffset = if (newScale > 1.02f) {
                                Offset(
                                    x = (panOffset.x + pan.x).coerceIn(-400f, 400f),
                                    y = (panOffset.y + pan.y).coerceIn(-500f, 500f)
                                )
                            } else {
                                Offset.Zero
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val currentPhoto = photo
                if (currentPhoto != null && currentPhoto.renderedPath.isNotBlank()) {
                    val detailRequest = remember(
                        currentPhoto.renderedPath,
                        currentPhoto.updatedAt,
                        performanceConfig.detailViewerMaxDim,
                        performanceConfig.enableCrossfade
                    ) {
                        ImageRequest.Builder(context)
                            .data(File(currentPhoto.renderedPath))
                            .size(performanceConfig.detailViewerMaxDim)
                            .allowRgb565(!currentPhoto.renderedPath.endsWith(".png", ignoreCase = true))
                            .crossfade(performanceConfig.enableCrossfade)
                            .build()
                    }
                    AsyncImage(
                        model = detailRequest,
                        contentDescription = currentPhoto.caption.ifBlank { "Full-screen Polaroid print" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = panOffset.x
                                translationY = panOffset.y
                            }
                    )
                } else {
                    Text(
                        text = "Photo unavailable",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Bottom Action Bar
            photo?.let { currentPhoto ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DetailActionButton(
                            icon = if (currentPhoto.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            label = "Favorite",
                            tint = if (currentPhoto.isFavorite) TerracottaCoral else MaterialTheme.colorScheme.onSurface,
                            tag = "detail_favorite_button",
                            onClick = { viewModel.toggleFavorite(currentPhoto.id) }
                        )
                        DetailActionButton(
                            icon = Icons.Default.Edit,
                            label = "Edit",
                            tint = MaterialTheme.colorScheme.onSurface,
                            tag = "detail_edit_button",
                            onClick = {
                                viewModel.soundAndHaptics.playButtonTap()
                                onEdit(currentPhoto.id)
                            }
                        )
                        DetailActionButton(
                            icon = Icons.Default.Download,
                            label = "Save",
                            tint = MaterialTheme.colorScheme.primary,
                            tag = "detail_export_button",
                            onClick = {
                                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    legacyWriteLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                } else {
                                    viewModel.saveToDeviceGallery(currentPhoto)
                                }
                            }
                        )
                        DetailActionButton(
                            icon = Icons.Default.Share,
                            label = "Share",
                            tint = MaterialTheme.colorScheme.onSurface,
                            tag = "detail_share_button",
                            onClick = {
                                viewModel.soundAndHaptics.playButtonTap()
                                val intent = viewModel.buildShareIntent(currentPhoto)
                                if (intent != null) {
                                    runCatching {
                                        context.startActivity(Intent.createChooser(intent, "Share RetroGrade Print"))
                                    }
                                }
                            }
                        )
                        DetailActionButton(
                            icon = Icons.Default.DeleteOutline,
                            label = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            tag = "detail_delete_button",
                            onClick = { showDeleteDialog = true }
                        )
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.gallery_delete_title)) },
            text = { Text(stringResource(R.string.gallery_delete_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        photo?.let { current ->
                            viewModel.deletePhoto(current) {
                                onBack()
                            }
                        }
                    },
                    modifier = Modifier.testTag("detail_confirm_delete")
                ) {
                    Text(
                        text = stringResource(R.string.gallery_delete_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.gallery_cancel))
                }
            }
        )
    }
}

@Composable
private fun DetailActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 2.dp)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.testTag(tag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
