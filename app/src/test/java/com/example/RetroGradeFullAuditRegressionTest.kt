package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.camera.CameraFacingKind
import com.example.camera.CameraRoutingMode
import com.example.camera.LensCapabilities
import com.example.camera.LensType
import com.example.camera.LensVerificationState
import com.example.camera.LensVerificationStatus
import com.example.camera.PhysicalCameraLens
import com.example.camera.PhysicalCameraVerifier
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.CropPreset
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.imaging.AnalogGradingEngine
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * End-to-end audit regression and stress test suite verifying:
 * 1. EXIF orientation resolution without double-rotation + metadata propagation to rendered prints
 * 2. Path-traversal confinement on file deletion / discard
 * 3. Safe orphan .tmp cleanup age window
 * 4. In-place AnalogGradingEngine pixel parity and performance
 * 5. Vertical Strip aspect-ratio fidelity under varied crop presets
 * 6. Stress test for rapid preset switching & repeated capture/edit/delete cycles
 * 7. Permanent 4-frame set, legacy CLASSIC_POLAROID migration, and Room DB migrations
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RetroGradeFullAuditRegressionTest {

    private lateinit var context: Context
    private lateinit var database: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var repository: PhotoRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = PolaroidImageProcessor(context)
        repository = PhotoRepository(context, database.photoDao(), processor)
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, "photos").deleteRecursively()
        File(context.filesDir, "outside_secret.txt").delete()
    }

    @Test
    fun resolveExifOrientation_preservesHalRotatedNormalWithoutDoubleRotation() {
        // Modern OEM HAL physically rotates pixels per JPEG_ORIENTATION=90 and tags ORIENTATION_NORMAL.
        // We MUST preserve ORIENTATION_NORMAL rather than overwriting with ORIENTATION_ROTATE_90.
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            PhysicalCameraVerifier.resolveExifOrientation(
                existingHalOrientation = ExifInterface.ORIENTATION_NORMAL,
                jpegRotationDegrees = 90,
                mirrorHorizontal = false
            )
        )
        // Front camera mirror on HAL-rotated ORIENTATION_NORMAL becomes FLIP_HORIZONTAL (not TRANSPOSE).
        assertEquals(
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            PhysicalCameraVerifier.resolveExifOrientation(
                existingHalOrientation = ExifInterface.ORIENTATION_NORMAL,
                jpegRotationDegrees = 270,
                mirrorHorizontal = true
            )
        )
        // When HAL omits orientation (UNDEFINED), fall back to jpegRotationDegrees cleanly.
        assertEquals(
            ExifInterface.ORIENTATION_ROTATE_90,
            PhysicalCameraVerifier.resolveExifOrientation(
                existingHalOrientation = ExifInterface.ORIENTATION_UNDEFINED,
                jpegRotationDegrees = 90,
                mirrorHorizontal = false
            )
        )
        assertEquals(
            ExifInterface.ORIENTATION_TRANSPOSE,
            PhysicalCameraVerifier.resolveExifOrientation(
                existingHalOrientation = ExifInterface.ORIENTATION_UNDEFINED,
                jpegRotationDegrees = 90,
                mirrorHorizontal = true
            )
        )
    }

    @Test
    fun stampAndCopyCameraExifMetadata_preservesOpticalTagsAndNormalizesRenderedOrientation() {
        val rawFile = createSampleJpeg(repository.createTempCaptureFile(), 320, 240)
        // Simulate HAL writing ORIENTATION_NORMAL onto already-rotated pixels
        ExifInterface(rawFile.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            saveAttributes()
        }

        val lens = sampleLens()
        val state = LensVerificationState(
            requestedLensId = lens.id,
            requestedPhysicalId = lens.physicalCameraId,
            activePhysicalId = lens.physicalCameraId,
            reportedFocalLengthMm = 6.81f,
            reportedCropRatio = 1f,
            isVerifiedActive = true,
            silentFallbackDetected = false,
            status = LensVerificationStatus.VERIFIED_HARDWARE_LENS,
            detailMessage = "Verified"
        )

        PhysicalCameraVerifier.stampVerifiedExif(
            file = rawFile,
            lens = lens,
            captureResult = null,
            jpegRotationDegrees = 90,
            mirrorHorizontal = false,
            verificationState = state
        )

        val rawExif = ExifInterface(rawFile.absolutePath)
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            rawExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        )
        assertEquals("24", rawExif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM))
        assertEquals(1.8, rawExif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0), 0.01)
        assertTrue(rawExif.getAttribute(ExifInterface.TAG_USER_COMMENT)?.contains("RetroGrade") == true)

        // Now copy EXIF onto a newly rendered upright JPEG
        val renderedFile = File(rawFile.parentFile, "rendered_exif_test.jpg")
        createSampleJpeg(renderedFile, 320, 400)
        PhysicalCameraVerifier.copyCameraExifMetadata(rawFile, renderedFile)

        val renderedExif = ExifInterface(renderedFile.absolutePath)
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            renderedExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        )
        assertEquals("24", renderedExif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM))
        assertEquals(1.8, renderedExif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0), 0.01)
        assertEquals("RetroGrade Instant Camera", renderedExif.getAttribute(ExifInterface.TAG_SOFTWARE))
    }

    @Test
    fun photoRepository_pathConfinementBlocksTraversalAndExternalFileDeletion() = runTest {
        val outsideFile = File(context.filesDir, "outside_secret.txt").apply {
            writeText("must-not-be-deleted")
        }
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val traversalPath = File(photosDir, "../outside_secret.txt").path
        val validInsideFile = File(photosDir, "orig_valid_test.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }

        // Security assertions: reject blank, direct outside path, and `..` traversal path
        assertFalse(repository.isAllowedCapturePath(""))
        assertFalse(repository.isAllowedCapturePath(outsideFile.absolutePath))
        assertFalse(repository.isAllowedCapturePath(traversalPath))
        assertTrue(repository.isAllowedCapturePath(validInsideFile.absolutePath))

        // Attempting to discard outside or traversal paths MUST return false and leave file intact
        assertFalse(repository.discardCaptureFile(outsideFile.absolutePath))
        assertFalse(repository.discardCaptureFile(traversalPath))
        assertTrue("External file must remain untouched", outsideFile.exists())

        // Attempting to share outside or traversal paths MUST return null before invoking FileProvider
        val outsideEntity = PhotoEntity(
            id = 9001L,
            originalPath = outsideFile.absolutePath,
            renderedPath = outsideFile.absolutePath,
            caption = "External",
            formatName = PhotoFormat.SQUARE_INSTANT.name,
            frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
            filterName = FilmFilter.ORIGINAL.name,
            createdAt = 1700000000000L,
            updatedAt = 1700000000000L,
            width = 100,
            height = 100
        )
        assertNull(
            "buildShareIntent must reject direct external file paths",
            repository.buildShareIntent(outsideEntity)
        )
        assertNull(
            "buildShareIntent must reject relative traversal paths",
            repository.buildShareIntent(outsideEntity.copy(renderedPath = traversalPath))
        )

        // Valid internal capture file is discarded cleanly
        assertTrue(repository.discardCaptureFile(validInsideFile.absolutePath))
        assertFalse(validInsideFile.exists())
    }

    @Test
    fun cleanupOrphanTempFiles_preservesActiveRecentTempAndRemovesStaleTemp() = runTest {
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val freshTmp = File(photosDir, "print_active.jpg.tmp").apply {
            writeBytes(byteArrayOf(9, 8, 7))
            setLastModified(System.currentTimeMillis())
        }
        val staleTmp = File(photosDir, "print_crashed.jpg.tmp").apply {
            writeBytes(byteArrayOf(4, 5, 6))
            setLastModified(System.currentTimeMillis() - (PhotoRepository.MIN_TEMP_CLEANUP_AGE_MS + 10_000L))
        }

        val removed = repository.cleanupOrphanTempFiles()
        assertEquals(1, removed)
        assertTrue("Active .tmp file younger than 60s must not be deleted", freshTmp.exists())
        assertFalse("Stale .tmp file older than 60s must be deleted", staleTmp.exists())
    }

    @Test
    fun analogGradingEngine_inPlaceOptimizationMatchesSinglePixelMathExactly() {
        val testPresetIds = listOf(
            "kodak_instant_natural",
            "kodak_instant_faded",
            "p600_warm",
            "polaroid_600_monochrome",
            "instant_sepia_retro"
        )
        val swatchColors = listOf(
            Color.rgb(24, 36, 52),
            Color.rgb(128, 128, 128),
            Color.rgb(212, 165, 118),
            Color.rgb(42, 148, 96),
            Color.rgb(240, 232, 220)
        )

        val src = createBitmap(swatchColors.size, 1, Bitmap.Config.ARGB_8888)
        swatchColors.forEachIndexed { x, c -> src.setPixel(x, 0, c) }

        for (presetId in testPresetIds) {
            val preset = PresetRegistry.findById(presetId)
            // Zero sharpness so 1px-tall test checks pure color kernel parity
            val params = preset.grading.copy(sharpness = 0f)
            val graded = AnalogGradingEngine.applyGrading(src, params, includeVignette = false)
            try {
                swatchColors.forEachIndexed { x, c ->
                    val actual = graded.getPixel(x, 0)
                    val (er, eg, eb) = AnalogGradingEngine.gradeSingleRgb(
                        Color.red(c) / 255f,
                        Color.green(c) / 255f,
                        Color.blue(c) / 255f,
                        params
                    )
                    assertTrue(
                        "Red channel mismatch for $presetId at x=$x",
                        abs(Color.red(actual) - (er * 255f).roundToInt()) <= 1
                    )
                    assertTrue(
                        "Green channel mismatch for $presetId at x=$x",
                        abs(Color.green(actual) - (eg * 255f).roundToInt()) <= 1
                    )
                    assertTrue(
                        "Blue channel mismatch for $presetId at x=$x",
                        abs(Color.blue(actual) - (eb * 255f).roundToInt()) <= 1
                    )
                }
            } finally {
                graded.recycle()
            }
        }
        src.recycle()
    }

    @Test
    fun verticalPhotoStrip_maintainsValidNonDistortedGeometryAcrossCropPresets() = runTest {
        val source = createBitmap(600, 800, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(Color.rgb(180, 140, 105))
        }
        try {
            val tallState = PhotoEditState(
                format = PhotoFormat.VERTICAL_STRIP,
                cropPreset = CropPreset.TALL_9_16,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "Strip Audit"
            )
            val stripTall = processor.renderFinalPrint(source, tallState, 1700000000000L)
            try {
                // Vertical strip holds 3 stacked 5:4 panels + chin -> height must be > 2.0x width
                assertTrue("Expected tall strip, got ${stripTall.width}x${stripTall.height}", stripTall.height > stripTall.width * 2)
                assertTrue(stripTall.width > 100)
            } finally {
                stripTall.recycle()
            }

            val squareState = PhotoEditState(
                format = PhotoFormat.VERTICAL_STRIP,
                cropPreset = CropPreset.SQUARE_1_1,
                frameStyle = PolaroidFrameStyle.DARKROOM_BLACK
            )
            val stripSquare = processor.renderFinalPrint(source, squareState, 1700000000000L)
            try {
                assertTrue(stripSquare.height > stripSquare.width * 2)
                assertTrue(stripSquare.width > 100)
            } finally {
                stripSquare.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    @Test
    fun stressTest_rapidPresetSwitchingAndConsecutiveCaptureEditDeleteCycles() = runTest {
        // 1. Rapid preset switching across all 30 built-in presets (100 transitions)
        val presets = PresetRegistry.allPresets
        assertEquals("Expected exact 30 built-in presets, found ${presets.size}", 30, presets.size)
        val tiny = createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(Color.rgb(160, 120, 95))
        }
        try {
            for (i in 0 until 100) {
                val p = presets[i % presets.size]
                val graded = AnalogGradingEngine.applyGrading(tiny, p.grading, includeVignette = true)
                assertEquals(32, graded.width)
                assertEquals(32, graded.height)
                graded.recycle()
            }
        } finally {
            tiny.recycle()
        }

        // 2. Benchmark in-place grading on a 1080x1080 bitmap
        val hd = createBitmap(1080, 1080, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(Color.rgb(190, 150, 115))
        }
        val benchPreset = PresetRegistry.findById("p600_warm")
        val t0 = System.nanoTime()
        val hdGraded = AnalogGradingEngine.applyGrading(hd, benchPreset.grading, includeVignette = false)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(1080, hdGraded.width)
        hdGraded.recycle()
        hd.recycle()
        println("AUDIT_BENCHMARK: AnalogGradingEngine 1080x1080 in-place graded in ${elapsedMs}ms")

        // 3. Consecutive capture -> edit -> delete cycles with unique filenames and EXIF propagation
        val renderedPaths = mutableSetOf<String>()
        for (i in 0 until 8) {
            val rawFile = createSampleJpeg(repository.createTempCaptureFile(), 240, 240)
            ExifInterface(rawFile.absolutePath).apply {
                setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "26")
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                saveAttributes()
            }
            val saved = repository.saveCapturedPhoto(
                originalFile = rawFile,
                format = PhotoFormat.entries[i % PhotoFormat.entries.size],
                filter = FilmFilter.POLAROID_600,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "Cycle $i",
                showDateStamp = true,
                autoExportToGallery = false,
                presetId = presets[i % presets.size].id
            ).getOrThrow()

            assertTrue("Rendered path must be unique", renderedPaths.add(saved.renderedPath))
            assertTrue(File(saved.originalPath).exists())
            assertTrue(File(saved.renderedPath).exists())
            assertEquals(
                "26",
                ExifInterface(saved.renderedPath).getAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM)
            )

            // Non-destructive edit must preserve original and replace rendered file
            val edited = repository.saveEditedPhoto(
                photoId = saved.id,
                editState = PhotoEditState(
                    presetId = "kodak_instant_faded",
                    format = PhotoFormat.SQUARE_INSTANT,
                    caption = "Edited $i"
                )
            ).getOrThrow()
            assertNotEquals(saved.renderedPath, edited.renderedPath)
            assertTrue("Original must survive non-destructive edit", File(edited.originalPath).exists())
            assertTrue(File(edited.renderedPath).exists())
            assertFalse("Old rendered file should be cleaned up", File(saved.renderedPath).exists())

            // Delete removes both DB row and files
            repository.deletePhoto(edited)
            assertFalse(File(edited.renderedPath).exists())
            assertFalse(File(edited.originalPath).exists())
        }
    }

    @Test
    fun frameSetAndDatabaseMigrations_matchRetroGradeSpecification() {
        assertEquals(
            listOf(
                PhotoFormat.CLASSIC_POLAROID,
                PhotoFormat.MINI_POLAROID,
                PhotoFormat.SQUARE_INSTANT,
                PhotoFormat.VERTICAL_STRIP,
                PhotoFormat.STANDARD_PHOTO
            ),
            PhotoFormat.entries
        )
        assertEquals(PhotoFormat.SQUARE_INSTANT, PhotoFormat.DEFAULT)
        assertEquals(PhotoFormat.CLASSIC_POLAROID, PhotoFormat.fromName("CLASSIC_POLAROID"))
        assertEquals(PhotoFormat.SQUARE_INSTANT, PhotoFormat.fromName(null))
        assertNotNull(SnaporaDatabase.MIGRATION_1_2)
        assertNotNull(SnaporaDatabase.MIGRATION_2_3)
    }

    private fun createSampleJpeg(file: File, width: Int, height: Int): File {
        file.parentFile?.mkdirs()
        val bmp = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { color = Color.rgb(210, 160, 120) }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        return file
    }

    private fun sampleLens(): PhysicalCameraLens = PhysicalCameraLens(
        id = "rear_phys_0",
        openCameraId = "0",
        physicalCameraId = "0",
        isLogicalSubCamera = false,
        logicalParentId = null,
        facing = CameraFacingKind.BACK,
        lensType = LensType.PRIMARY_WIDE,
        routingMode = CameraRoutingMode.DIRECT_PHYSICAL,
        verificationStatus = LensVerificationStatus.VERIFIED_HARDWARE_LENS,
        focalLengthsMm = listOf(6.81f),
        primaryFocalLengthMm = 6.81f,
        sensorWidthMm = 9.8f,
        sensorHeightMm = 7.3f,
        equivalentFocalLengthMm = 24f,
        horizontalFovDeg = 73.7f,
        opticalMagnification = 1f,
        capabilities = LensCapabilities(maxAperture = 1.8f)
    )
}
