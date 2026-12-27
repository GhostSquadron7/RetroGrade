package com.example.preset

import com.example.data.model.FilmFilter
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Central, scalable registry for all RetroGrade analog film & instant camera presets.
 * Includes the complete 20-preset Polaroid / Kodak / Instax reference collection,
 * 20 original signature film stock presets, and the Natural pass-through option (41 total).
 * Each preset defines distinct dye-coupler color matrices, tonal curves, split toning,
 * grain, fade, and vignette characteristics.
 */
object PresetRegistry {

    private val customPacks = CopyOnWriteArrayList<PresetPack>()

    val naturalPreset = FilmPreset(
        id = FilmPreset.NATURAL_ID,
        name = "Natural",
        shortName = "Natural",
        collection = "Original",
        primaryCategory = PresetCategory.VINTAGE,
        categories = emptySet(),
        description = "Unprocessed sensor color with zero film grading",
        grading = ColorGradingParams.IDENTITY,
        swatchColors = listOf(0xFFE7DFD3, 0xFFCFC5B6, 0xFF9F9689),
        isPremium = false,
        legacyFilter = FilmFilter.ORIGINAL
    )

    // --- 1. Reference Collection: Kodak, Polaroid P600, SX-70, 600, Spectra, Pack 100 & Instax (20 presets) ---

    private val referenceInstantPack = PresetPack(
        packId = "instant_camera_reference",
        title = "Polaroid & Instant Film Reference",
        presets = listOf(
            // Kodak Instant Collection
            FilmPreset(
                id = "kodak_instant_natural",
                name = "Kodak Instant Natural",
                shortName = "Kodak Nat",
                collection = "Kodak Collection",
                primaryCategory = PresetCategory.KODAK,
                categories = setOf(PresetCategory.KODAK, PresetCategory.WARM_TONES),
                description = "Warm Kodak instant-film color with soft highlights, clean skin tones and lifted shadows.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.15f, saturation = -0.03f,
                    temperature = 0.13f, tint = 0.03f, highlights = -0.46f, shadows = 0.26f,
                    fade = 0.19f, grain = 0.13f, vignette = 0.16f, sharpness = -0.02f,
                    shadowTintR = 0.017f, shadowTintG = 0.004f, shadowTintB = -0.018f,
                    highlightTintR = 0.020f, highlightTintG = 0.008f, highlightTintB = -0.023f,
                    m00 = 1.02f, m01 = 0.01f, m11 = 0.99f, m22 = 0.96f
                ),
                swatchColors = listOf(0xFFE9C78A, 0xFFD99559, 0xFF7B573C),
                legacyFilter = FilmFilter.KODACHROME_64
            ),
            FilmPreset(
                id = "kodak_instant_faded",
                name = "Kodak Instant Faded",
                shortName = "Kodak Fade",
                collection = "Kodak Collection",
                primaryCategory = PresetCategory.KODAK,
                categories = setOf(PresetCategory.KODAK, PresetCategory.VINTAGE, PresetCategory.WARM_TONES),
                description = "Old Kodak instant print: warm, low contrast and heavily lifted blacks.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.24f, saturation = -0.10f,
                    temperature = 0.18f, tint = 0.04f, highlights = -0.54f, shadows = 0.32f,
                    fade = 0.45f, grain = 0.17f, vignette = 0.16f, sharpness = -0.05f,
                    shadowTintR = 0.016f, shadowTintG = 0.004f, shadowTintB = -0.017f,
                    highlightTintR = 0.016f, highlightTintG = 0.007f, highlightTintB = -0.019f,
                    m00 = 1.01f, m01 = 0.02f, m11 = 0.97f, m22 = 0.93f
                ),
                swatchColors = listOf(0xFFEADBC0, 0xFFCBB293, 0xFF8C7A68),
                legacyFilter = FilmFilter.FADED_FILM
            ),

            // Polaroid P600 Collection
            FilmPreset(
                id = "p600_natural",
                name = "P600 Natural",
                shortName = "P600 Nat",
                collection = "Polaroid P600",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE),
                description = "Balanced Polaroid 600 look: neutral white balance, soft light and gentle color.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.18f, saturation = -0.06f,
                    temperature = 0.10f, tint = 0.01f, highlights = -0.48f, shadows = 0.26f,
                    fade = 0.20f, grain = 0.15f, vignette = 0.16f, sharpness = -0.03f,
                    shadowTintR = -0.013f, shadowTintG = 0.003f, shadowTintB = 0.013f,
                    highlightTintR = 0.014f, highlightTintG = 0.006f, highlightTintB = -0.016f,
                    m00 = 1.02f, m01 = 0.01f, m11 = 0.98f, m22 = 0.97f
                ),
                swatchColors = listOf(0xFFE5DAC5, 0xFFC5BFA8, 0xFF5D6A5E),
                legacyFilter = FilmFilter.POLAROID_600
            ),
            FilmPreset(
                id = "p600_warm",
                name = "P600 Warm",
                shortName = "P600 Warm",
                collection = "Polaroid P600",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.WARM_TONES),
                description = "Polaroid 600 with a warm golden push and creamy skin tones.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.16f, saturation = -0.06f,
                    temperature = 0.25f, tint = 0.05f, highlights = -0.48f, shadows = 0.26f,
                    fade = 0.17f, grain = 0.15f, vignette = 0.16f, sharpness = -0.03f,
                    shadowTintR = 0.020f, shadowTintG = 0.005f, shadowTintB = -0.021f,
                    highlightTintR = 0.028f, highlightTintG = 0.012f, highlightTintB = -0.033f,
                    m00 = 1.04f, m01 = 0.02f, m11 = 0.97f, m22 = 0.93f
                ),
                swatchColors = listOf(0xFFF0C89B, 0xFFD88B5A, 0xFF7B4A32),
                legacyFilter = FilmFilter.PORTRA_WARM
            ),
            FilmPreset(
                id = "p600_cool",
                name = "P600 Cool",
                shortName = "P600 Cool",
                collection = "Polaroid P600",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.COOL_TONES),
                description = "Polaroid 600 with a cool blue cast for shade and overcast light.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.18f, saturation = -0.08f,
                    temperature = -0.08f, tint = 0.00f, highlights = -0.48f, shadows = 0.26f,
                    fade = 0.13f, grain = 0.15f, vignette = 0.16f, sharpness = -0.02f,
                    shadowTintR = -0.022f, shadowTintG = 0.001f, shadowTintB = 0.026f,
                    highlightTintR = -0.014f, highlightTintG = 0.003f, highlightTintB = 0.013f,
                    m00 = 0.98f, m11 = 0.99f, m21 = 0.02f, m22 = 1.04f
                ),
                swatchColors = listOf(0xFFC9DCE3, 0xFF7FA3B0, 0xFF39505C),
                legacyFilter = FilmFilter.FUJI_MINT
            ),
            FilmPreset(
                id = "p600_faded",
                name = "P600 Faded",
                shortName = "P600 Fade",
                collection = "Polaroid P600",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE),
                description = "Well-used Polaroid 600 pack: pale color, milky blacks and soft grain.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.26f, saturation = -0.13f,
                    temperature = 0.12f, tint = 0.03f, highlights = -0.57f, shadows = 0.34f,
                    fade = 0.54f, grain = 0.19f, vignette = 0.16f, sharpness = -0.06f,
                    shadowTintR = -0.022f, shadowTintG = 0.006f, shadowTintB = 0.021f,
                    highlightTintR = 0.018f, highlightTintG = 0.008f, highlightTintB = -0.022f,
                    m00 = 0.99f, m01 = 0.01f, m11 = 0.97f, m22 = 0.96f
                ),
                swatchColors = listOf(0xFFE7DFD8, 0xFFC8BEB9, 0xFF8C8482),
                legacyFilter = FilmFilter.FADED_FILM
            ),
            FilmPreset(
                id = "p600_retro",
                name = "P600 Retro",
                shortName = "P600 Retro",
                collection = "Polaroid P600",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE),
                description = "Retro Polaroid 600 color: muted greens, warm cast and strong grain.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.14f, saturation = -0.09f,
                    temperature = 0.20f, tint = -0.03f, highlights = -0.49f, shadows = 0.26f,
                    fade = 0.20f, grain = 0.22f, vignette = 0.16f, sharpness = -0.03f,
                    shadowTintR = -0.020f, shadowTintG = 0.021f, shadowTintB = 0.002f,
                    highlightTintR = 0.017f, highlightTintG = 0.006f, highlightTintB = -0.018f,
                    m00 = 0.98f, m01 = 0.01f, m10 = -0.01f, m11 = 0.96f, m12 = 0.01f, m20 = 0.01f, m22 = 0.95f
                ),
                swatchColors = listOf(0xFFE2967D, 0xFFC57B57, 0xFF476063),
                legacyFilter = FilmFilter.RETRO_CHROME
            ),

            // Polaroid SX-70 Collection
            FilmPreset(
                id = "sx70_classic",
                name = "SX-70 Classic",
                shortName = "SX-70",
                collection = "Polaroid SX-70",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE),
                description = "Classic SX-70 look: soft focus, warm tint and muted vintage color.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.20f, saturation = -0.09f,
                    temperature = 0.17f, tint = 0.04f, highlights = -0.55f, shadows = 0.30f,
                    fade = 0.18f, grain = 0.13f, vignette = 0.16f, sharpness = -0.07f,
                    shadowTintR = 0.020f, shadowTintG = 0.005f, shadowTintB = -0.021f,
                    highlightTintR = 0.024f, highlightTintG = 0.010f, highlightTintB = -0.027f,
                    m00 = 1.03f, m01 = 0.01f, m11 = 0.96f, m22 = 0.94f
                ),
                swatchColors = listOf(0xFFEBD19E, 0xFFC58C56, 0xFF3E5949),
                isPremium = true,
                legacyFilter = FilmFilter.POLAROID_600
            ),
            FilmPreset(
                id = "sx70_faded",
                name = "SX-70 Faded",
                shortName = "SX-70 Fade",
                collection = "Polaroid SX-70",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE),
                description = "Faded SX-70 print: warm, washed color and very open shadows.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.26f, saturation = -0.13f,
                    temperature = 0.15f, tint = 0.04f, highlights = -0.58f, shadows = 0.34f,
                    fade = 0.47f, grain = 0.15f, vignette = 0.16f, sharpness = -0.08f,
                    shadowTintR = 0.015f, shadowTintG = 0.004f, shadowTintB = -0.016f,
                    highlightTintR = 0.016f, highlightTintG = 0.007f, highlightTintB = -0.019f,
                    m00 = 1.01f, m01 = 0.02f, m11 = 0.95f, m22 = 0.93f
                ),
                swatchColors = listOf(0xFFEADFC1, 0xFFC5B692, 0xFF6B7163),
                legacyFilter = FilmFilter.FADED_FILM
            ),

            // Polaroid 600 Collection
            FilmPreset(
                id = "p600_classic_retro",
                name = "600 Retro",
                shortName = "600 Retro",
                collection = "Polaroid 600",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE, PresetCategory.WARM_TONES),
                description = "Bold retro Polaroid 600: cooler greens, bright faded blacks and rough grain.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.12f, saturation = -0.10f,
                    temperature = 0.14f, tint = -0.04f, highlights = -0.50f, shadows = 0.20f,
                    fade = 0.22f, grain = 0.25f, vignette = 0.16f, sharpness = -0.02f,
                    shadowTintR = -0.027f, shadowTintG = 0.022f, shadowTintB = 0.010f,
                    highlightTintR = 0.011f, highlightTintG = 0.004f, highlightTintB = -0.012f,
                    m00 = 0.97f, m01 = 0.01f, m11 = 0.96f, m12 = 0.01f, m20 = 0.01f, m22 = 0.96f
                ),
                swatchColors = listOf(0xFFEBC7B1, 0xFFC47D69, 0xFF66444C),
                legacyFilter = FilmFilter.POLAROID_600
            ),
            FilmPreset(
                id = "p600_monochrome",
                name = "600 Monochrome",
                shortName = "600 Mono",
                collection = "Polaroid 600",
                primaryCategory = PresetCategory.BLACK_AND_WHITE,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.BLACK_AND_WHITE),
                description = "Black and white Polaroid 600: soft gray tones with lifted blacks and grain.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.12f, saturation = -1f,
                    highlights = -0.45f, shadows = 0.26f, fade = 0.21f,
                    grain = 0.23f, vignette = 0.16f, sharpness = -0.02f,
                    monochromeAmount = 1f, bwWeightR = 0.31f, bwWeightG = 0.58f, bwWeightB = 0.11f
                ),
                swatchColors = listOf(0xFFE6E3DD, 0xFF8A8782, 0xFF242220),
                legacyFilter = FilmFilter.NOIR_BW
            ),

            // Polaroid Spectra Collection
            FilmPreset(
                id = "spectra_warm",
                name = "Spectra Warm",
                shortName = "Spectra W",
                collection = "Polaroid Spectra",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.WARM_TONES, PresetCategory.VINTAGE),
                description = "Warm Spectra print: glossy soft color with golden light and warm reds.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.14f, saturation = 0.02f,
                    temperature = 0.28f, tint = 0.07f, highlights = -0.44f, shadows = 0.26f,
                    fade = 0.16f, grain = 0.13f, vignette = 0.16f, sharpness = -0.02f,
                    shadowTintR = 0.025f, shadowTintG = 0.002f, shadowTintB = -0.021f,
                    highlightTintR = 0.033f, highlightTintG = 0.013f, highlightTintB = -0.037f,
                    m00 = 1.05f, m01 = 0.02f, m11 = 0.98f, m22 = 0.94f
                ),
                swatchColors = listOf(0xFFF3CF9C, 0xFFD99560, 0xFF7D5037),
                legacyFilter = FilmFilter.GOLDEN_HOUR
            ),
            FilmPreset(
                id = "spectra_cool",
                name = "Spectra Cool",
                shortName = "Spectra C",
                collection = "Polaroid Spectra",
                primaryCategory = PresetCategory.POLAROID,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.COOL_TONES),
                description = "Cool Spectra print: crisp blue light with soft pastel color.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.16f, saturation = -0.04f,
                    temperature = -0.12f, tint = -0.02f, highlights = -0.48f, shadows = 0.26f,
                    fade = 0.12f, grain = 0.13f, vignette = 0.16f, sharpness = -0.01f,
                    shadowTintR = -0.025f, shadowTintG = -0.001f, shadowTintB = 0.032f,
                    highlightTintR = -0.013f, highlightTintG = 0.002f, highlightTintB = 0.014f,
                    m00 = 0.98f, m11 = 0.99f, m21 = 0.01f, m22 = 1.05f
                ),
                swatchColors = listOf(0xFFC8D6E8, 0xFF7B95B8, 0xFF36455E),
                legacyFilter = FilmFilter.CINEMATIC
            ),

            // Other Instant Film
            FilmPreset(
                id = "pack_100_retro",
                name = "Pack 100 Retro",
                shortName = "Pack 100",
                collection = "Peel-Apart Film",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.POLAROID, PresetCategory.VINTAGE),
                description = "Peel-apart Pack 100 look: muted green and brown, soft and low in contrast.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.16f, saturation = -0.12f,
                    temperature = 0.15f, tint = -0.05f, highlights = -0.52f, shadows = 0.26f,
                    fade = 0.21f, grain = 0.20f, vignette = 0.16f, sharpness = -0.04f,
                    shadowTintR = -0.015f, shadowTintG = 0.023f, shadowTintB = -0.006f,
                    highlightTintR = 0.017f, highlightTintG = 0.010f, highlightTintB = -0.023f,
                    m00 = 0.97f, m01 = 0.01f, m10 = -0.01f, m11 = 0.95f, m20 = 0.01f, m22 = 0.95f
                ),
                swatchColors = listOf(0xFFE69D7E, 0xFF6B9475, 0xFF34453B),
                isPremium = true,
                legacyFilter = FilmFilter.RETRO_CHROME
            ),
            FilmPreset(
                id = "instant_monochrome",
                name = "Instant Monochrome",
                shortName = "Inst Mono",
                collection = "Peel-Apart Film",
                primaryCategory = PresetCategory.BLACK_AND_WHITE,
                categories = setOf(PresetCategory.BLACK_AND_WHITE, PresetCategory.VINTAGE),
                description = "Clean instant monochrome: gentle contrast, open shadows and soft grain.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.08f, saturation = -1f,
                    highlights = -0.47f, shadows = 0.28f, fade = 0.16f,
                    grain = 0.17f, vignette = 0.16f, sharpness = -0.01f,
                    monochromeAmount = 1f, bwWeightR = 0.299f, bwWeightG = 0.587f, bwWeightB = 0.114f
                ),
                swatchColors = listOf(0xFFEBE6DD, 0xFFA29C92, 0xFF47433E),
                legacyFilter = FilmFilter.SOFT_MONO
            ),
            FilmPreset(
                id = "instant_sepia_retro",
                name = "Instant Sepia Retro",
                shortName = "Inst Sepia",
                collection = "Peel-Apart Film",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.BLACK_AND_WHITE, PresetCategory.VINTAGE, PresetCategory.WARM_TONES),
                description = "Aged sepia instant print with warm brown tone and visible grain.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.14f, saturation = -0.18f,
                    temperature = 0.22f, tint = 0.04f, highlights = -0.52f, shadows = 0.26f,
                    fade = 0.21f, grain = 0.20f, vignette = 0.18f, sharpness = -0.04f,
                    monochromeAmount = 0.25f, sepiaAmount = 0.62f,
                    shadowTintR = 0.062f, shadowTintG = 0.028f, shadowTintB = -0.046f,
                    highlightTintR = 0.066f, highlightTintG = 0.036f, highlightTintB = -0.056f,
                    m00 = 1.07f, m01 = 0.02f, m11 = 0.99f, m22 = 0.82f
                ),
                swatchColors = listOf(0xFFE7D3B5, 0xFFB08D67, 0xFF4F3B29),
                legacyFilter = FilmFilter.SEPIA_HEIRLOOM
            ),

            // Fujifilm Instax Collection
            FilmPreset(
                id = "instax_mini_natural",
                name = "Instax Mini Natural",
                shortName = "Instax Nat",
                collection = "Fujifilm Instax",
                primaryCategory = PresetCategory.INSTAX,
                categories = setOf(PresetCategory.INSTAX, PresetCategory.FUJIFILM),
                description = "Natural Instax Mini color: bright pastels, clean skin and light grain.",
                grading = ColorGradingParams(
                    exposure = 0.05f, contrast = -0.12f, saturation = 0.04f,
                    temperature = 0.12f, tint = 0.03f, highlights = -0.41f, shadows = 0.22f,
                    fade = 0.06f, grain = 0.09f, vignette = 0.16f, sharpness = 0.02f,
                    shadowTintR = -0.013f, shadowTintG = 0.003f, shadowTintB = 0.013f,
                    highlightTintR = 0.014f, highlightTintG = 0.006f, highlightTintB = -0.016f,
                    m00 = 1.03f, m01 = 0.01f, m11 = 1.00f, m12 = 0.01f, m22 = 0.99f
                ),
                swatchColors = listOf(0xFFE4F0E9, 0xFFA2C9B8, 0xFF4C6E63),
                legacyFilter = FilmFilter.FUJI_MINT
            ),
            FilmPreset(
                id = "instax_mini_faded",
                name = "Instax Mini Faded",
                shortName = "Instax Fade",
                collection = "Fujifilm Instax",
                primaryCategory = PresetCategory.INSTAX,
                categories = setOf(PresetCategory.INSTAX, PresetCategory.FUJIFILM, PresetCategory.VINTAGE),
                description = "Faded Instax Mini print: milky blacks, pale color and soft grain.",
                grading = ColorGradingParams(
                    exposure = 0.06f, contrast = -0.22f, saturation = -0.06f,
                    temperature = 0.14f, tint = 0.04f, highlights = -0.50f, shadows = 0.30f,
                    fade = 0.44f, grain = 0.11f, vignette = 0.16f, sharpness = -0.04f,
                    shadowTintR = -0.018f, shadowTintG = 0.005f, shadowTintB = 0.016f,
                    highlightTintR = 0.016f, highlightTintG = 0.006f, highlightTintB = -0.017f,
                    m00 = 1.01f, m11 = 0.98f, m22 = 0.98f
                ),
                swatchColors = listOf(0xFFEBE4F0, 0xFFC5C9D8, 0xFF838996),
                legacyFilter = FilmFilter.PASTEL_HAZE
            ),
            FilmPreset(
                id = "instax_wide_cool",
                name = "Instax Wide Cool",
                shortName = "Wide Cool",
                collection = "Fujifilm Instax",
                primaryCategory = PresetCategory.INSTAX,
                categories = setOf(PresetCategory.INSTAX, PresetCategory.FUJIFILM, PresetCategory.COOL_TONES),
                description = "Cool Instax Wide look for daylight shade and overcast scenes.",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.14f, saturation = -0.02f,
                    temperature = -0.07f, tint = 0.01f, highlights = -0.43f, shadows = 0.24f,
                    fade = 0.11f, grain = 0.09f, vignette = 0.16f, sharpness = 0.01f,
                    shadowTintR = -0.022f, shadowTintG = 0.002f, shadowTintB = 0.024f,
                    highlightTintR = -0.009f, highlightTintG = 0.002f, highlightTintB = 0.008f,
                    m00 = 0.99f, m11 = 0.99f, m21 = 0.01f, m22 = 1.03f
                ),
                swatchColors = listOf(0xFFCBE4EB, 0xFF75AAB8, 0xFF2D5563),
                legacyFilter = FilmFilter.FUJI_MINT
            ),
            FilmPreset(
                id = "instax_square_warm",
                name = "Instax Square Warm",
                shortName = "SQ Warm",
                collection = "Fujifilm Instax",
                primaryCategory = PresetCategory.INSTAX,
                categories = setOf(PresetCategory.INSTAX, PresetCategory.FUJIFILM, PresetCategory.WARM_TONES),
                description = "Warm Instax Square look: golden light, creamy skin and bright pastels.",
                grading = ColorGradingParams(
                    exposure = 0.05f, contrast = -0.10f, saturation = 0.02f,
                    temperature = 0.22f, tint = 0.04f, highlights = -0.39f, shadows = 0.22f,
                    fade = 0.15f, grain = 0.09f, vignette = 0.16f, sharpness = 0.01f,
                    shadowTintR = 0.020f, shadowTintG = 0.004f, shadowTintB = -0.020f,
                    highlightTintR = 0.027f, highlightTintG = 0.011f, highlightTintB = -0.032f,
                    m00 = 1.04f, m01 = 0.02f, m11 = 0.99f, m22 = 0.95f
                ),
                swatchColors = listOf(0xFFF3D4B3, 0xFFD99A73, 0xFF7A5342),
                legacyFilter = FilmFilter.PORTRA_WARM
            )
        )
    )

    // --- 2. Original Signature Collection: Iconic 35mm, Cinema & Aesthetic Film Stocks (20 presets) ---

    private val originalSignaturePack = PresetPack(
        packId = "retrograde_signature_film",
        title = "RetroGrade Signature 35mm & Cinema",
        presets = listOf(
            FilmPreset(
                id = "kodak_portra_400",
                name = "Kodak Portra 400",
                shortName = "Portra 400",
                collection = "Kodak 35mm",
                primaryCategory = PresetCategory.KODAK,
                categories = setOf(PresetCategory.KODAK, PresetCategory.FILM_35MM, PresetCategory.WARM_TONES),
                description = "Luminous portrait negative with buttery peach skin tones, airy highlights, and fine grain",
                grading = ColorGradingParams(
                    exposure = 0.10f, contrast = 0.04f, saturation = -0.04f,
                    temperature = 0.18f, tint = 0.06f, highlights = -0.22f, shadows = 0.22f,
                    fade = 0.10f, grain = 0.16f, vignette = 0.12f, sharpness = 0.08f,
                    shadowTintR = 0.02f, shadowTintG = 0.03f, shadowTintB = 0.02f,
                    highlightTintR = 0.06f, highlightTintG = 0.03f, highlightTintB = -0.02f,
                    m00 = 1.05f, m01 = 0.03f, m11 = 1.01f, m22 = 0.93f
                ),
                swatchColors = listOf(0xFFF5D8BE, 0xFFDBA487, 0xFF7D6B62),
                isPremium = true,
                legacyFilter = FilmFilter.PORTRA_WARM
            ),
            FilmPreset(
                id = "kodak_gold_200",
                name = "Kodak Gold 200",
                shortName = "Gold 200",
                collection = "Kodak 35mm",
                primaryCategory = PresetCategory.KODAK,
                categories = setOf(PresetCategory.KODAK, PresetCategory.FILM_35MM, PresetCategory.WARM_TONES),
                description = "Nostalgic sunlit 35mm stock bursting with rich amber yellows, warm reds, and summer glow",
                grading = ColorGradingParams(
                    exposure = 0.06f, contrast = 0.14f, saturation = 0.16f,
                    temperature = 0.34f, tint = 0.02f, highlights = -0.10f, shadows = 0.10f,
                    fade = 0.08f, grain = 0.20f, vignette = 0.18f, sharpness = 0.10f,
                    shadowTintR = 0.04f, shadowTintG = 0.02f, shadowTintB = -0.04f,
                    highlightTintR = 0.10f, highlightTintG = 0.06f, highlightTintB = -0.07f,
                    m00 = 1.12f, m01 = 0.04f, m11 = 1.04f, m22 = 0.84f
                ),
                swatchColors = listOf(0xFFF6D37C, 0xFFE09843, 0xFF7A4E24),
                isPremium = true,
                legacyFilter = FilmFilter.GOLDEN_HOUR
            ),
            FilmPreset(
                id = "kodak_ultramax_400",
                name = "Kodak Ultramax 400",
                shortName = "Ultramax",
                collection = "Kodak 35mm",
                primaryCategory = PresetCategory.KODAK,
                categories = setOf(PresetCategory.KODAK, PresetCategory.FILM_35MM, PresetCategory.VINTAGE),
                description = "Punchy consumer 400 ISO film with vivid blues, warm highlights, and expressive grain",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = 0.22f, saturation = 0.20f,
                    temperature = 0.12f, tint = 0.04f, highlights = -0.06f, shadows = 0.06f,
                    fade = 0.06f, grain = 0.28f, vignette = 0.20f, sharpness = 0.12f,
                    shadowTintR = -0.02f, shadowTintG = 0.01f, shadowTintB = 0.06f,
                    highlightTintR = 0.07f, highlightTintG = 0.04f, highlightTintB = -0.04f,
                    m00 = 1.10f, m01 = 0.01f, m11 = 1.02f, m22 = 1.06f
                ),
                swatchColors = listOf(0xFFE8A45E, 0xFF4D7FB0, 0xFF283A52),
                legacyFilter = FilmFilter.KODACHROME_64
            ),
            FilmPreset(
                id = "fujifilm_superia_400",
                name = "Fujifilm Superia 400",
                shortName = "Superia 400",
                collection = "Fujifilm 35mm",
                primaryCategory = PresetCategory.FUJIFILM,
                categories = setOf(PresetCategory.FUJIFILM, PresetCategory.FILM_35MM, PresetCategory.COOL_TONES),
                description = "Classic Fuji emerald-green shadows, magenta highlight rolloff, and crisp street color",
                grading = ColorGradingParams(
                    exposure = 0.03f, contrast = 0.16f, saturation = 0.10f,
                    temperature = -0.08f, tint = -0.14f, highlights = -0.10f, shadows = 0.10f,
                    fade = 0.10f, grain = 0.24f, vignette = 0.18f, sharpness = 0.12f,
                    shadowTintR = -0.04f, shadowTintG = 0.07f, shadowTintB = 0.04f,
                    highlightTintR = 0.05f, highlightTintG = -0.01f, highlightTintB = 0.03f,
                    m00 = 1.02f, m10 = -0.01f, m11 = 1.08f, m12 = 0.02f, m22 = 1.00f
                ),
                swatchColors = listOf(0xFFD8B8C8, 0xFF6BA684, 0xFF284D3D),
                legacyFilter = FilmFilter.FUJI_MINT
            ),
            FilmPreset(
                id = "fujifilm_c200",
                name = "Fujifilm C200",
                shortName = "Fuji C200",
                collection = "Fujifilm 35mm",
                primaryCategory = PresetCategory.FUJIFILM,
                categories = setOf(PresetCategory.FUJIFILM, PresetCategory.FILM_35MM),
                description = "Everyday Japanese daylight 200 film with fresh botanical greens and lively reds",
                grading = ColorGradingParams(
                    exposure = 0.06f, contrast = 0.10f, saturation = 0.08f,
                    temperature = 0.04f, tint = -0.08f, highlights = -0.08f, shadows = 0.14f,
                    fade = 0.08f, grain = 0.18f, vignette = 0.14f, sharpness = 0.10f,
                    shadowTintR = -0.02f, shadowTintG = 0.05f, shadowTintB = 0.02f,
                    highlightTintR = 0.04f, highlightTintG = 0.03f, highlightTintB = -0.01f,
                    m00 = 1.05f, m11 = 1.06f, m22 = 0.96f
                ),
                swatchColors = listOf(0xFFE3C89C, 0xFF7FA87C, 0xFF3E5E48),
                legacyFilter = FilmFilter.FUJI_MINT
            ),
            FilmPreset(
                id = "fujifilm_classic_chrome",
                name = "Fujifilm Classic Chrome",
                shortName = "Classic Chr",
                collection = "Fujifilm Sim",
                primaryCategory = PresetCategory.FUJIFILM,
                categories = setOf(PresetCategory.FUJIFILM, PresetCategory.CINEMATIC, PresetCategory.COOL_TONES),
                description = "Documentary magazine look with muted saturation, deep shadows, and cool cyan skies",
                grading = ColorGradingParams(
                    exposure = -0.02f, contrast = 0.24f, saturation = -0.26f,
                    temperature = -0.10f, tint = -0.04f, highlights = -0.14f, shadows = -0.12f,
                    fade = 0.08f, grain = 0.18f, vignette = 0.22f, sharpness = 0.18f,
                    shadowTintR = -0.03f, shadowTintG = 0.02f, shadowTintB = 0.05f,
                    highlightTintR = 0.04f, highlightTintG = 0.03f, highlightTintB = 0.00f,
                    m00 = 1.02f, m01 = 0.02f, m11 = 1.00f, m21 = 0.04f, m22 = 1.04f
                ),
                swatchColors = listOf(0xFFD6CEC2, 0xFF6B858C, 0xFF2B353B),
                isPremium = true,
                legacyFilter = FilmFilter.CINEMATIC
            ),
            FilmPreset(
                id = "fuji_nostalgic_negative",
                name = "Fuji Nostalgic Negative",
                shortName = "Nostalgic N",
                collection = "Fujifilm Sim",
                primaryCategory = PresetCategory.FUJIFILM,
                categories = setOf(PresetCategory.FUJIFILM, PresetCategory.WARM_TONES, PresetCategory.CINEMATIC),
                description = "1970s American New Color amber highlights paired with rich, expressive shadow depth",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = 0.16f, saturation = 0.08f,
                    temperature = 0.26f, tint = 0.06f, highlights = -0.12f, shadows = 0.04f,
                    fade = 0.12f, grain = 0.20f, vignette = 0.20f, sharpness = 0.10f,
                    shadowTintR = 0.04f, shadowTintG = 0.01f, shadowTintB = -0.02f,
                    highlightTintR = 0.10f, highlightTintG = 0.05f, highlightTintB = -0.06f,
                    m00 = 1.11f, m01 = 0.03f, m11 = 0.99f, m22 = 0.88f
                ),
                swatchColors = listOf(0xFFF0BE82, 0xFFBA6D4E, 0xFF42312B),
                isPremium = true,
                legacyFilter = FilmFilter.PORTRA_WARM
            ),
            FilmPreset(
                id = "cinestill_800t",
                name = "Cinestill 800T",
                shortName = "Cine 800T",
                collection = "Cinema Stock",
                primaryCategory = PresetCategory.CINEMATIC,
                categories = setOf(PresetCategory.CINEMATIC, PresetCategory.FILM_35MM, PresetCategory.COOL_TONES),
                description = "Tungsten motion-picture stock with electric teal shadows and warm neon-red highlights",
                grading = ColorGradingParams(
                    exposure = 0.02f, contrast = 0.22f, saturation = 0.12f,
                    temperature = -0.34f, tint = -0.06f, highlights = 0.12f, shadows = 0.04f,
                    fade = 0.10f, grain = 0.28f, vignette = 0.28f, sharpness = 0.12f,
                    shadowTintR = -0.06f, shadowTintG = 0.05f, shadowTintB = 0.11f,
                    highlightTintR = 0.11f, highlightTintG = 0.02f, highlightTintB = -0.04f,
                    m00 = 1.08f, m02 = -0.04f, m11 = 1.02f, m12 = 0.04f, m21 = 0.05f, m22 = 1.14f
                ),
                swatchColors = listOf(0xFFE86A54, 0xFF3E8FA3, 0xFF132633),
                isPremium = true,
                legacyFilter = FilmFilter.CINEMATIC
            ),
            FilmPreset(
                id = "vintage_35mm",
                name = "Vintage 35mm",
                shortName = "35mm Vint",
                collection = "35mm Classics",
                primaryCategory = PresetCategory.FILM_35MM,
                categories = setOf(PresetCategory.FILM_35MM, PresetCategory.VINTAGE),
                description = "Timeless 35mm rangefinder color with organic grain, mellow contrast, and warm paper tone",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = 0.10f, saturation = -0.10f,
                    temperature = 0.16f, tint = 0.02f, highlights = -0.14f, shadows = 0.16f,
                    fade = 0.18f, grain = 0.28f, vignette = 0.24f, sharpness = 0.06f,
                    shadowTintR = 0.03f, shadowTintG = 0.03f, shadowTintB = 0.01f,
                    highlightTintR = 0.06f, highlightTintG = 0.04f, highlightTintB = -0.02f,
                    m00 = 1.04f, m01 = 0.03f, m11 = 1.00f, m22 = 0.90f
                ),
                swatchColors = listOf(0xFFE5D2B4, 0xFFA88F71, 0xFF4F463D),
                legacyFilter = FilmFilter.POLAROID_600
            ),
            FilmPreset(
                id = "nineties_film",
                name = "90s Film",
                shortName = "90s Film",
                collection = "Decade Archive",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.VINTAGE, PresetCategory.FILM_35MM),
                description = "Point-and-shoot 1990s drugstore print with olive shadows, warm skin, and flash pop",
                grading = ColorGradingParams(
                    exposure = 0.05f, contrast = 0.18f, saturation = 0.06f,
                    temperature = 0.12f, tint = -0.10f, highlights = -0.06f, shadows = 0.12f,
                    fade = 0.16f, grain = 0.26f, vignette = 0.22f, sharpness = 0.08f,
                    shadowTintR = 0.01f, shadowTintG = 0.06f, shadowTintB = 0.02f,
                    highlightTintR = 0.06f, highlightTintG = 0.02f, highlightTintB = -0.03f,
                    m00 = 1.06f, m11 = 1.04f, m22 = 0.91f
                ),
                swatchColors = listOf(0xFFE6C8A2, 0xFF8C966E, 0xFF3E4535),
                legacyFilter = FilmFilter.RETRO_CHROME
            ),
            FilmPreset(
                id = "seventies_analog",
                name = "70s Analog",
                shortName = "70s Analog",
                collection = "Decade Archive",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.VINTAGE, PresetCategory.WARM_TONES),
                description = "Sun-baked 1970s Kodacolor palette with mustard highlights, burnt orange reds, and heavy fade",
                grading = ColorGradingParams(
                    exposure = 0.06f, contrast = -0.06f, saturation = -0.14f,
                    temperature = 0.36f, tint = 0.04f, highlights = -0.20f, shadows = 0.22f,
                    fade = 0.28f, grain = 0.32f, vignette = 0.30f, sharpness = -0.04f,
                    shadowTintR = 0.06f, shadowTintG = 0.04f, shadowTintB = -0.03f,
                    highlightTintR = 0.11f, highlightTintG = 0.07f, highlightTintB = -0.08f,
                    m00 = 1.08f, m01 = 0.06f, m11 = 0.99f, m22 = 0.80f
                ),
                swatchColors = listOf(0xFFF0C978, 0xFFC77844, 0xFF5E4229),
                legacyFilter = FilmFilter.FADED_FILM
            ),
            FilmPreset(
                id = "warm_summer",
                name = "Warm Summer",
                shortName = "Summer",
                collection = "Seasonal Light",
                primaryCategory = PresetCategory.WARM_TONES,
                categories = setOf(PresetCategory.WARM_TONES, PresetCategory.FILM_35MM),
                description = "Sun-drenched afternoon vibrancy with golden warmth, bright mids, and airy shadows",
                grading = ColorGradingParams(
                    exposure = 0.12f, contrast = 0.08f, saturation = 0.16f,
                    temperature = 0.30f, tint = 0.04f, highlights = -0.08f, shadows = 0.18f,
                    fade = 0.08f, grain = 0.14f, vignette = 0.12f, sharpness = 0.06f,
                    shadowTintR = 0.03f, shadowTintG = 0.02f, shadowTintB = -0.01f,
                    highlightTintR = 0.09f, highlightTintG = 0.06f, highlightTintB = -0.05f,
                    m00 = 1.09f, m01 = 0.03f, m11 = 1.03f, m22 = 0.88f
                ),
                swatchColors = listOf(0xFFF9DC99, 0xFFE69D63, 0xFF9C6644),
                legacyFilter = FilmFilter.GOLDEN_HOUR
            ),
            FilmPreset(
                id = "soft_dream",
                name = "Soft Dream",
                shortName = "Soft Dream",
                collection = "Editorial Haze",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.VINTAGE, PresetCategory.WARM_TONES),
                description = "Ethereal pastel bloom with lifted shadows, rose-cream highlights, and silky clarity",
                grading = ColorGradingParams(
                    exposure = 0.14f, contrast = -0.20f, saturation = -0.14f,
                    temperature = 0.10f, tint = 0.14f, highlights = -0.16f, shadows = 0.28f,
                    fade = 0.28f, grain = 0.14f, vignette = 0.14f, sharpness = -0.18f,
                    shadowTintR = 0.05f, shadowTintG = 0.03f, shadowTintB = 0.06f,
                    highlightTintR = 0.08f, highlightTintG = 0.04f, highlightTintB = 0.05f,
                    m00 = 1.01f, m01 = 0.04f, m11 = 0.97f, m22 = 1.01f
                ),
                swatchColors = listOf(0xFFF5DDE6, 0xFFD9C0CE, 0xFF917F8F),
                isPremium = true,
                legacyFilter = FilmFilter.PASTEL_HAZE
            ),
            FilmPreset(
                id = "golden_hour",
                name = "Golden Hour",
                shortName = "Golden Hr",
                collection = "Seasonal Light",
                primaryCategory = PresetCategory.WARM_TONES,
                categories = setOf(PresetCategory.WARM_TONES, PresetCategory.CINEMATIC),
                description = "Magic-hour sunset glow with molten amber highlights and warm terracotta skin tones",
                grading = ColorGradingParams(
                    exposure = 0.06f, contrast = 0.14f, saturation = 0.18f,
                    temperature = 0.44f, tint = 0.08f, highlights = -0.06f, shadows = 0.12f,
                    fade = 0.10f, grain = 0.18f, vignette = 0.22f, sharpness = 0.08f,
                    shadowTintR = 0.05f, shadowTintG = 0.01f, shadowTintB = -0.03f,
                    highlightTintR = 0.13f, highlightTintG = 0.06f, highlightTintB = -0.09f,
                    m00 = 1.15f, m01 = 0.05f, m11 = 1.02f, m22 = 0.78f
                ),
                swatchColors = listOf(0xFFF8C76E, 0xFFDC7E41, 0xFF6B341E),
                legacyFilter = FilmFilter.GOLDEN_HOUR
            ),
            FilmPreset(
                id = "dusty_memories",
                name = "Dusty Memories",
                shortName = "Dusty Mem",
                collection = "Editorial Haze",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.VINTAGE, PresetCategory.WARM_TONES),
                description = "Muted attic-album tones with warm taupe shadows, chalky matte fade, and fine dust grain",
                grading = ColorGradingParams(
                    exposure = 0.04f, contrast = -0.14f, saturation = -0.34f,
                    temperature = 0.18f, tint = 0.04f, highlights = -0.22f, shadows = 0.24f,
                    fade = 0.34f, grain = 0.30f, vignette = 0.28f, sharpness = -0.06f,
                    shadowTintR = 0.05f, shadowTintG = 0.04f, shadowTintB = 0.02f,
                    highlightTintR = 0.06f, highlightTintG = 0.05f, highlightTintB = 0.00f,
                    m00 = 0.96f, m01 = 0.04f, m11 = 0.94f, m22 = 0.87f
                ),
                swatchColors = listOf(0xFFDFD3C3, 0xFFA89988, 0xFF5D534B),
                legacyFilter = FilmFilter.FADED_FILM
            ),
            FilmPreset(
                id = "vintage_flash",
                name = "Vintage Flash",
                shortName = "Vint Flash",
                collection = "Night & Flash",
                primaryCategory = PresetCategory.VINTAGE,
                categories = setOf(PresetCategory.VINTAGE, PresetCategory.FILM_35MM),
                description = "Direct on-camera xenon flash aesthetic with crisp center pop, dark edges, and cool shadows",
                grading = ColorGradingParams(
                    exposure = 0.10f, contrast = 0.32f, saturation = 0.08f,
                    temperature = -0.04f, tint = -0.04f, highlights = 0.14f, shadows = -0.20f,
                    fade = 0.06f, grain = 0.26f, vignette = 0.44f, sharpness = 0.24f,
                    shadowTintR = -0.02f, shadowTintG = 0.02f, shadowTintB = 0.04f,
                    highlightTintR = 0.04f, highlightTintG = 0.04f, highlightTintB = 0.03f,
                    m00 = 1.06f, m11 = 1.03f, m22 = 1.00f
                ),
                swatchColors = listOf(0xFFFAF6EE, 0xFFA89C8E, 0xFF1F1C1A),
                legacyFilter = FilmFilter.RETRO_CHROME
            ),
            FilmPreset(
                id = "old_money_film",
                name = "Old Money Film",
                shortName = "Old Money",
                collection = "Editorial Luxury",
                primaryCategory = PresetCategory.CINEMATIC,
                categories = setOf(PresetCategory.CINEMATIC, PresetCategory.WARM_TONES, PresetCategory.VINTAGE),
                description = "Riviera editorial elegance with champagne highlights, muted espresso shadows, and refined olive greens",
                grading = ColorGradingParams(
                    exposure = 0.02f, contrast = 0.16f, saturation = -0.22f,
                    temperature = 0.18f, tint = -0.04f, highlights = -0.18f, shadows = 0.08f,
                    fade = 0.14f, grain = 0.18f, vignette = 0.24f, sharpness = 0.14f,
                    shadowTintR = 0.03f, shadowTintG = 0.03f, shadowTintB = 0.00f,
                    highlightTintR = 0.07f, highlightTintG = 0.05f, highlightTintB = -0.02f,
                    m00 = 1.04f, m01 = 0.03f, m11 = 1.01f, m22 = 0.89f
                ),
                swatchColors = listOf(0xFFE8DEC8, 0xFF8C866D, 0xFF332D26),
                isPremium = true,
                legacyFilter = FilmFilter.PORTRA_WARM
            ),
            FilmPreset(
                id = "tokyo_nights",
                name = "Tokyo Nights",
                shortName = "Tokyo Nite",
                collection = "Night & Flash",
                primaryCategory = PresetCategory.CINEMATIC,
                categories = setOf(PresetCategory.CINEMATIC, PresetCategory.COOL_TONES),
                description = "Neon rain-slicked Shinjuku palette with electric cyan-indigo lows and vibrant magenta-amber signs",
                grading = ColorGradingParams(
                    exposure = 0.00f, contrast = 0.28f, saturation = 0.22f,
                    temperature = -0.32f, tint = 0.14f, highlights = 0.10f, shadows = -0.06f,
                    fade = 0.08f, grain = 0.26f, vignette = 0.32f, sharpness = 0.18f,
                    shadowTintR = -0.04f, shadowTintG = 0.03f, shadowTintB = 0.12f,
                    highlightTintR = 0.10f, highlightTintG = -0.02f, highlightTintB = 0.08f,
                    m00 = 1.12f, m02 = 0.04f, m11 = 0.98f, m12 = 0.04f, m22 = 1.16f
                ),
                swatchColors = listOf(0xFFE8669D, 0xFF347FA8, 0xFF13192E),
                isPremium = true,
                legacyFilter = FilmFilter.CINEMATIC
            ),
            FilmPreset(
                id = "midnight_blue",
                name = "Midnight Blue",
                shortName = "Midnight",
                collection = "Night & Flash",
                primaryCategory = PresetCategory.COOL_TONES,
                categories = setOf(PresetCategory.COOL_TONES, PresetCategory.CINEMATIC),
                description = "Moody blue-hour film with deep cobalt shadows, cool silver highlights, and serene contrast",
                grading = ColorGradingParams(
                    exposure = -0.06f, contrast = 0.20f, saturation = -0.12f,
                    temperature = -0.40f, tint = -0.02f, highlights = -0.10f, shadows = -0.08f,
                    fade = 0.12f, grain = 0.22f, vignette = 0.30f, sharpness = 0.10f,
                    shadowTintR = -0.05f, shadowTintG = 0.00f, shadowTintB = 0.13f,
                    highlightTintR = -0.02f, highlightTintG = 0.01f, highlightTintB = 0.06f,
                    m00 = 0.90f, m11 = 0.98f, m21 = 0.04f, m22 = 1.16f
                ),
                swatchColors = listOf(0xFFB5C7E0, 0xFF476996, 0xFF142138),
                legacyFilter = FilmFilter.CINEMATIC
            ),
            FilmPreset(
                id = "disposable_camera",
                name = "Disposable Camera",
                shortName = "Disposable",
                collection = "35mm Classics",
                primaryCategory = PresetCategory.FILM_35MM,
                categories = setOf(PresetCategory.FILM_35MM, PresetCategory.VINTAGE),
                description = "Plastic-lens FunSaver charm with green-yellow tint, punchy grain, and optical corner falloff",
                grading = ColorGradingParams(
                    exposure = 0.05f, contrast = 0.22f, saturation = 0.10f,
                    temperature = 0.10f, tint = -0.16f, highlights = 0.04f, shadows = 0.10f,
                    fade = 0.16f, grain = 0.36f, vignette = 0.38f, sharpness = -0.04f,
                    shadowTintR = -0.02f, shadowTintG = 0.07f, shadowTintB = 0.02f,
                    highlightTintR = 0.07f, highlightTintG = 0.05f, highlightTintB = -0.04f,
                    m00 = 1.04f, m11 = 1.07f, m22 = 0.89f
                ),
                swatchColors = listOf(0xFFE6DC9E, 0xFF88A377, 0xFF334232),
                legacyFilter = FilmFilter.FUJI_MINT
            )
        )
    )

    private val builtInPacks: List<PresetPack> = listOf(
        referenceInstantPack,
        originalSignaturePack
    )

    /**
     * All presets in display order, always beginning with Natural / Original.
     */
    val allPresets: List<FilmPreset>
        get() = buildList {
            add(naturalPreset)
            builtInPacks.forEach { addAll(it.presets) }
            customPacks.forEach { addAll(it.presets) }
        }

    val defaultCameraPreset: FilmPreset get() = findById("p600_natural")

    /**
     * Registers an additional modular preset pack at runtime (e.g. imported XMP pack).
     */
    fun registerPack(pack: PresetPack) {
        customPacks.removeAll { it.packId == pack.packId }
        customPacks.add(pack)
    }

    fun findById(id: String?): FilmPreset {
        if (id.isNullOrBlank()) return naturalPreset
        allPresets.firstOrNull { it.id == id }?.let { return it }
        // Graceful fallback if a legacy FilmFilter enum name was stored in Room
        val legacy = FilmFilter.entries.firstOrNull { it.name == id }
        if (legacy != null) return fromLegacyFilter(legacy)
        return naturalPreset
    }

    fun fromLegacyFilter(filter: FilmFilter): FilmPreset = when (filter) {
        FilmFilter.ORIGINAL -> naturalPreset
        FilmFilter.POLAROID_600 -> findById("p600_natural")
        FilmFilter.KODACHROME_64 -> findById("kodak_instant_natural")
        FilmFilter.PORTRA_WARM -> findById("kodak_portra_400")
        FilmFilter.FADED_FILM -> findById("p600_faded")
        FilmFilter.RETRO_CHROME -> findById("p600_retro")
        FilmFilter.FUJI_MINT -> findById("instax_mini_natural")
        FilmFilter.NOIR_BW -> findById("p600_monochrome")
        FilmFilter.SOFT_MONO -> findById("instant_monochrome")
        FilmFilter.SEPIA_HEIRLOOM -> findById("instant_sepia_retro")
        FilmFilter.GOLDEN_HOUR -> findById("golden_hour")
        FilmFilter.CINEMATIC -> findById("cinestill_800t")
        FilmFilter.PASTEL_HAZE -> findById("soft_dream")
    }

    fun filterPresets(
        category: PresetCategory,
        query: String = "",
        favoriteIds: Set<String> = emptySet(),
        recentIds: List<String> = emptyList()
    ): List<FilmPreset> {
        val base = allPresets
        val byCategory = when (category) {
            PresetCategory.RECENT -> {
                val map = base.associateBy { it.id }
                recentIds.mapNotNull { map[it] }
            }
            else -> base.filter { it.matchesCategory(category, favoriteIds, recentIds) }
        }
        return if (query.isBlank()) byCategory else byCategory.filter { it.matchesQuery(query) }
    }
}
