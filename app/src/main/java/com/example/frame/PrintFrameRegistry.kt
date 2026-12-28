package com.example.frame

import com.example.data.model.PolaroidFrameStyle
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Centralized, extensible registry of RetroGrade's 12 curated post-capture print frames:
 * - Original (1): Original White
 * - Vintage Heritage (5): Aged Polaroid, Vintage Paper, Retro Black, Film Negative, Old Postcard
 * - Modern Minimalist (6): Minimal White, Modern Matte, Pastel Cream, Sage Green, Editorial, Modern Outline
 */
object PrintFrameRegistry {

    const val ORIGINAL_WHITE_ID = "original_white"
    const val AGED_POLAROID_ID = "aged_polaroid"
    const val VINTAGE_PAPER_ID = "vintage_paper"
    const val RETRO_BLACK_ID = "retro_black"
    const val FILM_NEGATIVE_ID = "film_negative"
    const val OLD_POSTCARD_ID = "old_postcard"
    const val MINIMAL_WHITE_ID = "minimal_white"
    const val MODERN_MATTE_ID = "modern_matte"
    const val PASTEL_CREAM_ID = "pastel_cream"
    const val SAGE_GREEN_ID = "sage_green"
    const val EDITORIAL_ID = "editorial"
    const val MODERN_OUTLINE_ID = "modern_outline"

    private val customFrames = CopyOnWriteArrayList<PrintFrameDefinition>()

    val originalWhite = PrintFrameDefinition(
        id = ORIGINAL_WHITE_ID,
        name = "Original White",
        shortName = "Original",
        category = PrintFrameCategory.ORIGINAL,
        description = "RetroGrade's signature clean ivory-white instant film border.",
        defaultBorderColorArgb = 0xFFFCFBF8.toInt(),
        defaultStrokeColorArgb = 0xFFE8E2D8.toInt(),
        defaultInkColorArgb = 0xFF2B2622.toInt(),
        sideBorderScale = 1.0f,
        topBorderScale = 1.0f,
        bottomBorderScale = 1.0f,
        defaultCornerRadiusFraction = 0.0f,
        defaultTextureIntensity = 0.0f,
        textureStyle = FrameTextureStyle.NONE,
        decorationStyle = FrameDecorationStyle.NONE,
        supportsMemoryArea = true,
        defaultShowMemoryArea = true,
        defaultSignaturePosition = SignaturePosition.BOTTOM_RIGHT,
        legacyFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE
    )

    private val vintageHeritageFrames: List<PrintFrameDefinition> = listOf(
        PrintFrameDefinition(
            id = AGED_POLAROID_ID,
            name = "Aged Polaroid",
            shortName = "Aged",
            category = PrintFrameCategory.VINTAGE,
            description = "Warm off-white yellowed instant film paper with subtle edge aging.",
            defaultBorderColorArgb = 0xFFF3EAD5.toInt(),
            defaultStrokeColorArgb = 0xFFDDD0B4.toInt(),
            defaultInkColorArgb = 0xFF3A3024.toInt(),
            sideBorderScale = 1.02f,
            topBorderScale = 1.02f,
            bottomBorderScale = 1.04f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.36f,
            textureStyle = FrameTextureStyle.AGED_POLAROID,
            decorationStyle = FrameDecorationStyle.AGED_EDGE_VIGNETTE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM
        ),
        PrintFrameDefinition(
            id = VINTAGE_PAPER_ID,
            name = "Vintage Paper",
            shortName = "Paper",
            category = PrintFrameCategory.VINTAGE,
            description = "Warm beige photographic paper with fine paper grain and softly aged edges.",
            defaultBorderColorArgb = 0xFFE9DEC7.toInt(),
            defaultStrokeColorArgb = 0xFFD4C5A9.toInt(),
            defaultInkColorArgb = 0xFF3E3327.toInt(),
            sideBorderScale = 1.06f,
            topBorderScale = 1.06f,
            bottomBorderScale = 1.06f,
            defaultCornerRadiusFraction = 0.004f,
            defaultTextureIntensity = 0.50f,
            textureStyle = FrameTextureStyle.VINTAGE_PAPER,
            decorationStyle = FrameDecorationStyle.PAPER_DECKLE_EDGE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM
        ),
        PrintFrameDefinition(
            id = RETRO_BLACK_ID,
            name = "Retro Black",
            shortName = "Retro Black",
            category = PrintFrameCategory.VINTAGE,
            description = "Deep charcoal darkroom photographic border with subtle matte finish.",
            defaultBorderColorArgb = 0xFF1E1B19.toInt(),
            defaultStrokeColorArgb = 0xFF36312D.toInt(),
            defaultInkColorArgb = 0xFFF4EFE7.toInt(),
            sideBorderScale = 1.0f,
            topBorderScale = 1.0f,
            bottomBorderScale = 1.0f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.28f,
            textureStyle = FrameTextureStyle.MATTE_DARKROOM,
            decorationStyle = FrameDecorationStyle.NONE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.DARKROOM_BLACK
        ),
        PrintFrameDefinition(
            id = FILM_NEGATIVE_ID,
            name = "Film Negative",
            shortName = "Negative",
            category = PrintFrameCategory.VINTAGE,
            description = "Traditional 35mm film-strip borders with authentic sprocket-hole rails.",
            defaultBorderColorArgb = 0xFF151312.toInt(),
            defaultStrokeColorArgb = 0xFF2D2824.toInt(),
            defaultInkColorArgb = 0xFFE8B878.toInt(),
            sideBorderScale = 1.38f,
            topBorderScale = 0.96f,
            bottomBorderScale = 0.92f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.20f,
            textureStyle = FrameTextureStyle.FILM_NEGATIVE,
            decorationStyle = FrameDecorationStyle.FILM_SPROCKETS,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.DARKROOM_BLACK
        ),
        PrintFrameDefinition(
            id = OLD_POSTCARD_ID,
            name = "Old Postcard",
            shortName = "Postcard",
            category = PrintFrameCategory.VINTAGE,
            description = "Warm cream travel postcard stock with subtle stamp border and handwritten chin.",
            defaultBorderColorArgb = 0xFFF5ECDA.toInt(),
            defaultStrokeColorArgb = 0xFFD9CBAF.toInt(),
            defaultInkColorArgb = 0xFF3F342A.toInt(),
            sideBorderScale = 1.08f,
            topBorderScale = 1.04f,
            bottomBorderScale = 1.14f,
            defaultCornerRadiusFraction = 0.008f,
            defaultTextureIntensity = 0.34f,
            textureStyle = FrameTextureStyle.OLD_POSTCARD,
            decorationStyle = FrameDecorationStyle.POSTCARD_MARKS,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM
        )
    )

    private val modernMinimalistFrames: List<PrintFrameDefinition> = listOf(
        PrintFrameDefinition(
            id = MINIMAL_WHITE_ID,
            name = "Minimal White",
            shortName = "Minimal",
            category = PrintFrameCategory.MODERN,
            description = "Crisp pure white borders with slim contemporary thickness.",
            defaultBorderColorArgb = 0xFFFFFFFF.toInt(),
            defaultStrokeColorArgb = 0xFFEAEAEA.toInt(),
            defaultInkColorArgb = 0xFF222222.toInt(),
            sideBorderScale = 0.58f,
            topBorderScale = 0.58f,
            bottomBorderScale = 0.68f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.0f,
            textureStyle = FrameTextureStyle.NONE,
            decorationStyle = FrameDecorationStyle.NONE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE
        ),
        PrintFrameDefinition(
            id = MODERN_MATTE_ID,
            name = "Modern Matte",
            shortName = "Matte",
            category = PrintFrameCategory.MODERN,
            description = "Gallery-grade dark charcoal matte frame with crisp architectural edges.",
            defaultBorderColorArgb = 0xFF2B2B2E.toInt(),
            defaultStrokeColorArgb = 0xFF424247.toInt(),
            defaultInkColorArgb = 0xFFF4F4F6.toInt(),
            sideBorderScale = 0.96f,
            topBorderScale = 0.96f,
            bottomBorderScale = 0.94f,
            defaultCornerRadiusFraction = 0.012f,
            defaultTextureIntensity = 0.14f,
            textureStyle = FrameTextureStyle.SOFT_MATTE,
            decorationStyle = FrameDecorationStyle.NONE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.DARKROOM_BLACK
        ),
        PrintFrameDefinition(
            id = PASTEL_CREAM_ID,
            name = "Pastel Cream",
            shortName = "Cream",
            category = PrintFrameCategory.MODERN,
            description = "Soft warm cream tones with gently rounded minimalist edges.",
            defaultBorderColorArgb = 0xFFF7F1E5.toInt(),
            defaultStrokeColorArgb = 0xFFE7DCC8.toInt(),
            defaultInkColorArgb = 0xFF3E362E.toInt(),
            sideBorderScale = 0.84f,
            topBorderScale = 0.84f,
            bottomBorderScale = 0.88f,
            defaultCornerRadiusFraction = 0.024f,
            defaultTextureIntensity = 0.08f,
            textureStyle = FrameTextureStyle.SOFT_MATTE,
            decorationStyle = FrameDecorationStyle.NONE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM
        ),
        PrintFrameDefinition(
            id = SAGE_GREEN_ID,
            name = "Sage Green",
            shortName = "Sage",
            category = PrintFrameCategory.MODERN,
            description = "Muted botanical sage-green border with soft editorial calm.",
            defaultBorderColorArgb = 0xFFD5DFD4.toInt(),
            defaultStrokeColorArgb = 0xFFBECCB9.toInt(),
            defaultInkColorArgb = 0xFF243126.toInt(),
            sideBorderScale = 0.92f,
            topBorderScale = 0.92f,
            bottomBorderScale = 0.94f,
            defaultCornerRadiusFraction = 0.016f,
            defaultTextureIntensity = 0.10f,
            textureStyle = FrameTextureStyle.SOFT_MATTE,
            decorationStyle = FrameDecorationStyle.NONE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.SAGE_PASTEL
        ),
        PrintFrameDefinition(
            id = EDITORIAL_ID,
            name = "Editorial",
            shortName = "Editorial",
            category = PrintFrameCategory.MODERN,
            description = "Magazine-inspired alabaster gallery framing with generous negative space.",
            defaultBorderColorArgb = 0xFFF8F6F1.toInt(),
            defaultStrokeColorArgb = 0xFFE2DDD3.toInt(),
            defaultInkColorArgb = 0xFF231F1C.toInt(),
            sideBorderScale = 1.24f,
            topBorderScale = 1.22f,
            bottomBorderScale = 1.24f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.06f,
            textureStyle = FrameTextureStyle.SOFT_MATTE,
            decorationStyle = FrameDecorationStyle.EDITORIAL_TYPOGRAPHY,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE
        ),
        PrintFrameDefinition(
            id = MODERN_OUTLINE_ID,
            name = "Modern Outline",
            shortName = "Outline",
            category = PrintFrameCategory.MODERN,
            description = "Clean crisp border accented by a thin geometric hairline outline.",
            defaultBorderColorArgb = 0xFFFBFAF8.toInt(),
            defaultStrokeColorArgb = 0xFF231F1C.toInt(),
            defaultInkColorArgb = 0xFF231F1C.toInt(),
            sideBorderScale = 0.90f,
            topBorderScale = 0.90f,
            bottomBorderScale = 0.92f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.0f,
            textureStyle = FrameTextureStyle.NONE,
            decorationStyle = FrameDecorationStyle.MODERN_OUTLINE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE
        )
    )

    val builtInFrames: List<PrintFrameDefinition> =
        listOf(originalWhite) + vintageHeritageFrames + modernMinimalistFrames

    val allFrames: List<PrintFrameDefinition>
        get() = builtInFrames + customFrames

    fun framesForCategory(category: PrintFrameCategory): List<PrintFrameDefinition> =
        allFrames.filter { it.category == category }

    fun findById(id: String?): PrintFrameDefinition {
        if (id.isNullOrBlank()) return originalWhite
        return allFrames.firstOrNull { it.id == id } ?: originalWhite
    }

    fun registerFrame(definition: PrintFrameDefinition) {
        customFrames.removeAll { it.id == definition.id }
        customFrames.add(definition)
    }

    fun unregisterFrame(id: String) {
        customFrames.removeAll { it.id == id }
    }
}
