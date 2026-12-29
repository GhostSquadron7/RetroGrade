package com.example.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

data class InspectedApkInfo(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdkVersion: Int,
    val signingCertSha256Set: Set<String>,
    val nativeAbis: Set<String>
)

interface ApkPackageInspector {
    fun getInstalledSigningCertSha256Set(): Set<String>
    fun inspectArchive(apkFile: File): InspectedApkInfo?
}

enum class ApkVerificationFailureKind {
    SIGNING_MISMATCH,
    INTEGRITY_OR_CORRUPT,
    VERSION_OR_DOWNGRADE,
    PACKAGE_MISMATCH,
    DEVICE_INCOMPATIBLE,
    OTHER
}

sealed interface ApkVerificationResult {
    data class Valid(
        val apkFile: File,
        val versionName: String,
        val versionCode: Long,
        val sha256Hex: String
    ) : ApkVerificationResult

    data class Invalid(
        val reason: String,
        val failureKind: ApkVerificationFailureKind = ApkVerificationFailureKind.OTHER
    ) : ApkVerificationResult
}

/**
 * Multi-layer local APK security & compatibility verifier executed strictly before invoking
 * Android's native PackageInstaller.
 *
 * Verifies:
 * 1. File confinement inside app-private updates cache & ZIP/APK magic header integrity.
 * 2. Exact file size (when declared).
 * 3. SHA-256 digest match (when provided by update.json, GitHub asset digest, or release notes).
 * 4. Exact Application ID match (`com.aistudio.snapora.vxkrmp`).
 * 5. Strictly greater `versionCode` (blocks downgrades and same-version replays).
 * 6. Signing certificate compatibility against the currently installed RetroGrade APK.
 * 7. Android `minSdkVersion` compatibility against current device SDK.
 * 8. Native CPU ABI compatibility (universal or matching `Build.SUPPORTED_ABIS`).
 */
class ApkSecurityVerifier(
    private val context: Context,
    private val inspector: ApkPackageInspector = AndroidApkPackageInspector(context),
    private val deviceSdkInt: Int = Build.VERSION.SDK_INT,
    private val deviceAbis: Array<String> = Build.SUPPORTED_ABIS ?: arrayOf("arm64-v8a")
) {
    fun getInstalledSigningCertSha256Set(): Set<String> = inspector.getInstalledSigningCertSha256Set()

    /**
     * Checks whether a release's published X.509 signing certificate SHA-256 fingerprint (from
     * `update.json`, strictly distinct from the APK file SHA-256 checksum) is compatible with the
     * currently installed RetroGrade APK before downloading the binary.
     */
    fun isRemoteSigningCertCompatibleWithInstalled(remoteSigningCertSha256: String?): Boolean {
        val normalizedRemote = VersionComparator.normalizeSha256(
            remoteSigningCertSha256?.replace(":", "")?.replace(" ", "")
        ) ?: return true
        val installedCerts = inspector.getInstalledSigningCertSha256Set()
        if (installedCerts.isEmpty()) return true
        return normalizedRemote in installedCerts
    }

    suspend fun verifyDownloadedApk(
        apkFile: File,
        installedVersion: InstalledAppVersion,
        expectedFileSizeBytes: Long?,
        expectedSha256Hex: String?,
        precomputedSha256Hex: String? = null,
        expectedSigningCertSha256: String? = null
    ): ApkVerificationResult = withContext(Dispatchers.Default) {
        // 1. Confined file existence & ZIP header integrity
        val updatesDir = File(context.cacheDir, ApkDownloader.UPDATES_DIR_NAME).canonicalPath
        val apkCanonical = runCatching { apkFile.canonicalPath }.getOrNull()
        if (apkCanonical == null || !apkCanonical.startsWith(updatesDir + File.separator)) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Downloaded update path is invalid.",
                failureKind = ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT
            )
        }
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() < 64L) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Downloaded APK file is missing or corrupted.",
                failureKind = ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT
            )
        }
        if (!hasValidZipMagicHeader(apkFile)) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Downloaded file is not a valid Android APK package.",
                failureKind = ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT
            )
        }

        // 2. Expected size check
        if (expectedFileSizeBytes != null && expectedFileSizeBytes > 0L && apkFile.length() != expectedFileSizeBytes) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Downloaded APK size (${apkFile.length()} bytes) does not match expected size ($expectedFileSizeBytes bytes).",
                failureKind = ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT
            )
        }

        // 3. APK file SHA-256 checksum verification (strictly separate from X.509 signing certificate SHA-256)
        val actualSha = precomputedSha256Hex?.lowercase(Locale.US) ?: computeFileSha256(apkFile)
        val normalizedExpectedSha = VersionComparator.normalizeSha256(expectedSha256Hex)
        if (normalizedExpectedSha != null) {
            val matches = MessageDigest.isEqual(
                actualSha.toByteArray(Charsets.UTF_8),
                normalizedExpectedSha.toByteArray(Charsets.UTF_8)
            )
            if (!matches) {
                return@withContext ApkVerificationResult.Invalid(
                    reason = "APK integrity verification failed: SHA-256 checksum mismatch.",
                    failureKind = ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT
                )
            }
        }

        // 4. PackageArchiveInfo metadata, versionCode, minSdk, ABI & signing certificate checks
        val archiveInfo = inspector.inspectArchive(apkFile)
            ?: return@withContext ApkVerificationResult.Invalid(
                reason = "Could not read Android package metadata from the downloaded APK.",
                failureKind = ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT
            )

        if (archiveInfo.packageName != installedVersion.applicationId) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Incompatible application ID (${archiveInfo.packageName}). Expected ${installedVersion.applicationId}.",
                failureKind = ApkVerificationFailureKind.PACKAGE_MISMATCH
            )
        }

        if (archiveInfo.versionCode <= installedVersion.versionCode) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Update blocked: APK versionCode (${archiveInfo.versionCode}) is not newer than installed (${installedVersion.versionCode}).",
                failureKind = ApkVerificationFailureKind.VERSION_OR_DOWNGRADE
            )
        }

        if (archiveInfo.minSdkVersion > deviceSdkInt) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "This update requires Android API ${archiveInfo.minSdkVersion}, which is newer than this device (API $deviceSdkInt).",
                failureKind = ApkVerificationFailureKind.DEVICE_INCOMPATIBLE
            )
        }

        if (archiveInfo.nativeAbis.isNotEmpty()) {
            val compatibleAbi = archiveInfo.nativeAbis.any { abi ->
                deviceAbis.any { supported -> supported.equals(abi, ignoreCase = true) }
            }
            if (!compatibleAbi) {
                return@withContext ApkVerificationResult.Invalid(
                    reason = "Downloaded APK architecture (${archiveInfo.nativeAbis.joinToString()}) is not compatible with this device.",
                    failureKind = ApkVerificationFailureKind.DEVICE_INCOMPATIBLE
                )
            }
        }

        if (archiveInfo.signingCertSha256Set.isEmpty()) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Update rejected: downloaded APK is unsigned or has an unreadable signing certificate.",
                failureKind = ApkVerificationFailureKind.SIGNING_MISMATCH
            )
        }

        val normalizedExpectedCert = VersionComparator.normalizeSha256(
            expectedSigningCertSha256?.replace(":", "")?.replace(" ", "")
        )
        if (normalizedExpectedCert != null && normalizedExpectedCert !in archiveInfo.signingCertSha256Set) {
            return@withContext ApkVerificationResult.Invalid(
                reason = "Update rejected: downloaded APK signing certificate does not match the release metadata fingerprint.",
                failureKind = ApkVerificationFailureKind.SIGNING_MISMATCH
            )
        }

        val installedCerts = inspector.getInstalledSigningCertSha256Set()
        if (installedCerts.isNotEmpty()) {
            val sharedCert = installedCerts.intersect(archiveInfo.signingCertSha256Set)
            if (sharedCert.isEmpty()) {
                return@withContext ApkVerificationResult.Invalid(
                    reason = "Update rejected: APK signing certificate does not match the installed RetroGrade app.",
                    failureKind = ApkVerificationFailureKind.SIGNING_MISMATCH
                )
            }
        }

        ApkVerificationResult.Valid(
            apkFile = apkFile,
            versionName = archiveInfo.versionName,
            versionCode = archiveInfo.versionCode,
            sha256Hex = actualSha
        )
    }

    private fun hasValidZipMagicHeader(file: File): Boolean = runCatching {
        FileInputStream(file).use { input ->
            val header = ByteArray(4)
            input.read(header) == 4 &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() &&
                header[3] == 0x04.toByte()
        }
    }.getOrDefault(false)

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

class AndroidApkPackageInspector(
    private val context: Context
) : ApkPackageInspector {

    @Suppress("DEPRECATION")
    override fun getInstalledSigningCertSha256Set(): Set<String> = runCatching {
        val pm = context.packageManager
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        extractCertDigests(info)
    }.getOrDefault(emptySet())

    @Suppress("DEPRECATION")
    override fun inspectArchive(apkFile: File): InspectedApkInfo? = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: return null

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        val minSdk = info.applicationInfo?.minSdkVersion ?: 26
        val certs = extractCertDigests(info)
        val abis = inspectNativeAbis(apkFile)

        InspectedApkInfo(
            packageName = info.packageName.orEmpty(),
            versionName = info.versionName.orEmpty(),
            versionCode = versionCode,
            minSdkVersion = minSdk,
            signingCertSha256Set = certs,
            nativeAbis = abis
        )
    }.getOrNull()

    private fun inspectNativeAbis(apkFile: File): Set<String> = runCatching {
        val abis = LinkedHashSet<String>()
        ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                if (name.startsWith("lib/") && name.endsWith(".so")) {
                    val parts = name.split('/')
                    if (parts.size >= 3 && parts[1].isNotBlank()) {
                        abis.add(parts[1])
                    }
                }
            }
        }
        abis
    }.getOrDefault(emptySet())

    @Suppress("DEPRECATION")
    private fun extractCertDigests(info: PackageInfo): Set<String> {
        val sigs: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            } ?: emptyArray()
        } else {
            info.signatures ?: emptyArray()
        }

        val digests = LinkedHashSet<String>(sigs.size)
        for (sig in sigs) {
            val sha = MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
            digests.add(sha)
        }
        return digests
    }
}
