package com.example.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withRotation
import com.example.R
import com.example.data.model.CropPreset
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.frame.PrintFrameRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pure offline high-resolution image processor for Snapora.
 * Handles safe memory-aware decoding, EXIF orientation, vintage film grading,
 * tonal controls, grain, vignette, crop/rotate, freehand strokes, text, stickers,
 * retro date stamps, and multi-format Polaroid printing.
 */
class PolaroidImageProcessor(private val context: Context) {

    val frameRenderer: PrintFrameRenderer by lazy { PrintFrameRenderer(context) }

    private val handwritingTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.caveat) ?: Typeface.SERIF
    }

    private val monoTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }

    private val uiTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.SANS_SERIF
    }

    /**
     * Decodes a file safely with EXIF orientation applied and max dimension bounded
     * to prevent OOM on low-memory devices. Uses defensive OOM downsampling fallback.
     */
    suspend fun decodeBitmapSafely(
        path: String,
        maxDimension: Int = 2048,
        preferredConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists()) return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = preferredConfig
        }

        val decoded = try {
            BitmapFactory.decodeFile(path, opts)
        } catch (_: OutOfMemoryError) {
            trimCaches()
            opts.inSampleSize = sampleSize * 2
            opts.inPreferredConfig = Bitmap.Config.RGB_565
            try {
                BitmapFactory.decodeFile(path, opts)
            } catch (_: OutOfMemoryError) {
                null
            }
        } ?: return@withContext null

        val exifOrientation = readExifOrientation(path)
        applyExifOrientation(decoded, exifOrientation, recycleSource = true)
    }

    /**
     * Decodes a content URI safely (for Photo Picker imports) with EXIF rotation applied.
     */
    suspend fun decodeUriSafely(
        uri: Uri,
        maxDimension: Int = 2400,
        preferredConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
    ): Bitmap? = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = preferredConfig
        }

        val decoded = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (_: OutOfMemoryError) {
            trimCaches()
            opts.inSampleSize = sampleSize * 2
            opts.inPreferredConfig = Bitmap.Config.RGB_565
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } catch (_: OutOfMemoryError) {
                null
            }
        } ?: return@withContext null

        val exifOrientation = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readExifOrientationFromInterface(ExifInterface(stream))
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        applyExifOrientation(decoded, exifOrientation, recycleSource = true)
    }

    /**
     * Renders ONLY the graded inner photograph (with rotation, crop, filters, tonal adjustments,
     * grain, vignette, brush strokes, stickers, text overlays, and optional retro date stamp).
     * Used for fast live preview inside the Compose Polaroid card and as the core for full export.
     */
    suspend fun renderEditedPhotoWindow(
        source: Bitmap,
        editState: PhotoEditState,
        timestampMs: Long = System.currentTimeMillis(),
        includeOverlays: Boolean = true
    ): Bitmap = withContext(Dispatchers.Default) {
        // 1. Rotate
        val rotated = if (editState.rotationDegrees % 360 != 0) {
            rotateBitmap(source, editState.rotationDegrees % 360, recycleSource = false)
        } else {
            source
        }

        // 2. Crop according to user crop preset or target format window ratio
        val resolvedGrading = editState.resolveGradingParams()
        var cropped: Bitmap? = null
        val outBitmap: Bitmap
        try {
            val frameConfig = editState.format.frameConfig
            val targetRatio: Float? = editState.cropPreset.ratio ?: run {
                val effectiveIsLandscape = editState.capturedInLandscape ?: (rotated.width > rotated.height)
                frameConfig.resolveCaptureCropAspectRatio(
                    standardAspectRatio = editState.standardAspectRatio,
                    isLandscape = effectiveIsLandscape
                )
            }
            cropped = if (targetRatio != null) {
                centerCropToAspectRatio(rotated, targetRatio)
            } else {
                // Standard Original mode preserves the full native sensor image area without forced cropping.
                rotated
            }
            if (rotated !== source && rotated !== cropped && !rotated.isRecycled) {
                rotated.recycle()
            }

            // 3. Apply unified AnalogGradingEngine (identical math to the live GPU CameraX shader)
            outBitmap = AnalogGradingEngine.applyGrading(
                source = cropped,
                params = resolvedGrading,
                includeVignette = false
            )
        } finally {
            if (rotated !== source && rotated !== cropped && !rotated.isRecycled) {
                rotated.recycle()
            }
            if (cropped != null && cropped !== source && !cropped.isRecycled) {
                cropped.recycle()
            }
        }
        val canvas = Canvas(outBitmap)

        // 4. Film grain (combined preset + user adjustment)
        if (resolvedGrading.grain > 0.01f) {
            drawFilmGrain(canvas, outBitmap.width, outBitmap.height, resolvedGrading.grain)
        }

        // 5. Radial vignette (combined preset + user adjustment)
        if (resolvedGrading.vignette > 0.01f) {
            drawVignette(canvas, outBitmap.width, outBitmap.height, resolvedGrading.vignette)
        }

        // 6. Retro date stamp in corner of the photo window
        if (editState.showDateStamp) {
            drawDateStamp(canvas, outBitmap.width, outBitmap.height, timestampMs)
        }

        // 7. Overlays (freehand strokes, stickers, custom text)
        if (includeOverlays) {
            drawBrushStrokes(canvas, outBitmap.width, outBitmap.height, editState)
            drawStickers(canvas, outBitmap.width, outBitmap.height, editState)
            drawTextOverlays(canvas, outBitmap.width, outBitmap.height, editState)
        }

        outBitmap
    }

    /**
     * Renders the complete export-ready print via the shared [PrintFrameRenderer] including
     * vintage/modern paper frames, textures, decorative borders, 3-panel strips, handwritten
     * captions, and the optional RetroGrade Signature watermark.
     */
    suspend fun renderFinalPrint(
        source: Bitmap,
        editState: PhotoEditState,
        timestampMs: Long = System.currentTimeMillis()
    ): Bitmap = withContext(Dispatchers.Default) {
        val format = editState.format
        val frameConfig = format.frameConfig
        val hasOptionalStandardFrame = format == PhotoFormat.STANDARD_PHOTO &&
            editState.frameCustomization.addFrameToStandard
        val needsFrameOrWatermark = frameConfig.borderSpec.hasPaperBorder ||
            hasOptionalStandardFrame ||
            editState.signatureWatermark.enabled

        if (!needsFrameOrWatermark) {
            return@withContext renderEditedPhotoWindow(source, editState, timestampMs, includeOverlays = true)
        }

        val innerPhoto = renderEditedPhotoWindow(source, editState, timestampMs, includeOverlays = true)

        return@withContext try {
            if (format.isStrip) {
                renderVerticalPhotoStrip(innerPhoto, editState, timestampMs)
            } else {
                frameRenderer.composeSinglePrint(
                    innerPhoto = innerPhoto,
                    editState = editState,
                    timestampMs = timestampMs
                )
            }
        } finally {
            if (!innerPhoto.isRecycled) {
                innerPhoto.recycle()
            }
        }
    }

    private fun renderVerticalPhotoStrip(
        innerPhoto: Bitmap,
        editState: PhotoEditState,
        timestampMs: Long
    ): Bitmap {
        val croppedForStrip = centerCropToAspectRatio(innerPhoto, 1.25f)
        val frameW = croppedForStrip.width.coerceAtMost(1080)
        val frameH = (frameW / 1.25f).roundToInt().coerceAtLeast(1)
        val scaledBase = try {
            croppedForStrip.scale(frameW, frameH)
        } finally {
            if (croppedForStrip !== innerPhoto && !croppedForStrip.isRecycled) {
                croppedForStrip.recycle()
            }
        }

        // Subtle exposure variations across the 3 photobooth frames for authentic analog charm
        val panelFilters = listOf<android.graphics.ColorFilter?>(
            null,
            ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        1.05f, 0.02f, 0f, 0f, 6f,
                        0f, 1.03f, 0f, 0f, 4f,
                        0f, 0f, 0.96f, 0f, 2f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            ),
            ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        0.96f, 0.03f, 0.02f, 0f, 10f,
                        0.01f, 0.96f, 0.02f, 0f, 10f,
                        0.02f, 0.02f, 0.95f, 0f, 12f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        )

        return try {
            frameRenderer.composeVerticalStrip(
                panels = listOf(scaledBase, scaledBase, scaledBase),
                panelColorFilters = panelFilters,
                editState = editState,
                timestampMs = timestampMs
            )
        } finally {
            if (scaledBase !== innerPhoto && !scaledBase.isRecycled) {
                scaledBase.recycle()
            }
        }
    }

    /**
     * Renders a complete Triple Shot vertical photo strip from 3 independent raw source photographs
     * (Top = Shot 1, Middle = Shot 2, Bottom = Shot 3).
     *
     * Guarantees:
     * - Identical external strip dimensions, margins, gap spacing, border aesthetic, paper grain,
     *   handwritten caption chin, and single RetroGrade signature as Single Shot [renderVerticalPhotoStrip].
     * - Each panel is graded ONCE from its own raw source bitmap using its own independent preset
     *   and intensity (zero double-application of film presets).
     */
    suspend fun renderTripleShotVerticalStrip(
        panelSources: List<Bitmap>,
        editState: PhotoEditState,
        panelTimestampsMs: List<Long> = emptyList()
    ): Bitmap = withContext(Dispatchers.Default) {
        require(panelSources.size == 3) { "Triple Shot vertical strip requires exactly 3 source images." }
        val defaultTimestamp = System.currentTimeMillis()

        // 1. Independently grade each raw panel once with its own preset + strip adjustments
        val gradedPanels = ArrayList<Bitmap>(3)
        val scaledPanels = ArrayList<Bitmap>(3)
        try {
            for (index in 0 until 3) {
                val panelEditState = editState.editStateForStripPanel(index)
                val panelTs = panelTimestampsMs.getOrNull(index)
                    ?: editState.stripPanels.getOrNull(index)?.capturedAtMs
                    ?: defaultTimestamp
                val graded = renderEditedPhotoWindow(
                    source = panelSources[index],
                    editState = panelEditState,
                    timestampMs = panelTs,
                    includeOverlays = (index == 0)
                )
                gradedPanels.add(graded)
            }

            // 2. Compute identical strip geometry as Single Shot (based on 1.25f center-cropped panel width <= 1080)
            val croppedPanels = ArrayList<Bitmap>(3)
            try {
                for (graded in gradedPanels) {
                    croppedPanels.add(centerCropToAspectRatio(graded, 1.25f))
                }
                val referenceWidth = croppedPanels.first().width.coerceAtMost(1080).coerceAtLeast(1)
                val frameW = referenceWidth
                val frameH = (frameW / 1.25f).roundToInt().coerceAtLeast(1)

                for (cropped in croppedPanels) {
                    val scaled = if (cropped.width == frameW && cropped.height == frameH) {
                        cropped.copy(Bitmap.Config.ARGB_8888, false) ?: cropped.scale(frameW, frameH)
                    } else {
                        cropped.scale(frameW, frameH)
                    }
                    scaledPanels.add(scaled)
                }
            } finally {
                for (i in croppedPanels.indices) {
                    val c = croppedPanels[i]
                    if (c !== gradedPanels.getOrNull(i) && !c.isRecycled) {
                        c.recycle()
                    }
                }
            }

            val stripTs = panelTimestampsMs.firstOrNull()
                ?: editState.stripPanels.firstOrNull()?.capturedAtMs
                ?: defaultTimestamp

            frameRenderer.composeVerticalStrip(
                panels = scaledPanels,
                panelColorFilters = listOf(null, null, null),
                editState = editState,
                timestampMs = stripTs
            )
        } finally {
            for (bmp in scaledPanels) {
                if (!bmp.isRecycled) bmp.recycle()
            }
            for (bmp in gradedPanels) {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    fun buildCombinedColorMatrix(state: PhotoEditState): ColorMatrix {
        val result = ColorMatrix()

        // Exposure multiplier
        val exposureScale = 2f.pow(state.exposure * 0.75f)
        // Contrast scale and offset around midpoint 128
        val contrast = state.contrast
        val contrastOffset = (-0.5f * contrast + 0.5f) * 255f
        // Brightness additive offset
        val brightnessOffset = state.brightness * 95f

        val scale = exposureScale * contrast
        val translate = contrastOffset + brightnessOffset

        val tonalMatrix = ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, translate,
                0f, scale, 0f, 0f, translate,
                0f, 0f, scale, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.postConcat(tonalMatrix)

        // Saturation
        if (state.saturation != 1f) {
            val satMatrix = ColorMatrix().apply { setSaturation(state.saturation.coerceIn(0f, 2f)) }
            result.postConcat(satMatrix)
        }

        // Color Temperature (cool blue <-> warm golden)
        if (kotlin.math.abs(state.temperature) > 0.005f) {
            val t = state.temperature.coerceIn(-1f, 1f)
            val rScale = 1f + t * 0.16f
            val gScale = 1f + t * 0.03f
            val bScale = 1f - t * 0.16f
            val rShift = t * 14f
            val bShift = -t * 14f
            val tempMatrix = ColorMatrix(
                floatArrayOf(
                    rScale, 0f, 0f, 0f, rShift,
                    0f, gScale, 0f, 0f, 0f,
                    0f, 0f, bScale, 0f, bShift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(tempMatrix)
        }

        // Film preset
        if (state.filter != FilmFilter.ORIGINAL) {
            result.postConcat(state.filter.toColorMatrix())
        }

        return result
    }

    // Reusable, trimmable tileable analog film grain texture for fast 60/120fps previews on all devices
    private val grainLock = Any()
    @Volatile
    private var cachedGrainShader: Shader? = null

    private fun getOrCreateGrainShader(): Shader {
        cachedGrainShader?.let { return it }
        return synchronized(grainLock) {
            cachedGrainShader?.let { return it }
            val tileSize = 192
            val tile = createBitmap(tileSize, tileSize)
            val pixels = IntArray(tileSize * tileSize)
            val rng = Random(1337)
            for (i in pixels.indices) {
                val v = rng.nextInt(256)
                val alpha = when {
                    v > 180 -> ((v - 180) * 1.4f).roundToInt().coerceIn(0, 120)
                    v < 76 -> ((76 - v) * 1.4f).roundToInt().coerceIn(0, 120)
                    else -> 0
                }
                pixels[i] = if (v > 128) {
                    Color.argb(alpha, 255, 250, 240)
                } else {
                    Color.argb(alpha, 24, 18, 14)
                }
            }
            tile.setPixels(pixels, 0, tileSize, 0, 0, tileSize, tileSize)
            android.graphics.BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                .also { cachedGrainShader = it }
        }
    }

    /**
     * Releases disposable shader buffers when Android signals memory pressure.
     */
    fun trimCaches() {
        synchronized(grainLock) {
            cachedGrainShader = null
        }
        frameRenderer.trimCaches()
    }

    private fun drawFilmGrain(canvas: Canvas, width: Int, height: Int, intensity: Float) {
        val alpha = (intensity.coerceIn(0f, 1f) * 210f).roundToInt().coerceIn(8, 225)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = getOrCreateGrainShader()
            this.alpha = alpha
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun drawVignette(canvas: Canvas, width: Int, height: Int, intensity: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = max(width, height) * 0.72f
        val edgeAlpha = (intensity.coerceIn(0f, 1f) * 165f).roundToInt().coerceIn(0, 185)
        val shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((edgeAlpha * 0.22f).roundToInt(), 20, 15, 10),
                Color.argb(edgeAlpha, 18, 12, 8)
            ),
            floatArrayOf(0.45f, 0.78f, 1.0f),
            Shader.TileMode.CLAMP
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun drawDateStamp(canvas: Canvas, width: Int, height: Int, timestampMs: Long) {
        val formatted = SimpleDateFormat("''yy  MM  dd", Locale.US).format(Date(timestampMs))
        val textSize = max(18f, width * 0.038f)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            this.textSize = textSize
            color = Color.argb(140, 255, 118, 42)
            textAlign = Paint.Align.RIGHT
        }
        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            this.textSize = textSize
            color = Color.argb(230, 255, 162, 76)
            textAlign = Paint.Align.RIGHT
        }
        val x = width * 0.945f
        val y = height * 0.945f
        canvas.drawText(formatted, x + 1.5f, y + 1.5f, glowPaint)
        canvas.drawText(formatted, x, y, stampPaint)
    }

    private fun drawBrushStrokes(
        canvas: Canvas,
        width: Int,
        height: Int,
        editState: PhotoEditState
    ) {
        for (stroke in editState.brushStrokes) {
            if (stroke.points.isEmpty()) continue
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = stroke.colorArgb
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = max(4f, stroke.widthFraction * width)
            }
            if (stroke.points.size == 1) {
                val p = stroke.points.first()
                paint.style = Paint.Style.FILL
                canvas.drawCircle(p.x * width, p.y * height, paint.strokeWidth / 2f, paint)
            } else {
                val path = Path()
                val first = stroke.points.first()
                path.moveTo(first.x * width, first.y * height)
                for (i in 1 until stroke.points.size) {
                    val p = stroke.points[i]
                    path.lineTo(p.x * width, p.y * height)
                }
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun drawStickers(
        canvas: Canvas,
        width: Int,
        height: Int,
        editState: PhotoEditState
    ) {
        val baseSize = width * 0.14f
        for (sticker in editState.stickers) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = baseSize * sticker.scale
                textAlign = Paint.Align.CENTER
            }
            val cx = sticker.xFraction * width
            val cy = sticker.yFraction * height
            canvas.withRotation(sticker.rotationDegrees, cx, cy) {
                val bounds = Rect()
                paint.getTextBounds(sticker.emoji, 0, sticker.emoji.length, bounds)
                drawText(sticker.emoji, cx, cy - bounds.exactCenterY(), paint)
            }
        }
    }

    private fun drawTextOverlays(
        canvas: Canvas,
        width: Int,
        height: Int,
        editState: PhotoEditState
    ) {
        for (overlay in editState.textOverlays) {
            if (overlay.text.isBlank()) continue
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = uiTypeface
                textSize = max(24f, width * overlay.sizeFraction)
                color = overlay.colorArgb
                textAlign = Paint.Align.CENTER
            }
            val cx = overlay.xFraction * width
            val cy = overlay.yFraction * height
            val bounds = Rect()
            paint.getTextBounds(overlay.text, 0, overlay.text.length, bounds)

            if (overlay.hasPillBackground) {
                val padX = paint.textSize * 0.5f
                val padY = paint.textSize * 0.28f
                val rect = RectF(
                    cx - bounds.width() / 2f - padX,
                    cy - bounds.height() / 2f - padY,
                    cx + bounds.width() / 2f + padX,
                    cy + bounds.height() / 2f + padY
                )
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(150, 26, 22, 19)
                }
                canvas.drawRoundRect(rect, paint.textSize * 0.45f, paint.textSize * 0.45f, bgPaint)
            }
            canvas.drawText(overlay.text, cx, cy - bounds.exactCenterY(), paint)
        }
    }

    private fun drawCaption(
        canvas: Canvas,
        caption: String,
        inkColorArgb: Int,
        areaLeft: Float,
        areaTop: Float,
        areaWidth: Float,
        areaHeight: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = handwritingTypeface
            color = inkColorArgb
            textAlign = Paint.Align.CENTER
            textSize = (areaHeight * 0.36f).coerceIn(28f, 110f)
        }
        // Auto-fit long captions smoothly within the Polaroid chin width
        val maxW = areaWidth * 0.90f
        while (paint.measureText(caption) > maxW && paint.textSize > 22f) {
            paint.textSize -= 2f
        }
        val cx = areaLeft + areaWidth / 2f
        val cy = areaTop + areaHeight * 0.54f
        val bounds = Rect()
        paint.getTextBounds(caption, 0, caption.length, bounds)
        canvas.drawText(caption, cx, cy - bounds.exactCenterY(), paint)
    }

    private fun centerCropToAspectRatio(source: Bitmap, targetAspect: Float): Bitmap {
        val srcW = source.width
        val srcH = source.height
        val srcAspect = srcW.toFloat() / srcH.toFloat()
        if (kotlin.math.abs(srcAspect - targetAspect) < 0.01f) {
            return source
        }
        val cropW: Int
        val cropH: Int
        if (srcAspect > targetAspect) {
            cropH = srcH
            cropW = (srcH * targetAspect).roundToInt().coerceIn(1, srcW)
        } else {
            cropW = srcW
            cropH = (srcW / targetAspect).roundToInt().coerceIn(1, srcH)
        }
        val left = ((srcW - cropW) / 2).coerceAtLeast(0)
        val top = ((srcH - cropH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(source, left, top, cropW, cropH)
    }

    private fun rotateBitmap(source: Bitmap, degrees: Int, recycleSource: Boolean = true): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (recycleSource && rotated !== source) {
            source.recycle()
        }
        return rotated
    }

    /**
     * Applies any of the 8 standard EXIF orientation transforms (rotations AND horizontal/vertical
     * mirrors used by Camera2/CameraX front-camera mirroring metadata) via [ImageOrientationNormalizer].
     */
    fun applyExifOrientation(
        source: Bitmap,
        orientation: Int,
        recycleSource: Boolean = true
    ): Bitmap = ImageOrientationNormalizer.applyExifOrientation(
        source = source,
        exifOrientation = orientation,
        recycleSource = recycleSource
    )

    private fun readExifOrientation(path: String): Int =
        ImageOrientationNormalizer.readExifOrientation(path)

    private fun readExifOrientationFromInterface(exif: ExifInterface): Int =
        ImageOrientationNormalizer.readExifOrientation(exif)

    fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        if (maxDim <= 0) return 1
        var inSampleSize = 1
        val maxSide = max(width, height)
        while (maxSide / inSampleSize > maxDim * 1.5f) {
            inSampleSize *= 2
        }
        return inSampleSize
    }
}
