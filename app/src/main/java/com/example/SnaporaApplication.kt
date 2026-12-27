package com.example

import android.app.Application
import android.app.UiModeManager
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Process-scoped Application class for RetroGrade.
 *
 * Responsibilities:
 * - Enforces permanent Light Mode across the application process regardless of OS appearance.
 * - Owns the single lazy [AppContainer] so Activity recreations never duplicate caches or engines.
 * - Provides a RAM-budgeted Coil [ImageLoader] tuned to device memory & RGB_565 decoding.
 * - Responds to Android [onTrimMemory] / [onLowMemory] signals by releasing nonessential caches.
 * - Defers orphan temp-file cleanup so cold startup stays fast and free of unnecessary disk I/O.
 */
class SnaporaApplication : Application(), ImageLoaderFactory {

    val appContainer: AppContainer by lazy { AppContainer(this) }

    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        enforcePermanentLightMode()
        // Defer orphan temp file cleanup well past cold startup so launch frames stay uninterrupted.
        maintenanceScope.launch {
            delay(8_000L)
            runCatching { appContainer.photoRepository.cleanupOrphanTempFiles() }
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
