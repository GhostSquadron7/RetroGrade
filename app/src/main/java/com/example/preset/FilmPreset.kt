package com.example.preset

import androidx.compose.runtime.Immutable
import com.example.data.model.FilmFilter

/**
 * Immutable definition of an analog camera/film preset in RetroGrade.
 * Designed for modular scalability so new preset packs can be registered dynamically.
 */
@Immutable
data class FilmPreset(
    val id: String,
    val name: String,
    val shortName: String,
    val collection: String,
    val primaryCategory: PresetCategory,
    val categories: Set<PresetCategory>,
    val description: String,
    val grading: ColorGradingParams,
    val swatchColors: List<Long>,
    val isPremium: Boolean = false,
    val legacyFilter: FilmFilter = FilmFilter.ORIGINAL
) {
    val isNatural: Boolean get() = id == NATURAL_ID

    fun matchesCategory(
        category: PresetCategory,
        favoriteIds: Set<String>,
        recentIds: List<String>
    ): Boolean = when (category) {
        PresetCategory.ALL -> true
        PresetCategory.FAVORITES -> id in favoriteIds
        PresetCategory.RECENT -> id in recentIds
        PresetCategory.PREMIUM -> isPremium
        else -> category == primaryCategory || category in categories
    }

    fun matchesQuery(query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return name.lowercase().contains(q) ||
            shortName.lowercase().contains(q) ||
            collection.lowercase().contains(q) ||
            description.lowercase().contains(q) ||
            primaryCategory.displayName.lowercase().contains(q) ||
            categories.any { it.displayName.lowercase().contains(q) }
    }

    companion object {
        const val NATURAL_ID = "natural"
    }
}

/**
 * Modular preset pack container allowing new collections (built-in or XMP-imported)
 * to be registered into [PresetRegistry] without modifying core camera or editor code.
 */
@Immutable
data class PresetPack(
    val packId: String,
    val title: String,
    val presets: List<FilmPreset>
)
