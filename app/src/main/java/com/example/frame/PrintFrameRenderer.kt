package com.example.frame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.withClip
import com.example.R
import com.example.data.model.CaptionFontStyle
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Resolved border & layout geometry for a single print or 3-panel strip.
 * Shared identically between Compose preview and high-resolution bitmap export
 * so preview and exported prints always match pixel-for-pixel in proportion.
 */
data class ResolvedPrintFrameMetrics(
    val hasBorder: Boolean,
    val sideBorderPx: Int,
    val topBorderPx: Int,
    val bottomBorderPx: Int,
    val gapPx: Int,
    val cornerRadiusPx: Float,
    val totalWidthPx: Int,
    val totalHeightPx: Int,
    val showMemoryArea: Boolean
)

/**
 * Centralized, extensible print frame & RetroGrade Signature watermark rendering engine.
 *
 * Shared across:
 * - Photo Editor preview
 * - Frame thumbnail previews
 * - Final print preview & high-resolution exports
 * - Gallery saved prints & shared prints
 *
 * Strictly preserves:
 * - Original photo pixel data & aspect ratio (zero stretching or forced extra crop)
 * - Independent Classic vs Square vs Mini vs Strip vs Standard print dimensions
 * - Exact RetroGrade brand identity: 4-bar multicoloured logo (TerracottaCoral, MustardGold,
 *   BotanicalSage, DustyBlue) + "RetroGrade" in Playfair Display Bold (R.font.playfair_display)
 * - Automatic contrast adaptation & non-overlapping placement away from photo, captions, and date stamps
 */
class PrintFrameRenderer(private val context: Context) {

    private val handwritingTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.caveat) ?: Typeface.SERIF
    }

    private val antiqueCaptionTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.pinyon_script) ?: handwritingTypeface
    }

    private val signatureCaptionTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.mrs_saint_delafield) ?: handwritingTypeface
    }

    internal fun resolveCaptionTypeface(fontStyle: CaptionFontStyle): Typeface = when (fontStyle) {
        CaptionFontStyle.CLASSIC -> handwritingTypeface
        CaptionFontStyle.ANTIQUE -> antiqueCaptionTypeface
        CaptionFontStyle.SIGNATURE -> signatureCaptionTypeface
    }

    private val brandPlayfairBoldTypeface: Typeface by lazy {
        val base = ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF
        Typeface.create(base, Typeface.BOLD)
    }

    private val monoTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }

    private val posterRenderer: PosterFrameRenderer by lazy {
        PosterFrameRenderer(context)
    }

    private val textureLock = Any()
    private val cachedTextureShaders = HashMap<FrameTextureStyle, Shader>()
    private var cachedTornPaperTile: Bitmap? = null
    private var cachedTornBottomEdge: Bitmap? = null

    /**
     * Releases cached reusable tileable paper texture shaders and frame edge overlays on memory pressure.
     */
    fun trimCaches() {
        synchronized(textureLock) {
            cachedTextureShaders.clear()
            cachedTornPaperTile = null
            cachedTornBottomEdge = null
        }
    }

    /**
     * Resolves exact border, memory area, and corner radius metrics for any photographic mode
     * without altering the photograph's aspect ratio or making Classic and Square identical.
     */
    fun resolveMetrics(
        photoWidth: Int,
        photoHeight: Int,
        editState: PhotoEditState,
        panelCount: Int = 1
    ): ResolvedPrintFrameMetrics {
        val format = editState.format
        val frameConfig = format.frameConfig
        val frameCust = editState.frameCustomization
        val def = frameCust.resolvedDefinition()
        val hasBorder = frameConfig.borderSpec.hasPaperBorder ||
            (format == PhotoFormat.STANDARD_PHOTO && frameCust.addFrameToStandard)

        if (!hasBorder) {
            return ResolvedPrintFrameMetrics(
                hasBorder = false,
                sideBorderPx = 0,
                topBorderPx = 0,
                bottomBorderPx = 0,
                gapPx = 0,
                cornerRadiusPx = 0f,
                totalWidthPx = photoWidth,
                totalHeightPx = photoHeight,
                showMemoryArea = false
            )
        }

        if (def.isFullBleedPoster) {
            val gapPx = if (panelCount > 1) {
                (photoWidth * 0.03f).roundToInt().coerceAtLeast(4)
            } else 0
            val totalW = photoWidth
            val totalH = photoHeight * panelCount + gapPx * max(0, panelCount - 1)
            val cornerRadiusPx = (min(totalW, totalH) * frameCust.effectiveCornerRadiusFraction())
                .coerceIn(0f, min(totalW, totalH) * 0.08f)
            return ResolvedPrintFrameMetrics(
                hasBorder = true,
                sideBorderPx = 0,
                topBorderPx = 0,
                bottomBorderPx = 0,
                gapPx = gapPx,
                cornerRadiusPx = cornerRadiusPx,
                totalWidthPx = totalW,
                totalHeightPx = totalH,
                showMemoryArea = false
            )
        }

        val thickness = frameCust.borderThicknessScale.coerceIn(
            FrameCustomizationState.MIN_THICKNESS_SCALE,
            FrameCustomizationState.MAX_THICKNESS_SCALE
        )
        val showMemoryArea = frameCust.effectiveShowMemoryArea(frameConfig.memoryAreaSpec.supportsCaption)
        val minBaseEdge = max(1, min(photoWidth, photoHeight))

        val baseSideFraction: Float
        val baseTopFraction: Float
        val baseBottomFraction: Float
        val baseGapFraction: Float

        if (def.isPosterTemplate) {
            // Balanced gallery/editorial poster margins for all 8 Poster Collection templates
            baseSideFraction = 0.085f
            baseTopFraction = 0.098f
            baseBottomFraction = 0.175f
            baseGapFraction = if (format.isStrip) 0.045f else 0f
        } else if (format.isStrip) {
            baseSideFraction = 0.09f
            baseTopFraction = 0.08f
            baseBottomFraction = if (showMemoryArea) 0.24f else 0.095f
            baseGapFraction = 0.045f
        } else if (format == PhotoFormat.STANDARD_PHOTO) {
            // Optional frame border opted-in by user on a Standard photo
            baseSideFraction = 0.065f
            baseTopFraction = 0.065f
            baseBottomFraction = if (showMemoryArea) 0.19f else 0.085f
            baseGapFraction = 0f
        } else {
            // Preserves Classic, Mini, and Square's exact independent proportions
            baseSideFraction = frameConfig.borderSpec.sideFraction
            baseTopFraction = frameConfig.borderSpec.topFraction
            baseBottomFraction = if (showMemoryArea) {
                frameConfig.borderSpec.bottomFraction
            } else {
                frameConfig.borderSpec.topFraction * 1.18f
            }
            baseGapFraction = 0f
        }

        val refDim = if (format.isStrip) photoWidth else photoWidth.coerceAtLeast(minBaseEdge)
        val sidePx = (refDim * baseSideFraction * def.sideBorderScale * thickness)
            .roundToInt()
            .coerceAtLeast(max(8, (refDim * 0.025f).roundToInt()))
        val topPx = (refDim * baseTopFraction * def.topBorderScale * thickness)
            .roundToInt()
            .coerceAtLeast(max(8, (refDim * 0.025f).roundToInt()))

        // Ensure enough breathing room at the bottom when an extra Signature watermark is drawn
        val minBottomForSignature = if (
            editState.signatureWatermark.enabled &&
            !def.hasBuiltInBrandMark &&
            !def.usesCustomPosterSignature
        ) {
            (refDim * 0.11f).roundToInt().coerceAtLeast(24)
        } else {
            max(10, (refDim * 0.03f).roundToInt())
        }
        val rawBottomPx = (refDim * baseBottomFraction * def.bottomBorderScale * thickness).roundToInt()
        val estTotalW = photoWidth + sidePx * 2
        val minBottomForTorn = if (def.hasTornBottomEdge) {
            val tornStripFullH = (estTotalW * TORN_STRIP_ASPECT_RATIO).roundToInt().coerceAtLeast(16)
            if (showMemoryArea) {
                max(
                    (refDim * 0.34f * thickness).roundToInt(),
                    (tornStripFullH * 2.15f).roundToInt()
                )
            } else {
                (tornStripFullH * 1.18f).roundToInt()
            }
        } else {
            0
        }
        val bottomPx = max(max(rawBottomPx, minBottomForSignature), minBottomForTorn)

        val gapPx = if (panelCount > 1) {
            (refDim * baseGapFraction * thickness.coerceIn(0.8f, 1.25f)).roundToInt().coerceAtLeast(6)
        } else 0

        val totalW = estTotalW
        val totalH = topPx + photoHeight * panelCount + gapPx * max(0, panelCount - 1) + bottomPx
        val cornerRadiusPx = (min(totalW, totalH) * frameCust.effectiveCornerRadiusFraction())
            .coerceIn(0f, min(totalW, totalH) * 0.08f)

        return ResolvedPrintFrameMetrics(
            hasBorder = true,
            sideBorderPx = sidePx,
            topBorderPx = topPx,
            bottomBorderPx = bottomPx,
            gapPx = gapPx,
            cornerRadiusPx = cornerRadiusPx,
            totalWidthPx = totalW,
            totalHeightPx = totalH,
            showMemoryArea = showMemoryArea
        )
    }

    /**
     * Composes a complete single-photo framed print (or borderless Standard photo with optional subtle watermark).
     */
    fun composeSinglePrint(
        innerPhoto: Bitmap,
        editState: PhotoEditState,
        timestampMs: Long = System.currentTimeMillis()
    ): Bitmap {
        val metrics = resolveMetrics(
            photoWidth = innerPhoto.width,
            photoHeight = innerPhoto.height,
            editState = editState,
            panelCount = 1
        )
        if (!metrics.hasBorder) {
            if (!editState.signatureWatermark.enabled) {
                return innerPhoto.copy(Bitmap.Config.ARGB_8888, false)
                    ?: innerPhoto
            }
            val copied = innerPhoto.copy(Bitmap.Config.ARGB_8888, true)
            val out = copied ?: createBitmap(innerPhoto.width, innerPhoto.height)
            val canvas = Canvas(out)
            if (copied == null) {
                canvas.drawBitmap(innerPhoto, 0f, 0f, null)
            }
            val sampledLightCorner = isCornerRegionLight(out, editState.signatureWatermark.position)
            drawBorderlessImageSignature(
                canvas = canvas,
                imageWidth = out.width.toFloat(),
                imageHeight = out.height.toFloat(),
                watermark = editState.signatureWatermark,
                hasDateStampInBottomRight = editState.showDateStamp,
                sampledCornerIsLight = sampledLightCorner
            )
            return out
        }

        val framed = createBitmap(metrics.totalWidthPx, metrics.totalHeightPx)
        val canvas = Canvas(framed)
        val photoRect = RectF(
            metrics.sideBorderPx.toFloat(),
            metrics.topBorderPx.toFloat(),
            (metrics.sideBorderPx + innerPhoto.width).toFloat(),
            (metrics.topBorderPx + innerPhoto.height).toFloat()
        )

        renderFramePaperAndDecorations(
            canvas = canvas,
            metrics = metrics,
            photoRects = listOf(photoRect),
            editState = editState,
            timestampMs = timestampMs,
            drawPhotos = {
                val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(innerPhoto, photoRect.left, photoRect.top, photoPaint)
            }
        )
        return framed
    }

    /**
     * Composes a complete 3-panel vertical strip (both Single Shot and Triple Shot) with unified
     * frame styling, paper texture, decorations, handwritten caption, and a SINGLE optional RetroGrade signature.
     */
    fun composeVerticalStrip(
        panels: List<Bitmap>,
        panelColorFilters: List<android.graphics.ColorFilter?>,
        editState: PhotoEditState,
        timestampMs: Long = System.currentTimeMillis()
    ): Bitmap {
        require(panels.size == 3) { "Vertical strip requires exactly 3 panels." }
        val frameW = panels.first().width
        val frameH = panels.first().height
        val metrics = resolveMetrics(
            photoWidth = frameW,
            photoHeight = frameH,
            editState = editState,
            panelCount = 3
        )
        val strip = createBitmap(metrics.totalWidthPx, metrics.totalHeightPx)
        val canvas = Canvas(strip)
        val photoRects = (0 until 3).map { index ->
            val top = (metrics.topBorderPx + index * (frameH + metrics.gapPx)).toFloat()
            RectF(
                metrics.sideBorderPx.toFloat(),
                top,
                (metrics.sideBorderPx + frameW).toFloat(),
                top + frameH
            )
        }

        renderFramePaperAndDecorations(
            canvas = canvas,
            metrics = metrics,
            photoRects = photoRects,
            editState = editState,
            timestampMs = timestampMs,
            drawPhotos = {
                for (index in 0 until 3) {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = panelColorFilters.getOrNull(index)
                    }
                    val rect = photoRects[index]
                    canvas.drawBitmap(panels[index], rect.left, rect.top, paint)
                }
            }
        )
        return strip
    }

    /**
     * Core shared frame renderer used by BOTH high-resolution export (`composeSinglePrint`/`composeVerticalStrip`)
     * AND live Compose `EditorCanvasPreview` (passing a no-op `drawPhotos` lambda when Compose renders
     * interactive overlays inside the photo window).
     */
    fun renderFramePaperAndDecorations(
        canvas: Canvas,
        metrics: ResolvedPrintFrameMetrics,
        photoRects: List<RectF>,
        editState: PhotoEditState,
        timestampMs: Long = System.currentTimeMillis(),
        drawForegroundAccents: Boolean = true,
        drawPhotos: () -> Unit = {}
    ) {
        val totalW = metrics.totalWidthPx.toFloat()
        val totalH = metrics.totalHeightPx.toFloat()
        val frameCust = editState.frameCustomization
        val def = frameCust.resolvedDefinition()
        val borderColor = frameCust.effectiveBorderColorArgb()
        val strokeColor = frameCust.effectiveStrokeColorArgb()
        val inkColor = frameCust.effectiveInkColorArgb()
        val textureIntensity = frameCust.effectiveTextureIntensity()

        val outerRect = RectF(0f, 0f, totalW, totalH)
        val hasTornBottom = def.hasTornBottomEdge
        val tornStripFullH = if (hasTornBottom) {
            min(metrics.bottomBorderPx.toFloat(), totalW * TORN_STRIP_ASPECT_RATIO).coerceAtLeast(8f)
        } else {
            0f
        }
        val tornStripTopY = totalH - tornStripFullH
        val tornOverlapBottomY = if (hasTornBottom) {
            (tornStripTopY + tornStripFullH * TORN_STRIP_TOP_FADE_FRACTION + 1.5f).coerceAtMost(totalH)
        } else {
            totalH
        }
        val tornVisibleReserveH = if (hasTornBottom) {
            tornStripFullH * (1f - TORN_STRIP_TOP_FADE_FRACTION)
        } else {
            0f
        }

        val renderBody: Canvas.() -> Unit = {
            if (hasTornBottom) {
                // 1 & 2. Torn Memories aged ivory-beige paper stock (drawn strictly down to the
                // opaque seam of the torn bottom strip so below-tear exterior stays genuinely transparent).
                drawTornMemoriesPaperBody(
                    canvas = this,
                    totalW = totalW,
                    bodyBottomY = tornOverlapBottomY,
                    borderColorArgb = borderColor,
                    isCustomTinted = frameCust.customBorderColorArgb != null,
                    textureIntensity = textureIntensity
                )
            } else {
                // 1. Paper / border base color
                drawColor(borderColor)

                // 2. Subtle cached paper texture
                if (textureIntensity > 0.01f) {
                    val effectiveTextureStyle = if (def.textureStyle == FrameTextureStyle.NONE) {
                        FrameTextureStyle.VINTAGE_PAPER
                    } else {
                        def.textureStyle
                    }
                    drawPaperTexture(
                        canvas = this,
                        width = totalW,
                        height = totalH,
                        style = effectiveTextureStyle,
                        intensity = textureIntensity
                    )
                }
            }

            // 3. Decorative background elements (vintage/modern decorations & 8 Poster Collection templates)
            val handledAsPoster = posterRenderer.drawPosterBackgroundAndTypography(
                canvas = this,
                metrics = metrics,
                photoRects = photoRects,
                decorationStyle = def.decorationStyle,
                borderColor = borderColor,
                strokeColor = strokeColor,
                inkColor = inkColor,
                editState = editState
            )
            if (!handledAsPoster) {
                drawFrameDecorations(
                    canvas = this,
                    metrics = metrics,
                    photoRects = photoRects,
                    decorationStyle = def.decorationStyle,
                    borderColor = borderColor,
                    strokeColor = strokeColor,
                    inkColor = inkColor,
                    timestampMs = timestampMs,
                    hasUserCaption = editState.caption.isNotBlank(),
                    signatureWatermark = editState.signatureWatermark
                )
            }

            // 4. Recessed photo window wells + actual photo bitmaps
            if (def.isFullBleedPoster) {
                drawPhotos()
            } else {
                val isDarkBorder = FrameCustomizationState.isDarkColor(borderColor)
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDarkBorder) Color.argb(72, 0, 0, 0) else Color.argb(36, 20, 16, 12)
                }
                val innerLipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDarkBorder) Color.argb(46, 255, 255, 255) else Color.argb(34, 0, 0, 0)
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.5f, totalW * 0.0025f)
                }
                val innerCorner = if (
                    def.decorationStyle == FrameDecorationStyle.FILM_SPROCKETS ||
                    def.decorationStyle == FrameDecorationStyle.POSTER_FILM_STRIP
                ) {
                    min(totalW, totalH) * 0.008f
                } else {
                    0f
                }
                for (rect in photoRects) {
                    drawRoundRect(
                        RectF(rect.left - 1.5f, rect.top - 1.5f, rect.right + 1.5f, rect.bottom + 1.5f),
                        innerCorner,
                        innerCorner,
                        shadowPaint
                    )
                }

                drawPhotos()

                if (def.decorationStyle != FrameDecorationStyle.POSTER_FILM_POSTER) {
                    for (rect in photoRects) {
                        drawRoundRect(rect, innerCorner, innerCorner, innerLipPaint)
                    }
                }
            }

            // 4b. Foreground poster accents that sit above the photo (Magazine Cover overlays, Film Poster edge glow, Scrapbook tape)
            if (handledAsPoster && drawForegroundAccents) {
                posterRenderer.drawPosterForegroundAccents(
                    canvas = this,
                    metrics = metrics,
                    photoRects = photoRects,
                    decorationStyle = def.decorationStyle,
                    editState = editState
                )
            }

            // 4c. Authentic torn bottom paper edge strip (seamless top blend + exposed fibres + true alpha=0 exterior)
            if (hasTornBottom) {
                drawTornMemoriesBottomEdgeStrip(
                    canvas = this,
                    totalW = totalW,
                    stripTopY = tornStripTopY,
                    totalH = totalH,
                    borderColorArgb = borderColor,
                    isCustomTinted = frameCust.customBorderColorArgb != null
                )
            }

            // 5. Outer subtle print edge hairline (omitted on full-bleed Magazine Cover & matte-edge Film Poster;
            //    for Torn Memories, draw only whisper-subtle top/left/right edge definition, never across torn bottom)
            val skipOuterStroke = def.isFullBleedPoster ||
                def.decorationStyle == FrameDecorationStyle.POSTER_FILM_POSTER
            if (hasTornBottom) {
                val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(36, 128, 108, 86)
                    style = Paint.Style.STROKE
                    strokeWidth = max(1f, totalW * 0.0014f)
                }
                val half = edgePaint.strokeWidth * 0.5f
                val sideEndY = (tornStripTopY + tornStripFullH * 0.36f).coerceAtMost(totalH)
                drawLine(half, half, totalW - half, half, edgePaint)
                drawLine(half, half, half, sideEndY, edgePaint)
                drawLine(totalW - half, half, totalW - half, sideEndY, edgePaint)
            } else if (!skipOuterStroke && Color.alpha(strokeColor) > 0) {
                val outerStrokeWidth = if (def.decorationStyle == FrameDecorationStyle.MODERN_OUTLINE) {
                    max(2f, totalW * 0.0045f)
                } else {
                    max(1.5f, totalW * 0.0025f)
                }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = strokeColor
                    style = Paint.Style.STROKE
                    strokeWidth = outerStrokeWidth
                }
                val halfStroke = outerStrokeWidth / 2f
                val strokeRect = RectF(halfStroke, halfStroke, totalW - halfStroke, totalH - halfStroke)
                if (metrics.cornerRadiusPx > 0.5f) {
                    drawRoundRect(strokeRect, metrics.cornerRadiusPx, metrics.cornerRadiusPx, borderPaint)
                } else {
                    drawRect(strokeRect, borderPaint)
                }
            }

            // 6. Bottom memory area: handwritten caption + optional RetroGrade Signature (guaranteed non-overlapping)
            val bottomContentTop = photoRects.lastOrNull()?.bottom ?: (totalH - metrics.bottomBorderPx)
            val intactBottomY = if (hasTornBottom) {
                (totalH - tornVisibleReserveH - max(4f, totalW * 0.008f)).coerceAtLeast(bottomContentTop)
            } else {
                totalH
            }
            val bottomAreaHeight = (intactBottomY - bottomContentTop).coerceAtLeast(0f)
            val areaLeft = metrics.sideBorderPx.toFloat()
            val areaWidth = (totalW - metrics.sideBorderPx * 2f).coerceAtLeast(1f)
            val signature = editState.signatureWatermark

            val rawCaption = editState.caption.trim()
            val effectiveCaption = when {
                !metrics.showMemoryArea -> ""
                rawCaption.isNotEmpty() -> rawCaption
                // Preserve classic strip fallback mark ONLY when the RetroGrade Signature watermark isn't already enabled
                editState.format.isStrip && !signature.enabled -> "RetroGrade"
                else -> ""
            }

            // Avoid duplicate branding on poster templates that include a built-in brand mark or custom-placed signature
            val shouldDrawExtraSignature = signature.enabled &&
                !def.hasBuiltInBrandMark &&
                !def.usesCustomPosterSignature

            // Reserve dedicated bottom band for signature so caption & signature NEVER collide
            val signatureBandHeight = if (shouldDrawExtraSignature) {
                val baseBand = max(bottomAreaHeight * 0.34f, areaWidth * signature.size.heightFractionOfPhotoWidth * 1.45f)
                baseBand.coerceAtMost(bottomAreaHeight * 0.46f)
            } else {
                0f
            }

            if (effectiveCaption.isNotEmpty() && bottomAreaHeight > 12f) {
                val captionAreaHeight = (bottomAreaHeight - signatureBandHeight).coerceAtLeast(bottomAreaHeight * 0.50f)
                val effectiveFontStyle = if (rawCaption.isNotEmpty()) {
                    editState.captionFontStyle
                } else {
                    CaptionFontStyle.CLASSIC
                }
                drawHandwrittenCaption(
                    canvas = this,
                    caption = effectiveCaption,
                    fontStyle = effectiveFontStyle,
                    inkColorArgb = inkColor,
                    areaLeft = areaLeft,
                    areaTop = bottomContentTop,
                    areaWidth = areaWidth,
                    areaHeight = captionAreaHeight,
                    shiftLeftForPostcardStamp = def.decorationStyle == FrameDecorationStyle.POSTCARD_MARKS &&
                        signature.position != SignaturePosition.BOTTOM_LEFT
                )
            }

            // 7. Optional RetroGrade Signature Watermark (drawn strictly ONCE inside border; skipped on branded posters)
            if (shouldDrawExtraSignature && bottomAreaHeight > 8f) {
                val sigTop = if (def.isPosterTemplate) {
                    bottomContentTop + bottomAreaHeight * 0.73f
                } else if (effectiveCaption.isNotEmpty()) {
                    bottomContentTop + (bottomAreaHeight - signatureBandHeight)
                } else {
                    bottomContentTop + bottomAreaHeight * 0.42f
                }
                val sigHeight = (intactBottomY - sigTop).coerceAtLeast(10f)
                drawRetroGradeSignature(
                    canvas = this,
                    areaLeft = areaLeft,
                    areaTop = sigTop,
                    areaWidth = areaWidth,
                    areaHeight = sigHeight,
                    referencePhotoWidth = areaWidth,
                    borderColorArgb = borderColor,
                    watermark = signature
                )
            }
        }

        if (metrics.cornerRadiusPx > 0.5f) {
            val clipPath = Path().apply {
                if (hasTornBottom) {
                    val r = metrics.cornerRadiusPx
                    addRoundRect(
                        outerRect,
                        floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f),
                        Path.Direction.CW
                    )
                } else {
                    addRoundRect(outerRect, metrics.cornerRadiusPx, metrics.cornerRadiusPx, Path.Direction.CW)
                }
            }
            canvas.withClip(clipPath) {
                renderBody()
            }
        } else {
            canvas.renderBody()
        }
    }

    /**
     * Draws foreground poster overlays (such as Scrapbook translucent masking tape strips)
     * on top of live Compose photo surfaces so preview matches exported prints pixel-for-pixel.
     */
    fun renderForegroundFrameAccents(
        canvas: Canvas,
        metrics: ResolvedPrintFrameMetrics,
        photoRects: List<RectF>,
        editState: PhotoEditState
    ) {
        val def = editState.frameCustomization.resolvedDefinition()
        if (!def.isPosterTemplate) return
        val drawAccents: Canvas.() -> Unit = {
            posterRenderer.drawPosterForegroundAccents(
                canvas = this,
                metrics = metrics,
                photoRects = photoRects,
                decorationStyle = def.decorationStyle,
                editState = editState
            )
        }
        if (metrics.cornerRadiusPx > 0.5f) {
            val outerRect = RectF(0f, 0f, metrics.totalWidthPx.toFloat(), metrics.totalHeightPx.toFloat())
            val clipPath = Path().apply {
                addRoundRect(outerRect, metrics.cornerRadiusPx, metrics.cornerRadiusPx, Path.Direction.CW)
            }
            canvas.withClip(clipPath) {
                drawAccents()
            }
        } else {
            canvas.drawAccents()
        }
    }

    /**
     * Fast, zero-allocation luminance sampler over a 5×5 grid in the target bottom corner
     * so borderless Standard photos automatically pick dark charcoal ink on very bright corners
     * (snow, bright sky, white paper) and crisp ivory-white ink on normal/dark corners.
     */
    fun isCornerRegionLight(
        bitmap: Bitmap?,
        position: SignaturePosition
    ): Boolean {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return false
        }
        val w = bitmap.width
        val h = bitmap.height
        val xStartFrac = when (position) {
            SignaturePosition.BOTTOM_LEFT -> 0.04f
            SignaturePosition.BOTTOM_CENTER -> 0.36f
            SignaturePosition.BOTTOM_RIGHT -> 0.68f
        }
        val xEndFrac = when (position) {
            SignaturePosition.BOTTOM_LEFT -> 0.32f
            SignaturePosition.BOTTOM_CENTER -> 0.64f
            SignaturePosition.BOTTOM_RIGHT -> 0.96f
        }
        val yStartFrac = 0.84f
        val yEndFrac = 0.96f

        var totalLuminance = 0f
        var samples = 0
        val steps = 5
        for (iy in 0 until steps) {
            val yf = yStartFrac + (yEndFrac - yStartFrac) * (iy / (steps - 1f))
            val py = (yf * (h - 1)).roundToInt().coerceIn(0, h - 1)
            for (ix in 0 until steps) {
                val xf = xStartFrac + (xEndFrac - xStartFrac) * (ix / (steps - 1f))
                val px = (xf * (w - 1)).roundToInt().coerceIn(0, w - 1)
                val pixel = bitmap[px, py]
                val r = Color.red(pixel) / 255f
                val g = Color.green(pixel) / 255f
                val b = Color.blue(pixel) / 255f
                totalLuminance += 0.2126f * r + 0.7152f * g + 0.0722f * b
                samples++
            }
        }
        return if (samples > 0) (totalLuminance / samples) > 0.72f else false
    }

    /**
     * Draws a subtle, contrast-safe RetroGrade Signature watermark directly inside a borderless Standard photo.
     * Avoids bottom-right collision with the retro date stamp automatically and adapts ink tone to corner brightness.
     */
    fun drawBorderlessImageSignature(
        canvas: Canvas,
        imageWidth: Float,
        imageHeight: Float,
        watermark: SignatureWatermarkConfig,
        hasDateStampInBottomRight: Boolean,
        sampledCornerIsLight: Boolean = false
    ) {
        if (!watermark.enabled) return
        val marginX = imageWidth * 0.045f
        val marginBottom = if (hasDateStampInBottomRight && watermark.position == SignaturePosition.BOTTOM_RIGHT) {
            imageHeight * 0.095f
        } else {
            imageHeight * 0.035f
        }
        val bandH = (imageWidth * watermark.size.heightFractionOfPhotoWidth * 1.6f).coerceAtLeast(24f)
        val areaTop = (imageHeight - marginBottom - bandH).coerceAtLeast(marginX)
        drawRetroGradeSignature(
            canvas = canvas,
            areaLeft = marginX,
            areaTop = areaTop,
            areaWidth = (imageWidth - marginX * 2f).coerceAtLeast(1f),
            areaHeight = bandH,
            referencePhotoWidth = imageWidth,
            borderColorArgb = if (sampledCornerIsLight) Color.WHITE else Color.BLACK,
            watermark = watermark,
            addSubtleDropShadow = true
        )
    }

    /**
     * Renders the EXACT RetroGrade Signature watermark using:
     * - Original 4-colour RetroGrade bar logo (TerracottaCoral, MustardGold, BotanicalSage, DustyBlue)
     * - Exact "RetroGrade" wordmark in Playfair Display Bold (R.font.playfair_display)
     * - Automatic light/dark border contrast adaptation & proportional scaling
     */
    fun drawRetroGradeSignature(
        canvas: Canvas,
        areaLeft: Float,
        areaTop: Float,
        areaWidth: Float,
        areaHeight: Float,
        referencePhotoWidth: Float,
        borderColorArgb: Int,
        watermark: SignatureWatermarkConfig,
        addSubtleDropShadow: Boolean = false
    ) {
        val alphaInt = (watermark.clampedOpacity * 255f).roundToInt().coerceIn(40, 255)
        val isDarkBg = FrameCustomizationState.isDarkColor(borderColorArgb)
        val textRgb = if (isDarkBg) 0xF5F1EA else 0x231F1C
        val textArgb = (alphaInt shl 24) or textRgb

        // Proportional typography sizing relative to print width & safely clamped for any resolution (thumbnails to 4K)
        val maxTextSize = (areaHeight * 0.66f).coerceAtLeast(3f)
        val minTextSize = min(10f, maxTextSize)
        val targetTextSize = (referencePhotoWidth * watermark.size.heightFractionOfPhotoWidth)
            .coerceIn(minTextSize, maxTextSize)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = brandPlayfairBoldTypeface
            textSize = targetTextSize
            letterSpacing = 0.045f
            color = textArgb
            if (addSubtleDropShadow) {
                val shadowColor = if (isDarkBg) {
                    Color.argb((alphaInt * 0.65f).roundToInt(), 0, 0, 0)
                } else {
                    Color.argb((alphaInt * 0.50f).roundToInt(), 255, 255, 255)
                }
                setShadowLayer(targetTextSize * 0.14f, 0f, targetTextSize * 0.06f, shadowColor)
            }
        }

        val label = BRAND_WORDMARK_TEXT
        val textBounds = Rect()
        textPaint.getTextBounds(label, 0, label.length, textBounds)
        val textWidth = textPaint.measureText(label)

        // Exact SnaporaRainbowStripe proportions (4 vertical colour bars with subtle outer rounding)
        val barWidth = (targetTextSize * 0.175f).coerceAtLeast(1.4f)
        val logoWidth = barWidth * 4f
        val logoHeight = (targetTextSize * 0.78f).coerceAtLeast(6f)
        val gapBetweenLogoAndText = (targetTextSize * 0.34f).coerceAtLeast(3f)
        val totalMarkWidth = logoWidth + gapBetweenLogoAndText + textWidth

        val insetX = max(4f, areaWidth * 0.015f)
        val startX = when (watermark.position) {
            SignaturePosition.BOTTOM_LEFT -> areaLeft + insetX
            SignaturePosition.BOTTOM_CENTER -> areaLeft + (areaWidth - totalMarkWidth) / 2f
            SignaturePosition.BOTTOM_RIGHT -> areaLeft + areaWidth - totalMarkWidth - insetX
        }.coerceIn(areaLeft, max(areaLeft, areaLeft + areaWidth - totalMarkWidth))

        val centerY = areaTop + areaHeight * 0.52f

        // Draw exact 4-bar multicoloured RetroGrade brand logo clipped to a subtle rounded rectangle
        val logoRect = RectF(
            startX,
            centerY - logoHeight / 2f,
            startX + logoWidth,
            centerY + logoHeight / 2f
        )
        val logoCorner = (barWidth * 0.72f).coerceAtLeast(1.2f)
        val logoClip = Path().apply {
            addRoundRect(logoRect, logoCorner, logoCorner, Path.Direction.CW)
        }
        canvas.withClip(logoClip) {
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            BRAND_STRIPE_RGB.forEachIndexed { idx, rgb ->
                barPaint.color = (alphaInt shl 24) or rgb
                val left = logoRect.left + idx * barWidth
                drawRect(left, logoRect.top, left + barWidth + 0.5f, logoRect.bottom, barPaint)
            }
        }

        // Draw exact "RetroGrade" Playfair Display Bold wordmark
        val textX = logoRect.right + gapBetweenLogoAndText
        val textBaselineY = centerY - textBounds.exactCenterY()
        canvas.drawText(label, textX, textBaselineY, textPaint)
    }

    private fun drawHandwrittenCaption(
        canvas: Canvas,
        caption: String,
        fontStyle: CaptionFontStyle,
        inkColorArgb: Int,
        areaLeft: Float,
        areaTop: Float,
        areaWidth: Float,
        areaHeight: Float,
        shiftLeftForPostcardStamp: Boolean
    ) {
        if (caption.isBlank() || areaWidth <= 2f || areaHeight <= 2f) return

        // Scale min/max bounds proportionally with areaHeight so high-resolution exports (2000-2400px)
        // preserve the exact visual proportion seen in EditorCanvasPreview, while small thumbnails
        // can shrink cleanly without overflowing narrow borders.
        val effectiveMinSize = min(fontStyle.minTextSizePx, max(6f, areaHeight * 0.14f))
        val effectiveMaxSize = max(
            fontStyle.maxTextSizePx,
            areaHeight * 0.62f * fontStyle.opticalScaleFactor
        )
        val initialSize = (areaHeight * 0.44f * fontStyle.opticalScaleFactor)
            .coerceIn(effectiveMinSize, effectiveMaxSize)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolveCaptionTypeface(fontStyle)
            color = inkColorArgb
            textAlign = Paint.Align.CENTER
            textSize = initialSize
        }

        val bounds = Rect()
        val maxW = if (shiftLeftForPostcardStamp) {
            areaWidth * min(0.72f, fontStyle.horizontalFitRatio)
        } else {
            areaWidth * fontStyle.horizontalFitRatio
        }

        if (fontStyle == CaptionFontStyle.CLASSIC) {
            // Preserve the original Classic Caveat look & proportions identically across preview and export
            val maxClassicH = (areaHeight * fontStyle.maxHeightOccupancyRatio).coerceAtLeast(6f)
            paint.getTextBounds(caption, 0, caption.length, bounds)
            while (paint.textSize > effectiveMinSize) {
                val fitsW = paint.measureText(caption) <= maxW
                val fitsH = bounds.height().toFloat() <= maxClassicH
                if (fitsW && fitsH) break
                val step = max(1f, paint.textSize * 0.04f)
                paint.textSize = (paint.textSize - step).coerceAtLeast(effectiveMinSize)
                paint.getTextBounds(caption, 0, caption.length, bounds)
            }
            val cx = if (shiftLeftForPostcardStamp) {
                areaLeft + areaWidth * 0.44f
            } else {
                areaLeft + areaWidth * 0.50f
            }
            val cy = areaTop + areaHeight * 0.54f
            val baselineY = if (bounds.isEmpty) {
                cy - (paint.ascent() + paint.descent()) * 0.5f
            } else {
                cy - bounds.exactCenterY()
            }
            canvas.withClip(areaLeft, areaTop, areaLeft + areaWidth, areaTop + areaHeight) {
                drawText(caption, cx, baselineY, paint)
            }
            return
        }

        // For ornamental calligraphic scripts (Pinyon Script / Mrs Saint Delafield), fit against BOTH
        // glyph advance width + inked bounding width and vertical ascender/descender height so decorative
        // capitals and deep descender loops never clip or collide with the photo or bottom border.
        val maxH = (areaHeight * fontStyle.maxHeightOccupancyRatio).coerceAtLeast(6f)
        paint.getTextBounds(caption, 0, caption.length, bounds)
        while (paint.textSize > effectiveMinSize) {
            val inkWidth = max(paint.measureText(caption), bounds.width().toFloat())
            val inkHeight = bounds.height().toFloat()
            if (inkWidth <= maxW && inkHeight <= maxH) break
            val step = max(1f, paint.textSize * 0.04f)
            paint.textSize = (paint.textSize - step).coerceAtLeast(effectiveMinSize)
            paint.getTextBounds(caption, 0, caption.length, bounds)
        }

        val targetCx = if (shiftLeftForPostcardStamp) {
            areaLeft + areaWidth * 0.44f
        } else {
            areaLeft + areaWidth * 0.50f
        }
        val safePadX = (areaWidth * 0.03f).coerceAtLeast(2f)
        val advanceHalf = paint.measureText(caption) * 0.5f
        val leftExtentFromCenter = max(advanceHalf, advanceHalf - bounds.left)
        val rightExtentFromCenter = max(advanceHalf, bounds.right - advanceHalf)
        val minCx = areaLeft + safePadX + leftExtentFromCenter
        val maxCx = areaLeft + areaWidth - safePadX - rightExtentFromCenter
        val cx = if (minCx <= maxCx) targetCx.coerceIn(minCx, maxCx) else targetCx

        val cy = areaTop + areaHeight * 0.54f
        var baselineY = if (bounds.isEmpty) {
            cy - (paint.ascent() + paint.descent()) * 0.5f
        } else {
            cy - bounds.exactCenterY()
        }
        val safePadY = (areaHeight * 0.07f).coerceAtLeast(1.5f)
        val minTop = areaTop + safePadY
        val maxBottom = areaTop + areaHeight - safePadY
        if (!bounds.isEmpty) {
            val availableBandH = (maxBottom - minTop).coerceAtLeast(1f)
            if (bounds.height() <= availableBandH) {
                if (baselineY + bounds.top < minTop) {
                    baselineY += (minTop - (baselineY + bounds.top))
                }
                if (baselineY + bounds.bottom > maxBottom) {
                    baselineY -= ((baselineY + bounds.bottom) - maxBottom)
                }
            } else {
                // Degenerate tiny strip: center ink cleanly inside the caption band
                baselineY = (minTop + maxBottom) * 0.5f - bounds.exactCenterY()
            }
        }
        canvas.withClip(areaLeft, areaTop, areaLeft + areaWidth, areaTop + areaHeight) {
            drawText(caption, cx, baselineY, paint)
        }
    }

    private fun drawFrameDecorations(
        canvas: Canvas,
        metrics: ResolvedPrintFrameMetrics,
        photoRects: List<RectF>,
        decorationStyle: FrameDecorationStyle,
        borderColor: Int,
        strokeColor: Int,
        inkColor: Int,
        timestampMs: Long,
        hasUserCaption: Boolean,
        signatureWatermark: SignatureWatermarkConfig
    ) {
        val totalW = metrics.totalWidthPx.toFloat()
        val totalH = metrics.totalHeightPx.toFloat()

        when (decorationStyle) {
            FrameDecorationStyle.NONE -> Unit

            FrameDecorationStyle.AGED_EDGE_VIGNETTE -> {
                // Subtle warm yellowed aging patina around outer perimeter of aged instant film
                val edgeShader = RadialGradient(
                    totalW / 2f,
                    totalH / 2f,
                    max(totalW, totalH) * 0.68f,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb(18, 178, 146, 94),
                        Color.argb(46, 148, 118, 72)
                    ),
                    floatArrayOf(0.55f, 0.86f, 1.0f),
                    Shader.TileMode.CLAMP
                )
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = edgeShader }
                canvas.drawRect(0f, 0f, totalW, totalH, paint)
            }

            FrameDecorationStyle.PAPER_DECKLE_EDGE -> {
                // Softly aged photographic print perimeter shading & warm paper border patina
                val topShade = LinearGradient(
                    0f, 0f, 0f, totalH * 0.08f,
                    Color.argb(38, 128, 104, 74), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                val bottomShade = LinearGradient(
                    0f, totalH, 0f, totalH * 0.90f,
                    Color.argb(44, 120, 96, 66), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.shader = topShade
                canvas.drawRect(0f, 0f, totalW, totalH * 0.08f, paint)
                paint.shader = bottomShade
                canvas.drawRect(0f, totalH * 0.90f, totalW, totalH, paint)

                // Subtle fine pressed-paper inner frame impression
                val inset = max(3f, min(metrics.sideBorderPx, metrics.topBorderPx) * 0.28f)
                val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(42, 118, 96, 68)
                    style = Paint.Style.STROKE
                    strokeWidth = max(1f, totalW * 0.002f)
                }
                canvas.drawRect(inset, inset, totalW - inset, totalH - inset, pressPaint)
            }

            FrameDecorationStyle.FILM_SPROCKETS -> {
                // Authentic 35mm film-strip sprocket holes along left and right rails
                val sidePx = metrics.sideBorderPx.toFloat()
                val holeW = (sidePx * 0.44f).coerceAtLeast(4f)
                val holeH = (holeW * 1.48f).coerceAtLeast(6f)
                val holeCorner = holeW * 0.24f
                val pitch = holeH * 1.88f
                val leftHoleX = (sidePx - holeW) * 0.46f
                val rightHoleX = totalW - sidePx + (sidePx - holeW) * 0.54f

                val holeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (FrameCustomizationState.isDarkColor(borderColor)) {
                        Color.argb(235, 244, 240, 232)
                    } else {
                        Color.argb(215, 24, 22, 20)
                    }
                    style = Paint.Style.FILL
                }
                val holeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(70, 0, 0, 0)
                    style = Paint.Style.STROKE
                    strokeWidth = max(1f, totalW * 0.0018f)
                }

                var y = pitch * 0.45f
                while (y + holeH < totalH - pitch * 0.35f) {
                    val leftRect = RectF(leftHoleX, y, leftHoleX + holeW, y + holeH)
                    val rightRect = RectF(rightHoleX, y, rightHoleX + holeW, y + holeH)
                    canvas.drawRoundRect(leftRect, holeCorner, holeCorner, holeFill)
                    canvas.drawRoundRect(leftRect, holeCorner, holeCorner, holeStroke)
                    canvas.drawRoundRect(rightRect, holeCorner, holeCorner, holeFill)
                    canvas.drawRoundRect(rightRect, holeCorner, holeCorner, holeStroke)
                    y += pitch
                }

                // Subtle analog negative edge markings at top border (outside photo)
                if (metrics.topBorderPx > 14) {
                    val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = monoTypeface
                        textSize = (metrics.topBorderPx * 0.34f).coerceIn(7f, 22f)
                        color = Color.argb(185, 228, 174, 96)
                        letterSpacing = 0.14f
                    }
                    val topTextY = metrics.topBorderPx * 0.62f
                    canvas.drawText("35MM  ISO 400", sidePx, topTextY, codePaint)
                    codePaint.textAlign = Paint.Align.RIGHT
                    canvas.drawText("24A", totalW - sidePx, topTextY, codePaint)
                }
            }

            FrameDecorationStyle.POSTCARD_MARKS -> {
                val sidePx = metrics.sideBorderPx.toFloat()
                val inset = max(4f, sidePx * 0.32f)
                val accentColor = Color.argb(
                    95,
                    Color.red(inkColor),
                    Color.green(inkColor),
                    Color.blue(inkColor)
                )
                val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.2f, totalW * 0.0022f)
                }
                // Clean vintage postcard inset hairline border
                canvas.drawRect(inset, inset, totalW - inset, totalH - inset, rulePaint)

                // Subtle bottom postcard details (ruled memory line + delicate stamp outline on far right if free)
                val bottomTop = photoRects.lastOrNull()?.bottom ?: (totalH - metrics.bottomBorderPx)
                val bottomH = (totalH - bottomTop).coerceAtLeast(0f)
                if (metrics.showMemoryArea && bottomH > 28f) {
                    val ruleY = bottomTop + bottomH * 0.68f
                    val lineRight = if (signatureWatermark.enabled && signatureWatermark.position == SignaturePosition.BOTTOM_RIGHT) {
                        totalW - sidePx - (totalW - sidePx * 2f) * 0.32f
                    } else {
                        totalW - sidePx - bottomH * 0.44f
                    }
                    if (lineRight > sidePx + 20f) {
                        val subtleRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(65, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
                            strokeWidth = max(1f, totalW * 0.0018f)
                        }
                        canvas.drawLine(sidePx + 4f, ruleY, lineRight, ruleY, subtleRule)
                    }

                    // Minimal vintage postage stamp outline in top-right of memory chin (never collides with signature)
                    val stampSize = (bottomH * 0.36f).coerceIn(12f, 54f)
                    val stampRight = totalW - sidePx - 2f
                    val stampTop = bottomTop + bottomH * 0.14f
                    val stampRect = RectF(stampRight - stampSize * 0.86f, stampTop, stampRight, stampTop + stampSize)
                    canvas.drawRect(stampRect, rulePaint)
                    val microPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = monoTypeface
                        textSize = (stampSize * 0.24f).coerceIn(5.5f, 12f)
                        color = accentColor
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText("AIR", stampRect.centerX(), stampRect.centerY() + microPaint.textSize * 0.35f, microPaint)
                }
            }

            FrameDecorationStyle.EDITORIAL_TYPOGRAPHY -> {
                val sidePx = metrics.sideBorderPx.toFloat()
                val bottomTop = photoRects.lastOrNull()?.bottom ?: (totalH - metrics.bottomBorderPx)
                val bottomH = (totalH - bottomTop).coerceAtLeast(0f)
                val subtleInk = Color.argb(120, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))

                // Minimal fine hairline rule directly beneath the photograph
                val ruleY = bottomTop + max(6f, bottomH * 0.14f)
                val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(55, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
                    strokeWidth = max(1f, totalW * 0.0016f)
                }
                canvas.drawLine(sidePx, ruleY, totalW - sidePx, ruleY, rulePaint)

                // Minimal editorial edition date micro-typography on top-left of chin (leaves space for caption & signature)
                if (bottomH > 24f && !hasUserCaption) {
                    val formattedDate = SimpleDateFormat("MMM yyyy", Locale.US).format(Date(timestampMs)).uppercase(Locale.US)
                    val typoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = monoTypeface
                        textSize = (totalW * 0.017f).coerceIn(7f, 18f)
                        letterSpacing = 0.22f
                        color = subtleInk
                    }
                    val textY = ruleY + typoPaint.textSize * 1.45f
                    canvas.drawText("ARCHIVE  •  $formattedDate", sidePx, textY, typoPaint)
                }
            }

            FrameDecorationStyle.MODERN_OUTLINE -> {
                // Clean geometric double-outline framing around the outer perimeter
                val inset = max(4f, min(metrics.sideBorderPx, metrics.topBorderPx) * 0.30f)
                val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(175, Color.red(strokeColor), Color.green(strokeColor), Color.blue(strokeColor))
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.4f, totalW * 0.0024f)
                }
                val r = max(0f, metrics.cornerRadiusPx - inset * 0.5f)
                val rect = RectF(inset, inset, totalW - inset, totalH - inset)
                if (r > 0.5f) {
                    canvas.drawRoundRect(rect, r, r, outlinePaint)
                } else {
                    canvas.drawRect(rect, outlinePaint)
                }
            }

            else -> Unit
        }
    }

    private fun drawPaperTexture(
        canvas: Canvas,
        width: Float,
        height: Float,
        style: FrameTextureStyle,
        intensity: Float
    ) {
        val shader = getOrCreatePaperTextureShader(style)
        val alpha = (intensity.coerceIn(0f, 1f) * 140f).roundToInt().coerceIn(6, 150)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
            this.alpha = alpha
        }
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    private fun getOrCreatePaperTextureShader(style: FrameTextureStyle): Shader {
        synchronized(textureLock) {
            cachedTextureShaders[style]?.let { return it }
        }
        val tileSize = 160
        val tile = createBitmap(tileSize, tileSize)
        val pixels = IntArray(tileSize * tileSize)
        val seed = when (style) {
            FrameTextureStyle.AGED_POLAROID -> 4101
            FrameTextureStyle.VINTAGE_PAPER -> 4102
            FrameTextureStyle.MATTE_DARKROOM -> 4103
            FrameTextureStyle.FILM_NEGATIVE -> 4104
            FrameTextureStyle.OLD_POSTCARD -> 4105
            FrameTextureStyle.SOFT_MATTE -> 4106
            FrameTextureStyle.ARCHIVAL_COTTON -> 4107
            FrameTextureStyle.KRAFT_SCRAPBOOK -> 4108
            FrameTextureStyle.TORN_MEMORIES_PAPER -> 4109
            FrameTextureStyle.NONE -> 4100
        }
        val rng = Random(seed)

        for (y in 0 until tileSize) {
            val fiberBias = if (
                style == FrameTextureStyle.VINTAGE_PAPER ||
                style == FrameTextureStyle.OLD_POSTCARD ||
                style == FrameTextureStyle.ARCHIVAL_COTTON ||
                style == FrameTextureStyle.KRAFT_SCRAPBOOK
            ) {
                if (y % 4 == 0) 10 else 0
            } else 0
            for (x in 0 until tileSize) {
                val n = rng.nextInt(256)
                val idx = y * tileSize + x
                pixels[idx] = when (style) {
                    FrameTextureStyle.AGED_POLAROID -> {
                        val a = if (n > 170) ((n - 170) * 0.9f).roundToInt().coerceIn(0, 72)
                        else if (n < 80) ((80 - n) * 0.9f).roundToInt().coerceIn(0, 68) else 0
                        if (n > 128) Color.argb(a, 245, 232, 198) else Color.argb(a, 148, 122, 82)
                    }
                    FrameTextureStyle.VINTAGE_PAPER,
                    FrameTextureStyle.OLD_POSTCARD,
                    FrameTextureStyle.KRAFT_SCRAPBOOK,
                    FrameTextureStyle.TORN_MEMORIES_PAPER -> {
                        val cross = if (x % 5 == 0) 6 else 0
                        val a = when {
                            n > 165 -> ((n - 165) * 1.1f + fiberBias).roundToInt().coerceIn(0, 90)
                            n < 92 -> ((92 - n) * 1.1f + cross).roundToInt().coerceIn(0, 86)
                            else -> (fiberBias + cross) / 2
                        }
                        if (n > 128) Color.argb(a, 242, 234, 216) else Color.argb(a, 126, 108, 84)
                    }
                    FrameTextureStyle.ARCHIVAL_COTTON -> {
                        val cross = if (x % 6 == 0) 4 else 0
                        val a = when {
                            n > 175 -> ((n - 175) * 0.8f + fiberBias * 0.5f).roundToInt().coerceIn(0, 62)
                            n < 85 -> ((85 - n) * 0.7f + cross).roundToInt().coerceIn(0, 56)
                            else -> cross / 2
                        }
                        if (n > 128) Color.argb(a, 252, 248, 240) else Color.argb(a, 168, 156, 138)
                    }
                    FrameTextureStyle.MATTE_DARKROOM, FrameTextureStyle.FILM_NEGATIVE -> {
                        val a = when {
                            n > 178 -> ((n - 178) * 0.8f).roundToInt().coerceIn(0, 56)
                            n < 72 -> ((72 - n) * 0.7f).roundToInt().coerceIn(0, 48)
                            else -> 0
                        }
                        if (n > 128) Color.argb(a, 196, 190, 182) else Color.argb(a, 10, 8, 8)
                    }
                    FrameTextureStyle.SOFT_MATTE, FrameTextureStyle.NONE -> {
                        val a = if (n > 186 || n < 70) 24 else 0
                        if (n > 128) Color.argb(a, 255, 255, 255) else Color.argb(a, 60, 56, 52)
                    }
                }
            }
        }
        tile.setPixels(pixels, 0, tileSize, 0, 0, tileSize, tileSize)
        val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        synchronized(textureLock) {
            cachedTextureShaders[style] = shader
        }
        return shader
    }

    private fun getOrLoadTornPaperTile(): Bitmap? {
        synchronized(textureLock) {
            cachedTornPaperTile?.takeIf { !it.isRecycled }?.let { return it }
        }
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeResource(context.resources, R.drawable.frame_torn_memories_paper_tile, opts)
        if (decoded != null) {
            synchronized(textureLock) {
                cachedTornPaperTile = decoded
            }
        }
        return decoded
    }

    private fun getOrLoadTornBottomEdge(): Bitmap? {
        synchronized(textureLock) {
            cachedTornBottomEdge?.takeIf { !it.isRecycled }?.let { return it }
        }
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeResource(context.resources, R.drawable.frame_torn_memories_bottom_edge, opts)
        if (decoded != null) {
            synchronized(textureLock) {
                cachedTornBottomEdge = decoded
            }
        }
        return decoded
    }

    private fun buildTornPaperTintFilter(targetColorArgb: Int): ColorMatrixColorFilter {
        val rScale = (Color.red(targetColorArgb) / TORN_REF_PAPER_R).coerceIn(0.12f, 1.35f)
        val gScale = (Color.green(targetColorArgb) / TORN_REF_PAPER_G).coerceIn(0.12f, 1.35f)
        val bScale = (Color.blue(targetColorArgb) / TORN_REF_PAPER_B).coerceIn(0.12f, 1.35f)
        val matrix = ColorMatrix(
            floatArrayOf(
                rScale, 0f, 0f, 0f, 0f,
                0f, gScale, 0f, 0f, 0f,
                0f, 0f, bScale, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        return ColorMatrixColorFilter(matrix)
    }

    private fun drawTornMemoriesPaperBody(
        canvas: Canvas,
        totalW: Float,
        bodyBottomY: Float,
        borderColorArgb: Int,
        isCustomTinted: Boolean,
        textureIntensity: Float
    ) {
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColorArgb
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, totalW, bodyBottomY, basePaint)

        if (textureIntensity <= 0.01f) return
        val tileBitmap = getOrLoadTornPaperTile() ?: return

        // Scale the seamless 480x480 reference paper tile proportionally to print width
        // so paper fibres maintain consistent physical scale across thumbnails, preview, and 2400px export.
        val tileScale = (totalW / TORN_REF_PAPER_WIDTH).coerceIn(0.08f, 2.5f)
        val shader = BitmapShader(tileBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val matrix = Matrix().apply {
            setScale(tileScale, tileScale)
        }
        shader.setLocalMatrix(matrix)

        val tileAlpha = (textureIntensity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
            this.alpha = tileAlpha
            if (isCustomTinted) {
                colorFilter = buildTornPaperTintFilter(borderColorArgb)
            }
        }
        canvas.drawRect(0f, 0f, totalW, bodyBottomY, tilePaint)
    }

    private fun drawTornMemoriesBottomEdgeStrip(
        canvas: Canvas,
        totalW: Float,
        stripTopY: Float,
        totalH: Float,
        borderColorArgb: Int,
        isCustomTinted: Boolean
    ) {
        val stripBitmap = getOrLoadTornBottomEdge() ?: return
        val dstRect = RectF(0f, stripTopY, totalW, totalH)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (isCustomTinted) {
                colorFilter = buildTornPaperTintFilter(borderColorArgb)
            }
        }
        canvas.drawBitmap(stripBitmap, null, dstRect, paint)
    }

    companion object {
        const val BRAND_WORDMARK_TEXT = "RetroGrade"

        /**
         * Exact measured proportions of the bundled Torn Memories torn-edge strip asset (1390x180)
         * extracted from the supplied aged paper reference image.
         */
        private const val TORN_REF_PAPER_WIDTH = 1390f
        private const val TORN_STRIP_ASPECT_RATIO = 180f / 1390f
        private const val TORN_STRIP_TOP_FADE_FRACTION = 36f / 180f
        private const val TORN_REF_PAPER_R = 226f
        private const val TORN_REF_PAPER_G = 212f
        private const val TORN_REF_PAPER_B = 197f

        /**
         * Exact RGB values of RetroGrade's original multicoloured header stripe (from Color.kt / VintageComponents.kt):
         * TerracottaCoral, MustardGold, BotanicalSage, DustyBlue.
         */
        val BRAND_STRIPE_RGB: List<Int> = listOf(
            0xD96B4B, // TerracottaCoral
            0xC89643, // MustardGold
            0x6E8B74, // BotanicalSage
            0x678091  // DustyBlue
        )
    }
}
