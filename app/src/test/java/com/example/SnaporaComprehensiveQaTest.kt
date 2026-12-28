package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.camera.core.CameraSelector
import androidx.core.graphics.createBitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.CropPreset
import com.example.data.model.FilmFilter
import com.example.data.model.NormalizedPoint
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.imaging.PolaroidImageProcessor
import com.example.ui.camera.CameraViewModel
import com.example.ui.camera.CutoutGeometryCalculator
import com.example.ui.camera.CutoutType
import com.example.ui.camera.DynamicIslandStage
import com.example.ui.editor.EditorViewModel
import com.example.ui.gallery.GallerySortOrder
import com.example.ui.gallery.GalleryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SnaporaComprehensiveQaTest {

    private lateinit var context: Context
    private lateinit var database: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var photoRepository: PhotoRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var soundAndHaptics: SoundAndHapticsEngine
    private val testDispatcher = UnconfinedTestDispatcher()

    private fun clearFileProviderCache() {
        runCatching {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        }
    }

    @Before
    fun setUp() {
        clearFileProviderCache()
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = PolaroidImageProcessor(context)
        photoRepository = PhotoRepository(context, database.photoDao(), processor)
        settingsRepository = SettingsRepository(context)
        soundAndHaptics = SoundAndHapticsEngine(context).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
    }

    @After
    fun tearDown() {
        clearFileProviderCache()
        database.close()
        Dispatchers.resetMain()
    }

    private fun createSampleJpegFile(name: String = "test_${System.nanoTime()}.jpg"): File {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val file = File(dir, name)
        val bmp = createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(210, 150, 105))
        FileOutputStream(file).use { out ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG, 92, out))
        }
        bmp.recycle()
        return file
    }

    private suspend fun waitUntil(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(25)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", predicate())
    }

    @Test
    fun `camera viewModel switches front and rear camera and resets zoom and exposure cleanly`() {
        val vm = CameraViewModel(photoRepository, settingsRepository, processor, soundAndHaptics)

        assertEquals(CameraSelector.LENS_FACING_BACK, vm.uiState.value.lensFacing)
        assertFalse(vm.uiState.value.isFrontCamera)

        vm.updateZoomBounds(minZoom = 1f, maxZoom = 6f, currentZoom = 1f)
        vm.setZoomRatio(3.5f)
        assertEquals(3.5f, vm.uiState.value.zoomRatio, 0.01f)

        // Clamping beyond bounds
        vm.setZoomRatio(12f)
        assertEquals(6f, vm.uiState.value.zoomRatio, 0.01f)
        vm.setZoomRatio(0.2f)
        assertEquals(1f, vm.uiState.value.zoomRatio, 0.01f)

        // Exposure bounds and step clamping
        vm.updateExposureBounds(minIndex = -4, maxIndex = 4, stepEv = 0.5f)
        assertTrue(vm.uiState.value.supportsExposureCompensation)
        vm.adjustExposureStep(3)
        assertEquals(3, vm.uiState.value.exposureIndex)
        vm.adjustExposureStep(10)
        assertEquals(4, vm.uiState.value.exposureIndex)

        // Flash toggle
        assertFalse(vm.uiState.value.flashEnabled)
        vm.toggleFlash()
        assertTrue(vm.uiState.value.flashEnabled)

        // Flip to front camera resets zoom, exposure, and any prior camera error
        vm.setCameraError("Temporary rear camera error")
        vm.flipCamera()
        assertEquals(CameraSelector.LENS_FACING_FRONT, vm.uiState.value.lensFacing)
        assertTrue(vm.uiState.value.isFrontCamera)
        assertEquals(1f, vm.uiState.value.zoomRatio, 0.01f)
        assertEquals(0, vm.uiState.value.exposureIndex)
        assertNull(vm.uiState.value.cameraUnavailableError)

        // Flip back to rear camera
        vm.flipCamera()
        assertEquals(CameraSelector.LENS_FACING_BACK, vm.uiState.value.lensFacing)
        assertFalse(vm.uiState.value.isFrontCamera)
    }

    @Test
    fun `dynamic island completes full capture eject shake skip caption and save lifecycle`(): Unit = runBlocking {
        val vm = CameraViewModel(photoRepository, settingsRepository, processor, soundAndHaptics)
        vm.onCameraScreenResumed()
        assertEquals(DynamicIslandStage.EXPANDED, vm.dynamicIsland.value.stage)

        val captureFile = createSampleJpegFile("island_capture.jpg")
        assertTrue(vm.tryStartShutterCapture())
        assertEquals(DynamicIslandStage.CAPTURING, vm.dynamicIsland.value.stage)

        vm.onRealCaptureSaved(captureFile)
        waitUntil { vm.dynamicIsland.value.stage == DynamicIslandStage.EJECTING }
        assertNotNull(vm.dynamicIsland.value.previewBitmap)
        assertEquals(captureFile.absolutePath, vm.dynamicIsland.value.capturePath)

        // Finish ejection -> enters developing stage
        vm.onEjectionAnimationCompleted()
        assertEquals(DynamicIslandStage.DEVELOPING, vm.dynamicIsland.value.stage)
        val initialProgress = vm.dynamicIsland.value.developProgress

        // Shake speeds up development
        vm.boostDevelopmentFromShake(intensity = 1.0f)
        assertTrue(vm.dynamicIsland.value.developProgress > initialProgress)
        assertEquals(1, vm.dynamicIsland.value.shakeCount)

        // Skip completes development immediately
        vm.skipDevelopment()
        assertEquals(DynamicIslandStage.COMPLETED, vm.dynamicIsland.value.stage)
        assertEquals(1f, vm.dynamicIsland.value.developProgress, 0.001f)

        // Caption enforces 48-character max length
        val longCaption = "A".repeat(80)
        vm.updateIslandCaption(longCaption)
        assertEquals(48, vm.dynamicIsland.value.caption.length)

        // Save persists to Room and resets Dynamic Island to EXPANDED
        vm.saveAndDismissPrint()
        waitUntil { vm.dynamicIsland.value.stage == DynamicIslandStage.EXPANDED }

        val savedList = photoRepository.observeAllNewest().first()
        assertEquals(1, savedList.size)
        assertEquals(48, savedList.first().caption.length)
        assertTrue(File(savedList.first().renderedPath).exists())
        assertTrue(File(savedList.first().originalPath).exists())

        // Clean up files
        photoRepository.deletePhoto(savedList.first())
    }

    @Test
    fun `dynamic island retake discards unsaved capture file and resets cleanly`(): Unit = runBlocking {
        val vm = CameraViewModel(photoRepository, settingsRepository, processor, soundAndHaptics)
        vm.onCameraScreenResumed()

        val captureFile = createSampleJpegFile("island_retake.jpg")
        assertTrue(vm.tryStartShutterCapture())
        vm.onRealCaptureSaved(captureFile)
        waitUntil { vm.dynamicIsland.value.stage == DynamicIslandStage.EJECTING }

        vm.retakePrint()
        assertEquals(DynamicIslandStage.EXPANDED, vm.dynamicIsland.value.stage)
        waitUntil { !captureFile.exists() }
        assertFalse("Unsaved capture file should be removed on retake", captureFile.exists())
    }

    @Test
    fun `waterdrop notch and landscape geometry stay inside screen bounds`() {
        val waterdrop = Rect(505, 0, 575, 72)
        val portraitMetrics = CutoutGeometryCalculator.compute(
            screenWidthPx = 1080,
            screenHeightPx = 2340,
            statusBarHeightPx = 88,
            topCutoutRects = listOf(waterdrop),
            density = 2.75f
        )
        assertEquals(CutoutType.WATERDROP_NOTCH, portraitMetrics.cutoutType)
        assertTrue(portraitMetrics.expandedRectPx.left <= waterdrop.left)
        assertTrue(portraitMetrics.expandedRectPx.right >= waterdrop.right)

        val landscapeMetrics = CutoutGeometryCalculator.compute(
            screenWidthPx = 2400,
            screenHeightPx = 1080,
            statusBarHeightPx = 64,
            topCutoutRects = emptyList(),
            density = 2.75f
        )
        assertTrue(landscapeMetrics.expandedRectPx.left >= 0)
        assertTrue(landscapeMetrics.expandedRectPx.right <= 2400)
        assertTrue(landscapeMetrics.expandedRectPx.bottom < 1080 / 3)
    }

    @Test
    fun `photo repository saves edits preserves original builds share intent and deletes cleanly`(): Unit = runBlocking {
        val rawFile = createSampleJpegFile("repo_orig.jpg")
        val savedResult = photoRepository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.SQUARE_INSTANT,
            filter = FilmFilter.POLAROID_600,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Golden hour",
            showDateStamp = true,
            autoExportToGallery = false
        )
        assertTrue(savedResult.isSuccess)
        val saved = savedResult.getOrThrow()
        val firstRenderedPath = saved.renderedPath
        assertTrue(File(saved.originalPath).exists())
        assertTrue(File(firstRenderedPath).exists())

        // Favorite toggle
        assertFalse(saved.isFavorite)
        photoRepository.toggleFavorite(saved.id)
        val favorites = photoRepository.observeFavorites().first()
        assertEquals(1, favorites.size)
        assertTrue(favorites.first().isFavorite)

        // Save edited version with Cinematic filter & temperature adjustment
        val editedResult = photoRepository.saveEditedPhoto(
            photoId = saved.id,
            editState = PhotoEditState(
                filter = FilmFilter.CINEMATIC,
                temperature = 0.45f,
                contrast = 1.15f,
                grain = 0.28f,
                format = PhotoFormat.MINI_POLAROID,
                frameStyle = PolaroidFrameStyle.VINTAGE_CREAM,
                caption = "Edited memory"
            )
        )
        assertTrue(editedResult.isSuccess)
        val edited = editedResult.getOrThrow()
        assertEquals("Original file path must be preserved after edit", saved.originalPath, edited.originalPath)
        assertNotEquals("Rendered print should update to fresh file", firstRenderedPath, edited.renderedPath)
        assertTrue(File(edited.renderedPath).exists())
        assertEquals(FilmFilter.CINEMATIC.name, edited.filterName)
        assertEquals("Edited memory", edited.caption)

        // Share intent check
        val shareIntent = photoRepository.buildShareIntent(edited)
        assertNotNull(shareIntent)
        assertEquals(Intent.ACTION_SEND, shareIntent!!.action)
        assertEquals("image/jpeg", shareIntent.type)
        assertEquals("Edited memory", shareIntent.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        // Delete cleans up both DB row and files
        photoRepository.deletePhoto(edited)
        assertNull(photoRepository.getById(edited.id))
        assertFalse(File(edited.renderedPath).exists())
        assertFalse(File(edited.originalPath).exists())
    }

    @Test
    fun `image processor renders all film filters temperature grades and formats safely`(): Unit = runBlocking {
        val source = createBitmap(240, 180, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(140, 130, 120))
        }

        // Verify warm vs cool temperature adjusts ColorMatrix red/blue channels accurately
        val coolState = PhotoEditState(
            filter = FilmFilter.ORIGINAL,
            temperature = -0.8f,
            grain = 0f,
            vignette = 0f,
            showDateStamp = false
        )
        val warmState = PhotoEditState(
            filter = FilmFilter.ORIGINAL,
            temperature = 0.8f,
            grain = 0f,
            vignette = 0f,
            showDateStamp = false
        )
        val coolMatrix = processor.buildCombinedColorMatrix(coolState).array
        val warmMatrix = processor.buildCombinedColorMatrix(warmState).array
        assertTrue(
            "Warm temperature should boost red scale & offset relative to cool temperature",
            warmMatrix[0] > coolMatrix[0] && warmMatrix[4] > coolMatrix[4]
        )
        assertTrue(
            "Cool temperature should boost blue scale & offset relative to warm temperature",
            coolMatrix[12] > warmMatrix[12] && coolMatrix[14] > warmMatrix[14]
        )

        val coolBmp = processor.renderEditedPhotoWindow(source = source, editState = coolState)
        val warmBmp = processor.renderEditedPhotoWindow(source = source, editState = warmState)
        assertTrue(coolBmp.width > 0 && coolBmp.height > 0)
        assertTrue(warmBmp.width > 0 && warmBmp.height > 0)
        coolBmp.recycle()
        warmBmp.recycle()

        // Verify all 13 filters including Cinematic render without crashing
        for (filter in FilmFilter.entries) {
            val graded = processor.renderEditedPhotoWindow(
                source = source,
                editState = PhotoEditState(filter = filter, grain = 0.35f, vignette = 0.3f)
            )
            assertTrue("Filter ${filter.name} produced valid bitmap", graded.width > 0 && graded.height > 0)
            graded.recycle()
        }

        // Verify all 5 photo formats render cleanly
        for (format in PhotoFormat.entries) {
            val print = processor.renderFinalPrint(
                source = source,
                editState = PhotoEditState(
                    filter = FilmFilter.CINEMATIC,
                    format = format,
                    caption = format.displayName
                )
            )
            assertTrue("Format ${format.name} produced valid print", print.width > 0 && print.height > 0)
            print.recycle()
        }

        source.recycle()
    }

    @Test
    fun `editor viewModel supports undo redo temperature overlays brush strokes and save`(): Unit = runBlocking {
        val rawFile = createSampleJpegFile("editor_source.jpg")
        val saved = photoRepository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.SQUARE_INSTANT,
            filter = FilmFilter.POLAROID_600,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "",
            showDateStamp = true,
            autoExportToGallery = false
        ).getOrThrow()

        val editorVm = EditorViewModel(saved.id, photoRepository, processor, soundAndHaptics)
        waitUntil { !editorVm.uiState.value.isLoading && editorVm.uiState.value.previewBitmap != null }

        assertFalse(editorVm.uiState.value.canUndo)
        assertFalse(editorVm.uiState.value.canRedo)

        // Apply Cinematic filter, rotation, crop, temperature, sticker, text, and brush stroke
        editorVm.selectFilter(FilmFilter.CINEMATIC)
        editorVm.rotateBy(90)
        editorVm.selectCropPreset(CropPreset.SQUARE_1_1)
        editorVm.updateAdjustmentLive { it.copy(temperature = 0.5f, brightness = 0.15f) }
        editorVm.finishAdjustmentDrag()
        editorVm.addSticker("🎞️")
        editorVm.addTextOverlay("Tokyo 1998", Color.WHITE, hasPill = true)
        editorVm.startStroke(NormalizedPoint(0.2f, 0.2f))
        editorVm.appendStrokePoint(NormalizedPoint(0.7f, 0.7f))
        editorVm.finishStroke()

        assertTrue(editorVm.uiState.value.canUndo)
        assertEquals(FilmFilter.CINEMATIC, editorVm.uiState.value.editState.filter)
        assertEquals(90, editorVm.uiState.value.editState.rotationDegrees)
        assertEquals(1, editorVm.uiState.value.editState.stickers.size)
        assertEquals(1, editorVm.uiState.value.editState.textOverlays.size)
        assertEquals(1, editorVm.uiState.value.editState.brushStrokes.size)

        // Undo brush stroke, then redo it
        editorVm.undo()
        assertEquals(0, editorVm.uiState.value.editState.brushStrokes.size)
        assertTrue(editorVm.uiState.value.canRedo)

        editorVm.redo()
        assertEquals(1, editorVm.uiState.value.editState.brushStrokes.size)

        // Reset adjustments restores defaults including temperature
        editorVm.resetAdjustments()
        assertEquals(0f, editorVm.uiState.value.editState.temperature, 0.001f)
        assertEquals(0f, editorVm.uiState.value.editState.brightness, 0.001f)

        // Save edits persists back to Room
        var savedCallbackFired = false
        editorVm.saveEdits { savedCallbackFired = true }
        waitUntil { savedCallbackFired }

        val reloaded = photoRepository.getById(saved.id)
        assertNotNull(reloaded)
        assertEquals(FilmFilter.CINEMATIC.name, reloaded!!.filterName)

        photoRepository.deletePhoto(reloaded)
    }

    @Test
    fun `gallery viewModel sorts newest oldest filters favorites and deletes items`(): Unit = runBlocking {
        val f1 = createSampleJpegFile("g1.jpg")
        val p1 = photoRepository.saveCapturedPhoto(
            originalFile = f1,
            format = PhotoFormat.SQUARE_INSTANT,
            filter = FilmFilter.POLAROID_600,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "First",
            showDateStamp = false,
            autoExportToGallery = false
        ).getOrThrow()

        delay(20)
        val f2 = createSampleJpegFile("g2.jpg")
        val p2 = photoRepository.saveCapturedPhoto(
            originalFile = f2,
            format = PhotoFormat.SQUARE_INSTANT,
            filter = FilmFilter.NOIR_BW,
            frameStyle = PolaroidFrameStyle.DARKROOM_BLACK,
            caption = "Second",
            showDateStamp = false,
            autoExportToGallery = false
        ).getOrThrow()

        val galleryVm = GalleryViewModel(photoRepository, settingsRepository, soundAndHaptics)
        val collectorJob = launch { galleryVm.uiState.collect {} }

        waitUntil { galleryVm.uiState.value.photos.size == 2 }
        // Default NEWEST puts p2 before p1
        assertEquals(p2.id, galleryVm.uiState.value.photos.first().id)

        // Sort OLDEST puts p1 before p2
        galleryVm.setSortOrder(GallerySortOrder.OLDEST)
        waitUntil { galleryVm.uiState.value.photos.first().id == p1.id }
        assertEquals(p1.id, galleryVm.uiState.value.photos.first().id)

        // Favorite p1 and filter favorites only
        galleryVm.toggleFavorite(p1.id)
        galleryVm.setFavoritesOnly(true)
        waitUntil { galleryVm.uiState.value.photos.size == 1 && galleryVm.uiState.value.photos.first().id == p1.id }

        // Delete p1
        galleryVm.deletePhoto(galleryVm.uiState.value.photos.first())
        waitUntil { galleryVm.uiState.value.photos.isEmpty() }

        galleryVm.setFavoritesOnly(false)
        waitUntil { galleryVm.uiState.value.photos.size == 1 }
        assertEquals(p2.id, galleryVm.uiState.value.photos.first().id)

        collectorJob.cancel()
        photoRepository.deletePhoto(p2)
    }

    @Test
    fun `settings repository persists all user preferences cleanly`(): Unit = runBlocking {
        try {
            settingsRepository.setOnboardingCompleted(true)
            settingsRepository.setSoundEnabled(false)
            settingsRepository.setHapticsEnabled(false)
            settingsRepository.setShakeToDevelopEnabled(false)
            settingsRepository.setMirrorFrontCamera(false)
            settingsRepository.setShowDateStamp(false)
            settingsRepository.setAutoSaveToDeviceGallery(true)
            settingsRepository.setDefaultFormat(PhotoFormat.VERTICAL_STRIP)

            val loaded = settingsRepository.settingsFlow.first()
            assertTrue(loaded.hasCompletedOnboarding)
            assertFalse(loaded.soundEnabled)
            assertFalse(loaded.hapticsEnabled)
            assertFalse(loaded.shakeToDevelopEnabled)
            assertFalse(loaded.mirrorFrontCamera)
            assertFalse(loaded.showDateStamp)
            assertTrue(loaded.autoSaveToDeviceGallery)
            assertEquals(PhotoFormat.VERTICAL_STRIP, loaded.defaultFormat)
        } finally {
            settingsRepository.setSoundEnabled(true)
            settingsRepository.setHapticsEnabled(true)
            settingsRepository.setShakeToDevelopEnabled(true)
            settingsRepository.setMirrorFrontCamera(true)
            settingsRepository.setShowDateStamp(true)
            settingsRepository.setAutoSaveToDeviceGallery(false)
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
        }
    }
}
