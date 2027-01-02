package com.example

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.CaptionFontStyle
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StandardAspectRatio
import com.example.frame.FrameCustomizationState
import com.example.frame.FrameDecorationStyle
import com.example.frame.FrameTextureStyle
import com.example.frame.FrameThumbnailCache
import com.example.frame.PrintFrameCategory
import com.example.frame.PrintFrameRegistry
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignaturePosition
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
import com.example.ui.editor.EditorSaveCheckButton
import com.example.ui.editor.FramesToolPanel
import com.example.ui.theme.SnaporaTheme
import com.example.update.UpdateConstants
import com.example.update.VersionComparator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Comprehensive regression & visual-fidelity test suite for RetroGrade v1.3.5:
 * Torn Memories Vintage Paper Frame.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TornMemoriesFrameV135Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun createTestScenePhoto(width: Int = 600, height: Int = 600): Bitmap {
        val bmp = createBitmap(width, height)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(
                    Color.rgb(74, 128, 178),
                    Color.rgb(188, 152, 114),
                    Color.rgb(66, 98, 72)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return bmp
    }

    @Test
    fun registryIncludesTornMemoriesInVintageWhilePreservingAll20ExistingFramesInExactOrder() {
        val all = PrintFrameRegistry.allFrames
        assertEquals("RetroGrade v1.3.5 must contain exactly 21 built-in frames", 21, all.size)
        assertEquals(21, all.map { it.id }.toSet().size)

        val torn = PrintFrameRegistry.findById(PrintFrameRegistry.TORN_MEMORIES_ID)
        assertEquals("torn_memories", torn.id)
        assertEquals("Torn Memories", torn.name)
        assertEquals("Torn Memories", torn.shortName)
        assertEquals(PrintFrameCategory.VINTAGE, torn.category)
        assertEquals(FrameTextureStyle.TORN_MEMORIES_PAPER, torn.textureStyle)
        assertEquals(FrameDecorationStyle.TORN_MEMORIES_EDGE, torn.decorationStyle)
        assertTrue(torn.hasTornBottomEdge)
        assertTrue(torn.supportsMemoryArea)
        assertTrue(torn.defaultShowMemoryArea)

        val vintageIds = PrintFrameRegistry.framesForCategory(PrintFrameCategory.VINTAGE).map { it.id }
        assertEquals(
            listOf(
                PrintFrameRegistry.AGED_POLAROID_ID,
                PrintFrameRegistry.VINTAGE_PAPER_ID,
                PrintFrameRegistry.RETRO_BLACK_ID,
                PrintFrameRegistry.FILM_NEGATIVE_ID,
                PrintFrameRegistry.OLD_POSTCARD_ID,
                PrintFrameRegistry.TORN_MEMORIES_ID
            ),
            vintageIds
        )

        // All 30 film presets remain untouched
        assertEquals(30, PresetRegistry.allPresets.size)
    }

    @Test
    fun offlineDrawableAssetsLoadCleanlyWithTrueAlphaTransparencyAndIrregularSilhouette() {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val paperTile = BitmapFactory.decodeResource(
            app.resources,
            R.drawable.frame_torn_memories_paper_tile,
            opts
        )
        val bottomEdge = BitmapFactory.decodeResource(
            app.resources,
            R.drawable.frame_torn_memories_bottom_edge,
            opts
        )
        assertNotNull("Bundled aged paper tile must load offline", paperTile)
        assertNotNull("Bundled torn bottom edge strip must load offline", bottomEdge)
        try {
            assertEquals(480, paperTile!!.width)
            assertEquals(480, paperTile.height)
            assertEquals(1390, bottomEdge!!.width)
            assertEquals(180, bottomEdge.height)
            assertTrue("Torn bottom edge strip must carry alpha channel", bottomEdge.hasAlpha())

            // Verify bottom corners are transparent (alpha == 0) while intact upper-middle strip is opaque
            assertEquals(0, Color.alpha(bottomEdge[4, bottomEdge.height - 1]))
            assertEquals(0, Color.alpha(bottomEdge[bottomEdge.width - 5, bottomEdge.height - 1]))
            assertEquals(255, Color.alpha(bottomEdge[bottomEdge.width / 2, 60]))

            // Verify bottom silhouette varies organically across width (non-flat, non-constant)
            val bottomProfile = mutableListOf<Int>()
            for (x in 20 until bottomEdge.width - 20 step 25) {
                var lastOpaqueY = -1
                for (y in 40 until bottomEdge.height) {
                    if (Color.alpha(bottomEdge[x, y]) >= 128) {
                        lastOpaqueY = y
                    }
                }
                bottomProfile.add(lastOpaqueY)
            }
            val relief = (bottomProfile.maxOrNull() ?: 0) - (bottomProfile.minOrNull() ?: 0)
            assertTrue(
                "Torn silhouette must exhibit natural vertical irregularity (relief=$relief px)",
                relief >= 25
            )
            // Ensure it is NOT a symmetric mirror pattern
            val leftHalf = bottomProfile.take(bottomProfile.size / 2)
            val rightHalfReversed = bottomProfile.takeLast(bottomProfile.size / 2).reversed()
            val asymmetricDiff = leftHalf.zip(rightHalfReversed).sumOf { (a, b) -> abs(a - b) }
            assertTrue(
                "Torn edge silhouette must be naturally asymmetric (diff=$asymmetricDiff)",
                asymmetricDiff > 40
            )
        } finally {
            paperTile?.recycle()
            bottomEdge?.recycle()
        }
    }

    @Test
    fun renderedTornMemoriesPrintHasAuthenticAgedPaperTrueTransparencyAndUndistortedPhotoWindow() {
        val renderer = PrintFrameRenderer(app)
        val scene = createTestScenePhoto(600, 600)
        val editState = PhotoEditState(
            format = PhotoFormat.CLASSIC_POLAROID,
            frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.TORN_MEMORIES_ID),
            signatureWatermark = SignatureWatermarkConfig.DISABLED,
            caption = "",
            showDateStamp = false
        )
        val metrics = renderer.resolveMetrics(scene.width, scene.height, editState)
        val rendered = renderer.composeSinglePrint(scene, editState)
        try {
            assertEquals(metrics.totalWidthPx, rendered.width)
            assertEquals(metrics.totalHeightPx, rendered.height)
            assertTrue("Rendered Torn Memories bitmap must preserve alpha channel", rendered.hasAlpha())

            // 1. Top, left, right borders are straight, opaque, and aged ivory-beige (~#E2D4C5)
            val topSample = rendered[rendered.width / 2, metrics.topBorderPx / 2]
            val leftSample = rendered[metrics.sideBorderPx / 2, rendered.height / 3]
            val rightSample = rendered[rendered.width - metrics.sideBorderPx / 2, rendered.height / 3]
            for (sample in listOf(topSample, leftSample, rightSample)) {
                assertEquals("Top/side paper borders must be opaque", 255, Color.alpha(sample))
                val r = Color.red(sample)
                val g = Color.green(sample)
                val b = Color.blue(sample)
                assertTrue("Warm aged paper red channel expected ~195-248, got $r", r in 195..248)
                assertTrue("Warm aged paper green channel expected ~180-238, got $g", g in 180..238)
                assertTrue("Warm aged paper blue channel expected ~165-225, got $b", b in 165..225)
                assertTrue("Aged paper must retain warm ivory hue (R >= G >= B)", r >= g && g >= b)
            }

            // 2. Inner photo window pixels match source photo cleanly without stretching or distortion
            val innerCenterX = metrics.sideBorderPx + scene.width / 2
            val innerCenterY = metrics.topBorderPx + scene.height / 2
            val renderedCenter = rendered[innerCenterX, innerCenterY]
            val sourceCenter = scene[scene.width / 2, scene.height / 2]
            assertTrue(abs(Color.red(renderedCenter) - Color.red(sourceCenter)) <= 2)
            assertTrue(abs(Color.green(renderedCenter) - Color.green(sourceCenter)) <= 2)
            assertTrue(abs(Color.blue(renderedCenter) - Color.blue(sourceCenter)) <= 2)

            // 3. Exterior below torn bottom edge is genuinely transparent (alpha == 0), NOT white!
            var transparentCount = 0
            val bottomBandStartY = (rendered.height - metrics.totalWidthPx * 0.08f).toInt()
                .coerceIn(0, rendered.height - 1)
            for (y in bottomBandStartY until rendered.height) {
                for (x in 0 until rendered.width step 4) {
                    if (Color.alpha(rendered[x, y]) == 0) {
                        transparentCount++
                    }
                }
            }
            assertTrue(
                "Torn Memories must have genuine transparent exterior pixels below torn edge (found $transparentCount)",
                transparentCount > 150
            )
            // Bottom-left and bottom-right corners outside the torn silhouette must be transparent
            assertEquals(0, Color.alpha(rendered[2, rendered.height - 1]))
            assertEquals(0, Color.alpha(rendered[rendered.width - 3, rendered.height - 1]))

            // 4. Intact bottom paper area above the tear ridge is solid opaque aged paper
            val intactBottomMidY = metrics.topBorderPx + scene.height + (metrics.bottomBorderPx * 0.35f).toInt()
            assertEquals(255, Color.alpha(rendered[rendered.width / 2, intactBottomMidY]))
        } finally {
            scene.recycle()
            rendered.recycle()
            renderer.trimCaches()
        }
    }

    @Test
    fun compatibleWithAll30PresetsIncluding4LightLeaksWithoutBorderBleed() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val scene = createTestScenePhoto(400, 400)
        try {
            // Verify all 4 Light Leak presets + representative built-in presets render cleanly
            val lightLeakIds = listOf(
                "light_leak_soft_amber_haze",
                "light_leak_sun_flare",
                "light_leak_golden_edge",
                "light_leak_amber_torch"
            )
            val baseEditState = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                presetId = "p600_natural",
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.TORN_MEMORIES_ID),
                signatureWatermark = SignatureWatermarkConfig.DISABLED
            )
            val baselinePrint = processor.renderFinalPrint(scene, baseEditState, 1700000000000L)
            try {
                for (presetId in lightLeakIds) {
                    val preset = PresetRegistry.findById(presetId)
                    val llState = baseEditState.copy(
                        presetId = preset.id,
                        filter = preset.legacyFilter
                    )
                    val llPrint = processor.renderFinalPrint(scene, llState, 1700000000000L)
                    try {
                        assertEquals(baselinePrint.width, llPrint.width)
                        assertEquals(baselinePrint.height, llPrint.height)
                        // Border pixel at top-right margin must be identical (zero light leak bleed onto paper!)
                        val borderX = llPrint.width - 12
                        val borderY = 12
                        assertEquals(
                            "Light leak preset $presetId must NOT bleed onto Torn Memories paper border",
                            baselinePrint[borderX, borderY],
                            llPrint[borderX, borderY]
                        )
                        // Transparent exterior below torn edge remains untouched (alpha == 0)
                        assertEquals(0, Color.alpha(llPrint[2, llPrint.height - 1]))
                        assertEquals(0, Color.alpha(llPrint[llPrint.width - 3, llPrint.height - 1]))
                    } finally {
                        llPrint.recycle()
                    }
                }
            } finally {
                baselinePrint.recycle()
            }

            // Confirm all 30 presets resolve cleanly with Torn Memories without crashing
            val smallScene = createTestScenePhoto(120, 120)
            try {
                for (preset in PresetRegistry.allPresets) {
                    val st = baseEditState.copy(presetId = preset.id, filter = preset.legacyFilter)
                    val out = processor.renderFinalPrint(smallScene, st, 1700000000000L)
                    assertTrue(out.width > smallScene.width && out.height > smallScene.height)
                    out.recycle()
                }
            } finally {
                smallScene.recycle()
            }
        } finally {
            scene.recycle()
        }
    }

    @Test
    fun allThreeCaptionFontsAndWatermarkStayStrictlyAboveTornEdgeWithoutOverlap() {
        val renderer = PrintFrameRenderer(app)
        val scene = createTestScenePhoto(600, 600)
        try {
            val baseState = PhotoEditState(
                format = PhotoFormat.SQUARE_INSTANT,
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.TORN_MEMORIES_ID),
                signatureWatermark = SignatureWatermarkConfig.DISABLED,
                caption = ""
            )
            val blankPrint = renderer.composeSinglePrint(scene, baseState)
            val metrics = renderer.resolveMetrics(scene.width, scene.height, baseState)
            val tornZoneTopY = (blankPrint.height - (blankPrint.width * (144f / 1390f)).toInt())
                .coerceIn(0, blankPrint.height - 1)
            val photoBottomY = metrics.topBorderPx + scene.height

            try {
                for (fontStyle in CaptionFontStyle.entries) {
                    val withCaptionAndWatermark = baseState.copy(
                        caption = "Autumn in Kyoto, 1996",
                        captionFontStyle = fontStyle,
                        signatureWatermark = SignatureWatermarkConfig(
                            enabled = true,
                            position = SignaturePosition.BOTTOM_RIGHT
                        ),
                        showDateStamp = true
                    )
                    val rendered = renderer.composeSinglePrint(scene, withCaptionAndWatermark)
                    try {
                        // 1. Caption & watermark ink must be visibly drawn inside the intact bottom paper band
                        var intactInkPixels = 0
                        for (y in (photoBottomY + 6) until (tornZoneTopY - 2)) {
                            for (x in metrics.sideBorderPx until (rendered.width - metrics.sideBorderPx) step 2) {
                                if (rendered[x, y] != blankPrint[x, y]) {
                                    intactInkPixels++
                                }
                            }
                        }
                        assertTrue(
                            "Caption (${fontStyle.name}) + watermark must render inside intact bottom paper (diff=$intactInkPixels)",
                            intactInkPixels > 120
                        )

                        // 2. Torn bottom edge zone & transparent exterior must remain completely unpolluted
                        var tornZoneDiffPixels = 0
                        for (y in (tornZoneTopY + 4) until rendered.height) {
                            for (x in 0 until rendered.width step 2) {
                                if (rendered[x, y] != blankPrint[x, y]) {
                                    tornZoneDiffPixels++
                                }
                            }
                        }
                        assertEquals(
                            "Caption (${fontStyle.name}) and watermark must NEVER draw over the torn bottom edge",
                            0,
                            tornZoneDiffPixels
                        )
                    } finally {
                        rendered.recycle()
                    }
                }
            } finally {
                blankPrint.recycle()
            }
        } finally {
            scene.recycle()
            renderer.trimCaches()
        }
    }

    @Test
    fun supportsAllPhotoFormatsAndThumbnailCacheCleanly() = runBlocking {
        val renderer = PrintFrameRenderer(app)
        val cache = FrameThumbnailCache(renderer)
        val scene = createTestScenePhoto(320, 320)
        val tornDef = PrintFrameRegistry.findById(PrintFrameRegistry.TORN_MEMORIES_ID)
        try {
            val singleFormats = listOf(
                PhotoFormat.CLASSIC_POLAROID,
                PhotoFormat.SQUARE_INSTANT,
                PhotoFormat.MINI_POLAROID,
                PhotoFormat.STANDARD_PHOTO
            )
            for (fmt in singleFormats) {
                val state = PhotoEditState(
                    format = fmt,
                    standardAspectRatio = StandardAspectRatio.RATIO_3_4,
                    frameCustomization = FrameCustomizationState(
                        frameId = PrintFrameRegistry.TORN_MEMORIES_ID,
                        addFrameToStandard = (fmt == PhotoFormat.STANDARD_PHOTO)
                    ),
                    caption = "Memories"
                )
                val out = renderer.composeSinglePrint(scene, state)
                try {
                    assertTrue(out.width > scene.width && out.height > scene.height)
                    assertEquals(
                        "Format $fmt with Torn Memories must retain transparent torn bottom corner",
                        0,
                        Color.alpha(out[2, out.height - 1])
                    )
                } finally {
                    out.recycle()
                }

                // Frame thumbnail renders cleanly with alpha
                val thumb = cache.getFrameThumbnail(tornDef, "v135_test", scene, fmt)
                assertNotNull("Thumbnail for $fmt must render", thumb)
                assertTrue(thumb!!.hasAlpha())
            }

            // 3-panel Vertical Strip also renders cleanly with transparent torn bottom
            val stripState = PhotoEditState(
                format = PhotoFormat.VERTICAL_STRIP,
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.TORN_MEMORIES_ID),
                caption = "Photobooth"
            )
            val strip = renderer.composeVerticalStrip(
                panels = listOf(scene, scene, scene),
                panelColorFilters = listOf(null, null, null),
                editState = stripState
            )
            try {
                assertEquals(0, Color.alpha(strip[2, strip.height - 1]))
                assertEquals(0, Color.alpha(strip[strip.width - 3, strip.height - 1]))
            } finally {
                strip.recycle()
            }
        } finally {
            cache.trimCaches()
            renderer.trimCaches()
            scene.recycle()
        }
    }

    @Test
    fun repositoryPersistsTornMemoriesAsLosslessTransparentPngAndRestoresStateAndShareMimeType() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = PolaroidImageProcessor(app)
        val repo = PhotoRepository(app, db.photoDao(), processor)

        val photosDir = File(app.filesDir, "retrograde_photos").apply { mkdirs() }
        val origFile = File(photosDir, "orig_v135_torn_test.jpg")
        val initRenderedFile = File(photosDir, "print_v135_torn_init.jpg")
        val scene = createTestScenePhoto(480, 480)
        try {
            FileOutputStream(origFile).use { scene.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            FileOutputStream(initRenderedFile).use { scene.compress(Bitmap.CompressFormat.JPEG, 95, it) }

            val initialEntity = PhotoEntity(
                originalPath = origFile.absolutePath,
                renderedPath = initRenderedFile.absolutePath,
                caption = "",
                formatName = PhotoFormat.CLASSIC_POLAROID.name,
                frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                filterName = "p600_natural",
                createdAt = 1700000000000L,
                updatedAt = 1700000000000L,
                width = 480,
                height = 480,
                editStateJson = PhotoEditState().toJson()
            )
            val id = db.photoDao().insert(initialEntity)

            // 1. Save with Torn Memories -> must produce lossless .png preserving alpha transparency
            val tornState = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                presetId = "light_leak_golden_edge",
                caption = "Torn Paper Memory",
                captionFontStyle = CaptionFontStyle.ANTIQUE,
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.TORN_MEMORIES_ID),
                signatureWatermark = SignatureWatermarkConfig(enabled = true, position = SignaturePosition.BOTTOM_RIGHT)
            )
            assertTrue(repo.requiresTransparentPng(tornState))
            val savedTorn = repo.saveEditedPhoto(id, tornState).getOrThrow()
            assertTrue(
                "Saved Torn Memories print must use .png for transparency preservation: ${savedTorn.renderedPath}",
                savedTorn.renderedPath.endsWith(".png")
            )
            val decodedPng = BitmapFactory.decodeFile(
                savedTorn.renderedPath,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            )
            assertNotNull("Saved Torn Memories PNG must decode cleanly", decodedPng)
            try {
                assertTrue("Decoded PNG must preserve alpha channel", decodedPng!!.hasAlpha())
                assertEquals(
                    "Saved PNG must preserve true alpha=0 transparency below torn edge",
                    0,
                    Color.alpha(decodedPng[2, decodedPng.height - 1])
                )
                assertEquals(
                    "Saved PNG top paper border must remain fully opaque",
                    255,
                    Color.alpha(decodedPng[decodedPng.width / 2, 10])
                )
            } finally {
                decodedPng?.recycle()
            }

            // 2. Share intent uses image/png MIME type
            val pngShare = repo.buildShareIntent(savedTorn)
            assertNotNull(pngShare)
            assertEquals(Intent.ACTION_SEND, pngShare!!.action)
            assertEquals("image/png", pngShare.type)

            // 3. Reopening saved edit state restores Torn Memories + caption font + light leak preset
            val restored = PhotoEditState.fromJsonOrDefaults(
                json = savedTorn.editStateJson,
                fallbackFilterName = savedTorn.filterName,
                fallbackFormatName = savedTorn.formatName,
                fallbackFrameName = savedTorn.frameStyleName,
                fallbackCaption = savedTorn.caption
            )
            assertEquals(PrintFrameRegistry.TORN_MEMORIES_ID, restored.frameCustomization.frameId)
            assertEquals("light_leak_golden_edge", restored.presetId)
            assertEquals(CaptionFontStyle.ANTIQUE, restored.captionFontStyle)
            assertEquals("Torn Paper Memory", restored.caption)
            assertTrue(restored.signatureWatermark.enabled)

            // 4. Switching back to Original White saves as JPEG with image/jpeg (existing behavior preserved)
            val whiteState = tornState.copy(
                frameCustomization = FrameCustomizationState(frameId = PrintFrameRegistry.ORIGINAL_WHITE_ID)
            )
            assertFalse(repo.requiresTransparentPng(whiteState))
            val savedWhite = repo.saveEditedPhoto(id, whiteState).getOrThrow()
            assertTrue(savedWhite.renderedPath.endsWith(".jpg"))
            val jpgShare = repo.buildShareIntent(savedWhite)
            assertNotNull(jpgShare)
            assertEquals("image/jpeg", jpgShare!!.type)

            // Cleanup persisted files
            repo.deletePhoto(savedWhite)
        } finally {
            scene.recycle()
            origFile.delete()
            initRenderedFile.delete()
            db.close()
        }
    }

    @Test
    fun framesToolPanelDisplaysAndSelectsTornMemoriesInVintageCategoryAndPreservesSaveButton() {
        var selectedFrameId = PrintFrameRegistry.ORIGINAL_WHITE_ID
        val editState = PhotoEditState(
            format = PhotoFormat.CLASSIC_POLAROID,
            frameCustomization = FrameCustomizationState(frameId = selectedFrameId)
        )
        composeRule.setContent {
            SnaporaTheme {
                FramesToolPanel(
                    editState = editState,
                    activeCategory = PrintFrameCategory.VINTAGE,
                    frameThumbnailCache = null,
                    sourceKey = "test_v135",
                    sourceBitmap = null,
                    onSelectCategory = {},
                    onSelectFrame = { selectedFrameId = it.id },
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
                    onCaptionFontChange = {},
                    onToggleDateStamp = {},
                    onResetToOriginalWhite = {}
                )
            }
        }

        // Scroll LazyRow to Torn Memories card inside Vintage category and select it
        composeRule.onNodeWithTag("editor_frame_thumbnail_row")
            .performScrollToKey(PrintFrameRegistry.TORN_MEMORIES_ID)
        composeRule.onNodeWithTag("editor_frame_card_torn_memories")
            .assertIsDisplayed()
            .performClick()
        assertEquals(PrintFrameRegistry.TORN_MEMORIES_ID, selectedFrameId)
        composeRule.onNodeWithText("Torn Memories").assertIsDisplayed()
    }

    @Test
    fun version135MetadataAndUpgradeCompatibilityAreValid() {
        assertEquals("1.3.5", BuildConfig.VERSION_NAME)
        assertEquals(9, BuildConfig.VERSION_CODE)
        assertEquals("com.aistudio.snapora.vxkrmp", BuildConfig.APPLICATION_ID)
        assertEquals(UpdateConstants.EXPECTED_APPLICATION_ID, BuildConfig.APPLICATION_ID)

        // v1.3.4 (code 8) -> v1.3.5 (code 9) is eligible for in-place upgrade
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.4",
                installedVersionCode = 8L,
                remoteVersionName = "1.3.5",
                remoteVersionCode = 9L
            )
        )
        // Same version v1.3.5 (9) -> v1.3.5 (9) is not re-offered
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.5",
                installedVersionCode = 9L,
                remoteVersionName = "1.3.5",
                remoteVersionCode = 9L
            )
        )
        // Downgrade v1.3.5 (9) -> v1.3.4 (8) is blocked
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.5",
                installedVersionCode = 9L,
                remoteVersionName = "1.3.4",
                remoteVersionCode = 8L
            )
        )
    }

    @Test
    fun orangeIconOnlySaveCheckButtonRemainsIntact() {
        var clicked = false
        composeRule.setContent {
            SnaporaTheme {
                EditorSaveCheckButton(enabled = true, isSaving = false, onClick = { clicked = true })
            }
        }
        composeRule.onNodeWithTag("editor_save_button").assertIsDisplayed().performClick()
        assertTrue(clicked)
    }
}
