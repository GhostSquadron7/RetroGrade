package com.example.preset

/**
 * Curated film preset categories & discovery collections for RetroGrade.
 */
enum class PresetCategory(
    val displayName: String,
    val shortName: String,
    val isSmartCollection: Boolean = false
) {
    ALL("All Presets", "All", isSmartCollection = true),
    FAVORITES("Favorites", "Favorites", isSmartCollection = true),
    RECENT("Recently Used", "Recent", isSmartCollection = true),
    PREMIUM("Premium Collection", "Premium", isSmartCollection = true),
    POLAROID("Polaroid", "Polaroid"),
    KODAK("Kodak", "Kodak"),
    FUJIFILM("Fujifilm", "Fujifilm"),
    INSTAX("Instax", "Instax"),
    FILM_35MM("35mm Film", "35mm"),
    VINTAGE("Vintage", "Vintage"),
    CINEMATIC("Cinematic", "Cinematic"),
    BLACK_AND_WHITE("Black & White", "B&W"),
    WARM_TONES("Warm Tones", "Warm"),
    COOL_TONES("Cool Tones", "Cool"),
    LIGHT_LEAKS("Light Leaks", "Light Leaks");

    companion object {
        val smartCollections: List<PresetCategory> = entries.filter { it.isSmartCollection }
        val filmCategories: List<PresetCategory> = entries.filterNot { it.isSmartCollection }
    }
}
