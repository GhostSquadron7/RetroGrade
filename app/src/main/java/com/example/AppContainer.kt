package com.example

import android.content.Context
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraHardwareStateStore
import com.example.camera.VolumeButtonShutterController
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.frame.FrameThumbnailCache
import com.example.imaging.PolaroidImageProcessor
import com.example.imaging.PresetThumbnailCache
import com.example.performance.PerformanceManager
import com.example.update.AppUpdateManager

/**
 * Manual dependency injection container keeping all data and engines strictly on-device
 * and lazily initialized so cold startup does not open SQLite or synthesize audio eagerly.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val performanceManager: PerformanceManager by lazy { PerformanceManager(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val cameraHardwareStateStore: CameraHardwareStateStore by lazy { CameraHardwareStateStore() }
    val volumeButtonController: VolumeButtonShutterController = VolumeButtonShutterController()
    private val soundAndHapticsDelegate = lazy { SoundAndHapticsEngine(appContext) }
    val soundAndHaptics: SoundAndHapticsEngine by soundAndHapticsDelegate

    private val imageProcessorDelegate = lazy { PolaroidImageProcessor(appContext) }
    val imageProcessor: PolaroidImageProcessor by imageProcessorDelegate

    private val presetThumbnailCacheDelegate = lazy { PresetThumbnailCache(appContext) }
    val presetThumbnailCache: PresetThumbnailCache by presetThumbnailCacheDelegate

    private val frameThumbnailCacheDelegate = lazy { FrameThumbnailCache(imageProcessor.frameRenderer) }
    val frameThumbnailCache: FrameThumbnailCache by frameThumbnailCacheDelegate

    private val databaseDelegate = lazy { SnaporaDatabase.getInstance(appContext) }
    val database: SnaporaDatabase by databaseDelegate

    val photoRepository: PhotoRepository by lazy {
        PhotoRepository(
            context = appContext,
            photoDao = database.photoDao(),
            processor = imageProcessor
        )
    }

    private val appUpdateManagerDelegate = lazy {
        AppUpdateManager(
            context = appContext,
            settingsRepository = settingsRepository
        )
    }
    val appUpdateManager: AppUpdateManager by appUpdateManagerDelegate

    /**
     * Releases disposable in-memory caches when Android signals memory pressure,
     * without initializing lazy services that have not been touched yet.
     */
    fun trimCaches(aggressive: Boolean) {
        if (imageProcessorDelegate.isInitialized()) {
            imageProcessor.trimCaches()
        }
        if (presetThumbnailCacheDelegate.isInitialized()) {
            presetThumbnailCache.trimCaches()
        }
        if (frameThumbnailCacheDelegate.isInitialized()) {
            frameThumbnailCache.trimCaches()
        }
        if (aggressive && soundAndHapticsDelegate.isInitialized()) {
            soundAndHaptics.trimCaches()
        }
    }

    /**
     * Aggressively suspends non-essential audio playback and trims temporary in-memory caches
     * whenever RetroGrade enters the background, without disturbing in-flight photo saves.
     */
    fun suspendBackgroundResources() {
        volumeButtonController.resetPressedState()
        if (soundAndHapticsDelegate.isInitialized()) {
            soundAndHaptics.suspendForBackground()
        }
        trimCaches(aggressive = true)
    }
}
