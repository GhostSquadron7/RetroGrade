package com.example.ui.editor

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BrushStroke
import com.example.data.model.NormalizedPoint
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.frame.FrameCustomizationState
import com.example.frame.PrintFrameRenderer
import com.example.frame.ResolvedPrintFrameMetrics
import com.example.frame.SignatureWatermarkConfig
import com.example.performance.PerformanceConfig
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.TerracottaCoral
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive print preview backed by the shared [PrintFrameRenderer] so paper textures,
 * vintage & modern border decorations, thickness, corner radius, handwritten memories,
 * and the optional RetroGrade Signature match high-resolution exports with exact fidelity.
 */
@Composable
fun EditorCanvasPreview(
    bitmap: Bitmap?,
    editState: PhotoEditState,
    activeTab: EditorTab,
    activeStroke: BrushStroke?,
    selectedStickerId: String?,
    selectedTextId: String?,
    onSelectSticker: (String?) -> Unit,
    onMoveSticker: (String, Float, Float) -> Unit,
    onSelectText: (String?) -> Unit,
    onMoveText: (String, Float, Float) -> Unit,
    onStartStroke: (NormalizedPoint) -> Unit,
    onAppendStroke: (NormalizedPoint) -> Unit,
    onFinishStroke: () -> Unit,
    modifier: Modifier = Modifier,
    frameRenderer: PrintFrameRenderer? = null,
    photoTimestampMs: Long = System.currentTimeMillis(),
    originalBitmap: Bitmap? = null,
    stripBitmaps: List<Bitmap?> = emptyList(),
    stripOriginalBitmaps: List<Bitmap?> = emptyList(),
    selectedStripPanelIndex: Int? = null,
    onSelectStripPanel: (Int?) -> Unit = {},
    isComparingOriginal: Boolean = false,
    onCompareHoldChanged: (Boolean) -> Unit = {},
    onOverlayDragStart: () -> Unit = {},
    performanceConfig: PerformanceConfig = PerformanceConfig()
) {
    val context = LocalContext.current
    val resolvedRenderer = remember(frameRenderer, context) {
        frameRenderer ?: PrintFrameRenderer(context.applicationContext)
    }

    // Press-and-hold Original compare restores original white frame & hides watermark for true before/after
    val effectiveEditState = remember(editState, isComparingOriginal) {
        if (isComparingOriginal) {
            editState.copy(
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                frameCustomization = FrameCustomizationState.DEFAULT,
                signatureWatermark = SignatureWatermarkConfig.DISABLED,
                caption = ""
            )
        } else {
            editState
        }
    }

    val format = effectiveEditState.format
    val frameConfig = format.frameConfig
    val isBorderless = !frameConfig.borderSpec.hasPaperBorder &&
        !(format == PhotoFormat.STANDARD_PHOTO && effectiveEditState.frameCustomization.addFrameToStandard)

    val photoAspect = (effectiveEditState.cropPreset.ratio ?: if (format == PhotoFormat.STANDARD_PHOTO) {
        val actualBitmapAspect = bitmap
            ?.takeUnless { it.isRecycled || it.width <= 0 || it.height <= 0 }
            ?.let { it.width.toFloat() / it.height.toFloat() }
        actualBitmapAspect ?: frameConfig.resolveViewfinderAspectRatio(
            standardAspectRatio = effectiveEditState.standardAspectRatio,
            isLandscape = effectiveEditState.capturedInLandscape == true
        )
    } else if (format.isStrip) {
        1.25f
    } else {
        frameConfig.defaultImageAspectRatio
    }).coerceIn(0.48f, 1.92f)

    // Cache ImageBitmap wrappers once per rendered bitmap to avoid allocations during drag/draw recompositions
    val cachedEditedBitmap = remember(bitmap) { bitmap?.takeUnless { it.isRecycled }?.asImageBitmap() }
    val cachedOriginalBitmap = remember(originalBitmap) { originalBitmap?.takeUnless { it.isRecycled }?.asImageBitmap() }
    val cachedStripEdited = remember(stripBitmaps) {
        stripBitmaps.map { it?.takeUnless { b -> b.isRecycled }?.asImageBitmap() }
    }
    val cachedStripOriginal = remember(stripOriginalBitmaps) {
        stripOriginalBitmaps.map { it?.takeUnless { b -> b.isRecycled }?.asImageBitmap() }
    }
    val activeDisplayBitmap = if (isComparingOriginal && cachedOriginalBitmap != null) {
        cachedOriginalBitmap
    } else {
        cachedEditedBitmap
    }

    // Resolve shared print geometry at a crisp virtual pixel grid
    val panelCount = if (format.isStrip) 3 else 1
    val virtualPhotoW = 600
    val virtualPhotoH = (virtualPhotoW / photoAspect).roundToInt().coerceIn(220, 1250)
    val metrics = remember(virtualPhotoW, virtualPhotoH, effectiveEditState, panelCount, resolvedRenderer) {
        resolvedRenderer.resolveMetrics(
            photoWidth = virtualPhotoW,
            photoHeight = virtualPhotoH,
            editState = effectiveEditState,
            panelCount = panelCount
        )
    }

    val totalAspect = (metrics.totalWidthPx.toFloat() / metrics.totalHeightPx.toFloat().coerceAtLeast(1f))
        .coerceIn(0.24f, 2.0f)

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val availW = maxWidth
        val availH = maxHeight
        val maxAllowedWidth = when {
            format.isStrip -> 216.dp
            isBorderless && photoAspect < 0.62f -> 260.dp
            else -> 360.dp
        }.coerceAtMost(availW)

        // Fit strictly inside BOTH available width and height so bottom borders & signature never clip
        val fittedWidth = remember(maxAllowedWidth, availH, totalAspect) {
            val widthFromHeight = availH * totalAspect
            min(maxAllowedWidth.value, widthFromHeight.value).coerceAtLeast(112f).dp
        }
        val fittedHeight = remember(fittedWidth, totalAspect) {
            (fittedWidth.value / totalAspect).coerceAtLeast(112f).dp
        }

        val scaleFactor = remember(fittedWidth, metrics.totalWidthPx, density) {
            with(density) { fittedWidth.toPx() } / metrics.totalWidthPx.toFloat().coerceAtLeast(1f)
        }

        val hasTornBottom = !isBorderless &&
            effectiveEditState.frameCustomization.resolvedDefinition().hasTornBottomEdge
        val outerCornerDp = if (isBorderless) {
            10.dp
        } else {
            with(density) { (metrics.cornerRadiusPx * scaleFactor).toDp() }
        }
        val previewShape = if (hasTornBottom) {
            RoundedCornerShape(
                topStart = outerCornerDp,
                topEnd = outerCornerDp,
                bottomStart = 0.dp,
                bottomEnd = 0.dp
            )
        } else {
            RoundedCornerShape(outerCornerDp)
        }

        Surface(
            shape = previewShape,
            color = Color.Transparent,
            shadowElevation = if (hasTornBottom) 0.dp else performanceConfig.polaroidCardShadowDp.dp,
            modifier = Modifier
                .width(fittedWidth)
                .height(fittedHeight)
                .testTag("editor_canvas_print_card")
        ) {
            if (isBorderless) {
                // Borderless Standard photo (default) with optional subtle on-image RetroGrade Signature
                Box(modifier = Modifier.fillMaxSize()) {
                    InteractivePhotoSurface(
                        imageBitmap = activeDisplayBitmap,
                        isComparingOriginal = isComparingOriginal,
                        onCompareHoldChanged = onCompareHoldChanged,
                        aspectRatio = photoAspect,
                        editState = effectiveEditState,
                        activeTab = activeTab,
                        activeStroke = activeStroke,
                        selectedStickerId = selectedStickerId,
                        selectedTextId = selectedTextId,
                        onSelectSticker = onSelectSticker,
                        onMoveSticker = onMoveSticker,
                        onSelectText = onSelectText,
                        onMoveText = onMoveText,
                        onStartStroke = onStartStroke,
                        onAppendStroke = onAppendStroke,
                        onFinishStroke = onFinishStroke,
                        onOverlayDragStart = onOverlayDragStart,
                        fillContainer = true
                    )

                    if (effectiveEditState.signatureWatermark.enabled) {
                        val sampledCornerIsLight = remember(bitmap, effectiveEditState.signatureWatermark.position) {
                            resolvedRenderer.isCornerRegionLight(bitmap, effectiveEditState.signatureWatermark.position)
                        }
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("editor_borderless_signature_overlay")
                        ) {
                            drawIntoCanvas { canvas ->
                                resolvedRenderer.drawBorderlessImageSignature(
                                    canvas = canvas.nativeCanvas,
                                    imageWidth = size.width,
                                    imageHeight = size.height,
                                    watermark = effectiveEditState.signatureWatermark,
                                    hasDateStampInBottomRight = effectiveEditState.showDateStamp,
                                    sampledCornerIsLight = sampledCornerIsLight
                                )
                            }
                        }
                    }
                }
            } else {
                // Framed print: shared PrintFrameRenderer draws paper, texture, decorations, caption & signature
                val sideDp = with(density) { (metrics.sideBorderPx * scaleFactor).toDp() }
                val topDp = with(density) { (metrics.topBorderPx * scaleFactor).toDp() }
                val bottomDp = with(density) { (metrics.bottomBorderPx * scaleFactor).toDp() }
                val gapDp = with(density) { (metrics.gapPx * scaleFactor).toDp() }
                val panelHeightDp = with(density) { (virtualPhotoH * scaleFactor).toDp() }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Unified paper, texture, vintage/modern decorations, handwritten memory & RetroGrade Signature layer
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("editor_frame_backdrop_canvas")
                    ) {
                        val sx = size.width / metrics.totalWidthPx.toFloat().coerceAtLeast(1f)
                        val sy = size.height / metrics.totalHeightPx.toFloat().coerceAtLeast(1f)
                        val scaledMetrics = ResolvedPrintFrameMetrics(
                            hasBorder = true,
                            sideBorderPx = (metrics.sideBorderPx * sx).roundToInt(),
                            topBorderPx = (metrics.topBorderPx * sy).roundToInt(),
                            bottomBorderPx = (metrics.bottomBorderPx * sy).roundToInt(),
                            gapPx = (metrics.gapPx * sy).roundToInt(),
                            cornerRadiusPx = metrics.cornerRadiusPx * min(sx, sy),
                            totalWidthPx = size.width.roundToInt().coerceAtLeast(1),
                            totalHeightPx = size.height.roundToInt().coerceAtLeast(1),
                            showMemoryArea = metrics.showMemoryArea
                        )
                        val photoW = (virtualPhotoW * sx)
                        val photoH = (virtualPhotoH * sy)
                        val photoRects = (0 until panelCount).map { idx ->
                            val left = scaledMetrics.sideBorderPx.toFloat()
                            val top = scaledMetrics.topBorderPx + idx * (photoH + scaledMetrics.gapPx)
                            RectF(left, top, left + photoW, top + photoH)
                        }

                        drawIntoCanvas { canvas ->
                            resolvedRenderer.renderFramePaperAndDecorations(
                                canvas = canvas.nativeCanvas,
                                metrics = scaledMetrics,
                                photoRects = photoRects,
                                editState = effectiveEditState,
                                timestampMs = photoTimestampMs,
                                drawForegroundAccents = false,
                                drawPhotos = {}
                            )
                        }
                    }

                    // Interactive photo window(s) aligned pixel-for-pixel with metrics photoRects
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = sideDp,
                                end = sideDp,
                                top = topDp,
                                bottom = bottomDp
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (format.isStrip) {
                            val isTripleStrip = effectiveEditState.isTripleShotStrip && cachedStripEdited.size == 3
                            val panel0Bitmap = if (isTripleStrip) {
                                if (isComparingOriginal) cachedStripOriginal.getOrNull(0) ?: cachedStripEdited[0]
                                else cachedStripEdited[0]
                            } else {
                                activeDisplayBitmap
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(gapDp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(panelHeightDp)
                                        .then(
                                            if (isTripleStrip && selectedStripPanelIndex == 0) {
                                                Modifier.border(2.dp, TerracottaCoral, RoundedCornerShape(3.dp))
                                            } else Modifier
                                        )
                                ) {
                                    InteractivePhotoSurface(
                                        imageBitmap = panel0Bitmap,
                                        isComparingOriginal = isComparingOriginal,
                                        onCompareHoldChanged = onCompareHoldChanged,
                                        aspectRatio = 1.25f,
                                        editState = effectiveEditState,
                                        activeTab = activeTab,
                                        activeStroke = activeStroke,
                                        selectedStickerId = selectedStickerId,
                                        selectedTextId = selectedTextId,
                                        onSelectSticker = onSelectSticker,
                                        onMoveSticker = onMoveSticker,
                                        onSelectText = onSelectText,
                                        onMoveText = onMoveText,
                                        onStartStroke = onStartStroke,
                                        onAppendStroke = onAppendStroke,
                                        onFinishStroke = onFinishStroke,
                                        onOverlayDragStart = onOverlayDragStart,
                                        fillContainer = true
                                    )
                                    if (isTripleStrip) {
                                        StripPanelIndexBadge(
                                            index = 0,
                                            selected = selectedStripPanelIndex == 0,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                        )
                                    }
                                }

                                for (panelIndex in 1..2) {
                                    val panelBitmap = if (isTripleStrip) {
                                        if (isComparingOriginal) {
                                            cachedStripOriginal.getOrNull(panelIndex) ?: cachedStripEdited.getOrNull(panelIndex)
                                        } else {
                                            cachedStripEdited.getOrNull(panelIndex)
                                        }
                                    } else {
                                        activeDisplayBitmap
                                    }
                                    val isPanelSelected = isTripleStrip && selectedStripPanelIndex == panelIndex

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(panelHeightDp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color(0xFF1F1C1A))
                                            .then(
                                                if (isPanelSelected) {
                                                    Modifier.border(2.dp, TerracottaCoral, RoundedCornerShape(2.dp))
                                                } else Modifier
                                            )
                                            .then(
                                                if (isTripleStrip) {
                                                    Modifier.pointerInput(panelIndex, selectedStripPanelIndex) {
                                                        detectTapGestures(
                                                            onTap = {
                                                                onSelectStripPanel(
                                                                    if (selectedStripPanelIndex == panelIndex) null else panelIndex
                                                                )
                                                            }
                                                        )
                                                    }
                                                } else Modifier
                                            )
                                            .testTag("editor_strip_canvas_panel_$panelIndex")
                                    ) {
                                        if (panelBitmap != null) {
                                            Image(
                                                bitmap = panelBitmap,
                                                contentDescription = if (isTripleStrip) "Strip photo ${panelIndex + 1}" else null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        if (isTripleStrip) {
                                            StripPanelIndexBadge(
                                                index = panelIndex,
                                                selected = isPanelSelected,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            val isFullBleed = effectiveEditState.frameCustomization.resolvedDefinition().isFullBleedPoster
                            InteractivePhotoSurface(
                                imageBitmap = activeDisplayBitmap,
                                isComparingOriginal = isComparingOriginal,
                                onCompareHoldChanged = onCompareHoldChanged,
                                aspectRatio = photoAspect,
                                editState = effectiveEditState,
                                activeTab = activeTab,
                                activeStroke = activeStroke,
                                selectedStickerId = selectedStickerId,
                                selectedTextId = selectedTextId,
                                onSelectSticker = onSelectSticker,
                                onMoveSticker = onMoveSticker,
                                onSelectText = onSelectText,
                                onMoveText = onMoveText,
                                onStartStroke = onStartStroke,
                                onAppendStroke = onAppendStroke,
                                onFinishStroke = onFinishStroke,
                                onOverlayDragStart = onOverlayDragStart,
                                fillContainer = true,
                                clipInnerCorner = !isFullBleed
                            )
                        }
                    }

                    // Foreground poster accents (e.g., Scrapbook translucent diagonal masking tape corners)
                    if (effectiveEditState.frameCustomization.resolvedDefinition().isPosterTemplate) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("editor_frame_foreground_canvas")
                        ) {
                            val sx = size.width / metrics.totalWidthPx.toFloat().coerceAtLeast(1f)
                            val sy = size.height / metrics.totalHeightPx.toFloat().coerceAtLeast(1f)
                            val scaledMetrics = ResolvedPrintFrameMetrics(
                                hasBorder = true,
                                sideBorderPx = (metrics.sideBorderPx * sx).roundToInt(),
                                topBorderPx = (metrics.topBorderPx * sy).roundToInt(),
                                bottomBorderPx = (metrics.bottomBorderPx * sy).roundToInt(),
                                gapPx = (metrics.gapPx * sy).roundToInt(),
                                cornerRadiusPx = metrics.cornerRadiusPx * min(sx, sy),
                                totalWidthPx = size.width.roundToInt().coerceAtLeast(1),
                                totalHeightPx = size.height.roundToInt().coerceAtLeast(1),
                                showMemoryArea = metrics.showMemoryArea
                            )
                            val photoW = virtualPhotoW * sx
                            val photoH = virtualPhotoH * sy
                            val photoRects = (0 until panelCount).map { idx ->
                                val left = scaledMetrics.sideBorderPx.toFloat()
                                val top = scaledMetrics.topBorderPx + idx * (photoH + scaledMetrics.gapPx)
                                RectF(left, top, left + photoW, top + photoH)
                            }
                            drawIntoCanvas { canvas ->
                                resolvedRenderer.renderForegroundFrameAccents(
                                    canvas = canvas.nativeCanvas,
                                    metrics = scaledMetrics,
                                    photoRects = photoRects,
                                    editState = effectiveEditState
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractivePhotoSurface(
    imageBitmap: ImageBitmap?,
    isComparingOriginal: Boolean,
    onCompareHoldChanged: (Boolean) -> Unit,
    aspectRatio: Float,
    editState: PhotoEditState,
    activeTab: EditorTab,
    activeStroke: BrushStroke?,
    selectedStickerId: String?,
    selectedTextId: String?,
    onSelectSticker: (String?) -> Unit,
    onMoveSticker: (String, Float, Float) -> Unit,
    onSelectText: (String?) -> Unit,
    onMoveText: (String, Float, Float) -> Unit,
    onStartStroke: (NormalizedPoint) -> Unit,
    onAppendStroke: (NormalizedPoint) -> Unit,
    onFinishStroke: () -> Unit,
    onOverlayDragStart: () -> Unit,
    fillContainer: Boolean = false,
    clipInnerCorner: Boolean = true
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val isDrawMode = activeTab == EditorTab.DRAW
    val scratchPath = remember { Path() }

    Box(
        modifier = (if (fillContainer) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(aspectRatio))
            .then(if (clipInnerCorner) Modifier.clip(RoundedCornerShape(2.dp)) else Modifier)
            .background(Color(0xFF1D1A18))
            .onSizeChanged { boxSize = it }
            .pointerInput(isDrawMode) {
                if (isDrawMode) return@pointerInput
                detectTapGestures(
                    onPress = {
                        onCompareHoldChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onCompareHoldChanged(false)
                        }
                    }
                )
            }
            .pointerInput(isDrawMode, boxSize) {
                if (!isDrawMode) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        if (boxSize.width > 0 && boxSize.height > 0) {
                            onStartStroke(
                                NormalizedPoint(
                                    (offset.x / boxSize.width).coerceIn(0f, 1f),
                                    (offset.y / boxSize.height).coerceIn(0f, 1f)
                                )
                            )
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (boxSize.width > 0 && boxSize.height > 0) {
                            onAppendStroke(
                                NormalizedPoint(
                                    (change.position.x / boxSize.width).coerceIn(0f, 1f),
                                    (change.position.y / boxSize.height).coerceIn(0f, 1f)
                                )
                            )
                        }
                    },
                    onDragEnd = { onFinishStroke() },
                    onDragCancel = { onFinishStroke() }
                )
            }
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = if (isComparingOriginal) "Original unedited photo" else "Photo editor preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isComparingOriginal) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(0.75.dp, MustardGold.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("editor_original_compare_badge")
            ) {
                Text(
                    text = "ORIGINAL",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = PaperIvory
                )
            }
        }

        // Freehand drawing strokes layer
        Canvas(modifier = Modifier.fillMaxSize()) {
            fun drawSingleStroke(stroke: BrushStroke) {
                if (stroke.points.isEmpty()) return
                val strokeColor = Color(stroke.colorArgb)
                val strokePx = (stroke.widthFraction * size.width).coerceAtLeast(3f)
                if (stroke.points.size == 1) {
                    val p = stroke.points.first()
                    drawCircle(
                        color = strokeColor,
                        radius = strokePx / 2f,
                        center = Offset(p.x * size.width, p.y * size.height)
                    )
                } else {
                    scratchPath.reset()
                    val first = stroke.points.first()
                    scratchPath.moveTo(first.x * size.width, first.y * size.height)
                    for (i in 1 until stroke.points.size) {
                        val p = stroke.points[i]
                        scratchPath.lineTo(p.x * size.width, p.y * size.height)
                    }
                    drawPath(
                        path = scratchPath,
                        color = strokeColor,
                        style = Stroke(
                            width = strokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            for (stroke in editState.brushStrokes) {
                drawSingleStroke(stroke)
            }
            if (activeStroke != null) {
                drawSingleStroke(activeStroke)
            }
        }

        // Draggable Stickers Layer
        val containerW = boxSize.width.toFloat().coerceAtLeast(1f)
        val containerH = boxSize.height.toFloat().coerceAtLeast(1f)
        editState.stickers.forEach { sticker ->
            val selected = sticker.id == selectedStickerId
            var stickerSize by remember(sticker.id) { mutableStateOf(IntSize.Zero) }
            Box(
                modifier = Modifier
                    .onSizeChanged { stickerSize = it }
                    .offset {
                        IntOffset(
                            x = (sticker.xFraction * containerW - stickerSize.width / 2f).roundToInt(),
                            y = (sticker.yFraction * containerH - stickerSize.height / 2f).roundToInt()
                        )
                    }
                    .then(
                        if (selected) {
                            Modifier.border(
                                1.5.dp,
                                TerracottaCoral,
                                RoundedCornerShape(10.dp)
                            )
                        } else Modifier
                    )
                    .pointerInput(sticker.id, isDrawMode, boxSize) {
                        if (isDrawMode) return@pointerInput
                        detectTapGestures { onSelectSticker(sticker.id) }
                    }
                    .pointerInput(sticker.id, isDrawMode, boxSize) {
                        if (isDrawMode) return@pointerInput
                        detectDragGestures(
                            onDragStart = {
                                onSelectSticker(sticker.id)
                                onOverlayDragStart()
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onMoveSticker(
                                    sticker.id,
                                    dragAmount.x / containerW,
                                    dragAmount.y / containerH
                                )
                            }
                        )
                    }
                    .padding(4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = sticker.emoji,
                    fontSize = (34f * sticker.scale).sp
                )
            }
        }

        // Draggable Custom Text Overlays Layer
        editState.textOverlays.forEach { overlay ->
            val selected = overlay.id == selectedTextId
            var textBoxSize by remember(overlay.id) { mutableStateOf(IntSize.Zero) }
            Box(
                modifier = Modifier
                    .onSizeChanged { textBoxSize = it }
                    .offset {
                        IntOffset(
                            x = (overlay.xFraction * containerW - textBoxSize.width / 2f).roundToInt(),
                            y = (overlay.yFraction * containerH - textBoxSize.height / 2f).roundToInt()
                        )
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (overlay.hasPillBackground) Color(0x961A1613)
                        else Color.Transparent
                    )
                    .then(
                        if (selected) {
                            Modifier.border(1.5.dp, TerracottaCoral, RoundedCornerShape(12.dp))
                        } else Modifier
                    )
                    .pointerInput(overlay.id, isDrawMode, boxSize) {
                        if (isDrawMode) return@pointerInput
                        detectTapGestures { onSelectText(overlay.id) }
                    }
                    .pointerInput(overlay.id, isDrawMode, boxSize) {
                        if (isDrawMode) return@pointerInput
                        detectDragGestures(
                            onDragStart = {
                                onSelectText(overlay.id)
                                onOverlayDragStart()
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onMoveText(
                                    overlay.id,
                                    dragAmount.x / containerW,
                                    dragAmount.y / containerH
                                )
                            }
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = overlay.text,
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 16.sp,
                    color = Color(overlay.colorArgb)
                )
            }
        }
    }
}

@Composable
private fun StripPanelIndexBadge(
    index: Int,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) TerracottaCoral else Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = "${index + 1}",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = PaperIvory
        )
    }
}
