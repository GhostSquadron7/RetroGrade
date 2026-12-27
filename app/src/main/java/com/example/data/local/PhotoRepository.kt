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
import com.example.camera.PhysicalCameraVerifier
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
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
    companion object {
        const val MIN_REQUIRED_STORAGE_BYTES: Long = 16L * 1024L * 1024L
        const val MIN_TEMP_CLEANUP_AGE_MS: Long = 60_000L
    }

    private val photosDir: File
        get() = File(context.filesDir, "photos").apply { if (!exists()) mkdirs() }

    /**
     * Verifies that [candidate] resolves strictly inside RetroGrade's private [photosDir]
     * after canonicalization, blocking path-traversal attempts (`..` or symlinks).
     */
    fun isAllowedCapturePath(path: String): Boolean {
        if (path.isBlank()) return false
        return runCatching {
            val baseCanonical = photosDir.canonicalPath
            val targetCanonical = File(path).canonicalPath
            targetCanonical.startsWith(baseCanonical + File.separator)
        }.getOrDefault(false)
    }

    private fun ensureSufficientStorage() {
        val available = photosDir.usableSpace
        if (available in 1 until MIN_REQUIRED_STORAGE_BYTES) {
            error("Not enough free storage space to save photo. Free up at least 16 MB and try again.")
        }
    }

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
        autoExportToGallery: Boolean,
        presetId: String? = null
    ): Result<PhotoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            ensureSufficientStorage()
            val timestamp = System.currentTimeMillis()
            val decoded = processor.decodeBitmapSafely(originalFile.absolutePath, maxDimension = 2400)
                ?: error("Could not read captured image file.")

            val resolvedPreset = if (!presetId.isNullOrBlank()) {
                PresetRegistry.findById(presetId)
            } else {
                PresetRegistry.fromLegacyFilter(filter)
            }

            val editState = PhotoEditState(
                filter = resolvedPreset.legacyFilter,
                presetId = resolvedPreset.id,
                format = format,
                frameStyle = frameStyle,
                caption = caption,
                showDateStamp = showDateStamp
            )

            val renderedFile = File(photosDir, "print_${nextUniqueToken(timestamp)}.jpg")
            val width: Int
            val height: Int
            var rendered: Bitmap? = null
            try {
                rendered = processor.renderFinalPrint(decoded, editState, timestamp)
                writeHighQualityJpeg(rendered, renderedFile)
                PhysicalCameraVerifier.copyCameraExifMetadata(originalFile, renderedFile)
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
                filterName = resolvedPreset.id,
                createdAt = timestamp,
                updatedAt = timestamp,
                width = width,
                height = height,
                editStateJson = editState.toJson()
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
     * Imports an image selected through Android's zero-permission Photo Picker into RetroGrade.
     */
    suspend fun importFromUri(
        uri: Uri,
        format: PhotoFormat,
        showDateStamp: Boolean,
        presetId: String = PresetRegistry.defaultCameraPreset.id
    ): Result<PhotoEntity> = withContext(Dispatchers.IO) {
        runCatching {
            ensureSufficientStorage()
            val timestamp = System.currentTimeMillis()
            val decoded = processor.decodeUriSafely(uri, maxDimension = 2400)
                ?: error("Unable to open selected image.")

            val resolvedPreset = PresetRegistry.findById(presetId)
            val editState = PhotoEditState(
                filter = resolvedPreset.legacyFilter,
                presetId = resolvedPreset.id,
                format = format,
                frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                caption = "",
                showDateStamp = showDateStamp
            )

            val token = nextUniqueToken(timestamp)
            val originalFile = File(photosDir, "orig_${token}.jpg")
            val renderedFile = File(photosDir, "print_${token}.jpg")
            val width: Int
            val height: Int
            var rendered: Bitmap? = null
            try {
                writeHighQualityJpeg(decoded, originalFile)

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
                filterName = resolvedPreset.id,
                createdAt = timestamp,
                updatedAt = timestamp,
                width = width,
                height = height,
                editStateJson = editState.toJson()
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
            ensureSufficientStorage()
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
                PhysicalCameraVerifier.copyCameraExifMetadata(File(existing.originalPath), newRenderedFile)
                width = rendered.width
                height = rendered.height
            } finally {
                if (!source.isRecycled) source.recycle()
                if (rendered != null && !rendered.isRecycled) rendered.recycle()
            }

            // Remove old rendered file if distinct from original and confined to photosDir
            val oldRendered = File(existing.renderedPath)
            if (isAllowedCapturePath(existing.renderedPath) &&
                oldRendered.exists() &&
                oldRendered.absolutePath != existing.originalPath
            ) {
                oldRendered.delete()
            }

            val persistedFilterName = editState.presetId.ifBlank { editState.filter.name }
            val updated = existing.copy(
                renderedPath = newRenderedFile.absolutePath,
                caption = editState.caption.trim(),
                formatName = editState.format.name,
                frameStyleName = editState.frameStyle.name,
                filterName = persistedFilterName,
                updatedAt = System.currentTimeMillis(),
                width = width,
                height = height,
                editStateJson = editState.toJson()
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
        if (isAllowedCapturePath(photo.renderedPath)) {
            runCatching { File(photo.renderedPath).delete() }
        }
        if (isAllowedCapturePath(photo.originalPath)) {
            runCatching { File(photo.originalPath).delete() }
        }
    }

    suspend fun discardCaptureFile(path: String): Boolean = withContext(Dispatchers.IO) {
        if (!isAllowedCapturePath(path)) return@withContext false
        runCatching { File(path).delete() }.getOrDefault(false)
    }

    /**
     * Removes leftover .tmp files (older than 60s so active writes are never touched) and
     * orphaned capture JPEGs older than [minAgeMs] that are no longer referenced in Room
     * (e.g. after an unexpected process kill mid-capture).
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
            val ageMs = now - file.lastModified()
            val isStaleTemp = file.name.endsWith(".tmp") && ageMs >= MIN_TEMP_CLEANUP_AGE_MS
            val isStaleUnreferenced = !referencedPaths.contains(file.absolutePath) &&
                ageMs >= minAgeMs
            if (isStaleTemp || isStaleUnreferenced) {
                if (file.delete()) removed++
            }
        }
        removed
    }

    /**
     * Saves the rendered Polaroid print into the Android system Gallery (Pictures/RetroGrade)
     * preserving full image quality via MediaStore.
     */
    suspend fun exportToAndroidGallery(photo: PhotoEntity): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceFile = File(photo.renderedPath)
            if (!sourceFile.exists()) error("Rendered photo file missing.")

            val timestampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(photo.createdAt))
            val fileName = "RetroGrade_${timestampStr}_${photo.id}.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RetroGrade")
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
