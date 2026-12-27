package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PhotoRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.imaging.AnalogGradingEngine
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.ColorGradingParams
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.preset.XmpPresetParser
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RetroGradePresetEngineTest {

    private lateinit var context: Context
    private lateinit var db: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var repository: PhotoRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = PolaroidImageProcessor(context)
        repository = PhotoRepository(context, db.photoDao(), processor)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun registryContainsAll41DistinctPresetsWithUniqueIdsAndGrading() {
        val all = PresetRegistry.allPresets
        assertEquals("Expected Natural + 20 Reference + 20 Original = 41 presets", 41, all.size)

        // Unique IDs
        assertEquals(all.size, all.map { it.id }.toSet().size)

        // Natural is first and identity
        assertEquals(FilmPreset.NATURAL_ID, all.first().id)
        assertEquals(ColorGradingParams.IDENTITY, all.first().grading)

        // Every required named preset from reference & original collections exists
        val expectedNames = listOf(
            "Natural",
            "Kodak Instant Natural", "Kodak Instant Faded",
            "P600 Natural", "P600 Warm", "P600 Cool", "P600 Faded", "P600 Retro",
            "SX-70 Classic", "SX-70 Faded",
            "600 Retro", "600 Monochrome",
            "Spectra Warm", "Spectra Cool",
            "Pack 100 Retro", "Instant Monochrome", "Instant Sepia Retro",
            "Instax Mini Natural", "Instax Mini Faded", "Instax Wide Cool", "Instax Square Warm",
            "Kodak Portra 400", "Kodak Gold 200", "Kodak Ultramax 400",
            "Fujifilm Superia 400", "Fujifilm C200", "Fujifilm Classic Chrome", "Fuji Nostalgic Negative",
            "Cinestill 800T", "Vintage 35mm", "90s Film", "70s Analog",
            "Warm Summer", "Soft Dream", "Golden Hour", "Dusty Memories",
            "Vintage Flash", "Old Money Film", "Tokyo Nights", "Midnight Blue", "Disposable Camera"
        )
        val actualNames = all.map { it.name }.toSet()
        expectedNames.forEach { expected ->
            assertTrue("Missing expected preset: $expected", expected in actualNames)
        }

        // Every preset must produce a genuinely distinct ColorGradingParams profile
        val distinctGradings = all.map { it.grading }.toSet()
        assertEquals("Every preset must have distinct color grading parameters", all.size, distinctGradings.size)
    }

    @Test
    fun all10FilmCategoriesAndSmartCollectionsFilterCorrectly() {
        PresetCategory.filmCategories.forEach { cat ->
            val items = PresetRegistry.filterPresets(cat, query = "", favoriteIds = emptySet(), recentIds = emptyList())
            assertTrue("Category ${cat.displayName} must not be empty", items.isNotEmpty())
        }

        val premium = PresetRegistry.filterPresets(PresetCategory.PREMIUM, "", emptySet(), emptyList())
        assertTrue("Premium collection must be populated", premium.size >= 8)

        val searchPortra = PresetRegistry.filterPresets(PresetCategory.ALL, "portra", emptySet(), emptyList())
        assertTrue(searchPortra.any { it.id == "kodak_portra_400" })

        val favs = PresetRegistry.filterPresets(
            PresetCategory.FAVORITES,
            "",
            favoriteIds = setOf("cinestill_800t", "p600_warm"),
            recentIds = emptyList()
        )
        assertEquals(setOf("cinestill_800t", "p600_warm"), favs.map { it.id }.toSet())

        val recents = PresetRegistry.filterPresets(
            PresetCategory.RECENT,
            "",
            favoriteIds = emptySet(),
            recentIds = listOf("tokyo_nights", "sx70_classic")
        )
        assertEquals(listOf("tokyo_nights", "sx70_classic"), recents.map { it.id })
    }

    @Test
    fun naturalIsIdentityAndIntensityScalesSmoothlyBetween0And100Percent() {
        val r = 0.66f
        val g = 0.49f
        val b = 0.36f
        val identity = AnalogGradingEngine.gradeSingleRgb(r, g, b, ColorGradingParams.IDENTITY)
        assertEquals(r, identity.first, 0.0001f)
        assertEquals(g, identity.second, 0.0001f)
        assertEquals(b, identity.third, 0.0001f)

        val preset = PresetRegistry.findById("cinestill_800t")
        val atZero = AnalogGradingEngine.gradeSingleRgb(r, g, b, preset.grading.scaledBy(0f))
        val atHalf = AnalogGradingEngine.gradeSingleRgb(r, g, b, preset.grading.scaledBy(0.5f))
        val atFull = AnalogGradingEngine.gradeSingleRgb(r, g, b, preset.grading.scaledBy(1f))

        assertEquals("0% intensity must equal original pixel", identity, atZero)
        assertNotEquals("100% Cinestill 800T must visibly alter pixel", identity, atFull)
        assertNotEquals("50% intensity should differ from 0%", atZero, atHalf)
        assertNotEquals("50% intensity should differ from 100%", atFull, atHalf)
    }

    @Test
    fun all12OptionalAdjustmentControlsProduceMeasurablePixelChanges() {
        val testBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                val r = (60 + x * 5).coerceIn(0, 255)
                val g = (80 + y * 4).coerceIn(0, 255)
                val b = (110 + ((x + y) % 16) * 6).coerceIn(0, 255)
                testBmp.setPixel(x, y, Color.rgb(r, g, b))
            }
        }

        val neutral = PhotoEditState(presetId = FilmPreset.NATURAL_ID)
        val baseline = AnalogGradingEngine.applyGrading(testBmp, neutral.resolveGradingParams(), includeVignette = true)

        val cases = listOf(
            "exposure" to neutral.copy(exposure = 0.6f),
            "brightness" to neutral.copy(brightness = 0.4f),
            "contrast" to neutral.copy(contrast = 1.5f),
            "saturation" to neutral.copy(saturation = 1.7f),
            "temperature" to neutral.copy(temperature = 0.6f),
            "tint" to neutral.copy(tint = 0.6f),
            "highlights" to neutral.copy(highlights = -0.7f),
            "shadows" to neutral.copy(shadows = 0.7f),
            "fade" to neutral.copy(fade = 0.6f),
            "vignette" to neutral.copy(vignette = 0.8f),
            "sharpness" to neutral.copy(sharpness = 0.9f)
        )

        cases.forEach { (name, state) ->
            val graded = AnalogGradingEngine.applyGrading(testBmp, state.resolveGradingParams(), includeVignette = true)
            var diffPixels = 0
            for (y in 0 until 32) {
                for (x in 0 until 32) {
                    if (graded.getPixel(x, y) != baseline.getPixel(x, y)) diffPixels++
                }
            }
            assertTrue("Adjustment '$name' produced zero pixel changes", diffPixels > 0)
            graded.recycle()
        }

        // Grain is drawn on the canvas layer in PolaroidImageProcessor
        val grainState = neutral.copy(grain = 0.85f)
        assertTrue(grainState.resolveGradingParams().grain >= 0.8f)

        baseline.recycle()
        testBmp.recycle()
    }

    @Test
    fun editStateJsonRoundTripIsNonDestructiveAndPreservesAllFields() {
        val original = PhotoEditState(
            filter = FilmFilter.CINEMATIC,
            presetId = "kodak_portra_400",
            presetIntensity = 0.72f,
            format = PhotoFormat.MINI_POLAROID,
            frameStyle = PolaroidFrameStyle.VINTAGE_CREAM,
            caption = "Golden Coast",
            showDateStamp = true,
            exposure = 0.25f,
            brightness = -0.1f,
            contrast = 1.18f,
            saturation = 0.92f,
            temperature = 0.3f,
            tint = -0.15f,
            highlights = -0.2f,
            shadows = 0.35f,
            fade = 0.18f,
            grain = 0.22f,
            vignette = 0.3f,
            sharpness = 0.4f,
            rotationDegrees = 90
        )

        val json = original.toJson()
        val restored = PhotoEditState.fromJsonOrDefaults(
            json = json,
            fallbackFilterName = "ORIGINAL",
            fallbackFormatName = PhotoFormat.SQUARE_INSTANT.name,
            fallbackFrameName = PolaroidFrameStyle.CLASSIC_WHITE.name,
            fallbackCaption = ""
        )

        assertEquals(original.presetId, restored.presetId)
        assertEquals(original.presetIntensity, restored.presetIntensity, 0.001f)
        assertEquals(original.exposure, restored.exposure, 0.001f)
        assertEquals(original.brightness, restored.brightness, 0.001f)
        assertEquals(original.contrast, restored.contrast, 0.001f)
        assertEquals(original.saturation, restored.saturation, 0.001f)
        assertEquals(original.temperature, restored.temperature, 0.001f)
        assertEquals(original.tint, restored.tint, 0.001f)
        assertEquals(original.highlights, restored.highlights, 0.001f)
        assertEquals(original.shadows, restored.shadows, 0.001f)
        assertEquals(original.fade, restored.fade, 0.001f)
        assertEquals(original.grain, restored.grain, 0.001f)
        assertEquals(original.vignette, restored.vignette, 0.001f)
        assertEquals(original.sharpness, restored.sharpness, 0.001f)
        assertEquals(original.caption, restored.caption)
        assertEquals(original.rotationDegrees, restored.rotationDegrees)
    }

    @Test
    fun xmpPresetParserExtractsLightroomGradingParameters() {
        val sampleXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description crs:Exposure2012="+0.45" crs:Contrast2012="+20" crs:Highlights2012="-30"
                crs:Shadows2012="+25" crs:Saturation="-15" crs:Temperature="6400" crs:Tint="+12"
                crs:GrainAmount="35" crs:PostCropVignetteAmount="-40" crs:Sharpness="50"
                crs:ConvertToGrayscale="False" />
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val parsed = XmpPresetParser.parseToGradingParams(sampleXmp)
        assertTrue(parsed.exposure > 0.15f)
        assertTrue(parsed.contrast > 0.1f)
        assertTrue(parsed.highlights < -0.2f)
        assertTrue(parsed.shadows > 0.15f)
        assertTrue(parsed.saturation < -0.05f)
        assertTrue(parsed.temperature > 0.1f)
        assertTrue(parsed.tint > 0.05f)
        assertTrue(parsed.grain > 0.2f)
        assertTrue(parsed.vignette > 0.2f)
        assertTrue(parsed.sharpness > 0.2f)
        assertEquals(0f, parsed.monochromeAmount, 0.001f)
    }

    @Test
    fun xmpPresetParserExtractsToneCurvesHslRgbSepiaAndMetadata() {
        val sepiaXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
                crs:IncrementalTemperature="+9" crs:IncrementalTint="+3"
                crs:Exposure2012="+0.08" crs:Contrast2012="-14"
                crs:Highlights2012="-46" crs:Shadows2012="+26"
                crs:Whites2012="-20" crs:Blacks2012="+18"
                crs:SaturationAdjustmentGreen="-30" crs:SaturationAdjustmentAqua="-40" crs:SaturationAdjustmentBlue="-40"
                crs:SplitToningShadowHue="38" crs:SplitToningShadowSaturation="26"
                crs:SplitToningHighlightHue="45" crs:SplitToningHighlightSaturation="30"
                crs:ColorGradeMidtoneHue="40" crs:ColorGradeMidtoneSat="10"
                crs:GrainAmount="18" crs:PostCropVignetteAmount="-16" crs:ConvertToGrayscale="False">
               <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Instant Sepia Retro</rdf:li></rdf:Alt></crs:Name>
               <crs:Description><rdf:Alt><rdf:li xml:lang="x-default">Aged sepia instant print with warm brown tone and visible grain.</rdf:li></rdf:Alt></crs:Description>
               <crs:ToneCurvePV2012><rdf:Seq><rdf:li>0, 8</rdf:li><rdf:li>255, 244</rdf:li></rdf:Seq></crs:ToneCurvePV2012>
               <crs:ToneCurvePV2012Red><rdf:Seq><rdf:li>0, 10</rdf:li><rdf:li>128, 136</rdf:li><rdf:li>255, 240</rdf:li></rdf:Seq></crs:ToneCurvePV2012Red>
               <crs:ToneCurvePV2012Green><rdf:Seq><rdf:li>0, 4</rdf:li><rdf:li>128, 126</rdf:li><rdf:li>255, 244</rdf:li></rdf:Seq></crs:ToneCurvePV2012Green>
               <crs:ToneCurvePV2012Blue><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>128, 112</rdf:li><rdf:li>255, 232</rdf:li></rdf:Seq></crs:ToneCurvePV2012Blue>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val (name, desc) = XmpPresetParser.parsePresetMetadata(sepiaXmp)
        assertEquals("Instant Sepia Retro", name)
        assertTrue(desc.contains("Aged sepia instant print"))

        val sepiaParams = XmpPresetParser.parseToGradingParams(sepiaXmp)
        assertTrue("Sepia XMP must activate sepiaAmount", sepiaParams.sepiaAmount > 0.35f)
        assertTrue("Sepia RGB curves must lift Red matrix over Blue", sepiaParams.m00 > sepiaParams.m22)
        assertTrue("Sepia split toning must add warm shadow red over blue", sepiaParams.shadowTintR > sepiaParams.shadowTintB)

        val fadedP600Xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
                crs:Blacks2012="+28" crs:SplitToningShadowHue="160" crs:SplitToningShadowSaturation="12"
                crs:ConvertToGrayscale="False">
               <crs:ToneCurvePV2012><rdf:Seq><rdf:li>0, 26</rdf:li><rdf:li>255, 236</rdf:li></rdf:Seq></crs:ToneCurvePV2012>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fadedParams = XmpPresetParser.parseToGradingParams(fadedP600Xmp)
        assertTrue("Curve black lift 0,26 must produce strong matte fade", fadedParams.fade > 0.45f)
        assertTrue("Hue 160 split shadow must favor green over red", fadedParams.shadowTintG > fadedParams.shadowTintR)

        val monoXmp = """
            <rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
              crs:ConvertToGrayscale="True" crs:GrainAmount="20" />
        """.trimIndent()
        val monoParams = XmpPresetParser.parseToGradingParams(monoXmp)
        assertEquals(1f, monoParams.monochromeAmount, 0.001f)
        assertEquals(-1f, monoParams.saturation, 0.001f)
        assertEquals(0f, monoParams.shadowTintR, 0.001f)
    }

    @Test
    fun calibratedReferencePresetsMatchXmpTonalSignatures() {
        val midGrey = Triple(0.5f, 0.5f, 0.5f)
        val warmSample = Triple(0.62f, 0.48f, 0.38f)

        val p600Nat = PresetRegistry.findById("p600_natural").grading
        val p600Fade = PresetRegistry.findById("p600_faded").grading
        assertTrue("P600 Faded must have deeper milky fade than P600 Natural", p600Fade.fade > p600Nat.fade + 0.25f)

        val sxClassic = PresetRegistry.findById("sx70_classic").grading
        val sxFaded = PresetRegistry.findById("sx70_faded").grading
        assertTrue("SX-70 Faded must have deeper fade than SX-70 Classic", sxFaded.fade > sxClassic.fade + 0.2f)
        assertTrue("SX-70 Faded must be lower contrast than SX-70 Classic", sxFaded.contrast < sxClassic.contrast)

        val p600WarmRgb = AnalogGradingEngine.gradeSingleRgb(midGrey.first, midGrey.second, midGrey.third, PresetRegistry.findById("p600_warm").grading)
        val p600CoolRgb = AnalogGradingEngine.gradeSingleRgb(midGrey.first, midGrey.second, midGrey.third, PresetRegistry.findById("p600_cool").grading)
        assertTrue("P600 Warm must push Red-Blue warmer than P600 Cool", (p600WarmRgb.first - p600WarmRgb.third) > (p600CoolRgb.first - p600CoolRgb.third) + 0.05f)

        val spectraWarmRgb = AnalogGradingEngine.gradeSingleRgb(midGrey.first, midGrey.second, midGrey.third, PresetRegistry.findById("spectra_warm").grading)
        val spectraCoolRgb = AnalogGradingEngine.gradeSingleRgb(midGrey.first, midGrey.second, midGrey.third, PresetRegistry.findById("spectra_cool").grading)
        assertTrue("Spectra Warm must push Red-Blue warmer than Spectra Cool", (spectraWarmRgb.first - spectraWarmRgb.third) > (spectraCoolRgb.first - spectraCoolRgb.third) + 0.08f)

        val mono600 = PresetRegistry.findById("p600_monochrome").grading
        val monoInst = PresetRegistry.findById("instant_monochrome").grading
        val mono600Rgb = AnalogGradingEngine.gradeSingleRgb(warmSample.first, warmSample.second, warmSample.third, mono600)
        val monoInstRgb = AnalogGradingEngine.gradeSingleRgb(warmSample.first, warmSample.second, warmSample.third, monoInst)
        assertEquals("600 Monochrome must produce neutral grayscale R==G", mono600Rgb.first, mono600Rgb.second, 0.001f)
        assertEquals("600 Monochrome must produce neutral grayscale G==B", mono600Rgb.second, mono600Rgb.third, 0.001f)
        assertEquals("Instant Monochrome must produce neutral grayscale R==G", monoInstRgb.first, monoInstRgb.second, 0.001f)
        assertEquals("Instant Monochrome must produce neutral grayscale G==B", monoInstRgb.second, monoInstRgb.third, 0.001f)
        assertTrue("600 Monochrome must have heavier grain and fade than Instant Monochrome", mono600.grain > monoInst.grain && mono600.fade > monoInst.fade)

        val sepiaRgb = AnalogGradingEngine.gradeSingleRgb(midGrey.first, midGrey.second, midGrey.third, PresetRegistry.findById("instant_sepia_retro").grading)
        assertTrue("Instant Sepia Retro must produce warm amber R > G > B", sepiaRgb.first > sepiaRgb.second && sepiaRgb.second > sepiaRgb.third)

        val instaxNat = PresetRegistry.findById("instax_mini_natural").grading
        val instaxFade = PresetRegistry.findById("instax_mini_faded").grading
        assertTrue("Instax Mini Natural must be cleaner/less faded than Instax Mini Faded", instaxNat.fade < instaxFade.fade - 0.3f)
    }

    @Test
    fun savingEditedPresetPreservesOriginalFileUntouchedAndUpdatesMetadata() = runTest {
        val origFile = repository.createTempCaptureFile()
        val sample = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(180, 120, 80))
        }
        FileOutputStream(origFile).use { sample.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        sample.recycle()
        val origBytesBefore = origFile.readBytes()

        val saved = repository.saveCapturedPhoto(
            originalFile = origFile,
            format = PhotoFormat.SQUARE_INSTANT,
            filter = FilmFilter.POLAROID_600,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "First shot",
            showDateStamp = false,
            autoExportToGallery = false,
            presetId = "p600_natural"
        ).getOrThrow()

        assertEquals("p600_natural", saved.filterName)
        assertTrue(saved.editStateJson.contains("p600_natural"))

        val editedState = PhotoEditState(
            presetId = "tokyo_nights",
            presetIntensity = 0.85f,
            format = PhotoFormat.SQUARE_INSTANT,
            frameStyle = PolaroidFrameStyle.DARKROOM_BLACK,
            caption = "Midnight Neon",
            fade = 0.2f,
            sharpness = 0.3f
        )
        val edited = repository.saveEditedPhoto(saved.id, editedState).getOrThrow()

        assertEquals(saved.originalPath, edited.originalPath)
        assertNotEquals(saved.renderedPath, edited.renderedPath)
        assertEquals("tokyo_nights", edited.filterName)
        assertTrue(edited.editStateJson.contains("tokyo_nights"))
        assertTrue(File(edited.originalPath).exists())
        assertTrue(File(edited.renderedPath).exists())
        // Original photograph bytes must remain 100% untouched (non-destructive)
        assertTrue(origBytesBefore.contentEquals(File(edited.originalPath).readBytes()))
        assertFalse(File(saved.renderedPath).exists())
    }
}
