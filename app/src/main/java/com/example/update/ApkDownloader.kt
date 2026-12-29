package com.example.update

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ApkDownloadStream(
    val inputStream: InputStream,
    val contentLengthBytes: Long,
    val closeAction: () -> Unit = {}
)

fun interface ApkStreamOpener {
    fun open(url: String, userAgent: String): ApkDownloadStream
}

data class ApkDownloadResult(
    val file: File,
    val downloadedBytes: Long,
    val sha256Hex: String
)

/**
 * Battery-efficient, memory-safe streaming HTTPS APK downloader.
 *
 * - Streams in 32 KB chunks directly to app-private `cacheDir/updates/` (never holds APK in RAM).
 * - Checks free storage headroom via [StatFs] before starting.
 * - Enforces strict HTTPS + official GitHub host allowlist on every redirect hop.
 * - Computes SHA-256 digest on the fly while streaming.
 * - Supports instant cooperative cancellation and removes partial files cleanly.
 */
class ApkDownloader(
    private val context: Context,
    private val userAgentVersion: String,
    private val streamOpener: ApkStreamOpener = DefaultApkStreamOpener(),
    private val freeSpaceProvider: (File) -> Long = { dir ->
        runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
    }
) {
    val updatesDirectory: File
        get() = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }

    suspend fun downloadApk(
        asset: ReleaseAsset,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        if (!VersionComparator.isTrustedGitHubHttpsUrl(asset.downloadUrl)) {
            throw SecurityException("Blocked untrusted APK download URL.")
        }

        val dir = updatesDirectory
        val expectedBytes = asset.sizeBytes.coerceAtLeast(0L)
        val requiredFree = expectedBytes + UpdateConstants.MIN_FREE_STORAGE_HEADROOM_BYTES
        val available = freeSpaceProvider(dir)
        if (available < requiredFree) {
            val needMb = (requiredFree / (1024L * 1024L)).coerceAtLeast(1L)
            throw InsufficientStorageException(
                "Not enough storage space to download the update (at least $needMb MB free required)."
            )
        }

        val safeName = VersionComparator.sanitizeApkFileName(asset.name)
        val finalFile = resolveConfinedFile(dir, safeName)
        val partFile = resolveConfinedFile(dir, "$safeName.part")
        if (partFile.exists()) partFile.delete()

        val stream = streamOpener.open(asset.downloadUrl, "RetroGrade-Android/$userAgentVersion")
        val totalBytes = if (stream.contentLengthBytes > 0L) stream.contentLengthBytes else expectedBytes
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        var lastEmitMs = 0L

        try {
            stream.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastEmitMs = now
                            onProgress(downloaded, totalBytes)
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L) {
                throw IOException("Downloaded APK file was empty.")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
            onProgress(downloaded, maxOf(totalBytes, downloaded))
            ApkDownloadResult(
                file = finalFile,
                downloadedBytes = downloaded,
                sha256Hex = shaHex
            )
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        } catch (e: Exception) {
            partFile.delete()
            throw e
        } finally {
            runCatching { stream.closeAction() }
        }
    }

    /**
     * Deletes obsolete APK and temporary `.part` files from app-private update cache.
     */
    fun cleanupObsoleteApks(keepFilePath: String? = null) {
        val dir = File(context.cacheDir, UPDATES_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return
        val keepCanonical = keepFilePath?.let { runCatching { File(it).canonicalPath }.getOrNull() }
        dir.listFiles()?.forEach { child ->
            val childCanonical = runCatching { child.canonicalPath }.getOrNull()
            if (keepCanonical == null || childCanonical != keepCanonical) {
                runCatching { child.delete() }
            }
        }
    }

    internal fun resolveConfinedFile(baseDir: File, fileName: String): File {
        val baseCanonical = baseDir.canonicalPath
        val candidate = File(baseDir, fileName)
        val candidateCanonical = candidate.canonicalPath
        if (!candidateCanonical.startsWith(baseCanonical + File.separator)) {
            throw SecurityException("Refused path traversal outside update cache.")
        }
        return candidate
    }

    companion object {
        const val UPDATES_DIR_NAME = "updates"
        private const val BUFFER_SIZE_BYTES = 32 * 1024
        private const val PROGRESS_EMIT_INTERVAL_MS = 80L
    }
}

class InsufficientStorageException(message: String) : IOException(message)

class DefaultApkStreamOpener : ApkStreamOpener {
    override fun open(url: String, userAgent: String): ApkDownloadStream {
        var currentUrl = url
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (!VersionComparator.isTrustedGitHubHttpsUrl(currentUrl)) {
                throw SecurityException("Untrusted APK redirect host blocked.")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 20_000
                useCaches = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect without Location header while downloading APK.")
                }
                val resolved = URL(URL(currentUrl), location).toString()
                if (!VersionComparator.isTrustedGitHubHttpsUrl(resolved)) {
                    throw SecurityException("Blocked untrusted redirect destination during APK download.")
                }
                currentUrl = resolved
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("APK download failed with HTTP $code.")
            }
            val length = conn.contentLengthLong
            return ApkDownloadStream(
                inputStream = conn.inputStream,
                contentLengthBytes = length,
                closeAction = { conn.disconnect() }
            )
        }
        throw IOException("Too many redirects while downloading APK.")
    }

    companion object {
        private const val MAX_REDIRECTS = 6
    }
}
