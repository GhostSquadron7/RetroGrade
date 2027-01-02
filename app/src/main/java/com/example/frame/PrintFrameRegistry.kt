package com.example.frame

import com.example.data.model.PolaroidFrameStyle
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Centralized, extensible registry of RetroGrade's 21 curated post-capture print frames:
 * - Original (1): Original White
 * - Vintage Heritage (6): Aged Polaroid, Vintage Paper, Retro Black, Film Negative, Old Postcard, Torn Memories
 * - Modern Minimalist (6): Minimal White, Modern Matte, Pastel Cream, Sage Green, Editorial, Modern Outline
 * - Poster Collection (8): Magazine Cover, Film Strip, Polaroid Stack, Postcard, Art Print,
 *   Film Poster, Scrapbook, Vintage Cinema
 */
object PrintFrameRegistry {

    const val ORIGINAL_WHITE_ID = "original_white"
    const val AGED_POLAROID_ID = "aged_polaroid"
    const val VINTAGE_PAPER_ID = "vintage_paper"
    const val RETRO_BLACK_ID = "retro_black"
    const val FILM_NEGATIVE_ID = "film_negative"
    const val OLD_POSTCARD_ID = "old_postcard"
    const val TORN_MEMORIES_ID = "torn_memories"
    const val MINIMAL_WHITE_ID = "minimal_white"
    const val MODERN_MATTE_ID = "modern_matte"
    const val PASTEL_CREAM_ID = "pastel_cream"
    const val SAGE_GREEN_ID = "sage_green"
    const val EDITORIAL_ID = "editorial"
    const val MODERN_OUTLINE_ID = "modern_outline"

    // 8 Poster Collection Frame IDs
    const val POSTER_MAGAZINE_COVER_ID = "poster_magazine_cover"
    const val POSTER_FILM_STRIP_ID = "poster_film_strip"
    const val POSTER_POLAROID_STACK_ID = "poster_polaroid_stack"
    const val POSTER_POSTCARD_ID = "poster_postcard"
    const val POSTER_ART_PRINT_ID = "poster_art_print"
    const val POSTER_FILM_POSTER_ID = "poster_film_poster"
    const val POSTER_SCRAPBOOK_ID = "poster_scrapbook"
    const val POSTER_VINTAGE_CINEMA_ID = "poster_vintage_cinema"

    // Restricted Editable Text Slot Keys (strictly for ITALY / ITALIAN replacements)
    const val POSTCARD_GREETING_PLACE_KEY = "postcard_greeting_place"
    const val POSTCARD_STAMP_COUNTRY_KEY = "postcard_stamp_country"
    const val ART_PRINT_TITLE_KEY = "art_print_title"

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
        ),
        PrintFrameDefinition(
            id = TORN_MEMORIES_ID,
            name = "Torn Memories",
            shortName = "Torn Memories",
            category = PrintFrameCategory.VINTAGE,
            description = "Aged ivory-beige vintage paper with fine organic fibres and a naturally torn bottom edge.",
            defaultBorderColorArgb = 0xFFE2D4C5.toInt(),
            defaultStrokeColorArgb = 0x00000000,
            defaultInkColorArgb = 0xFF3A3026.toInt(),
            sideBorderScale = 1.28f,
            topBorderScale = 1.22f,
            bottomBorderScale = 1.26f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.90f,
            textureStyle = FrameTextureStyle.TORN_MEMORIES_PAPER,
            decorationStyle = FrameDecorationStyle.TORN_MEMORIES_EDGE,
            supportsMemoryArea = true,
            defaultShowMemoryArea = true,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM,
            hasTornBottomEdge = true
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

    private val posterFrames: List<PrintFrameDefinition> = listOf(
        PrintFrameDefinition(
            id = POSTER_MAGAZINE_COVER_ID,
            name = "Magazine Cover",
            shortName = "Magazine",
            category = PrintFrameCategory.POSTER,
            description = "Full-bleed travel magazine cover with RetroGrade Magazine masthead, VOL. 01 / ISSUE 07 & editorial barcode.",
            defaultBorderColorArgb = 0xFF14181C.toInt(),
            defaultStrokeColorArgb = 0x00000000,
            defaultInkColorArgb = 0xFFF7F5F0.toInt(),
            sideBorderScale = 0.0f,
            topBorderScale = 0.0f,
            bottomBorderScale = 0.0f,
            defaultCornerRadiusFraction = 0.024f,
            defaultTextureIntensity = 0.0f,
            textureStyle = FrameTextureStyle.NONE,
            decorationStyle = FrameDecorationStyle.POSTER_MAGAZINE_COVER,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            hasBuiltInBrandMark = true,
            isFullBleedPoster = true
        ),
        PrintFrameDefinition(
            id = POSTER_FILM_STRIP_ID,
            name = "Film Strip",
            shortName = "Film Strip",
            category = PrintFrameCategory.POSTER,
            description = "Authentic 35mm perforated celluloid strip with RetroGrade Film Series edge markings.",
            defaultBorderColorArgb = 0xFF141211.toInt(),
            defaultStrokeColorArgb = 0xFF2E2925.toInt(),
            defaultInkColorArgb = 0xFFE6A95C.toInt(),
            sideBorderScale = 1.56f,
            topBorderScale = 1.44f,
            bottomBorderScale = 1.18f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.22f,
            textureStyle = FrameTextureStyle.FILM_NEGATIVE,
            decorationStyle = FrameDecorationStyle.POSTER_FILM_STRIP,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.DARKROOM_BLACK,
            hasBuiltInBrandMark = true
        ),
        PrintFrameDefinition(
            id = POSTER_POLAROID_STACK_ID,
            name = "Polaroid Stack",
            shortName = "Stack",
            category = PrintFrameCategory.POSTER,
            description = "Layered vintage Polaroid stack with angled backing prints, soft shadows & Memories script.",
            defaultBorderColorArgb = 0xFFEDE4D4.toInt(),
            defaultStrokeColorArgb = 0xFFD4C6B0.toInt(),
            defaultInkColorArgb = 0xFF332B23.toInt(),
            sideBorderScale = 1.44f,
            topBorderScale = 1.42f,
            bottomBorderScale = 1.46f,
            defaultCornerRadiusFraction = 0.006f,
            defaultTextureIntensity = 0.28f,
            textureStyle = FrameTextureStyle.VINTAGE_PAPER,
            decorationStyle = FrameDecorationStyle.POSTER_POLAROID_STACK,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM
        ),
        PrintFrameDefinition(
            id = POSTER_POSTCARD_ID,
            name = "Postcard",
            shortName = "Postcard",
            category = PrintFrameCategory.POSTER,
            description = "Vintage airmail travel postcard with editable destination & customizable postage stamp.",
            defaultBorderColorArgb = 0xFFF6EEDB.toInt(),
            defaultStrokeColorArgb = 0xFFD5C4A6.toInt(),
            defaultInkColorArgb = 0xFF3A2F24.toInt(),
            sideBorderScale = 1.10f,
            topBorderScale = 1.24f,
            bottomBorderScale = 1.56f,
            defaultCornerRadiusFraction = 0.008f,
            defaultTextureIntensity = 0.36f,
            textureStyle = FrameTextureStyle.OLD_POSTCARD,
            decorationStyle = FrameDecorationStyle.POSTER_POSTCARD,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM,
            editableTextSlots = listOf(
                FrameEditableTextSlot(
                    id = POSTCARD_GREETING_PLACE_KEY,
                    label = "Postcard Destination",
                    defaultText = "Italy",
                    placeholder = "Italy",
                    prefix = "Greetings from ",
                    maxLength = 28,
                    uppercaseByDefault = false
                ),
                FrameEditableTextSlot(
                    id = POSTCARD_STAMP_COUNTRY_KEY,
                    label = "Postal Stamp Text",
                    defaultText = "ITALY",
                    placeholder = "ITALY",
                    prefix = "",
                    maxLength = 18,
                    uppercaseByDefault = true
                )
            )
        ),
        PrintFrameDefinition(
            id = POSTER_ART_PRINT_ID,
            name = "Art Print",
            shortName = "Art Print",
            category = PrintFrameCategory.POSTER,
            description = "Fine-art archival matted gallery poster with editable editorial serif headline.",
            defaultBorderColorArgb = 0xFFF7F2E7.toInt(),
            defaultStrokeColorArgb = 0xFFDED4C2.toInt(),
            defaultInkColorArgb = 0xFF221E1A.toInt(),
            sideBorderScale = 1.46f,
            topBorderScale = 1.42f,
            bottomBorderScale = 1.66f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.24f,
            textureStyle = FrameTextureStyle.ARCHIVAL_COTTON,
            decorationStyle = FrameDecorationStyle.POSTER_ART_PRINT,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            editableTextSlots = listOf(
                FrameEditableTextSlot(
                    id = ART_PRINT_TITLE_KEY,
                    label = "Art Print Title",
                    defaultText = "ITALIAN SUMMER",
                    placeholder = "ITALIAN SUMMER",
                    prefix = "",
                    maxLength = 34,
                    uppercaseByDefault = false
                )
            ),
            hasBuiltInBrandMark = true
        ),
        PrintFrameDefinition(
            id = POSTER_FILM_POSTER_ID,
            name = "Film Poster",
            shortName = "Film Poster",
            category = PrintFrameCategory.POSTER,
            description = "Matte-black cinematic poster with analog left-edge light leak, handwritten Memories & RetroGrade signature.",
            defaultBorderColorArgb = 0xFF0E0E0B.toInt(),
            defaultStrokeColorArgb = 0xFF171612.toInt(),
            defaultInkColorArgb = 0xFFF5F3EE.toInt(),
            sideBorderScale = 2.40f,
            topBorderScale = 1.98f,
            bottomBorderScale = 2.86f,
            defaultCornerRadiusFraction = 0.022f,
            defaultTextureIntensity = 0.14f,
            textureStyle = FrameTextureStyle.MATTE_DARKROOM,
            decorationStyle = FrameDecorationStyle.POSTER_FILM_POSTER,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.DARKROOM_BLACK,
            hasBuiltInBrandMark = false,
            usesCustomPosterSignature = true
        ),
        PrintFrameDefinition(
            id = POSTER_SCRAPBOOK_ID,
            name = "Scrapbook",
            shortName = "Scrapbook",
            category = PrintFrameCategory.POSTER,
            description = "Tactile Travel Diary journal page with translucent corner masking tape & aged paper.",
            defaultBorderColorArgb = 0xFFEDE0C8.toInt(),
            defaultStrokeColorArgb = 0xFFD0BE9D.toInt(),
            defaultInkColorArgb = 0xFF3E3124.toInt(),
            sideBorderScale = 1.32f,
            topBorderScale = 1.44f,
            bottomBorderScale = 1.44f,
            defaultCornerRadiusFraction = 0.006f,
            defaultTextureIntensity = 0.44f,
            textureStyle = FrameTextureStyle.KRAFT_SCRAPBOOK,
            decorationStyle = FrameDecorationStyle.POSTER_SCRAPBOOK,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.VINTAGE_CREAM
        ),
        PrintFrameDefinition(
            id = POSTER_VINTAGE_CINEMA_ID,
            name = "Vintage Cinema",
            shortName = "Cinema",
            category = PrintFrameCategory.POSTER,
            description = "Mid-century darkroom marquee poster accented with antique gold art-deco rules.",
            defaultBorderColorArgb = 0xFF171412.toInt(),
            defaultStrokeColorArgb = 0xFF3A3126.toInt(),
            defaultInkColorArgb = 0xFFDAB46B.toInt(),
            sideBorderScale = 1.14f,
            topBorderScale = 1.56f,
            bottomBorderScale = 1.48f,
            defaultCornerRadiusFraction = 0.0f,
            defaultTextureIntensity = 0.24f,
            textureStyle = FrameTextureStyle.MATTE_DARKROOM,
            decorationStyle = FrameDecorationStyle.POSTER_VINTAGE_CINEMA,
            supportsMemoryArea = false,
            defaultShowMemoryArea = false,
            legacyFrameStyle = PolaroidFrameStyle.DARKROOM_BLACK,
            hasBuiltInBrandMark = true
        )
    )

    val builtInFrames: List<PrintFrameDefinition> =
        listOf(originalWhite) + vintageHeritageFrames + modernMinimalistFrames + posterFrames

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
