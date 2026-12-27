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
            val targetRatio = editState.cropPreset.ratio ?: editState.format.imageAspectRatio
            cropped = centerCropToAspectRatio(rotated, targetRatio)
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
     * Renders the complete export-ready print including Polaroid paper border,
     * vertical 3-panel photo strip if selected, recessed photo shadow, and handwritten caption.
     */
    suspend fun renderFinalPrint(
        source: Bitmap,
        editState: PhotoEditState,
        timestampMs: Long = System.currentTimeMillis()
    ): Bitmap = withContext(Dispatchers.Default) {
        val format = editState.format

        if (format == PhotoFormat.STANDARD_PHOTO) {
            return@withContext renderEditedPhotoWindow(source, editState, timestampMs, includeOverlays = true)
        }

        val innerPhoto = renderEditedPhotoWindow(source, editState, timestampMs, includeOverlays = true)
        val style = editState.frameStyle

        return@withContext try {
            if (format.isStrip) {
                renderVerticalPhotoStrip(innerPhoto, editState)
            } else {
                val photoW = innerPhoto.width
                val photoH = innerPhoto.height
                val sideBorder = (photoW * format.sideBorderFraction).roundToInt().coerceAtLeast(16)
                val topBorder = (photoW * format.topBorderFraction).roundToInt().coerceAtLeast(16)
                val bottomBorder = (photoW * format.bottomBorderFraction).roundToInt().coerceAtLeast(48)

                val totalW = photoW + sideBorder * 2
                val totalH = topBorder + photoH + bottomBorder

                val framed = createBitmap(totalW, totalH)
                val canvas = Canvas(framed)

                // Paper fill
                canvas.drawColor(style.paperColorArgb)

                // Subtle aged paper texture if requested
                if (style.hasPaperGrain) {
                    drawFilmGrain(canvas, totalW, totalH, 0.16f)
                }

                // Subtle outer border hairline
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = style.borderStrokeArgb
                    this.style = Paint.Style.STROKE
                    strokeWidth = max(2f, totalW * 0.003f)
                }
                canvas.drawRect(0f, 0f, totalW.toFloat(), totalH.toFloat(), borderPaint)

                // Recessed inner frame shadow behind photo
                val photoRect = RectF(
                    sideBorder.toFloat(),
                    topBorder.toFloat(),
                    (sideBorder + photoW).toFloat(),
                    (topBorder + photoH).toFloat()
                )
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(40, 20, 16, 12)
                }
                canvas.drawRect(
                    photoRect.left - 2f,
                    photoRect.top - 2f,
                    photoRect.right + 2f,
                    photoRect.bottom + 2f,
                    shadowPaint
                )

                // Draw the processed photo
                canvas.drawBitmap(innerPhoto, photoRect.left, photoRect.top, null)

                // Subtle inner recessed lip at top edge of photo
                val innerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(38, 0, 0, 0)
                    this.style = Paint.Style.STROKE
                    strokeWidth = max(2f, photoW * 0.004f)
                }
                canvas.drawRect(photoRect, innerShadowPaint)

                // Handwritten caption in the bottom Polaroid chin
                if (format.supportsCaption && editState.caption.isNotBlank()) {
                    drawCaption(
                        canvas = canvas,
                        caption = editState.caption.trim(),
                        inkColorArgb = style.inkColorArgb,
                        areaLeft = sideBorder.toFloat(),
                        areaTop = photoRect.bottom,
                        areaWidth = photoW.toFloat(),
                        areaHeight = bottomBorder.toFloat()
                    )
                }

                framed
            }
        } finally {
            if (!innerPhoto.isRecycled) {
                innerPhoto.recycle()
            }
        }
    }

    private fun renderVerticalPhotoStrip(
        innerPhoto: Bitmap,
        editState: PhotoEditState
    ): Bitmap {
        val style = editState.frameStyle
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

        val sidePad = (frameW * 0.09f).roundToInt().coerceAtLeast(18)
        val topPad = (frameW * 0.08f).roundToInt().coerceAtLeast(18)
        val gap = (frameW * 0.045f).roundToInt().coerceAtLeast(12)
        val bottomPad = (frameW * 0.24f).roundToInt().coerceAtLeast(64)

        val totalW = frameW + sidePad * 2
        val totalH = topPad + frameH * 3 + gap * 2 + bottomPad

        val strip = createBitmap(totalW, totalH)
        try {
            val canvas = Canvas(strip)
            canvas.drawColor(style.paperColorArgb)

            if (style.hasPaperGrain) {
                drawFilmGrain(canvas, totalW, totalH, 0.14f)
            }

            // Subtle exposure variations across the 3 photobooth frames for authentic analog charm
            val panelMatrices = listOf(
                ColorMatrix(), // Frame 1: exact edited look
                ColorMatrix(
                    floatArrayOf(
                        1.05f, 0.02f, 0f, 0f, 6f,
                        0f, 1.03f, 0f, 0f, 4f,
                        0f, 0f, 0.96f, 0f, 2f,
                        0f, 0f, 0f, 1f, 0f
                    )
                ),
                ColorMatrix(
                    floatArrayOf(
                        0.96f, 0.03f, 0.02f, 0f, 10f,
                        0.01f, 0.96f, 0.02f, 0f, 10f,
                        0.02f, 0.02f, 0.95f, 0f, 12f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(38, 0, 0, 0)
                this.style = Paint.Style.STROKE
                strokeWidth = max(2f, frameW * 0.004f)
            }

            for (index in 0 until 3) {
                val top = (topPad + index * (frameH + gap)).toFloat()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(panelMatrices[index])
                }
                canvas.drawBitmap(scaledBase, sidePad.toFloat(), top, paint)
                canvas.drawRect(
                    sidePad.toFloat(),
                    top,
                    (sidePad + frameW).toFloat(),
                    top + frameH,
                    borderPaint
                )
            }
        } finally {
            if (scaledBase !== innerPhoto && !scaledBase.isRecycled) {
                scaledBase.recycle()
            }
        }
        val canvas = Canvas(strip)

        // Bottom caption or RetroGrade photobooth mark
        val captionText = editState.caption.trim().ifEmpty { "RetroGrade" }
        drawCaption(
            canvas = canvas,
            caption = captionText,
            inkColorArgb = style.inkColorArgb,
            areaLeft = sidePad.toFloat(),
            areaTop = (topPad + frameH * 3 + gap * 2).toFloat(),
            areaWidth = frameW.toFloat(),
            areaHeight = bottomPad.toFloat()
        )

        return strip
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
     * mirrors used by CameraX front-camera `isReversedHorizontal` metadata).
     */
    fun applyExifOrientation(
        source: Bitmap,
        orientation: Int,
        recycleSource: Boolean = true
    ): Bitmap {
        val w = source.width
        val h = source.height
        val matrix = Matrix()
        val outW: Int
        val outH: Int
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                outW = w
                outH = h
                matrix.setScale(-1f, 1f)
                matrix.postTranslate(w.toFloat(), 0f)
            }
            ExifInterface.ORIENTATION_ROTATE_180 -> {
                outW = w
                outH = h
                matrix.setRotate(180f)
                matrix.postTranslate(w.toFloat(), h.toFloat())
            }
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                outW = w
                outH = h
                matrix.setScale(1f, -1f)
                matrix.postTranslate(0f, h.toFloat())
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                outW = h
                outH = w
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> {
                outW = h
                outH = w
                matrix.setRotate(90f)
                matrix.postTranslate(h.toFloat(), 0f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                outW = h
                outH = w
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
                matrix.postTranslate(h.toFloat(), w.toFloat())
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> {
                outW = h
                outH = w
                matrix.setRotate(270f)
                matrix.postTranslate(0f, w.toFloat())
            }
            else -> return source
        }
        val config = source.config ?: Bitmap.Config.ARGB_8888
        val transformed = createBitmap(outW, outH, config)
        val canvas = Canvas(transformed)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        if (recycleSource && transformed !== source && !source.isRecycled) {
            source.recycle()
        }
        return transformed
    }

    private fun readExifOrientation(path: String): Int {
        return try {
            readExifOrientationFromInterface(ExifInterface(path))
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun readExifOrientationFromInterface(exif: ExifInterface): Int {
        return exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }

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
