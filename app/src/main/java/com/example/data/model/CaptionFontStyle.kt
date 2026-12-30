package com.example.data.model

import androidx.annotation.FontRes
import androidx.compose.runtime.Immutable
import com.example.R

/**
 * Selectable vintage handwritten typography styles exclusively for the Polaroid Border Caption.
 *
 * Stable persisted identifiers:
 * - `"classic"`   -> Default Caveat handwritten style (unchanged from v1.0–v1.3.3)
 * - `"antique"`   -> Pinyon Script (official Google Fonts SIL OFL 1.1)
 * - `"signature"` -> Mrs Saint Delafield (official Google Fonts SIL OFL 1.1)
 *
 * Older saved photographs without a persisted font identifier automatically resolve to [CLASSIC].
 */
@Immutable
enum class CaptionFontStyle(
    val id: String,
    val displayName: String,
    val fontFamilyDisplayName: String,
    @param:FontRes val fontResId: Int,
    /** Optical text-size multiplier relative to Classic's base caption size so x-heights appear balanced. */
    val opticalScaleFactor: Float,
    /** Maximum height fraction of the caption box allowed for inked glyph bounds (prevents clipping ascenders/descenders). */
    val maxHeightOccupancyRatio: Float,
    /** Maximum width fraction of the Polaroid chin reserved for captions (gives calligraphic swashes safe horizontal margin). */
    val horizontalFitRatio: Float,
    /** Minimum allowed text size in px during auto-fit shrinking. */
    val minTextSizePx: Float,
    /** Maximum allowed text size in px before auto-fit shrinking. */
    val maxTextSizePx: Float,
    /** Visually balanced sample size (sp) for the compact "Aa" selector preview. */
    val selectorPreviewSp: Float
) {
    CLASSIC(
        id = "classic",
        displayName = "Classic",
        fontFamilyDisplayName = "Caveat",
        fontResId = R.font.caveat,
        opticalScaleFactor = 1.00f,
        maxHeightOccupancyRatio = 0.84f,
        horizontalFitRatio = 0.90f,
        minTextSizePx = 12f,
        maxTextSizePx = 108f,
        selectorPreviewSp = 17f
    ),
    ANTIQUE(
        id = "antique",
        displayName = "Antique",
        fontFamilyDisplayName = "Pinyon Script",
        fontResId = R.font.pinyon_script,
        opticalScaleFactor = 1.14f,
        maxHeightOccupancyRatio = 0.78f,
        horizontalFitRatio = 0.86f,
        minTextSizePx = 12f,
        maxTextSizePx = 120f,
        selectorPreviewSp = 19f
    ),
    SIGNATURE(
        id = "signature",
        displayName = "Signature",
        fontFamilyDisplayName = "Mrs Saint Delafield",
        fontResId = R.font.mrs_saint_delafield,
        opticalScaleFactor = 1.36f,
        maxHeightOccupancyRatio = 0.84f,
        horizontalFitRatio = 0.84f,
        minTextSizePx = 14f,
        maxTextSizePx = 138f,
        selectorPreviewSp = 22f
    );

    companion object {
        val DEFAULT: CaptionFontStyle = CLASSIC

        fun fromId(rawId: String?): CaptionFontStyle {
            if (rawId.isNullOrBlank()) return CLASSIC
            val normalized = rawId.trim().lowercase()
            return entries.firstOrNull { it.id == normalized } ?: CLASSIC
        }
    }
}
