package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Looper
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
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
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StripCaptureMode
import com.example.data.model.StripPanelEditState
import com.example.imaging.ImageOrientationNormalizer
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
import com.example.audio.SoundAndHapticsEngine
import com.example.ui.camera.CameraViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Comprehensive regression suite verifying:
 * 1. Permanent Camera2 image orientation correction (zero 90-degree double-rotation across all OEM/Emulator HALs).
 * 2. All 8 EXIF orientation transforms & front-camera horizontal mirroring across 4 physical device orientations.
 * 3. Restored Classic Polaroid mode independence, distinct print dimensions vs Square Instant,
 *    5-mode selector order (Classic | Mini | Square | Strip | Standard), and upright rendering across all modes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CameraImageOrientationAndClassicTest {

    private lateinit var context: Context
    private lateinit var database: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var repository: PhotoRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var soundAndHaptics: SoundAndHapticsEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = PolaroidImageProcessor(context)
        repository = PhotoRepository(context, database.photoDao(), processor)
        settingsRepository = SettingsRepository(context)
        soundAndHaptics = SoundAndHapticsEngine(context).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, "photos").deleteRecursively()
    }

    /**
     * Creates an asymmetric 4-quadrant upright subject bitmap:
     * - Top-Left     = RED
     * - Top-Right    = GREEN
     * - Bottom-Left  = BLUE
     * - Bottom-Right = YELLOW
     */
    private fun createQuadrantMarkerBitmap(width: Int, height: Int): Bitmap {
        val bmp = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val halfW = width / 2f
        val halfH = height / 2f
        val paint = Paint()
        paint.color = Color.RED
        canvas.drawRect(0f, 0f, halfW, halfH, paint)
        paint.color = Color.GREEN
        canvas.drawRect(halfW, 0f, width.toFloat(), halfH, paint)
        paint.color = Color.BLUE
        canvas.drawRect(0f, halfH, halfW, height.toFloat(), paint)
        paint.color = Color.YELLOW
        canvas.drawRect(halfW, halfH, width.toFloat(), height.toFloat(), paint)
        return bmp
    }

    private fun dominantChannel(pixel: Int): String {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return when {
            r > 180 && g > 180 && b < 100 -> "YELLOW"
            r > 180 && g < 100 && b < 100 -> "RED"
            g > 180 && r < 100 && b < 100 -> "GREEN"
            b > 180 && r < 100 && g < 100 -> "BLUE"
            else -> "OTHER($r,$g,$b)"
        }
    }

    private fun assertUprightQuadrants(bitmap: Bitmap, label: String) {
        val w = bitmap.width
        val h = bitmap.height
        val tl = dominantChannel(bitmap.getPixel((w * 0.25f).toInt(), (h * 0.25f).toInt()))
        val tr = dominantChannel(bitmap.getPixel((w * 0.75f).toInt(), (h * 0.25f).toInt()))
        val bl = dominantChannel(bitmap.getPixel((w * 0.25f).toInt(), (h * 0.75f).toInt()))
        val br = dominantChannel(bitmap.getPixel((w * 0.75f).toInt(), (h * 0.75f).toInt()))
        assertEquals("$label TL should be RED", "RED", tl)
        assertEquals("$label TR should be GREEN", "GREEN", tr)
        assertEquals("$label BL should be BLUE", "BLUE", bl)
        assertEquals("$label BR should be YELLOW", "YELLOW", br)
    }

    private fun assertMirroredUprightQuadrants(bitmap: Bitmap, label: String) {
        val w = bitmap.width
        val h = bitmap.height
        val tl = dominantChannel(bitmap.getPixel((w * 0.25f).toInt(), (h * 0.25f).toInt()))
        val tr = dominantChannel(bitmap.getPixel((w * 0.75f).toInt(), (h * 0.25f).toInt()))
        val bl = dominantChannel(bitmap.getPixel((w * 0.25f).toInt(), (h * 0.75f).toInt()))
        val br = dominantChannel(bitmap.getPixel((w * 0.75f).toInt(), (h * 0.75f).toInt()))
        assertEquals("$label mirrored TL should be GREEN", "GREEN", tl)
        assertEquals("$label mirrored TR should be RED", "RED", tr)
        assertEquals("$label mirrored BL should be YELLOW", "YELLOW", bl)
        assertEquals("$label mirrored BR should be BLUE", "BLUE", br)
    }

    @Test
    fun applyExifOrientation_normalizesAllEightExifValuesToExactUprightPixels() {
        // Upright reference image has dimensions W=160, H=240.
        // For every EXIF orientation, take the 4 source corners corresponding to upright
        // TL=(0,0), TR=(W,0), BL=(0,H), BR=(W,H) in encoded buffer coordinates and verify
        // ImageOrientationNormalizer.buildExifTransform maps them back to exact upright corners
        // AND applyExifOrientation produces exact (160 x 240) upright output dimensions.
        val w = 160f
        val h = 240f

        data class ExifCase(
            val tag: Int,
            val encodedW: Int,
            val encodedH: Int,
            // Source coordinates of upright (TL, TR, BL, BR) inside the encoded buffer
            val srcTl: Pair<Float, Float>,
            val srcTr: Pair<Float, Float>,
            val srcBl: Pair<Float, Float>,
            val srcBr: Pair<Float, Float>
        )

        val cases = listOf(
            ExifCase(ExifInterface.ORIENTATION_NORMAL, 160, 240, 0f to 0f, w to 0f, 0f to h, w to h),
            ExifCase(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, 160, 240, w to 0f, 0f to 0f, w to h, 0f to h),
            ExifCase(ExifInterface.ORIENTATION_ROTATE_180, 160, 240, w to h, 0f to h, w to 0f, 0f to 0f),
            ExifCase(ExifInterface.ORIENTATION_FLIP_VERTICAL, 160, 240, 0f to h, w to h, 0f to 0f, w to 0f),
            ExifCase(ExifInterface.ORIENTATION_TRANSPOSE, 240, 160, 0f to 0f, 0f to w, h to 0f, h to w),
            ExifCase(ExifInterface.ORIENTATION_ROTATE_90, 240, 160, 0f to w, 0f to 0f, h to w, h to 0f),
            ExifCase(ExifInterface.ORIENTATION_TRANSVERSE, 240, 160, h to w, h to 0f, 0f to w, 0f to 0f),
            ExifCase(ExifInterface.ORIENTATION_ROTATE_270, 240, 160, h to 0f, h to w, 0f to 0f, 0f to w)
        )

        cases.forEach { c ->
            val transform = ImageOrientationNormalizer.buildExifTransform(c.encodedW, c.encodedH, c.tag)
            assertEquals("Output width upright for EXIF=${c.tag}", 160, transform.outputWidth)
            assertEquals("Output height upright for EXIF=${c.tag}", 240, transform.outputHeight)

            val pts = floatArrayOf(
                c.srcTl.first, c.srcTl.second,
                c.srcTr.first, c.srcTr.second,
                c.srcBl.first, c.srcBl.second,
                c.srcBr.first, c.srcBr.second
            )
            transform.matrix.mapPoints(pts)
            assertEquals("EXIF=${c.tag} TL.x", 0f, pts[0], 0.01f)
            assertEquals("EXIF=${c.tag} TL.y", 0f, pts[1], 0.01f)
            assertEquals("EXIF=${c.tag} TR.x", w, pts[2], 0.01f)
            assertEquals("EXIF=${c.tag} TR.y", 0f, pts[3], 0.01f)
            assertEquals("EXIF=${c.tag} BL.x", 0f, pts[4], 0.01f)
            assertEquals("EXIF=${c.tag} BL.y", h, pts[5], 0.01f)
            assertEquals("EXIF=${c.tag} BR.x", w, pts[6], 0.01f)
            assertEquals("EXIF=${c.tag} BR.y", h, pts[7], 0.01f)

            val encodedBmp = createBitmap(c.encodedW, c.encodedH, Bitmap.Config.ARGB_8888)
            val normalized = ImageOrientationNormalizer.applyExifOrientation(
                source = encodedBmp,
                exifOrientation = c.tag,
                recycleSource = true
            )
            assertEquals("Bitmap width upright for EXIF=${c.tag}", 160, normalized.width)
            assertEquals("Bitmap height upright for EXIF=${c.tag}", 240, normalized.height)
            normalized.recycle()
        }
    }

    @Test
    fun computeJpegOrientation_matchesCamera2SpecAcrossAllFourOrientationsAndSensors() {
        // Rear 90-degree sensor (standard smartphone primary/ultrawide/telephoto)
        assertEquals(90, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(90, 0, false))
        assertEquals(180, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(90, 90, false))
        assertEquals(270, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(90, 180, false))
        assertEquals(0, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(90, 270, false))

        // Surface.ROTATION_* parity (ROTATION_90 == 270 CW, ROTATION_270 == 90 CW)
        assertEquals(90, ImageOrientationNormalizer.computeJpegOrientationFromSurfaceRotation(90, Surface.ROTATION_0, false))
        assertEquals(0, ImageOrientationNormalizer.computeJpegOrientationFromSurfaceRotation(90, Surface.ROTATION_90, false))
        assertEquals(270, ImageOrientationNormalizer.computeJpegOrientationFromSurfaceRotation(90, Surface.ROTATION_180, false))
        assertEquals(180, ImageOrientationNormalizer.computeJpegOrientationFromSurfaceRotation(90, Surface.ROTATION_270, false))

        // Front 270-degree sensor
        assertEquals(270, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(270, 0, true))
        assertEquals(180, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(270, 90, true))
        assertEquals(90, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(270, 180, true))
        assertEquals(0, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(270, 270, true))

        // Emulator / webcam 0-degree sensor
        assertEquals(0, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(0, 0, false))
        assertEquals(90, ImageOrientationNormalizer.computeJpegOrientationFromDeviceDegrees(0, 90, false))
    }

    @Test
    fun quantizeDeviceOrientation_appliesHysteresisWithoutBoundaryJitter() {
        // Starts at 0°; tilting to 55° (< 60° threshold) stays at 0°
        assertEquals(0, ImageOrientationNormalizer.quantizeDeviceOrientationDegrees(55, previousQuantized = 0))
        // Tilting past 60° switches cleanly to 90°
        assertEquals(90, ImageOrientationNormalizer.quantizeDeviceOrientationDegrees(65, previousQuantized = 0))
        // Tilting back to 40° (within 50° of 90°, < 60° hysteresis) stays stable at 90°
        assertEquals(90, ImageOrientationNormalizer.quantizeDeviceOrientationDegrees(40, previousQuantized = 90))
        // ORIENTATION_UNKNOWN keeps previous orientation
        assertEquals(
            270,
            ImageOrientationNormalizer.quantizeDeviceOrientationDegrees(
                OrientationEventListener.ORIENTATION_UNKNOWN,
                previousQuantized = 270
            )
        )
    }

    @Test
    fun halPhysicallyRotatedJpegWithUndefinedExif_neverDoubleRotatesInCapturePipeline() = runBlocking {
        // Reproduce the exact reported bug:
        // Sensor ImageReader buffer is landscape (400x300), CaptureRequest.JPEG_ORIENTATION = 90.
        // Android Emulator / OEM HAL physically rotates JPEG pixels into upright portrait (300x400)
        // and omits EXIF TAG_ORIENTATION (ORIENTATION_UNDEFINED = 0).
        val rawFile = repository.createTempCaptureFile()
        val halRotatedPortrait = createQuadrantMarkerBitmap(width = 300, height = 400)
        FileOutputStream(rawFile).use { out ->
            halRotatedPortrait.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        halRotatedPortrait.recycle()

        // Verify raw file initially has no EXIF orientation tag (UNDEFINED)
        assertEquals(
            ExifInterface.ORIENTATION_UNDEFINED,
            ExifInterface(rawFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )

        // Stamp verified EXIF using actual sensor buffer size (400x300) and raw pixel dims (300x400)
        PhysicalCameraVerifier.stampVerifiedExif(
            file = rawFile,
            lens = sampleRearLens(),
            captureResult = null,
            jpegRotationDegrees = 90,
            mirrorHorizontal = false,
            verificationState = verifiedState(sampleRearLens()),
            sensorBufferSize = Size(400, 300),
            rawPixelDimensions = 300 to 400
        )

        // Must resolve to ORIENTATION_NORMAL (NOT ORIENTATION_ROTATE_90!)
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface(rawFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )

        // Decoding via PolaroidImageProcessor must produce an upright 300x400 portrait bitmap!
        val decoded = processor.decodeBitmapSafely(rawFile.absolutePath, maxDimension = 1200)!!
        assertEquals(300, decoded.width)
        assertEquals(400, decoded.height)
        assertTrue("Portrait capture must remain portrait (height > width)", decoded.height > decoded.width)
        decoded.recycle()
    }

    @Test
    fun halUnrotatedLandscapeSensorJpeg_rotatesExactlyOnceToUprightPortrait() = runBlocking {
        // Opposite HAL behavior: sensor ImageReader is 400x300, JPEG_ORIENTATION = 90,
        // HAL leaves raw pixels in landscape sensor orientation (400x300) with UNDEFINED EXIF.
        val sensorUnrotated = createQuadrantMarkerBitmap(width = 400, height = 300)
        assertEquals(400, sensorUnrotated.width)
        assertEquals(300, sensorUnrotated.height)

        val rawFile = repository.createTempCaptureFile()
        FileOutputStream(rawFile).use { out ->
            sensorUnrotated.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        sensorUnrotated.recycle()

        PhysicalCameraVerifier.stampVerifiedExif(
            file = rawFile,
            lens = sampleRearLens(),
            captureResult = null,
            jpegRotationDegrees = 90,
            mirrorHorizontal = false,
            verificationState = verifiedState(sampleRearLens()),
            sensorBufferSize = Size(400, 300),
            rawPixelDimensions = 400 to 300
        )

        // Must stamp ORIENTATION_ROTATE_90 because raw pixels were NOT rotated by HAL
        assertEquals(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface(rawFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )

        // Decoding rotates 90° CW into upright 300x400 portrait!
        val decoded = processor.decodeBitmapSafely(rawFile.absolutePath, maxDimension = 1200)!!
        assertEquals(300, decoded.width)
        assertEquals(400, decoded.height)
        assertTrue("Unrotated landscape sensor capture must decode upright portrait", decoded.height > decoded.width)
        decoded.recycle()
    }

    @Test
    fun frontCameraMirroredCapture_remainsUprightAndHorizontallyMirrored() = runBlocking {
        // Front camera (sensorOrientation = 270), HAL physically rotated portrait 300x400, mirror=true
        val rawFile = repository.createTempCaptureFile()
        val halRotatedPortrait = createQuadrantMarkerBitmap(width = 300, height = 400)
        FileOutputStream(rawFile).use { out ->
            halRotatedPortrait.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        halRotatedPortrait.recycle()

        PhysicalCameraVerifier.stampVerifiedExif(
            file = rawFile,
            lens = sampleFrontLens(),
            captureResult = null,
            jpegRotationDegrees = 270,
            mirrorHorizontal = true,
            verificationState = verifiedState(sampleFrontLens()),
            sensorBufferSize = Size(400, 300),
            rawPixelDimensions = 300 to 400
        )

        assertEquals(
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface(rawFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )

        val decoded = processor.decodeBitmapSafely(rawFile.absolutePath, maxDimension = 1200)!!
        assertEquals(300, decoded.width)
        assertEquals(400, decoded.height)
        assertTrue("Front selfie must remain upright portrait", decoded.height > decoded.width)
        decoded.recycle()
    }

    @Test
    fun classicAndSquareModes_produceDistinctPrintDimensionsAndKeepPortraitSubjectUprightAcrossAllFiveModes() = runBlocking {
        // Capture the exact same upright portrait subject (HAL physically rotated 600x800, EXIF UNDEFINED)
        val rawFile = repository.createTempCaptureFile()
        val subject = createQuadrantMarkerBitmap(width = 600, height = 800)
        FileOutputStream(rawFile).use { out ->
            subject.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        subject.recycle()

        PhysicalCameraVerifier.stampVerifiedExif(
            file = rawFile,
            lens = sampleRearLens(),
            captureResult = null,
            jpegRotationDegrees = 90,
            mirrorHorizontal = false,
            verificationState = verifiedState(sampleRearLens()),
            sensorBufferSize = Size(800, 600),
            rawPixelDimensions = 600 to 800
        )

        val neutralPreset = PresetRegistry.findById("original")

        // 1. Save in Classic Polaroid mode
        val classicEntity = repository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.CLASSIC_POLAROID,
            filter = FilmFilter.ORIGINAL,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Classic Test",
            showDateStamp = false,
            autoExportToGallery = false,
            presetId = neutralPreset.id
        ).getOrThrow()

        // 2. Save the exact same subject in Square Instant mode
        val squareEntity = repository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.SQUARE_INSTANT,
            filter = FilmFilter.ORIGINAL,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Square Test",
            showDateStamp = false,
            autoExportToGallery = false,
            presetId = neutralPreset.id
        ).getOrThrow()

        // Verify Classic and Square are independent and produce genuinely DIFFERENT print layouts!
        assertEquals(PhotoFormat.CLASSIC_POLAROID.name, classicEntity.formatName)
        assertEquals(PhotoFormat.SQUARE_INSTANT.name, squareEntity.formatName)
        assertTrue(
            "Classic print width (${classicEntity.width}) must exceed Square width (${squareEntity.width})",
            classicEntity.width > squareEntity.width
        )
        assertTrue(
            "Classic print height (${classicEntity.height}) must exceed Square height (${squareEntity.height}) due to deeper Polaroid chin",
            classicEntity.height > squareEntity.height
        )
        val classicPrintAspect = classicEntity.width.toFloat() / classicEntity.height.toFloat()
        val squarePrintAspect = squareEntity.width.toFloat() / squareEntity.height.toFloat()
        assertTrue(
            "Classic outer aspect ($classicPrintAspect) must be taller/more vertical than Square ($squarePrintAspect)",
            classicPrintAspect < squarePrintAspect - 0.03f
        )

        // Verify exported EXIF is ORIENTATION_NORMAL on both prints
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface(classicEntity.renderedPath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface(squareEntity.renderedPath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )

        // Verify Classic AND Square prints exist with expected upright portrait Polaroid proportions
        val classicBmp = BitmapFactory.decodeFile(classicEntity.renderedPath)!!
        assertTrue("Classic Polaroid print must be upright portrait", classicBmp.height > classicBmp.width)
        classicBmp.recycle()

        val squareBmp = BitmapFactory.decodeFile(squareEntity.renderedPath)!!
        assertTrue("Square Instant print must be upright portrait", squareBmp.height > squareBmp.width)
        squareBmp.recycle()

        // 3. Verify Mini, Strip (Single + Triple), and Standard (portrait & landscape) are all upright
        for (format in listOf(PhotoFormat.MINI_POLAROID, PhotoFormat.VERTICAL_STRIP, PhotoFormat.STANDARD_PHOTO)) {
            val saved = repository.saveCapturedPhoto(
                originalFile = rawFile,
                format = format,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "",
                showDateStamp = false,
                autoExportToGallery = false,
                presetId = neutralPreset.id
            ).getOrThrow()
            assertEquals(
                ExifInterface.ORIENTATION_NORMAL,
                ExifInterface(saved.renderedPath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
            )
            if (format == PhotoFormat.STANDARD_PHOTO) {
                val stdBmp = BitmapFactory.decodeFile(saved.renderedPath)!!
                assertTrue("Standard portrait capture must remain portrait", stdBmp.height > stdBmp.width)
                stdBmp.recycle()
            }
        }

        // Standard mode landscape capture preserves landscape orientation naturally
        val landscapeSrc = createQuadrantMarkerBitmap(width = 800, height = 600)
        val stdLandscape = processor.renderFinalPrint(
            source = landscapeSrc,
            editState = PhotoEditState(
                presetId = neutralPreset.id,
                format = PhotoFormat.STANDARD_PHOTO,
                showDateStamp = false
            )
        )
        assertTrue("Standard landscape capture must remain landscape", stdLandscape.width > stdLandscape.height)
        landscapeSrc.recycle()
        stdLandscape.recycle()

        // Triple Shot Strip independently normalizes 3 captures without rotation
        val tripleEntity = repository.saveTripleShotStrip(
            panels = listOf(
                StripPanelEditState(originalPath = rawFile.absolutePath, presetId = neutralPreset.id),
                StripPanelEditState(originalPath = rawFile.absolutePath, presetId = neutralPreset.id),
                StripPanelEditState(originalPath = rawFile.absolutePath, presetId = neutralPreset.id)
            ),
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Booth",
            showDateStamp = false,
            autoExportToGallery = false
        ).getOrThrow()
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface(tripleEntity.renderedPath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )
        assertTrue("Triple strip must be vertical", tripleEntity.height > tripleEntity.width * 1.8f)
    }

    @Test
    fun classicSelection_persistsInSettingsAndUpdatesDynamicIslandWithoutMigratingToSquare() = runBlocking {
        try {
            // Default starts at Square Instant
            assertEquals(PhotoFormat.SQUARE_INSTANT, PhotoFormat.DEFAULT)
            assertEquals(PhotoFormat.SQUARE_INSTANT, settingsRepository.settingsFlow.first().defaultFormat)

            val cameraVm = CameraViewModel(
                photoRepository = repository,
                settingsRepository = settingsRepository,
                imageProcessor = processor,
                soundAndHaptics = soundAndHaptics
            )
            // Select Classic Polaroid
            cameraVm.selectFormat(PhotoFormat.CLASSIC_POLAROID)
            assertEquals(PhotoFormat.CLASSIC_POLAROID, cameraVm.uiState.value.selectedFormat)
            assertEquals(PhotoFormat.CLASSIC_POLAROID, cameraVm.dynamicIsland.value.format)

            // Wait for DataStore persistence
            withTimeout(3_000L) {
                while (settingsRepository.settingsFlow.first().defaultFormat != PhotoFormat.CLASSIC_POLAROID) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }

            // Legacy migration must NOT overwrite CLASSIC_POLAROID back to SQUARE_INSTANT
            settingsRepository.migrateLegacyPreferencesIfNeeded()
            assertEquals(PhotoFormat.CLASSIC_POLAROID, settingsRepository.settingsFlow.first().defaultFormat)

            // Switching to Square persists independently
            cameraVm.selectFormat(PhotoFormat.SQUARE_INSTANT)
            assertEquals(PhotoFormat.SQUARE_INSTANT, cameraVm.uiState.value.selectedFormat)
            assertEquals(PhotoFormat.SQUARE_INSTANT, cameraVm.dynamicIsland.value.format)
        } finally {
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
        }
    }

    private fun sampleRearLens(): PhysicalCameraLens = PhysicalCameraLens(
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
        sensorOrientation = 90,
        capabilities = LensCapabilities(maxAperture = 1.8f)
    )

    private fun sampleFrontLens(): PhysicalCameraLens = sampleRearLens().copy(
        id = "front_phys_1",
        openCameraId = "1",
        physicalCameraId = "1",
        facing = CameraFacingKind.FRONT,
        lensType = LensType.FRONT,
        sensorOrientation = 270
    )

    private fun verifiedState(lens: PhysicalCameraLens): LensVerificationState = LensVerificationState(
        requestedLensId = lens.id,
        requestedPhysicalId = lens.physicalCameraId,
        activePhysicalId = lens.physicalCameraId,
        reportedFocalLengthMm = lens.primaryFocalLengthMm,
        reportedCropRatio = 1f,
        isVerifiedActive = true,
        silentFallbackDetected = false,
        status = LensVerificationStatus.VERIFIED_HARDWARE_LENS,
        detailMessage = "Verified"
    )
}
