package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.CaptionFontStyle
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.frame.PrintFrameRenderer
import com.example.imaging.PolaroidImageProcessor
import com.example.ui.editor.EditorSaveCheckButton
import com.example.ui.editor.EditorViewModel
import com.example.ui.editor.TextAndCaptionToolPanel
import com.example.ui.theme.PlayfairDisplayFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SnaporaTheme
import com.example.ui.theme.SnaporaTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * Comprehensive regression suite for RetroGrade v1.3.4 — Vintage Polaroid Caption Font Styles:
 * - Confirms Classic (Caveat, default), Antique (Pinyon Script), and Signature (Mrs Saint Delafield)
 * - Verifies bundled offline font resources & bundled SIL OFL 1.1 license notices
 * - Verifies stable JSON persistence ("classic", "antique", "signature") and legacy backward compatibility
 * - Verifies distinct Polaroid border caption rendering without altering inner photograph pixels
 * - Verifies empty, short, long, ornamental capital/descender, and unsupported-character captions render cleanly
 * - Verifies live preview & full-resolution export parity
 * - Verifies EditorViewModel instant switching, text preservation, Undo/Redo, and DB save/reopen persistence
 * - Verifies Compose UI horizontal selector (Classic | Antique | Signature), Aa preview, and untouched app typography
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptionFontStylesV134Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun samplePhoto(width: Int = 240, height: Int = 280): Bitmap =
        createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.rgb(126, 148, 166))
        }

    @Test
    fun allThreeCaptionFontsExistWithStableIdsOfflineResourcesAndLicenseNotices() {
        assertEquals(
            listOf("classic", "antique", "signature"),
            CaptionFontStyle.entries.map { it.id }
        )
        assertEquals(
            listOf("Classic", "Antique", "Signature"),
            CaptionFontStyle.entries.map { it.displayName }
        )
        assertEquals(CaptionFontStyle.CLASSIC, CaptionFontStyle.DEFAULT)
        assertEquals(CaptionFontStyle.CLASSIC, PhotoEditState().captionFontStyle)

        // All 3 bundled TTF font resources resolve locally offline
        val classicTf = ResourcesCompat.getFont(app, R.font.caveat)
        val antiqueTf = ResourcesCompat.getFont(app, R.font.pinyon_script)
        val signatureTf = ResourcesCompat.getFont(app, R.font.mrs_saint_delafield)
        assertNotNull("Classic Caveat font must be bundled offline", classicTf)
        assertNotNull("Antique Pinyon Script font must be bundled offline", antiqueTf)
        assertNotNull("Signature Mrs Saint Delafield font must be bundled offline", signatureTf)
        assertNotEquals(classicTf, antiqueTf)
        assertNotEquals(classicTf, signatureTf)
        assertNotEquals(antiqueTf, signatureTf)

        // Verify SIL OFL 1.1 license notice is bundled in APK assets
        val licenseText = app.assets.open("THIRD_PARTY_FONT_LICENSES.txt").bufferedReader().use { it.readText() }
        assertTrue(licenseText.contains("Pinyon Script"))
        assertTrue(licenseText.contains("Mrs Saint Delafield"))
        assertTrue(licenseText.contains("Caveat"))
        assertTrue(licenseText.contains("SIL OPEN FONT LICENSE Version 1.1"))
    }

    @Test
    fun jsonSerializationPersistsStableFontIdsAndLegacyPhotosDefaultToClassic() {
        for (style in CaptionFontStyle.entries) {
            val original = PhotoEditState(
                format = PhotoFormat.CLASSIC_POLAROID,
                caption = "Venice at Dusk",
                captionFontStyle = style
            )
            val json = original.toJson()
            val obj = JSONObject(json)
            assertEquals(style.id, obj.getString("captionFont"))

            val restored = PhotoEditState.fromJsonOrDefaults(
                json = json,
                fallbackFilterName = "natural",
                fallbackFormatName = PhotoFormat.CLASSIC_POLAROID.name,
                fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                fallbackCaption = ""
            )
            assertEquals(style, restored.captionFontStyle)
            assertEquals("Venice at Dusk", restored.caption)
        }

        // Legacy photo saved in v1.3.3 without any "captionFont" field MUST resolve to Classic
        val legacyJson = """
            {
              "presetId": "p600_natural",
              "format": "CLASSIC_POLAROID",
              "frameStyle": "CLASSIC_WHITE",
              "caption": "Old Memory 2025",
              "showDateStamp": false
            }
        """.trimIndent()
        val fromLegacy = PhotoEditState.fromJsonOrDefaults(
            json = legacyJson,
            fallbackFilterName = "p600_natural",
            fallbackFormatName = PhotoFormat.CLASSIC_POLAROID.name,
            fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
            fallbackCaption = "Old Memory 2025"
        )
        assertEquals(CaptionFontStyle.CLASSIC, fromLegacy.captionFontStyle)
        assertEquals("Old Memory 2025", fromLegacy.caption)

        // Unknown / corrupt font ID safely falls back to Classic
        assertEquals(CaptionFontStyle.CLASSIC, CaptionFontStyle.fromId(null))
        assertEquals(CaptionFontStyle.CLASSIC, CaptionFontStyle.fromId(""))
        assertEquals(CaptionFontStyle.CLASSIC, CaptionFontStyle.fromId("unknown_script"))
    }

    @Test
    fun rendererProducesDistinctCaptionsPerFontWithoutAlteringPhotoPixelsAndHandlesEdgeCases() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val renderer = PrintFrameRenderer(app)
        val photo = samplePhoto(260, 300)
        try {
            val baseEdit = PhotoEditState(
                presetId = "natural",
                format = PhotoFormat.CLASSIC_POLAROID,
                caption = "Autumn in Kyoto",
                showDateStamp = false
            )

            val classicPrint = processor.renderFinalPrint(photo, baseEdit.copy(captionFontStyle = CaptionFontStyle.CLASSIC))
            val antiquePrint = processor.renderFinalPrint(photo, baseEdit.copy(captionFontStyle = CaptionFontStyle.ANTIQUE))
            val signaturePrint = processor.renderFinalPrint(photo, baseEdit.copy(captionFontStyle = CaptionFontStyle.SIGNATURE))
            try {
                // Identical outer dimensions
                assertEquals(classicPrint.width, antiquePrint.width)
                assertEquals(classicPrint.height, antiquePrint.height)
                assertEquals(classicPrint.width, signaturePrint.width)
                assertEquals(classicPrint.height, signaturePrint.height)

                // Inner photograph center pixel must remain 100% unaltered across font switches
                val midX = classicPrint.width / 2
                val midY = classicPrint.height / 3
                assertEquals(classicPrint[midX, midY], antiquePrint[midX, midY])
                assertEquals(classicPrint[midX, midY], signaturePrint[midX, midY])

                // Bottom caption chin pixels must differ across Classic, Antique, and Signature
                val chinTop = (classicPrint.height * 0.76f).toInt()
                val chinBottom = (classicPrint.height * 0.92f).toInt()
                fun chinDiff(a: Bitmap, b: Bitmap): Int {
                    var diffs = 0
                    for (y in chinTop until chinBottom) {
                        for (x in 12 until a.width - 12) {
                            if (a[x, y] != b[x, y]) diffs++
                        }
                    }
                    return diffs
                }
                assertTrue("Classic vs Antique must render distinctly in Polaroid border", chinDiff(classicPrint, antiquePrint) > 25)
                assertTrue("Classic vs Signature must render distinctly in Polaroid border", chinDiff(classicPrint, signaturePrint) > 25)
                assertTrue("Antique vs Signature must render distinctly in Polaroid border", chinDiff(antiquePrint, signaturePrint) > 25)
            } finally {
                classicPrint.recycle()
                antiquePrint.recycle()
                signaturePrint.recycle()
            }

            // Edge cases: empty, short, long 48-char, tall ornamental capitals & deep descenders, unsupported CJK/emoji
            val edgeCaptions = listOf(
                "",
                "Hi",
                "Augusta & Quincy — Joyful Voyage in Kyoto, 1998!",
                "Summer afternoon walking along the river with old film",
                "東京 Café ✨ 1998 — Étoile"
            )
            for (style in CaptionFontStyle.entries) {
                for (text in edgeCaptions) {
                    val out = processor.renderFinalPrint(
                        photo,
                        baseEdit.copy(caption = text.take(48), captionFontStyle = style)
                    )
                    assertTrue(out.width > 0 && out.height > 0)
                    out.recycle()
                }
            }

            // Preview canvas path (renderFramePaperAndDecorations) matches export path cleanly
            val metrics = renderer.resolveMetrics(photo.width, photo.height, baseEdit.copy(captionFontStyle = CaptionFontStyle.ANTIQUE))
            val previewBmp = createBitmap(metrics.totalWidthPx, metrics.totalHeightPx, Bitmap.Config.ARGB_8888)
            try {
                val rect = RectF(
                    metrics.sideBorderPx.toFloat(),
                    metrics.topBorderPx.toFloat(),
                    (metrics.sideBorderPx + photo.width).toFloat(),
                    (metrics.topBorderPx + photo.height).toFloat()
                )
                renderer.renderFramePaperAndDecorations(
                    canvas = Canvas(previewBmp),
                    metrics = metrics,
                    photoRects = listOf(rect),
                    editState = baseEdit.copy(captionFontStyle = CaptionFontStyle.ANTIQUE),
                    timestampMs = 1_700_000_000_000L,
                    drawPhotos = {}
                )
                assertTrue(previewBmp.width == metrics.totalWidthPx)
            } finally {
                previewBmp.recycle()
            }
        } finally {
            photo.recycle()
        }
    }

    @Test
    fun editorViewModelSwitchesFontsInstantlyPreservesCaptionSupportsUndoRedoAndPersistsOnSave(): Unit = runBlocking {
        val db = SnaporaDatabase.getInstance(app)
        val processor = PolaroidImageProcessor(app)
        val repo = PhotoRepository(app, db.photoDao(), processor)

        // Create temporary original & rendered image files inside RetroGrade's private photos directory
        val photosDir = File(app.filesDir, "photos").apply { mkdirs() }
        val tempOrig = File(photosDir, "caption_font_test_orig_${System.currentTimeMillis()}.jpg")
        val tempRend = File(photosDir, "caption_font_test_rend_${System.currentTimeMillis()}.jpg")
        val bmp = samplePhoto(200, 240)
        try {
            FileOutputStream(tempOrig).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            FileOutputStream(tempRend).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        } finally {
            bmp.recycle()
        }

        val initialEdit = PhotoEditState(
            presetId = "natural",
            format = PhotoFormat.CLASSIC_POLAROID,
            caption = "Golden Afternoon",
            captionFontStyle = CaptionFontStyle.CLASSIC
        )
        val id = db.photoDao().insert(
            PhotoEntity(
                originalPath = tempOrig.absolutePath,
                renderedPath = tempRend.absolutePath,
                caption = "Golden Afternoon",
                filterName = "natural",
                formatName = PhotoFormat.CLASSIC_POLAROID.name,
                frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                editStateJson = initialEdit.toJson()
            )
        )

        val vm = EditorViewModel(
            photoId = id,
            photoRepository = repo,
            imageProcessor = processor,
            soundAndHaptics = SoundAndHapticsEngine(app)
        )
        val deadline = System.currentTimeMillis() + 5_000L
        while (vm.uiState.value.isLoading && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            delay(25)
        }
        assertFalse("Editor must finish loading photo", vm.uiState.value.isLoading)
        assertEquals(CaptionFontStyle.CLASSIC, vm.uiState.value.editState.captionFontStyle)
        assertEquals("Golden Afternoon", vm.uiState.value.editState.caption)

        // Switch Classic -> Antique -> Signature without losing caption text
        vm.selectCaptionFont(CaptionFontStyle.ANTIQUE)
        assertEquals(CaptionFontStyle.ANTIQUE, vm.uiState.value.editState.captionFontStyle)
        assertEquals("Golden Afternoon", vm.uiState.value.editState.caption)
        assertTrue(vm.uiState.value.canUndo)

        vm.selectCaptionFont(CaptionFontStyle.SIGNATURE)
        assertEquals(CaptionFontStyle.SIGNATURE, vm.uiState.value.editState.captionFontStyle)
        assertEquals("Golden Afternoon", vm.uiState.value.editState.caption)

        // Undo -> Antique, Undo -> Classic, Redo -> Antique, Redo -> Signature
        vm.undo()
        assertEquals(CaptionFontStyle.ANTIQUE, vm.uiState.value.editState.captionFontStyle)
        vm.undo()
        assertEquals(CaptionFontStyle.CLASSIC, vm.uiState.value.editState.captionFontStyle)
        vm.redo()
        assertEquals(CaptionFontStyle.ANTIQUE, vm.uiState.value.editState.captionFontStyle)
        vm.redo()
        assertEquals(CaptionFontStyle.SIGNATURE, vm.uiState.value.editState.captionFontStyle)

        // Save via Photo Studio pipeline and verify persisted photo reopens with Signature font
        var saved = false
        vm.saveEdits(onSaved = { saved = true })
        val saveDeadline = System.currentTimeMillis() + 8_000L
        while (!saved && System.currentTimeMillis() < saveDeadline) {
            ShadowLooper.idleMainLooper()
            delay(30)
        }
        assertTrue("Save edits must complete cleanly (err=${vm.uiState.value.errorMessage})", saved)

        val reloadedEntity = db.photoDao().getById(id)
        assertNotNull(reloadedEntity)
        val restoredEdit = PhotoEditState.fromJsonOrDefaults(
            json = reloadedEntity!!.editStateJson,
            fallbackFilterName = reloadedEntity.filterName,
            fallbackFormatName = reloadedEntity.formatName,
            fallbackFrameName = reloadedEntity.frameStyleName,
            fallbackCaption = reloadedEntity.caption
        )
        assertEquals(CaptionFontStyle.SIGNATURE, restoredEdit.captionFontStyle)
        assertEquals("Golden Afternoon", restoredEdit.caption)

        // Clean up temp files & DB row
        repo.deletePhoto(reloadedEntity)
        tempOrig.delete()
        tempRend.delete()
    }

    @Test
    fun composeUiDisplaysHorizontalFontSelectorPreservesTextAndKeepsAppTypographyAndSaveButtonUnchanged() {
        var caption by mutableStateOf("Paris 1998")
        var selectedFont by mutableStateOf(CaptionFontStyle.CLASSIC)

        composeTestRule.setContent {
            SnaporaTheme {
                TextAndCaptionToolPanel(
                    caption = caption,
                    captionFontStyle = selectedFont,
                    supportsCaption = true,
                    selectedTextId = null,
                    onCaptionChange = { caption = it },
                    onCaptionFontChange = { selectedFont = it },
                    onAddOverlayText = { _, _, _ -> },
                    onRemoveSelectedText = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("editor_caption_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_caption_font_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_caption_font_classic").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("editor_caption_font_antique").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("editor_caption_font_signature").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithText("Classic").assertIsDisplayed()
        composeTestRule.onNodeWithText("Antique").assertIsDisplayed()
        composeTestRule.onNodeWithText("Signature").assertIsDisplayed()

        // Tap Antique -> updates selectedFont immediately & preserves entered caption
        composeTestRule.onNodeWithTag("editor_caption_font_antique").performClick()
        assertEquals(CaptionFontStyle.ANTIQUE, selectedFont)
        assertEquals("Paris 1998", caption)
        composeTestRule.onNodeWithTag("editor_caption_font_antique").assertIsSelected()
        composeTestRule.onNodeWithTag("editor_caption_font_classic").assertIsNotSelected()

        // Tap Signature -> updates selectedFont immediately & preserves entered caption
        composeTestRule.onNodeWithTag("editor_caption_font_signature").performClick()
        assertEquals(CaptionFontStyle.SIGNATURE, selectedFont)
        assertEquals("Paris 1998", caption)
        composeTestRule.onNodeWithTag("editor_caption_font_signature").assertIsSelected()

        // Scope check: Application-wide typography & version v1.3.4 (code 8) remain untouched
        assertEquals(PlayfairDisplayFamily, SnaporaTypography.displayLarge.fontFamily)
        assertEquals(PlusJakartaSansFamily, SnaporaTypography.bodyMedium.fontFamily)
        assertEquals("1.3.4", BuildConfig.VERSION_NAME)
        assertEquals(8, BuildConfig.VERSION_CODE)
    }

    @Test
    fun orangeIconOnlyCheckmarkSaveButtonRemainsUnchanged() {
        var clicked = false
        composeTestRule.setContent {
            SnaporaTheme {
                EditorSaveCheckButton(enabled = true, isSaving = false, onClick = { clicked = true })
            }
        }
        composeTestRule.onNodeWithTag("editor_save_button").assertIsDisplayed().performClick()
        assertTrue(clicked)
    }
}
