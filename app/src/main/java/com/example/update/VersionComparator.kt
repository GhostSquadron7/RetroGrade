package com.example.update

import java.net.URI
import java.util.Locale

/**
 * Pure, deterministic logic for semantic version comparison, downgrade prevention,
 * APK asset selection, trusted HTTPS host validation, and SHA-256 extraction.
 */
object VersionComparator {

    private val SEMVER_REGEX = Regex(
        pattern = """^[vV]?\s*(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:[-+]([0-9A-Za-z.\-]+))?$"""
    )

    private val SHA256_REGEX = Regex(
        pattern = """(?i)(?:sha[-_]?256\s*[:=]\s*`?|sha256:)([a-f0-9]{64})"""
    )

    private val TRUSTED_GITHUB_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "raw.githubusercontent.com"
    )

    private val KNOWN_ABI_TOKENS = listOf(
        "arm64-v8a",
        "armeabi-v7a",
        "x86_64",
        "x86"
    )

    fun parseSemanticVersion(raw: String?): SemanticVersion? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
        val match = SEMVER_REGEX.matchEntire(cleaned) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: 0
        val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: 0
        val pre = match.groupValues[4].takeIf { it.isNotBlank() }
        return SemanticVersion(major, minor, patch, pre)
    }

    /**
     * Determines whether a remote stable GitHub release is strictly newer than the installed build.
     *
     * Rules:
     * - Rejects drafts & prereleases.
     * - Prevents downgrades (never offers an older versionCode or older semantic version).
     * - Prefers numeric `versionCode` comparison whenever available.
     * - Falls back to accurate numeric semantic version comparison (e.g. `v1.10.0 > v1.9.0`).
     */
    fun isUpdateAvailable(
        installedVersionName: String,
        installedVersionCode: Long,
        remoteVersionName: String,
        remoteVersionCode: Long?,
        isDraft: Boolean = false,
        isPrerelease: Boolean = false
    ): Boolean {
        if (isDraft || isPrerelease) return false

        val installedSem = parseSemanticVersion(installedVersionName)
        val remoteSem = parseSemanticVersion(remoteVersionName)

        // Never offer a prerelease semantic tag as a stable update
        if (remoteSem?.preRelease != null) return false

        if (remoteVersionCode != null && remoteVersionCode > 0L && installedVersionCode > 0L) {
            if (remoteVersionCode < installedVersionCode) return false
            if (remoteVersionCode > installedVersionCode) {
                // Also verify semantic version isn't strictly older (guards against accidental tag mismatch)
                if (installedSem != null && remoteSem != null && remoteSem < installedSem) {
                    return false
                }
                return true
            }
            // Equal versionCode: already installed
            return false
        }

        // Fallback when remote versionCode is not provided by older releases
        if (installedSem != null && remoteSem != null) {
            return remoteSem > installedSem
        }
        return false
    }

    /**
     * Selects the best compatible signed release APK from GitHub release assets.
     *
     * Strictly ignores source archives, AAB bundles, unsigned builds, debug builds,
     * test APKs, untrusted URLs, and APKs built solely for an incompatible CPU ABI.
     */
    fun selectBestApkAsset(
        assets: List<ReleaseAsset>,
        deviceAbis: Array<String>,
        preferredFileName: String? = null
    ): ReleaseAsset? {
        val candidates = assets.filter { asset ->
            val lower = asset.name.lowercase(Locale.US)
            lower.endsWith(".apk") &&
                !lower.contains("unsigned") &&
                !lower.contains("androidtest") &&
                !lower.contains("-debug") &&
                !lower.contains("_debug") &&
                isTrustedGitHubHttpsUrl(asset.downloadUrl)
        }
        if (candidates.isEmpty()) return null

        // If update.json specifies a trusted exact filename and it passes compatibility checks, prioritize it
        if (!preferredFileName.isNullOrBlank()) {
            val exact = candidates.firstOrNull {
                it.name.equals(preferredFileName.trim(), ignoreCase = true) &&
                    isAssetAbiCompatible(it.name, deviceAbis)
            }
            if (exact != null) return exact
        }

        val compatible = candidates.filter { isAssetAbiCompatible(it.name, deviceAbis) }
        if (compatible.isEmpty()) return null

        return compatible.maxByOrNull { scoreApkAsset(it.name, deviceAbis) }
    }

    fun isAssetAbiCompatible(fileName: String, deviceAbis: Array<String>): Boolean {
        val lower = fileName.lowercase(Locale.US)
        val matchedAbi = KNOWN_ABI_TOKENS.firstOrNull { lower.contains(it) } ?: return true // universal
        return deviceAbis.any { it.equals(matchedAbi, ignoreCase = true) }
    }

    private fun scoreApkAsset(fileName: String, deviceAbis: Array<String>): Int {
        val lower = fileName.lowercase(Locale.US)
        var score = 0
        if (lower == "retrograde.apk") score += 200
        if (lower.contains("universal")) score += 160
        val matchedAbi = KNOWN_ABI_TOKENS.firstOrNull { lower.contains(it) }
        if (matchedAbi == null) {
            // Universal APK without ABI suffix is preferred for maximum device compatibility
            score += 140
        } else {
            val abiIndex = deviceAbis.indexOfFirst { it.equals(matchedAbi, ignoreCase = true) }
            if (abiIndex >= 0) {
                score += (100 - abiIndex * 20).coerceAtLeast(10)
            }
        }
        if (lower.contains("release")) score += 30
        if (lower.contains("retrograde")) score += 25
        return score
    }

    /**
     * Validates that an outbound API or download URL strictly uses HTTPS and points to
     * an official GitHub / GitHub release CDN host.
     */
    fun isTrustedGitHubHttpsUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme?.lowercase(Locale.US)
            val host = uri.host?.lowercase(Locale.US)
            scheme == "https" && host != null && host in TRUSTED_GITHUB_HOSTS
        }.getOrDefault(false)
    }

    fun extractSha256FromReleaseNotes(notes: String?): String? {
        if (notes.isNullOrBlank()) return null
        return SHA256_REGEX.find(notes)
            ?.groupValues
            ?.getOrNull(1)
            ?.lowercase(Locale.US)
    }

    fun normalizeSha256(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().lowercase(Locale.US).removePrefix("sha256:")
        return cleaned.takeIf { it.matches(Regex("^[a-f0-9]{64}$")) }
    }

    fun sanitizeApkFileName(rawName: String?): String {
        val base = rawName?.substringAfterLast('/')?.substringAfterLast('\\').orEmpty()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "RetroGrade-update.apk" }
        return if (base.lowercase(Locale.US).endsWith(".apk")) base else "$base.apk"
    }
}
