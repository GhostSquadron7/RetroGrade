package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.util.Size
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraFacingKind
import com.example.camera.CameraRoutingMode
import com.example.camera.ChipsetFamily
import com.example.camera.DeviceHardwareProfile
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
import com.example.data.model.FrameAnimationStyle
import com.example.data.model.FrameConfigurationRegistry
import com.example.data.model.FrameCropPolicy
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StandardAspectRatio
import com.example.imaging.ImageOrientationNormalizer
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
import com.example.ui.camera.CameraViewModel
import com.example.ui.camera.DynamicIslandStage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * End-to-end verification suite for:
 * 1. Independent FrameConfiguration architecture across Classic, Mini, Square, Strip, and Standard.
 * 2. Preservation of Mini mode's original compact instant-film dimensions, white borders, chin, and develop animation.
 * 3. Standard mode's dedicated borderless photography pipeline across 3:4, 9:16, 2:3, 1:1, and Original.
 * 4. StandardAspectRatio DataStore persistence, JSON round-trip, and zero lens/preset/zoom disruption.
 * 5. Permanent orientation regression coverage for Emulator / fixed-frame HALs writing ORIENTATION_NORMAL (1).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MiniAndStandardDifferentiationTest {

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

    @Test
    fun frameConfigurationRegistry_maintainsFiveIndependentModeConfigurations() {
        val configs = PhotoFormat.entries.map { FrameConfigurationRegistry.forFormat(it) }
        assertEquals(5, configs.size)
        assertEquals(
            listOf(
                PhotoFormat.CLASSIC_POLAROID,
                PhotoFormat.MINI_POLAROID,
                PhotoFormat.SQUARE_INSTANT,
                PhotoFormat.VERTICAL_STRIP,
                PhotoFormat.STANDARD_PHOTO
            ),
            configs.map { it.format }
        )

        // Mini preserves its exact compact portrait instant-film proportions & animation
        val mini = PhotoFormat.MINI_POLAROID.frameConfig
        assertEquals(0.74f, mini.defaultViewfinderAspectRatio, 0.001f)
        assertEquals(0.74f, mini.defaultImageAspectRatio, 0.001f)
        assertTrue(mini.borderSpec.hasPaperBorder)
        assertEquals(0.07f, mini.borderSpec.topFraction, 0.001f)
        assertEquals(0.075f, mini.borderSpec.sideFraction, 0.001f)
        assertEquals(0.22f, mini.borderSpec.bottomFraction, 0.001f)
        assertTrue(mini.memoryAreaSpec.supportsCaption)
        assertEquals(FrameCropPolicy.CENTER_CROP_TO_WINDOW, mini.cropPolicy)
        assertEquals(FrameAnimationStyle.INSTANT_FILM_DEVELOP, mini.animationStyle)
        assertFalse(mini.supportsStandardAspectRatioSelector)

        // Standard is an independent borderless film photography mode with dynamic aspect ratios
        val standard = PhotoFormat.STANDARD_PHOTO.frameConfig
        assertFalse(standard.borderSpec.hasPaperBorder)
        assertEquals(0f, standard.borderSpec.topFraction, 0.001f)
        assertEquals(0f, standard.borderSpec.sideFraction, 0.001f)
        assertEquals(0f, standard.borderSpec.bottomFraction, 0.001f)
        assertFalse(standard.memoryAreaSpec.supportsCaption)
        assertEquals(FrameCropPolicy.STANDARD_DYNAMIC_OR_NATIVE, standard.cropPolicy)
        assertEquals(FrameAnimationStyle.BORDERLESS_FILM_REVEAL, standard.animationStyle)
        assertTrue(standard.supportsStandardAspectRatioSelector)
        assertEquals(2400, standard.exportMaxDimensionPx)
    }

    @Test
    fun standardAspectRatios_produceExactBorderlessExportsAndUncroppedOriginal() = runBlocking {
        val portraitSource = createSolidPhoto(width = 1200, height = 1600, color = Color.rgb(32, 96, 168))
        val landscapeSource = createSolidPhoto(width = 1600, height = 1200, color = Color.rgb(42, 140, 88))
        val neutralPreset = PresetRegistry.findById("original")

        try {
            // Portrait captures across all 5 Standard ratios
            val portraitExpectations = listOf(
                StandardAspectRatio.RATIO_3_4 to (3f / 4f),
                StandardAspectRatio.RATIO_9_16 to (9f / 16f),
                StandardAspectRatio.RATIO_2_3 to (2f / 3f),
                StandardAspectRatio.RATIO_1_1 to 1f
            )
            for ((ratio, expectedAspect) in portraitExpectations) {
                val rendered = processor.renderFinalPrint(
                    source = portraitSource,
                    editState = PhotoEditState(
                        presetId = neutralPreset.id,
                        format = PhotoFormat.STANDARD_PHOTO,
                        standardAspectRatio = ratio,
                        capturedInLandscape = false,
                        caption = "Ignored in borderless Standard",
                        showDateStamp = false
                    )
                )
                val actualAspect = rendered.width.toFloat() / rendered.height.toFloat()
                assertEquals(
                    "Standard portrait $ratio aspect must match exactly",
                    expectedAspect,
                    actualAspect,
                    0.015f
                )
                // Borderless: outer corner pixel must NOT be white Polaroid paper
                val corner = rendered.getPixel(2, 2)
                assertTrue(
                    "Standard $ratio must have zero white border (corner RGB=${Color.red(corner)},${Color.green(corner)},${Color.blue(corner)})",
                    Color.red(corner) < 220
                )
                rendered.recycle()
            }

            // Portrait Original preserves full uncropped native sensor dimensions (1200x1600)
            val portraitOriginal = processor.renderFinalPrint(
                source = portraitSource,
                editState = PhotoEditState(
                    presetId = neutralPreset.id,
                    format = PhotoFormat.STANDARD_PHOTO,
                    standardAspectRatio = StandardAspectRatio.ORIGINAL,
                    capturedInLandscape = false,
                    showDateStamp = false
                )
            )
            assertEquals(1200, portraitOriginal.width)
            assertEquals(1600, portraitOriginal.height)
            portraitOriginal.recycle()

            // Landscape Original preserves full uncropped native sensor dimensions (1600x1200)
            val landscapeOriginal = processor.renderFinalPrint(
                source = landscapeSource,
                editState = PhotoEditState(
                    presetId = neutralPreset.id,
                    format = PhotoFormat.STANDARD_PHOTO,
                    standardAspectRatio = StandardAspectRatio.ORIGINAL,
                    capturedInLandscape = true,
                    showDateStamp = false
                )
            )
            assertEquals(1600, landscapeOriginal.width)
            assertEquals(1200, landscapeOriginal.height)
            landscapeOriginal.recycle()

            // Landscape 9:16 resolves cleanly to 16:9 widescreen without stretching
            val landscapeWide = processor.renderFinalPrint(
                source = landscapeSource,
                editState = PhotoEditState(
                    presetId = neutralPreset.id,
                    format = PhotoFormat.STANDARD_PHOTO,
                    standardAspectRatio = StandardAspectRatio.RATIO_9_16,
                    capturedInLandscape = true,
                    showDateStamp = false
                )
            )
            assertEquals(16f / 9f, landscapeWide.width.toFloat() / landscapeWide.height.toFloat(), 0.015f)
            landscapeWide.recycle()
        } finally {
            portraitSource.recycle()
            landscapeSource.recycle()
        }
    }

    @Test
    fun miniMode_preservesCompactPortraitInstantPrintWithWhiteBordersAndCaptionArea() = runBlocking {
        val portraitSource = createSolidPhoto(width = 1200, height = 1600, color = Color.rgb(30, 80, 140))
        val neutralPreset = PresetRegistry.findById("original")
        try {
            val miniPrint = processor.renderFinalPrint(
                source = portraitSource,
                editState = PhotoEditState(
                    presetId = neutralPreset.id,
                    format = PhotoFormat.MINI_POLAROID,
                    frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                    caption = "Tokyo Evening",
                    showDateStamp = false
                )
            )
            val stdPrint = processor.renderFinalPrint(
                source = portraitSource,
                editState = PhotoEditState(
                    presetId = neutralPreset.id,
                    format = PhotoFormat.STANDARD_PHOTO,
                    standardAspectRatio = StandardAspectRatio.RATIO_3_4,
                    capturedInLandscape = false,
                    showDateStamp = false
                )
            )

            // Mini must have white paper border around outer edge and deeper bottom chin
            assertTrue("Mini print must be taller than its width", miniPrint.height > miniPrint.width)
            assertTrue("Mini print must exceed Standard borderless height due to Polaroid chin", miniPrint.height > stdPrint.height)
            val topBorderPixel = miniPrint.getPixel(miniPrint.width / 2, 10)
            assertTrue(
                "Mini top border must be Polaroid white paper",
                Color.red(topBorderPixel) > 230 && Color.green(topBorderPixel) > 230 && Color.blue(topBorderPixel) > 220
            )
            val bottomChinPixel = miniPrint.getPixel(miniPrint.width / 2, miniPrint.height - 10)
            assertTrue(
                "Mini bottom chin must be Polaroid white paper",
                Color.red(bottomChinPixel) > 230 && Color.green(bottomChinPixel) > 230 && Color.blue(bottomChinPixel) > 220
            )

            miniPrint.recycle()
            stdPrint.recycle()
        } finally {
            portraitSource.recycle()
        }
    }

    @Test
    fun standardAspectRatioSelection_persistsInDataStoreAndPreservesLensPresetAndZeroDigitalZoom() = runBlocking {
        try {
            val lens = sampleRearLens()
            val profile = DeviceHardwareProfile(
                manufacturer = "TestOEM",
                brand = "TestBrand",
                model = "TestPhone",
                deviceName = "test_phone",
                androidVersionRelease = "15",
                sdkInt = 35,
                socName = "Snapdragon",
                chipsetFamily = ChipsetFamily.QUALCOMM_SNAPDRAGON,
                highestHardwareLevelLabel = "LEVEL_3",
                accessibleCameraIds = listOf("0"),
                logicalMappings = emptyList(),
                allLenses = listOf(lens),
                compatibilityNotes = emptyList(),
                isEmulator = false
            )
            val vm = CameraViewModel(
                photoRepository = repository,
                settingsRepository = settingsRepository,
                imageProcessor = processor,
                soundAndHaptics = soundAndHaptics
            )
            vm.onHardwareProfileDiscovered(profile)
            vm.onLensStreamReady(lens, stillSize = Size(4000, 3000))
            val vintagePreset = PresetRegistry.allPresets.first { !it.isNatural }
            vm.selectPreset(vintagePreset)
            vm.selectFormat(PhotoFormat.STANDARD_PHOTO)

            val initialLensId = vm.uiState.value.activePhysicalLens?.id
            val initialPresetId = vm.uiState.value.selectedPresetId
            val initialZoom = vm.uiState.value.zoomRatio

            // Switch through Standard aspect ratios
            vm.selectStandardAspectRatio(StandardAspectRatio.RATIO_9_16)
            assertEquals(StandardAspectRatio.RATIO_9_16, vm.uiState.value.standardAspectRatio)
            assertEquals(StandardAspectRatio.RATIO_9_16, vm.dynamicIsland.value.standardAspectRatio)
            // Native sensor aspect ratio recorded from stillSize (4000 / 3000 = 1.333f)
            assertEquals(4f / 3f, vm.uiState.value.activeNativeSensorAspectRatio!!, 0.001f)
            // Must NOT change active lens, active preset, or apply digital zoom
            assertEquals(initialLensId, vm.uiState.value.activePhysicalLens?.id)
            assertEquals(initialPresetId, vm.uiState.value.selectedPresetId)
            assertEquals(initialZoom, vm.uiState.value.zoomRatio, 0.0001f)

            withTimeout(3_000L) {
                while (settingsRepository.settingsFlow.first().standardAspectRatio != StandardAspectRatio.RATIO_9_16) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }

            // PhotoEditState JSON round-trip preserves standardAspectRatio and capturedInLandscape
            val state = PhotoEditState(
                format = PhotoFormat.STANDARD_PHOTO,
                standardAspectRatio = StandardAspectRatio.RATIO_2_3,
                capturedInLandscape = true
            )
            val parsed = PhotoEditState.fromJsonOrDefaults(
                json = state.toJson(),
                fallbackFilterName = FilmFilter.ORIGINAL.name,
                fallbackFormatName = PhotoFormat.STANDARD_PHOTO.name,
                fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                fallbackCaption = ""
            )
            assertEquals(StandardAspectRatio.RATIO_2_3, parsed.standardAspectRatio)
            assertEquals(true, parsed.capturedInLandscape)
        } finally {
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
            settingsRepository.setStandardAspectRatio(StandardAspectRatio.DEFAULT)
        }
    }

    @Test
    fun captureRevealBehavior_differentiatesBorderlessStandardFromMiniInstantFilm() = runBlocking {
        try {
            val rawFile = repository.createTempCaptureFile()
            val bmp = createSolidPhoto(width = 600, height = 800, color = Color.rgb(180, 90, 60))
            FileOutputStream(rawFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bmp.recycle()

            val vm = CameraViewModel(
                photoRepository = repository,
                settingsRepository = settingsRepository,
                imageProcessor = processor,
                soundAndHaptics = soundAndHaptics
            )
            vm.onCameraScreenResumed()

            // 1. Standard mode reveal completes immediately after slide-out (no forced 4-second emulsion lock)
            vm.selectFormat(PhotoFormat.STANDARD_PHOTO)
            vm.selectStandardAspectRatio(StandardAspectRatio.RATIO_9_16)
            assertTrue(vm.tryStartShutterCapture())
            vm.onRealCaptureSaved(rawFile, capturedInLandscape = false)
            withTimeout(4_000L) {
                while (vm.dynamicIsland.value.stage != DynamicIslandStage.EJECTING) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertTrue(vm.dynamicIsland.value.isBorderlessStandardReveal)
            assertEquals(1f, vm.dynamicIsland.value.developProgress, 0.001f)
            vm.onEjectionAnimationCompleted()
            assertEquals(DynamicIslandStage.COMPLETED, vm.dynamicIsland.value.stage)
            vm.retakePrint()

            // 2. Mini mode preserves full instant-film chemical developing stage
            val rawFileMini = repository.createTempCaptureFile()
            val bmpMini = createSolidPhoto(width = 600, height = 800, color = Color.rgb(60, 120, 180))
            FileOutputStream(rawFileMini).use { bmpMini.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bmpMini.recycle()

            vm.selectFormat(PhotoFormat.MINI_POLAROID)
            assertTrue(vm.tryStartShutterCapture())
            vm.onRealCaptureSaved(rawFileMini, capturedInLandscape = false)
            withTimeout(4_000L) {
                while (vm.dynamicIsland.value.stage != DynamicIslandStage.EJECTING) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    delay(20L)
                }
            }
            assertFalse(vm.dynamicIsland.value.isBorderlessStandardReveal)
            assertTrue(vm.dynamicIsland.value.developProgress < 0.2f)
            vm.onEjectionAnimationCompleted()
            assertEquals(DynamicIslandStage.DEVELOPING, vm.dynamicIsland.value.stage)
            vm.retakePrint()
        } finally {
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
            settingsRepository.setStandardAspectRatio(StandardAspectRatio.DEFAULT)
        }
    }

    @Test
    fun fixedFrameEmulatorHalWritingOrientationNormal_doesNotRotatePortraitSidewaysInMiniOrStandard() = runBlocking {
        // Exact regression test for the root cause observed in the user's screen recording:
        // Android Emulator VirtualScene / fixed-frame HAL outputs a 640x480 JPEG whose pixels
        // are already upright, explicitly writes EXIF TAG_ORIENTATION = ORIENTATION_NORMAL (1),
        // and echoes CaptureResult.JPEG_ORIENTATION = 90 (honored the request).
        val resolved = ImageOrientationNormalizer.resolveCapturedJpegExifOrientation(
            rawPixelWidth = 640,
            rawPixelHeight = 480,
            sensorBufferWidth = 640,
            sensorBufferHeight = 480,
            existingHalOrientation = ExifInterface.ORIENTATION_NORMAL,
            requestedJpegRotationDegrees = 90,
            reportedJpegOrientation = 90,
            mirrorHorizontal = false
        )
        assertEquals(
            "Explicit HAL ORIENTATION_NORMAL with honored JPEG_ORIENTATION must NOT be overwritten to ROTATE_90",
            ExifInterface.ORIENTATION_NORMAL,
            resolved
        )

        // Contrast: if a broken HAL explicitly IGNORED JPEG_ORIENTATION (reported = 0 != requested = 90),
        // then raw pixels truly still need 90° rotation!
        val ignoredHalResolved = ImageOrientationNormalizer.resolveCapturedJpegExifOrientation(
            rawPixelWidth = 640,
            rawPixelHeight = 480,
            sensorBufferWidth = 640,
            sensorBufferHeight = 480,
            existingHalOrientation = ExifInterface.ORIENTATION_NORMAL,
            requestedJpegRotationDegrees = 90,
            reportedJpegOrientation = 0,
            mirrorHorizontal = false
        )
        assertEquals(
            "HAL that ignored JPEG_ORIENTATION (reported=0 != requested=90) must stamp ORIENTATION_ROTATE_90",
            ExifInterface.ORIENTATION_ROTATE_90,
            ignoredHalResolved
        )

        // End-to-end save in both Mini and Standard (portrait) stays upright (NOT rotated 90° CW)!
        val rawFile = repository.createTempCaptureFile()
        val uprightScene = createVerticalGradientMarker(width = 640, height = 480)
        FileOutputStream(rawFile).use { uprightScene.compress(Bitmap.CompressFormat.JPEG, 96, it) }
        uprightScene.recycle()
        ExifInterface(rawFile.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            saveAttributes()
        }

        PhysicalCameraVerifier.stampVerifiedExif(
            file = rawFile,
            lens = sampleRearLens(),
            captureResult = null,
            jpegRotationDegrees = 90,
            mirrorHorizontal = false,
            verificationState = verifiedState(sampleRearLens()),
            sensorBufferSize = Size(640, 480),
            rawPixelDimensions = 640 to 480
        )

        // EXIF must remain ORIENTATION_NORMAL (1), NOT overwritten to ROTATE_90 (6)
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface(rawFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        )

        val neutralPreset = PresetRegistry.findById("original")
        // Verify Standard 3:4 portrait stays upright (top stays RED, bottom stays BLUE — never sideways!)
        val standardSaved = repository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.STANDARD_PHOTO,
            filter = FilmFilter.ORIGINAL,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "",
            showDateStamp = false,
            autoExportToGallery = false,
            presetId = neutralPreset.id,
            standardAspectRatio = StandardAspectRatio.RATIO_3_4,
            capturedInLandscape = false
        ).getOrThrow()

        val stdBmp = BitmapFactory.decodeFile(standardSaved.renderedPath)!!
        assertTrue("Standard 3:4 portrait capture must be portrait", stdBmp.height > stdBmp.width)
        val stdTop = stdBmp.getPixel(stdBmp.width / 2, (stdBmp.height * 0.15f).toInt())
        val stdBottom = stdBmp.getPixel(stdBmp.width / 2, (stdBmp.height * 0.85f).toInt())
        assertTrue("Standard top must remain RED (upright), got R=${Color.red(stdTop)} B=${Color.blue(stdTop)}", Color.red(stdTop) > 180 && Color.blue(stdTop) < 90)
        assertTrue("Standard bottom must remain BLUE (upright), got R=${Color.red(stdBottom)} B=${Color.blue(stdBottom)}", Color.blue(stdBottom) > 180 && Color.red(stdBottom) < 90)
        stdBmp.recycle()

        // Verify Mini portrait stays upright (top of inner photo stays RED, bottom stays BLUE!)
        val miniSaved = repository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.MINI_POLAROID,
            filter = FilmFilter.ORIGINAL,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "",
            showDateStamp = false,
            autoExportToGallery = false,
            presetId = neutralPreset.id
        ).getOrThrow()

        val miniBmp = BitmapFactory.decodeFile(miniSaved.renderedPath)!!
        assertTrue("Mini print must be portrait", miniBmp.height > miniBmp.width)
        val miniPhotoTop = miniBmp.getPixel(miniBmp.width / 2, (miniBmp.height * 0.22f).toInt())
        val miniPhotoBottom = miniBmp.getPixel(miniBmp.width / 2, (miniBmp.height * 0.68f).toInt())
        assertTrue("Mini inner photo top must remain RED (upright)", Color.red(miniPhotoTop) > 180 && Color.blue(miniPhotoTop) < 90)
        assertTrue("Mini inner photo bottom must remain BLUE (upright)", Color.blue(miniPhotoBottom) > 180 && Color.red(miniPhotoBottom) < 90)
        miniBmp.recycle()
    }

    @Test
    fun viewfinderAspectResolution_returnsDistinctRatiosForMiniAndStandardOptions() {
        val miniRatio = PhotoFormat.MINI_POLAROID.frameConfig.resolveViewfinderAspectRatio()
        assertEquals(0.74f, miniRatio, 0.001f)

        val stdConfig = PhotoFormat.STANDARD_PHOTO.frameConfig
        assertEquals(3f / 4f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.RATIO_3_4, 4f / 3f, false), 0.001f)
        assertEquals(9f / 16f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.RATIO_9_16, 4f / 3f, false), 0.001f)
        assertEquals(2f / 3f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.RATIO_2_3, 4f / 3f, false), 0.001f)
        assertEquals(1f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.RATIO_1_1, 4f / 3f, false), 0.001f)
        // Original uses active physical sensor aspect ratio (3:4 portrait for 4:3 sensor, 2:3 portrait for 3:2 sensor)
        assertEquals(3f / 4f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.ORIGINAL, 4f / 3f, false), 0.001f)
        assertEquals(2f / 3f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.ORIGINAL, 3f / 2f, false), 0.001f)
        assertEquals(4f / 3f, stdConfig.resolveViewfinderAspectRatio(StandardAspectRatio.ORIGINAL, 4f / 3f, true), 0.001f)
        assertNull(stdConfig.resolveCaptureCropAspectRatio(StandardAspectRatio.ORIGINAL, false))
    }

    private fun createSolidPhoto(width: Int, height: Int, color: Int): Bitmap {
        val bmp = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        return bmp
    }

    /** Top half RED, bottom half BLUE — clearly reveals any accidental 90° clockwise rotation! */
    private fun createVerticalGradientMarker(width: Int, height: Int): Bitmap {
        val bmp = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        paint.color = Color.RED
        canvas.drawRect(0f, 0f, width.toFloat(), height / 2f, paint)
        paint.color = Color.BLUE
        canvas.drawRect(0f, height / 2f, width.toFloat(), height.toFloat(), paint)
        return bmp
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
