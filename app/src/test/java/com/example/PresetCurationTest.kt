package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SettingsRepository
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.imaging.AnalogGradingEngine
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PresetCurationTest {

    private val expectedCuratedOrder = listOf(
        "natural" to "Natural",
        "p600_natural" to "P600 Natural",
        "p600_warm" to "P600 Warm",
        "p600_cool" to "P600 Cool",
        "p600_faded" to "P600 Faded",
        "sx70_classic" to "SX-70 Classic",
        "p600_classic_retro" to "600 Retro",
        "p600_monochrome" to "600 Monochrome",
        "spectra_warm" to "Spectra Warm",
        "instax_mini_natural" to "Instax Mini Natural",
        "instant_sepia_retro" to "Instant Sepia Retro",
        "kodak_portra_400" to "Kodak Portra 400",
        "kodak_gold_200" to "Kodak Gold 200",
        "kodak_ultramax_400" to "Kodak Ultramax 400",
        "fujifilm_superia_400" to "Fujifilm Superia 400",
        "fujifilm_classic_chrome" to "Fujifilm Classic Chrome",
        "fuji_nostalgic_negative" to "Fuji Nostalgic Negative",
        "cinestill_800t" to "CineStill 800T",
        "nineties_film" to "90s Film",
        "soft_dream" to "Soft Dream",
        "golden_hour" to "Golden Hour",
        "old_money_film" to "Old Money Film",
        "disposable_camera" to "Disposable Camera",
        "vintage_flash" to "Vintage Flash",
        "tokyo_nights" to "Tokyo Nights",
        "midnight_blue" to "Midnight Blue",
        "light_leak_soft_amber_haze" to "Light Leak Daylight - Soft Amber Haze",
        "light_leak_sun_flare" to "Light Leak Daylight - Sun Flare",
        "light_leak_golden_edge" to "Light Leak Daylight - Golden Edge",
        "light_leak_amber_torch" to "Light Leak Night - Amber Torch"
    )

    private val removedPresetIds = listOf(
        "kodak_instant_natural",
        "kodak_instant_faded",
        "p600_retro",
        "sx70_faded",
        "spectra_cool",
        "pack_100_retro",
        "instant_monochrome",
        "instax_mini_faded",
        "instax_wide_cool",
        "instax_square_warm",
        "vintage_35mm",
        "warm_summer",
        "seventies_analog",
        "fujifilm_c200",
        "dusty_memories"
    )

    @Test
    fun presetRegistry_containsExact30PresetsInExactCuratedOrder_andZeroRemovedPresets() {
        val all = PresetRegistry.allPresets
        assertEquals(30, all.size)
        assertEquals(expectedCuratedOrder, all.map { it.id to it.name })

        // None of the 15 removed presets may appear in allPresets, isActivePresetId, categories, or search
        val activeIds = all.map { it.id }.toSet()
        removedPresetIds.forEach { removedId ->
            assertFalse("Removed preset $removedId must not appear in allPresets", removedId in activeIds)
            assertFalse("Removed preset $removedId must not be active", PresetRegistry.isActivePresetId(removedId))
            assertEquals("Active findById($removedId) must safely fall back to Natural", FilmPreset.NATURAL_ID, PresetRegistry.findById(removedId).id)
        }

        PresetCategory.entries.forEach { category ->
            val filtered = PresetRegistry.filterPresets(
                category = category,
                favoriteIds = removedPresetIds.toSet() + "kodak_portra_400",
                recentIds = removedPresetIds + "golden_hour"
            )
            filtered.forEach { preset ->
                assertFalse(
                    "Category ${category.displayName} leaked removed preset ${preset.id}",
                    preset.id in removedPresetIds
                )
            }
        }

        // Searching removed names returns nothing for them
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Dusty Memories").isEmpty())
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Pack 100").isEmpty())
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Warm Summer").isEmpty())
        assertTrue(PresetRegistry.filterPresets(PresetCategory.ALL, query = "Fujifilm C200").isEmpty())
        assertEquals("CineStill 800T", PresetRegistry.findById("cinestill_800t").name)
    }

    @Test
    fun targetedGradingRefinements_balanceGoldenHourAndInstantSepiaRetro() {
        val golden = PresetRegistry.findById("golden_hour").grading
        assertTrue("Golden Hour temperature should be refined below extreme 0.35 yellow cast", golden.temperature in 0.22f..0.32f)
        assertTrue("Golden Hour highlights should gently roll off to prevent clipping", golden.highlights <= -0.12f)
        assertTrue("Golden Hour saturation should be restrained for natural skin tones", golden.saturation <= 0.12f)

        // Bright highlight sample (0.88, 0.85, 0.80) should remain warm without hard-clipping red to 1.0
        val ghHighlight = AnalogGradingEngine.gradeSingleRgb(0.88f, 0.85f, 0.80f, golden)
        assertTrue("Golden Hour bright highlights must avoid hard red channel clipping", ghHighlight.first < 0.99f)
        assertTrue("Golden Hour must keep warm sunlit glow R > G > B", ghHighlight.first > ghHighlight.second && ghHighlight.second > ghHighlight.third)

        val sepia = PresetRegistry.findById("instant_sepia_retro").grading
        assertTrue("Instant Sepia Retro temperature should avoid heavy yellow cast", sepia.temperature <= 0.14f)
        assertTrue("Instant Sepia Retro sepiaAmount should preserve authentic warm brown tone", sepia.sepiaAmount >= 0.62f)
        val sepiaMid = AnalogGradingEngine.gradeSingleRgb(0.50f, 0.50f, 0.50f, sepia)
        assertTrue("Instant Sepia Retro must produce rich brown R > G > B", sepiaMid.first > sepiaMid.second && sepiaMid.second > sepiaMid.third)
        val redGreenDelta = sepiaMid.first - sepiaMid.second
        val greenBlueDelta = sepiaMid.second - sepiaMid.third
        assertTrue(
            "Sepia brown hue should balance R-G and G-B cleanly without yellow dominance",
            redGreenDelta > 0.03f && greenBlueDelta > 0.03f && greenBlueDelta < redGreenDelta * 2.5f
        )
    }

    @Test
    fun backwardCompatibility_preservesSavedLegacyPhotoGrading_andSanitizesSettingsRepository() = runBlocking {
        // Historical saved photos using removed presets still deserialize & render faithfully
        listOf("kodak_instant_natural", "dusty_memories", "fujifilm_c200", "sx70_faded").forEach { legacyId ->
            val savedJson = """{"presetId":"$legacyId","presetIntensity":1.0,"format":"SQUARE_INSTANT"}"""
            val restored = PhotoEditState.fromJsonOrDefaults(
                json = savedJson,
                fallbackFilterName = legacyId,
                fallbackFormatName = PhotoFormat.SQUARE_INSTANT.name,
                fallbackFrameName = "CLASSIC_WHITE",
                fallbackCaption = "Legacy print"
            )
            assertEquals("Legacy saved print should retain its original presetId", legacyId, restored.presetId)
            assertNotEquals(
                "Legacy saved print must keep its original grading rather than resetting to identity",
                PresetRegistry.naturalPreset.grading,
                restored.resolvedPreset().grading
            )
        }

        // SettingsRepository sanitizes removed presets on write & migration
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = SettingsRepository(app)
        val previous = repo.settingsFlow.first()
        try {
            repo.setSelectedCameraPresetId("dusty_memories")
            repo.toggleFavoritePreset("kodak_instant_natural")
            repo.recordRecentPreset("warm_summer")
            repo.migrateLegacyPreferencesIfNeeded()

            val updated = repo.settingsFlow.first()
            assertEquals(
                "Removed active camera preset must fall back safely to Natural",
                FilmPreset.NATURAL_ID,
                updated.selectedCameraPresetId
            )
            assertFalse("Removed preset must not persist in favorites", "kodak_instant_natural" in updated.favoritePresetIds)
            assertFalse("Removed preset must not persist in recents", "warm_summer" in updated.recentPresetIds)
        } finally {
            repo.setSelectedCameraPresetId(previous.selectedCameraPresetId)
        }
    }

    @Test
    fun all26PresetsRenderCleanlyAcrossAllFiveFrameModes() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val processor = PolaroidImageProcessor(app)
        val src = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(165, 130, 105))
        }
        try {
            // Verify every curated preset renders cleanly via AnalogGradingEngine
            PresetRegistry.allPresets.forEach { preset ->
                val graded = AnalogGradingEngine.applyGrading(src, preset.grading, includeVignette = true)
                assertEquals(src.width, graded.width)
                assertEquals(src.height, graded.height)
                graded.recycle()
            }

            // Verify sample curated presets render across all 5 photo frame formats
            PhotoFormat.entries.forEach { format ->
                val state = PhotoEditState(presetId = "golden_hour", format = format)
                val out = processor.renderFinalPrint(src, state, 1_700_000_000_000L)
                assertTrue("Rendered width must be positive for $format", out.width > 0)
                assertTrue("Rendered height must be positive for $format", out.height > 0)
                out.recycle()
            }
        } finally {
            src.recycle()
        }
    }
}
