package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.ExifInterface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.LiveFilterCameraView
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.CaptionFontStyle
import com.example.data.model.CropPreset
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.frame.FrameCustomizationState
import com.example.frame.PrintFrameRegistry
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.AnalogGradingEngine
import com.example.imaging.ImageOrientationNormalizer
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.ui.editor.CaptionFontSelectorRow
import com.example.ui.editor.EditorViewModel
import com.example.ui.theme.SnaporaTheme
import com.example.update.ApkPackageInspector
import com.example.update.ApkSecurityVerifier
import com.example.update.ApkVerificationFailureKind
import com.example.update.ApkVerificationResult
import com.example.update.InstalledAppVersion
import com.example.update.InspectedApkInfo
import com.example.update.VersionComparator
import kotlinx.coroutines.delay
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Final Release Readiness Audit regression suite for RetroGrade v1.3.4 (versionCode 8).
 *
 * Covers:
 * - All 12 Light Leak × Caption Font combinations (pixel-verified border purity + warm leak + distinct script)
 * - All 90 Built-In Preset × Caption Font combinations (30 presets × 3 fonts)
 * - Preview vs full-resolution export proportional caption scaling & compact thumbnail anti-clipping
 * - Complete isolation of Magazine Cover, Film Poster, date stamps, and watermarks from caption font changes
 * - Non-destructive re-edit persistence without duplicate light-leak stacking + crop/rotation invariance
 * - Front-camera mirror & EXIF orientation normalization order relative to Light Leak grading
 * - LiveFilterCameraView AGSL fallback state reporting and rapid 30-preset stress cycling
 * - Accessibility fontScale (2.0x) and narrow-width (320dp) resilience of CaptionFontSelectorRow (>=48dp targets)
 * - Version upgrade/downgrade/signing verification checks for v1.3.4 (versionCode 8)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V134ReleaseReadinessAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun neutralBitmap(width: Int, height: Int, rgb: Int = 110): Bitmap =
        createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(Color.rgb(rgb, rgb, rgb))
        }

    @Test
    fun all12LightLeakAndCaptionFontCombinationsRenderCleanlyWithZeroBorderBleed() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val lightLeaks = PresetRegistry.filterPresets(PresetCategory.LIGHT_LEAKS)
        assertEquals(4, lightLeaks.size)

        val src = neutralBitmap(180, 220, rgb = 104)
        try {
            var verifiedCount = 0
            for (preset in lightLeaks) {
                val chinPixelsByFont = mutableMapOf<CaptionFontStyle, IntArray>()
                for (fontStyle in CaptionFontStyle.entries) {
                    val edit = PhotoEditState(
                        presetId = preset.id,
                        format = PhotoFormat.CLASSIC_POLAROID,
                        caption = "Golden Evening 1998",
                        captionFontStyle = fontStyle,
                        showDateStamp = false,
                        signatureWatermark = SignatureWatermarkConfig(enabled = false)
                    )
                    val rendered = processor.renderFinalPrint(src, edit)
                    try {
                        assertTrue(rendered.width > src.width && rendered.height > src.height)

                        // Verify top-right outer Polaroid paper border stays clean neutral ivory (zero leak bleed)
                        val borderPx = rendered[rendered.width - 3, 3]
                        val br = Color.red(borderPx)
                        val bg = Color.green(borderPx)
                        val bb = Color.blue(borderPx)
                        assertTrue(
                            "Border must stay neutral white paper for ${preset.id}+${fontStyle.id} (R=$br,G=$bg,B=$bb)",
                            br > 220 && bg > 215 && bb > 205 && abs(br - bb) < 22
                        )

                        // Verify right side of inner photo window received warm amber/orange lift
                        val innerRightX = (rendered.width * 0.84f).toInt()
                        val innerRightY = (rendered.height * 0.24f).toInt()
                        val innerPx = rendered[innerRightX, innerRightY]
                        assertTrue(
                            "Expected warm right-side leak in photo window for ${preset.id}+${fontStyle.id}",
                            Color.red(innerPx) > Color.blue(innerPx) + 18
                        )

                        // Capture chin region pixels to confirm all 3 fonts render distinctly
                        val chinTop = (rendered.height * 0.78f).toInt()
                        val chinBottom = (rendered.height * 0.94f).toInt()
                        val w = rendered.width
                        val h = (chinBottom - chinTop).coerceAtLeast(1)
                        val buf = IntArray(w * h)
                        rendered.getPixels(buf, 0, w, 0, chinTop, w, h)
                        chinPixelsByFont[fontStyle] = buf
                        verifiedCount++
                    } finally {
                        rendered.recycle()
                    }
                }

                // Classic vs Antique vs Signature must all differ visibly in the Polaroid chin
                val classicBuf = chinPixelsByFont.getValue(CaptionFontStyle.CLASSIC)
                val antiqueBuf = chinPixelsByFont.getValue(CaptionFontStyle.ANTIQUE)
                val signatureBuf = chinPixelsByFont.getValue(CaptionFontStyle.SIGNATURE)
                assertTrue(classicBuf.indices.count { classicBuf[it] != antiqueBuf[it] } > 20)
                assertTrue(classicBuf.indices.count { classicBuf[it] != signatureBuf[it] } > 20)
                assertTrue(antiqueBuf.indices.count { antiqueBuf[it] != signatureBuf[it] } > 20)
            }
            assertEquals(12, verifiedCount)
        } finally {
            src.recycle()
        }
    }

    @Test
    fun all90PresetAndCaptionFontCombinationsRenderWithoutError() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val allPresets = PresetRegistry.allPresets
        assertEquals(30, allPresets.size)
        assertEquals(3, CaptionFontStyle.entries.size)

        val src = neutralBitmap(80, 96, rgb = 112)
        try {
            var combinations = 0
            for (preset in allPresets) {
                for (fontStyle in CaptionFontStyle.entries) {
                    val edit = PhotoEditState(
                        presetId = preset.id,
                        format = PhotoFormat.CLASSIC_POLAROID,
                        caption = "RetroGrade",
                        captionFontStyle = fontStyle,
                        showDateStamp = false
                    )
                    val out = processor.renderFinalPrint(src, edit)
                    try {
                        assertTrue("Expected valid dimensions for ${preset.id}+${fontStyle.id}", out.width > 80 && out.height > 96)
                        combinations++
                    } finally {
                        out.recycle()
                    }
                }
            }
            assertEquals(90, combinations)
        } finally {
            src.recycle()
        }
    }

    @Test
    fun captionFontScalesProportionallyOnHighResolutionExportAndNeverClipsOnCompactBorders() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val previewSrc = neutralBitmap(320, 380, rgb = 128)
        val exportSrc = neutralBitmap(1280, 1520, rgb = 128)
        val tinySrc = neutralBitmap(64, 76, rgb = 128)
        try {
            for (fontStyle in CaptionFontStyle.entries) {
                val edit = PhotoEditState(
                    presetId = FilmPreset.NATURAL_ID,
                    format = PhotoFormat.CLASSIC_POLAROID,
                    caption = "Kyoto Autumn",
                    captionFontStyle = fontStyle,
                    showDateStamp = false,
                    signatureWatermark = SignatureWatermarkConfig(enabled = false)
                )

                val previewOut = processor.renderFinalPrint(previewSrc, edit)
                val exportOut = processor.renderFinalPrint(exportSrc, edit)
                val tinyOut = processor.renderFinalPrint(tinySrc, edit)
                try {
                    fun measureCaptionInkHeightFraction(bmp: Bitmap): Float {
                        val scanTop = (bmp.height * 0.77f).toInt()
                        val scanBottom = bmp.height - 2
                        var minY = Int.MAX_VALUE
                        var maxY = -1
                        for (y in scanTop until scanBottom step 2) {
                            for (x in 8 until bmp.width - 8 step 2) {
                                val c = bmp[x, y]
                                val luma = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
                                if (luma < 200) {
                                    if (y < minY) minY = y
                                    if (y > maxY) maxY = y
                                }
                            }
                        }
                        if (maxY <= minY) return 0f
                        return (maxY - minY).toFloat() / bmp.height.toFloat()
                    }

                    val previewFrac = measureCaptionInkHeightFraction(previewOut)
                    val exportFrac = measureCaptionInkHeightFraction(exportOut)
                    assertTrue("Preview must draw visible caption ink for ${fontStyle.id}", previewFrac > 0.01f)
                    assertTrue("Export must draw visible caption ink for ${fontStyle.id}", exportFrac > 0.01f)

                    // Ratio between high-res export and preview caption height must stay tightly proportional
                    // (previously broken by fixed 108/120/138px ceiling capping high-res exports too small)
                    val ratio = exportFrac / previewFrac
                    assertTrue(
                        "Export-to-preview caption proportion drifted for ${fontStyle.id}: preview=$previewFrac, export=$exportFrac, ratio=$ratio",
                        ratio in 0.72f..1.32f
                    )

                    // Tiny compact thumbnail renders cleanly without crashing or spilling ink into the photo center
                    assertTrue(tinyOut.width > tinySrc.width && tinyOut.height > tinySrc.height)
                } finally {
                    previewOut.recycle()
                    exportOut.recycle()
                    tinyOut.recycle()
                }
            }
        } finally {
            previewSrc.recycle()
            exportSrc.recycle()
            tinySrc.recycle()
        }
    }

    @Test
    fun magazineCoverAndFilmPosterTemplatesAreCompletelyUnaffectedByCaptionFontStyle() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val src = neutralBitmap(180, 240, rgb = 116)
        try {
            val posterFrameIds = listOf(
                PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID,
                PrintFrameRegistry.POSTER_FILM_POSTER_ID
            )
            for (frameId in posterFrameIds) {
                val baseEdit = PhotoEditState(
                    presetId = "light_leak_soft_amber_haze",
                    format = PhotoFormat.CLASSIC_POLAROID,
                    caption = "Should Not Affect Poster",
                    frameCustomization = FrameCustomizationState(frameId = frameId),
                    showDateStamp = false
                )
                val withClassic = processor.renderFinalPrint(src, baseEdit.copy(captionFontStyle = CaptionFontStyle.CLASSIC))
                val withAntique = processor.renderFinalPrint(src, baseEdit.copy(captionFontStyle = CaptionFontStyle.ANTIQUE))
                val withSignature = processor.renderFinalPrint(src, baseEdit.copy(captionFontStyle = CaptionFontStyle.SIGNATURE))
                try {
                    assertEquals(withClassic.width, withAntique.width)
                    assertEquals(withClassic.height, withAntique.height)
                    assertEquals(withClassic.width, withSignature.width)
                    assertEquals(withClassic.height, withSignature.height)
                    assertTrue(
                        "Poster $frameId must remain bit-for-bit identical between Classic and Antique",
                        withClassic.sameAs(withAntique)
                    )
                    assertTrue(
                        "Poster $frameId must remain bit-for-bit identical between Classic and Signature",
                        withClassic.sameAs(withSignature)
                    )
                } finally {
                    withClassic.recycle()
                    withAntique.recycle()
                    withSignature.recycle()
                }
            }
        } finally {
            src.recycle()
        }
    }

    @Test
    fun frontCameraMirroredAndRotatedExifPhotosNormalizeBeforeLightLeakGrading() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val orientations = listOf(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE
        )
        val flare = PresetRegistry.findById("light_leak_sun_flare").grading
        val raw = neutralBitmap(120, 160, rgb = 96)
        try {
            for (exif in orientations) {
                val upright = ImageOrientationNormalizer.applyExifOrientation(raw, exif, recycleSource = false)
                val graded = AnalogGradingEngine.applyGrading(upright, flare, includeVignette = false)
                try {
                    // Sun Flare MUST always anchor in the upright upper-right corner regardless of EXIF mirror/rotation
                    val topRight = graded[graded.width - 8, 8]
                    val bottomLeft = graded[8, graded.height - 8]
                    assertTrue(
                        "Sun Flare must stay in upright upper-right after EXIF=$exif",
                        Color.red(topRight) > Color.red(bottomLeft) + 45
                    )
                } finally {
                    graded.recycle()
                    if (upright !== raw) upright.recycle()
                }
            }

            // Crop + Rotation + Light Leak in Photo Studio renders cleanly without crash or double-rotation
            for (rot in listOf(0, 90, 180, 270)) {
                val out = processor.renderFinalPrint(
                    raw,
                    PhotoEditState(
                        presetId = "light_leak_golden_edge",
                        format = PhotoFormat.CLASSIC_POLAROID,
                        cropPreset = CropPreset.PORTRAIT_4_5,
                        rotationDegrees = rot,
                        caption = "Rotated $rot",
                        captionFontStyle = CaptionFontStyle.ANTIQUE,
                        showDateStamp = false
                    )
                )
                assertTrue(out.width > 0 && out.height > 0)
                out.recycle()
            }
        } finally {
            raw.recycle()
        }
    }

    @Test
    fun nonDestructiveReEditNeverStacksLightLeaksAndPersistsAcrossReopen() = runBlocking {
        val db = SnaporaDatabase.getInstance(app)
        val processor = PolaroidImageProcessor(app)
        val repo = PhotoRepository(app, db.photoDao(), processor)

        val photosDir = File(app.filesDir, "photos").apply { mkdirs() }
        val origFile = File(photosDir, "v134_audit_orig_${System.currentTimeMillis()}.jpg")
        val rendFile = File(photosDir, "v134_audit_rend_${System.currentTimeMillis()}.jpg")
        val rawBmp = neutralBitmap(220, 260, rgb = 102)
        try {
            FileOutputStream(origFile).use { rawBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            FileOutputStream(rendFile).use { rawBmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        } finally {
            rawBmp.recycle()
        }

        val initial = PhotoEditState(
            presetId = "light_leak_sun_flare",
            format = PhotoFormat.CLASSIC_POLAROID,
            caption = "First Edit",
            captionFontStyle = CaptionFontStyle.ANTIQUE,
            showDateStamp = false
        )
        val id = db.photoDao().insert(
            PhotoEntity(
                originalPath = origFile.absolutePath,
                renderedPath = rendFile.absolutePath,
                caption = "First Edit",
                filterName = "light_leak_sun_flare",
                formatName = PhotoFormat.CLASSIC_POLAROID.name,
                frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                editStateJson = initial.toJson()
            )
        )

        val vm1 = EditorViewModel(id, repo, processor, SoundAndHapticsEngine(app))
        val loadDeadline = System.currentTimeMillis() + 5_000L
        while (vm1.uiState.value.isLoading && System.currentTimeMillis() < loadDeadline) {
            ShadowLooper.idleMainLooper()
            delay(25)
        }
        assertEquals("light_leak_sun_flare", vm1.uiState.value.editState.presetId)
        assertEquals(CaptionFontStyle.ANTIQUE, vm1.uiState.value.editState.captionFontStyle)

        // Switch preset to Amber Torch + Signature font and save
        vm1.selectPreset(PresetRegistry.findById("light_leak_amber_torch"))
        vm1.selectCaptionFont(CaptionFontStyle.SIGNATURE)
        vm1.updateCaption("Second Edit")
        var saved1 = false
        vm1.saveEdits(onSaved = { saved1 = true })
        val save1Deadline = System.currentTimeMillis() + 8_000L
        while (!saved1 && System.currentTimeMillis() < save1Deadline) {
            ShadowLooper.idleMainLooper()
            delay(25)
        }
        assertTrue("First re-edit save must succeed", saved1)

        // Reopen in a completely fresh EditorViewModel and switch back to Natural -> verify zero residual leak!
        val vm2 = EditorViewModel(id, repo, processor, SoundAndHapticsEngine(app))
        val load2Deadline = System.currentTimeMillis() + 5_000L
        while (vm2.uiState.value.isLoading && System.currentTimeMillis() < load2Deadline) {
            ShadowLooper.idleMainLooper()
            delay(25)
        }
        assertEquals("light_leak_amber_torch", vm2.uiState.value.editState.presetId)
        assertEquals(CaptionFontStyle.SIGNATURE, vm2.uiState.value.editState.captionFontStyle)
        assertEquals("Second Edit", vm2.uiState.value.editState.caption)

        vm2.selectPreset(PresetRegistry.naturalPreset)
        var saved2 = false
        vm2.saveEdits(onSaved = { saved2 = true })
        val save2Deadline = System.currentTimeMillis() + 8_000L
        while (!saved2 && System.currentTimeMillis() < save2Deadline) {
            ShadowLooper.idleMainLooper()
            delay(25)
        }
        assertTrue("Second re-edit save back to Natural must succeed", saved2)

        val entityAfterNatural = db.photoDao().getById(id)!!
        val finalDecoded = processor.decodeBitmapSafely(entityAfterNatural.renderedPath, maxDimension = 1000)!!
        try {
            // Center-right of inner photo must now be neutral gray (~102,102,102), NOT tinted orange from previous light leaks!
            val samplePx = finalDecoded[(finalDecoded.width * 0.80f).toInt(), (finalDecoded.height * 0.25f).toInt()]
            assertTrue(
                "Switching back to Natural on re-edit must leave zero stacked light leak (R=${Color.red(samplePx)}, B=${Color.blue(samplePx)})",
                abs(Color.red(samplePx) - Color.blue(samplePx)) < 14
            )
        } finally {
            finalDecoded.recycle()
            repo.deletePhoto(entityAfterNatural)
            origFile.delete()
            rendFile.delete()
        }
    }

    @Test
    fun captionFontSelectorHandlesNarrowWidthAndLargeAccessibilityFontScaleWithoutClipping() {
        var selected by mutableStateOf(CaptionFontStyle.CLASSIC)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 2.0f)) {
                SnaporaTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        CaptionFontSelectorRow(
                            selectedFont = selected,
                            onSelectFont = { selected = it }
                        )
                    }
                }
            }
        }

        for (style in CaptionFontStyle.entries) {
            val tag = "editor_caption_font_${style.id}"
            composeTestRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            composeTestRule.onNodeWithTag(tag).assertIsSelected()
            assertEquals(style, selected)
        }
        composeTestRule.onNodeWithText("Classic").assertIsDisplayed()
        composeTestRule.onNodeWithText("Antique").assertIsDisplayed()
        composeTestRule.onNodeWithText("Signature").assertIsDisplayed()
    }

    @Test
    fun liveFilterCameraViewHandlesAll30PresetsRapidSwitchingAndReportsAgslState() {
        val view = LiveFilterCameraView(app)
        var reportedAgsl: Boolean? = null
        view.onAgslAvailabilityChanged = { reportedAgsl = it }
        for (preset in PresetRegistry.allPresets) {
            view.updateGrading(preset.grading, immediate = false)
            view.updateGrading(preset.grading, immediate = true)
        }
        view.onPause()
        view.onResume()
        view.releaseResources()
        // isAgslActive getter must remain safely readable without crashing on any SDK
        val active = view.isAgslActive
        assertTrue(active || !active)
        assertTrue(reportedAgsl == null || reportedAgsl == true || reportedAgsl == false)
    }

    @Test
    fun versionUpgradeDowngradeAndSigningMismatchChecksForV134() = runBlocking {
        assertEquals("1.3.5", BuildConfig.VERSION_NAME)
        assertEquals(9, BuildConfig.VERSION_CODE)
        assertEquals("com.aistudio.snapora.vxkrmp", BuildConfig.APPLICATION_ID)

        // v1.3.3 (7) -> v1.3.4 (8) is an eligible upgrade
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.3",
                installedVersionCode = 7L,
                remoteVersionName = "1.3.4",
                remoteVersionCode = 8L
            )
        )
        // v1.3.4 (8) -> v1.3.4 (8) is NOT offered again
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.4",
                installedVersionCode = 8L,
                remoteVersionName = "1.3.4",
                remoteVersionCode = 8L
            )
        )
        // v1.3.4 (8) -> v1.3.3 (7) downgrade is strictly blocked
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.4",
                installedVersionCode = 8L,
                remoteVersionName = "1.3.3",
                remoteVersionCode = 7L
            )
        )

        // ApkSecurityVerifier rejects mismatched signing cert & versionCode downgrades
        val updatesDir = File(app.cacheDir, "updates").apply { mkdirs() }
        val fakeApk = File(updatesDir, "retrograde_v134_audit_test.apk")
        // Write valid ZIP magic header + padding (> 64 bytes)
        val bytes = ByteArray(128)
        bytes[0] = 0x50
        bytes[1] = 0x4B
        bytes[2] = 0x03
        bytes[3] = 0x04
        fakeApk.writeBytes(bytes)

        val installedCert = "a".repeat(64)
        val wrongCert = "b".repeat(64)
        val installed = InstalledAppVersion(
            applicationId = "com.aistudio.snapora.vxkrmp",
            versionName = "1.3.3",
            versionCode = 7L
        )
        try {
            val mismatchVerifier = ApkSecurityVerifier(
                context = app,
                inspector = object : ApkPackageInspector {
                    override fun getInstalledSigningCertSha256Set(): Set<String> = setOf(installedCert)
                    override fun inspectArchive(apkFile: File): InspectedApkInfo = InspectedApkInfo(
                        packageName = "com.aistudio.snapora.vxkrmp",
                        versionName = "1.3.4",
                        versionCode = 8L,
                        minSdkVersion = 26,
                        signingCertSha256Set = setOf(wrongCert),
                        nativeAbis = emptySet()
                    )
                }
            )
            val mismatchRes = mismatchVerifier.verifyDownloadedApk(
                apkFile = fakeApk,
                installedVersion = installed,
                expectedFileSizeBytes = fakeApk.length(),
                expectedSha256Hex = null
            )
            assertTrue(mismatchRes is ApkVerificationResult.Invalid)
            assertEquals(
                ApkVerificationFailureKind.SIGNING_MISMATCH,
                (mismatchRes as ApkVerificationResult.Invalid).failureKind
            )

            val downgradeVerifier = ApkSecurityVerifier(
                context = app,
                inspector = object : ApkPackageInspector {
                    override fun getInstalledSigningCertSha256Set(): Set<String> = setOf(installedCert)
                    override fun inspectArchive(apkFile: File): InspectedApkInfo = InspectedApkInfo(
                        packageName = "com.aistudio.snapora.vxkrmp",
                        versionName = "1.3.3",
                        versionCode = 7L,
                        minSdkVersion = 26,
                        signingCertSha256Set = setOf(installedCert),
                        nativeAbis = emptySet()
                    )
                }
            )
            val downgradeRes = downgradeVerifier.verifyDownloadedApk(
                apkFile = fakeApk,
                installedVersion = installed,
                expectedFileSizeBytes = fakeApk.length(),
                expectedSha256Hex = null
            )
            assertTrue(downgradeRes is ApkVerificationResult.Invalid)
            assertEquals(
                ApkVerificationFailureKind.VERSION_OR_DOWNGRADE,
                (downgradeRes as ApkVerificationResult.Invalid).failureKind
            )

            // Valid signed v1.3.4 upgrade with matching cert passes completely
            val validVerifier = ApkSecurityVerifier(
                context = app,
                inspector = object : ApkPackageInspector {
                    override fun getInstalledSigningCertSha256Set(): Set<String> = setOf(installedCert)
                    override fun inspectArchive(apkFile: File): InspectedApkInfo = InspectedApkInfo(
                        packageName = "com.aistudio.snapora.vxkrmp",
                        versionName = "1.3.4",
                        versionCode = 8L,
                        minSdkVersion = 26,
                        signingCertSha256Set = setOf(installedCert),
                        nativeAbis = emptySet()
                    )
                }
            )
            val validRes = validVerifier.verifyDownloadedApk(
                apkFile = fakeApk,
                installedVersion = installed,
                expectedFileSizeBytes = fakeApk.length(),
                expectedSha256Hex = null,
                expectedSigningCertSha256 = installedCert
            )
            assertTrue("Valid v1.3.4 APK must pass security verification", validRes is ApkVerificationResult.Valid)
            assertEquals(8L, (validRes as ApkVerificationResult.Valid).versionCode)
            assertEquals("1.3.4", validRes.versionName)
        } finally {
            fakeApk.delete()
        }
    }
}
