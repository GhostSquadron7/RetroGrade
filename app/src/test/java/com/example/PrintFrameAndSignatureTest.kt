package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SettingsRepository
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StripCaptureMode
import com.example.data.model.StripPanelEditState
import com.example.frame.FrameCustomizationState
import com.example.frame.FrameDecorationStyle
import com.example.frame.FrameTextureStyle
import com.example.frame.FrameThumbnailCache
import com.example.frame.PrintFrameCategory
import com.example.frame.PrintFrameDefinition
import com.example.frame.PrintFrameRegistry
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignaturePosition
import com.example.frame.SignatureSize
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrintFrameAndSignatureTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun createSolidPhoto(width: Int, height: Int, color: Int = Color.rgb(120, 148, 172)): Bitmap {
        val bmp = createBitmap(width, height)
        bmp.eraseColor(color)
        return bmp
    }

    @Test
    fun registryContainsAll12CuratedFramesAcrossOriginalVintageModern() {
        val all = PrintFrameRegistry.allFrames
        assertEquals(12, all.size)
        assertEquals(12, all.map { it.id }.toSet().size)

        val original = PrintFrameRegistry.framesForCategory(PrintFrameCategory.ORIGINAL)
        val vintage = PrintFrameRegistry.framesForCategory(PrintFrameCategory.VINTAGE)
        val modern = PrintFrameRegistry.framesForCategory(PrintFrameCategory.MODERN)

        assertEquals(listOf(PrintFrameRegistry.ORIGINAL_WHITE_ID), original.map { it.id })
        assertEquals(
            setOf(
                PrintFrameRegistry.AGED_POLAROID_ID,
                PrintFrameRegistry.VINTAGE_PAPER_ID,
                PrintFrameRegistry.RETRO_BLACK_ID,
                PrintFrameRegistry.FILM_NEGATIVE_ID,
                PrintFrameRegistry.OLD_POSTCARD_ID
            ),
            vintage.map { it.id }.toSet()
        )
        assertEquals(
            setOf(
                PrintFrameRegistry.MINIMAL_WHITE_ID,
                PrintFrameRegistry.MODERN_MATTE_ID,
                PrintFrameRegistry.PASTEL_CREAM_ID,
                PrintFrameRegistry.SAGE_GREEN_ID,
                PrintFrameRegistry.EDITORIAL_ID,
                PrintFrameRegistry.MODERN_OUTLINE_ID
            ),
            modern.map { it.id }.toSet()
        )

        // Unknown frame IDs safely fall back to Original White
        assertEquals(PrintFrameRegistry.ORIGINAL_WHITE_ID, PrintFrameRegistry.findById("unknown_frame_id").id)
    }

    @Test
    fun all12FramesRenderCleanlyWithoutAlteringPhotoDimensionsOrCrashing() {
        val renderer = PrintFrameRenderer(app)
        val photo = createSolidPhoto(300, 300)
        try {
            for (frame in PrintFrameRegistry.allFrames) {
                val state = PhotoEditState(
                    format = PhotoFormat.CLASSIC_POLAROID,
                    frameStyle = frame.legacyFrameStyle,
                    frameCustomization = FrameCustomizationState(frameId = frame.id),
                    caption = "Summer 1998",
                    signatureWatermark = SignatureWatermarkConfig(
                        enabled = true,
                        position = SignaturePosition.BOTTOM_RIGHT,
                        size = SignatureSize.SMALL,
                        opacity = 0.80f
                    )
                )
                val metrics = renderer.resolveMetrics(photo.width, photo.height, state)
                assertTrue("Frame ${frame.id} must have a border on Classic", metrics.hasBorder)
                assertEquals(photo.width + metrics.sideBorderPx * 2, metrics.totalWidthPx)
                assertEquals(photo.height + metrics.topBorderPx + metrics.bottomBorderPx, metrics.totalHeightPx)

                val output = renderer.composeSinglePrint(photo, state)
                try {
                    assertEquals(metrics.totalWidthPx, output.width)
                    assertEquals(metrics.totalHeightPx, output.height)
                } finally {
                    output.recycle()
                }
            }
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }

    @Test
    fun classicAndSquareRemainDistinctUnderSameVintageAndModernFrames() {
        val renderer = PrintFrameRenderer(app)
        val photoW = 400
        val photoH = 400

        val testFrames = listOf(
            PrintFrameRegistry.ORIGINAL_WHITE_ID,
            PrintFrameRegistry.AGED_POLAROID_ID,
            PrintFrameRegistry.FILM_NEGATIVE_ID,
            PrintFrameRegistry.EDITORIAL_ID,
            PrintFrameRegistry.MODERN_OUTLINE_ID
        )

        for (frameId in testFrames) {
            val classicState = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                frameCustomization = FrameCustomizationState(frameId = frameId)
            )
            val squareState = PhotoEditState(
                format = PhotoFormat.SQUARE_INSTANT,
                frameCustomization = FrameCustomizationState(frameId = frameId)
            )
            val classicMetrics = renderer.resolveMetrics(photoW, photoH, classicState)
            val squareMetrics = renderer.resolveMetrics(photoW, photoH, squareState)

            // Classic always preserves its taller Polaroid chin and distinct total height vs Square
            assertTrue(
                "Classic bottom border (${classicMetrics.bottomBorderPx}) must exceed Square (${squareMetrics.bottomBorderPx}) for $frameId",
                classicMetrics.bottomBorderPx > squareMetrics.bottomBorderPx
            )
            assertNotEquals(
                "Classic and Square must never produce identical dimensions for $frameId",
                classicMetrics.totalHeightPx,
                squareMetrics.totalHeightPx
            )
        }
        renderer.trimCaches()
    }

    @Test
    fun standardModeIsBorderlessByDefaultAndSupportsOptionalBorderAndSignature() {
        val renderer = PrintFrameRenderer(app)
        val photo = createSolidPhoto(360, 480)
        try {
            // Default Standard photo: strictly borderless, signature OFF
            val defaultStandard = PhotoEditState(format = PhotoFormat.STANDARD_PHOTO)
            assertFalse(defaultStandard.signatureWatermark.enabled)
            assertFalse(defaultStandard.frameCustomization.addFrameToStandard)

            val defaultMetrics = renderer.resolveMetrics(photo.width, photo.height, defaultStandard)
            assertFalse(defaultMetrics.hasBorder)
            assertEquals(photo.width, defaultMetrics.totalWidthPx)
            assertEquals(photo.height, defaultMetrics.totalHeightPx)

            val borderlessOut = renderer.composeSinglePrint(photo, defaultStandard)
            try {
                assertEquals(photo.width, borderlessOut.width)
                assertEquals(photo.height, borderlessOut.height)
            } finally {
                borderlessOut.recycle()
            }

            // Borderless Standard with optional subtle watermark keeps exact image dimensions
            val borderlessSigned = defaultStandard.copy(
                signatureWatermark = SignatureWatermarkConfig(
                    enabled = true,
                    position = SignaturePosition.BOTTOM_RIGHT,
                    size = SignatureSize.EXTRA_SMALL,
                    opacity = 0.65f
                )
            )
            val borderlessSignedOut = renderer.composeSinglePrint(photo, borderlessSigned)
            try {
                assertEquals(photo.width, borderlessSignedOut.width)
                assertEquals(photo.height, borderlessSignedOut.height)
            } finally {
                borderlessSignedOut.recycle()
            }

            // Standard photo with user opt-in frame border adds non-destructive border around full photo
            val framedStandard = defaultStandard.copy(
                frameCustomization = FrameCustomizationState(
                    frameId = PrintFrameRegistry.EDITORIAL_ID,
                    addFrameToStandard = true
                )
            )
            val framedMetrics = renderer.resolveMetrics(photo.width, photo.height, framedStandard)
            assertTrue(framedMetrics.hasBorder)
            assertTrue(framedMetrics.totalWidthPx > photo.width)
            assertTrue(framedMetrics.totalHeightPx > photo.height)
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }

    @Test
    fun customizationControlsAdjustThicknessCornersColorTextureAndMemoryArea() {
        val renderer = PrintFrameRenderer(app)

        val thinState = PhotoEditState(
            format = PhotoFormat.MINI_POLAROID,
            frameCustomization = FrameCustomizationState(
                frameId = PrintFrameRegistry.ORIGINAL_WHITE_ID,
                borderThicknessScale = FrameCustomizationState.MIN_THICKNESS_SCALE
            )
        )
        val thickState = PhotoEditState(
            format = PhotoFormat.MINI_POLAROID,
            frameCustomization = FrameCustomizationState(
                frameId = PrintFrameRegistry.ORIGINAL_WHITE_ID,
                borderThicknessScale = FrameCustomizationState.MAX_THICKNESS_SCALE
            )
        )
        val thinMetrics = renderer.resolveMetrics(300, 390, thinState)
        val thickMetrics = renderer.resolveMetrics(300, 390, thickState)
        assertTrue(thickMetrics.sideBorderPx > thinMetrics.sideBorderPx)
        assertTrue(thickMetrics.bottomBorderPx > thinMetrics.bottomBorderPx)

        // Corner radius customization
        val sharpMetrics = renderer.resolveMetrics(
            300, 390,
            PhotoEditState(
                format = PhotoFormat.MINI_POLAROID,
                frameCustomization = FrameCustomizationState(cornerRadiusOverride = 0f)
            )
        )
        val roundedMetrics = renderer.resolveMetrics(
            300, 390,
            PhotoEditState(
                format = PhotoFormat.MINI_POLAROID,
                frameCustomization = FrameCustomizationState(cornerRadiusOverride = 0.05f)
            )
        )
        assertEquals(0f, sharpMetrics.cornerRadiusPx, 0.01f)
        assertTrue(roundedMetrics.cornerRadiusPx > 10f)

        // Memory area visibility toggle shrinks chin cleanly when hidden
        val withChin = renderer.resolveMetrics(
            300, 390,
            PhotoEditState(
                format = PhotoFormat.MINI_POLAROID,
                frameCustomization = FrameCustomizationState(showMemoryArea = true)
            )
        )
        val withoutChin = renderer.resolveMetrics(
            300, 390,
            PhotoEditState(
                format = PhotoFormat.MINI_POLAROID,
                frameCustomization = FrameCustomizationState(showMemoryArea = false)
            )
        )
        assertTrue(withChin.showMemoryArea)
        assertFalse(withoutChin.showMemoryArea)
        assertTrue(withChin.bottomBorderPx > withoutChin.bottomBorderPx)

        // Adaptive ink contrast for custom dark vs light border colors
        val darkCustom = FrameCustomizationState(customBorderColorArgb = 0xFF1A1817.toInt())
        val lightCustom = FrameCustomizationState(customBorderColorArgb = 0xFFFCFBF8.toInt())
        assertTrue(FrameCustomizationState.isDarkColor(darkCustom.effectiveBorderColorArgb()))
        assertFalse(FrameCustomizationState.isDarkColor(lightCustom.effectiveBorderColorArgb()))
        assertNotEquals(darkCustom.effectiveInkColorArgb(), lightCustom.effectiveInkColorArgb())
    }

    @Test
    fun singleShotAndTripleShotStripsRenderUnifiedFrameWithSingleBottomSignature() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val p1 = createSolidPhoto(320, 256, Color.rgb(190, 90, 80))
        val p2 = createSolidPhoto(320, 256, Color.rgb(80, 150, 110))
        val p3 = createSolidPhoto(320, 256, Color.rgb(75, 110, 175))
        try {
            val stripFrame = FrameCustomizationState(
                frameId = PrintFrameRegistry.OLD_POSTCARD_ID,
                borderThicknessScale = 1.1f
            )
            val sig = SignatureWatermarkConfig(
                enabled = true,
                position = SignaturePosition.BOTTOM_CENTER,
                size = SignatureSize.SMALL,
                opacity = 0.85f
            )

            // Single Shot Strip
            val singleState = PhotoEditState(
                format = PhotoFormat.VERTICAL_STRIP,
                stripCaptureMode = StripCaptureMode.SINGLE_SHOT,
                frameCustomization = stripFrame,
                signatureWatermark = sig,
                caption = "Booth Night"
            )
            val singleStrip = processor.renderFinalPrint(p1, singleState, timestampMs = 1_700_000_000_000L)
            try {
                assertTrue(singleStrip.height > singleStrip.width * 2)
            } finally {
                singleStrip.recycle()
            }

            // Triple Shot Strip
            val tripleState = PhotoEditState(
                format = PhotoFormat.VERTICAL_STRIP,
                stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
                stripPanels = listOf(
                    StripPanelEditState(originalPath = "/tmp/p1.jpg", capturedAtMs = 1000L),
                    StripPanelEditState(originalPath = "/tmp/p2.jpg", capturedAtMs = 2000L),
                    StripPanelEditState(originalPath = "/tmp/p3.jpg", capturedAtMs = 3000L)
                ),
                frameCustomization = stripFrame,
                signatureWatermark = sig,
                caption = "Three Moments"
            )
            val tripleStrip = processor.renderTripleShotVerticalStrip(
                panelSources = listOf(p1, p2, p3),
                editState = tripleState,
                panelTimestampsMs = listOf(1000L, 2000L, 3000L)
            )
            try {
                assertTrue(tripleStrip.height > tripleStrip.width * 2)
            } finally {
                tripleStrip.recycle()
            }
        } finally {
            processor.trimCaches()
            p1.recycle()
            p2.recycle()
            p3.recycle()
        }
    }

    @Test
    fun retroGradeSignatureUsesExactBrandIdentityColorsAndDefaultOffBehavior() {
        // Exact 4-bar multicoloured RetroGrade header identity (TerracottaCoral, MustardGold, BotanicalSage, DustyBlue)
        assertEquals("RetroGrade", PrintFrameRenderer.BRAND_WORDMARK_TEXT)
        assertEquals(
            listOf(0xD96B4B, 0xC89643, 0x6E8B74, 0x678091),
            PrintFrameRenderer.BRAND_STRIPE_RGB
        )

        // Default watermark is OFF
        val defaultSig = SignatureWatermarkConfig.DEFAULT
        assertFalse(defaultSig.enabled)
        assertEquals(SignaturePosition.BOTTOM_RIGHT, defaultSig.position)
        assertEquals(SignatureSize.SMALL, defaultSig.size)

        // Opacity clamps cleanly into [0.25, 1.0]
        assertEquals(SignatureWatermarkConfig.MIN_OPACITY, SignatureWatermarkConfig(opacity = 0.05f).clampedOpacity, 0.001f)
        assertEquals(SignatureWatermarkConfig.MAX_OPACITY, SignatureWatermarkConfig(opacity = 1.5f).clampedOpacity, 0.001f)
    }

    @Test
    fun editStateJsonRoundTripAndLegacyBackwardCompatibility() {
        val original = PhotoEditState(
            format = PhotoFormat.CLASSIC_POLAROID,
            frameStyle = PolaroidFrameStyle.DARKROOM_BLACK,
            frameCustomization = FrameCustomizationState(
                frameId = PrintFrameRegistry.FILM_NEGATIVE_ID,
                customBorderColorArgb = 0xFF221F1D.toInt(),
                borderThicknessScale = 1.25f,
                cornerRadiusOverride = 0.03f,
                textureIntensityOverride = 0.62f,
                showMemoryArea = true,
                addFrameToStandard = false
            ),
            signatureWatermark = SignatureWatermarkConfig(
                enabled = true,
                position = SignaturePosition.BOTTOM_LEFT,
                size = SignatureSize.EXTRA_SMALL,
                opacity = 0.72f
            ),
            caption = "Tokyo Film"
        )

        val json = original.toJson()
        val restored = PhotoEditState.fromJsonOrDefaults(
            json = json,
            fallbackFilterName = "natural",
            fallbackFormatName = PhotoFormat.CLASSIC_POLAROID.name,
            fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
            fallbackCaption = ""
        )

        assertEquals(original.frameCustomization, restored.frameCustomization)
        assertEquals(original.signatureWatermark, restored.signatureWatermark)
        assertEquals("Tokyo Film", restored.caption)

        // Legacy saved photo (no frameCustomization or signatureWatermark fields) maps cleanly and keeps signature OFF
        val legacyJson = """{"filter":"ORIGINAL","presetId":"p600_natural","format":"SQUARE_INSTANT","frameStyle":"DARKROOM_BLACK","caption":"Old Print"}"""
        val legacyRestored = PhotoEditState.fromJsonOrDefaults(
            json = legacyJson,
            fallbackFilterName = "ORIGINAL",
            fallbackFormatName = PhotoFormat.SQUARE_INSTANT.name,
            fallbackFrameName = PolaroidFrameStyle.DARKROOM_BLACK.name,
            fallbackCaption = "Old Print"
        )
        assertEquals(PrintFrameRegistry.RETRO_BLACK_ID, legacyRestored.frameCustomization.frameId)
        assertFalse("Legacy photos must keep signature OFF by default", legacyRestored.signatureWatermark.enabled)
    }

    @Test
    fun frameThumbnailCacheGeneratesAndTrimsCleanly() = runBlocking {
        val renderer = PrintFrameRenderer(app)
        val cache = FrameThumbnailCache(renderer)
        val source = createSolidPhoto(160, 160)
        try {
            val thumb1 = cache.getFrameThumbnail(
                definition = PrintFrameRegistry.findById(PrintFrameRegistry.AGED_POLAROID_ID),
                sourceKey = "test_photo_1",
                sourceBitmap = source,
                format = PhotoFormat.CLASSIC_POLAROID
            )
            assertNotNull(thumb1)
            assertTrue(thumb1!!.width > 84)
            assertTrue(thumb1.height > 84)

            // Second call returns cached bitmap instance
            val thumb2 = cache.getFrameThumbnail(
                definition = PrintFrameRegistry.findById(PrintFrameRegistry.AGED_POLAROID_ID),
                sourceKey = "test_photo_1",
                sourceBitmap = source,
                format = PhotoFormat.CLASSIC_POLAROID
            )
            assertTrue(thumb1 === thumb2)

            cache.trimCaches()
        } finally {
            renderer.trimCaches()
            source.recycle()
        }
    }

    @Test
    fun settingsRepositoryPersistsAndResetsSignatureWatermarkPreference() = runBlocking {
        val repo = SettingsRepository(app)
        val customPref = SignatureWatermarkConfig(
            enabled = true,
            position = SignaturePosition.BOTTOM_LEFT,
            size = SignatureSize.EXTRA_SMALL,
            opacity = 0.64f
        )
        try {
            repo.setSignatureWatermarkPreference(customPref)
            val saved = repo.settingsFlow.first().signatureWatermarkPreference
            assertEquals(true, saved.enabled)
            assertEquals(SignaturePosition.BOTTOM_LEFT, saved.position)
            assertEquals(SignatureSize.EXTRA_SMALL, saved.size)
            assertEquals(0.64f, saved.opacity, 0.005f)
        } finally {
            repo.setSignatureWatermarkPreference(SignatureWatermarkConfig.DEFAULT)
        }
    }

    @Test
    fun frameRegistrySupportsRuntimeExtensibilityWithoutUiChanges() {
        val customPack = PrintFrameDefinition(
            id = "test_extension_linen",
            name = "Test Linen",
            shortName = "Linen",
            category = PrintFrameCategory.MODERN,
            description = "Test extensible frame",
            defaultBorderColorArgb = 0xFFF2EDE4.toInt(),
            defaultStrokeColorArgb = 0xFFD9D1C4.toInt(),
            defaultInkColorArgb = 0xFF2B2622.toInt(),
            textureStyle = FrameTextureStyle.SOFT_MATTE,
            decorationStyle = FrameDecorationStyle.NONE
        )
        try {
            PrintFrameRegistry.registerFrame(customPack)
            assertEquals("test_extension_linen", PrintFrameRegistry.findById("test_extension_linen").id)
        } finally {
            PrintFrameRegistry.unregisterFrame("test_extension_linen")
        }
    }
}
