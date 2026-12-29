package com.example.update

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.BuildConfig
import com.example.data.local.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates on-demand GitHub Releases checking, streaming APK downloads, cryptographic/signing
 * verification, permission gating, and native Android in-place installation.
 *
 * Battery efficiency guarantees:
 * - Zero background services, zero WorkManager jobs, zero AlarmManager wakeups, zero polling loops.
 * - Optional automatic checking runs strictly in the foreground at most once every 24 hours,
 *   never downloads automatically, and is disabled by default.
 * - Cleans up obsolete cached APK files automatically after a verified upgrade.
 */
class AppUpdateManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val releaseClient: GitHubReleaseClient = GitHubReleaseClient(
        userAgentVersion = resolveInstalledVersion(context).versionName
    ),
    private val downloader: ApkDownloader = ApkDownloader(
        context = context,
        userAgentVersion = resolveInstalledVersion(context).versionName
    ),
    private val verifier: ApkSecurityVerifier = ApkSecurityVerifier(context),
    private val installer: ApkPackageInstaller = ApkPackageInstaller(context),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val networkAvailabilityChecker: () -> Boolean = { isNetworkAvailable(context) },
    private val installedVersionProvider: () -> InstalledAppVersion = { resolveInstalledVersion(context) },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(
        UpdateUiState(installedVersion = installedVersionProvider())
    )
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val isHydrated = AtomicBoolean(false)
    @Volatile private var checkJob: Job? = null
    @Volatile private var downloadJob: Job? = null

    init {
        scope.launch {
            UpdateInstallEventBus.events.collect { event ->
                handleInstallEvent(event)
            }
        }
    }

    /**
     * Loads cached update info from DataStore, detects post-upgrade restarts, and removes
     * obsolete cached APK files without touching the network.
     */
    suspend fun hydrateIfNeeded() {
        val installed = installedVersionProvider()
        val settings = settingsRepository.settingsFlow.firstOrNull()
        val cachedRelease = GitHubReleaseInfo.fromCacheJson(settings?.cachedReleaseJson)
        val lastChecked = settings?.lastUpdateCheckTimestampMs ?: 0L
        val autoCheck = settings?.autoCheckUpdatesEnabled ?: false
        val previousObservedCode = settings?.lastObservedVersionCode ?: 0L
        var incompatibleKey = settings?.incompatibleReleaseKey.orEmpty()

        var upgradedBanner: String? = _uiState.value.verifiedJustUpdatedBanner
        if (previousObservedCode in 1L until installed.versionCode) {
            // App was successfully upgraded in place! Clean up obsolete downloaded APKs immediately.
            downloader.cleanupObsoleteApks()
            upgradedBanner = "Updated to RetroGrade v${installed.versionName}"
            settingsRepository.setLastObservedVersionCode(installed.versionCode)
            if (incompatibleKey.isNotBlank()) {
                incompatibleKey = ""
                settingsRepository.setIncompatibleReleaseKey(null)
            }
        } else if (previousObservedCode == 0L) {
            settingsRepository.setLastObservedVersionCode(installed.versionCode)
        }

        val initialStatus = if (cachedRelease != null && isNewerThanInstalled(installed, cachedRelease)) {
            val cachedKey = releaseCompatibilityKey(cachedRelease)
            val preCheckMismatch = !verifier.isRemoteSigningCertCompatibleWithInstalled(
                cachedRelease.metadata?.signingCertSha256
            )
            if (preCheckMismatch || incompatibleKey == cachedKey) {
                UpdateStatus.Error(
                    message = buildSigningMismatchMessage(cachedRelease),
                    canRetryDownload = false,
                    isSigningMismatch = true,
                    release = cachedRelease
                )
            } else {
                UpdateStatus.UpdateAvailable(cachedRelease)
            }
        } else if (cachedRelease != null && lastChecked > 0L) {
            UpdateStatus.UpToDate(cachedRelease)
        } else {
            UpdateStatus.Idle
        }

        _uiState.update { current ->
            val preserveActiveTransfer = current.status is UpdateStatus.Downloading ||
                current.status is UpdateStatus.Verifying ||
                current.status is UpdateStatus.PermissionRequired ||
                current.status is UpdateStatus.ReadyToInstall ||
                current.status is UpdateStatus.Installing
            current.copy(
                installedVersion = installed,
                status = if (preserveActiveTransfer) current.status else initialStatus,
                latestRelease = cachedRelease ?: current.latestRelease,
                lastCheckedAtMs = lastChecked,
                autoCheckEnabled = autoCheck,
                verifiedJustUpdatedBanner = upgradedBanner
            )
        }
        isHydrated.set(true)
    }

    fun setAutoCheckEnabled(enabled: Boolean) {
        _uiState.update { it.copy(autoCheckEnabled = enabled) }
        scope.launch {
            settingsRepository.setAutoCheckUpdatesEnabled(enabled)
        }
    }

    /**
     * Triggered strictly in the foreground when app becomes active (if user opted in).
     * Never runs in background, never exceeds once per 24 hours, never auto-downloads.
     */
    fun triggerForegroundAutoCheckIfDue() {
        scope.launch {
            if (!isHydrated.get()) hydrateIfNeeded()
            val settings = settingsRepository.settingsFlow.firstOrNull() ?: return@launch
            if (!settings.autoCheckUpdatesEnabled) return@launch
            val now = clockMs()
            val elapsed = now - settings.lastUpdateCheckTimestampMs
            if (settings.lastUpdateCheckTimestampMs > 0L && elapsed < UpdateConstants.AUTO_CHECK_INTERVAL_MS) {
                return@launch
            }
            if (!networkAvailabilityChecker()) return@launch
            checkForUpdatesInternal(manual = false)
        }
    }

    /**
     * Manual "Check for Updates" action from Settings.
     */
    fun checkForUpdatesManually() {
        if (checkJob?.isActive == true || downloadJob?.isActive == true) return
        checkJob = scope.launch {
            if (!isHydrated.get()) hydrateIfNeeded()
            checkForUpdatesInternal(manual = true)
        }
    }

    internal suspend fun checkForUpdatesInternal(manual: Boolean) {
        val installed = installedVersionProvider()
        if (!networkAvailabilityChecker()) {
            if (manual) {
                _uiState.update {
                    it.copy(
                        installedVersion = installed,
                        status = UpdateStatus.Error(
                            message = "You're offline. Connect to the internet to check GitHub for updates.",
                            isOffline = true
                        )
                    )
                }
            }
            return
        }

        if (manual) {
            _uiState.update {
                it.copy(
                    installedVersion = installed,
                    status = UpdateStatus.Checking
                )
            }
        }

        val settings = settingsRepository.settingsFlow.firstOrNull()
        val cachedEtag = settings?.lastUpdateCheckEtag?.takeIf { it.isNotBlank() }
        val cachedRelease = GitHubReleaseInfo.fromCacheJson(settings?.cachedReleaseJson)

        when (val result = releaseClient.fetchLatestStableRelease(cachedEtag = cachedEtag)) {
            is ReleaseFetchResult.Success -> {
                val now = clockMs()
                settingsRepository.recordUpdateCheckResult(
                    checkedAtMs = now,
                    etag = result.etag,
                    cachedReleaseJson = result.release.toCacheJson()
                )
                applyResolvedRelease(
                    installed = installed,
                    release = result.release,
                    checkedAtMs = now
                )
            }
            ReleaseFetchResult.NotModified -> {
                val now = clockMs()
                settingsRepository.recordUpdateCheckResult(
                    checkedAtMs = now,
                    etag = cachedEtag,
                    cachedReleaseJson = cachedRelease?.toCacheJson()
                )
                if (cachedRelease != null) {
                    applyResolvedRelease(
                        installed = installed,
                        release = cachedRelease,
                        checkedAtMs = now
                    )
                } else if (manual) {
                    // Edge case: server returned 304 without local cache — retry cleanly without ETag
                    val retry = releaseClient.fetchLatestStableRelease(cachedEtag = null)
                    if (retry is ReleaseFetchResult.Success) {
                        settingsRepository.recordUpdateCheckResult(now, retry.etag, retry.release.toCacheJson())
                        applyResolvedRelease(installed, retry.release, now)
                    } else {
                        _uiState.update {
                            it.copy(status = UpdateStatus.UpToDate(null), lastCheckedAtMs = now)
                        }
                    }
                }
            }
            is ReleaseFetchResult.Failure -> {
                if (manual) {
                    _uiState.update {
                        it.copy(
                            installedVersion = installed,
                            status = UpdateStatus.Error(
                                message = result.message,
                                isOffline = result.isOffline
                            )
                        )
                    }
                }
            }
        }
    }

    private suspend fun applyResolvedRelease(
        installed: InstalledAppVersion,
        release: GitHubReleaseInfo,
        checkedAtMs: Long
    ) {
        val newer = isNewerThanInstalled(installed, release)
        val hasCompatibleMinSdk = release.minSdk == null || release.minSdk <= Build.VERSION.SDK_INT
        val metadataAppId = release.metadata?.applicationId?.takeIf { it.isNotBlank() }
        val hasMatchingAppId = metadataAppId == null || metadataAppId == installed.applicationId
        val hasCompatibleApk = release.apkAsset != null
        val releaseKey = releaseCompatibilityKey(release)
        val previouslyRejectedMismatch =
            settingsRepository.settingsFlow.firstOrNull()?.incompatibleReleaseKey == releaseKey
        val metadataSigningCompatible = verifier.isRemoteSigningCertCompatibleWithInstalled(
            release.metadata?.signingCertSha256
        )

        val nextStatus = when {
            newer && !hasMatchingAppId -> UpdateStatus.Error(
                message = "Update blocked: release metadata targets package $metadataAppId instead of this app.",
                canRetryDownload = false,
                release = release
            )
            newer && (!metadataSigningCompatible || previouslyRejectedMismatch) -> {
                settingsRepository.setIncompatibleReleaseKey(releaseKey)
                UpdateStatus.Error(
                    message = buildSigningMismatchMessage(release),
                    canRetryDownload = false,
                    isSigningMismatch = true,
                    release = release
                )
            }
            newer && hasCompatibleMinSdk && hasCompatibleApk -> {
                if (previouslyRejectedMismatch) {
                    settingsRepository.setIncompatibleReleaseKey(null)
                }
                UpdateStatus.UpdateAvailable(release)
            }
            newer && !hasCompatibleMinSdk -> UpdateStatus.Error(
                message = "RetroGrade v${release.versionName} requires Android API ${release.minSdk}, which is newer than this device.",
                canRetryDownload = false,
                release = release
            )
            newer && !hasCompatibleApk -> UpdateStatus.Error(
                message = "RetroGrade v${release.versionName} was found on GitHub, but no compatible signed APK asset is attached yet.",
                canRetryDownload = false,
                release = release
            )
            else -> UpdateStatus.UpToDate(release)
        }

        _uiState.update {
            it.copy(
                installedVersion = installed,
                status = nextStatus,
                latestRelease = release,
                lastCheckedAtMs = checkedAtMs
            )
        }
    }

    private fun releaseCompatibilityKey(release: GitHubReleaseInfo): String =
        "${release.tagName}:${release.versionCode ?: 0L}:${release.metadata?.signingCertSha256.orEmpty()}"

    private fun buildSigningMismatchMessage(release: GitHubReleaseInfo): String =
        "Update rejected: RetroGrade v${release.versionName} uses a different signing certificate than this installed build and cannot be installed in place."

    private fun isNewerThanInstalled(
        installed: InstalledAppVersion,
        release: GitHubReleaseInfo
    ): Boolean = VersionComparator.isUpdateAvailable(
        installedVersionName = installed.versionName,
        installedVersionCode = installed.versionCode,
        remoteVersionName = release.versionName,
        remoteVersionCode = release.versionCode,
        isDraft = release.isDraft,
        isPrerelease = release.isPrerelease
    )

    /**
     * Starts streaming download, security verification, and native installation for [release].
     * Strictly prevents duplicate concurrent downloads.
     */
    fun downloadAndInstallUpdate(release: GitHubReleaseInfo? = _uiState.value.latestRelease) {
        if (downloadJob?.isActive == true) return
        val targetRelease = release ?: return
        val asset = targetRelease.apkAsset
        if (asset == null) {
            _uiState.update {
                it.copy(
                    status = UpdateStatus.Error(
                        message = "No compatible signed APK asset is available for this release.",
                        release = targetRelease
                    )
                )
            }
            return
        }

        if (!networkAvailabilityChecker()) {
            _uiState.update {
                it.copy(
                    status = UpdateStatus.Error(
                        message = "No internet connection. Reconnect and tap Retry to download the update.",
                        isOffline = true,
                        canRetryDownload = true,
                        release = targetRelease
                    )
                )
            }
            return
        }

        // Pre-download signing certificate check when update.json publishes signingCertSha256
        if (!verifier.isRemoteSigningCertCompatibleWithInstalled(targetRelease.metadata?.signingCertSha256)) {
            scope.launch {
                settingsRepository.setIncompatibleReleaseKey(releaseCompatibilityKey(targetRelease))
            }
            _uiState.update {
                it.copy(
                    status = UpdateStatus.Error(
                        message = buildSigningMismatchMessage(targetRelease),
                        canRetryDownload = false,
                        isSigningMismatch = true,
                        release = targetRelease
                    )
                )
            }
            return
        }

        downloadJob = scope.launch {
            val installed = installedVersionProvider()
            _uiState.update {
                it.copy(
                    status = UpdateStatus.Downloading(
                        release = targetRelease,
                        downloadedBytes = 0L,
                        totalBytes = targetRelease.effectiveApkSizeBytes
                    )
                )
            }

            try {
                // Remove older stale APK files before downloading the new release
                downloader.cleanupObsoleteApks()

                val downloadResult = downloader.downloadApk(asset) { downloaded, total ->
                    _uiState.update { current ->
                        if (current.status is UpdateStatus.Downloading) {
                            current.copy(
                                status = UpdateStatus.Downloading(
                                    release = targetRelease,
                                    downloadedBytes = downloaded,
                                    totalBytes = total
                                )
                            )
                        } else current
                    }
                }

                _uiState.update { it.copy(status = UpdateStatus.Verifying(targetRelease)) }

                val verification = verifier.verifyDownloadedApk(
                    apkFile = downloadResult.file,
                    installedVersion = installed,
                    expectedFileSizeBytes = asset.sizeBytes.takeIf { it > 0L },
                    expectedSha256Hex = targetRelease.resolvedSha256,
                    precomputedSha256Hex = downloadResult.sha256Hex,
                    expectedSigningCertSha256 = targetRelease.metadata?.signingCertSha256
                )

                when (verification) {
                    is ApkVerificationResult.Valid -> {
                        settingsRepository.setIncompatibleReleaseKey(null)
                        if (!installer.canRequestPackageInstalls()) {
                            _uiState.update {
                                it.copy(
                                    status = UpdateStatus.PermissionRequired(
                                        release = targetRelease,
                                        verifiedApkPath = verification.apkFile.absolutePath
                                    )
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    status = UpdateStatus.ReadyToInstall(
                                        release = targetRelease,
                                        verifiedApkPath = verification.apkFile.absolutePath
                                    )
                                )
                            }
                            launchVerifiedInstall(targetRelease, verification.apkFile)
                        }
                    }
                    is ApkVerificationResult.Invalid -> {
                        // Immediately delete rejected/corrupted/mismatched APK
                        runCatching { downloadResult.file.delete() }
                        val isSigningMismatch =
                            verification.failureKind == ApkVerificationFailureKind.SIGNING_MISMATCH
                        if (isSigningMismatch) {
                            settingsRepository.setIncompatibleReleaseKey(
                                releaseCompatibilityKey(targetRelease)
                            )
                        }
                        val allowRetry = verification.failureKind == ApkVerificationFailureKind.INTEGRITY_OR_CORRUPT ||
                            verification.failureKind == ApkVerificationFailureKind.OTHER
                        _uiState.update {
                            it.copy(
                                status = UpdateStatus.Error(
                                    message = verification.reason,
                                    canRetryDownload = allowRetry,
                                    isSigningMismatch = isSigningMismatch,
                                    release = targetRelease
                                )
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(status = UpdateStatus.UpdateAvailable(targetRelease))
                }
            } catch (e: InsufficientStorageException) {
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.Error(
                            message = e.message ?: "Not enough storage space to download this update.",
                            canRetryDownload = true,
                            release = targetRelease
                        )
                    )
                }
            } catch (e: IOException) {
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.Error(
                            message = "Download interrupted. Check your connection and tap Retry.",
                            isOffline = true,
                            canRetryDownload = true,
                            release = targetRelease
                        )
                    )
                }
            } catch (e: SecurityException) {
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.Error(
                            message = e.message ?: "Update blocked due to a security policy check.",
                            canRetryDownload = false,
                            release = targetRelease
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.Error(
                            message = e.message ?: "Unexpected error while downloading the update.",
                            canRetryDownload = true,
                            release = targetRelease
                        )
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        val release = _uiState.value.latestRelease
        _uiState.update {
            it.copy(
                status = if (release != null && isNewerThanInstalled(it.installedVersion, release)) {
                    UpdateStatus.UpdateAvailable(release)
                } else {
                    UpdateStatus.Idle
                }
            )
        }
    }

    @Volatile
    private var lastVerifiedApkPath: String? = null

    /**
     * Rechecks Android's "Install unknown apps" permission when returning from system Settings,
     * and recovers cleanly if the user dismissed a fallback installer prompt while in [UpdateStatus.Installing].
     */
    fun recheckInstallPermissionOnResume() {
        val current = _uiState.value.status
        if (current is UpdateStatus.PermissionRequired && installer.canRequestPackageInstalls()) {
            val file = File(current.verifiedApkPath)
            if (file.exists()) {
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.ReadyToInstall(
                            release = current.release,
                            verifiedApkPath = current.verifiedApkPath
                        )
                    )
                }
            } else {
                _uiState.update {
                    it.copy(status = UpdateStatus.UpdateAvailable(current.release))
                }
            }
            return
        }

        if (current is UpdateStatus.Installing) {
            val installed = installedVersionProvider()
            if (!isNewerThanInstalled(installed, current.release)) {
                downloader.cleanupObsoleteApks()
                _uiState.update {
                    it.copy(
                        installedVersion = installed,
                        status = UpdateStatus.UpToDate(current.release)
                    )
                }
            } else {
                val verifiedPath = lastVerifiedApkPath?.takeIf { it.isNotBlank() && File(it).exists() }
                _uiState.update {
                    it.copy(
                        installedVersion = installed,
                        status = if (verifiedPath != null) {
                            UpdateStatus.ReadyToInstall(
                                release = current.release,
                                verifiedApkPath = verifiedPath
                            )
                        } else {
                            UpdateStatus.UpdateAvailable(current.release)
                        }
                    )
                }
            }
        }
    }

    fun installVerifiedApkNow() {
        val current = _uiState.value.status
        val (release, path) = when (current) {
            is UpdateStatus.ReadyToInstall -> current.release to current.verifiedApkPath
            is UpdateStatus.PermissionRequired -> current.release to current.verifiedApkPath
            else -> return
        }
        val file = File(path)
        if (!file.exists()) {
            downloadAndInstallUpdate(release)
            return
        }
        if (!installer.canRequestPackageInstalls()) {
            _uiState.update {
                it.copy(status = UpdateStatus.PermissionRequired(release, path))
            }
            return
        }
        scope.launch {
            launchVerifiedInstall(release, file)
        }
    }

    private suspend fun launchVerifiedInstall(release: GitHubReleaseInfo, apkFile: File) {
        lastVerifiedApkPath = apkFile.absolutePath
        _uiState.update { it.copy(status = UpdateStatus.Installing(release)) }
        val result = installer.launchNativeInstall(apkFile)
        result.onFailure { err ->
            _uiState.update {
                it.copy(
                    status = UpdateStatus.Error(
                        message = err.message ?: "Unable to start Android's installer.",
                        canRetryDownload = true,
                        release = release
                    )
                )
            }
        }
    }

    private fun handleInstallEvent(event: InstallSessionEvent) {
        val release = _uiState.value.latestRelease
        when (event) {
            InstallSessionEvent.Succeeded -> {
                downloader.cleanupObsoleteApks()
                val installed = installedVersionProvider()
                _uiState.update {
                    it.copy(
                        installedVersion = installed,
                        status = UpdateStatus.UpToDate(release),
                        verifiedJustUpdatedBanner = "Updated to RetroGrade v${installed.versionName}"
                    )
                }
            }
            InstallSessionEvent.AbortedByUser -> {
                if (release != null) {
                    _uiState.update { it.copy(status = UpdateStatus.UpdateAvailable(release)) }
                }
            }
            is InstallSessionEvent.Failed -> {
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.Error(
                            message = event.message,
                            canRetryDownload = true,
                            release = release
                        )
                    )
                }
            }
        }
    }

    fun createInstallPermissionSettingsIntent() = installer.createUnknownAppSourcesSettingsIntent()

    fun createReleasesBrowserIntent(url: String = UpdateConstants.RELEASES_URL) =
        installer.createBrowserIntent(url)

    fun cleanupObsoleteApks() {
        if (downloadJob?.isActive != true) {
            downloader.cleanupObsoleteApks()
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun resolveInstalledVersion(context: Context): InstalledAppVersion {
            val pkgName = context.packageName
            return runCatching {
                val pm = context.packageManager
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    pm.getPackageInfo(pkgName, 0)
                }
                val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    info.versionCode.toLong()
                }
                InstalledAppVersion(
                    versionName = info.versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME,
                    versionCode = code.takeIf { it > 0L } ?: BuildConfig.VERSION_CODE.toLong(),
                    applicationId = pkgName
                )
            }.getOrElse {
                InstalledAppVersion(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE.toLong(),
                    applicationId = pkgName
                )
            }
        }

        fun isNetworkAvailable(context: Context): Boolean = runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
        }.getOrDefault(false)
    }
}
