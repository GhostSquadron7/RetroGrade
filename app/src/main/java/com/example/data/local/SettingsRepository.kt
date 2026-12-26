package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.PhotoFormat
import com.example.performance.PerformanceProfileMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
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
    val defaultFormat: PhotoFormat = PhotoFormat.CLASSIC_POLAROID,
    val darkThemeEnabled: Boolean = false,
    val performanceMode: PerformanceProfileMode = PerformanceProfileMode.AUTO,
    val cameraTestingModeEnabled: Boolean = false,
    val selectedTestCameraId: String? = null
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
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
        val CAMERA_TESTING_MODE = booleanPreferencesKey("camera_testing_mode")
        val SELECTED_TEST_CAMERA_ID = stringPreferencesKey("selected_test_camera_id")
    }

    val settingsFlow: Flow<UserSettings> = context.snaporaDataStore.data
        .catch { e ->
            if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw e
        }
        .map { prefs ->
            UserSettings(
                hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false,
                soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
                hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
                shakeToDevelopEnabled = prefs[Keys.SHAKE_TO_DEVELOP] ?: true,
                autoSaveToDeviceGallery = prefs[Keys.AUTO_SAVE_GALLERY] ?: false,
                showDateStamp = prefs[Keys.SHOW_DATE_STAMP] ?: true,
                mirrorFrontCamera = prefs[Keys.MIRROR_FRONT_CAMERA] ?: true,
                defaultFormat = PhotoFormat.fromName(prefs[Keys.DEFAULT_FORMAT]),
                darkThemeEnabled = prefs[Keys.DARK_THEME] ?: false,
                performanceMode = PerformanceProfileMode.fromName(prefs[Keys.PERFORMANCE_MODE]),
                cameraTestingModeEnabled = prefs[Keys.CAMERA_TESTING_MODE] ?: false,
                selectedTestCameraId = prefs[Keys.SELECTED_TEST_CAMERA_ID]?.takeIf { it.isNotBlank() }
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

    suspend fun setDarkThemeEnabled(enabled: Boolean) {
        context.snaporaDataStore.edit { it[Keys.DARK_THEME] = enabled }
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
}
