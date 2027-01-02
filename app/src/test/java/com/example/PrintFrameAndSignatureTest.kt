package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.core.graphics.createBitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StandardAspectRatio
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.ui.camera.CutoutGeometryCalculator
import com.example.ui.camera.CutoutPillMetrics
import com.example.ui.camera.CutoutType
import com.example.ui.camera.DynamicIslandPolaroidOverlay
import com.example.ui.camera.DynamicIslandSession
import com.example.ui.camera.DynamicIslandStage
import com.example.ui.editor.EditorTab
import com.example.ui.editor.EditorViewModel
import com.example.ui.editor.FramesToolPanel
import com.example.ui.theme.SnaporaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrintFrameAndSignatureTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun createSolidPhoto(width: Int, height: Int, color: Int = Color.rgb(120, 148, 172)): Bitmap {
        val bmp = createBitmap(width, height)
        bmp.eraseColor(color)
        return bmp
    }

    @Test
    fun registryContainsAll20CuratedFramesAcrossOriginalVintageModernAndPoster() {
        val all = PrintFrameRegistry.allFrames
        assertEquals(21, all.size)
        assertEquals(21, all.map { it.id }.toSet().size)

        val original = PrintFrameRegistry.framesForCategory(PrintFrameCategory.ORIGINAL)
        val vintage = PrintFrameRegistry.framesForCategory(PrintFrameCategory.VINTAGE)
        val modern = PrintFrameRegistry.framesForCategory(PrintFrameCategory.MODERN)
        val poster = PrintFrameRegistry.framesForCategory(PrintFrameCategory.POSTER)

        assertEquals(listOf(PrintFrameRegistry.ORIGINAL_WHITE_ID), original.map { it.id })
        assertEquals(
            setOf(
                PrintFrameRegistry.AGED_POLAROID_ID,
                PrintFrameRegistry.VINTAGE_PAPER_ID,
                PrintFrameRegistry.RETRO_BLACK_ID,
                PrintFrameRegistry.FILM_NEGATIVE_ID,
                PrintFrameRegistry.OLD_POSTCARD_ID,
                PrintFrameRegistry.TORN_MEMORIES_ID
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
        assertEquals(
            listOf(
                PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID,
                PrintFrameRegistry.POSTER_FILM_STRIP_ID,
                PrintFrameRegistry.POSTER_POLAROID_STACK_ID,
                PrintFrameRegistry.POSTER_POSTCARD_ID,
                PrintFrameRegistry.POSTER_ART_PRINT_ID,
                PrintFrameRegistry.POSTER_FILM_POSTER_ID,
                PrintFrameRegistry.POSTER_SCRAPBOOK_ID,
                PrintFrameRegistry.POSTER_VINTAGE_CINEMA_ID
            ),
            poster.map { it.id }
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
            // Default Standard photo: strictly borderless, automatic signature ON
            val defaultStandard = PhotoEditState(format = PhotoFormat.STANDARD_PHOTO)
            assertTrue(defaultStandard.signatureWatermark.enabled)
            assertEquals(SignaturePosition.BOTTOM_RIGHT, defaultStandard.signatureWatermark.position)
            assertEquals(SignatureSize.SMALL, defaultStandard.signatureWatermark.size)
            assertEquals(SignatureWatermarkConfig.DEFAULT_OPACITY, defaultStandard.signatureWatermark.opacity, 0.001f)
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

            // Borderless Standard with disabled watermark keeps exact image dimensions & clean pixels
            val borderlessUnsigned = defaultStandard.copy(signatureWatermark = SignatureWatermarkConfig.DISABLED)
            val borderlessUnsignedOut = renderer.composeSinglePrint(photo, borderlessUnsigned)
            try {
                assertEquals(photo.width, borderlessUnsignedOut.width)
                assertEquals(photo.height, borderlessUnsignedOut.height)
            } finally {
                borderlessUnsignedOut.recycle()
            }

            // Borderless Standard with custom subtle watermark keeps exact image dimensions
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
    fun retroGradeSignatureUsesExactBrandIdentityColorsAndDefaultOnBehavior() {
        // Exact 4-bar multicoloured RetroGrade header identity (TerracottaCoral, MustardGold, BotanicalSage, DustyBlue)
        assertEquals("RetroGrade", PrintFrameRenderer.BRAND_WORDMARK_TEXT)
        assertEquals(
            listOf(0xD96B4B, 0xC89643, 0x6E8B74, 0x678091),
            PrintFrameRenderer.BRAND_STRIPE_RGB
        )

        // Default watermark is ON (Bottom Right, Small, 78% opacity) for every new capture
        val defaultSig = SignatureWatermarkConfig.DEFAULT
        assertTrue(defaultSig.enabled)
        assertEquals(SignaturePosition.BOTTOM_RIGHT, defaultSig.position)
        assertEquals(SignatureSize.SMALL, defaultSig.size)
        assertEquals(0.78f, defaultSig.opacity, 0.001f)
        assertFalse(SignatureWatermarkConfig.DISABLED.enabled)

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

    @Test
    fun borderlessStandardAdaptiveContrastDetectsLightVsDarkCornerRegions() {
        val renderer = PrintFrameRenderer(app)
        val darkPhoto = createSolidPhoto(360, 480, Color.rgb(24, 28, 34))
        val brightPhoto = createSolidPhoto(360, 480, Color.rgb(248, 246, 242))
        try {
            assertFalse(renderer.isCornerRegionLight(darkPhoto, SignaturePosition.BOTTOM_RIGHT))
            assertTrue(renderer.isCornerRegionLight(brightPhoto, SignaturePosition.BOTTOM_RIGHT))
            assertTrue(renderer.isCornerRegionLight(brightPhoto, SignaturePosition.BOTTOM_LEFT))
            assertTrue(renderer.isCornerRegionLight(brightPhoto, SignaturePosition.BOTTOM_CENTER))

            // Both dark and bright Standard photos render cleanly with adaptive signature while staying borderless
            val state = PhotoEditState(format = PhotoFormat.STANDARD_PHOTO, showDateStamp = false)
            val darkRendered = renderer.composeSinglePrint(darkPhoto, state)
            val brightRendered = renderer.composeSinglePrint(brightPhoto, state)
            try {
                assertEquals(darkPhoto.width, darkRendered.width)
                assertEquals(brightPhoto.width, brightRendered.width)
            } finally {
                darkRendered.recycle()
                brightRendered.recycle()
            }
        } finally {
            renderer.trimCaches()
            darkPhoto.recycle()
            brightPhoto.recycle()
        }
    }

    @Test
    fun disablingSignatureOnOnePhotoNeverDisablesItOnNextCapturedPhotoAndPreservesPerPhotoState() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = PolaroidImageProcessor(app)
        val photoRepo = PhotoRepository(app, db.photoDao(), processor)
        val settingsRepo = SettingsRepository(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }

        try {
            fun writeTempPhoto(color: Int): File {
                val file = photoRepo.createTempCaptureFile()
                val bmp = createSolidPhoto(360, 480, color)
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                bmp.recycle()
                return file
            }

            // Capture Photo 1 across Classic mode — automatic signature enabled by default
            val file1 = writeTempPhoto(Color.rgb(92, 118, 145))
            val file1SizeBefore = file1.length()
            val photo1 = photoRepo.saveCapturedPhoto(
                originalFile = file1,
                format = PhotoFormat.CLASSIC_POLAROID,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "Photo One",
                showDateStamp = true,
                autoExportToGallery = false
            ).getOrThrow()

            val parsed1Initial = PhotoEditState.fromJsonOrDefaults(
                photo1.editStateJson, photo1.filterName, photo1.formatName, photo1.frameStyleName, photo1.caption
            )
            assertTrue("New capture must start with signature enabled", parsed1Initial.signatureWatermark.enabled)

            // Disable signature manually on Photo 1 in EditorViewModel and switch tabs to confirm state sticks
            val vm1 = EditorViewModel(photo1.id, photoRepo, processor, sound, settingsRepository = settingsRepo)
            withTimeout(5_000L) {
                while (vm1.uiState.value.isLoading) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertTrue(vm1.uiState.value.editState.signatureWatermark.enabled)
            vm1.setSignatureEnabled(false)
            vm1.selectTab(EditorTab.FRAMES)
            vm1.selectTab(EditorTab.SIGNATURE)
            assertFalse("Manual disable must persist across editor tab switches", vm1.uiState.value.editState.signatureWatermark.enabled)

            var saved1 = false
            vm1.saveEdits { saved1 = true }
            withTimeout(5_000L) {
                while (!saved1) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertTrue(saved1)
            assertEquals("Original raw photo file must never be altered", file1SizeBefore, file1.length())

            // Capture Photo 2 (Standard mode) — MUST automatically reset signature to ON (Bottom Right, Small, 78%)!
            val file2 = writeTempPhoto(Color.rgb(68, 92, 110))
            val photo2 = photoRepo.saveCapturedPhoto(
                originalFile = file2,
                format = PhotoFormat.STANDARD_PHOTO,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "",
                showDateStamp = true,
                autoExportToGallery = false,
                standardAspectRatio = StandardAspectRatio.RATIO_3_4
            ).getOrThrow()

            val vm2 = EditorViewModel(photo2.id, photoRepo, processor, sound, settingsRepository = settingsRepo)
            withTimeout(5_000L) {
                while (vm2.uiState.value.isLoading) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertEquals(SignatureWatermarkConfig.DEFAULT, vm2.uiState.value.editState.signatureWatermark)
            assertTrue("Second capture MUST automatically enable signature again", vm2.uiState.value.editState.signatureWatermark.enabled)

            // Reopen Photo 1 — MUST still retain its individual disabled signature state!
            val vm1Reopened = EditorViewModel(photo1.id, photoRepo, processor, sound, settingsRepository = settingsRepo)
            withTimeout(5_000L) {
                while (vm1Reopened.uiState.value.isLoading) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertFalse("Previously edited Photo 1 must retain signature OFF", vm1Reopened.uiState.value.editState.signatureWatermark.enabled)

            // Verify Reset Signature on Photo 1 restores DEFAULT (ON, Bottom Right, Small, 78%)
            vm1Reopened.resetSignatureWatermark()
            assertEquals(SignatureWatermarkConfig.DEFAULT, vm1Reopened.uiState.value.editState.signatureWatermark)
        } finally {
            db.close()
            File(app.filesDir, "photos").deleteRecursively()
        }
    }

    @Test
    fun allFiveModesSaveWithAutomaticSignatureEnabledByDefault() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = PolaroidImageProcessor(app)
        val photoRepo = PhotoRepository(app, db.photoDao(), processor)

        try {
            fun writeTempPhoto(): File {
                val file = photoRepo.createTempCaptureFile()
                val bmp = createSolidPhoto(320, 400, Color.rgb(80, 100, 120))
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                bmp.recycle()
                return file
            }

            // Classic, Mini, Square, Strip Single Shot, Standard
            for (format in PhotoFormat.entries) {
                val saved = photoRepo.saveCapturedPhoto(
                    originalFile = writeTempPhoto(),
                    format = format,
                    filter = FilmFilter.ORIGINAL,
                    frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                    caption = "",
                    showDateStamp = true,
                    autoExportToGallery = false
                ).getOrThrow()
                val parsed = PhotoEditState.fromJsonOrDefaults(
                    saved.editStateJson, saved.filterName, saved.formatName, saved.frameStyleName, saved.caption
                )
                assertTrue("Mode $format must auto-enable signature", parsed.signatureWatermark.enabled)
                assertEquals(SignaturePosition.BOTTOM_RIGHT, parsed.signatureWatermark.position)
                assertEquals(SignatureSize.SMALL, parsed.signatureWatermark.size)
                assertEquals(0.78f, parsed.signatureWatermark.opacity, 0.001f)
            }

            // Triple Shot Strip
            val panels = (1..3).map {
                StripPanelEditState(originalPath = writeTempPhoto().absolutePath)
            }
            val savedTriple = photoRepo.saveTripleShotStrip(
                panels = panels,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "Booth Trio",
                showDateStamp = true,
                autoExportToGallery = false
            ).getOrThrow()
            val parsedTriple = PhotoEditState.fromJsonOrDefaults(
                savedTriple.editStateJson, savedTriple.filterName, savedTriple.formatName, savedTriple.frameStyleName, savedTriple.caption
            )
            assertTrue("Triple Shot strip must auto-enable signature", parsedTriple.signatureWatermark.enabled)
            assertEquals(SignatureWatermarkConfig.DEFAULT, parsedTriple.signatureWatermark)
        } finally {
            db.close()
            File(app.filesDir, "photos").deleteRecursively()
        }
    }

    @Test
    fun dynamicIslandInitialPostCapturePreviewImmediatelyDisplaysSignatureInFramedAndStandardModes() {
        val sampleBmp = createSolidPhoto(320, 400, Color.rgb(62, 86, 114))
        try {
            // 1. Classic Polaroid initial post-capture preview shows framed signature overlay immediately
            composeTestRule.setContent {
                SnaporaTheme {
                    val density = LocalDensity.current
                    val wPx = with(density) { 360.dp.roundToPx() }
                    val hPx = with(density) { 640.dp.roundToPx() }
                    val metrics = CutoutGeometryCalculator.compute(
                        screenWidthPx = wPx,
                        screenHeightPx = hPx,
                        statusBarHeightPx = with(density) { 28.dp.roundToPx() },
                        density = density.density,
                        topCutoutRects = listOf(Rect(wPx / 2 - 14, 12, wPx / 2 + 14, 40))
                    )
                    Box(modifier = Modifier.size(360.dp, 640.dp)) {
                        DynamicIslandPolaroidOverlay(
                            metrics = metrics,
                            session = DynamicIslandSession(
                                stage = DynamicIslandStage.COMPLETED,
                                format = PhotoFormat.CLASSIC_POLAROID,
                                previewBitmap = sampleBmp,
                                developProgress = 1f,
                                signatureWatermark = SignatureWatermarkConfig.DEFAULT
                            ),
                            cameraReady = true,
                            isPaused = false,
                            onEjectionFinished = {},
                            onSkipDevelopment = {},
                            onCaptionChanged = {},
                            onSave = {},
                            onEdit = {},
                            onShare = {},
                            onRetake = {},
                            previewInitialEjectionProgress = 1f,
                            previewInitialExpandProgress = 1f
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("island_framed_signature_overlay").assertIsDisplayed()
        } finally {
            sampleBmp.recycle()
        }
    }

    @Test
    fun dynamicIslandInitialPostCapturePreviewImmediatelyDisplaysBorderlessSignatureInStandardMode() {
        val sampleBmp = createSolidPhoto(360, 480, Color.rgb(62, 86, 114))
        try {
            composeTestRule.setContent {
                SnaporaTheme {
                    val density = LocalDensity.current
                    val wPx = with(density) { 360.dp.roundToPx() }
                    val hPx = with(density) { 640.dp.roundToPx() }
                    val metrics = CutoutGeometryCalculator.compute(
                        screenWidthPx = wPx,
                        screenHeightPx = hPx,
                        statusBarHeightPx = with(density) { 28.dp.roundToPx() },
                        density = density.density,
                        topCutoutRects = listOf(Rect(wPx / 2 - 14, 12, wPx / 2 + 14, 40))
                    )
                    Box(modifier = Modifier.size(360.dp, 640.dp)) {
                        DynamicIslandPolaroidOverlay(
                            metrics = metrics,
                            session = DynamicIslandSession(
                                stage = DynamicIslandStage.COMPLETED,
                                format = PhotoFormat.STANDARD_PHOTO,
                                previewBitmap = sampleBmp,
                                developProgress = 1f,
                                signatureWatermark = SignatureWatermarkConfig.DEFAULT
                            ),
                            cameraReady = true,
                            isPaused = false,
                            onEjectionFinished = {},
                            onSkipDevelopment = {},
                            onCaptionChanged = {},
                            onSave = {},
                            onEdit = {},
                            onShare = {},
                            onRetake = {},
                            previewInitialEjectionProgress = 1f,
                            previewInitialExpandProgress = 1f
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("island_borderless_signature_overlay").assertIsDisplayed()
        } finally {
            sampleBmp.recycle()
        }
    }

    @Test
    fun posterFramesAllowEditableTextStrictlyOnPostcardAndArtPrintOnly() {
        val posterFrames = PrintFrameRegistry.framesForCategory(PrintFrameCategory.POSTER)
        assertEquals(8, posterFrames.size)

        val editableFrames = PrintFrameRegistry.allFrames.filter { it.hasEditableText }
        assertEquals(
            setOf(PrintFrameRegistry.POSTER_POSTCARD_ID, PrintFrameRegistry.POSTER_ART_PRINT_ID),
            editableFrames.map { it.id }.toSet()
        )

        // Verify Postcard has exactly 2 slots replacing "Italy" and "ITALY"
        val postcard = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_POSTCARD_ID)
        assertEquals(
            listOf(
                PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY,
                PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY
            ),
            postcard.editableTextSlots.map { it.id }
        )
        assertEquals("Italy", postcard.editableTextSlots[0].defaultText)
        assertEquals("ITALY", postcard.editableTextSlots[1].defaultText)

        // Verify Art Print has exactly 1 slot replacing "ITALIAN SUMMER"
        val artPrint = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_ART_PRINT_ID)
        assertEquals(listOf(PrintFrameRegistry.ART_PRINT_TITLE_KEY), artPrint.editableTextSlots.map { it.id })
        assertEquals("ITALIAN SUMMER", artPrint.editableTextSlots[0].defaultText)

        // All other 6 poster frames must remain strictly non-editable
        val fixedPosterIds = listOf(
            PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID,
            PrintFrameRegistry.POSTER_FILM_STRIP_ID,
            PrintFrameRegistry.POSTER_POLAROID_STACK_ID,
            PrintFrameRegistry.POSTER_FILM_POSTER_ID,
            PrintFrameRegistry.POSTER_SCRAPBOOK_ID,
            PrintFrameRegistry.POSTER_VINTAGE_CINEMA_ID
        )
        fixedPosterIds.forEach { id ->
            val def = PrintFrameRegistry.findById(id)
            assertFalse("Poster frame $id must have fixed non-editable text", def.hasEditableText)
            assertTrue(def.editableTextSlots.isEmpty())
        }
    }

    @Test
    fun all8PosterFramesRenderCleanlyAcrossAllFormatsAndThumbnails() = runBlocking {
        val renderer = PrintFrameRenderer(app)
        val thumbCache = FrameThumbnailCache(renderer)
        val photo = createSolidPhoto(300, 360, Color.rgb(112, 134, 152))
        try {
            val posterFrames = PrintFrameRegistry.framesForCategory(PrintFrameCategory.POSTER)
            for (frame in posterFrames) {
                for (format in PhotoFormat.entries) {
                    val state = PhotoEditState(
                        format = format,
                        frameStyle = frame.legacyFrameStyle,
                        frameCustomization = FrameCustomizationState(
                            frameId = frame.id,
                            addFrameToStandard = (format == PhotoFormat.STANDARD_PHOTO)
                        ),
                        signatureWatermark = SignatureWatermarkConfig.DEFAULT
                    )
                    val out = renderer.composeSinglePrint(photo, state)
                    try {
                        if (frame.isFullBleedPoster) {
                            assertEquals("Full-bleed poster ${frame.id} on $format must keep photo width", photo.width, out.width)
                            assertEquals("Full-bleed poster ${frame.id} on $format must keep photo height", photo.height, out.height)
                        } else {
                            assertTrue("Poster ${frame.id} on $format must expand width", out.width > photo.width)
                            assertTrue("Poster ${frame.id} on $format must expand height", out.height > photo.height)
                        }
                    } finally {
                        out.recycle()
                    }
                }

                // Also verify lazy preview thumbnail rendering for every poster frame
                val thumb = thumbCache.getFrameThumbnail(
                    definition = frame,
                    sourceKey = "poster_thumb_test",
                    sourceBitmap = photo,
                    format = PhotoFormat.CLASSIC_POLAROID
                )
                assertNotNull("Thumbnail for ${frame.id} must render cleanly", thumb)
                if (frame.isFullBleedPoster) {
                    assertTrue(thumb!!.width >= 84 && thumb.height > 84)
                } else {
                    assertTrue(thumb!!.width > 84 && thumb.height > 84)
                }
            }
            thumbCache.trimCaches()
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }

    @Test
    fun postcardAndArtPrintCustomTextRendersDistinctlySupportsUnicodeAndSerializesSafely() {
        val renderer = PrintFrameRenderer(app)
        val photo = createSolidPhoto(320, 320, Color.rgb(108, 128, 146))
        try {
            fun countPixelDiffs(a: Bitmap, b: Bitmap): Int {
                assertEquals(a.width, b.width)
                assertEquals(a.height, b.height)
                var diffs = 0
                for (y in 0 until a.height) {
                    for (x in 0 until a.width) {
                        if (a.getPixel(x, y) != b.getPixel(x, y)) diffs++
                    }
                }
                return diffs
            }

            // 1. Postcard: default ("Italy"/"ITALY") vs custom ("Kolkata"/"INDIA") & long/Unicode text
            val postcardDefault = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.POSTER_POSTCARD_ID),
                signatureWatermark = SignatureWatermarkConfig.DEFAULT
            )
            val postcardCustom = postcardDefault.copy(
                frameCustomization = postcardDefault.frameCustomization.copy(
                    customTextValues = mapOf(
                        PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY to "Kolkata",
                        PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY to "INDIA"
                    )
                )
            )
            val postcardUnicode = postcardDefault.copy(
                frameCustomization = postcardDefault.frameCustomization.copy(
                    customTextValues = mapOf(
                        PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY to "San Francisco • 東京",
                        PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY to "JAPAN"
                    )
                )
            )

            val bmpPostcardDef = renderer.composeSinglePrint(photo, postcardDefault)
            val bmpPostcardCustom = renderer.composeSinglePrint(photo, postcardCustom)
            val bmpPostcardUnicode = renderer.composeSinglePrint(photo, postcardUnicode)
            try {
                val postcardDiffs = countPixelDiffs(bmpPostcardDef, bmpPostcardCustom)
                assertTrue(
                    "Postcard bitmap must visibly update when destination/stamp text changes (diffs=$postcardDiffs)",
                    postcardDiffs > 25
                )
                assertEquals(bmpPostcardDef.width, bmpPostcardUnicode.width)
                assertEquals(bmpPostcardDef.height, bmpPostcardUnicode.height)
            } finally {
                bmpPostcardDef.recycle()
                bmpPostcardCustom.recycle()
                bmpPostcardUnicode.recycle()
            }

            // 2. Art Print: default ("ITALIAN SUMMER") vs custom ("MEGHALAYA VIBES") & long multi-word Unicode
            val artDefault = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.POSTER_ART_PRINT_ID),
                signatureWatermark = SignatureWatermarkConfig.DEFAULT
            )
            val artCustom = artDefault.copy(
                frameCustomization = artDefault.frameCustomization.copy(
                    customTextValues = mapOf(
                        PrintFrameRegistry.ART_PRINT_TITLE_KEY to "MEGHALAYA VIBES"
                    )
                )
            )
            val artLongUnicode = artDefault.copy(
                frameCustomization = artDefault.frameCustomization.copy(
                    customTextValues = mapOf(
                        PrintFrameRegistry.ART_PRINT_TITLE_KEY to "A VERY LONG MONSOON MEMORY • মেঘালয়"
                    )
                )
            )

            val bmpArtDef = renderer.composeSinglePrint(photo, artDefault)
            val bmpArtCustom = renderer.composeSinglePrint(photo, artCustom)
            val bmpArtLong = renderer.composeSinglePrint(photo, artLongUnicode)
            try {
                val artDiffs = countPixelDiffs(bmpArtDef, bmpArtCustom)
                assertTrue(
                    "Art Print bitmap must visibly update when headline text changes (diffs=$artDiffs)",
                    artDiffs > 25
                )
                assertEquals(bmpArtDef.width, bmpArtLong.width)
                assertEquals(bmpArtDef.height, bmpArtLong.height)
            } finally {
                bmpArtDef.recycle()
                bmpArtCustom.recycle()
                bmpArtLong.recycle()
            }

            // 3. JSON round-trip preserves customTextValues cleanly
            val serialized = postcardCustom.toJson()
            val restored = PhotoEditState.fromJsonOrDefaults(
                json = serialized,
                fallbackFilterName = "natural",
                fallbackFormatName = PhotoFormat.CLASSIC_POLAROID.name,
                fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                fallbackCaption = ""
            )
            assertEquals(PrintFrameRegistry.POSTER_POSTCARD_ID, restored.frameCustomization.frameId)
            assertEquals("Kolkata", restored.frameCustomization.customTextValues[PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY])
            assertEquals("INDIA", restored.frameCustomization.customTextValues[PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY])
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }

    @Test
    fun editorViewModelUpdatesPostcardAndArtPrintTextPersistsOnSaveAndResetsCleanly() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = PolaroidImageProcessor(app)
        val photoRepo = PhotoRepository(app, db.photoDao(), processor)
        val settingsRepo = SettingsRepository(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }

        try {
            val file = photoRepo.createTempCaptureFile()
            val bmp = createSolidPhoto(320, 400, Color.rgb(94, 120, 140))
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bmp.recycle()
            val originalSize = file.length()

            val savedPhoto = photoRepo.saveCapturedPhoto(
                originalFile = file,
                format = PhotoFormat.CLASSIC_POLAROID,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "",
                showDateStamp = true,
                autoExportToGallery = false
            ).getOrThrow()

            val vm = EditorViewModel(savedPhoto.id, photoRepo, processor, sound, settingsRepository = settingsRepo)
            withTimeout(5_000L) {
                while (vm.uiState.value.isLoading) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }

            // Select Postcard frame -> edit destination "Kolkata" -> stamp auto-syncs to "KOLKATA"
            val postcardDef = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_POSTCARD_ID)
            vm.selectPrintFrame(postcardDef)
            assertEquals(PrintFrameCategory.POSTER, vm.uiState.value.activeFrameCategory)

            vm.updateFrameEditableText(PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY, "Kolkata")
            val placeSlot = postcardDef.editableTextSlots[0]
            val stampSlot = postcardDef.editableTextSlots[1]
            assertEquals("Kolkata", vm.uiState.value.editState.frameCustomization.resolvedEditableText(placeSlot))
            assertEquals("KOLKATA", vm.uiState.value.editState.frameCustomization.resolvedEditableText(stampSlot))

            // Edit stamp independently to "INDIA" -> destination remains "Kolkata"
            vm.updateFrameEditableText(PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY, "INDIA")
            assertEquals("Kolkata", vm.uiState.value.editState.frameCustomization.resolvedEditableText(placeSlot))
            assertEquals("INDIA", vm.uiState.value.editState.frameCustomization.resolvedEditableText(stampSlot))
            assertTrue(vm.uiState.value.editState.frameCustomization.hasCustomTextChanges(postcardDef))

            // Save edited photo and reload -> custom text persists while raw file is untouched
            var didSave = false
            vm.saveEdits { didSave = true }
            withTimeout(5_000L) {
                while (!didSave) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertTrue(didSave)
            assertEquals("Original raw capture must never be modified", originalSize, file.length())

            val reloaded = photoRepo.getById(savedPhoto.id)!!
            val parsedReloaded = PhotoEditState.fromJsonOrDefaults(
                reloaded.editStateJson, reloaded.filterName, reloaded.formatName, reloaded.frameStyleName, reloaded.caption
            )
            assertEquals("Kolkata", parsedReloaded.frameCustomization.resolvedEditableText(placeSlot))
            assertEquals("INDIA", parsedReloaded.frameCustomization.resolvedEditableText(stampSlot))

            // Reset Text restores default "Italy" and "ITALY"
            vm.resetFrameEditableText()
            assertEquals("Italy", vm.uiState.value.editState.frameCustomization.resolvedEditableText(placeSlot))
            assertEquals("ITALY", vm.uiState.value.editState.frameCustomization.resolvedEditableText(stampSlot))
            assertFalse(vm.uiState.value.editState.frameCustomization.hasCustomTextChanges(postcardDef))
        } finally {
            db.close()
            File(app.filesDir, "photos").deleteRecursively()
        }
    }

    @Test
    fun framesToolPanelShowsEditableTextControlsConditionallyForPostcardAndArtPrintOnly() {
        var activeEditState = PhotoEditState(
            format = PhotoFormat.CLASSIC_POLAROID,
            frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID)
        )
        val stateHolder = androidx.compose.runtime.mutableStateOf(activeEditState)

        composeTestRule.setContent {
            SnaporaTheme {
                FramesToolPanel(
                    editState = stateHolder.value,
                    activeCategory = PrintFrameCategory.POSTER,
                    frameThumbnailCache = null,
                    sourceKey = "ui_test_poster",
                    sourceBitmap = null,
                    onSelectCategory = {},
                    onSelectFrame = { def ->
                        stateHolder.value = stateHolder.value.copy(
                            frameCustomization = stateHolder.value.frameCustomization.copy(frameId = def.id)
                        )
                    },
                    onSelectFormat = {},
                    onSelectStandardRatio = {},
                    onToggleAddFrameToStandard = {},
                    onSetCustomBorderColor = {},
                    onUpdateBorderThicknessLive = {},
                    onUpdateCornerRadiusLive = {},
                    onUpdateTextureIntensityLive = {},
                    onFinishSliderDrag = {},
                    onToggleMemoryArea = {},
                    onCaptionChange = {},
                    onToggleDateStamp = {},
                    onResetToOriginalWhite = {},
                    onUpdateFrameEditableText = { slotId, value ->
                        val nextMap = stateHolder.value.frameCustomization.customTextValues + (slotId to value)
                        stateHolder.value = stateHolder.value.copy(
                            frameCustomization = stateHolder.value.frameCustomization.copy(customTextValues = nextMap)
                        )
                    },
                    onResetFrameEditableText = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Magazine Cover (fixed text) must NOT render editable text panel
        composeTestRule.onNodeWithTag("editor_frame_cat_poster").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_poster_editable_text_panel").assertDoesNotExist()

        // 2. Switching to Postcard shows editable text panel with BOTH destination & stamp inputs
        composeTestRule.runOnIdle {
            stateHolder.value = stateHolder.value.copy(
                frameCustomization = FrameCustomizationState(
                    frameId = PrintFrameRegistry.POSTER_POSTCARD_ID,
                    customTextValues = mapOf(PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY to "Japan")
                )
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_poster_editable_text_panel").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_poster_text_input_${PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_poster_text_input_${PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_poster_reset_text_button").assertIsDisplayed()

        // 3. Switching to Art Print shows editable headline input only
        composeTestRule.runOnIdle {
            stateHolder.value = stateHolder.value.copy(
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.POSTER_ART_PRINT_ID)
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_poster_editable_text_panel").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_poster_text_input_${PrintFrameRegistry.ART_PRINT_TITLE_KEY}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_poster_text_input_${PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY}").assertDoesNotExist()

        // 4. Switching to Scrapbook (fixed text) hides editable text panel again
        composeTestRule.runOnIdle {
            stateHolder.value = stateHolder.value.copy(
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.POSTER_SCRAPBOOK_ID)
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_poster_editable_text_panel").assertDoesNotExist()
    }
}
