package com.example.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.core.graphics.scale
import com.example.R
import com.example.preset.FilmPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Memory-bounded LRU cache that generates authentic photographic preview thumbnails
 * for every preset in RetroGrade using [AnalogGradingEngine].
 *
 * - On the Camera screen, thumbnails are graded from a compact 112px reference photograph
 *   (and trimmed automatically under memory pressure).
 * - On the Photo Editor screen, thumbnails can be graded from a compact copy of the user's
 *   actual captured photograph so every preset preview reflects their real shot!
 */
class PresetThumbnailCache(private val context: Context) {

    // Bounded to ~2.5 MB max (112x112 ARGB_8888 ≈ 50 KB -> comfortably holds all 26 curated thumbnails lazily on demand)
    private val cache = object : LruCache<String, Bitmap>(2560) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    @Volatile
    private var defaultSampleBase: Bitmap? = null
    private val baseLock = Any()

    private fun getOrDecodeDefaultSample(): Bitmap? {
        defaultSampleBase?.takeIf { !it.isRecycled }?.let { return it }
        return synchronized(baseLock) {
            defaultSampleBase?.takeIf { !it.isRecycled }?.let { return it }
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                val raw = BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.img_onboarding_camera_1798303791560,
                    opts
                ) ?: return@runCatching null
                val size = 112
                val minEdge = minOf(raw.width, raw.height)
                val x = (raw.width - minEdge) / 2
                val y = (raw.height - minEdge) / 2
                val square = Bitmap.createBitmap(raw, x, y, minEdge, minEdge)
                val scaled = square.scale(size, size)
                if (square !== raw && square !== scaled) square.recycle()
                if (raw !== scaled) raw.recycle()
                scaled.also { defaultSampleBase = it }
            }.getOrNull()
        }
    }

    /**
     * Returns a cached or freshly rendered graded thumbnail for [preset].
     * If [sourceKey] and [sourceBitmap] are provided (Editor screen), renders from the user's photo.
     */
    suspend fun getThumbnail(
        preset: FilmPreset,
        sourceKey: String = "camera_default",
        sourceBitmap: Bitmap? = null
    ): Bitmap? {
        val cacheKey = "${sourceKey}_${preset.id}"
        cache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.Default) {
            cache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            val base = sourceBitmap?.takeIf { !it.isRecycled }
                ?: getOrDecodeDefaultSample()
                ?: return@withContext null

            val graded = AnalogGradingEngine.applyGrading(
                source = base,
                params = preset.grading,
                includeVignette = true
            )
            cache.put(cacheKey, graded)
            graded
        }
    }

    /**
     * Builds a compact 112x112 center-cropped base bitmap from a full photo for fast editor thumbnail rendering.
     */
    fun createCompactThumbBase(source: Bitmap, targetSize: Int = 112): Bitmap {
        val minEdge = minOf(source.width, source.height).coerceAtLeast(1)
        val x = ((source.width - minEdge) / 2).coerceAtLeast(0)
        val y = ((source.height - minEdge) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(source, x, y, minEdge, minEdge)
        val scaled = cropped.scale(targetSize, targetSize)
        if (cropped !== source && cropped !== scaled && !cropped.isRecycled) {
            cropped.recycle()
        }
        return scaled
    }

    fun trimCaches() {
        cache.evictAll()
        synchronized(baseLock) {
            defaultSampleBase = null
        }
    }
}
