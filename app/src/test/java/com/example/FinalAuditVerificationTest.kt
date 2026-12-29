package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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
import com.example.frame.PrintFrameRegistry
import com.example.frame.SignaturePosition
import com.example.frame.SignatureSize
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import com.example.ui.editor.EditorViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.SnaporaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Final release-readiness regression tests covering:
 * 1. Exact developer signature rendering at the bottom of Settings ("Made with ❤️ by Soumyadeep").
 * 2. EditorViewModel non-destructive Frames + RetroGrade Signature workflow (undo, redo, reset, save, preference persistence).
 * 3. Standard mode borderless default + opt-in frame toggle + reset back to borderless.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FinalAuditVerificationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var photoRepository: PhotoRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var soundAndHaptics: SoundAndHapticsEngine

    @Before
    fun setUp() {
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
        runBlocking {
            settingsRepository.setSignatureWatermarkPreference(SignatureWatermarkConfig.DEFAULT)
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
        }
        database.close()
        File(context.filesDir, "photos").deleteRecursively()
    }

    @Test
    fun settingsScreen_rendersExactDeveloperSignatureAtBottom() {
        composeTestRule.setContent {
            SnaporaTheme {
                SettingsScreen(
                    settingsRepository = settingsRepository,
                    soundAndHaptics = soundAndHaptics,
                    onBack = {},
                    onOpenPrivacyPolicy = {},
                    onReplayOnboarding = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("settings_developer_signature")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("Made with ❤️ by Soumyadeep")
    }

    @Test
    fun editorViewModel_frameCustomizationAndSignature_supportsUndoRedoResetAndSave() = runBlocking {
        val rawFile = photoRepository.createTempCaptureFile()
        val rawBmp = createBitmap(480, 640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 128, 164))
        }
        FileOutputStream(rawFile).use { rawBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        rawBmp.recycle()
        val originalLength = rawFile.length()

        val saved = photoRepository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.CLASSIC_POLAROID,
            filter = FilmFilter.ORIGINAL,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Golden Afternoon",
            showDateStamp = true,
            autoExportToGallery = false
        ).getOrThrow()

        val vm = EditorViewModel(
            photoId = saved.id,
            photoRepository = photoRepository,
            imageProcessor = processor,
            soundAndHaptics = soundAndHaptics,
            settingsRepository = settingsRepository
        )

        withTimeout(5_000L) {
            while (vm.uiState.value.isLoading) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20L)
            }
        }

        // Default state: Original White, automatic RetroGrade Signature ON (Bottom Right, Small, 78%)
        assertEquals(PrintFrameRegistry.ORIGINAL_WHITE_ID, vm.uiState.value.editState.frameCustomization.frameId)
        assertTrue("Signature watermark must default to ON for new captures", vm.uiState.value.editState.signatureWatermark.enabled)
        assertEquals(SignaturePosition.BOTTOM_RIGHT, vm.uiState.value.editState.signatureWatermark.position)
        assertEquals(SignatureSize.SMALL, vm.uiState.value.editState.signatureWatermark.size)
        assertEquals(SignatureWatermarkConfig.DEFAULT_OPACITY, vm.uiState.value.editState.signatureWatermark.opacity, 0.01f)

        // Switch frame -> Vintage Aged Polaroid -> Modern Editorial -> Undo -> Redo
        vm.selectPrintFrame(PrintFrameRegistry.findById(PrintFrameRegistry.AGED_POLAROID_ID))
        assertEquals(PrintFrameRegistry.AGED_POLAROID_ID, vm.uiState.value.editState.frameCustomization.frameId)
        assertTrue(vm.uiState.value.canUndo)

        vm.selectPrintFrame(PrintFrameRegistry.findById(PrintFrameRegistry.EDITORIAL_ID))
        assertEquals(PrintFrameRegistry.EDITORIAL_ID, vm.uiState.value.editState.frameCustomization.frameId)

        vm.undo()
        assertEquals(PrintFrameRegistry.AGED_POLAROID_ID, vm.uiState.value.editState.frameCustomization.frameId)
        assertTrue(vm.uiState.value.canRedo)

        vm.redo()
        assertEquals(PrintFrameRegistry.EDITORIAL_ID, vm.uiState.value.editState.frameCustomization.frameId)

        // Toggle OFF then back ON & customize position/size/opacity per-photo
        vm.setSignatureEnabled(false)
        assertFalse(vm.uiState.value.editState.signatureWatermark.enabled)
        vm.setSignatureEnabled(true)
        vm.setSignaturePosition(SignaturePosition.BOTTOM_CENTER)
        vm.setSignatureSize(SignatureSize.SMALL)
        vm.updateSignatureOpacityLive(0.75f)
        vm.finishSignatureOpacityDrag()

        assertTrue(vm.uiState.value.editState.signatureWatermark.enabled)
        assertEquals(SignaturePosition.BOTTOM_CENTER, vm.uiState.value.editState.signatureWatermark.position)
        assertEquals(SignatureSize.SMALL, vm.uiState.value.editState.signatureWatermark.size)
        assertEquals(0.75f, vm.uiState.value.editState.signatureWatermark.opacity, 0.01f)

        // Save edits and verify original capture file was NEVER altered
        var savedComplete = false
        vm.saveEdits { savedComplete = true }
        withTimeout(5_000L) {
            while (!savedComplete) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20L)
            }
        }
        assertTrue("Expected saveEdits callback to fire", savedComplete)
        assertEquals("Original raw photo must remain untouched", originalLength, rawFile.length())

        val reloaded = photoRepository.getById(saved.id)!!
        val parsed = PhotoEditState.fromJsonOrDefaults(
            json = reloaded.editStateJson,
            fallbackFilterName = reloaded.filterName,
            fallbackFormatName = reloaded.formatName,
            fallbackFrameName = reloaded.frameStyleName,
            fallbackCaption = reloaded.caption
        )
        assertEquals(PrintFrameRegistry.EDITORIAL_ID, parsed.frameCustomization.frameId)
        assertTrue(parsed.signatureWatermark.enabled)
        assertEquals(SignaturePosition.BOTTOM_CENTER, parsed.signatureWatermark.position)

        // Reset frame back to Original White without losing caption or photo
        vm.resetFrameToOriginalWhite()
        assertEquals(PrintFrameRegistry.ORIGINAL_WHITE_ID, vm.uiState.value.editState.frameCustomization.frameId)
        assertEquals("Golden Afternoon", vm.uiState.value.editState.caption)
    }

    @Test
    fun editorViewModel_standardModeRemainsBorderlessByDefaultAndSupportsOptInFrameToggle() = runBlocking {
        val rawFile = photoRepository.createTempCaptureFile()
        val rawBmp = createBitmap(480, 640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(120, 95, 70))
        }
        FileOutputStream(rawFile).use { rawBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        rawBmp.recycle()

        val saved = photoRepository.saveCapturedPhoto(
            originalFile = rawFile,
            format = PhotoFormat.STANDARD_PHOTO,
            filter = FilmFilter.ORIGINAL,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "",
            showDateStamp = false,
            autoExportToGallery = false,
            standardAspectRatio = StandardAspectRatio.RATIO_3_4,
            capturedInLandscape = false
        ).getOrThrow()

        val vm = EditorViewModel(
            photoId = saved.id,
            photoRepository = photoRepository,
            imageProcessor = processor,
            soundAndHaptics = soundAndHaptics,
            settingsRepository = settingsRepository
        )

        withTimeout(5_000L) {
            while (vm.uiState.value.isLoading) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20L)
            }
        }

        // Standard mode is strictly borderless with automatic subtle signature enabled by default
        assertFalse(vm.uiState.value.editState.frameCustomization.addFrameToStandard)
        assertTrue(vm.uiState.value.editState.signatureWatermark.enabled)

        // User can manually turn off signature on this Standard photo without affecting borderless status
        vm.setSignatureEnabled(false)
        assertFalse(vm.uiState.value.editState.signatureWatermark.enabled)
        assertFalse(vm.uiState.value.editState.frameCustomization.addFrameToStandard)

        // User opts in to adding a print border on Standard photo
        vm.toggleAddFrameToStandard()
        assertTrue(vm.uiState.value.editState.frameCustomization.addFrameToStandard)

        // Reset restores borderless Standard default
        vm.resetFrameToOriginalWhite()
        assertFalse(vm.uiState.value.editState.frameCustomization.addFrameToStandard)
    }
}
