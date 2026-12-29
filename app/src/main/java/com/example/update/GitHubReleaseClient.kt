package com.example.update

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class HttpResponsePayload(
    val statusCode: Int,
    val body: String,
    val etag: String? = null,
    val rateLimitRemaining: Int? = null
)

/**
 * Minimal HTTPS transport abstraction allowing deterministic offline & rate-limit unit testing
 * without background thread pools or third-party HTTP libraries.
 */
fun interface ReleaseHttpTransport {
    fun get(url: String, headers: Map<String, String>, maxBytes: Long): HttpResponsePayload
}

sealed interface ReleaseFetchResult {
    data class Success(
        val release: GitHubReleaseInfo,
        val etag: String?
    ) : ReleaseFetchResult

    data object NotModified : ReleaseFetchResult

    data class Failure(
        val message: String,
        val isOffline: Boolean = false,
        val isRateLimited: Boolean = false
    ) : ReleaseFetchResult
}

/**
 * Lightweight, on-demand GitHub Releases REST API client for https://github.com/GhostSquadron7/RetroGrade.
 *
 * Battery & Security guarantees:
 * - Never keeps persistent sockets open or runs background polling.
 * - Uses strict HTTPS and GitHub host allowlist validation on every request and redirect hop.
 * - Supports HTTP ETag conditional requests (If-None-Match) to minimize API quota usage.
 * - Never embeds GitHub tokens or secrets.
 */
class GitHubReleaseClient(
    private val userAgentVersion: String,
    private val deviceAbis: Array<String> = Build.SUPPORTED_ABIS ?: arrayOf("arm64-v8a"),
    private val transport: ReleaseHttpTransport = DefaultReleaseHttpTransport()
) {
    suspend fun fetchLatestStableRelease(
        cachedEtag: String? = null
    ): ReleaseFetchResult = withContext(Dispatchers.IO) {
        val headers = linkedMapOf(
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28",
            "User-Agent" to "RetroGrade-Android/$userAgentVersion"
        )
        if (!cachedEtag.isNullOrBlank()) {
            headers["If-None-Match"] = cachedEtag
        }

        val response = try {
            transport.get(
                url = UpdateConstants.LATEST_RELEASE_API_URL,
                headers = headers,
                maxBytes = 512 * 1024L
            )
        } catch (e: IOException) {
            return@withContext ReleaseFetchResult.Failure(
                message = "Unable to reach GitHub. Check your internet connection and try again.",
                isOffline = true
            )
        } catch (e: SecurityException) {
            return@withContext ReleaseFetchResult.Failure(
                message = e.message ?: "Blocked untrusted update URL."
            )
        }

        when (response.statusCode) {
            HttpURLConnection.HTTP_NOT_MODIFIED -> return@withContext ReleaseFetchResult.NotModified
            403, 429 -> {
                val msg = if (response.rateLimitRemaining == 0 || response.statusCode == 429) {
                    "GitHub API rate limit reached. Please try again later."
                } else {
                    "GitHub temporarily declined the update check (HTTP ${response.statusCode})."
                }
                return@withContext ReleaseFetchResult.Failure(
                    message = msg,
                    isRateLimited = true
                )
            }
            HttpURLConnection.HTTP_NOT_FOUND -> {
                return@withContext ReleaseFetchResult.Failure(
                    message = "No stable GitHub release has been published yet."
                )
            }
            !in 200..299 -> {
                return@withContext ReleaseFetchResult.Failure(
                    message = "GitHub update check failed (HTTP ${response.statusCode})."
                )
            }
        }

        val releaseJson = runCatching { JSONObject(response.body) }.getOrNull()
            ?: return@withContext ReleaseFetchResult.Failure("Received an invalid release response from GitHub.")

        val isDraft = releaseJson.optBoolean("draft", false)
        val isPrerelease = releaseJson.optBoolean("prerelease", false)
        if (isDraft || isPrerelease) {
            return@withContext ReleaseFetchResult.Failure("Latest release is not a stable public release.")
        }

        val tagName = releaseJson.optString("tag_name", "").trim()
        if (tagName.isEmpty()) {
            return@withContext ReleaseFetchResult.Failure("GitHub release did not include a version tag.")
        }

        val releaseTitle = releaseJson.optString("name", "").trim().ifEmpty { "RetroGrade $tagName" }
        val releaseNotes = releaseJson.optString("body", "").trim()
        val publishedAt = releaseJson.optString("published_at", "").trim()
        val htmlUrl = releaseJson.optString("html_url", UpdateConstants.RELEASES_URL)
            .takeIf { VersionComparator.isTrustedGitHubHttpsUrl(it) }
            ?: UpdateConstants.RELEASES_URL

        val assets = parseAssets(releaseJson.optJSONArray("assets"))

        // Optionally fetch update.json metadata asset if published with this release
        val metadataAsset = assets.firstOrNull {
            it.name.equals(UpdateConstants.UPDATE_METADATA_ASSET_NAME, ignoreCase = true) &&
                VersionComparator.isTrustedGitHubHttpsUrl(it.downloadUrl) &&
                it.sizeBytes in 1L..UpdateConstants.MAX_METADATA_BYTES
        }
        val metadata = metadataAsset?.let { fetchUpdateMetadata(it.downloadUrl) }

        val selectedApk = VersionComparator.selectBestApkAsset(
            assets = assets,
            deviceAbis = deviceAbis,
            preferredFileName = metadata?.apkFileName
        )

        val resolvedVersionName = (metadata?.versionName?.takeIf { it.isNotBlank() } ?: tagName)
            .removePrefix("v")
            .removePrefix("V")

        // Checksum priority: update.json sha256 -> GitHub asset digest -> sidecar <apk>.sha256 asset -> release notes
        val sidecarSha256Asset = if (metadata?.sha256 == null && selectedApk?.digestSha256 == null && selectedApk != null) {
            assets.firstOrNull {
                it.name.equals("${selectedApk.name}.sha256", ignoreCase = true) &&
                    VersionComparator.isTrustedGitHubHttpsUrl(it.downloadUrl) &&
                    it.sizeBytes in 1L..4096L
            }
        } else {
            null
        }
        val resolvedSha256 = metadata?.sha256
            ?: selectedApk?.digestSha256
            ?: sidecarSha256Asset?.let { fetchSha256Sidecar(it.downloadUrl) }
            ?: VersionComparator.extractSha256FromReleaseNotes(releaseNotes)

        val releaseInfo = GitHubReleaseInfo(
            tagName = tagName,
            versionName = resolvedVersionName,
            versionCode = metadata?.versionCode,
            releaseTitle = releaseTitle,
            releaseNotes = releaseNotes,
            publishedAtIso = metadata?.publishedAtIso ?: publishedAt,
            htmlUrl = htmlUrl,
            isDraft = isDraft,
            isPrerelease = isPrerelease,
            apkAsset = selectedApk,
            metadata = metadata,
            resolvedSha256 = resolvedSha256,
            minSdk = metadata?.minSdk
        )

        ReleaseFetchResult.Success(
            release = releaseInfo,
            etag = response.etag
        )
    }

    private fun parseAssets(array: JSONArray?): List<ReleaseAsset> {
        if (array == null) return emptyList()
        val result = ArrayList<ReleaseAsset>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name", "").trim()
            val url = item.optString("browser_download_url", "").trim()
            if (name.isEmpty() || !VersionComparator.isTrustedGitHubHttpsUrl(url)) continue
            val digest = VersionComparator.normalizeSha256(item.optString("digest", ""))
            result.add(
                ReleaseAsset(
                    name = name,
                    downloadUrl = url,
                    sizeBytes = item.optLong("size", 0L).coerceAtLeast(0L),
                    contentType = item.optString("content_type", ""),
                    digestSha256 = digest
                )
            )
        }
        return result
    }

    private fun fetchUpdateMetadata(url: String): UpdateMetadata? {
        if (!VersionComparator.isTrustedGitHubHttpsUrl(url)) return null
        return runCatching {
            val res = transport.get(
                url = url,
                headers = mapOf(
                    "Accept" to "application/json",
                    "User-Agent" to "RetroGrade-Android/$userAgentVersion"
                ),
                maxBytes = UpdateConstants.MAX_METADATA_BYTES
            )
            if (res.statusCode in 200..299) {
                UpdateMetadata.fromJsonObject(JSONObject(res.body))
            } else {
                null
            }
        }.getOrNull()
    }

    private fun fetchSha256Sidecar(url: String): String? {
        if (!VersionComparator.isTrustedGitHubHttpsUrl(url)) return null
        return runCatching {
            val res = transport.get(
                url = url,
                headers = mapOf(
                    "Accept" to "text/plain",
                    "User-Agent" to "RetroGrade-Android/$userAgentVersion"
                ),
                maxBytes = 4096L
            )
            if (res.statusCode in 200..299) {
                VersionComparator.extractSha256FromReleaseNotes(res.body)
                    ?: VersionComparator.normalizeSha256(res.body.trim().substringBefore(' '))
            } else {
                null
            }
        }.getOrNull()
    }
}

/**
 * Secure, bounded HTTPS transport using Android's standard [HttpURLConnection] with strict
 * redirect host verification and short timeouts for maximum battery efficiency.
 */
class DefaultReleaseHttpTransport : ReleaseHttpTransport {
    override fun get(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long
    ): HttpResponsePayload {
        var currentUrl = url
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (!VersionComparator.isTrustedGitHubHttpsUrl(currentUrl)) {
                throw SecurityException("Untrusted update host blocked.")
            }
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 12_000
                useCaches = false
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = connection.responseCode
                if (code in 301..308) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("Redirect without Location header.")
                    val resolved = URL(URL(currentUrl), location).toString()
                    if (!VersionComparator.isTrustedGitHubHttpsUrl(resolved)) {
                        throw SecurityException("Untrusted redirect target blocked.")
                    }
                    currentUrl = resolved
                    redirects++
                    continue
                }

                val etag = connection.getHeaderField("ETag")
                val rateRemaining = connection.getHeaderField("X-RateLimit-Remaining")?.toIntOrNull()
                if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    return HttpResponsePayload(code, "", etag, rateRemaining)
                }

                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = if (stream != null) {
                    stream.use { input ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw IOException("Response payload exceeded safety limit.")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                } else {
                    ""
                }
                return HttpResponsePayload(
                    statusCode = code,
                    body = body,
                    etag = etag,
                    rateLimitRemaining = rateRemaining
                )
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects while contacting GitHub.")
    }

    companion object {
        private const val MAX_REDIRECTS = 5
    }
}
