package com.example.data.model

import androidx.compose.ui.graphics.Color

/**
 * Vintage Polaroid paper and frame styles available completely free offline.
 */
enum class PolaroidFrameStyle(
    val displayName: String,
    val paperColorArgb: Int,
    val inkColorArgb: Int,
    val borderStrokeArgb: Int,
    val hasPaperGrain: Boolean = false
) {
    CLASSIC_WHITE(
        displayName = "Classic Ivory",
        paperColorArgb = 0xFFFCFBF8.toInt(),
        inkColorArgb = 0xFF2B2622.toInt(),
        borderStrokeArgb = 0xFFE8E2D8.toInt()
    ),
    VINTAGE_CREAM(
        displayName = "Warm Cream",
        paperColorArgb = 0xFFF4EBD9.toInt(),
        inkColorArgb = 0xFF3A3128.toInt(),
        borderStrokeArgb = 0xFFE0D3BC.toInt(),
        hasPaperGrain = true
    ),
    DARKROOM_BLACK(
        displayName = "Darkroom Matte",
        paperColorArgb = 0xFF1F1C1A.toInt(),
        inkColorArgb = 0xFFF4EFE7.toInt(),
        borderStrokeArgb = 0xFF35302C.toInt()
    ),
    SAGE_PASTEL(
        displayName = "Botanical Sage",
        paperColorArgb = 0xFFDCE4DB.toInt(),
        inkColorArgb = 0xFF283329.toInt(),
        borderStrokeArgb = 0xFFC6D3C5.toInt()
    ),
    TERRACOTTA_BLUSH(
        displayName = "Rose Clay",
        paperColorArgb = 0xFFF2DFD5.toInt(),
        inkColorArgb = 0xFF422A22.toInt(),
        borderStrokeArgb = 0xFFE3C8BA.toInt()
    ),
    BUTTER_GOLD(
        displayName = "Sunlit Butter",
        paperColorArgb = 0xFFF6E9CA.toInt(),
        inkColorArgb = 0xFF3E331E.toInt(),
        borderStrokeArgb = 0xFFE6D4AB.toInt()
    ),
    LAVENDER_MIST(
        displayName = "Dusty Lilac",
        paperColorArgb = 0xFFE6E0EE.toInt(),
        inkColorArgb = 0xFF2F293A.toInt(),
        borderStrokeArgb = 0xFFD4CBE0.toInt()
    ),
    SKY_PAPER(
        displayName = "Faded Denim",
        paperColorArgb = 0xFFDCE5EC.toInt(),
        inkColorArgb = 0xFF23303B.toInt(),
        borderStrokeArgb = 0xFFC5D2DC.toInt()
    );

    val paperComposeColor: Color get() = Color(paperColorArgb)
    val inkComposeColor: Color get() = Color(inkColorArgb)
    val strokeComposeColor: Color get() = Color(borderStrokeArgb)

    companion object {
        fun fromName(name: String?): PolaroidFrameStyle =
            entries.firstOrNull { it.name == name } ?: CLASSIC_WHITE
    }
}
