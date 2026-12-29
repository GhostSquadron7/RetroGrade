package com.example.ui.develop

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.example.ui.system.immersiveSafeAreaPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.PhotoFormat
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignatureWatermarkConfig
import com.example.sensors.ShakeDetector
import com.example.ui.components.VintageLedIndicator
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.CameraChassisDark
import com.example.ui.theme.CameraSlotDark
import com.example.ui.theme.CaveatHandwritingFamily
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun DevelopScreen(
    viewModel: DevelopViewModel,
    onSavedToCamera: () -> Unit,
    onSavedToEditor: (photoId: Long) -> Unit,
    onDiscarded: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val userSettings by viewModel.settings.collectAsStateWithLifecycle()

    BackHandler {
        if (!uiState.isSaving) {
            viewModel.discard(onDiscarded)
        }
    }

    // Ejection slide animation from camera roller slot
    val ejectOffsetY = remember { Animatable(-340f) }
    val shakeWobble = remember { Animatable(0f) }
    var completionPlayed by remember { mutableStateOf(false) }

    // 1. Eject the white Polaroid out of the slot with realistic motor audio & haptics
    LaunchedEffect(Unit) {
        viewModel.soundAndHaptics.playPolaroidEject()
        ejectOffsetY.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecyclePaused by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isLifecyclePaused = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecyclePaused = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 2. Smooth 4.2-second natural chemical development loop (strictly paused while backgrounded)
    LaunchedEffect(isLifecyclePaused) {
        if (isLifecyclePaused) return@LaunchedEffect
        if (viewModel.uiState.value.developProgress <= 0f) {
            delay(420) // Begin developing while finishing ejection
        }
        var shimmerCounter = 0
        while (!viewModel.uiState.value.isFullyDeveloped && !isLifecyclePaused) {
            delay(50)
            viewModel.advanceProgress(0.012f) // ~4.2 seconds total natural reveal
            shimmerCounter++
            if (shimmerCounter % 22 == 0) {
                viewModel.soundAndHaptics.playDevelopShimmer()
            }
        }
    }

    // 3. Play celebratory haptic pulse when print completes
    LaunchedEffect(uiState.isFullyDeveloped) {
        if (uiState.isFullyDeveloped && !completionPlayed) {
            completionPlayed = true
            viewModel.soundAndHaptics.playDevelopComplete()
        }
    }

    // 4. Physical wobble feedback when user shakes their phone
    LaunchedEffect(uiState.shakeCount) {
        if (uiState.shakeCount > 0) {
            val dir = if (uiState.shakeCount % 2 == 0) 1f else -1f
            shakeWobble.animateTo(
                targetValue = 5.5f * dir,
                animationSpec = spring(stiffness = Spring.StiffnessHigh)
            )
            shakeWobble.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    // 5. Real hardware accelerometer listener for shake-to-develop:
    // Automatically unregistered as soon as the print finishes developing OR when backgrounded.
    val shouldListenForShake =
        !isLifecyclePaused && !uiState.isFullyDeveloped && userSettings.shakeToDevelopEnabled
    DisposableEffect(shouldListenForShake) {
        val detector = if (shouldListenForShake) {
            ShakeDetector(context) { intensity ->
                viewModel.boostFromShake(intensity)
            }.also { it.start() }
        } else null

        onDispose {
            detector?.stop()
        }
    }

    val smoothProgress by animateFloatAsState(
        targetValue = uiState.developProgress,
        animationSpec = tween(durationMillis = 160),
        label = "smoothDevelop"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .immersiveSafeAreaPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: Status title + Skip Animation button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { viewModel.discard(onDiscarded) },
                    enabled = !uiState.isSaving,
                    modifier = Modifier.testTag("develop_discard_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.develop_retake),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(
                            if (uiState.isFullyDeveloped) R.string.develop_ready_title
                            else R.string.develop_title
                        ),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${(smoothProgress * 100).roundToInt()}% DEVELOPED",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = if (uiState.isFullyDeveloped) BotanicalSage else TerracottaCoral
                    )
                }

                if (!uiState.isFullyDeveloped) {
                    TextButton(
                        onClick = { viewModel.skipAnimation() },
                        modifier = Modifier.testTag("develop_skip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = null,
                            tint = TerracottaCoral,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Skip",
                            color = TerracottaCoral,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Instant Camera Ejection Slot Header
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CameraChassisDark,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(0.92f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VintageLedIndicator(
                                active = true,
                                activeColor = if (uiState.isFullyDeveloped) BotanicalSage else MustardGold
                            )
                            Text(
                                text = "RETROGRADE FILM ROLLER",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = Color(0xFFD8CEC2)
                            )
                        }
                        Text(
                            text = uiState.format.shortLabel.uppercase(),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = MustardGold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(CameraSlotDark)
                            .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(5.dp))
                    )
                }
            }

            // Ejecting Polaroid Print Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .graphicsLayer {
                        translationY = ejectOffsetY.value
                        rotationZ = shakeWobble.value
                    },
                contentAlignment = Alignment.Center
            ) {
                DevelopingPolaroidCard(
                    bitmap = uiState.previewBitmap,
                    format = uiState.format,
                    progress = smoothProgress,
                    caption = uiState.caption,
                    showDateStamp = uiState.showDateStamp,
                    signatureWatermark = uiState.signatureWatermark
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Progress bar & Shake-to-develop prompt
            AnimatedVisibility(
                visible = !uiState.isFullyDeveloped,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(0.88f)
                ) {
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        color = TerracottaCoral,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Vibration,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (uiState.shakeCount > 0) {
                                    "Developing faster! Keep shaking..."
                                } else {
                                    stringResource(R.string.develop_shake_hint)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            // Handwritten caption input field (for formats supporting a chin caption)
            if (uiState.format.supportsCaption) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = uiState.caption,
                    onValueChange = { viewModel.updateCaption(it) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.develop_caption_placeholder),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("develop_caption_input")
                )
            }

            if (uiState.errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = uiState.errorMessage ?: "",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Action Buttons: Edit Print & Keep Print
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        viewModel.saveAndFinish(openEditor = true) { id, _ ->
                            onSavedToEditor(id)
                        }
                    },
                    enabled = !uiState.isSaving,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("develop_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.develop_edit))
                }

                Button(
                    onClick = {
                        viewModel.saveAndFinish(openEditor = false) { _, _ ->
                            onSavedToCamera()
                        }
                    },
                    enabled = !uiState.isSaving,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(54.dp)
                        .testTag("develop_keep_button")
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.develop_save_keep))
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DevelopingPolaroidCard(
    bitmap: android.graphics.Bitmap?,
    format: PhotoFormat,
    progress: Float,
    caption: String,
    showDateStamp: Boolean = true,
    signatureWatermark: SignatureWatermarkConfig = SignatureWatermarkConfig.DEFAULT
) {
    val context = LocalContext.current
    val frameRenderer = remember(context) { PrintFrameRenderer(context.applicationContext) }
    // Cache ImageBitmap once and quantize ColorMatrix to 2% steps to avoid per-frame allocations
    val cachedImageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    val quantizedStep = (progress * 50f).roundToInt().coerceIn(0, 50)
    val developColorFilter = remember(quantizedStep) {
        val sat = (0.15f + (quantizedStep / 50f) * 0.85f).coerceIn(0.15f, 1f)
        val matrix = ColorMatrix().apply { setToSaturation(sat) }
        ColorFilter.colorMatrix(matrix)
    }

    val frameConfig = format.frameConfig
    val isBorderless = !frameConfig.borderSpec.hasPaperBorder
    val sampledCornerIsLight = remember(bitmap, isBorderless, signatureWatermark.position) {
        if (isBorderless && signatureWatermark.enabled) {
            frameRenderer.isCornerRegionLight(bitmap, signatureWatermark.position)
        } else {
            false
        }
    }
    val photoAspect = if (isBorderless) {
        bitmap?.takeUnless { it.isRecycled || it.width <= 0 || it.height <= 0 }
            ?.let { (it.width.toFloat() / it.height.toFloat()).coerceIn(0.50f, 1.90f) }
            ?: frameConfig.defaultImageAspectRatio
    } else {
        frameConfig.defaultImageAspectRatio
    }

    val sidePad = when {
        isBorderless -> 0.dp
        format == PhotoFormat.CLASSIC_POLAROID -> 16.dp
        format == PhotoFormat.SQUARE_INSTANT -> 12.dp
        else -> 14.dp
    }
    val topPad = when {
        isBorderless -> 0.dp
        format == PhotoFormat.CLASSIC_POLAROID -> 17.dp
        format == PhotoFormat.SQUARE_INSTANT -> 12.dp
        else -> 14.dp
    }
    val bottomPad = when {
        isBorderless -> 0.dp
        signatureWatermark.enabled -> when (format) {
            PhotoFormat.CLASSIC_POLAROID -> 14.dp
            PhotoFormat.SQUARE_INSTANT -> 8.dp
            else -> 10.dp
        }
        format == PhotoFormat.CLASSIC_POLAROID -> 34.dp
        format == PhotoFormat.SQUARE_INSTANT -> 18.dp
        else -> 26.dp
    }

    val cardShape = RoundedCornerShape(if (isBorderless) 14.dp else 8.dp)
    Surface(
        shape = cardShape,
        color = if (isBorderless) Color.Transparent else PaperIvory,
        shadowElevation = 12.dp,
        modifier = Modifier
            .widthIn(max = if (format.isStrip) 220.dp else 310.dp)
            .fillMaxWidth(if (format.isStrip) 0.64f else 0.88f)
            .then(
                if (isBorderless) {
                    Modifier
                } else {
                    Modifier.border(
                        width = 1.dp,
                        color = Color(0xFFE5DDD0),
                        shape = cardShape
                    )
                }
            )
    ) {
        Column(
            modifier = Modifier.padding(
                start = sidePad,
                end = sidePad,
                top = topPad,
                bottom = bottomPad
            ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (format.isStrip) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) {
                        EmulsionPhotoWindow(
                            imageBitmap = cachedImageBitmap,
                            aspectRatio = photoAspect,
                            progress = progress,
                            colorFilter = developColorFilter
                        )
                    }
                }
            } else if (isBorderless) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(photoAspect)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    EmulsionPhotoWindow(
                        imageBitmap = cachedImageBitmap,
                        aspectRatio = photoAspect,
                        progress = progress,
                        colorFilter = developColorFilter
                    )
                    if (signatureWatermark.enabled) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("develop_borderless_signature_overlay")
                        ) {
                            drawIntoCanvas { canvas ->
                                frameRenderer.drawBorderlessImageSignature(
                                    canvas = canvas.nativeCanvas,
                                    imageWidth = size.width,
                                    imageHeight = size.height,
                                    watermark = signatureWatermark,
                                    hasDateStampInBottomRight = showDateStamp,
                                    sampledCornerIsLight = sampledCornerIsLight
                                )
                            }
                        }
                    }
                }
            } else {
                EmulsionPhotoWindow(
                    imageBitmap = cachedImageBitmap,
                    aspectRatio = photoAspect,
                    progress = progress,
                    colorFilter = developColorFilter
                )
            }

            if (format.supportsCaption) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = caption.ifBlank {
                            if (progress < 0.99f) "developing memory…" else ""
                        },
                        fontFamily = CaveatHandwritingFamily,
                        fontSize = 24.sp,
                        color = if (caption.isBlank()) EspressoCharcoal.copy(alpha = 0.35f) else EspressoCharcoal,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (!isBorderless && signatureWatermark.enabled) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .testTag("develop_framed_signature_overlay")
                ) {
                    drawIntoCanvas { canvas ->
                        frameRenderer.drawRetroGradeSignature(
                            canvas = canvas.nativeCanvas,
                            areaLeft = 0f,
                            areaTop = 0f,
                            areaWidth = size.width,
                            areaHeight = size.height,
                            referencePhotoWidth = size.width,
                            borderColorArgb = 0xFFFCFBF8.toInt(),
                            watermark = signatureWatermark
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmulsionPhotoWindow(
    imageBitmap: ImageBitmap?,
    aspectRatio: Float,
    progress: Float,
    colorFilter: ColorFilter
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFF191D1C)),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Developing Polaroid photograph",
                contentScale = ContentScale.Crop,
                alpha = (0.04f + progress * 0.96f).coerceIn(0f, 1f),
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator(
                color = MustardGold,
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp)
            )
        }

        // Authentic dark teal-slate chemical emulsion layer that clears away as the print develops
        val emulsionAlpha = ((1f - progress) * 0.90f).coerceIn(0f, 0.90f)
        if (emulsionAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF1C2322).copy(alpha = emulsionAlpha),
                                Color(0xFF2B2822).copy(alpha = emulsionAlpha * 0.88f),
                                Color(0xFF171A19).copy(alpha = emulsionAlpha)
                            )
                        )
                    )
            )
        }

        // Subtle milky haze during mid-development (peak at ~35%, fades out by 90%)
        val milkyHaze = (kotlin.math.sin(progress * Math.PI).toFloat() * 0.28f).coerceIn(0f, 0.28f)
        if (milkyHaze > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFE9E2D2).copy(alpha = milkyHaze))
            )
        }
    }
}
