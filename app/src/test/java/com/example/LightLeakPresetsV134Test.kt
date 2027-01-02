package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import com.example.camera.LiveFilterCameraView
import com.example.data.local.SettingsRepository
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.imaging.AnalogGradingEngine
import com.example.imaging.PolaroidImageProcessor
import com.example.imaging.PresetThumbnailCache
import com.example.preset.FilmPreset
import com.example.preset.LightLeakXmpDefinitions
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.preset.XmpPresetParser
import com.example.update.VersionComparator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Comprehensive regression suite for RetroGrade v1.3.4 — Light Leak Film Presets Update:
 * - Verifies exact 30 built-in presets (26 existing preserved + 4 new Light Leaks appended)
 * - Verifies XMP parsing of all 4 attached Adobe XMP light leak presets (global + radial + linear masks)
 * - Verifies horizontal mirroring & visual reference placement for Soft Amber Haze, Sun Flare, Golden Edge, Amber Torch
 * - Verifies zero residual light leak when returning to Natural
 * - Verifies Photo Studio intensity slider scaling of both global grading & localized masks
 * - Verifies Portrait & Landscape consistency, Polaroid border immutability across all 5 modes, and thumbnails
 * - Verifies category filtering, search, favorites, recents, live preview switching, and v1.3.4 (versionCode 8) upgrade eligibility
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LightLeakPresetsV134Test {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun solidBitmap(width: Int, height: Int, color: Int): Bitmap =
        createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(color)
        }

    @Test
    fun registryContainsExact30BuiltInPresetsWithLightLeaksCollectionAndPreservedOrder() {
        val all = PresetRegistry.allPresets
        assertEquals("RetroGrade v1.3.4 must contain exactly 30 built-in presets", 30, all.size)
        assertEquals("All 30 built-in preset IDs must be unique", 30, all.map { it.id }.toSet().size)

        // Ordering & defaults
        assertEquals(FilmPreset.NATURAL_ID, all.first().id)
        assertEquals("p600_natural", PresetRegistry.defaultCameraPreset.id)

        // Collection breakdown: 1 + 10 + 7 + 5 + 3 + 4 = 30
        val collectionCounts = all.groupingBy { it.collection }.eachCount()
        assertEquals(1, collectionCounts["Original"])
        assertEquals(10, collectionCounts["Polaroid & Instant"])
        assertEquals(7, collectionCounts["35mm Film"])
        assertEquals(5, collectionCounts["Vintage & Editorial"])
        assertEquals(3, collectionCounts["Night & Flash"])
        assertEquals(4, collectionCounts["Light Leaks"])

        val lightLeaks = PresetRegistry.filterPresets(PresetCategory.LIGHT_LEAKS)
        assertEquals(4, lightLeaks.size)
        assertEquals(
            listOf(
                Triple("light_leak_soft_amber_haze", "Light Leak Daylight - Soft Amber Haze", "Amber Haze"),
                Triple("light_leak_sun_flare", "Light Leak Daylight - Sun Flare", "Sun Flare"),
                Triple("light_leak_golden_edge", "Light Leak Daylight - Golden Edge", "Golden Edge"),
                Triple("light_leak_amber_torch", "Light Leak Night - Amber Torch", "Amber Torch")
            ),
            lightLeaks.map { Triple(it.id, it.name, it.shortName) }
        )

        // Appended strictly at the end after Midnight Blue
        assertEquals("midnight_blue", all[25].id)
        assertEquals("light_leak_soft_amber_haze", all[26].id)
        assertEquals("light_leak_sun_flare", all[27].id)
        assertEquals("light_leak_golden_edge", all[28].id)
        assertEquals("light_leak_amber_torch", all[29].id)

        // Legacy retired preset backward compatibility untouched
        assertNotNull(PresetRegistry.findByIdIncludingLegacy("dusty_memories"))
    }

    @Test
    fun xmpParserAccuratelyParsesGlobalAndLocalizedRadialLinearMasksForAll4Presets() {
        val soft = XmpPresetParser.parseToGradingParams(LightLeakXmpDefinitions.SOFT_AMBER_HAZE_XMP)
        val flare = XmpPresetParser.parseToGradingParams(LightLeakXmpDefinitions.SUN_FLARE_XMP)
        val golden = XmpPresetParser.parseToGradingParams(LightLeakXmpDefinitions.GOLDEN_EDGE_XMP)
        val torch = XmpPresetParser.parseToGradingParams(LightLeakXmpDefinitions.AMBER_TORCH_XMP)

        // All 4 must have active radial + linear masks parsed from <crs:MaskGroupBasedCorrections>
        listOf(soft, flare, golden, torch).forEach { grading ->
            assertTrue("Expected radial light leak mask active", grading.radialLeak.isEffectivelyActive)
            assertTrue("Expected linear light leak mask active", grading.linearLeak.isEffectivelyActive)
            assertTrue("Expected hasLightLeakMasks == true", grading.hasLightLeakMasks)
            assertFalse("Light leak preset must not be identity", grading.isIdentity)
        }

        // Verify XMP hue / saturation / exposure fidelity
        assertEquals(38f, soft.radialLeak.toningHueDeg, 0.01f)
        assertEquals(0.45f, soft.radialLeak.toningSaturation, 0.01f)
        assertEquals(0.30f, soft.radialLeak.localExposure, 0.01f)

        assertEquals(26f, flare.radialLeak.toningHueDeg, 0.01f)
        assertEquals(0.60f, flare.radialLeak.toningSaturation, 0.01f)
        assertEquals(0.42f, flare.radialLeak.localExposure, 0.01f)

        assertEquals(46f, golden.radialLeak.toningHueDeg, 0.01f)
        assertEquals(0.60f, golden.radialLeak.toningSaturation, 0.01f)

        assertEquals(34f, torch.radialLeak.toningHueDeg, 0.01f)
        assertEquals(0.65f, torch.radialLeak.toningSaturation, 0.01f)
        assertEquals(0.50f, torch.radialLeak.localExposure, 0.01f)
        // Night preset must have cooler global temperature than Daylight presets
        assertTrue("Amber Torch global temperature must be cooler than daylight presets", torch.temperature < soft.temperature)
    }

    @Test
    fun visualReferenceAlignmentMirroringAndDistinctnessAcrossAll4LightLeakPresets() {
        val soft = PresetRegistry.findById("light_leak_soft_amber_haze").grading
        val flare = PresetRegistry.findById("light_leak_sun_flare").grading
        val golden = PresetRegistry.findById("light_leak_golden_edge").grading
        val torch = PresetRegistry.findById("light_leak_amber_torch").grading

        // 1. Soft Amber Haze: adapted right-side broad diffused warm amber haze (right warmer than far-left)
        val softRight = AnalogGradingEngine.gradeSingleRgbAt(0.42f, 0.42f, 0.42f, 0.90f, 0.34f, soft)
        val softLeft = AnalogGradingEngine.gradeSingleRgbAt(0.42f, 0.42f, 0.42f, 0.08f, 0.82f, soft)
        assertTrue("Soft Amber Haze must lift warmth on right edge", softRight.first > softLeft.first + 0.08f)
        assertTrue("Soft Amber Haze right edge must have warm amber R > G > B", softRight.first > softRight.second && softRight.second > softRight.third)

        // 2. Sun Flare: mirrored from upper-left to UPPER-RIGHT corner matching Reference Image 2
        val flareTopRight = AnalogGradingEngine.gradeSingleRgbAt(0.42f, 0.42f, 0.42f, 0.92f, 0.08f, flare)
        val flareBottomLeft = AnalogGradingEngine.gradeSingleRgbAt(0.42f, 0.42f, 0.42f, 0.10f, 0.86f, flare)
        assertTrue("Sun Flare must concentrate intensely in upper-right corner", flareTopRight.first > flareBottomLeft.first + 0.25f)
        assertTrue("Sun Flare upper-right must be brighter/stronger than Soft Amber Haze", flareTopRight.first > softRight.first)
        assertTrue("Sun Flare must have strong warm orange bloom R > G > B", flareTopRight.first > flareTopRight.second && flareTopRight.second > flareTopRight.third)

        // 3. Golden Edge: original XMP right-edge geometry preserved with golden-yellow hue (higher G/R ratio than Sun Flare)
        val goldenRight = AnalogGradingEngine.gradeSingleRgbAt(0.42f, 0.42f, 0.42f, 0.92f, 0.26f, golden)
        val goldenCenter = AnalogGradingEngine.gradeSingleRgbAt(0.42f, 0.42f, 0.42f, 0.45f, 0.50f, golden)
        assertTrue("Golden Edge must illuminate right edge brighter than center", goldenRight.first > goldenCenter.first + 0.18f)
        val goldenGreenRatio = goldenRight.second / goldenRight.first.coerceAtLeast(0.01f)
        val flareGreenRatio = flareTopRight.second / flareTopRight.first.coerceAtLeast(0.01f)
        assertTrue("Golden Edge (hue 46) must read more golden-yellow than orange Sun Flare (hue 26)", goldenGreenRatio > flareGreenRatio)

        // 4. Amber Torch: mirrored from left-edge to RIGHT-EDGE with cool deep night ambient on left
        val torchRight = AnalogGradingEngine.gradeSingleRgbAt(0.32f, 0.32f, 0.32f, 0.92f, 0.54f, torch)
        val torchLeft = AnalogGradingEngine.gradeSingleRgbAt(0.32f, 0.32f, 0.32f, 0.10f, 0.50f, torch)
        assertTrue("Amber Torch must project strong warm amber torch on right edge", torchRight.first > torchLeft.first + 0.25f)
        assertTrue("Amber Torch left shadow region must remain cool night blue/teal (B >= R)", torchLeft.third >= torchLeft.first)

        // All 4 presets produce measurably distinct outputs on identical neutral image
        val neutral = solidBitmap(64, 80, Color.rgb(112, 112, 112))
        try {
            val rendered = listOf(soft, flare, golden, torch).map {
                AnalogGradingEngine.applyGrading(neutral, it, includeVignette = false)
            }
            try {
                for (i in rendered.indices) {
                    for (j in i + 1 until rendered.size) {
                        var diff = 0L
                        for (y in 0 until 80 step 4) {
                            for (x in 0 until 64 step 4) {
                                val c1 = rendered[i][x, y]
                                val c2 = rendered[j][x, y]
                                diff += kotlin.math.abs(Color.red(c1) - Color.red(c2)) +
                                    kotlin.math.abs(Color.green(c1) - Color.green(c2)) +
                                    kotlin.math.abs(Color.blue(c1) - Color.blue(c2))
                            }
                        }
                        assertTrue("Light leak presets $i and $j must be visually distinct", diff > 800L)
                    }
                }
            } finally {
                rendered.forEach { it.recycle() }
            }
        } finally {
            neutral.recycle()
        }
    }

    @Test
    fun naturalPresetLeavesZeroResidualLightLeakAndIsBitForBitIdentity() {
        val natural = PresetRegistry.findById(FilmPreset.NATURAL_ID)
        assertFalse(natural.grading.hasLightLeakMasks)
        assertTrue(natural.grading.isIdentity)

        val src = solidBitmap(48, 48, Color.rgb(118, 134, 152))
        val out = AnalogGradingEngine.applyGrading(src, natural.grading, includeVignette = false)
        try {
            assertEquals(src[42, 6], out[42, 6])
            assertEquals(src[24, 24], out[24, 24])
            assertEquals(src[6, 42], out[6, 42])
        } finally {
            src.recycle()
            out.recycle()
        }
    }

    @Test
    fun photoStudioIntensitySliderScalesBothGlobalGradingAndLocalizedMasksMonotonically() {
        val flarePreset = PresetRegistry.findById("light_leak_sun_flare")
        val state0 = PhotoEditState(presetId = flarePreset.id, presetIntensity = 0f).resolveGradingParams()
        val state50 = PhotoEditState(presetId = flarePreset.id, presetIntensity = 0.5f).resolveGradingParams()
        val state100 = PhotoEditState(presetId = flarePreset.id, presetIntensity = 1.0f).resolveGradingParams()

        assertFalse("0% intensity must disable localized masks completely", state0.hasLightLeakMasks)
        assertTrue("50% intensity must keep masks active at half strength", state50.hasLightLeakMasks)
        assertTrue("100% intensity must keep masks at full strength", state100.hasLightLeakMasks)

        val p0 = AnalogGradingEngine.gradeSingleRgbAt(0.40f, 0.40f, 0.40f, 0.92f, 0.08f, state0)
        val p50 = AnalogGradingEngine.gradeSingleRgbAt(0.40f, 0.40f, 0.40f, 0.92f, 0.08f, state50)
        val p100 = AnalogGradingEngine.gradeSingleRgbAt(0.40f, 0.40f, 0.40f, 0.92f, 0.08f, state100)

        assertTrue("Red flare lift must scale monotonically 0% < 50% < 100%", p0.first < p50.first && p50.first < p100.first)
        assertTrue("Radial effectiveStrength must scale monotonically", state0.radialLeak.effectiveStrength < state50.radialLeak.effectiveStrength && state50.radialLeak.effectiveStrength < state100.radialLeak.effectiveStrength)
    }

    @Test
    fun portraitLandscapeAll5FormatsPolaroidBorderImmutabilityAndThumbnailsWorkCleanly(): Unit = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val portraitSrc = solidBitmap(120, 160, Color.rgb(100, 108, 118))
        val landscapeSrc = solidBitmap(160, 120, Color.rgb(100, 108, 118))
        try {
            // Portrait & Landscape both keep Sun Flare anchored in upper-right corner
            val pGraded = AnalogGradingEngine.applyGrading(portraitSrc, PresetRegistry.findById("light_leak_sun_flare").grading)
            val lGraded = AnalogGradingEngine.applyGrading(landscapeSrc, PresetRegistry.findById("light_leak_sun_flare").grading)
            try {
                assertTrue(Color.red(pGraded[112, 10]) > Color.red(pGraded[10, 148]) + 45)
                assertTrue(Color.red(lGraded[150, 10]) > Color.red(lGraded[10, 108]) + 45)
            } finally {
                pGraded.recycle()
                lGraded.recycle()
            }

            // All 5 photographic formats render cleanly, and Classic Polaroid paper border stays untouched (zero light leak bleed)
            for (format in PhotoFormat.entries) {
                val edit = PhotoEditState(
                    presetId = "light_leak_amber_torch",
                    format = format,
                    showDateStamp = false
                )
                val print = processor.renderFinalPrint(portraitSrc, edit)
                try {
                    assertTrue(print.width > 0 && print.height > 0)
                    if (format == PhotoFormat.CLASSIC_POLAROID) {
                        // Top-right outer Polaroid paper border corner must remain clean ivory/white paper, NOT orange flare
                        val borderPixel = print[print.width - 2, 2]
                        val r = Color.red(borderPixel)
                        val g = Color.green(borderPixel)
                        val b = Color.blue(borderPixel)
                        assertTrue("Polaroid border must remain bright neutral paper (R=$r,G=$g,B=$b)", r > 225 && g > 220 && b > 210)
                        assertTrue("Polaroid border must have zero orange leak bleed (R-B=${r - b})", kotlin.math.abs(r - b) < 20)
                    }
                } finally {
                    print.recycle()
                }
            }

            // Thumbnail generation works cleanly for all 4 new light leak presets
            val thumbCache = PresetThumbnailCache(app)
            for (preset in PresetRegistry.filterPresets(PresetCategory.LIGHT_LEAKS)) {
                val thumb = thumbCache.getThumbnail(preset, "v134_test", portraitSrc)
                assertNotNull("Thumbnail must render for ${preset.id}", thumb)
                assertTrue(thumb!!.width > 0 && thumb.height > 0)
            }
            thumbCache.trimCaches()
        } finally {
            portraitSrc.recycle()
            landscapeSrc.recycle()
        }
    }

    @Test
    fun categorySearchFavoritesRecentsLiveCameraSwitchAndVersionV134UpgradeCompatibility() = runBlocking {
        // Search queries match all 4 light leak presets
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Amber Haze").any { it.id == "light_leak_soft_amber_haze" })
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Sun Flare").any { it.id == "light_leak_sun_flare" })
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Golden Edge").any { it.id == "light_leak_golden_edge" })
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Amber Torch").any { it.id == "light_leak_amber_torch" })
        assertEquals(4, PresetRegistry.filterPresets(PresetCategory.ALL, query = "Light Leaks").size)

        // Favorites & Recents persistence via SettingsRepository
        val settingsRepo = SettingsRepository(app)
        settingsRepo.toggleFavoritePreset("light_leak_sun_flare")
        settingsRepo.recordRecentPreset("light_leak_amber_torch")
        val settings = settingsRepo.settingsFlow.first()
        assertTrue("light_leak_sun_flare" in settings.favoritePresetIds)
        assertEquals("light_leak_amber_torch", settings.recentPresetIds.firstOrNull())

        // LiveFilterCameraView rapid switching across all 4 light leak presets and back to Natural without error
        val liveView = LiveFilterCameraView(app)
        val cycleIds = listOf(
            "light_leak_soft_amber_haze",
            "light_leak_sun_flare",
            "light_leak_golden_edge",
            "light_leak_amber_torch",
            FilmPreset.NATURAL_ID
        )
        for (id in cycleIds) {
            val preset = PresetRegistry.findById(id)
            liveView.updateGrading(preset.grading, immediate = false)
            liveView.updateGrading(preset.grading, immediate = true)
        }
        liveView.releaseResources()

        // Version metadata & v1.3.4 -> v1.3.5 in-place upgrade compatibility
        assertEquals("1.3.5", BuildConfig.VERSION_NAME)
        assertEquals(9, BuildConfig.VERSION_CODE)
        assertEquals("com.aistudio.snapora.vxkrmp", BuildConfig.APPLICATION_ID)
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.4",
                installedVersionCode = 8L,
                remoteVersionName = BuildConfig.VERSION_NAME,
                remoteVersionCode = BuildConfig.VERSION_CODE.toLong()
            )
        )
        assertNotEquals(
            PresetRegistry.findById("light_leak_soft_amber_haze").grading,
            PresetRegistry.findById("light_leak_sun_flare").grading
        )
    }
}
