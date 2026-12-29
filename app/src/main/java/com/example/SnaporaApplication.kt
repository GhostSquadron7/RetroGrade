package com.example

import android.app.Activity
import android.app.Application
import android.app.UiModeManager
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-scoped Application class for RetroGrade.
 *
 * Responsibilities:
 * - Enforces permanent Light Mode across the application process regardless of OS appearance.
 * - Owns the single lazy [AppContainer] so Activity recreations never duplicate caches or engines.
 * - Tracks process foreground/background transitions via [ActivityLifecycleCallbacks] so ZERO
 *   deferred maintenance coroutines, audio tracks, or disposable caches consume battery while
 *   minimized, closed, or in Android Doze / App Standby / Battery Saver.
 * - Never schedules WorkManager/AlarmManager/JobScheduler tasks or background services.
 */
class SnaporaApplication : Application(), ImageLoaderFactory {

    val appContainer: AppContainer by lazy { AppContainer(this) }

    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startedActivityCount = AtomicInteger(0)
    private val hasCompletedStartupCleanup = AtomicBoolean(false)
    private val isForeground = AtomicBoolean(false)
    @Volatile private var maintenanceJob: Job? = null

    val isAppInForeground: Boolean
        get() = isForeground.get()

    val hasPendingMaintenanceJob: Boolean
        get() = maintenanceJob?.isActive == true

    override fun onCreate() {
        super.onCreate()
        enforcePermanentLightMode()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedActivityCount.incrementAndGet() == 1) {
                    onEnterForeground()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                val remaining = startedActivityCount.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0) {
                    startedActivityCount.set(0)
                    onEnterBackground()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    internal fun onEnterForeground() {
        isForeground.set(true)
        appContainer.performanceManager.startForegroundMonitoring(this)
        scheduleForegroundCleanupIfNeeded()
    }

    internal fun onEnterBackground() {
        isForeground.set(false)
        // Cancel any pending deferred startup cleanup immediately so ZERO background CPU/disk I/O runs
        maintenanceJob?.cancel()
        maintenanceJob = null
        // Unregister thermal listener so zero system callbacks fire while backgrounded
        appContainer.performanceManager.stopBackgroundMonitoring(this)
        // Suspend non-essential audio tracks & release disposable bitmap/thumbnail/Coil caches
        appContainer.suspendBackgroundResources()
        runCatching {
            Coil.imageLoader(this).memoryCache?.clear()
        }
    }

    private fun scheduleForegroundCleanupIfNeeded() {
        if (hasCompletedStartupCleanup.get() || maintenanceJob?.isActive == true) return
        // Run deferred orphan temp-file cleanup & optional foreground-only update check ONLY while in the foreground.
        maintenanceJob = maintenanceScope.launch {
            delay(8_000L)
            if (!isForeground.get()) return@launch
            runCatching {
                val settings = appContainer.settingsRepository.settingsFlow.firstOrNull()
                val protectedPaths = com.example.data.model.PhotoEditState
                    .parseStripPanelsSlotsJson(settings?.unfinishedTripleShotJson)
                    .mapNotNull { it?.originalPath }
                    .toSet()
                appContainer.photoRepository.cleanupOrphanTempFiles(protectedPaths = protectedPaths)
                hasCompletedStartupCleanup.set(true)
            }
            if (!isForeground.get()) return@launch
            runCatching {
                appContainer.appUpdateManager.hydrateIfNeeded()
                appContainer.appUpdateManager.triggerForegroundAutoCheckIfDue()
            }
        }
    }

    private fun enforcePermanentLightMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                getSystemService(UiModeManager::class.java)
                    ?.setApplicationNightMode(UiModeManager.MODE_NIGHT_NO)
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val perf = appContainer.performanceManager.current
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(perf.coilMemoryCachePercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("snapora_thumb_cache"))
                    .maxSizeBytes(perf.coilDiskCacheMb * 1024L * 1024L)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowRgb565(true)
            .allowHardware(true)
            .respectCacheHeaders(false)
            .crossfade(perf.enableCrossfade)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            runCatching {
                Coil.imageLoader(this).memoryCache?.clear()
            }
            appContainer.trimCaches(aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching {
            Coil.imageLoader(this).memoryCache?.clear()
        }
        appContainer.trimCaches(aggressive = true)
    }
}
