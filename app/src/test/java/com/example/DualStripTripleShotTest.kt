package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.SnaporaDatabase
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StripCaptureMode
import com.example.data.model.StripPanelEditState
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
import com.example.ui.camera.CameraViewModel
import com.example.ui.camera.DynamicIslandStage
import com.example.ui.camera.PendingStripDiscardAction
import com.example.ui.editor.EditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
class DualStripTripleShotTest {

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
        runBlocking {
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
            settingsRepository.setStripCaptureMode(StripCaptureMode.SINGLE_SHOT)
        }
        database.close()
        File(context.filesDir, "photos").deleteRecursively()
    }

    private fun createSolidJpegInPhotosDir(color: Int, width: Int = 300, height: Int = 240): File {
        val file = repository.createTempCaptureFile()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        bmp.recycle()
        return file
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                delay(20L)
            }
        }
    }

    @Test
    fun primaryFrameSelector_containsAllFiveModesInOrder() {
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
    }

    @Test
    fun photoEditState_roundTripsTripleShotStripPanelsAndMode() {
        val panels = listOf(
            StripPanelEditState(id = "p1", originalPath = "/tmp/1.jpg", presetId = "portra_400", presetIntensity = 0.85f, capturedAtMs = 1001L, lensLabel = "1x"),
            StripPanelEditState(id = "p2", originalPath = "/tmp/2.jpg", presetId = "tri_x_400", presetIntensity = 0.60f, capturedAtMs = 1002L, lensLabel = "0.5x"),
            StripPanelEditState(id = "p3", originalPath = "/tmp/3.jpg", presetId = "cinestill_800t", presetIntensity = 1.0f, capturedAtMs = 1003L, lensLabel = "2x")
        )
        val original = PhotoEditState(
            format = PhotoFormat.VERTICAL_STRIP,
            stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
            stripPanels = panels,
            caption = "Photo Booth Night"
        )

        val json = original.toJson()
        val parsed = PhotoEditState.fromJsonOrDefaults(
            json = json,
            fallbackFilterName = null,
            fallbackFormatName = PhotoFormat.VERTICAL_STRIP.name,
            fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
            fallbackCaption = ""
        )

        assertTrue(parsed.isTripleShotStrip)
        assertEquals(StripCaptureMode.TRIPLE_SHOT, parsed.stripCaptureMode)
        assertEquals(3, parsed.stripPanels.size)
        assertEquals("/tmp/1.jpg", parsed.stripPanels[0].originalPath)
        assertEquals("portra_400", parsed.stripPanels[0].presetId)
        assertEquals(0.85f, parsed.stripPanels[0].presetIntensity, 0.01f)
        assertEquals("/tmp/2.jpg", parsed.stripPanels[1].originalPath)
        assertEquals("tri_x_400", parsed.stripPanels[1].presetId)
        assertEquals("/tmp/3.jpg", parsed.stripPanels[2].originalPath)
        assertEquals("cinestill_800t", parsed.stripPanels[2].presetId)
        assertEquals(
            listOf("/tmp/1.jpg", "/tmp/2.jpg", "/tmp/3.jpg"),
            PhotoEditState.extractReferencedStripOriginalPaths(json)
        )
    }

    @Test
    fun tripleShotStripRender_matchesSingleShotExternalDimensions_andPreservesExactOrder() = runBlocking(Dispatchers.Default) {
        val redBmp = Bitmap.createBitmap(400, 320, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(220, 40, 40)) }
        val greenBmp = Bitmap.createBitmap(400, 320, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 200, 60)) }
        val blueBmp = Bitmap.createBitmap(400, 320, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 80, 225)) }

        val naturalId = PresetRegistry.naturalPreset.id
        val singleState = PhotoEditState(
            presetId = naturalId,
            format = PhotoFormat.VERTICAL_STRIP,
            stripCaptureMode = StripCaptureMode.SINGLE_SHOT,
            showDateStamp = false,
            caption = "Booth Test"
        )
        val tripleState = PhotoEditState(
            presetId = naturalId,
            format = PhotoFormat.VERTICAL_STRIP,
            stripCaptureMode = StripCaptureMode.TRIPLE_SHOT,
            showDateStamp = false,
            caption = "Booth Test",
            stripPanels = listOf(
                StripPanelEditState(originalPath = "shot1", presetId = naturalId),
                StripPanelEditState(originalPath = "shot2", presetId = naturalId),
                StripPanelEditState(originalPath = "shot3", presetId = naturalId)
            )
        )

        val singleStrip = processor.renderFinalPrint(redBmp, singleState)
        val tripleStrip = processor.renderTripleShotVerticalStrip(
            panelSources = listOf(redBmp, greenBmp, blueBmp),
            editState = tripleState
        )

        try {
            // Identical external dimensions between Single Shot and Triple Shot
            assertEquals(singleStrip.width, tripleStrip.width)
            assertEquals(singleStrip.height, tripleStrip.height)

            // Sample vertical center of Top (Shot 1 = Red), Middle (Shot 2 = Green), Bottom (Shot 3 = Blue)
            val cx = tripleStrip.width / 2
            val topColor = tripleStrip.getPixel(cx, (tripleStrip.height * 0.18f).toInt())
            val midColor = tripleStrip.getPixel(cx, (tripleStrip.height * 0.48f).toInt())
            val botColor = tripleStrip.getPixel(cx, (tripleStrip.height * 0.78f).toInt())

            assertTrue("Top panel must be Shot 1 (Red dominant)", Color.red(topColor) > Color.green(topColor) + 80 && Color.red(topColor) > Color.blue(topColor) + 80)
            assertTrue("Middle panel must be Shot 2 (Green dominant)", Color.green(midColor) > Color.red(midColor) + 80 && Color.green(midColor) > Color.blue(midColor) + 80)
            assertTrue("Bottom panel must be Shot 3 (Blue dominant)", Color.blue(botColor) > Color.red(botColor) + 80 && Color.blue(botColor) > Color.green(botColor) + 80)
        } finally {
            redBmp.recycle()
            greenBmp.recycle()
            blueBmp.recycle()
            singleStrip.recycle()
            tripleStrip.recycle()
        }
    }

    @Test
    fun tripleShotCameraWorkflow_manualThreeCaptures_independentPresets_retakeAndDiscardGuards() = runBlocking {
        val vm = CameraViewModel(
            photoRepository = repository,
            settingsRepository = settingsRepository,
            imageProcessor = processor,
            soundAndHaptics = soundAndHaptics
        )
        vm.onCameraScreenResumed()
        vm.selectFormat(PhotoFormat.VERTICAL_STRIP)

        // Default strip capture mode for existing users must be SINGLE_SHOT
        assertEquals(StripCaptureMode.SINGLE_SHOT, vm.uiState.value.stripCaptureMode)
        assertFalse(vm.uiState.value.isTripleShotModeActive)

        // Switch to TRIPLE_SHOT
        vm.selectStripCaptureMode(StripCaptureMode.TRIPLE_SHOT)
        assertTrue(vm.uiState.value.isTripleShotModeActive)
        assertEquals(0, vm.uiState.value.tripleShotCapturedCount)
        assertEquals("0/3", vm.uiState.value.tripleShotProgressText)

        // Shot 1 with preset A
        val presetA = PresetRegistry.allPresets[0]
        val presetB = PresetRegistry.allPresets[1]
        val presetC = PresetRegistry.allPresets[2]

        vm.selectPreset(presetA)
        val shot1File = createSolidJpegInPhotosDir(Color.RED)
        assertTrue(vm.tryStartShutterCapture())
        vm.onRealCaptureSaved(shot1File)
        waitUntil { vm.uiState.value.tripleShotCapturedCount == 1 && !vm.uiState.value.isCapturing }

        // Camera stays open, progress 1/3, Dynamic Island reflects 1/3
        assertEquals(DynamicIslandStage.EXPANDED, vm.dynamicIsland.value.stage)
        assertEquals(1, vm.dynamicIsland.value.tripleShotCapturedCount)
        assertEquals(presetA.id, vm.uiState.value.tripleShotSlots[0]?.panel?.presetId)

        // Failed capture must NOT increment progress or overwrite shot 1
        assertTrue(vm.tryStartShutterCapture())
        vm.onCaptureFailed("Simulated sensor failure")
        assertEquals(1, vm.uiState.value.tripleShotCapturedCount)
        assertEquals(shot1File.absolutePath, vm.uiState.value.tripleShotSlots[0]?.panel?.originalPath)

        // Shot 2 with preset B
        vm.selectPreset(presetB)
        val shot2File = createSolidJpegInPhotosDir(Color.GREEN)
        assertTrue(vm.tryStartShutterCapture())
        vm.onRealCaptureSaved(shot2File)
        waitUntil { vm.uiState.value.tripleShotCapturedCount == 2 && !vm.uiState.value.isCapturing }

        assertEquals(DynamicIslandStage.EXPANDED, vm.dynamicIsland.value.stage)
        assertEquals(2, vm.dynamicIsland.value.tripleShotCapturedCount)
        // Shot 1 preset remains independent from Shot 2
        assertEquals(presetA.id, vm.uiState.value.tripleShotSlots[0]?.panel?.presetId)
        assertEquals(presetB.id, vm.uiState.value.tripleShotSlots[1]?.panel?.presetId)

        // Attempting to switch away to another frame prompts confirmation dialog
        vm.selectFormat(PhotoFormat.SQUARE_INSTANT)
        assertTrue(vm.uiState.value.pendingStripDiscardAction is PendingStripDiscardAction.SwitchFormat)
        assertEquals(PhotoFormat.VERTICAL_STRIP, vm.uiState.value.selectedFormat)
        vm.dismissPendingStripDiscard()
        assertNull(vm.uiState.value.pendingStripDiscardAction)
        assertEquals(2, vm.uiState.value.tripleShotCapturedCount)

        // Retake last shot clears Shot 2 and deletes its file
        vm.retakeLastTripleShot()
        assertEquals(1, vm.uiState.value.tripleShotCapturedCount)
        waitUntil { !shot2File.exists() }
        assertTrue(shot1File.exists())

        // Re-capture Shot 2 cleanly
        val shot2Replacement = createSolidJpegInPhotosDir(Color.YELLOW)
        assertTrue(vm.tryStartShutterCapture())
        vm.onRealCaptureSaved(shot2Replacement)
        waitUntil { vm.uiState.value.tripleShotCapturedCount == 2 && !vm.uiState.value.isCapturing }

        // Shot 3 with preset C completes strip and launches Dynamic Island ejection
        vm.selectPreset(presetC)
        val shot3File = createSolidJpegInPhotosDir(Color.BLUE)
        assertTrue(vm.tryStartShutterCapture())
        vm.onRealCaptureSaved(shot3File)
        waitUntil { vm.dynamicIsland.value.stage == DynamicIslandStage.EJECTING }

        val session = vm.dynamicIsland.value
        assertTrue(session.isTripleShotPrint)
        assertEquals(3, session.stripPanels.size)
        assertEquals(3, session.stripPreviewBitmaps.size)
        assertEquals(shot1File.absolutePath, session.stripPanels[0].originalPath)
        assertEquals(shot2Replacement.absolutePath, session.stripPanels[1].originalPath)
        assertEquals(shot3File.absolutePath, session.stripPanels[2].originalPath)
        assertEquals(presetA.id, session.stripPanels[0].presetId)
        assertEquals(presetB.id, session.stripPanels[1].presetId)
        assertEquals(presetC.id, session.stripPanels[2].presetId)
    }

    @Test
    fun repositoryAndEditor_savePerPanelEditReorderOrphanProtectionAndDelete() = runBlocking {
        val f1 = createSolidJpegInPhotosDir(Color.RED)
        val f2 = createSolidJpegInPhotosDir(Color.GREEN)
        val f3 = createSolidJpegInPhotosDir(Color.BLUE)
        val presetA = PresetRegistry.allPresets[0]
        val presetB = PresetRegistry.allPresets[1]
        val presetC = PresetRegistry.allPresets[2]

        val saved = repository.saveTripleShotStrip(
            panels = listOf(
                StripPanelEditState(originalPath = f1.absolutePath, presetId = presetA.id),
                StripPanelEditState(originalPath = f2.absolutePath, presetId = presetB.id),
                StripPanelEditState(originalPath = f3.absolutePath, presetId = presetC.id)
            ),
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Trip Memories",
            showDateStamp = true,
            autoExportToGallery = false
        ).getOrThrow()

        assertTrue(File(saved.renderedPath).exists())

        // Orphan cleanup MUST preserve all 3 independent panel originals even at minAgeMs = 0
        val deletedOrphans = repository.cleanupOrphanTempFiles(minAgeMs = 0L)
        assertEquals(0, deletedOrphans)
        assertTrue(f1.exists())
        assertTrue(f2.exists())
        assertTrue(f3.exists())

        // EditorViewModel loads all 3 panels, edits panel 2 independently, reorders panel 0 -> 1, and saves
        val editorVm = EditorViewModel(
            photoId = saved.id,
            photoRepository = repository,
            imageProcessor = processor,
            soundAndHaptics = soundAndHaptics
        )
        waitUntil { !editorVm.uiState.value.isLoading && editorVm.uiState.value.stripPreviewBitmaps.size == 3 }

        // Select Panel 2 (index 1) and change its preset only
        editorVm.selectStripPanel(1)
        val presetD = PresetRegistry.allPresets[3]
        editorVm.selectPreset(presetD)
        assertEquals(presetA.id, editorVm.uiState.value.editState.stripPanels[0].presetId)
        assertEquals(presetD.id, editorVm.uiState.value.editState.stripPanels[1].presetId)
        assertEquals(presetC.id, editorVm.uiState.value.editState.stripPanels[2].presetId)

        // Adjust intensity for Panel 2 only
        editorVm.updatePresetIntensityLive(0.45f)
        editorVm.finishAdjustmentDrag()
        assertEquals(1.0f, editorVm.uiState.value.editState.stripPanels[0].presetIntensity, 0.01f)
        assertEquals(0.45f, editorVm.uiState.value.editState.stripPanels[1].presetIntensity, 0.01f)

        // Move Panel 2 (index 1) up to Top (index 0)
        editorVm.moveStripPanel(1, -1)
        assertEquals(f2.absolutePath, editorVm.uiState.value.editState.stripPanels[0].originalPath)
        assertEquals(f1.absolutePath, editorVm.uiState.value.editState.stripPanels[1].originalPath)
        assertEquals(f3.absolutePath, editorVm.uiState.value.editState.stripPanels[2].originalPath)

        // Undo restores original order
        editorVm.undo()
        assertEquals(f1.absolutePath, editorVm.uiState.value.editState.stripPanels[0].originalPath)
        assertEquals(f2.absolutePath, editorVm.uiState.value.editState.stripPanels[1].originalPath)
        editorVm.redo()
        assertEquals(f2.absolutePath, editorVm.uiState.value.editState.stripPanels[0].originalPath)

        // Apply one preset to All Strip
        editorVm.selectStripPanel(null)
        editorVm.selectPreset(presetC)
        assertTrue(editorVm.uiState.value.editState.stripPanels.all { it.presetId == presetC.id })

        // Save edited Triple Shot strip
        var savedCallbackFired = false
        editorVm.saveEdits { savedCallbackFired = true }
        waitUntil { savedCallbackFired }

        val updatedEntity = repository.getById(saved.id)
        assertNotNull(updatedEntity)
        assertNotEquals(saved.renderedPath, updatedEntity!!.renderedPath)
        assertTrue(File(updatedEntity.renderedPath).exists())

        // Deleting the photo removes the rendered JPEG AND all 3 original JPEGs
        repository.deletePhoto(updatedEntity)
        assertFalse(File(updatedEntity.renderedPath).exists())
        assertFalse(f1.exists())
        assertFalse(f2.exists())
        assertFalse(f3.exists())
    }
}
