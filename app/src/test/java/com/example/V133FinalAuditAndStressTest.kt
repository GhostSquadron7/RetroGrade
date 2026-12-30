package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraFacingKind
import com.example.camera.CameraRoutingMode
import com.example.camera.ChipsetFamily
import com.example.camera.DeviceHardwareProfile
import com.example.camera.LensType
import com.example.camera.LensVerificationStatus
import com.example.camera.PhysicalCameraLens
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.frame.FrameCustomizationState
import com.example.frame.FrameThumbnailCache
import com.example.frame.PrintFrameCategory
import com.example.frame.PrintFrameRegistry
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import com.example.imaging.PresetThumbnailCache
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.ui.camera.CameraViewModel
import com.example.ui.camera.CollapsibleFilmPresetDock
import com.example.ui.camera.PRESET_CAROUSEL_AUTO_COLLAPSE_MS
import com.example.ui.camera.PresetCarouselAutoHideState
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorTab
import com.example.ui.editor.EditorViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.SnaporaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Comprehensive v1.3.3 Final Audit, Stress & End-to-End Interaction Regression Suite:
 * 1. 100x repeated collapsible preset carousel expand/collapse & rapid preset switch stress test
 * 2. End-to-end EditorViewModel + PhotoRepository + Room workflow:
 *    Magazine Cover -> adjustments -> Film Poster -> Signature toggle -> Undo/Redo ->
 *    10x rapid duplicate saveEdits protection -> high-res JPEG export verification ->
 *    original photo file byte-for-byte immutability
 * 3. Preview-to-Export parity: zero redundant foreground double-draw on backdrop canvas +
 *    rounded-corner clipping on foreground poster accents
 * 4. Compact 320dp Photo Studio layout: checkmark Save button unclipped, >=48dp, "Save edits" CD,
 *    zero "Save" text, and zero dead-end Customize controls on Magazine Cover & Film Poster
 * 5. Save failure / missing-photo recovery: isSaving resets cleanly and surfaces error state
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V133FinalAuditAndStressTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun createSampleJpeg(file: File, width: Int = 720, height: Int = 900): ByteArray {
        val bmp = createBitmap(width, height).apply {
            eraseColor(Color.rgb(118, 154, 182))
        }
        try {
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG, 95, out))
            }
        } finally {
            bmp.recycle()
        }
        return file.readBytes()
    }

    private fun createInMemoryRepo(): Pair<SnaporaDatabase, PhotoRepository> {
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = PolaroidImageProcessor(app)
        return db to PhotoRepository(app, db.photoDao(), processor)
    }

    private suspend fun awaitCondition(timeoutMs: Long = 10_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            ShadowLooper.idleMainLooper()
            if (predicate()) return
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out after ${timeoutMs}ms waiting for condition")
            }
            delay(25L)
        }
    }

    @Test
    fun stressTest100xCarouselExpandCollapseRapidPresetTapsAndBackgrounding() {
        val state = PresetCarouselAutoHideState(initialExpanded = false)
        val thumbCache = PresetThumbnailCache(app)
        val allPresets = PresetRegistry.allPresets
        assertEquals("RetroGrade must expose all 30 film presets", 30, allPresets.size)
        var selectedPreset by mutableStateOf(allPresets.first())

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            SnaporaTheme {
                CollapsibleFilmPresetDock(
                    state = state,
                    presets = allPresets,
                    selectedPreset = selectedPreset,
                    activeCategory = PresetCategory.ALL,
                    favoriteIds = emptySet(),
                    thumbnailCache = thumbCache,
                    carouselListState = rememberLazyListState(),
                    isLibraryOpen = false,
                    isDialogOpen = false,
                    isCaptureOrCameraBusy = false,
                    onSelectPreset = { selectedPreset = it },
                    onOpenBrowser = {},
                    autoCollapseDelayMs = PRESET_CAROUSEL_AUTO_COLLAPSE_MS
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)

        // 100 rapid expand/collapse cycles interleaved with preset changes and partial timer advances
        for (cycle in 0 until 100) {
            composeTestRule.runOnUiThread {
                state.expand()
                selectedPreset = allPresets[cycle % allPresets.size]
                state.recordUserInteraction()
                Snapshot.sendApplyNotifications()
            }
            composeTestRule.mainClock.advanceTimeByFrame()
            assertTrue("Cycle $cycle must be expanded", state.isExpanded)

            if (cycle % 5 == 0) {
                // Backgrounding mid-countdown must immediately collapse without resetting preset
                composeTestRule.runOnUiThread {
                    state.onBackgrounded()
                    Snapshot.sendApplyNotifications()
                }
            } else {
                composeTestRule.runOnUiThread {
                    state.collapse()
                    Snapshot.sendApplyNotifications()
                }
            }
            composeTestRule.mainClock.advanceTimeByFrame()
            assertFalse("Cycle $cycle must be collapsed", state.isExpanded)
        }

        val lastSelectedId = selectedPreset.id

        // Final expansion after 100 cycles: single clean 3-second inactivity auto-collapse still holds
        composeTestRule.runOnUiThread {
            state.expand()
            Snapshot.sendApplyNotifications()
        }
        composeTestRule.mainClock.advanceTimeBy(2_200L)
        assertTrue("Must remain expanded before 3,000ms after 100 cycles", state.isExpanded)
        composeTestRule.mainClock.advanceTimeBy(1_200L)
        assertFalse("Must auto-collapse cleanly after 3,000ms with zero leaked timers", state.isExpanded)
        assertEquals("Active film preset must stay intact after 100 stress cycles", lastSelectedId, selectedPreset.id)
    }

    @Test
    fun endToEndPosterWorkflowUndoRedoDuplicateSaveGuardAndOriginalImmutability() = runBlocking {
        val (db, repo) = createInMemoryRepo()
        val processor = PolaroidImageProcessor(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
        val origFile = repo.createTempCaptureFile()
        val origBytesBefore = createSampleJpeg(origFile)

        try {
            val savedInitial = repo.saveCapturedPhoto(
                originalFile = origFile,
                format = PhotoFormat.CLASSIC_POLAROID,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "Old Polaroid Note",
                showDateStamp = false,
                autoExportToGallery = false,
                signatureWatermark = SignatureWatermarkConfig.DEFAULT
            ).getOrThrow()

            val vm = EditorViewModel(
                photoId = savedInitial.id,
                photoRepository = repo,
                imageProcessor = processor,
                soundAndHaptics = sound
            )

            awaitCondition { !vm.uiState.value.isLoading && vm.uiState.value.photo != null }

            // 1. Select Magazine Cover -> verify unsupported controls are clean no-ops (no bogus Undo)
            val magazineDef = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID)
            val filmPosterDef = PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_FILM_POSTER_ID)
            vm.selectPrintFrame(magazineDef)
            val stateAfterMagazine = vm.uiState.value.editState
            assertEquals(PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID, stateAfterMagazine.frameCustomization.frameId)

            vm.toggleMemoryArea()
            vm.setCustomBorderColor(Color.WHITE)
            assertEquals(
                "Unsupported memory area & border colour mutations on Magazine Cover must be no-ops",
                stateAfterMagazine,
                vm.uiState.value.editState
            )

            // 2. Apply exposure adjustment, switch to Film Poster, verify matte-black lock
            vm.updateAdjustmentLive { it.copy(exposure = 0.25f, contrast = 1.12f) }
            vm.finishAdjustmentDrag()
            vm.selectPrintFrame(filmPosterDef)
            vm.setCustomBorderColor(Color.WHITE)
            assertEquals(
                "Film Poster matte-black border colour must remain locked against incompatible light overrides",
                filmPosterDef.defaultBorderColorArgb,
                vm.uiState.value.editState.frameCustomization.effectiveBorderColorArgb()
            )
            assertFalse(
                "Film Poster must suppress handwritten memory area so captions never collide with Memories",
                vm.uiState.value.editState.frameCustomization.effectiveShowMemoryArea(true)
            )

            // 3. Toggle Signature OFF -> Undo -> Redo -> Toggle Signature back ON
            vm.setSignatureEnabled(false)
            assertFalse(vm.uiState.value.editState.signatureWatermark.enabled)
            assertTrue(vm.uiState.value.canUndo)

            vm.undo()
            assertTrue("Undo must restore Film Poster centered signature ON", vm.uiState.value.editState.signatureWatermark.enabled)
            assertTrue(vm.uiState.value.canRedo)

            vm.redo()
            assertFalse("Redo must re-apply Film Poster signature OFF", vm.uiState.value.editState.signatureWatermark.enabled)

            vm.setSignatureEnabled(true)
            assertTrue(vm.uiState.value.editState.signatureWatermark.enabled)

            // 4. Rapidly invoke saveEdits 10 times synchronously -> must execute strictly ONCE!
            val savedCallbacks = AtomicInteger(0)
            repeat(10) {
                vm.saveEdits {
                    savedCallbacks.incrementAndGet()
                }
            }
            assertTrue("isSaving must flip synchronously on first saveEdits() call", vm.uiState.value.isSaving)

            awaitCondition { !vm.uiState.value.isSaving && savedCallbacks.get() > 0 }
            // Give any stray duplicate coroutine a chance to surface if the guard failed
            delay(150L)
            assertEquals("10 rapid duplicate save clicks must invoke onSaved strictly ONCE", 1, savedCallbacks.get())
            assertFalse("isSaving must return to false after completion", vm.uiState.value.isSaving)

            // 5. Verify saved high-res rendered Film Poster JPEG & untouched original file
            val persisted = repo.getById(savedInitial.id)
            assertNotNull(persisted)
            val renderedFile = File(persisted!!.renderedPath)
            assertTrue("Exported rendered JPEG must exist", renderedFile.exists() && renderedFile.length() > 1024L)

            val decoded = BitmapFactory.decodeFile(renderedFile.absolutePath)
            assertNotNull("Exported Film Poster JPEG must decode cleanly", decoded)
            try {
                assertTrue("Exported Film Poster must be high resolution", decoded!!.width >= 600 && decoded.height >= 800)
                // Right margin is matte-black, left edge has warm orange light leak
                val rightMargin = decoded[decoded.width - 14, decoded.height / 2]
                assertTrue("Exported Film Poster right margin must stay deep matte black", Color.red(rightMargin) < 32 && Color.blue(rightMargin) < 32)
                val topLeftLeak = decoded[8, (decoded.height * 0.15f).toInt()]
                assertTrue("Exported Film Poster left edge must retain warm orange analog light leak", Color.red(topLeftLeak) > 175 && Color.red(topLeftLeak) > Color.blue(topLeftLeak) + 75)
            } finally {
                decoded?.recycle()
            }

            // Original file must be 100% byte-for-byte untouched
            assertArrayEquals(
                "Original captured JPEG must remain byte-for-byte untouched after editing & saving",
                origBytesBefore,
                origFile.readBytes()
            )
        } finally {
            db.close()
            origFile.delete()
        }
    }

    @Test
    fun previewBackdropSkipsDuplicateForegroundAndForegroundAccentsClipToRoundedCorners() {
        val renderer = PrintFrameRenderer(app)
        val magazineState = PhotoEditState(
            format = PhotoFormat.STANDARD_PHOTO,
            frameCustomization = FrameCustomizationState(
                frameId = PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID,
                addFrameToStandard = true
            )
        )
        val metrics = renderer.resolveMetrics(400, 520, magazineState)
        assertTrue("Magazine Cover must have rounded corners", metrics.cornerRadiusPx > 4f)
        val photoRect = RectF(0f, 0f, 400f, 520f)

        // 1. Backdrop canvas with drawForegroundAccents = false must NOT waste work drawing Magazine Cover foreground overlays
        val backdropBmp = createBitmap(metrics.totalWidthPx, metrics.totalHeightPx)
        val fgBmp = createBitmap(metrics.totalWidthPx, metrics.totalHeightPx)
        try {
            renderer.renderFramePaperAndDecorations(
                canvas = Canvas(backdropBmp),
                metrics = metrics,
                photoRects = listOf(photoRect),
                editState = magazineState,
                drawForegroundAccents = false,
                drawPhotos = {}
            )
            // Uniform dark base fill without foreground white barcode / typography
            assertEquals(backdropBmp[200, 260], backdropBmp[metrics.totalWidthPx - 40, metrics.totalHeightPx - 30])

            // 2. Foreground canvas must clip cleanly to metrics.cornerRadiusPx so extreme corner (0,0) stays transparent!
            fgBmp.eraseColor(Color.TRANSPARENT)
            renderer.renderForegroundFrameAccents(
                canvas = Canvas(fgBmp),
                metrics = metrics,
                photoRects = listOf(photoRect),
                editState = magazineState
            )
            assertEquals(
                "Extreme top-left corner outside rounded clip path must remain transparent in live preview",
                0,
                Color.alpha(fgBmp[0, 0])
            )
            assertEquals(
                "Extreme top-right corner outside rounded clip path must remain transparent in live preview",
                0,
                Color.alpha(fgBmp[metrics.totalWidthPx - 1, 0])
            )
            assertTrue(
                "Top readability gradient inside rounded bounds must still render cleanly",
                Color.alpha(fgBmp[metrics.totalWidthPx / 2, 10]) > 100
            )
        } finally {
            backdropBmp.recycle()
            fgBmp.recycle()
            renderer.trimCaches()
        }
    }

    @Test
    fun compactWidthEditorKeepsCheckmarkSaveButtonVisibleAndHidesDeadPosterCustomizeControls() = runBlocking {
        val (db, repo) = createInMemoryRepo()
        val processor = PolaroidImageProcessor(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
        val origFile = repo.createTempCaptureFile()
        createSampleJpeg(origFile, width = 480, height = 600)

        try {
            val saved = repo.saveCapturedPhoto(
                originalFile = origFile,
                format = PhotoFormat.CLASSIC_POLAROID,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "",
                showDateStamp = false,
                autoExportToGallery = false
            ).getOrThrow()

            val vm = EditorViewModel(
                photoId = saved.id,
                photoRepository = repo,
                imageProcessor = processor,
                soundAndHaptics = sound
            )
            awaitCondition { !vm.uiState.value.isLoading && vm.uiState.value.photo != null }

            val thumbCache = PresetThumbnailCache(app)
            val frameRenderer = PrintFrameRenderer(app)
            val frameThumbCache = FrameThumbnailCache(frameRenderer)

            composeTestRule.setContent {
                SnaporaTheme {
                    Box(modifier = Modifier.size(width = 320.dp, height = 640.dp)) {
                        EditorScreen(
                            viewModel = vm,
                            presetThumbnailCache = thumbCache,
                            frameRenderer = frameRenderer,
                            frameThumbnailCache = frameThumbCache,
                            onBack = {},
                            onSaved = {}
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // 1. Compact 320dp screen: icon-only checkmark Save button stays visible, >= 48dp, inside viewport, zero "Save" text
            composeTestRule.onNodeWithText("Save", substring = true, ignoreCase = true).assertDoesNotExist()
            val saveBtn = composeTestRule.onNodeWithTag("editor_save_button")
            saveBtn.assertIsDisplayed()
            saveBtn.assertWidthIsAtLeast(48.dp)
            saveBtn.assertHeightIsAtLeast(48.dp)
            saveBtn.assertContentDescriptionEquals("Save edits")
            val bounds = saveBtn.getUnclippedBoundsInRoot()
            assertTrue(
                "Checkmark Save button right edge (${bounds.right}) must fit cleanly inside 320dp viewport",
                bounds.right <= 320.dp
            )

            // 2. Select Frames -> Magazine Cover -> Customize -> verify dead-end controls are hidden
            vm.selectTab(EditorTab.FRAMES)
            vm.selectFrameCategory(PrintFrameCategory.POSTER)
            vm.selectPrintFrame(PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID))
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("editor_frame_category_row").performScrollToKey("customize_toggle")
            composeTestRule.onNodeWithTag("editor_frame_customize_toggle").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("editor_frame_color_palette").assertDoesNotExist()
            composeTestRule.onNodeWithTag("editor_frame_thickness_slider").assertDoesNotExist()
            composeTestRule.onNodeWithTag("editor_frame_texture_slider").assertDoesNotExist()
            composeTestRule.onNodeWithTag("editor_frame_memory_area_switch").assertDoesNotExist()
            composeTestRule.onNodeWithTag("editor_frame_corner_slider").assertIsDisplayed()

            // 3. Switch to Film Poster -> Customize -> border colour & memory area hidden, thickness & corner sliders active
            vm.selectPrintFrame(PrintFrameRegistry.findById(PrintFrameRegistry.POSTER_FILM_POSTER_ID))
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("editor_frame_color_palette").assertDoesNotExist()
            composeTestRule.onNodeWithTag("editor_frame_memory_area_switch").assertDoesNotExist()
            composeTestRule.onNodeWithTag("editor_frame_thickness_slider").assertIsDisplayed()

            frameRenderer.trimCaches()
            frameThumbCache.trimCaches()
        } finally {
            db.close()
            origFile.delete()
        }
    }

    @Test
    fun saveFailureResetsSavingSpinnerCleanlyAndSurfacesErrorMessage() = runBlocking {
        val (db, repo) = createInMemoryRepo()
        val processor = PolaroidImageProcessor(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
        val origFile = repo.createTempCaptureFile()
        createSampleJpeg(origFile, width = 360, height = 420)

        try {
            val saved = repo.saveCapturedPhoto(
                originalFile = origFile,
                format = PhotoFormat.CLASSIC_POLAROID,
                filter = FilmFilter.ORIGINAL,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "",
                showDateStamp = false,
                autoExportToGallery = false
            ).getOrThrow()

            val vm = EditorViewModel(
                photoId = saved.id,
                photoRepository = repo,
                imageProcessor = processor,
                soundAndHaptics = sound
            )
            awaitCondition { !vm.uiState.value.isLoading && vm.uiState.value.photo != null }

            // Delete record behind EditorViewModel's back to force a genuine save failure
            repo.deletePhoto(saved)

            var onSavedCalled = false
            vm.saveEdits { onSavedCalled = true }

            awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.errorMessage != null }
            assertFalse("onSaved must NOT be invoked when persistence fails", onSavedCalled)
            assertFalse("isSaving spinner must cleanly reset on failure", vm.uiState.value.isSaving)
            assertTrue(
                "Error message must explain save failure",
                vm.uiState.value.errorMessage!!.contains("no longer exists", ignoreCase = true)
            )
        } finally {
            db.close()
            origFile.delete()
        }
    }

    @Test
    fun settingsScreenHidesDeveloperCameraTestingSectionWhilePreservingFooterAndSections() {
        val settingsRepo = SettingsRepository(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }

        assertTrue("Test must run against debug build where section previously appeared", BuildConfig.DEBUG)

        composeTestRule.setContent {
            SnaporaTheme {
                SettingsScreen(
                    settingsRepository = settingsRepo,
                    soundAndHaptics = sound,
                    onBack = {},
                    onOpenPrivacyPolicy = {},
                    onOpenCameraDiagnostics = {},
                    onReplayOnboarding = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Developer Camera Testing Mode heading, card, switches, and webcam copy must be completely absent
        composeTestRule.onNodeWithText("DEVELOPER", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Camera Testing Mode", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Android Emulator webcam", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_camera_testing_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_emulator_lens_demo_toggle").assertDoesNotExist()

        // Core adjacent Settings sections, version banner, and handcrafted footer remain cleanly intact
        composeTestRule.onNodeWithTag("settings_camera_diagnostics_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("PRIVACY & ABOUT").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("RetroGrade v${BuildConfig.VERSION_NAME}").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_developer_signature").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Soumyadeep", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun savedCameraTestingPreferencesAreIgnoredOnPhysicalPhoneAndActiveOnEmulator() = runBlocking {
        val (db, repo) = createInMemoryRepo()
        val settingsRepo = SettingsRepository(app)
        val processor = PolaroidImageProcessor(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }

        val rearLens = PhysicalCameraLens(
            id = "direct:0",
            openCameraId = "0",
            physicalCameraId = "0",
            isLogicalSubCamera = false,
            logicalParentId = null,
            facing = CameraFacingKind.BACK,
            lensType = LensType.PRIMARY_WIDE,
            routingMode = CameraRoutingMode.DIRECT_PHYSICAL,
            verificationStatus = LensVerificationStatus.VERIFIED_HARDWARE_LENS,
            focalLengthsMm = listOf(5.4f),
            primaryFocalLengthMm = 5.4f,
            sensorWidthMm = 7.2f,
            sensorHeightMm = 5.4f,
            equivalentFocalLengthMm = 24f,
            horizontalFovDeg = 74f,
            opticalMagnification = 1f
        )
        val externalWebcamLens = PhysicalCameraLens(
            id = "direct:webcam_0",
            openCameraId = "webcam_0",
            physicalCameraId = "webcam_0",
            isLogicalSubCamera = false,
            logicalParentId = null,
            facing = CameraFacingKind.EXTERNAL,
            lensType = LensType.EXTERNAL,
            routingMode = CameraRoutingMode.DIRECT_PHYSICAL,
            verificationStatus = LensVerificationStatus.VERIFIED_HARDWARE_LENS,
            focalLengthsMm = listOf(4.0f),
            primaryFocalLengthMm = 4.0f,
            sensorWidthMm = 4.8f,
            sensorHeightMm = 3.6f,
            equivalentFocalLengthMm = 28f,
            horizontalFovDeg = 65f,
            opticalMagnification = 1f
        )

        val physicalPhoneProfile = DeviceHardwareProfile(
            manufacturer = "Google",
            brand = "google",
            model = "Pixel 9 Pro",
            deviceName = "caiman",
            androidVersionRelease = "15",
            sdkInt = 35,
            socName = "Tensor G4",
            chipsetFamily = ChipsetFamily.GOOGLE_TENSOR,
            highestHardwareLevelLabel = "LEVEL_3",
            accessibleCameraIds = listOf("0", "webcam_0"),
            logicalMappings = emptyList(),
            allLenses = listOf(rearLens, externalWebcamLens),
            compatibilityNotes = emptyList(),
            isEmulator = false
        )
        val emulatorProfile = physicalPhoneProfile.copy(
            model = "sdk_gphone64_x86_64",
            deviceName = "emu64xa",
            isEmulator = true
        )

        var settingsCollectorJob: kotlinx.coroutines.Job? = null
        try {
            // Simulate stale saved Camera Testing Mode preferences left over from an earlier debug build
            settingsRepo.setCameraTestingModeEnabled(true)
            settingsRepo.setSelectedTestCameraId("webcam_0")
            settingsRepo.setEmulatorLensDemoEnabled(true)

            val vm = CameraViewModel(repo, settingsRepo, processor, sound)
            settingsCollectorJob = launch(Dispatchers.Unconfined) { vm.settings.collect {} }
            awaitCondition { vm.settings.value.cameraTestingModeEnabled && vm.settings.value.selectedTestCameraId == "webcam_0" }

            // 1. Physical Android smartphone: stale testing preference & emulator demo MUST NEVER activate
            vm.onHardwareProfileDiscovered(physicalPhoneProfile)
            ShadowLooper.idleMainLooper()
            assertFalse("Emulator lens demo must stay disabled on physical phones", vm.uiState.value.isEmulatorLensDemoActive)
            assertNull("Stale selectedTestCameraId must not leak into preferredCameraId on physical phones", vm.uiState.value.preferredCameraId)
            assertEquals("Physical smartphone must select primary rear camera, ignoring stale webcam_0", "0", vm.uiState.value.activePhysicalLens?.openCameraId)

            // 2. Android Emulator / Google AI Studio environment: automatic emulator testing continues working
            vm.onHardwareProfileDiscovered(emulatorProfile)
            ShadowLooper.idleMainLooper()
            assertTrue("Emulator lens demo must stay automatically active inside debug emulator environment", vm.uiState.value.isEmulatorLensDemoActive)
            assertEquals("Emulator environment still honors internal testing camera preference", "webcam_0", vm.uiState.value.activePhysicalLens?.openCameraId)
        } finally {
            settingsCollectorJob?.cancel()
            settingsRepo.setCameraTestingModeEnabled(false)
            settingsRepo.setEmulatorLensDemoEnabled(true)
            db.close()
            processor.trimCaches()
        }
    }
}
