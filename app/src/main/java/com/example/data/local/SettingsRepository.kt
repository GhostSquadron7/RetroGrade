package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.camera.LensDisplayMode
import com.example.data.model.PhotoFormat
import com.example.performance.PerformanceProfileMode
import com.example.preset.PresetRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.snaporaDataStore: DataStore<Preferences> by preferencesDataStore(name = "snapora_settings")

data class UserSettings(
    val hasCompletedOnboarding: Boolean = false,
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val shakeToDevelopEnabled: Boolean = true,
    val autoSaveToDeviceGallery: Boolean = false,
    val showDateStamp: Boolean = true,
    val mirrorFrontCamera: Boolean = true,
    val defaultFormat: PhotoFormat = PhotoFormat.SQUARE_INSTANT,
    val performanceMode: PerformanceProfileMode = PerformanceProfileMode.AUTO,
    val cameraTestingModeEnabled: Boolean = false,
    val selectedTestCameraId: String? = null,
    val emulatorLensDemoEnabled: Boolean = true,
    val selectedCameraPresetId: String = PresetRegistry.defaultCameraPreset.id,
    val favoritePresetIds: Set<String> = emptySet(),
    val recentPresetIds: List<String> = emptyList(),
    val lensDisplayMode: LensDisplayMode = LensDisplayMode.MAGNIFICATION
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val SHAKE_TO_DEVELOP = booleanPreferencesKey("shake_to_develop")
        val AUTO_SAVE_GALLERY = booleanPreferencesKey("auto_save_gallery")
        val SHOW_DATE_STAMP = booleanPreferencesKey("show_date_stamp")
        val MIRROR_FRONT_CAMERA = booleanPreferencesKey("mirror_front_camera")
        val DEFAULT_FORMAT = stringPreferencesKey("default_format")
        val LEGACY_DARK_THEME = booleanPreferencesKey("dark_theme")
        val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
        val CAMERA_TESTING_MODE = booleanPreferencesKey("camera_testing_mode")
        val SELECTED_TEST_CAMERA_ID = stringPreferencesKey("selected_test_camera_id")
        val EMULATOR_LENS_DEMO = booleanPreferencesKey("emulator_lens_demo_enabled")
        val SELECTED_CAMERA_PRESET_ID = stringPreferencesKey("selected_camera_preset_id")
        val FAVORITE_PRESET_IDS = stringSetPreferencesKey("favorite_preset_ids")
        val RECENT_PRESET_IDS = stringPreferencesKey("recent_preset_ids")
        val LENS_DISPLAY_MODE = stringPreferencesKey("lens_display_mode")
    }

    val settingsFlow: Flow<UserSettings> = context.snaporaDataStore.data
        .catch { e ->
            if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw e
        }
        .map { prefs ->
            val recentsRaw = prefs[Keys.RECENT_PRESET_IDS].orEmpty()
            val recents = if (recentsRaw.isBlank()) emptyList()
            else recentsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val lensMode = runCatching {
                LensDisplayMode.valueOf(prefs[Keys.LENS_DISPLAY_MODE] ?: LensDisplayMode.MAGNIFICATION.name)
            }.getOrDefault(LensDisplayMode.MAGNIFICATION)

            UserSettings(
                hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false,
                soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
                hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
                shakeToDevelopEnabled = prefs[Keys.SHAKE_TO_DEVELOP] ?: true,
                autoSaveToDeviceGallery = prefs[Keys.AUTO_SAVE_GALLERY] ?: false,
                showDateStamp = prefs[Keys.SHOW_DATE_STAMP] ?: true,
                mirrorFrontCamera = prefs[Keys.MIRROR_FRONT_CAMERA] ?: true,
                defaultFormat = PhotoFormat.fromName(prefs[Keys.DEFAULT_FORMAT]),
                performanceMode = PerformanceProfileMode.fromName(prefs[Keys.PERFORMANCE_MODE]),
                cameraTestingModeEnabled = prefs[Keys.CAMERA_TESTING_MODE] ?: false,
                selectedTestCameraId = prefs[Keys.SELECTED_TEST_CAMERA_ID]?.takeIf { it.isNotBlank() },
                emulatorLensDemoEnabled = prefs[Keys.EMULATOR_LENS_DEMO] ?: true,
                selectedCameraPresetId = prefs[Keys.SELECTED_CAMERA_PRESET_ID]
                    ?.takeIf { it.isNotBlank() }
                    ?: PresetRegistry.defaultCameraPreset.id,
                favoritePresetIds = prefs[Keys.FAVORITE_PRESET_IDS] ?: emptySet(),
                recentPresetIds = recents,
                lensDisplayMode = lensMode
            )
        }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.snaporaDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun setSoundEnabled(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.SOUND_ENABLED] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setShakeToDevelopEnabled(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.SHAKE_TO_DEVELOP] = enabled }
    }

    suspend fun setAutoSaveToDeviceGallery(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.AUTO_SAVE_GALLERY] = enabled }
    }

    suspend fun setShowDateStamp(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.SHOW_DATE_STAMP] = enabled }
    }

    suspend fun setMirrorFrontCamera(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.MIRROR_FRONT_CAMERA] = enabled }
    }

    suspend fun setDefaultFormat(format: PhotoFormat) {
        context.snaporaDataStore.edit { it[Keys.DEFAULT_FORMAT] = format.name }
    }

    /**
     * Migrates legacy persisted preferences safely:
     * - Replaces deprecated CLASSIC_POLAROID default format with SQUARE_INSTANT.
     * - Clears any previously saved dark-mode preference since RetroGrade enforces permanent Light Mode.
     */
    suspend fun migrateLegacyPreferencesIfNeeded() {
        val currentPrefs = context.snaporaDataStore.data
            .catch { e -> if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e }
            .firstOrNull()
            ?: return
        val needsFormatMigration = currentPrefs[Keys.DEFAULT_FORMAT] == "CLASSIC_POLAROID"
        val hasLegacyDarkTheme = currentPrefs.contains(Keys.LEGACY_DARK_THEME)
        if (needsFormatMigration || hasLegacyDarkTheme) {
            context.snaporaDataStore.edit { prefs ->
                if (prefs[Keys.DEFAULT_FORMAT] == "CLASSIC_POLAROID") {
                    prefs[Keys.DEFAULT_FORMAT] = PhotoFormat.SQUARE_INSTANT.name
                }
                if (prefs.contains(Keys.LEGACY_DARK_THEME)) {
                    prefs.remove(Keys.LEGACY_DARK_THEME)
                }
            }
        }
    }

    suspend fun migrateLegacyDefaultFormatIfNeeded() {
        migrateLegacyPreferencesIfNeeded()
    }

    suspend fun setPerformanceMode(mode: PerformanceProfileMode) {
        context.snaporaDataStore.edit { it[Keys.PERFORMANCE_MODE] = mode.name }
    }

    suspend fun setCameraTestingModeEnabled(enabled: Boolean) {
        context.snaporaDataStore.edit {
            it[Keys.CAMERA_TESTING_MODE] = enabled
            if (!enabled) {
                it.remove(Keys.SELECTED_TEST_CAMERA_ID)
            }
        }
    }

    suspend fun setSelectedTestCameraId(cameraId: String?) {
        context.snaporaDataStore.edit {
            if (cameraId.isNullOrBlank()) {
                it.remove(Keys.SELECTED_TEST_CAMERA_ID)
            } else {
                it[Keys.SELECTED_TEST_CAMERA_ID] = cameraId
            }
        }
    }

    suspend fun setEmulatorLensDemoEnabled(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.EMULATOR_LENS_DEMO] = enabled }
    }

    suspend fun setSelectedCameraPresetId(presetId: String) {
        context.snaporaDataStore.edit { prefs ->
            prefs[Keys.SELECTED_CAMERA_PRESET_ID] = presetId
            val currentRecents = prefs[Keys.RECENT_PRESET_IDS]
                .orEmpty()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != presetId }
            val updated = (listOf(presetId) + currentRecents).take(12)
            prefs[Keys.RECENT_PRESET_IDS] = updated.joinToString(",")
        }
    }

    suspend fun recordRecentPreset(presetId: String) {
        context.snaporaDataStore.edit { prefs ->
            val currentRecents = prefs[Keys.RECENT_PRESET_IDS]
                .orEmpty()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != presetId }
            val updated = (listOf(presetId) + currentRecents).take(12)
            prefs[Keys.RECENT_PRESET_IDS] = updated.joinToString(",")
        }
    }

    suspend fun toggleFavoritePreset(presetId: String) {
        context.snaporaDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_PRESET_IDS] ?: emptySet()
            prefs[Keys.FAVORITE_PRESET_IDS] = if (presetId in current) {
                current - presetId
            } else {
                current + presetId
            }
        }
    }

    suspend fun setLensDisplayMode(mode: LensDisplayMode) {
        context.snaporaDataStore.edit { it[Keys.LENS_DISPLAY_MODE] = mode.name }
    }
}
