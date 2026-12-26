package com.example.data.local

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.imaging.PolaroidImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class PhotoRepository(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val processor: PolaroidImageProcessor
) {
    private val photosDir: File
        get() = File(context.filesDir, "photos").apply { if (!exists()) mkdirs() }

    fun observeAllNewest(): Flow<List<PhotoEntity>> = photoDao.observeAllNewestFirst()
    fun observeAllOldest(): Flow<List<PhotoEntity>> = photoDao.observeAllOldestFirst()
    fun observeFavorites(): Flow<List<PhotoEntity>> = photoDao.observeFavoritesNewestFirst()
    fun observeLatest(): Flow<PhotoEntity?> = photoDao.observeLatest()
    fun observeById(id: Long): Flow<PhotoEntity?> = photoDao.observeById(id)

    fun observePage(newestFirst: Boolean, favoritesOnly: Boolean, limit: Int): Flow<List<PhotoEntity>> =
        when {
            favoritesOnly && newestFirst -> photoDao.observeFavoritesPageNewest(limit)
            favoritesOnly && !newestFirst -> photoDao.observeFavoritesPageOldest(limit)
            newestFirst -> photoDao.observePageNewest(limit)
            else -> photoDao.observePageOldest(limit)
        }

    fun observeCount(favoritesOnly: Boolean): Flow<Int> =
        if (favoritesOnly) photoDao.observeFavoritesCount() else photoDao.observeTotalCount()

    suspend fun getById(id: Long): PhotoEntity? = photoDao.getById(id)

    private val filenameSequence = AtomicLong(0L)

    private fun nextUniqueToken(timestamp: Long = System.currentTimeMillis()): String =
        "${timestamp}_${filenameSequence.incrementAndGet()}"

    /**
     * Creates a fresh destination file for CameraX ImageCapture.
     */
    fun createTempCaptureFile(): File {
        return File(photosDir, "orig_${nextUniqueToken()}.jpg")
    }

    /**
     * Finalizes a newly captured raw photo into a full-quality Polaroid print and inserts it into Room.
     */
    suspend fun saveCapturedPhoto(
        originalFile: File,
        format: PhotoFormat,
        filter: FilmFilter,
        frameStyle: PolaroidFrameStyle,
        caption: String,
        showDateStamp: Boolean,
        autoExportToGallery: Boolean
    ): Result<PhotoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val timestamp = System.currentTimeMillis()
            val decoded = processor.decodeBitmapSafely(originalFile.absolutePath, maxDimension = 2400)
                ?: error("Could not read captured image file.")

            val renderedFile = File(photosDir, "print_${nextUniqueToken(timestamp)}.jpg")
            val width: Int
            val height: Int
            var rendered: Bitmap? = null
            try {
                val editState = PhotoEditState(
                    filter = filter,
                    format = format,
                    frameStyle = frameStyle,
                    caption = caption,
                    showDateStamp = showDateStamp
                )
                rendered = processor.renderFinalPrint(decoded, editState, timestamp)
                writeHighQualityJpeg(rendered, renderedFile)
                width = rendered.width
                height = rendered.height
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
                if (rendered != null && !rendered.isRecycled) rendered.recycle()
            }

            val entity = PhotoEntity(
                originalPath = originalFile.absolutePath,
                renderedPath = renderedFile.absolutePath,
                caption = caption.trim(),
                formatName = format.name,
                frameStyleName = frameStyle.name,
                filterName = filter.name,
                createdAt = timestamp,
                updatedAt = timestamp,
                width = width,
                height = height
            )
            val id = photoDao.insert(entity)
            val savedEntity = entity.copy(id = id)

            if (autoExportToGallery) {
                exportToAndroidGallery(savedEntity)
            }
            savedEntity
        }
    }

    /**
     * Imports an image selected through Android's zero-permission Photo Picker into Snapora.
     */
    suspend fun importFromUri(
        uri: Uri,
        format: PhotoFormat,
        showDateStamp: Boolean
    ): Result<PhotoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val timestamp = System.currentTimeMillis()
            val decoded = processor.decodeUriSafely(uri, maxDimension = 2400)
                ?: error("Unable to open selected image.")

            val token = nextUniqueToken(timestamp)
            val originalFile = File(photosDir, "orig_${token}.jpg")
            val renderedFile = File(photosDir, "print_${token}.jpg")
            val width: Int
            val height: Int
            var rendered: Bitmap? = null
            try {
                writeHighQualityJpeg(decoded, originalFile)

                val editState = PhotoEditState(
                    filter = FilmFilter.POLAROID_600,
                    format = format,
                    frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                    caption = "",
                    showDateStamp = showDateStamp
                )
                rendered = processor.renderFinalPrint(decoded, editState, timestamp)
                writeHighQualityJpeg(rendered, renderedFile)
                width = rendered.width
                height = rendered.height
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
                if (rendered != null && !rendered.isRecycled) rendered.recycle()
            }

            val entity = PhotoEntity(
                originalPath = originalFile.absolutePath,
                renderedPath = renderedFile.absolutePath,
                caption = "",
                formatName = format.name,
                frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                filterName = FilmFilter.POLAROID_600.name,
                createdAt = timestamp,
                updatedAt = timestamp,
                width = width,
                height = height
            )
            val id = photoDao.insert(entity)
            entity.copy(id = id)
        }
    }

    /**
     * Saves updated edits from Photo Editor in full resolution, preserving the original photo file.
     */
    suspend fun saveEditedPhoto(
        photoId: Long,
        editState: PhotoEditState
    ): Result<PhotoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = photoDao.getById(photoId) ?: error("Photo no longer exists.")
            val source = processor.decodeBitmapSafely(existing.originalPath, maxDimension = 2400)
                ?: processor.decodeBitmapSafely(existing.renderedPath, maxDimension = 2400)
                ?: error("Unable to load original image for full-quality export.")

            val newRenderedFile = File(photosDir, "print_${existing.id}_${nextUniqueToken()}.jpg")
            val width: Int
            val height: Int
            var rendered: Bitmap? = null
            try {
                rendered = processor.renderFinalPrint(source, editState, existing.createdAt)
                writeHighQualityJpeg(rendered, newRenderedFile)
                width = rendered.width
                height = rendered.height
            } finally {
                if (!source.isRecycled) source.recycle()
                if (rendered != null && !rendered.isRecycled) rendered.recycle()
            }

            // Remove old rendered file if distinct from original
            val oldRendered = File(existing.renderedPath)
            if (oldRendered.exists() && oldRendered.absolutePath != existing.originalPath) {
                oldRendered.delete()
            }

            val updated = existing.copy(
                renderedPath = newRenderedFile.absolutePath,
                caption = editState.caption.trim(),
                formatName = editState.format.name,
                frameStyleName = editState.frameStyle.name,
                filterName = editState.filter.name,
                updatedAt = System.currentTimeMillis(),
                width = width,
                height = height
            )
            photoDao.update(updated)
            updated
        }
    }

    suspend fun toggleFavorite(photoId: Long) {
        photoDao.toggleFavorite(photoId)
    }

    suspend fun deletePhoto(photo: PhotoEntity) = withContext(Dispatchers.IO) {
        photoDao.deleteById(photo.id)
        runCatching { File(photo.renderedPath).delete() }
        runCatching { File(photo.originalPath).delete() }
    }

    suspend fun discardCaptureFile(path: String) = withContext(Dispatchers.IO) {
        runCatching { File(path).delete() }
    }

    /**
     * Removes leftover .tmp files and orphaned capture JPEGs older than 24 hours that are
     * no longer referenced in Room (e.g. after an unexpected process kill mid-capture).
     * Returns the count of deleted orphan files.
     */
    suspend fun cleanupOrphanTempFiles(
        minAgeMs: Long = 24L * 60L * 60L * 1000L
    ): Int = withContext(Dispatchers.IO) {
        val dir = photosDir
        val files = dir.listFiles() ?: return@withContext 0
        val referencedPaths = photoDao.getAllReferencedPaths().toHashSet()
        val now = System.currentTimeMillis()
        var removed = 0
        for (file in files) {
            if (!file.isFile) continue
            val isTemp = file.name.endsWith(".tmp")
            val isStaleUnreferenced = !referencedPaths.contains(file.absolutePath) &&
                (now - file.lastModified() >= minAgeMs)
            if (isTemp || isStaleUnreferenced) {
                if (file.delete()) removed++
            }
        }
        removed
    }

    /**
     * Saves the rendered Polaroid print into the Android system Gallery (Pictures/Snapora)
     * preserving full image quality via MediaStore.
     */
    suspend fun exportToAndroidGallery(photo: PhotoEntity): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceFile = File(photo.renderedPath)
            if (!sourceFile.exists()) error("Rendered photo file missing.")

            val timestampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(photo.createdAt))
            val fileName = "SNAPORA_${timestampStr}_${photo.id}.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Snapora")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry. Check available storage.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: error("Failed to open MediaStore output stream.")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val ready = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, ready, null, null)
                }
                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
    }

    /**
     * Creates a native Android share intent via FileProvider for any captured/edited print.
     */
    fun buildShareIntent(photo: PhotoEntity): Intent? {
        val file = File(photo.renderedPath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            if (photo.caption.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, photo.caption)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun writeHighQualityJpeg(bitmap: Bitmap, destination: File) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.tmp")
        try {
            FileOutputStream(tempFile).use { out ->
                val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
                if (!ok) error("Failed to encode JPEG to storage.")
                out.fd.sync()
            }
            if (destination.exists()) {
                destination.delete()
            }
            if (!tempFile.renameTo(destination)) {
                tempFile.copyTo(destination, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }
}
