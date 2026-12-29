package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.camera.CameraZoomMode
import com.example.camera.LensDisplayMode
import com.example.camera.VolumeButtonAction
import com.example.data.model.PhotoFormat
import com.example.data.model.StandardAspectRatio
import com.example.data.model.StripCaptureMode
import com.example.frame.SignaturePosition
import com.example.frame.SignatureSize
import com.example.frame.SignatureWatermarkConfig
import com.example.performance.PerformanceProfileMode
import com.example.preset.FilmPreset
import com.example.preset.PresetRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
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
    val standardAspectRatio: StandardAspectRatio = StandardAspectRatio.DEFAULT,
    val stripCaptureMode: StripCaptureMode = StripCaptureMode.SINGLE_SHOT,
    val unfinishedTripleShotJson: String = "",
    val performanceMode: PerformanceProfileMode = PerformanceProfileMode.AUTO,
    val cameraTestingModeEnabled: Boolean = false,
    val selectedTestCameraId: String? = null,
    val emulatorLensDemoEnabled: Boolean = true,
    val selectedCameraPresetId: String = PresetRegistry.defaultCameraPreset.id,
    val favoritePresetIds: Set<String> = emptySet(),
    val recentPresetIds: List<String> = emptyList(),
    val lensDisplayMode: LensDisplayMode = LensDisplayMode.MAGNIFICATION,
    val zoomMode: CameraZoomMode = CameraZoomMode.SMART_HYBRID,
    val volumeButtonAction: VolumeButtonAction = VolumeButtonAction.SHUTTER_BOTH,
    val signatureWatermarkPreference: SignatureWatermarkConfig = SignatureWatermarkConfig.DEFAULT,
    val autoCheckUpdatesEnabled: Boolean = false,
    val lastUpdateCheckTimestampMs: Long = 0L,
    val lastUpdateCheckEtag: String = "",
    val cachedReleaseJson: String = "",
    val lastObservedVersionCode: Long = 0L,
    val incompatibleReleaseKey: String = ""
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
        val STANDARD_ASPECT_RATIO = stringPreferencesKey("standard_aspect_ratio")
        val STRIP_CAPTURE_MODE = stringPreferencesKey("strip_capture_mode")
        val UNFINISHED_TRIPLE_SHOT_JSON = stringPreferencesKey("unfinished_triple_shot_json")
        val LEGACY_DARK_THEME = booleanPreferencesKey("dark_theme")
        val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
        val CAMERA_TESTING_MODE = booleanPreferencesKey("camera_testing_mode")
        val SELECTED_TEST_CAMERA_ID = stringPreferencesKey("selected_test_camera_id")
        val EMULATOR_LENS_DEMO = booleanPreferencesKey("emulator_lens_demo_enabled")
        val SELECTED_CAMERA_PRESET_ID = stringPreferencesKey("selected_camera_preset_id")
        val FAVORITE_PRESET_IDS = stringSetPreferencesKey("favorite_preset_ids")
        val RECENT_PRESET_IDS = stringPreferencesKey("recent_preset_ids")
        val LENS_DISPLAY_MODE = stringPreferencesKey("lens_display_mode")
        val ZOOM_MODE = stringPreferencesKey("camera_zoom_mode")
        val VOLUME_BUTTON_ACTION = stringPreferencesKey("volume_button_action")
        val SIGNATURE_ENABLED = booleanPreferencesKey("signature_watermark_enabled")
        val SIGNATURE_POSITION = stringPreferencesKey("signature_watermark_position")
        val SIGNATURE_SIZE = stringPreferencesKey("signature_watermark_size")
        val SIGNATURE_OPACITY = floatPreferencesKey("signature_watermark_opacity")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates_enabled")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val LAST_UPDATE_ETAG = stringPreferencesKey("last_update_check_etag")
        val CACHED_RELEASE_JSON = stringPreferencesKey("cached_github_release_json")
        val LAST_OBSERVED_VERSION_CODE = longPreferencesKey("last_observed_version_code")
        val INCOMPATIBLE_RELEASE_KEY = stringPreferencesKey("incompatible_update_release_key")
    }

    val settingsFlow: Flow<UserSettings> = context.snaporaDataStore.data
        .catch { e ->
            if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw e
        }
        .map { prefs ->
            val recentsRaw = prefs[Keys.RECENT_PRESET_IDS].orEmpty()
            val recents = if (recentsRaw.isBlank()) emptyList()
            else recentsRaw.split(",")
                .map { it.trim() }
                .filter { PresetRegistry.isActivePresetId(it) }
            val lensMode = runCatching {
                LensDisplayMode.valueOf(prefs[Keys.LENS_DISPLAY_MODE] ?: LensDisplayMode.MAGNIFICATION.name)
            }.getOrDefault(LensDisplayMode.MAGNIFICATION)

            val storedPresetId = prefs[Keys.SELECTED_CAMERA_PRESET_ID]?.takeIf { it.isNotBlank() }
            val resolvedCameraPresetId = when {
                storedPresetId == null -> PresetRegistry.defaultCameraPreset.id
                PresetRegistry.isActivePresetId(storedPresetId) -> storedPresetId
                else -> FilmPreset.NATURAL_ID
            }
            val activeFavorites = (prefs[Keys.FAVORITE_PRESET_IDS] ?: emptySet())
                .filterTo(LinkedHashSet()) { PresetRegistry.isActivePresetId(it) }

            UserSettings(
                hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false,
                soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
                hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
                shakeToDevelopEnabled = prefs[Keys.SHAKE_TO_DEVELOP] ?: true,
                autoSaveToDeviceGallery = prefs[Keys.AUTO_SAVE_GALLERY] ?: false,
                showDateStamp = prefs[Keys.SHOW_DATE_STAMP] ?: true,
                mirrorFrontCamera = prefs[Keys.MIRROR_FRONT_CAMERA] ?: true,
                defaultFormat = PhotoFormat.fromName(prefs[Keys.DEFAULT_FORMAT]),
                standardAspectRatio = StandardAspectRatio.fromName(prefs[Keys.STANDARD_ASPECT_RATIO]),
                stripCaptureMode = StripCaptureMode.fromName(prefs[Keys.STRIP_CAPTURE_MODE]),
                unfinishedTripleShotJson = prefs[Keys.UNFINISHED_TRIPLE_SHOT_JSON].orEmpty(),
                performanceMode = PerformanceProfileMode.fromName(prefs[Keys.PERFORMANCE_MODE]),
                cameraTestingModeEnabled = prefs[Keys.CAMERA_TESTING_MODE] ?: false,
                selectedTestCameraId = prefs[Keys.SELECTED_TEST_CAMERA_ID]?.takeIf { it.isNotBlank() },
                emulatorLensDemoEnabled = prefs[Keys.EMULATOR_LENS_DEMO] ?: true,
                selectedCameraPresetId = resolvedCameraPresetId,
                favoritePresetIds = activeFavorites,
                recentPresetIds = recents,
                lensDisplayMode = lensMode,
                zoomMode = CameraZoomMode.fromName(prefs[Keys.ZOOM_MODE]),
                volumeButtonAction = VolumeButtonAction.fromName(prefs[Keys.VOLUME_BUTTON_ACTION]),
                signatureWatermarkPreference = SignatureWatermarkConfig(
                    enabled = prefs[Keys.SIGNATURE_ENABLED] ?: false,
                    position = SignaturePosition.fromName(prefs[Keys.SIGNATURE_POSITION]),
                    size = SignatureSize.fromName(prefs[Keys.SIGNATURE_SIZE]),
                    opacity = (prefs[Keys.SIGNATURE_OPACITY] ?: SignatureWatermarkConfig.DEFAULT_OPACITY)
                        .coerceIn(SignatureWatermarkConfig.MIN_OPACITY, SignatureWatermarkConfig.MAX_OPACITY)
                ),
                autoCheckUpdatesEnabled = prefs[Keys.AUTO_CHECK_UPDATES] ?: false,
                lastUpdateCheckTimestampMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
                lastUpdateCheckEtag = prefs[Keys.LAST_UPDATE_ETAG].orEmpty(),
                cachedReleaseJson = prefs[Keys.CACHED_RELEASE_JSON].orEmpty(),
                lastObservedVersionCode = prefs[Keys.LAST_OBSERVED_VERSION_CODE] ?: 0L,
                incompatibleReleaseKey = prefs[Keys.INCOMPATIBLE_RELEASE_KEY].orEmpty()
            )
        }

    private suspend fun editPrefs(transform: (MutablePreferences) -> Unit) {
        withContext(Dispatchers.IO) {
            context.snaporaDataStore.edit { transform(it) }
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        editPrefs { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun setSoundEnabled(enabled: Boolean) {
        editPrefs { it[Keys.SOUND_ENABLED] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        editPrefs { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setShakeToDevelopEnabled(enabled: Boolean) {
        editPrefs { it[Keys.SHAKE_TO_DEVELOP] = enabled }
    }

    suspend fun setAutoSaveToDeviceGallery(enabled: Boolean) {
        editPrefs { it[Keys.AUTO_SAVE_GALLERY] = enabled }
    }

    suspend fun setShowDateStamp(enabled: Boolean) {
        editPrefs { it[Keys.SHOW_DATE_STAMP] = enabled }
    }

    suspend fun setMirrorFrontCamera(enabled: Boolean) {
        editPrefs { it[Keys.MIRROR_FRONT_CAMERA] = enabled }
    }

    suspend fun setDefaultFormat(format: PhotoFormat) {
        editPrefs { it[Keys.DEFAULT_FORMAT] = format.name }
    }

    suspend fun setStandardAspectRatio(ratio: StandardAspectRatio) {
        editPrefs { it[Keys.STANDARD_ASPECT_RATIO] = ratio.name }
    }

    /**
     * Migrates legacy persisted preferences safely:
     * - Clears any previously saved dark-mode preference since RetroGrade enforces permanent Light Mode.
     * - Preserves all five independent frame formats including CLASSIC_POLAROID.
     * - Migrates any removed preset selection to Natural and strips retired preset IDs from favorites & recents.
     */
    suspend fun migrateLegacyPreferencesIfNeeded() {
        val currentPrefs = context.snaporaDataStore.data
            .catch { e -> if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e }
            .firstOrNull()
            ?: return
        val hasLegacyDarkTheme = currentPrefs.contains(Keys.LEGACY_DARK_THEME)
        val storedPreset = currentPrefs[Keys.SELECTED_CAMERA_PRESET_ID]?.takeIf { it.isNotBlank() }
        val hasRemovedSelectedPreset = storedPreset != null && !PresetRegistry.isActivePresetId(storedPreset)
        val storedFavorites = currentPrefs[Keys.FAVORITE_PRESET_IDS] ?: emptySet()
        val cleanedFavorites = storedFavorites.filterTo(LinkedHashSet()) { PresetRegistry.isActivePresetId(it) }
        val hasRemovedFavorites = cleanedFavorites.size != storedFavorites.size
        val storedRecents = currentPrefs[Keys.RECENT_PRESET_IDS].orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val cleanedRecents = storedRecents.filter { PresetRegistry.isActivePresetId(it) }
        val hasRemovedRecents = cleanedRecents.size != storedRecents.size

        if (hasLegacyDarkTheme || hasRemovedSelectedPreset || hasRemovedFavorites || hasRemovedRecents) {
            editPrefs { prefs ->
                if (prefs.contains(Keys.LEGACY_DARK_THEME)) {
                    prefs.remove(Keys.LEGACY_DARK_THEME)
                }
                if (hasRemovedSelectedPreset) {
                    prefs[Keys.SELECTED_CAMERA_PRESET_ID] = FilmPreset.NATURAL_ID
                }
                if (hasRemovedFavorites) {
                    prefs[Keys.FAVORITE_PRESET_IDS] = cleanedFavorites
                }
                if (hasRemovedRecents) {
                    prefs[Keys.RECENT_PRESET_IDS] = cleanedRecents.joinToString(",")
                }
            }
        }
    }

    suspend fun migrateLegacyDefaultFormatIfNeeded() {
        migrateLegacyPreferencesIfNeeded()
    }

    suspend fun setPerformanceMode(mode: PerformanceProfileMode) {
        editPrefs { it[Keys.PERFORMANCE_MODE] = mode.name }
    }

    suspend fun setCameraTestingModeEnabled(enabled: Boolean) {
        editPrefs {
            it[Keys.CAMERA_TESTING_MODE] = enabled
            if (!enabled) {
                it.remove(Keys.SELECTED_TEST_CAMERA_ID)
            }
        }
    }

    suspend fun setSelectedTestCameraId(cameraId: String?) {
        editPrefs {
            if (cameraId.isNullOrBlank()) {
                it.remove(Keys.SELECTED_TEST_CAMERA_ID)
            } else {
                it[Keys.SELECTED_TEST_CAMERA_ID] = cameraId
            }
        }
    }

    suspend fun setEmulatorLensDemoEnabled(enabled: Boolean) {
        editPrefs { it[Keys.EMULATOR_LENS_DEMO] = enabled }
    }

    suspend fun setSelectedCameraPresetId(presetId: String) {
        val safePresetId = if (PresetRegistry.isActivePresetId(presetId)) presetId else FilmPreset.NATURAL_ID
        editPrefs { prefs ->
            prefs[Keys.SELECTED_CAMERA_PRESET_ID] = safePresetId
            val currentRecents = prefs[Keys.RECENT_PRESET_IDS]
                .orEmpty()
                .split(",")
                .map { it.trim() }
                .filter { PresetRegistry.isActivePresetId(it) && it != safePresetId }
            val updated = (listOf(safePresetId) + currentRecents).take(12)
            prefs[Keys.RECENT_PRESET_IDS] = updated.joinToString(",")
        }
    }

    suspend fun recordRecentPreset(presetId: String) {
        if (!PresetRegistry.isActivePresetId(presetId)) return
        editPrefs { prefs ->
            val currentRecents = prefs[Keys.RECENT_PRESET_IDS]
                .orEmpty()
                .split(",")
                .map { it.trim() }
                .filter { PresetRegistry.isActivePresetId(it) && it != presetId }
            val updated = (listOf(presetId) + currentRecents).take(12)
            prefs[Keys.RECENT_PRESET_IDS] = updated.joinToString(",")
        }
    }

    suspend fun toggleFavoritePreset(presetId: String) {
        editPrefs { prefs ->
            val current = (prefs[Keys.FAVORITE_PRESET_IDS] ?: emptySet())
                .filterTo(LinkedHashSet()) { PresetRegistry.isActivePresetId(it) }
            if (presetId in current) {
                prefs[Keys.FAVORITE_PRESET_IDS] = current - presetId
            } else if (PresetRegistry.isActivePresetId(presetId)) {
                prefs[Keys.FAVORITE_PRESET_IDS] = current + presetId
            } else {
                prefs[Keys.FAVORITE_PRESET_IDS] = current
            }
        }
    }

    suspend fun setLensDisplayMode(mode: LensDisplayMode) {
        editPrefs { it[Keys.LENS_DISPLAY_MODE] = mode.name }
    }

    suspend fun setZoomMode(mode: CameraZoomMode) {
        editPrefs { it[Keys.ZOOM_MODE] = mode.name }
    }

    suspend fun setVolumeButtonAction(action: VolumeButtonAction) {
        editPrefs { it[Keys.VOLUME_BUTTON_ACTION] = action.name }
    }

    suspend fun setStripCaptureMode(mode: StripCaptureMode) {
        editPrefs { it[Keys.STRIP_CAPTURE_MODE] = mode.name }
    }

    suspend fun setUnfinishedTripleShotJson(json: String) {
        editPrefs { prefs ->
            if (json.isBlank()) {
                prefs.remove(Keys.UNFINISHED_TRIPLE_SHOT_JSON)
            } else {
                prefs[Keys.UNFINISHED_TRIPLE_SHOT_JSON] = json
            }
        }
    }

    suspend fun setSignatureWatermarkPreference(config: SignatureWatermarkConfig) {
        editPrefs { prefs ->
            prefs[Keys.SIGNATURE_ENABLED] = config.enabled
            prefs[Keys.SIGNATURE_POSITION] = config.position.name
            prefs[Keys.SIGNATURE_SIZE] = config.size.name
            prefs[Keys.SIGNATURE_OPACITY] = config.clampedOpacity
        }
    }

    suspend fun setAutoCheckUpdatesEnabled(enabled: Boolean) {
        editPrefs { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun recordUpdateCheckResult(
        checkedAtMs: Long,
        etag: String?,
        cachedReleaseJson: String?
    ) {
        editPrefs { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_MS] = checkedAtMs
            if (!etag.isNullOrBlank()) {
                prefs[Keys.LAST_UPDATE_ETAG] = etag
            }
            if (!cachedReleaseJson.isNullOrBlank()) {
                prefs[Keys.CACHED_RELEASE_JSON] = cachedReleaseJson
            }
        }
    }

    suspend fun setLastObservedVersionCode(versionCode: Long) {
        editPrefs { it[Keys.LAST_OBSERVED_VERSION_CODE] = versionCode }
    }

    suspend fun setIncompatibleReleaseKey(releaseKey: String?) {
        editPrefs { prefs ->
            if (releaseKey.isNullOrBlank()) {
                prefs.remove(Keys.INCOMPATIBLE_RELEASE_KEY)
            } else {
                prefs[Keys.INCOMPATIBLE_RELEASE_KEY] = releaseKey
            }
        }
    }
}
