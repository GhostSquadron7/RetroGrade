package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BrushStroke
import com.example.data.model.NormalizedPoint
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.performance.PerformanceConfig
import com.example.ui.theme.CaveatHandwritingFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.TerracottaCoral
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt

/**
 * Interactive Polaroid print preview supporting live drawing strokes,
 * draggable stickers, draggable custom text overlays, press-and-hold Original compare,
 * and live Polaroid border & caption.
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
    originalBitmap: Bitmap? = null,
    isComparingOriginal: Boolean = false,
    onCompareHoldChanged: (Boolean) -> Unit = {},
    onOverlayDragStart: () -> Unit = {},
    performanceConfig: PerformanceConfig = PerformanceConfig()
) {
    val format = editState.format
    val frameStyle = editState.frameStyle
    val isBorderless = format == PhotoFormat.STANDARD_PHOTO
    val photoAspect = editState.cropPreset.ratio ?: format.imageAspectRatio
    // Cache ImageBitmap wrappers once per rendered bitmap to avoid allocations during drag/draw recompositions
    val cachedEditedBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    val cachedOriginalBitmap = remember(originalBitmap) { originalBitmap?.asImageBitmap() }
    val activeDisplayBitmap = if (isComparingOriginal && cachedOriginalBitmap != null) {
        cachedOriginalBitmap
    } else {
        cachedEditedBitmap
    }

    Surface(
        shape = RoundedCornerShape(if (isBorderless) 12.dp else 8.dp),
        color = frameStyle.paperComposeColor,
        shadowElevation = performanceConfig.polaroidCardShadowDp.dp,
        modifier = modifier
            .widthIn(max = if (format.isStrip) 200.dp else 320.dp)
            .fillMaxWidth(if (format.isStrip) 0.56f else 0.86f)
            .border(
                width = 1.dp,
                color = frameStyle.strokeComposeColor,
                shape = RoundedCornerShape(if (isBorderless) 12.dp else 8.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(
                start = if (isBorderless) 0.dp else 12.dp,
                end = if (isBorderless) 0.dp else 12.dp,
                top = if (isBorderless) 0.dp else 12.dp,
                bottom = if (isBorderless) 0.dp else if (format == PhotoFormat.SQUARE_INSTANT) 16.dp else 22.dp
            ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (format.isStrip) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InteractivePhotoSurface(
                        imageBitmap = activeDisplayBitmap,
                        isComparingOriginal = isComparingOriginal,
                        onCompareHoldChanged = onCompareHoldChanged,
                        aspectRatio = 1.25f,
                        editState = editState,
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
                        onOverlayDragStart = onOverlayDragStart
                    )
                    // Secondary preview panels of the vertical strip
                    repeat(2) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.25f)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF1F1C1A))
                        ) {
                            if (activeDisplayBitmap != null) {
                                Image(
                                    bitmap = activeDisplayBitmap,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            } else {
                InteractivePhotoSurface(
                    imageBitmap = activeDisplayBitmap,
                    isComparingOriginal = isComparingOriginal,
                    onCompareHoldChanged = onCompareHoldChanged,
                    aspectRatio = photoAspect.coerceIn(0.56f, 1.5f),
                    editState = editState,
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
                    onOverlayDragStart = onOverlayDragStart
                )
            }

            if (format.supportsCaption) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = editState.caption.ifBlank { if (format.isStrip) "RetroGrade" else "" },
                        fontFamily = CaveatHandwritingFamily,
                        fontSize = 23.sp,
                        color = frameStyle.inkComposeColor,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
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
    onOverlayDragStart: () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val isDrawMode = activeTab == EditorTab.DRAW
    val scratchPath = remember { Path() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(3.dp))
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

        // Draggable Stickers Layer (centered by actual measured size so preview matches exported print)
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

        // Draggable Custom Text Overlays Layer (centered by actual measured size so preview matches exported print)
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
