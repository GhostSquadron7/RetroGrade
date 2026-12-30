package com.example.frame

import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.scale
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Memory-bounded lazy LRU cache generating crisp, lightweight preview thumbnails of all 20
 * print & poster frames using the user's captured photograph and the shared [PrintFrameRenderer].
 */
class FrameThumbnailCache(
    private val frameRenderer: PrintFrameRenderer
) {
    // Bounded to ~3 MB (each ~108px framed thumbnail is ~45-60 KB -> holds all 20 frames comfortably)
    private val cache = object : LruCache<String, Bitmap>(3072) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    suspend fun getFrameThumbnail(
        definition: PrintFrameDefinition,
        sourceKey: String,
        sourceBitmap: Bitmap?,
        format: PhotoFormat
    ): Bitmap? {
        val effectiveFormat = if (format == PhotoFormat.STANDARD_PHOTO) {
            PhotoFormat.SQUARE_INSTANT
        } else {
            format
        }
        val cacheKey = "${sourceKey}_${effectiveFormat.name}_${definition.id}"
        cache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val src = sourceBitmap?.takeIf { !it.isRecycled } ?: return null
        return withContext(Dispatchers.Default) {
            cache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

            val thumbPhotoW = 84
            val thumbPhotoH = when {
                definition.isFullBleedPoster -> 106
                effectiveFormat == PhotoFormat.MINI_POLAROID -> 108
                effectiveFormat == PhotoFormat.VERTICAL_STRIP -> 68
                else -> 84
            }
            val scaledPhoto = src.scale(thumbPhotoW, thumbPhotoH)
            try {
                val previewState = PhotoEditState(
                    format = if (effectiveFormat == PhotoFormat.VERTICAL_STRIP) PhotoFormat.SQUARE_INSTANT else effectiveFormat,
                    frameStyle = definition.legacyFrameStyle,
                    frameCustomization = FrameCustomizationState(frameId = definition.id),
                    signatureWatermark = if (definition.usesCustomPosterSignature) {
                        SignatureWatermarkConfig.DEFAULT
                    } else {
                        SignatureWatermarkConfig.DISABLED
                    },
                    caption = "",
                    showDateStamp = false
                )
                val rendered = frameRenderer.composeSinglePrint(
                    innerPhoto = scaledPhoto,
                    editState = previewState
                )
                cache.put(cacheKey, rendered)
                rendered
            } finally {
                if (scaledPhoto !== src && !scaledPhoto.isRecycled) {
                    scaledPhoto.recycle()
                }
            }
        }
    }

    fun trimCaches() {
        cache.evictAll()
    }
}
