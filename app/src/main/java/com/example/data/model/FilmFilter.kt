package com.example.data.model

import android.graphics.ColorMatrix

/**
 * Offline analog film color matrices covering vintage film, retro colors,
 * black & white, warm tones, and faded film effects.
 */
enum class FilmFilter(
    val displayName: String,
    val shortName: String,
    val category: String
) {
    ORIGINAL("Original", "Natural", "Base"),
    POLAROID_600("Polaroid 600", "P-600", "Vintage"),
    KODACHROME_64("Kodachrome", "Koda 64", "Vintage"),
    PORTRA_WARM("Warm Portra", "Warm", "Warm"),
    FADED_FILM("Faded 1978", "Faded", "Faded"),
    RETRO_CHROME("Retro Pop", "Retro", "Retro"),
    FUJI_MINT("Mint 400", "Mint", "Retro"),
    NOIR_BW("Silver B&W", "Noir B&W", "B&W"),
    SOFT_MONO("Cream Mono", "Soft B&W", "B&W"),
    SEPIA_HEIRLOOM("Heirloom", "Sepia", "Warm"),
    GOLDEN_HOUR("Golden Hour", "Golden", "Warm"),
    CINEMATIC("Cinematic", "Cinema", "Cinema"),
    PASTEL_HAZE("Pastel Haze", "Haze", "Faded");

    /**
     * Returns an Android ColorMatrix implementing this analog film stock completely offline.
     */
    fun toColorMatrix(): ColorMatrix = when (this) {
        ORIGINAL -> ColorMatrix()

        POLAROID_600 -> ColorMatrix(
            floatArrayOf(
                1.08f, 0.04f, -0.02f, 0f, 8f,
                0.02f, 1.04f, 0.02f, 0f, 10f,
                -0.02f, 0.05f, 0.90f, 0f, 14f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        KODACHROME_64 -> ColorMatrix(
            floatArrayOf(
                1.18f, 0.05f, -0.05f, 0f, 4f,
                0.02f, 1.06f, -0.02f, 0f, 2f,
                -0.04f, 0.02f, 0.88f, 0f, -6f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        PORTRA_WARM -> ColorMatrix(
            floatArrayOf(
                1.12f, 0.06f, 0.00f, 0f, 10f,
                0.03f, 1.03f, 0.00f, 0f, 6f,
                0.00f, 0.02f, 0.88f, 0f, 2f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        FADED_FILM -> ColorMatrix(
            floatArrayOf(
                0.86f, 0.06f, 0.04f, 0f, 24f,
                0.03f, 0.88f, 0.04f, 0f, 22f,
                0.04f, 0.06f, 0.82f, 0f, 26f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        RETRO_CHROME -> ColorMatrix(
            floatArrayOf(
                1.15f, -0.05f, 0.06f, 0f, 6f,
                0.04f, 1.10f, -0.04f, 0f, 4f,
                -0.02f, 0.08f, 0.96f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        FUJI_MINT -> ColorMatrix(
            floatArrayOf(
                0.96f, 0.03f, 0.02f, 0f, 4f,
                0.02f, 1.08f, 0.05f, 0f, 10f,
                0.00f, 0.06f, 1.04f, 0f, 8f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        NOIR_BW -> ColorMatrix(
            floatArrayOf(
                0.35f, 0.65f, 0.14f, 0f, -14f,
                0.35f, 0.65f, 0.14f, 0f, -14f,
                0.35f, 0.65f, 0.14f, 0f, -14f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        SOFT_MONO -> ColorMatrix(
            floatArrayOf(
                0.30f, 0.56f, 0.12f, 0f, 14f,
                0.29f, 0.55f, 0.12f, 0f, 11f,
                0.27f, 0.52f, 0.11f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        SEPIA_HEIRLOOM -> ColorMatrix(
            floatArrayOf(
                0.42f, 0.72f, 0.18f, 0f, 8f,
                0.36f, 0.64f, 0.16f, 0f, 2f,
                0.26f, 0.48f, 0.13f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        GOLDEN_HOUR -> ColorMatrix(
            floatArrayOf(
                1.22f, 0.08f, -0.04f, 0f, 14f,
                0.05f, 1.04f, -0.02f, 0f, 6f,
                -0.04f, 0.00f, 0.78f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        CINEMATIC -> ColorMatrix(
            floatArrayOf(
                1.14f, 0.03f, -0.06f, 0f, -4f,
                -0.02f, 1.04f, 0.04f, 0f, 2f,
                -0.05f, 0.06f, 1.08f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        PASTEL_HAZE -> ColorMatrix(
            floatArrayOf(
                0.90f, 0.08f, 0.06f, 0f, 26f,
                0.06f, 0.89f, 0.08f, 0f, 24f,
                0.08f, 0.06f, 0.92f, 0f, 28f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    companion object {
        fun fromName(name: String?): FilmFilter =
            entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}
