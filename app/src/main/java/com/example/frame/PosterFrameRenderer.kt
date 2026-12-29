package com.example.frame

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withRotation
import com.example.R
import com.example.data.model.PhotoEditState
import kotlin.math.max
import kotlin.math.min

/**
 * Dedicated layered renderer for RetroGrade's 8 Poster Collection templates:
 * 1. Magazine Cover      (fixed editorial text: RetroGrade Magazine, VOL. 01, ISSUE 07)
 * 2. Film Strip          (fixed 35mm film markings: RetroGrade Film Series, On Film)
 * 3. Polaroid Stack      (layered tilted Polaroid prints with shadows & fixed "Memories")
 * 4. Postcard            (editable destination in "Greetings from {Place}" + editable stamp country)
 * 5. Art Print           (editable serif headline replacing "ITALIAN SUMMER" + fixed archival footer)
 * 6. Film Poster         (fixed RetroGrade Film Series theatrical billing block)
 * 7. Scrapbook           (layered journal paper, fixed "Travel Diary", foreground translucent tape)
 * 8. Vintage Cinema      (darkroom & antique gold art-deco marquee, fixed cinema text)
 *
 * Shared identically by live Compose preview (`EditorCanvasPreview`), thumbnails, and high-res export.
 */
class PosterFrameRenderer(private val context: Context) {

    private val playfairBold: Typeface by lazy {
        val base = ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF
        Typeface.create(base, Typeface.BOLD)
    }

    private val playfairItalic: Typeface by lazy {
        val base = ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF
        Typeface.create(base, Typeface.ITALIC)
    }

    private val cormorantBold: Typeface by lazy {
        val base = ResourcesCompat.getFont(context, R.font.cormorant_garamond) ?: playfairBold
        Typeface.create(base, Typeface.BOLD)
    }

    private val oswaldBold: Typeface by lazy {
        val base = ResourcesCompat.getFont(context, R.font.oswald) ?: Typeface.SANS_SERIF
        Typeface.create(base, Typeface.BOLD)
    }

    private val caveatScript: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.caveat) ?: Typeface.SERIF
    }

    private val monoTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }

    /**
     * Renders background & typography layers for any of the 8 Poster Collection templates.
     * Returns true if [decorationStyle] is handled as a poster template.
     */
    fun drawPosterBackgroundAndTypography(
        canvas: Canvas,
        metrics: ResolvedPrintFrameMetrics,
        photoRects: List<RectF>,
        decorationStyle: FrameDecorationStyle,
        borderColor: Int,
        strokeColor: Int,
        inkColor: Int,
        editState: PhotoEditState
    ): Boolean {
        val totalW = metrics.totalWidthPx.toFloat()
        val totalH = metrics.totalHeightPx.toFloat()
        val firstPhoto = photoRects.firstOrNull() ?: RectF(
            metrics.sideBorderPx.toFloat(),
            metrics.topBorderPx.toFloat(),
            totalW - metrics.sideBorderPx,
            totalH - metrics.bottomBorderPx
        )
        val lastPhoto = photoRects.lastOrNull() ?: firstPhoto
        val sidePx = metrics.sideBorderPx.toFloat()
        val topH = firstPhoto.top.coerceAtLeast(1f)
        val bottomTop = lastPhoto.bottom
        val rawBottomH = (totalH - bottomTop).coerceAtLeast(1f)
        val frameDef = editState.frameCustomization.resolvedDefinition()
        val sigReserve = if (editState.signatureWatermark.enabled && !frameDef.hasBuiltInBrandMark) {
            (rawBottomH * 0.28f).coerceAtLeast(10f)
        } else {
            0f
        }
        val usableBottomH = (rawBottomH - sigReserve).coerceAtLeast(rawBottomH * 0.52f)

        when (decorationStyle) {
            FrameDecorationStyle.POSTER_MAGAZINE_COVER -> drawMagazineCover(
                canvas, totalW, totalH, sidePx, topH, bottomTop, usableBottomH, inkColor
            )
            FrameDecorationStyle.POSTER_FILM_STRIP -> drawFilmStrip(
                canvas, metrics, totalW, totalH, sidePx, topH, bottomTop, usableBottomH, borderColor, inkColor
            )
            FrameDecorationStyle.POSTER_POLAROID_STACK -> drawPolaroidStack(
                canvas, photoRects, totalW, totalH, bottomTop, usableBottomH, borderColor, inkColor
            )
            FrameDecorationStyle.POSTER_POSTCARD -> drawPostcard(
                canvas, totalW, totalH, sidePx, topH, bottomTop, usableBottomH, inkColor, editState.frameCustomization
            )
            FrameDecorationStyle.POSTER_ART_PRINT -> drawArtPrint(
                canvas, photoRects, totalW, totalH, sidePx, bottomTop, usableBottomH, strokeColor, inkColor, editState.frameCustomization
            )
            FrameDecorationStyle.POSTER_FILM_POSTER -> drawFilmPoster(
                canvas, totalW, totalH, sidePx, topH, bottomTop, usableBottomH, inkColor
            )
            FrameDecorationStyle.POSTER_SCRAPBOOK -> drawScrapbookBackground(
                canvas, photoRects, totalW, totalH, sidePx, topH, bottomTop, usableBottomH, inkColor
            )
            FrameDecorationStyle.POSTER_VINTAGE_CINEMA -> drawVintageCinema(
                canvas, totalW, totalH, sidePx, topH, bottomTop, usableBottomH, inkColor
            )
            else -> return false
        }
        return true
    }

    /**
     * Renders foreground accents that must layer ABOVE the user's photograph (e.g., Scrapbook
     * translucent diagonal masking tape corners) identically in both preview and high-res export.
     */
    fun drawPosterForegroundAccents(
        canvas: Canvas,
        metrics: ResolvedPrintFrameMetrics,
        photoRects: List<RectF>,
        decorationStyle: FrameDecorationStyle
    ) {
        if (decorationStyle != FrameDecorationStyle.POSTER_SCRAPBOOK) return
        val firstPhoto = photoRects.firstOrNull() ?: return
        val lastPhoto = photoRects.lastOrNull() ?: firstPhoto
        val tapeW = (min(firstPhoto.width(), firstPhoto.height()) * 0.30f).coerceAtLeast(18f)
        val tapeH = (tapeW * 0.27f).coerceAtLeast(6f)

        // Top-left diagonal translucent cream masking tape strip
        drawMaskingTapeStrip(
            canvas = canvas,
            centerX = firstPhoto.left + tapeW * 0.14f,
            centerY = firstPhoto.top + tapeH * 0.18f,
            width = tapeW,
            height = tapeH,
            angleDegrees = -38f
        )
        // Bottom-right diagonal translucent cream masking tape strip
        drawMaskingTapeStrip(
            canvas = canvas,
            centerX = lastPhoto.right - tapeW * 0.14f,
            centerY = lastPhoto.bottom - tapeH * 0.18f,
            width = tapeW,
            height = tapeH,
            angleDegrees = -36f
        )
    }

    // ============================================================================================
    // 1. MAGAZINE COVER (Fixed Editorial Text: RetroGrade Magazine, VOL. 01, ISSUE 07, On Film)
    // ============================================================================================
    private fun drawMagazineCover(
        canvas: Canvas,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        topH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        inkColor: Int
    ) {
        val accentCoral = 0xFFC85A3A.toInt()
        val innerW = (totalW - sidePx * 2f).coerceAtLeast(10f)
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            strokeWidth = max(1f, totalW * 0.0022f)
        }

        // Top editorial header bar: VOL. 01  •  ISSUE 07
        val metaTopY = topH * 0.22f
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = Color.argb(190, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            textSize = (topH * 0.105f).coerceIn(5.5f, 28f)
            letterSpacing = 0.14f
        }
        canvas.drawText("VOL. 01", sidePx, metaTopY, metaPaint)
        metaPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("ISSUE 07", totalW - sidePx, metaTopY, metaPaint)

        // Thin hairline rule under meta row
        val ruleY = topH * 0.28f
        canvas.drawLine(sidePx, ruleY, totalW - sidePx, ruleY, rulePaint)

        // Bold high-contrast serif masthead: "RetroGrade"
        val mastheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = playfairBold
            color = inkColor
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        fitSingleLineTextSize(
            paint = mastheadPaint,
            text = "RetroGrade",
            maxWidth = innerW * 0.94f,
            preferredSize = (topH * 0.44f).coerceAtLeast(8f),
            minSize = 6f
        )
        drawCenteredBaselineText(canvas, "RetroGrade", totalW / 2f, topH * 0.62f, mastheadPaint)

        // Accent spaced sub-masthead: "MAGAZINE"
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = oswaldBold
            color = accentCoral
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.34f
        }
        fitSingleLineTextSize(
            paint = subPaint,
            text = "MAGAZINE",
            maxWidth = innerW * 0.72f,
            preferredSize = (topH * 0.135f).coerceAtLeast(5.5f),
            minSize = 4.5f
        )
        drawCenteredBaselineText(canvas, "MAGAZINE", totalW / 2f, topH * 0.87f, subPaint)

        // Bottom cover footer (cleanly above signature reserve)
        val footerRuleY = bottomTop + usableBottomH * 0.18f
        canvas.drawLine(sidePx, footerRuleY, totalW - sidePx, footerRuleY, rulePaint)

        // Subtle editorial barcode on bottom-left
        val barH = (usableBottomH * 0.46f).coerceIn(8f, 44f)
        val barTop = bottomTop + usableBottomH * 0.32f
        val barPattern = intArrayOf(2, 1, 3, 1, 1, 2, 3, 1, 2, 1, 2)
        val unitW = max(1f, totalW * 0.0032f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkColor }
        var bx = sidePx
        barPattern.forEachIndexed { idx, units ->
            val w = units * unitW
            if (idx % 2 == 0) {
                canvas.drawRect(bx, barTop, bx + w, barTop + barH, barPaint)
            }
            bx += w + unitW * 0.55f
        }

        val coverLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = playfairItalic
            color = inkColor
            textAlign = Paint.Align.RIGHT
        }
        fitSingleLineTextSize(
            paint = coverLinePaint,
            text = "The Analog Issue  •  On Film",
            maxWidth = (totalW - sidePx - bx - totalW * 0.03f).coerceAtLeast(24f),
            preferredSize = (usableBottomH * 0.24f).coerceAtLeast(6f),
            minSize = 4.5f
        )
        drawCenteredBaselineText(
            canvas,
            "The Analog Issue  •  On Film",
            totalW - sidePx,
            bottomTop + usableBottomH * 0.56f,
            coverLinePaint
        )
    }

    // ============================================================================================
    // 2. FILM STRIP (Fixed 35mm Markings: RetroGrade Film Series, On Film, VOL. 01)
    // ============================================================================================
    private fun drawFilmStrip(
        canvas: Canvas,
        metrics: ResolvedPrintFrameMetrics,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        topH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        borderColor: Int,
        inkColor: Int
    ) {
        // Perforated 35mm sprocket rails on left & right
        val holeW = (sidePx * 0.46f).coerceAtLeast(4f)
        val holeH = (holeW * 1.44f).coerceAtLeast(5.5f)
        val holeCorner = holeW * 0.22f
        val pitch = holeH * 1.82f
        val leftX = (sidePx - holeW) * 0.48f
        val rightX = totalW - sidePx + (sidePx - holeW) * 0.52f

        val holeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (FrameCustomizationState.isDarkColor(borderColor)) {
                Color.argb(238, 244, 238, 228)
            } else {
                Color.argb(220, 22, 20, 18)
            }
        }
        val holeEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = max(1f, totalW * 0.002f)
        }

        var y = pitch * 0.42f
        while (y + holeH < totalH - pitch * 0.30f) {
            val lRect = RectF(leftX, y, leftX + holeW, y + holeH)
            val rRect = RectF(rightX, y, rightX + holeW, y + holeH)
            canvas.drawRoundRect(lRect, holeCorner, holeCorner, holeFill)
            canvas.drawRoundRect(lRect, holeCorner, holeCorner, holeEdge)
            canvas.drawRoundRect(rRect, holeCorner, holeCorner, holeFill)
            canvas.drawRoundRect(rRect, holeCorner, holeCorner, holeEdge)
            y += pitch
        }

        // Subtle inner celluloid frame hairlines
        val innerW = (totalW - sidePx * 2f).coerceAtLeast(10f)
        val amberInk = Color.argb(225, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
        val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = amberInk
            letterSpacing = 0.14f
        }
        fitSingleLineTextSize(
            paint = topPaint,
            text = "▸ RETROGRADE FILM SERIES",
            maxWidth = innerW * 0.72f,
            preferredSize = (topH * 0.20f).coerceAtLeast(5.5f),
            minSize = 4.5f
        )
        drawCenteredBaselineText(canvas, "▸ RETROGRADE FILM SERIES", sidePx, topH * 0.42f, topPaint)

        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = Color.argb(185, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.12f
            textSize = topPaint.textSize * 0.92f
        }
        drawCenteredBaselineText(canvas, "35MM • 24A", totalW - sidePx, topH * 0.42f, codePaint)

        // Subtle orange frame marker tick row directly above photo
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            strokeWidth = max(1f, totalW * 0.002f)
        }
        canvas.drawLine(sidePx, topH * 0.74f, totalW - sidePx, topH * 0.74f, tickPaint)

        // Bottom celluloid edge stock label
        val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = amberInk
            letterSpacing = 0.16f
        }
        fitSingleLineTextSize(
            paint = bottomPaint,
            text = "ON FILM  •  VOL. 01",
            maxWidth = innerW * 0.68f,
            preferredSize = (usableBottomH * 0.20f).coerceAtLeast(5.5f),
            minSize = 4.5f
        )
        drawCenteredBaselineText(canvas, "ON FILM  •  VOL. 01", sidePx, bottomTop + usableBottomH * 0.48f, bottomPaint)

        val isoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = Color.argb(175, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            textAlign = Paint.Align.RIGHT
            textSize = bottomPaint.textSize * 0.92f
            letterSpacing = 0.12f
        }
        drawCenteredBaselineText(canvas, "ISO 400", totalW - sidePx, bottomTop + usableBottomH * 0.48f, isoPaint)
    }

    // ============================================================================================
    // 3. POLAROID STACK (Layered Angled Under-Prints + Foreground Polaroid + Fixed "Memories")
    // ============================================================================================
    private fun drawPolaroidStack(
        canvas: Canvas,
        photoRects: List<RectF>,
        totalW: Float,
        totalH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        borderColor: Int,
        inkColor: Int
    ) {
        val first = photoRects.firstOrNull() ?: return
        val last = photoRects.lastOrNull() ?: first
        val photoUnion = RectF(first.left, first.top, last.right, last.bottom)

        val cardSide = max(8f, (totalW - photoUnion.width()) * 0.24f)
        val cardTop = max(8f, photoUnion.top * 0.42f)
        val cardBottom = max(14f, usableBottomH * 0.88f)
        val frontCard = RectF(
            photoUnion.left - cardSide,
            photoUnion.top - cardTop,
            photoUnion.right + cardSide,
            min(totalH - 6f, photoUnion.bottom + cardBottom)
        )
        val corner = max(2f, totalW * 0.008f)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 36, 26, 16)
        }
        val underCardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 128, 112, 92)
            style = Paint.Style.STROKE
            strokeWidth = max(1f, totalW * 0.002f)
        }

        // Back-most tilted Polaroid print (-6.5 deg)
        canvas.withRotation(-6.5f, frontCard.centerX(), frontCard.centerY()) {
            val offsetShadow = RectF(frontCard.left + 4f, frontCard.top + 5f, frontCard.right + 4f, frontCard.bottom + 5f)
            drawRoundRect(offsetShadow, corner, corner, shadowPaint)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5DAC4.toInt() }
            drawRoundRect(frontCard, corner, corner, fill)
            drawRoundRect(frontCard, corner, corner, underCardStroke)
            val innerHint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4B433B.toInt() }
            drawRect(photoUnion, innerHint)
        }

        // Middle tilted Polaroid print (+4.6 deg)
        canvas.withRotation(4.6f, frontCard.centerX(), frontCard.centerY()) {
            val offsetShadow = RectF(frontCard.left + 3f, frontCard.top + 5f, frontCard.right + 3f, frontCard.bottom + 5f)
            drawRoundRect(offsetShadow, corner, corner, shadowPaint)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2EAD9.toInt() }
            drawRoundRect(frontCard, corner, corner, fill)
            drawRoundRect(frontCard, corner, corner, underCardStroke)
            val innerHint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3E3832.toInt() }
            drawRect(photoUnion, innerHint)
        }

        // Foreground crisp Polaroid card cast shadow + clean ivory stock
        val frontShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(58, 28, 22, 16)
        }
        canvas.drawRoundRect(
            RectF(frontCard.left + 3f, frontCard.top + 6f, frontCard.right + 5f, frontCard.bottom + 7f),
            corner,
            corner,
            frontShadow
        )
        val frontPaper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFCFBF8.toInt() }
        canvas.drawRoundRect(frontCard, corner, corner, frontPaper)
        canvas.drawRoundRect(frontCard, corner, corner, underCardStroke)

        // Fixed handwritten "Memories" inside the foreground Polaroid chin
        val chinH = (frontCard.bottom - photoUnion.bottom).coerceAtLeast(10f)
        val memPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = caveatScript
            color = if (FrameCustomizationState.isDarkColor(borderColor)) 0xFF2D2721.toInt() else inkColor
            textAlign = Paint.Align.CENTER
        }
        fitSingleLineTextSize(
            paint = memPaint,
            text = "Memories",
            maxWidth = photoUnion.width() * 0.72f,
            preferredSize = (chinH * 0.56f).coerceAtLeast(8f),
            minSize = 6f
        )
        drawCenteredBaselineText(canvas, "Memories", frontCard.centerX(), photoUnion.bottom + chinH * 0.54f, memPaint)

        // Subtle fixed edition micro-stamp at bottom-left of foreground Polaroid
        val volPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = Color.argb(120, 45, 39, 33)
            textSize = (chinH * 0.17f).coerceIn(4.5f, 16f)
            letterSpacing = 0.14f
        }
        canvas.drawText("VOL. 01", photoUnion.left, frontCard.bottom - chinH * 0.16f, volPaint)
    }

    // ============================================================================================
    // 4. POSTCARD (EDITABLE Destination in "Greetings from {Place}" + EDITABLE Stamp Country)
    // ============================================================================================
    private fun drawPostcard(
        canvas: Canvas,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        topH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        inkColor: Int,
        frameCustomization: FrameCustomizationState
    ) {
        val postcardDef = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_POSTCARD_ID)
        val placeSlot = postcardDef.editableTextSlots.firstOrNull {
            it.id == PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY
        }
        val stampSlot = postcardDef.editableTextSlots.firstOrNull {
            it.id == PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY
        }

        val destinationText = (placeSlot?.let { frameCustomization.resolvedEditableText(it) } ?: "Italy").trim()
        val stampCountryText = (stampSlot?.let { frameCustomization.resolvedEditableText(it) } ?: "ITALY").trim()

        val airmailRed = 0xFFC85A3A.toInt()
        val airmailBlue = 0xFF47647E.toInt()
        val innerW = (totalW - sidePx * 2f).coerceAtLeast(10f)

        // 1. Subtle vintage postcard inset perimeter rule
        val inset = max(4f, sidePx * 0.28f)
        val frameRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            style = Paint.Style.STROKE
            strokeWidth = max(1f, totalW * 0.0022f)
        }
        canvas.drawRect(inset, inset, totalW - inset, totalH - inset, frameRulePaint)

        // 2. Classic vintage airmail diagonal red & navy corner stripe bar along top border
        val stripeH = (topH * 0.16f).coerceIn(3f, 14f)
        val stripeTop = inset + max(2f, topH * 0.06f)
        val stripeW = (stripeH * 1.65f).coerceAtLeast(6f)
        val stripeGap = stripeW * 0.65f
        val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(195, Color.red(airmailRed), Color.green(airmailRed), Color.blue(airmailRed)) }
        val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, Color.red(airmailBlue), Color.green(airmailBlue), Color.blue(airmailBlue)) }
        var sx = sidePx
        var stripeIndex = 0
        while (sx + stripeW < totalW - sidePx) {
            val slant = stripeH * 0.65f
            val p = Path().apply {
                moveTo(sx + slant, stripeTop)
                lineTo(sx + stripeW + slant, stripeTop)
                lineTo(sx + stripeW, stripeTop + stripeH)
                lineTo(sx, stripeTop + stripeH)
                close()
            }
            canvas.drawPath(p, if (stripeIndex % 2 == 0) redPaint else bluePaint)
            sx += stripeW + stripeGap
            stripeIndex++
        }

        // 3. Fixed Postcard header label: "POST CARD" & "AIR MAIL"
        val headerY = topH * 0.68f
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = playfairBold
            color = inkColor
            letterSpacing = 0.22f
        }
        fitSingleLineTextSize(
            paint = headerPaint,
            text = "POST CARD",
            maxWidth = innerW * 0.56f,
            preferredSize = (topH * 0.26f).coerceAtLeast(6f),
            minSize = 5f
        )
        drawCenteredBaselineText(canvas, "POST CARD", sidePx, headerY, headerPaint)

        val airMailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = airmailBlue
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.16f
            textSize = (topH * 0.15f).coerceIn(4.5f, 18f)
        }
        drawCenteredBaselineText(canvas, "AIR MAIL", totalW - sidePx, headerY, airMailPaint)

        // 4. Bottom Postcard Layout (above signature reserve):
        //    Right: Perforated Vintage Postage Stamp with EDITABLE country text + wavy postmark lines
        //    Left:  "Greetings from {destinationText}" in classic vintage serif/script + postcard correspondence rules
        val stampH = (usableBottomH * 0.78f).coerceIn(22f, innerW * 0.30f)
        val stampW = (stampH * 0.84f).coerceIn(18f, innerW * 0.27f)
        val stampRight = totalW - sidePx
        val stampLeft = stampRight - stampW
        val stampTop = bottomTop + (usableBottomH - stampH) * 0.44f
        val stampRect = RectF(stampLeft, stampTop, stampRight, stampTop + stampH)

        drawVintagePostageStamp(
            canvas = canvas,
            rect = stampRect,
            countryText = stampCountryText,
            inkColor = inkColor,
            accentColor = airmailRed,
            secondaryColor = airmailBlue
        )

        // Wavy cancellation postmark lines extending left from the postage stamp
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(82, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            style = Paint.Style.STROKE
            strokeWidth = max(1f, totalW * 0.0018f)
        }
        val waveStartX = stampRect.left - stampW * 0.62f
        val waveEndX = stampRect.left + stampW * 0.18f
        if (waveStartX > sidePx + innerW * 0.28f) {
            for (lineIdx in 0..2) {
                val baseY = stampRect.top + stampH * (0.24f + lineIdx * 0.16f)
                val wavePath = Path().apply {
                    moveTo(waveStartX, baseY)
                    val segs = 4
                    val step = (waveEndX - waveStartX) / segs
                    for (s in 0 until segs) {
                        val x1 = waveStartX + s * step + step * 0.5f
                        val x2 = waveStartX + (s + 1) * step
                        val amp = if (s % 2 == 0) -stampH * 0.055f else stampH * 0.055f
                        quadTo(x1, baseY + amp, x2, baseY)
                    }
                }
                canvas.drawPath(wavePath, wavePaint)
            }
        }

        // Editable "Greetings from {destination}" line on the left side — guaranteed never to clip or hit stamp!
        val greetingMaxW = (stampRect.left - sidePx - totalW * 0.035f).coerceAtLeast(36f)
        val fullGreeting = if (destinationText.isEmpty()) "Greetings from" else "Greetings from $destinationText"

        val greetingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = playfairItalic
            color = inkColor
            textAlign = Paint.Align.LEFT
            letterSpacing = 0.02f
        }
        fitSingleLineTextSize(
            paint = greetingPaint,
            text = fullGreeting,
            maxWidth = greetingMaxW,
            preferredSize = (usableBottomH * 0.29f).coerceAtLeast(7f),
            minSize = 5.5f
        )

        val greetingCenterY = bottomTop + usableBottomH * 0.42f
        val safeGreeting = ellipsizeToWidth(fullGreeting, greetingPaint, greetingMaxW)
        drawCenteredBaselineText(canvas, safeGreeting, sidePx, greetingCenterY, greetingPaint)

        // Two subtle vintage postcard address/correspondence rules beneath the greeting line
        val ruleLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(68, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            strokeWidth = max(1f, totalW * 0.0018f)
        }
        val rule1Y = bottomTop + usableBottomH * 0.68f
        val rule2Y = bottomTop + usableBottomH * 0.84f
        canvas.drawLine(sidePx, rule1Y, sidePx + greetingMaxW * 0.92f, rule1Y, ruleLightPaint)
        canvas.drawLine(sidePx, rule2Y, sidePx + greetingMaxW * 0.72f, rule2Y, ruleLightPaint)
    }

    private fun drawVintagePostageStamp(
        canvas: Canvas,
        rect: RectF,
        countryText: String,
        inkColor: Int,
        accentColor: Int,
        secondaryColor: Int
    ) {
        // Warm cream perforated stamp paper body
        val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFCF7EB.toInt() }
        canvas.drawRect(rect, paperPaint)

        // Subtle scallop/perforation border ticks around outer perimeter of stamp
        val perfStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            style = Paint.Style.STROKE
            strokeWidth = max(1f, rect.width() * 0.025f)
        }
        canvas.drawRect(rect, perfStroke)

        val innerPad = max(2.5f, rect.width() * 0.09f)
        val innerRect = RectF(
            rect.left + innerPad,
            rect.top + innerPad,
            rect.right - innerPad,
            rect.bottom - innerPad
        )
        val accentBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = max(1f, rect.width() * 0.032f)
        }
        canvas.drawRect(innerRect, accentBorder)

        // Top micro-label "POSTAGE"
        val microPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = secondaryColor
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.12f
        }
        fitSingleLineTextSize(
            paint = microPaint,
            text = "POSTAGE",
            maxWidth = innerRect.width() * 0.88f,
            preferredSize = (innerRect.height() * 0.15f).coerceAtLeast(4f),
            minSize = 3.5f
        )
        drawCenteredBaselineText(
            canvas,
            "POSTAGE",
            innerRect.centerX(),
            innerRect.top + innerRect.height() * 0.18f,
            microPaint
        )

        // Miniature scenic sun & horizon medallion inside stamp center
        val emblemCenterY = innerRect.top + innerRect.height() * 0.47f
        val sunRadius = (min(innerRect.width(), innerRect.height()) * 0.15f).coerceAtLeast(2.5f)
        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        }
        canvas.drawCircle(innerRect.centerX(), emblemCenterY - sunRadius * 0.2f, sunRadius, sunPaint)
        val hillPath = Path().apply {
            val baseY = emblemCenterY + sunRadius * 0.95f
            moveTo(innerRect.left + innerRect.width() * 0.16f, baseY)
            lineTo(innerRect.centerX() - sunRadius * 0.5f, emblemCenterY + sunRadius * 0.1f)
            lineTo(innerRect.centerX() + sunRadius * 0.2f, baseY)
            lineTo(innerRect.centerX() + sunRadius * 0.9f, emblemCenterY + sunRadius * 0.25f)
            lineTo(innerRect.right - innerRect.width() * 0.16f, baseY)
            close()
        }
        val hillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(155, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor))
        }
        canvas.drawPath(hillPath, hillPaint)

        // EDITABLE Stamp Country / Place Text (auto-scaled strictly inside stamp inner bounds!)
        if (countryText.isNotEmpty()) {
            val stampTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = oswaldBold
                color = inkColor
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.08f
            }
            val maxStampTextW = (innerRect.width() * 0.88f).coerceAtLeast(10f)
            fitSingleLineTextSize(
                paint = stampTextPaint,
                text = countryText,
                maxWidth = maxStampTextW,
                preferredSize = (innerRect.height() * 0.22f).coerceAtLeast(4.5f),
                minSize = 3.8f
            )
            val safeStampText = ellipsizeToWidth(countryText, stampTextPaint, maxStampTextW)
            drawCenteredBaselineText(
                canvas,
                safeStampText,
                innerRect.centerX(),
                innerRect.bottom - innerRect.height() * 0.18f,
                stampTextPaint
            )
        }
    }

    // ============================================================================================
    // 5. ART PRINT (EDITABLE Gallery Serif Title Replacing "ITALIAN SUMMER" + Fixed Archival Sub)
    // ============================================================================================
    private fun drawArtPrint(
        canvas: Canvas,
        photoRects: List<RectF>,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        bottomTop: Float,
        usableBottomH: Float,
        strokeColor: Int,
        inkColor: Int,
        frameCustomization: FrameCustomizationState
    ) {
        val artDef = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_ART_PRINT_ID)
        val titleSlot = artDef.editableTextSlots.firstOrNull {
            it.id == PrintFrameRegistry.ART_PRINT_TITLE_KEY
        }
        val titleText = (titleSlot?.let { frameCustomization.resolvedEditableText(it) } ?: "ITALIAN SUMMER").trim()
        val innerW = (totalW - sidePx * 2f).coerceAtLeast(10f)

        // Subtle archival museum mat double-bevel around photo window(s)
        val matInset = max(4f, sidePx * 0.28f)
        val matRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, Color.red(strokeColor), Color.green(strokeColor), Color.blue(strokeColor))
            style = Paint.Style.STROKE
            strokeWidth = max(1f, totalW * 0.0020f)
        }
        canvas.drawRect(matInset, matInset, totalW - matInset, totalH - matInset, matRule)

        val bevelPad = max(4f, sidePx * 0.16f)
        val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            style = Paint.Style.STROKE
            strokeWidth = max(1f, totalW * 0.0018f)
        }
        photoRects.forEach { rect ->
            canvas.drawRect(
                rect.left - bevelPad,
                rect.top - bevelPad,
                rect.right + bevelPad,
                rect.bottom + bevelPad,
                bevelPaint
            )
        }

        // Editable Museum Exhibition Serif Headline (auto-scaled, up to 2 centered lines if long)
        if (titleText.isNotEmpty()) {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = cormorantBold
                color = inkColor
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.12f
            }
            val maxTitleW = innerW * 0.92f
            val preferredSize = (usableBottomH * 0.33f).coerceAtLeast(8f)
            val lines = layoutBalancedLines(
                text = titleText,
                paint = titlePaint,
                maxWidth = maxTitleW,
                preferredSize = preferredSize,
                minSize = 6f,
                maxLines = 2
            )
            if (lines.size == 1) {
                drawCenteredBaselineText(
                    canvas,
                    lines[0],
                    totalW / 2f,
                    bottomTop + usableBottomH * 0.42f,
                    titlePaint
                )
            } else {
                val lineSpacing = titlePaint.textSize * 1.12f
                val centerY = bottomTop + usableBottomH * 0.40f
                drawCenteredBaselineText(canvas, lines[0], totalW / 2f, centerY - lineSpacing * 0.48f, titlePaint)
                drawCenteredBaselineText(canvas, lines[1], totalW / 2f, centerY + lineSpacing * 0.52f, titlePaint)
            }
        }

        // Short delicate museum divider + fixed archival edition sub-line ("RETROGRADE  •  ON FILM")
        val dividerW = innerW * 0.22f
        val dividerY = bottomTop + usableBottomH * 0.68f
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            strokeWidth = max(1f, totalW * 0.0018f)
        }
        canvas.drawLine(totalW / 2f - dividerW / 2f, dividerY, totalW / 2f + dividerW / 2f, dividerY, dividerPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = Color.argb(150, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.22f
        }
        fitSingleLineTextSize(
            paint = subPaint,
            text = "RETROGRADE  •  ON FILM",
            maxWidth = innerW * 0.86f,
            preferredSize = (usableBottomH * 0.13f).coerceAtLeast(4.5f),
            minSize = 4f
        )
        drawCenteredBaselineText(canvas, "RETROGRADE  •  ON FILM", totalW / 2f, bottomTop + usableBottomH * 0.85f, subPaint)
    }

    // ============================================================================================
    // 6. FILM POSTER (Fixed Indie Cinema Billing: RetroGrade Film Series, On Film, VOL. 01)
    // ============================================================================================
    private fun drawFilmPoster(
        canvas: Canvas,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        topH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        inkColor: Int
    ) {
        val innerW = (totalW - sidePx * 2f).coerceAtLeast(10f)
        val cinemaAccent = 0xFFB8472F.toInt()

        // Warm subtle vintage poster perimeter vignette
        val edgeGrad = RadialGradient(
            totalW / 2f, totalH / 2f, max(totalW, totalH) * 0.72f,
            intArrayOf(Color.TRANSPARENT, Color.argb(26, 130, 102, 68)),
            floatArrayOf(0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, totalW, totalH, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = edgeGrad })

        // Top cinema header: "RETROGRADE FILM SERIES"
        val topTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = oswaldBold
            color = inkColor
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.18f
        }
        fitSingleLineTextSize(
            paint = topTitlePaint,
            text = "RETROGRADE FILM SERIES",
            maxWidth = innerW * 0.94f,
            preferredSize = (topH * 0.32f).coerceAtLeast(7f),
            minSize = 5f
        )
        drawCenteredBaselineText(canvas, "RETROGRADE FILM SERIES", totalW / 2f, topH * 0.44f, topTitlePaint)

        val topSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = cinemaAccent
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.24f
            textSize = (topH * 0.135f).coerceIn(4.5f, 18f)
        }
        drawCenteredBaselineText(canvas, "VOL. 01   •   ISSUE 07", totalW / 2f, topH * 0.76f, topSubPaint)

        // Bottom theatrical billing block (cleanly above signature)
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = oswaldBold
            color = cinemaAccent
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.26f
        }
        fitSingleLineTextSize(
            paint = headlinePaint,
            text = "ON FILM",
            maxWidth = innerW * 0.70f,
            preferredSize = (usableBottomH * 0.30f).coerceAtLeast(7f),
            minSize = 5f
        )
        val onFilmY = bottomTop + usableBottomH * 0.32f
        drawCenteredBaselineText(canvas, "ON FILM", totalW / 2f, onFilmY, headlinePaint)

        // Flanking cinema rules beside "ON FILM"
        val headlineW = headlinePaint.measureText("ON FILM")
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            strokeWidth = max(1f, totalW * 0.0022f)
        }
        val gap = totalW * 0.03f
        val leftRuleEnd = (totalW / 2f - headlineW / 2f - gap).coerceAtLeast(sidePx)
        val rightRuleStart = (totalW / 2f + headlineW / 2f + gap).coerceAtMost(totalW - sidePx)
        if (leftRuleEnd > sidePx + 4f) canvas.drawLine(sidePx, onFilmY, leftRuleEnd, onFilmY, rulePaint)
        if (rightRuleStart < totalW - sidePx - 4f) canvas.drawLine(rightRuleStart, onFilmY, totalW - sidePx, onFilmY, rulePaint)

        // Classic condensed film billing block lines
        val billingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = oswaldBold
            color = Color.argb(165, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.10f
        }
        val line1 = "A RETROGRADE ORIGINAL  •  ANALOG PHOTOGRAPHY"
        val line2 = "MEMORIES CAPTURED ON 35MM FILM  •  ARCHIVAL EDITION"
        fitSingleLineTextSize(
            paint = billingPaint,
            text = line2,
            maxWidth = innerW * 0.94f,
            preferredSize = (usableBottomH * 0.13f).coerceAtLeast(4.2f),
            minSize = 3.8f
        )
        drawCenteredBaselineText(canvas, line1, totalW / 2f, bottomTop + usableBottomH * 0.62f, billingPaint)
        drawCenteredBaselineText(canvas, line2, totalW / 2f, bottomTop + usableBottomH * 0.80f, billingPaint)
    }

    // ============================================================================================
    // 7. SCRAPBOOK (Journal Lines, Soft Photo Mat, Fixed "Travel Diary" + Foreground Tape)
    // ============================================================================================
    private fun drawScrapbookBackground(
        canvas: Canvas,
        photoRects: List<RectF>,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        topH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        inkColor: Int
    ) {
        // Faint notebook horizontal ruled lines across journal page
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 110, 88, 62)
            strokeWidth = max(1f, totalW * 0.0016f)
        }
        val step = (totalH / 18f).coerceAtLeast(12f)
        var ly = step
        while (ly < totalH - step * 0.5f) {
            canvas.drawLine(sidePx * 0.35f, ly, totalW - sidePx * 0.35f, ly, linePaint)
            ly += step
        }

        // Crisp white paper photo backing & soft cast shadow behind each photo rect
        val pad = max(4f, sidePx * 0.15f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 42, 30, 18) }
        val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFCFBF8.toInt() }
        photoRects.forEach { rect ->
            canvas.drawRect(
                rect.left - pad + 3f,
                rect.top - pad + 4f,
                rect.right + pad + 4f,
                rect.bottom + pad + 5f,
                shadowPaint
            )
            canvas.drawRect(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad, paperPaint)
        }

        // Fixed handwritten "Travel Diary" at top-left
        val diaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = caveatScript
            color = inkColor
            textAlign = Paint.Align.LEFT
        }
        fitSingleLineTextSize(
            paint = diaryPaint,
            text = "Travel Diary",
            maxWidth = (totalW - sidePx * 2f) * 0.65f,
            preferredSize = (topH * 0.48f).coerceAtLeast(8f),
            minSize = 6f
        )
        drawCenteredBaselineText(canvas, "Travel Diary", sidePx, topH * 0.48f, diaryPaint)

        // Subtle vintage ink star/compass doodle on top-right
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = Color.argb(150, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
            textAlign = Paint.Align.RIGHT
            textSize = (topH * 0.17f).coerceIn(5f, 18f)
            letterSpacing = 0.16f
        }
        drawCenteredBaselineText(canvas, "✦  VOL. 01", totalW - sidePx, topH * 0.48f, accentPaint)

        // Fixed bottom handwritten journal note: "Memories  •  On Film"
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = caveatScript
            color = inkColor
            textAlign = Paint.Align.LEFT
        }
        fitSingleLineTextSize(
            paint = notePaint,
            text = "Memories  •  On Film",
            maxWidth = (totalW - sidePx * 2f) * 0.78f,
            preferredSize = (usableBottomH * 0.42f).coerceAtLeast(7f),
            minSize = 5.5f
        )
        drawCenteredBaselineText(canvas, "Memories  •  On Film", sidePx, bottomTop + usableBottomH * 0.56f, notePaint)
    }

    private fun drawMaskingTapeStrip(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        width: Float,
        height: Float,
        angleDegrees: Float
    ) {
        canvas.withRotation(angleDegrees, centerX, centerY) {
            val halfW = width / 2f
            val halfH = height / 2f
            val rect = RectF(centerX - halfW, centerY - halfH, centerX + halfW, centerY + halfH)

            // Soft translucent kraft-ivory tape shadow
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(36, 30, 22, 12) }
            drawRect(rect.left + 1.5f, rect.top + 2f, rect.right + 1.5f, rect.bottom + 2f, shadow)

            // Semi-translucent warm cream masking tape body
            val tapeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(192, 241, 229, 198) }
            drawRect(rect, tapeFill)

            // Subtle translucent paper highlight across center
            val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 255, 255, 255) }
            drawRect(rect.left, rect.top + height * 0.22f, rect.right, rect.top + height * 0.52f, sheen)

            // Delicate tape edge outline
            val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(72, 168, 146, 112)
                style = Paint.Style.STROKE
                strokeWidth = max(0.8f, height * 0.045f)
            }
            drawRect(rect, edge)
        }
    }

    // ============================================================================================
    // 8. VINTAGE CINEMA (Darkroom Velvet & Antique Gold Art-Deco Marquee, Fixed Cinema Text)
    // ============================================================================================
    private fun drawVintageCinema(
        canvas: Canvas,
        totalW: Float,
        totalH: Float,
        sidePx: Float,
        topH: Float,
        bottomTop: Float,
        usableBottomH: Float,
        inkColor: Int
    ) {
        val innerW = (totalW - sidePx * 2f).coerceAtLeast(10f)
        val goldBright = inkColor
        val goldSubtle = Color.argb(145, Color.red(goldBright), Color.green(goldBright), Color.blue(goldBright))

        // Art-deco double gold border with corner ornaments
        val outerInset = max(4f, sidePx * 0.26f)
        val innerInset = outerInset + max(3f, sidePx * 0.14f)
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldBright
            style = Paint.Style.STROKE
            strokeWidth = max(1.3f, totalW * 0.0028f)
        }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldSubtle
            style = Paint.Style.STROKE
            strokeWidth = max(0.9f, totalW * 0.0016f)
        }
        canvas.drawRect(outerInset, outerInset, totalW - outerInset, totalH - outerInset, outerPaint)
        canvas.drawRect(innerInset, innerInset, totalW - innerInset, totalH - innerInset, innerPaint)

        // Deco corner square diamonds
        val cornerSize = (innerInset - outerInset) * 1.35f
        val cornerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = goldBright }
        val corners = listOf(
            outerInset to outerInset,
            (totalW - outerInset - cornerSize) to outerInset,
            outerInset to (totalH - outerInset - cornerSize),
            (totalW - outerInset - cornerSize) to (totalH - outerInset - cornerSize)
        )
        corners.forEach { (cx, cy) ->
            canvas.drawRect(cx, cy, cx + cornerSize, cy + cornerSize, cornerFill)
        }

        // Top marquee: "★  RETROGRADE  ★" + "ON FILM"
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = playfairBold
            color = goldBright
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.14f
        }
        fitSingleLineTextSize(
            paint = brandPaint,
            text = "★  RETROGRADE  ★",
            maxWidth = innerW * 0.90f,
            preferredSize = (topH * 0.28f).coerceAtLeast(6.5f),
            minSize = 5f
        )
        drawCenteredBaselineText(canvas, "★  RETROGRADE  ★", totalW / 2f, topH * 0.44f, brandPaint)

        val onFilmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = oswaldBold
            color = goldSubtle
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.28f
            textSize = (topH * 0.15f).coerceIn(4.5f, 18f)
        }
        drawCenteredBaselineText(canvas, "ON FILM", totalW / 2f, topH * 0.75f, onFilmPaint)

        // Bottom marquee placard: "RETROGRADE FILM SERIES" + "VOL. 01  •  ISSUE 07"
        val footerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = oswaldBold
            color = goldBright
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.18f
        }
        fitSingleLineTextSize(
            paint = footerTitlePaint,
            text = "RETROGRADE FILM SERIES",
            maxWidth = innerW * 0.90f,
            preferredSize = (usableBottomH * 0.26f).coerceAtLeast(6f),
            minSize = 4.5f
        )
        drawCenteredBaselineText(
            canvas,
            "RETROGRADE FILM SERIES",
            totalW / 2f,
            bottomTop + usableBottomH * 0.40f,
            footerTitlePaint
        )

        val footerMetaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoTypeface
            color = goldSubtle
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.20f
            textSize = (usableBottomH * 0.14f).coerceIn(4.2f, 16f)
        }
        drawCenteredBaselineText(
            canvas,
            "VOL. 01   •   ISSUE 07",
            totalW / 2f,
            bottomTop + usableBottomH * 0.72f,
            footerMetaPaint
        )
    }

    // ============================================================================================
    // Typography Auto-Scaling & Clipping Prevention Utilities (Unicode Safe)
    // ============================================================================================
    private fun fitSingleLineTextSize(
        paint: Paint,
        text: String,
        maxWidth: Float,
        preferredSize: Float,
        minSize: Float
    ) {
        val safeMin = min(minSize, preferredSize).coerceAtLeast(3.5f)
        var size = preferredSize.coerceAtLeast(safeMin)
        paint.textSize = size
        if (text.isEmpty() || maxWidth <= 1f) return
        val measured = paint.measureText(text)
        if (measured > maxWidth && measured > 0f) {
            size = (size * (maxWidth / measured)).coerceAtLeast(safeMin)
            paint.textSize = size
            while (paint.measureText(text) > maxWidth && paint.textSize > safeMin) {
                paint.textSize = (paint.textSize - 0.5f).coerceAtLeast(safeMin)
            }
        }
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + ellipsis
    }

    private fun layoutBalancedLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        preferredSize: Float,
        minSize: Float,
        maxLines: Int
    ): List<String> {
        val safeMin = min(minSize, preferredSize).coerceAtLeast(4f)
        paint.textSize = preferredSize.coerceAtLeast(safeMin)
        if (paint.measureText(text) <= maxWidth || maxLines <= 1) {
            fitSingleLineTextSize(paint, text, maxWidth, preferredSize, safeMin)
            return listOf(ellipsizeToWidth(text, paint, maxWidth))
        }

        // First try scaling single line down to 68% of preferred size before wrapping
        val singleLineFloor = max(safeMin, preferredSize * 0.68f)
        paint.textSize = singleLineFloor
        if (paint.measureText(text) <= maxWidth) {
            fitSingleLineTextSize(paint, text, maxWidth, preferredSize, singleLineFloor)
            return listOf(text)
        }

        // Split cleanly near midpoint on word boundary into 2 balanced lines
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size >= 2) {
            var bestSplit = 1
            var bestDiff = Int.MAX_VALUE
            for (i in 1 until words.size) {
                val leftLen = words.subList(0, i).joinToString(" ").length
                val rightLen = words.subList(i, words.size).joinToString(" ").length
                val diff = kotlin.math.abs(leftLen - rightLen)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestSplit = i
                }
            }
            val line1 = words.subList(0, bestSplit).joinToString(" ")
            val line2 = words.subList(bestSplit, words.size).joinToString(" ")
            val longer = if (line1.length >= line2.length) line1 else line2
            fitSingleLineTextSize(paint, longer, maxWidth, preferredSize * 0.78f, safeMin)
            return listOf(
                ellipsizeToWidth(line1, paint, maxWidth),
                ellipsizeToWidth(line2, paint, maxWidth)
            )
        }

        // Single unbroken word (e.g., long Unicode word): scale smoothly down to safeMin
        fitSingleLineTextSize(paint, text, maxWidth, preferredSize, safeMin)
        return listOf(ellipsizeToWidth(text, paint, maxWidth))
    }

    private fun drawCenteredBaselineText(
        canvas: Canvas,
        text: String,
        x: Float,
        centerY: Float,
        paint: Paint
    ) {
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val baseline = if (bounds.height() > 0) {
            centerY - bounds.exactCenterY()
        } else {
            val fm = paint.fontMetrics
            centerY - (fm.ascent + fm.descent) / 2f
        }
        canvas.drawText(text, x, baseline, paint)
    }
}
