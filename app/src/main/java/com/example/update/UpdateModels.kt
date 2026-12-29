package com.example.update

import androidx.compose.runtime.Immutable
import org.json.JSONObject

object UpdateConstants {
    const val REPO_OWNER = "GhostSquadron7"
    const val REPO_NAME = "RetroGrade"
    const val REPO_URL = "https://github.com/GhostSquadron7/RetroGrade"
    const val RELEASES_URL = "https://github.com/GhostSquadron7/RetroGrade/releases"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/GhostSquadron7/RetroGrade/releases/latest"
    const val EXPECTED_APPLICATION_ID = "com.aistudio.snapora.vxkrmp"
    const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    const val UPDATE_METADATA_ASSET_NAME = "update.json"
    const val MAX_METADATA_BYTES = 128 * 1024L
    const val MIN_FREE_STORAGE_HEADROOM_BYTES = 32L * 1024L * 1024L
}

@Immutable
data class InstalledAppVersion(
    val versionName: String,
    val versionCode: Long,
    val applicationId: String
)

@Immutable
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        // Stable release (null preRelease) is strictly newer than any prerelease of same x.y.z
        if (preRelease == null && other.preRelease == null) return 0
        if (preRelease == null) return 1
        if (other.preRelease == null) return -1
        return comparePreRelease(preRelease, other.preRelease)
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val partsA = a.split('.', '-')
        val partsB = b.split('.', '-')
        val count = maxOf(partsA.size, partsB.size)
        for (i in 0 until count) {
            val pa = partsA.getOrNull(i) ?: return -1
            val pb = partsB.getOrNull(i) ?: return 1
            val numA = pa.toIntOrNull()
            val numB = pb.toIntOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1
                numB != null -> 1
                else -> pa.compareTo(pb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    override fun toString(): String =
        if (preRelease.isNullOrBlank()) "$major.$minor.$patch"
        else "$major.$minor.$patch-$preRelease"
}

@Immutable
data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val contentType: String = "",
    val digestSha256: String? = null
)

@Immutable
data class UpdateMetadata(
    val versionName: String,
    val versionCode: Long?,
    val applicationId: String?,
    val minSdk: Int?,
    val apkFileName: String?,
    val apkSizeBytes: Long?,
    val sha256: String?,
    val signingCertSha256: String? = null,
    val releaseNotes: String? = null,
    val publishedAtIso: String? = null
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("versionName", versionName)
        if (versionCode != null) put("versionCode", versionCode)
        if (!applicationId.isNullOrBlank()) put("applicationId", applicationId)
        if (minSdk != null) put("minSdk", minSdk)
        if (!apkFileName.isNullOrBlank()) put("apkFileName", apkFileName)
        if (apkSizeBytes != null) put("apkSizeBytes", apkSizeBytes)
        if (!sha256.isNullOrBlank()) put("sha256", sha256)
        if (!signingCertSha256.isNullOrBlank()) put("signingCertSha256", signingCertSha256)
        if (!releaseNotes.isNullOrBlank()) put("releaseNotes", releaseNotes)
        if (!publishedAtIso.isNullOrBlank()) put("publishedAt", publishedAtIso)
    }

    companion object {
        private fun normalizeHexSha256(raw: String): String? = raw
            .trim()
            .lowercase()
            .removePrefix("sha256:")
            .replace(":", "")
            .replace(" ", "")
            .takeIf { it.matches(Regex("^[a-f0-9]{64}$")) }

        fun fromJsonObject(obj: JSONObject?): UpdateMetadata? {
            if (obj == null) return null
            val versionName = obj.optString("versionName", "")
                .ifBlank { obj.optString("version", "") }
                .trim()
            if (versionName.isEmpty()) return null
            val versionCode = when {
                obj.has("versionCode") -> obj.optLong("versionCode", -1L).takeIf { it > 0L }
                else -> null
            }
            val minSdk = if (obj.has("minSdk")) obj.optInt("minSdk", -1).takeIf { it > 0 } else null
            val apkSize = when {
                obj.has("apkSizeBytes") -> obj.optLong("apkSizeBytes", -1L).takeIf { it > 0L }
                obj.has("fileSize") -> obj.optLong("fileSize", -1L).takeIf { it > 0L }
                else -> null
            }
            val sha = normalizeHexSha256(
                obj.optString("sha256", "").ifBlank { obj.optString("checksum", "") }
            )
            val signingCertSha = normalizeHexSha256(
                obj.optString("signingCertSha256", "")
                    .ifBlank { obj.optString("signingCertificateSha256", "") }
            )
            return UpdateMetadata(
                versionName = versionName.removePrefix("v").removePrefix("V"),
                versionCode = versionCode,
                applicationId = obj.optString("applicationId", "").trim().takeIf { it.isNotEmpty() },
                minSdk = minSdk,
                apkFileName = obj.optString("apkFileName", "")
                    .ifBlank { obj.optString("filename", "") }
                    .trim()
                    .takeIf { it.isNotEmpty() },
                apkSizeBytes = apkSize,
                sha256 = sha,
                signingCertSha256 = signingCertSha,
                releaseNotes = obj.optString("releaseNotes", "").trim().takeIf { it.isNotEmpty() },
                publishedAtIso = obj.optString("publishedAt", "").trim().takeIf { it.isNotEmpty() }
            )
        }
    }
}

@Immutable
data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Long?,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAtIso: String,
    val htmlUrl: String,
    val isDraft: Boolean,
    val isPrerelease: Boolean,
    val apkAsset: ReleaseAsset?,
    val metadata: UpdateMetadata?,
    val resolvedSha256: String?,
    val minSdk: Int?
) {
    val effectiveApkSizeBytes: Long
        get() = apkAsset?.sizeBytes?.takeIf { it > 0L } ?: metadata?.apkSizeBytes ?: 0L

    fun toCacheJson(): String = JSONObject().apply {
        put("tagName", tagName)
        put("versionName", versionName)
        if (versionCode != null) put("versionCode", versionCode)
        put("releaseTitle", releaseTitle)
        put("releaseNotes", releaseNotes)
        put("publishedAtIso", publishedAtIso)
        put("htmlUrl", htmlUrl)
        put("isDraft", isDraft)
        put("isPrerelease", isPrerelease)
        if (resolvedSha256 != null) put("resolvedSha256", resolvedSha256)
        if (minSdk != null) put("minSdk", minSdk)
        if (apkAsset != null) {
            put(
                "apkAsset",
                JSONObject()
                    .put("name", apkAsset.name)
                    .put("downloadUrl", apkAsset.downloadUrl)
                    .put("sizeBytes", apkAsset.sizeBytes)
                    .put("contentType", apkAsset.contentType)
                    .apply { if (apkAsset.digestSha256 != null) put("digestSha256", apkAsset.digestSha256) }
            )
        }
        if (metadata != null) {
            put("metadata", metadata.toJsonObject())
        }
    }.toString()

    companion object {
        fun fromCacheJson(raw: String?): GitHubReleaseInfo? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                val tag = obj.optString("tagName", "").trim()
                val versionName = obj.optString("versionName", "").trim()
                if (tag.isEmpty() || versionName.isEmpty()) return null
                val assetObj = obj.optJSONObject("apkAsset")
                val apkAsset = if (assetObj != null) {
                    val dlUrl = assetObj.optString("downloadUrl", "")
                    if (VersionComparator.isTrustedGitHubHttpsUrl(dlUrl)) {
                        ReleaseAsset(
                            name = assetObj.optString("name", "RetroGrade.apk"),
                            downloadUrl = dlUrl,
                            sizeBytes = assetObj.optLong("sizeBytes", 0L),
                            contentType = assetObj.optString("contentType", ""),
                            digestSha256 = assetObj.optString("digestSha256", "").takeIf { it.isNotBlank() }
                        )
                    } else null
                } else null

                GitHubReleaseInfo(
                    tagName = tag,
                    versionName = versionName,
                    versionCode = if (obj.has("versionCode")) obj.optLong("versionCode", -1L).takeIf { it > 0L } else null,
                    releaseTitle = obj.optString("releaseTitle", tag),
                    releaseNotes = obj.optString("releaseNotes", ""),
                    publishedAtIso = obj.optString("publishedAtIso", ""),
                    htmlUrl = obj.optString("htmlUrl", UpdateConstants.RELEASES_URL)
                        .takeIf { VersionComparator.isTrustedGitHubHttpsUrl(it) }
                        ?: UpdateConstants.RELEASES_URL,
                    isDraft = obj.optBoolean("isDraft", false),
                    isPrerelease = obj.optBoolean("isPrerelease", false),
                    apkAsset = apkAsset,
                    metadata = UpdateMetadata.fromJsonObject(obj.optJSONObject("metadata")),
                    resolvedSha256 = obj.optString("resolvedSha256", "").takeIf { it.isNotBlank() },
                    minSdk = if (obj.has("minSdk")) obj.optInt("minSdk", -1).takeIf { it > 0 } else null
                )
            }.getOrNull()
        }
    }
}

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val release: GitHubReleaseInfo?) : UpdateStatus
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateStatus
    data class Downloading(
        val release: GitHubReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateStatus {
        val progressFraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
    }

    data class Verifying(val release: GitHubReleaseInfo) : UpdateStatus
    data class PermissionRequired(
        val release: GitHubReleaseInfo,
        val verifiedApkPath: String
    ) : UpdateStatus

    data class ReadyToInstall(
        val release: GitHubReleaseInfo,
        val verifiedApkPath: String
    ) : UpdateStatus

    data class Installing(val release: GitHubReleaseInfo) : UpdateStatus
    data class Error(
        val message: String,
        val isOffline: Boolean = false,
        val canRetryDownload: Boolean = false,
        val isSigningMismatch: Boolean = false,
        val release: GitHubReleaseInfo? = null
    ) : UpdateStatus
}

@Immutable
data class UpdateUiState(
    val installedVersion: InstalledAppVersion,
    val status: UpdateStatus = UpdateStatus.Idle,
    val latestRelease: GitHubReleaseInfo? = null,
    val lastCheckedAtMs: Long = 0L,
    val autoCheckEnabled: Boolean = false,
    val verifiedJustUpdatedBanner: String? = null
)
