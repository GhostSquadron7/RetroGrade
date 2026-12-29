package com.example.ui.camera

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.model.PhotoFormat
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignatureWatermarkConfig
import com.example.performance.PerformanceConfig
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.CaveatHandwritingFamily
import com.example.ui.theme.DustyBlue
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

private val IslandObsidian = Color(0xFF060606)
private val IslandRim = Color(0x1FFFFFFF)

/**
 * Full-screen Dynamic Island & Physical Polaroid Ejection overlay layer.
 * Draws the camera-cutout black capsule above the Polaroid ejection plane so that
 * captured Polaroid prints physically emerge from the bottom edge of the capsule.
 */
@Composable
fun DynamicIslandPolaroidOverlay(
    metrics: CutoutPillMetrics,
    session: DynamicIslandSession,
    cameraReady: Boolean,
    isPaused: Boolean,
    onEjectionFinished: () -> Unit,
    onSkipDevelopment: () -> Unit,
    onCaptionChanged: (String) -> Unit,
    onSave: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onRetake: () -> Unit,
    modifier: Modifier = Modifier,
    performanceConfig: PerformanceConfig = PerformanceConfig(),
    previewInitialEjectionProgress: Float? = null,
    previewInitialExpandProgress: Float? = null
) {
    val density = LocalDensity.current

    // 1. Dynamic Island capsule transition across all 6 stages
    val transition = updateTransition(targetState = session.stage, label = "dynamicIslandStage")

    val islandSpringFloat = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 320f
    )

    val extraEjectWidthPx = with(density) { 10.dp.toPx() }
    val captureSqueezePx = with(density) { 4.dp.toPx() }
    val ejectExtraHeightPx = with(density) { 3.dp.toPx() }
    val minSidePadPx = with(density) { 8.dp.toPx() }

    val targetWidthPx by transition.animateFloat(
        transitionSpec = { islandSpringFloat },
        label = "pillWidth"
    ) { st ->
        when (st) {
            DynamicIslandStage.CLOSED -> metrics.collapsedRectPx.width().toFloat()
            DynamicIslandStage.EXPANDED -> metrics.expandedWidthPx
            DynamicIslandStage.CAPTURING -> (metrics.expandedWidthPx - captureSqueezePx).coerceAtLeast(metrics.collapsedRectPx.width().toFloat())
            DynamicIslandStage.EJECTING -> (metrics.expandedWidthPx + extraEjectWidthPx)
                .coerceAtMost(metrics.screenWidthPx - minSidePadPx * 2)
            DynamicIslandStage.DEVELOPING,
            DynamicIslandStage.COMPLETED -> metrics.expandedWidthPx
        }
    }

    val targetHeightPx by transition.animateFloat(
        transitionSpec = { islandSpringFloat },
        label = "pillHeight"
    ) { st ->
        when (st) {
            DynamicIslandStage.CLOSED -> metrics.collapsedRectPx.height().toFloat()
            DynamicIslandStage.CAPTURING -> metrics.expandedHeightPx + with(density) { 2.dp.toPx() }
            DynamicIslandStage.EJECTING -> metrics.expandedHeightPx + ejectExtraHeightPx
            DynamicIslandStage.EXPANDED,
            DynamicIslandStage.DEVELOPING,
            DynamicIslandStage.COMPLETED -> metrics.expandedHeightPx
        }
    }

    val targetLeftPx by transition.animateFloat(
        transitionSpec = { islandSpringFloat },
        label = "pillLeft"
    ) { st ->
        when (st) {
            DynamicIslandStage.CLOSED -> metrics.collapsedRectPx.left.toFloat()
            DynamicIslandStage.CAPTURING -> {
                val center = metrics.expandedCenterXPx
                val w = metrics.expandedWidthPx - captureSqueezePx
                (center - w / 2f).coerceIn(minSidePadPx, (metrics.screenWidthPx - minSidePadPx - w).coerceAtLeast(minSidePadPx))
            }
            DynamicIslandStage.EJECTING -> {
                val center = metrics.expandedCenterXPx
                val w = (metrics.expandedWidthPx + extraEjectWidthPx)
                    .coerceAtMost(metrics.screenWidthPx - minSidePadPx * 2)
                (center - w / 2f).coerceIn(minSidePadPx, (metrics.screenWidthPx - minSidePadPx - w).coerceAtLeast(minSidePadPx))
            }
            DynamicIslandStage.EXPANDED,
            DynamicIslandStage.DEVELOPING,
            DynamicIslandStage.COMPLETED -> metrics.expandedRectPx.left.toFloat()
        }
    }

    val targetTopPx by transition.animateFloat(
        transitionSpec = { islandSpringFloat },
        label = "pillTop"
    ) { st ->
        when (st) {
            DynamicIslandStage.CLOSED -> metrics.collapsedRectPx.top.toFloat()
            else -> metrics.expandedRectPx.top.toFloat()
        }
    }

    val pillAlpha by transition.animateFloat(
        transitionSpec = { tween(220) },
        label = "pillAlpha"
    ) { st ->
        if (st == DynamicIslandStage.CLOSED && !metrics.hasPhysicalCutout) 0f else 1f
    }

    // 2. Two-phase physical Polaroid ejection & center-expansion animatables
    val slideOutProgress = remember { Animatable(previewInitialEjectionProgress ?: 0f) }
    val centerExpandProgress = remember { Animatable(previewInitialExpandProgress ?: 0f) }
    val shakeWobble = remember { Animatable(0f) }

    // Trigger physical ejection choreography when stage enters EJECTING
    LaunchedEffect(session.stage, isPaused) {
        if (previewInitialEjectionProgress != null) return@LaunchedEffect
        when (session.stage) {
            DynamicIslandStage.EJECTING -> {
                if (isPaused) return@LaunchedEffect
                slideOutProgress.snapTo(0f)
                centerExpandProgress.snapTo(0f)

                if (session.isBorderlessStandardReveal) {
                    // Standard Mode: crisp, fast borderless film reveal (no compulsory instant-film emulsion lock)
                    slideOutProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
                    )
                    centerExpandProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = 0.80f,
                            stiffness = 280f
                        )
                    )
                } else {
                    // Instant Film Modes (Classic, Mini, Square, Strip): physical Polaroid slot ejection
                    slideOutProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 880, easing = FastOutSlowInEasing)
                    )
                    delay(90)

                    // Phase 2: Detach from slot and spring-expand gracefully to screen center with soft bounce
                    centerExpandProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = 0.72f,
                            stiffness = 195f
                        )
                    )
                }
                onEjectionFinished()
            }
            DynamicIslandStage.DEVELOPING,
            DynamicIslandStage.COMPLETED -> {
                if (slideOutProgress.value < 1f) slideOutProgress.snapTo(1f)
                if (centerExpandProgress.value < 1f) centerExpandProgress.snapTo(1f)
            }
            else -> {
                slideOutProgress.snapTo(0f)
                centerExpandProgress.snapTo(0f)
            }
        }
    }

    // Tactile wobble when user shakes phone during development
    LaunchedEffect(session.shakeCount) {
        if (session.shakeCount > 0) {
            val dir = if (session.shakeCount % 2 == 0) 1f else -1f
            shakeWobble.animateTo(5.2f * dir, spring(stiffness = Spring.StiffnessHigh))
            shakeWobble.animateTo(
                0f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
            )
        }
    }

    val smoothDevelop by animateFloatAsState(
        targetValue = session.developProgress,
        animationSpec = tween(durationMillis = 140),
        label = "islandDevelop"
    )

    val pillBottomPx = targetTopPx + targetHeightPx
    val pillCenterXPx = targetLeftPx + targetWidthPx / 2f

    Box(modifier = modifier.fillMaxSize()) {
        // LAYER 1 (zIndex 1f): Warm darkroom backdrop scrim fades in as Polaroid expands to center (draw-phase)
        if (session.isPrintOverlayActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .drawBehind {
                        val scrimAlpha = (centerExpandProgress.value * 0.84f).coerceIn(0f, 0.84f)
                        if (scrimAlpha > 0.005f) {
                            drawRect(Color(0xFF14110F).copy(alpha = scrimAlpha))
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* absorb background taps while inspecting print */ }
                    )
            )
        }

        // LAYER 2 (zIndex 2f): Physical Ejecting Polaroid Card + Developing/Completed Controls
        if (session.isPrintOverlayActive) {
            val isStillInSlot = session.stage == DynamicIslandStage.EJECTING && centerExpandProgress.value < 0.04f

            // Clip strictly below the bottom lip of the Dynamic Island pill while emerging from the slot!
            val clipTopPx = if (isStillInSlot) (pillBottomPx - with(density) { 4.dp.toPx() }).roundToInt().coerceAtLeast(0) else 0
            val cardStageProgress = centerExpandProgress.value
            val slideVal = slideOutProgress.value

            var measuredCardSize by remember { mutableStateOf(IntSize.Zero) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .padding(top = with(density) { clipTopPx.toDp() })
                    .then(if (isStillInSlot) Modifier.clipToBounds() else Modifier)
            ) {
                // Full-size Polaroid card whose transform animates continuously from mini-inside-pill -> centered hero print
                val miniScale = remember(metrics.expandedWidthPx, measuredCardSize.width) {
                    if (measuredCardSize.width > 0) {
                        ((metrics.expandedWidthPx * 0.70f) / measuredCardSize.width.toFloat()).coerceIn(0.36f, 0.56f)
                    } else 0.42f
                }

                // Precompute static screen/card geometry outside draw-phase animation frames
                val slotRestOffsetFromPillBottomPx = with(density) { 26.dp.toPx() }
                val minTuckHeightPx = with(density) { 140.dp.toPx() }
                val minTargetClearancePx = with(density) { 16.dp.toPx() }
                val isLandscape = metrics.screenWidthPx > metrics.screenHeightPx
                val targetCenterX = metrics.screenWidthPx / 2f
                val verticalAnchorRatio = if (isLandscape) 0.30f else 0.41f
                val targetTopYInFullScreen = (
                    (metrics.screenHeightPx * verticalAnchorRatio) - (measuredCardSize.height / 2f)
                    ).coerceAtLeast(pillBottomPx + minTargetClearancePx)
                val staticCardShadowDp = performanceConfig.polaroidCardShadowDp.dp

                Box(
                    modifier = Modifier
                        .onSizeChanged { measuredCardSize = it }
                        .graphicsLayer {
                            val stageProgress = centerExpandProgress.value
                            val slide = slideOutProgress.value
                            val currentScale = lerpFloat(miniScale, 1.0f, stageProgress)
                            val miniCardHeightPx = measuredCardSize.height * miniScale
                            val emergingTopYInFullScreen = pillBottomPx + lerpFloat(
                                -miniCardHeightPx.coerceAtLeast(minTuckHeightPx),
                                slotRestOffsetFromPillBottomPx,
                                slide
                            )
                            val cardCenterX = lerpFloat(pillCenterXPx, targetCenterX, stageProgress)
                            val cardTopYInFullScreen = lerpFloat(emergingTopYInFullScreen, targetTopYInFullScreen, stageProgress)

                            alpha = if (measuredCardSize.width == 0) 0f else 1f
                            translationX = cardCenterX - (measuredCardSize.width / 2f)
                            translationY = cardTopYInFullScreen - clipTopPx
                            scaleX = currentScale
                            scaleY = currentScale
                            rotationZ = (-2.8f * slide * (1f - stageProgress)) + shakeWobble.value
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                        .testTag("dynamic_island_polaroid_card")
                ) {
                    EjectingPolaroidCard(
                        bitmap = session.previewBitmap,
                        format = session.format,
                        standardAspectRatio = session.standardAspectRatio,
                        capturedInLandscape = session.capturedInLandscape,
                        developProgress = if (session.isBorderlessStandardReveal) {
                            1f
                        } else if (session.stage == DynamicIslandStage.EJECTING) {
                            (slideVal * 0.14f).coerceIn(0f, 0.14f)
                        } else {
                            smoothDevelop
                        },
                        caption = session.caption,
                        showDateStamp = session.showDateStamp,
                        signatureWatermark = session.signatureWatermark,
                        stripBitmaps = session.stripPreviewBitmaps,
                        elevationDp = staticCardShadowDp,
                        compactHeight = isLandscape
                    )
                }

                // Bottom Controls Panel (Developing Progress + Skip OR Completed Caption + Save/Share/Edit/Retake)
                AnimatedVisibility(
                    visible = session.stage == DynamicIslandStage.DEVELOPING ||
                        session.stage == DynamicIslandStage.COMPLETED,
                    enter = fadeIn(tween(240)) + slideInVertically(
                        initialOffsetY = { it / 3 },
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 300f)
                    ),
                    exit = fadeOut(tween(150)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(
                                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                            )
                        )
                        .imePadding()
                ) {
                    PrintActionSheet(
                        session = session,
                        smoothDevelop = smoothDevelop,
                        onSkip = onSkipDevelopment,
                        onCaptionChanged = onCaptionChanged,
                        onSave = onSave,
                        onEdit = onEdit,
                        onShare = onShare,
                        onRetake = onRetake
                    )
                }
            }
        }

        // LAYER 3 (zIndex 3f): The Deep-Black Dynamic Island Capsule itself — ALWAYS on top so the photo physically slides out from beneath it!
        if (pillAlpha > 0.01f) {
            val pillWidthDp = with(density) { targetWidthPx.toDp() }
            val pillHeightDp = with(density) { targetHeightPx.toDp() }
            val cornerRadiusDp = pillHeightDp / 2

            val pillShadowDp = if (session.stage == DynamicIslandStage.CLOSED) {
                0.dp
            } else {
                performanceConfig.pillShadowDp.dp
            }

            Box(
                modifier = Modifier
                    .zIndex(3f)
                    .offset { IntOffset(targetLeftPx.roundToInt(), targetTopPx.roundToInt()) }
                    .size(width = pillWidthDp, height = pillHeightDp)
                    .graphicsLayer { alpha = pillAlpha }
                    .then(
                        if (pillShadowDp > 0.dp) {
                            Modifier.shadow(
                                elevation = pillShadowDp,
                                shape = RoundedCornerShape(cornerRadiusDp),
                                ambientColor = Color.Black,
                                spotColor = Color.Black
                            )
                        } else Modifier
                    )
                    .clip(RoundedCornerShape(cornerRadiusDp))
                    .background(IslandObsidian)
                    .border(
                        width = 0.75.dp,
                        color = IslandRim,
                        shape = RoundedCornerShape(cornerRadiusDp)
                    )
                    .testTag("snapora_dynamic_island_pill")
            ) {
                val capsuleFormatLabel = if (session.format == PhotoFormat.STANDARD_PHOTO) {
                    session.standardAspectRatio.readoutLabel(session.capturedInLandscape == true)
                } else {
                    session.format.shortLabel
                }
                DynamicIslandCapsuleContent(
                    stage = session.stage,
                    cutoutType = metrics.cutoutType,
                    cameraReady = cameraReady,
                    developProgress = smoothDevelop,
                    formatLabel = capsuleFormatLabel,
                    isBorderlessReveal = session.isBorderlessStandardReveal,
                    isTripleShotActive = session.isTripleShotActiveInCamera,
                    tripleShotCapturedCount = session.tripleShotCapturedCount,
                    pulseEnabled = !isPaused && performanceConfig.enableAmbientPulse
                )

                // Subtle illuminated paper ejection lip at bottom center during EJECTING
                if (session.stage == DynamicIslandStage.EJECTING) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                            .fillMaxWidth(0.64f)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        PaperIvory.copy(alpha = 0.55f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun DynamicIslandCapsuleContent(
    stage: DynamicIslandStage,
    cutoutType: CutoutType,
    cameraReady: Boolean,
    developProgress: Float,
    formatLabel: String,
    isBorderlessReveal: Boolean,
    isTripleShotActive: Boolean,
    tripleShotCapturedCount: Int,
    pulseEnabled: Boolean
) {
    if (stage == DynamicIslandStage.CLOSED) return

    val ledColor = when (stage) {
        DynamicIslandStage.CAPTURING -> TerracottaCoral
        DynamicIslandStage.EJECTING -> MustardGold
        DynamicIslandStage.DEVELOPING -> MustardGold
        DynamicIslandStage.COMPLETED -> BotanicalSage
        else -> if (cameraReady) BotanicalSage else TerracottaCoral
    }

    val statusText = when (stage) {
        DynamicIslandStage.CAPTURING -> if (isTripleShotActive) {
            "${(tripleShotCapturedCount + 1).coerceIn(1, 3)}/3"
        } else {
            "SNAP"
        }
        DynamicIslandStage.EJECTING -> if (isBorderlessReveal) "PHOTO" else "PRINT"
        DynamicIslandStage.DEVELOPING -> "${(developProgress * 100).roundToInt()}%"
        DynamicIslandStage.COMPLETED -> "READY"
        else -> if (isTripleShotActive) {
            "${tripleShotCapturedCount.coerceIn(0, 3)}/3"
        } else {
            formatLabel.uppercase()
        }
    }

    // Intelligently place compact left/right wings so the physical front camera hole stays unobstructed
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = when (cutoutType) {
            CutoutType.LEFT_CORNER_PUNCH_HOLE -> Arrangement.End
            CutoutType.RIGHT_CORNER_PUNCH_HOLE -> Arrangement.Start
            else -> Arrangement.SpaceBetween
        }
    ) {
        when (cutoutType) {
            CutoutType.LEFT_CORNER_PUNCH_HOLE -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = PaperIvory.copy(alpha = 0.9f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = statusText,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        color = PaperIvory,
                        maxLines = 1,
                        softWrap = false
                    )
                    DynamicIslandLedDot(color = ledColor, pulseEnabled = pulseEnabled)
                }
            }

            CutoutType.RIGHT_CORNER_PUNCH_HOLE -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DynamicIslandLedDot(color = ledColor, pulseEnabled = pulseEnabled)
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = PaperIvory.copy(alpha = 0.9f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = statusText,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        color = PaperIvory,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            else -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = PaperIvory.copy(alpha = 0.92f),
                        modifier = Modifier.size(13.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                        if (isTripleShotActive) {
                            val dotColors = listOf(TerracottaCoral, MustardGold, BotanicalSage)
                            for (i in 0 until 3) {
                                val filled = i < tripleShotCapturedCount
                                Box(
                                    modifier = Modifier
                                        .size(3.5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (filled) dotColors[i] else PaperIvory.copy(alpha = 0.25f)
                                        )
                                )
                            }
                        } else {
                            Box(modifier = Modifier.size(3.dp).clip(CircleShape).background(TerracottaCoral))
                            Box(modifier = Modifier.size(3.dp).clip(CircleShape).background(MustardGold))
                            Box(modifier = Modifier.size(3.dp).clip(CircleShape).background(DustyBlue))
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = statusText,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        color = PaperIvory.copy(alpha = 0.92f),
                        maxLines = 1,
                        softWrap = false
                    )
                    DynamicIslandLedDot(color = ledColor, pulseEnabled = pulseEnabled)
                }
            }
        }
    }
}

/**
 * Isolated draw-phase pulsing LED so ambient animation never triggers recomposition
 * of the surrounding Dynamic Island capsule, and stops completely when backgrounded or in Low Memory mode.
 */
@Composable
private fun DynamicIslandLedDot(
    color: Color,
    pulseEnabled: Boolean
) {
    if (!pulseEnabled) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        return
    }

    val infinite = rememberInfiniteTransition(label = "islandLedPulse")
    val ledAlpha = infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ledAlpha"
    )
    Box(
        modifier = Modifier
            .size(6.dp)
            .graphicsLayer { alpha = ledAlpha.value }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun EjectingPolaroidCard(
    bitmap: Bitmap?,
    format: PhotoFormat,
    standardAspectRatio: com.example.data.model.StandardAspectRatio,
    capturedInLandscape: Boolean?,
    developProgress: Float,
    caption: String,
    showDateStamp: Boolean = true,
    signatureWatermark: SignatureWatermarkConfig = SignatureWatermarkConfig.DEFAULT,
    stripBitmaps: List<Bitmap> = emptyList(),
    elevationDp: androidx.compose.ui.unit.Dp,
    compactHeight: Boolean = false
) {
    val context = LocalContext.current
    val frameRenderer = remember(context) { PrintFrameRenderer(context.applicationContext) }
    val frameConfig = format.frameConfig
    val isBorderless = !frameConfig.borderSpec.hasPaperBorder

    // Wrap native Bitmap(s) into Compose ImageBitmap ONCE per captured photo (not per animation frame)
    val cachedImageBitmap = remember(bitmap) {
        bitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
    }
    val cachedStripBitmaps = remember(stripBitmaps) {
        stripBitmaps.map { bmp -> bmp.takeUnless { it.isRecycled }?.asImageBitmap() }
    }
    val sampledCornerIsLight = remember(bitmap, isBorderless, signatureWatermark.position) {
        if (isBorderless && signatureWatermark.enabled) {
            frameRenderer.isCornerRegionLight(bitmap, signatureWatermark.position)
        } else {
            false
        }
    }

    // Quantize saturation steps to 2% increments to avoid allocating 60 ColorMatrix objects/sec
    val effectiveProgress = if (isBorderless) 1f else developProgress
    val quantizedStep = (effectiveProgress * 50f).roundToInt().coerceIn(0, 50)
    val developColorFilter = remember(quantizedStep) {
        val sat = (0.12f + (quantizedStep / 50f) * 0.88f).coerceIn(0.12f, 1f)
        val matrix = ColorMatrix().apply { setToSaturation(sat) }
        ColorFilter.colorMatrix(matrix)
    }

    val photoAspect = if (isBorderless) {
        val actualBitmapAspect = bitmap
            ?.takeUnless { it.isRecycled || it.width <= 0 || it.height <= 0 }
            ?.let { it.width.toFloat() / it.height.toFloat() }
        (actualBitmapAspect ?: frameConfig.resolveViewfinderAspectRatio(
            standardAspectRatio = standardAspectRatio,
            isLandscape = capturedInLandscape == true
        )).coerceIn(0.50f, 1.90f)
    } else {
        frameConfig.defaultImageAspectRatio
    }

    val cardWidth = when {
        compactHeight && format.isStrip -> 118.dp
        compactHeight && isBorderless && photoAspect < 0.70f -> 124.dp
        compactHeight -> 164.dp
        format.isStrip -> 206.dp
        isBorderless && photoAspect < 0.62f -> 226.dp // 9:16 portrait fits cleanly above action sheet
        isBorderless && photoAspect < 0.72f -> 258.dp // 2:3 portrait
        isBorderless && photoAspect > 1.25f -> 316.dp // landscape 3:2 / 4:3 / 16:9
        else -> 292.dp
    }
    val sidePad = when {
        isBorderless -> 0.dp
        format == PhotoFormat.CLASSIC_POLAROID -> 15.dp
        format == PhotoFormat.SQUARE_INSTANT -> 11.dp
        else -> 13.dp
    }
    val topPad = when {
        isBorderless -> 0.dp
        format == PhotoFormat.CLASSIC_POLAROID -> 16.dp
        format == PhotoFormat.SQUARE_INSTANT -> 11.dp
        else -> 13.dp
    }
    val bottomPad = when {
        isBorderless -> 0.dp
        signatureWatermark.enabled -> when (format) {
            PhotoFormat.CLASSIC_POLAROID -> 12.dp
            PhotoFormat.SQUARE_INSTANT -> 8.dp
            else -> 10.dp
        }
        format == PhotoFormat.CLASSIC_POLAROID -> 30.dp
        format == PhotoFormat.SQUARE_INSTANT -> 15.dp
        else -> 24.dp
    }

    val cardShape = RoundedCornerShape(if (isBorderless) 14.dp else 6.dp)
    Surface(
        shape = cardShape,
        color = if (isBorderless) Color.Transparent else PaperIvory,
        shadowElevation = elevationDp,
        modifier = Modifier
            .width(cardWidth)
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
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (index in 0 until 3) {
                        val panelImage = if (cachedStripBitmaps.size == 3) {
                            cachedStripBitmaps[index] ?: cachedImageBitmap
                        } else {
                            cachedImageBitmap
                        }
                        EmulsionFrameWindow(
                            imageBitmap = panelImage,
                            aspectRatio = photoAspect,
                            progress = effectiveProgress,
                            colorFilter = developColorFilter,
                            cornerRadiusDp = 2.dp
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
                    EmulsionFrameWindow(
                        imageBitmap = cachedImageBitmap,
                        aspectRatio = photoAspect,
                        progress = effectiveProgress,
                        colorFilter = developColorFilter,
                        cornerRadiusDp = 14.dp
                    )
                    if (signatureWatermark.enabled) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("island_borderless_signature_overlay")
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
                EmulsionFrameWindow(
                    imageBitmap = cachedImageBitmap,
                    aspectRatio = photoAspect,
                    progress = effectiveProgress,
                    colorFilter = developColorFilter,
                    cornerRadiusDp = 2.dp
                )
            }

            if (frameConfig.memoryAreaSpec.supportsCaption) {
                Spacer(modifier = Modifier.height(if (compactHeight) 6.dp else 10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compactHeight) 22.dp else 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = caption.ifBlank {
                            if (effectiveProgress < 0.99f) "developing print…" else ""
                        },
                        fontFamily = CaveatHandwritingFamily,
                        fontSize = if (compactHeight) 18.sp else 23.sp,
                        color = if (caption.isBlank()) EspressoCharcoal.copy(alpha = 0.34f) else EspressoCharcoal,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Automatic RetroGrade Signature rendered ONCE cleanly inside the bottom white border
            if (!isBorderless && signatureWatermark.enabled) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compactHeight) 15.dp else 20.dp)
                        .testTag("island_framed_signature_overlay")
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
private fun EmulsionFrameWindow(
    imageBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    aspectRatio: Float,
    progress: Float,
    colorFilter: ColorFilter,
    cornerRadiusDp: androidx.compose.ui.unit.Dp = 2.dp
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(cornerRadiusDp))
            .background(Color(0xFF171B1A)),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Ejected instant Polaroid photo",
                contentScale = ContentScale.Crop,
                alpha = (0.04f + progress * 0.96f).coerceIn(0f, 1f),
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator(
                color = MustardGold,
                strokeWidth = 2.dp,
                modifier = Modifier.size(24.dp)
            )
        }

        // Authentic darkroom cyan-charcoal emulsion veil clearing naturally over 3-5 seconds
        val emulsionAlpha = ((1f - progress) * 0.92f).coerceIn(0f, 0.92f)
        if (emulsionAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF192221).copy(alpha = emulsionAlpha),
                                Color(0xFF28251F).copy(alpha = emulsionAlpha * 0.88f),
                                Color(0xFF141817).copy(alpha = emulsionAlpha)
                            )
                        )
                    )
            )
        }

        // Subtle mid-development milky chemical bloom
        val milkyHaze = (sin(progress * Math.PI).toFloat() * 0.25f).coerceIn(0f, 0.25f)
        if (milkyHaze > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFEAE2D2).copy(alpha = milkyHaze))
            )
        }
    }
}

@Composable
private fun PrintActionSheet(
    session: DynamicIslandSession,
    smoothDevelop: Float,
    onSkip: () -> Unit,
    onCaptionChanged: (String) -> Unit,
    onSave: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onRetake: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (session.stage == DynamicIslandStage.DEVELOPING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Vibration,
                            contentDescription = null,
                            tint = TerracottaCoral,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (session.shakeCount > 0) "Shaking boosts reveal!" else stringResource(R.string.develop_shake_hint),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.testTag("island_skip_develop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = null,
                            tint = TerracottaCoral,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("SKIP", color = TerracottaCoral, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { smoothDevelop },
                    color = TerracottaCoral,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${(smoothDevelop * 100).roundToInt()}% DEVELOPING ON INSTANT FILM",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (session.stage == DynamicIslandStage.COMPLETED) {
                if (session.format.supportsCaption) {
                    OutlinedTextField(
                        value = session.caption,
                        onValueChange = onCaptionChanged,
                        placeholder = { Text(stringResource(R.string.develop_caption_placeholder)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            focusedBorderColor = TerracottaCoral,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("island_caption_input")
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (session.errorMessage != null) {
                    Text(
                        text = session.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                // Primary Save button + Edit / Share / Retake action bar
                Button(
                    onClick = onSave,
                    enabled = !session.isSavingAction,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("island_save_button")
                ) {
                    if (session.isSavingAction) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (session.isBorderlessStandardReveal) {
                                stringResource(R.string.standard_save_photo)
                            } else {
                                "Save Print"
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onEdit,
                        enabled = !session.isSavingAction,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("island_edit_button")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onShare,
                        enabled = !session.isSavingAction,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("island_share_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onRetake,
                        enabled = !session.isSavingAction,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("island_retake_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retake", maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun lerpFloat(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction
