package com.example.data.model

/**
 * Supported instant film and standard photograph formats.
 * Users can select any format before shooting or switch formats inside the editor.
 */
enum class PhotoFormat(
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val imageAspectRatio: Float, // width / height of the inner photo window
    val topBorderFraction: Float,
    val sideBorderFraction: Float,
    val bottomBorderFraction: Float,
    val supportsCaption: Boolean,
    val isStrip: Boolean = false
) {
    CLASSIC_POLAROID(
        displayName = "Classic Polaroid",
        shortLabel = "Classic",
        description = "Iconic instant film with deep signature chin",
        imageAspectRatio = 1f,
        topBorderFraction = 0.08f,
        sideBorderFraction = 0.075f,
        bottomBorderFraction = 0.28f,
        supportsCaption = true
    ),
    MINI_POLAROID(
        displayName = "Mini Polaroid",
        shortLabel = "Mini",
        description = "Pocket portrait instant film",
        imageAspectRatio = 0.74f,
        topBorderFraction = 0.07f,
        sideBorderFraction = 0.075f,
        bottomBorderFraction = 0.22f,
        supportsCaption = true
    ),
    SQUARE_INSTANT(
        displayName = "Square Instant",
        shortLabel = "Square",
        description = "Balanced 1:1 instant square frame",
        imageAspectRatio = 1f,
        topBorderFraction = 0.06f,
        sideBorderFraction = 0.06f,
        bottomBorderFraction = 0.18f,
        supportsCaption = true
    ),
    VERTICAL_STRIP(
        displayName = "Vertical Photo Strip",
        shortLabel = "Strip",
        description = "Tall photobooth triptych print",
        imageAspectRatio = 1.25f, // each of the 3 frames is 5:4
        topBorderFraction = 0.045f,
        sideBorderFraction = 0.075f,
        bottomBorderFraction = 0.11f,
        supportsCaption = true,
        isStrip = true
    ),
    STANDARD_PHOTO(
        displayName = "Standard Photograph",
        shortLabel = "Standard",
        description = "Borderless film photography with selectable aspect ratios",
        imageAspectRatio = 0.75f,
        topBorderFraction = 0f,
        sideBorderFraction = 0f,
        bottomBorderFraction = 0f,
        supportsCaption = false
    );

    /** Dedicated independent frame configuration governing viewfinder, crop, print, and animation behavior. */
    val frameConfig: FrameConfiguration
        get() = FrameConfigurationRegistry.forFormat(this)

    companion object {
        val DEFAULT: PhotoFormat = SQUARE_INSTANT

        /**
         * Resolves a persisted format name safely, preserving all five independent formats
         * and defaulting to [SQUARE_INSTANT] when unset or unrecognized.
         */
        fun fromName(name: String?): PhotoFormat = when {
            name.isNullOrBlank() -> SQUARE_INSTANT
            else -> entries.firstOrNull { it.name == name } ?: SQUARE_INSTANT
        }
    }
}
