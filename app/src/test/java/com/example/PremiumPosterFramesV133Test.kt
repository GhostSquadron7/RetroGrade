package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.frame.FrameCustomizationState
import com.example.frame.FrameDecorationStyle
import com.example.frame.FrameThumbnailCache
import com.example.frame.PrintFrameCategory
import com.example.frame.PrintFrameRegistry
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignatureWatermarkConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Dedicated regression verification for RetroGrade v1.3.3 Premium Poster Templates:
 * - Magazine Cover (Reference Image 1): full-bleed vertical editorial composition,
 *   dark readability scrim, "RetroGrade Magazine" serif masthead, "VOL. 01 / ISSUE 07",
 *   "Travel / Style / Culture", bottom-right white EAN-13 barcode, rounded corners,
 *   fixed editorial text, and non-duplicated branding.
 * - Film Poster (Reference Image 2): deep matte-black background (#0E0E0B), organic
 *   left-edge orange/red/gold analog light leak tapering down the left edge, centered
 *   photo with balanced margins, bundled handwritten Alex Brush "Memories" + curved
 *   underline flourish, and optional centered RetroGrade logo + wordmark controlled
 *   strictly via Edit -> Signature without a second bottom-right watermark.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PremiumPosterFramesV133Test {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun solidBitmap(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }

    private fun countPixelDiffsInRegion(
        a: Bitmap,
        b: Bitmap,
        left: Int = 0,
        top: Int = 0,
        right: Int = a.width,
        bottom: Int = a.height
    ): Int {
        var diffs = 0
        for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(a.height)) {
            for (x in left.coerceAtLeast(0) until right.coerceAtMost(a.width)) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diffs++
            }
        }
        return diffs
    }

    private fun countBrightPixels(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        lumaThreshold: Int = 185
    ): Int {
        var count = 0
        for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(bitmap.height)) {
            for (x in left.coerceAtLeast(0) until right.coerceAtMost(bitmap.width)) {
                val c = bitmap.getPixel(x, y)
                val luma = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                if (luma >= lumaThreshold) count++
            }
        }
        return count
    }

    @Test
    fun localBundledTypographyResourcesLoadWithoutNetwork() {
        assertNotNull("Alex Brush handwritten font must be bundled locally", ResourcesCompat.getFont(app, R.font.alex_brush))
        assertNotNull("Playfair Display serif font must be bundled locally", ResourcesCompat.getFont(app, R.font.playfair_display))
        assertNotNull("Plus Jakarta Sans font must be bundled locally", ResourcesCompat.getFont(app, R.font.plus_jakarta_sans))
        assertNotNull("JetBrains Mono font must be bundled locally", ResourcesCompat.getFont(app, R.font.jetbrains_mono))
    }

    @Test
    fun magazineCoverMatchesReferenceLayoutFullBleedScrimTypographyBarcodeAndNoDuplicates() = runBlocking {
        val posters = PrintFrameRegistry.framesForCategory(PrintFrameCategory.POSTER)
        val magazineMatches = posters.filter { it.id == PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID }
        assertEquals("Magazine Cover must appear once with no duplicates", 1, magazineMatches.size)

        val def = magazineMatches.single()
        assertEquals("Magazine Cover", def.name)
        assertEquals(FrameDecorationStyle.POSTER_MAGAZINE_COVER, def.decorationStyle)
        assertTrue("Magazine Cover must be full-bleed with zero white outer borders", def.isFullBleedPoster)
        assertTrue("Magazine Cover masthead must declare hasBuiltInBrandMark=true", def.hasBuiltInBrandMark)
        assertFalse("Magazine Cover must not expose editable text slots", def.hasEditableText)

        val renderer = PrintFrameRenderer(app)
        val thumbCache = FrameThumbnailCache(renderer)
        // Mid-tone scenic sky blue/slate photo so both dark top gradient and white typography/barcode are clearly measurable
        val photo = solidBitmap(600, 760, Color.rgb(122, 152, 178))
        val originalCenterPixel = photo.getPixel(300, 380)

        try {
            val editWithSig = PhotoEditState(
                format = PhotoFormat.STANDARD_PHOTO,
                frameCustomization = FrameCustomizationState(
                    frameId = PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID,
                    addFrameToStandard = true
                ),
                signatureWatermark = SignatureWatermarkConfig.DEFAULT
            )
            val editWithoutSig = editWithSig.copy(signatureWatermark = SignatureWatermarkConfig.DISABLED)

            val metrics = renderer.resolveMetrics(photo.width, photo.height, editWithSig)
            assertEquals("Full-bleed Magazine Cover must have 0 side border", 0, metrics.sideBorderPx)
            assertEquals("Full-bleed Magazine Cover must have 0 top border", 0, metrics.topBorderPx)
            assertEquals("Full-bleed Magazine Cover must have 0 bottom border", 0, metrics.bottomBorderPx)
            assertTrue("Magazine Cover must have slightly rounded outer corners", metrics.cornerRadiusPx > 4f)

            val outOn = renderer.composeSinglePrint(photo, editWithSig)
            val outOff = renderer.composeSinglePrint(photo, editWithoutSig)
            try {
                assertEquals(photo.width, outOn.width)
                assertEquals(photo.height, outOn.height)

                // Masthead must stay fixed and no duplicate watermark is added when Signature toggles
                assertEquals(
                    "Magazine Cover masthead must never be removed or duplicated by Signature toggle",
                    0,
                    countPixelDiffsInRegion(outOn, outOff)
                )

                // 1. Subtle dark upper readability gradient darkens sky area behind upper text
                val midSkyPixel = outOn.getPixel(outOn.width / 2, (outOn.height * 0.50f).toInt())
                val topScrimPixel = outOn.getPixel((outOn.width * 0.72f).toInt(), (outOn.height * 0.04f).toInt())
                assertTrue(
                    "Upper readability gradient must darken top background relative to mid-frame",
                    Color.red(topScrimPixel) < Color.red(midSkyPixel) - 20 &&
                        Color.blue(topScrimPixel) < Color.blue(midSkyPixel) - 20
                )

                // 2. White editorial typography present in upper-left masthead, upper-right VOL/ISSUE, bottom-left Travel/Style/Culture
                val mastheadBright = countBrightPixels(outOn, 20, 20, (outOn.width * 0.62f).toInt(), (outOn.height * 0.28f).toInt())
                assertTrue("Upper-left RetroGrade Magazine masthead must render bright white serif pixels ($mastheadBright)", mastheadBright > 300)

                val editionBright = countBrightPixels(outOn, (outOn.width * 0.72f).toInt(), 20, outOn.width - 20, (outOn.height * 0.16f).toInt())
                assertTrue("Upper-right VOL. 01 / ISSUE 07 text must render crisp white pixels ($editionBright)", editionBright > 40)

                val bottomLeftBright = countBrightPixels(outOn, 20, (outOn.height * 0.76f).toInt(), (outOn.width * 0.36f).toInt(), outOn.height - 15)
                assertTrue("Bottom-left Travel / Style / Culture must render bright white pixels ($bottomLeftBright)", bottomLeftBright > 120)

                // 3. Bottom-right white decorative EAN-13 barcode box contains both bright paper and dark bars
                val barLeft = (outOn.width * 0.74f).toInt()
                val barTop = (outOn.height * 0.87f).toInt()
                val barRight = outOn.width - 20
                val barBottom = outOn.height - 15
                val barcodeWhite = countBrightPixels(outOn, barLeft, barTop, barRight, barBottom, lumaThreshold = 215)
                var barcodeDark = 0
                for (y in barTop until barBottom) {
                    for (x in barLeft until barRight) {
                        val c = outOn.getPixel(x, y)
                        val luma = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                        if (luma < 65) barcodeDark++
                    }
                }
                assertTrue("Bottom-right barcode box must render crisp white background ($barcodeWhite)", barcodeWhite > 400)
                assertTrue("Bottom-right barcode must render dark EAN bars ($barcodeDark)", barcodeDark > 250)

                // 4. Non-destructive guarantee: original source bitmap is never mutated
                assertEquals(originalCenterPixel, photo.getPixel(300, 380))
            } finally {
                outOn.recycle()
                outOff.recycle()
            }

            // 5. Lazy thumbnail renders cleanly from the user's actual photo
            val thumb = thumbCache.getFrameThumbnail(
                definition = def,
                sourceKey = "mag_v133_thumb",
                sourceBitmap = photo,
                format = PhotoFormat.STANDARD_PHOTO
            )
            assertNotNull(thumb)
            assertTrue("Magazine Cover thumbnail should be vertical portrait", thumb!!.height > thumb.width)
            thumbCache.trimCaches()
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }

    @Test
    fun filmPosterMatchesReferenceMatteBlackLightLeakScriptAndOptionalCenteredSignature() = runBlocking {
        val posters = PrintFrameRegistry.framesForCategory(PrintFrameCategory.POSTER)
        val filmPosterMatches = posters.filter { it.id == PrintFrameRegistry.POSTER_FILM_POSTER_ID }
        assertEquals("Film Poster must appear once with no duplicates", 1, filmPosterMatches.size)

        val def = filmPosterMatches.single()
        assertEquals("Film Poster", def.name)
        assertEquals(FrameDecorationStyle.POSTER_FILM_POSTER, def.decorationStyle)
        assertFalse("Film Poster has cinematic dark borders, not full-bleed", def.isFullBleedPoster)
        assertTrue("Film Poster must use custom centered signature layer", def.usesCustomPosterSignature)
        assertFalse("Film Poster must not have editable text fields", def.hasEditableText)

        val renderer = PrintFrameRenderer(app)
        val thumbCache = FrameThumbnailCache(renderer)
        val photo = solidBitmap(520, 620, Color.rgb(92, 134, 168))
        val originalCenterPixel = photo.getPixel(260, 310)

        try {
            val editWithSig = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.POSTER_FILM_POSTER_ID),
                signatureWatermark = SignatureWatermarkConfig.DEFAULT
            )
            val editWithoutSig = editWithSig.copy(signatureWatermark = SignatureWatermarkConfig.DISABLED)
            val editLowOpacitySig = editWithSig.copy(
                signatureWatermark = SignatureWatermarkConfig.DEFAULT.copy(opacity = 0.35f)
            )

            val metrics = renderer.resolveMetrics(photo.width, photo.height, editWithSig)
            assertTrue("Film Poster must have balanced left/right margins", metrics.sideBorderPx > 40)
            assertTrue("Film Poster must have generous bottom space for Memories + RetroGrade", metrics.bottomBorderPx > metrics.topBorderPx * 1.5)

            val outOn = renderer.composeSinglePrint(photo, editWithSig)
            val outOff = renderer.composeSinglePrint(photo, editWithoutSig)
            val outLowOp = renderer.composeSinglePrint(photo, editLowOpacitySig)
            try {
                // 1. Right margin must be deep matte black (#0E0E0B)
                val rightMarginPixel = outOn.getPixel(outOn.width - 12, outOn.height / 2)
                assertTrue(
                    "Right margin of Film Poster must be deep matte black (got RGB=${Color.red(rightMarginPixel)},${Color.green(rightMarginPixel)},${Color.blue(rightMarginPixel)})",
                    Color.red(rightMarginPixel) < 28 && Color.green(rightMarginPixel) < 28 && Color.blue(rightMarginPixel) < 28
                )

                // 2. Left edge must display warm orange/golden-yellow analog light leak tapering down
                val topLeftLeak = outOn.getPixel(8, (outOn.height * 0.14f).toInt())
                assertTrue(
                    "Top-left Film Poster edge must have vivid warm orange/golden light leak (got RGB=${Color.red(topLeftLeak)},${Color.green(topLeftLeak)},${Color.blue(topLeftLeak)})",
                    Color.red(topLeftLeak) > 190 && Color.green(topLeftLeak) > 90 && Color.red(topLeftLeak) > Color.blue(topLeftLeak) + 90
                )
                val midLeftInner = outOn.getPixel((outOn.width * 0.10f).toInt(), (outOn.height * 0.14f).toInt())
                val bottomLeftInner = outOn.getPixel((outOn.width * 0.10f).toInt(), (outOn.height * 0.86f).toInt())
                assertTrue(
                    "Upper-left light leak bloom should extend wider than bottom-left taper",
                    Color.red(midLeftInner) > Color.red(bottomLeftInner) + 25
                )

                // 3. White handwritten "Memories" + underline flourish must render in upper chin regardless of signature toggle
                val photoBottom = metrics.topBorderPx + photo.height
                val bottomH = outOn.height - photoBottom
                val memoriesTop = photoBottom + (bottomH * 0.06f).toInt()
                val memoriesBottom = photoBottom + (bottomH * 0.62f).toInt()
                val memoriesWhiteOn = countBrightPixels(outOn, metrics.sideBorderPx, memoriesTop, outOn.width - metrics.sideBorderPx, memoriesBottom)
                val memoriesWhiteOff = countBrightPixels(outOff, metrics.sideBorderPx, memoriesTop, outOff.width - metrics.sideBorderPx, memoriesBottom)
                assertTrue("Handwritten Memories script + flourish must render clearly ($memoriesWhiteOn)", memoriesWhiteOn > 300)
                assertEquals(
                    "Disabling Signature must preserve Memories script untouched",
                    memoriesWhiteOn,
                    memoriesWhiteOff
                )

                // 4. Centered multicolour RetroGrade logo + wordmark controlled by Edit -> Signature
                val sigTop = photoBottom + (bottomH * 0.64f).toInt()
                val sigBottom = outOn.height - 6
                val sigCenterDiffs = countPixelDiffsInRegion(
                    outOn,
                    outOff,
                    left = (outOn.width * 0.28f).toInt(),
                    top = sigTop,
                    right = (outOn.width * 0.72f).toInt(),
                    bottom = sigBottom
                )
                assertTrue(
                    "Centered RetroGrade logo + wordmark must toggle cleanly with Signature ON/OFF (diffs=$sigCenterDiffs)",
                    sigCenterDiffs > 150
                )

                // 5. ZERO duplicate bottom-right watermark in far bottom-right corner
                val bottomRightCornerDiffs = countPixelDiffsInRegion(
                    outOn,
                    outOff,
                    left = (outOn.width * 0.78f).toInt(),
                    top = sigTop,
                    right = outOn.width,
                    bottom = outOn.height
                )
                assertEquals(
                    "Film Poster must NEVER draw a second bottom-right watermark",
                    0,
                    bottomRightCornerDiffs
                )

                // 6. Signature opacity control smoothly adjusts centered signature rendering
                val opacityDiffs = countPixelDiffsInRegion(
                    outOn,
                    outLowOp,
                    left = (outOn.width * 0.28f).toInt(),
                    top = sigTop,
                    right = (outOn.width * 0.72f).toInt(),
                    bottom = sigBottom
                )
                assertTrue("Signature opacity slider must visibly adjust Film Poster signature ($opacityDiffs)", opacityDiffs > 100)

                // 7. Original source bitmap remains unmutated
                assertEquals(originalCenterPixel, photo.getPixel(260, 310))
            } finally {
                outOn.recycle()
                outOff.recycle()
                outLowOp.recycle()
            }

            val thumb = thumbCache.getFrameThumbnail(
                definition = def,
                sourceKey = "film_poster_v133_thumb",
                sourceBitmap = photo,
                format = PhotoFormat.CLASSIC_POLAROID
            )
            assertNotNull(thumb)
            assertTrue(thumb!!.width > 84 && thumb.height > 84)
            thumbCache.trimCaches()
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }
}
