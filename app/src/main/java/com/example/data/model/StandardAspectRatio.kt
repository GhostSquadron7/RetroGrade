package com.example.data.model

/**
 * Selectable photographic aspect ratios exclusively for RetroGrade's [PhotoFormat.STANDARD_PHOTO] mode.
 *
 * Each option represents pure photographic framing & cropping — never digital zoom:
 * - [RATIO_3_4]: Traditional 3:4 portrait (or 4:3 landscape) film composition.
 * - [RATIO_9_16]: Full-screen 9:16 portrait (or 16:9 widescreen landscape) framing.
 * - [RATIO_2_3]: Classic 35mm 2:3 portrait (or 3:2 landscape) film proportions.
 * - [RATIO_1_1]: Borderless 1:1 square photography.
 * - [ORIGINAL]: Maximum available native camera sensor image area with no forced crop.
 */
enum class StandardAspectRatio(
    val label: String,
    val displayName: String,
    val description: String,
    val portraitRatio: Float?,
    val landscapeRatio: Float?,
    val tagSuffix: String
) {
    RATIO_3_4(
        label = "3:4",
        displayName = "3:4 Standard",
        description = "Traditional portrait photography",
        portraitRatio = 3f / 4f,
        landscapeRatio = 4f / 3f,
        tagSuffix = "3_4"
    ),
    RATIO_9_16(
        label = "9:16",
        displayName = "9:16 Full",
        description = "Full-screen portrait photography",
        portraitRatio = 9f / 16f,
        landscapeRatio = 16f / 9f,
        tagSuffix = "9_16"
    ),
    RATIO_2_3(
        label = "2:3",
        displayName = "2:3 35mm",
        description = "Traditional 35mm photographic composition",
        portraitRatio = 2f / 3f,
        landscapeRatio = 3f / 2f,
        tagSuffix = "2_3"
    ),
    RATIO_1_1(
        label = "1:1",
        displayName = "1:1 Square",
        description = "Borderless square photography",
        portraitRatio = 1f,
        landscapeRatio = 1f,
        tagSuffix = "1_1"
    ),
    ORIGINAL(
        label = "Original",
        displayName = "Original Sensor",
        description = "Maximum available native sensor image area",
        portraitRatio = null,
        landscapeRatio = null,
        tagSuffix = "original"
    );

    /**
     * Resolves the crop target aspect ratio (`width / height`) for still capture & export.
     * Returns `null` for [ORIGINAL] so the image processor preserves the full native sensor output
     * with zero forced cropping.
     */
    fun resolveCaptureCropAspectRatio(isLandscape: Boolean): Float? =
        if (isLandscape) landscapeRatio else portraitRatio

    /**
     * Resolves the live viewfinder aspect ratio (`width / height`).
     * For [ORIGINAL], adapts directly to the active physical camera sensor's native stream aspect
     * ratio (oriented for portrait or landscape) so live framing matches the uncropped capture area.
     */
    fun resolveViewfinderAspectRatio(
        isLandscape: Boolean,
        nativeSensorAspectRatio: Float? = null
    ): Float {
        val explicit = resolveCaptureCropAspectRatio(isLandscape)
        if (explicit != null) return explicit

        val sanitizedNative = nativeSensorAspectRatio
            ?.takeIf { it.isFinite() && it in 0.25f..4f }
            ?: DEFAULT_NATIVE_SENSOR_LONG_OVER_SHORT

        val longOverShort = if (sanitizedNative >= 1f) sanitizedNative else (1f / sanitizedNative)
        return if (isLandscape) longOverShort else (1f / longOverShort)
    }

    /**
     * Compact uppercase readout label reflecting portrait or landscape orientation where applicable.
     */
    fun readoutLabel(isLandscape: Boolean): String = when (this) {
        RATIO_3_4 -> if (isLandscape) "4:3" else "3:4"
        RATIO_9_16 -> if (isLandscape) "16:9" else "9:16"
        RATIO_2_3 -> if (isLandscape) "3:2" else "2:3"
        RATIO_1_1 -> "1:1"
        ORIGINAL -> "ORIG"
    }

    companion object {
        val DEFAULT: StandardAspectRatio = RATIO_3_4
        private const val DEFAULT_NATIVE_SENSOR_LONG_OVER_SHORT = 4f / 3f

        fun fromName(name: String?): StandardAspectRatio = when {
            name.isNullOrBlank() -> DEFAULT
            else -> entries.firstOrNull { it.name == name } ?: DEFAULT
        }
    }
}
