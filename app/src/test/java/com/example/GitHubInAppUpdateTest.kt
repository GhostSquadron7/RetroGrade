package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SettingsRepository
import com.example.ui.settings.UpdatesSettingsCardContent
import com.example.ui.theme.SnaporaTheme
import com.example.update.ApkDownloadStream
import com.example.update.ApkDownloader
import com.example.update.ApkPackageInspector
import com.example.update.ApkPackageInstaller
import com.example.update.ApkSecurityVerifier
import com.example.update.ApkVerificationResult
import com.example.update.AppUpdateManager
import com.example.update.GitHubReleaseClient
import com.example.update.GitHubReleaseInfo
import com.example.update.HttpResponsePayload
import com.example.update.InspectedApkInfo
import com.example.update.InstalledAppVersion
import com.example.update.InsufficientStorageException
import com.example.update.ReleaseAsset
import com.example.update.ReleaseFetchResult
import com.example.update.UpdateConstants
import com.example.update.UpdateStatus
import com.example.update.UpdateUiState
import com.example.update.VersionComparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalCoroutinesApi::class)
class GitHubInAppUpdateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, ApkDownloader.UPDATES_DIR_NAME).deleteRecursively()
    }

    // -------------------------------------------------------------------------
    // 1. Version Comparison, SemVer, Downgrade Prevention & Asset Selection
    // -------------------------------------------------------------------------

    @Test
    fun versionComparator_handlesSemVerNumericOrderAndDowngradePrevention() {
        // v1.10.0 MUST be strictly greater than v1.9.0 (numeric, not string comparison)
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.9.0",
                installedVersionCode = 9,
                remoteVersionName = "v1.10.0",
                remoteVersionCode = null,
                isDraft = false,
                isPrerelease = false
            )
        )
        assertTrue(VersionComparator.parseSemanticVersion("v1.10.0")!! > VersionComparator.parseSemanticVersion("1.9.0")!!)
        assertEquals(0, VersionComparator.parseSemanticVersion("v1.2.0")!!.compareTo(VersionComparator.parseSemanticVersion("1.2.0")!!))
        assertTrue(VersionComparator.parseSemanticVersion("1.2.0")!! < VersionComparator.parseSemanticVersion("1.2.1")!!)

        // Same version is NOT an update
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.2.0",
                installedVersionCode = 3,
                remoteVersionName = "v1.2.0",
                remoteVersionCode = 3,
                isDraft = false,
                isPrerelease = false
            )
        )

        // Downgrade strictly rejected even if versionName looks strange
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.5.0",
                installedVersionCode = 5,
                remoteVersionName = "v1.4.0",
                remoteVersionCode = 4,
                isDraft = false,
                isPrerelease = false
            )
        )
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.2.0",
                installedVersionCode = 5,
                remoteVersionName = "v2.0.0",
                remoteVersionCode = 5,
                isDraft = false,
                isPrerelease = false
            )
        )

        // Drafts and prereleases are always ignored
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.2.0",
                installedVersionCode = 3,
                remoteVersionName = "v2.0.0",
                remoteVersionCode = 10,
                isDraft = true,
                isPrerelease = false
            )
        )
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.2.0",
                installedVersionCode = 3,
                remoteVersionName = "v2.0.0-beta.1",
                remoteVersionCode = 10,
                isDraft = false,
                isPrerelease = true
            )
        )

        // Higher numeric versionCode wins
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.2.0",
                installedVersionCode = 3,
                remoteVersionName = "1.2.0",
                remoteVersionCode = 4,
                isDraft = false,
                isPrerelease = false
            )
        )
    }

    @Test
    fun versionComparator_selectsCompatibleSignedApkAndBlocksUntrustedUrls() {
        val base = "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0"
        val assets = listOf(
            ReleaseAsset("RetroGrade.aab", "$base/RetroGrade.aab", 15_000_000),
            ReleaseAsset("RetroGrade-debug.apk", "$base/RetroGrade-debug.apk", 18_000_000),
            ReleaseAsset("RetroGrade-unsigned.apk", "$base/RetroGrade-unsigned.apk", 18_000_000),
            ReleaseAsset("RetroGrade-x86_64.apk", "$base/RetroGrade-x86_64.apk", 18_000_000),
            ReleaseAsset("RetroGrade.apk", "$base/RetroGrade.apk", 22_000_000),
            ReleaseAsset("update.json", "$base/update.json", 420)
        )
        val selected = VersionComparator.selectBestApkAsset(
            assets = assets,
            deviceAbis = arrayOf("arm64-v8a", "armeabi-v7a"),
            preferredFileName = "RetroGrade.apk"
        )
        assertNotNull(selected)
        assertEquals("RetroGrade.apk", selected?.name)

        // Untrusted / HTTP hosts strictly rejected
        assertTrue(VersionComparator.isTrustedGitHubHttpsUrl("https://api.github.com/repos/GhostSquadron7/RetroGrade/releases/latest"))
        assertTrue(VersionComparator.isTrustedGitHubHttpsUrl("https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade.apk"))
        assertTrue(VersionComparator.isTrustedGitHubHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(VersionComparator.isTrustedGitHubHttpsUrl("http://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade.apk"))
        assertFalse(VersionComparator.isTrustedGitHubHttpsUrl("https://evil.example.com/RetroGrade.apk"))
        assertFalse(VersionComparator.isTrustedGitHubHttpsUrl("https://github.com.evil.com/RetroGrade.apk"))
    }

    // -------------------------------------------------------------------------
    // 2. GitHub Releases API Client (Metadata, ETag 304, Rate Limit, Offline)
    // -------------------------------------------------------------------------

    @Test
    fun gitHubReleaseClient_parsesReleaseAndUpdateJson_handles304AndRateLimit() = runBlocking {
        val sampleSha = "a".repeat(64)
        val releaseJson = """
            {
              "tag_name": "v1.3.0",
              "name": "RetroGrade v1.3.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-28T10:15:00Z",
              "html_url": "https://github.com/GhostSquadron7/RetroGrade/releases/tag/v1.3.0",
              "body": "### What's New\n- Poster frame collection\n- Faster camera shutter",
              "assets": [
                {
                  "name": "RetroGrade.apk",
                  "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade.apk",
                  "size": 24500123,
                  "content_type": "application/vnd.android.package-archive"
                },
                {
                  "name": "update.json",
                  "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/update.json",
                  "size": 320,
                  "content_type": "application/json"
                }
              ]
            }
        """.trimIndent()
        val updateJson = """
            {
              "versionName": "1.3.0",
              "versionCode": 4,
              "applicationId": "com.aistudio.snapora.vxkrmp",
              "minSdk": 26,
              "apkFileName": "RetroGrade.apk",
              "apkSizeBytes": 24500123,
              "sha256": "$sampleSha",
              "publishedAt": "2026-12-28T10:15:00Z"
            }
        """.trimIndent()

        val client = GitHubReleaseClient(
            userAgentVersion = "1.2.0",
            deviceAbis = arrayOf("arm64-v8a"),
            transport = { url, headers, _ ->
                if (url.endsWith("update.json")) {
                    HttpResponsePayload(200, updateJson)
                } else if (headers["If-None-Match"] == "\"etag-130\"") {
                    HttpResponsePayload(304, "", etag = "\"etag-130\"")
                } else {
                    HttpResponsePayload(200, releaseJson, etag = "\"etag-130\"")
                }
            }
        )

        val first = client.fetchLatestStableRelease(cachedEtag = null)
        assertTrue(first is ReleaseFetchResult.Success)
        val success = first as ReleaseFetchResult.Success
        assertEquals("1.3.0", success.release.versionName)
        assertEquals(4L, success.release.versionCode)
        assertEquals(sampleSha, success.release.resolvedSha256)
        assertEquals("RetroGrade.apk", success.release.apkAsset?.name)
        assertEquals("\"etag-130\"", success.etag)

        val second = client.fetchLatestStableRelease(cachedEtag = "\"etag-130\"")
        assertEquals(ReleaseFetchResult.NotModified, second)

        val rateLimitedClient = GitHubReleaseClient(
            userAgentVersion = "1.2.0",
            transport = { _, _, _ -> HttpResponsePayload(403, "rate limit", rateLimitRemaining = 0) }
        )
        val rateResult = rateLimitedClient.fetchLatestStableRelease()
        assertTrue(rateResult is ReleaseFetchResult.Failure && rateResult.isRateLimited)

        val offlineClient = GitHubReleaseClient(
            userAgentVersion = "1.2.0",
            transport = { _, _, _ -> throw IOException("No network") }
        )
        val offlineResult = offlineClient.fetchLatestStableRelease()
        assertTrue(offlineResult is ReleaseFetchResult.Failure && offlineResult.isOffline)
    }

    // -------------------------------------------------------------------------
    // 3. Streaming ApkDownloader (Progress, SHA-256, Storage, Cancel, Cleanup)
    // -------------------------------------------------------------------------

    @Test
    fun apkDownloader_streamsWithProgress_computesSha256_andEnforcesStorageAndTrust() = runBlocking {
        val fakeApkPayload = createFakeZipBytes(sizeBytes = 96 * 1024)
        val expectedSha = sha256Hex(fakeApkPayload)
        val trustedAsset = ReleaseAsset(
            name = "RetroGrade.apk",
            downloadUrl = "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade.apk",
            sizeBytes = fakeApkPayload.size.toLong()
        )

        val progressEvents = mutableListOf<Pair<Long, Long>>()
        val downloader = ApkDownloader(
            context = context,
            userAgentVersion = "1.2.0",
            streamOpener = { _, _ ->
                ApkDownloadStream(
                    inputStream = ByteArrayInputStream(fakeApkPayload),
                    contentLengthBytes = fakeApkPayload.size.toLong()
                )
            },
            freeSpaceProvider = { 512L * 1024L * 1024L }
        )

        val result = downloader.downloadApk(trustedAsset) { down, total ->
            progressEvents.add(down to total)
        }
        assertTrue(result.file.exists())
        assertEquals(fakeApkPayload.size.toLong(), result.downloadedBytes)
        assertEquals(expectedSha, result.sha256Hex)
        assertTrue("Expected at least one progress callback", progressEvents.isNotEmpty())
        assertEquals(fakeApkPayload.size.toLong(), progressEvents.last().first)

        // Obsolete APK cleanup deletes old files cleanly
        downloader.cleanupObsoleteApks()
        assertFalse(result.file.exists())

        // Insufficient storage fails cleanly before writing
        val lowSpaceDownloader = ApkDownloader(
            context = context,
            userAgentVersion = "1.2.0",
            streamOpener = { _, _ -> error("Should not open stream when storage is insufficient") },
            freeSpaceProvider = { 1024L }
        )
        val storageFailure = runCatching { lowSpaceDownloader.downloadApk(trustedAsset) { _, _ -> } }.exceptionOrNull()
        assertTrue(storageFailure is InsufficientStorageException)

        // Untrusted HTTP URL blocked
        val evilAsset = trustedAsset.copy(downloadUrl = "https://malicious.invalid/RetroGrade.apk")
        val secFailure = runCatching { downloader.downloadApk(evilAsset) { _, _ -> } }.exceptionOrNull()
        assertTrue(secFailure is SecurityException)
    }

    @Test
    fun apkDownloader_cancellationDeletesPartialFileCleanly() = runBlocking {
        val trustedAsset = ReleaseAsset(
            name = "RetroGrade-cancel.apk",
            downloadUrl = "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade-cancel.apk",
            sizeBytes = 512 * 1024L
        )
        val slowStream = object : java.io.InputStream() {
            private var emitted = 0
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                Thread.sleep(25)
                if (emitted >= 512 * 1024) return -1
                val count = minOf(len, 16 * 1024)
                emitted += count
                return count
            }
        }
        val downloader = ApkDownloader(
            context = context,
            userAgentVersion = "1.2.0",
            streamOpener = { _, _ -> ApkDownloadStream(slowStream, 512 * 1024L) },
            freeSpaceProvider = { 512L * 1024L * 1024L }
        )

        val job = async {
            downloader.downloadApk(trustedAsset) { _, _ -> }
        }
        delay(60)
        job.cancel()
        val thrown = runCatching { job.await() }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        val partFile = File(downloader.updatesDirectory, "RetroGrade-cancel.apk.part")
        assertFalse("Partial download must be removed on cancel", partFile.exists())
    }

    // -------------------------------------------------------------------------
    // 4. ApkSecurityVerifier (Corrupt, Checksum, AppID, Downgrade, Cert, ABI)
    // -------------------------------------------------------------------------

    @Test
    fun apkSecurityVerifier_enforcesEverySecurityAndCompatibilityGate() = runBlocking {
        val updatesDir = File(context.cacheDir, ApkDownloader.UPDATES_DIR_NAME).apply { mkdirs() }
        val apkBytes = createFakeZipBytes(sizeBytes = 4096)
        val apkFile = File(updatesDir, "RetroGrade.apk").apply { writeBytes(apkBytes) }
        val validSha = sha256Hex(apkBytes)
        val installed = InstalledAppVersion("1.2.0", 3L, UpdateConstants.EXPECTED_APPLICATION_ID)
        val validCert = "11".repeat(32)

        fun verifierWith(
            inspected: InspectedApkInfo?,
            installedCerts: Set<String> = setOf(validCert),
            deviceSdk: Int = 36,
            abis: Array<String> = arrayOf("arm64-v8a")
        ) = ApkSecurityVerifier(
            context = context,
            inspector = object : ApkPackageInspector {
                override fun getInstalledSigningCertSha256Set() = installedCerts
                override fun inspectArchive(apkFile: File) = inspected
            },
            deviceSdkInt = deviceSdk,
            deviceAbis = abis
        )

        val goodInfo = InspectedApkInfo(
            packageName = UpdateConstants.EXPECTED_APPLICATION_ID,
            versionName = "1.3.0",
            versionCode = 4L,
            minSdkVersion = 26,
            signingCertSha256Set = setOf(validCert),
            nativeAbis = setOf("arm64-v8a")
        )

        // Valid signed newer APK passes
        val ok = verifierWith(goodInfo).verifyDownloadedApk(
            apkFile = apkFile,
            installedVersion = installed,
            expectedFileSizeBytes = apkBytes.size.toLong(),
            expectedSha256Hex = validSha
        )
        assertTrue(ok is ApkVerificationResult.Valid)

        // Corrupted non-ZIP rejected
        val corruptFile = File(updatesDir, "corrupt.apk").apply { writeBytes(ByteArray(1024) { 0x42 }) }
        val corruptRes = verifierWith(goodInfo).verifyDownloadedApk(corruptFile, installed, 1024L, null)
        assertTrue(corruptRes is ApkVerificationResult.Invalid)

        // SHA-256 mismatch rejected
        val badShaRes = verifierWith(goodInfo).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), "ff".repeat(32))
        assertTrue(badShaRes is ApkVerificationResult.Invalid && badShaRes.reason.contains("SHA-256"))

        // Size mismatch rejected
        val badSizeRes = verifierWith(goodInfo).verifyDownloadedApk(apkFile, installed, 99999L, validSha)
        assertTrue(badSizeRes is ApkVerificationResult.Invalid && badSizeRes.reason.contains("size"))

        // Wrong Application ID rejected
        val wrongPkg = verifierWith(goodInfo.copy(packageName = "com.fake.impostor")).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), validSha)
        assertTrue(wrongPkg is ApkVerificationResult.Invalid && wrongPkg.reason.contains("application ID"))

        // Downgrade / same versionCode rejected
        val downgrade = verifierWith(goodInfo.copy(versionCode = 3L)).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), validSha)
        assertTrue(downgrade is ApkVerificationResult.Invalid && downgrade.reason.contains("versionCode"))

        // Incompatible minSdk rejected
        val highMinSdk = verifierWith(goodInfo.copy(minSdkVersion = 37), deviceSdk = 36).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), validSha)
        assertTrue(highMinSdk is ApkVerificationResult.Invalid && highMinSdk.reason.contains("Android API"))

        // Incompatible native ABI rejected
        val badAbi = verifierWith(goodInfo.copy(nativeAbis = setOf("x86")), abis = arrayOf("arm64-v8a")).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), validSha)
        assertTrue(badAbi is ApkVerificationResult.Invalid && badAbi.reason.contains("architecture"))

        // Signing certificate mismatch rejected
        val wrongCert = verifierWith(goodInfo.copy(signingCertSha256Set = setOf("22".repeat(32)))).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), validSha)
        assertTrue(wrongCert is ApkVerificationResult.Invalid && wrongCert.reason.contains("signing certificate"))

        // Unsigned APK rejected
        val unsigned = verifierWith(goodInfo.copy(signingCertSha256Set = emptySet())).verifyDownloadedApk(apkFile, installed, apkBytes.size.toLong(), validSha)
        assertTrue(unsigned is ApkVerificationResult.Invalid && unsigned.reason.contains("unsigned"))
    }

    // -------------------------------------------------------------------------
    // 5. AppUpdateManager End-to-End Orchestration & Battery-Safe Auto-Check
    // -------------------------------------------------------------------------

    @Test
    fun appUpdateManager_manualCheck_permissionRecheck_autoCheck24h_andPostUpgradeCleanup() = runBlocking {
        val managerScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        try {
            val settingsRepo = SettingsRepository(context)
            settingsRepo.setAutoCheckUpdatesEnabled(false)
            settingsRepo.recordUpdateCheckResult(0L, null, null)
            settingsRepo.setLastObservedVersionCode(3L)

            val fakeApkBytes = createFakeZipBytes(32 * 1024)
            val fakeApkSha = sha256Hex(fakeApkBytes)
            val canInstall = AtomicBoolean(false)
            val installLaunched = AtomicBoolean(false)
            val apiCallCount = AtomicInteger(0)
            var currentClockMs = 1_750_000_000_000L

            val releaseJson = """
                {
                  "tag_name": "v1.3.0",
                  "name": "RetroGrade v1.3.0",
                  "draft": false,
                  "prerelease": false,
                  "published_at": "2026-12-28T10:15:00Z",
                  "html_url": "https://github.com/GhostSquadron7/RetroGrade/releases/tag/v1.3.0",
                  "body": "Improved camera stability\nSHA-256: `$fakeApkSha`",
                  "assets": [
                    {
                      "name": "RetroGrade.apk",
                      "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade.apk",
                      "size": ${fakeApkBytes.size},
                      "content_type": "application/vnd.android.package-archive"
                    }
                  ]
                }
            """.trimIndent()

            val releaseClient = GitHubReleaseClient(
                userAgentVersion = "1.2.0",
                deviceAbis = arrayOf("arm64-v8a"),
                transport = { _, _, _ ->
                    apiCallCount.incrementAndGet()
                    HttpResponsePayload(200, releaseJson, etag = "\"etag-1\"")
                }
            )
            val downloader = ApkDownloader(
                context = context,
                userAgentVersion = "1.2.0",
                streamOpener = { _, _ -> ApkDownloadStream(ByteArrayInputStream(fakeApkBytes), fakeApkBytes.size.toLong()) },
                freeSpaceProvider = { 512L * 1024L * 1024L }
            )
            val validCert = "aa".repeat(32)
            val verifier = ApkSecurityVerifier(
                context = context,
                inspector = object : ApkPackageInspector {
                    override fun getInstalledSigningCertSha256Set() = setOf(validCert)
                    override fun inspectArchive(apkFile: File) = InspectedApkInfo(
                        packageName = UpdateConstants.EXPECTED_APPLICATION_ID,
                        versionName = "1.3.0",
                        versionCode = 4L,
                        minSdkVersion = 26,
                        signingCertSha256Set = setOf(validCert),
                        nativeAbis = setOf("arm64-v8a")
                    )
                },
                deviceSdkInt = 36,
                deviceAbis = arrayOf("arm64-v8a")
            )
            val installer = ApkPackageInstaller(
                context = context,
                canInstallProvider = { canInstall.get() },
                customInstallLauncher = {
                    installLaunched.set(true)
                    Result.success(Unit)
                }
            )

            val installedVersion = InstalledAppVersion("1.2.0", 3L, UpdateConstants.EXPECTED_APPLICATION_ID)
            val manager = AppUpdateManager(
                context = context,
                settingsRepository = settingsRepo,
                releaseClient = releaseClient,
                downloader = downloader,
                verifier = verifier,
                installer = installer,
                clockMs = { currentClockMs },
                networkAvailabilityChecker = { true },
                installedVersionProvider = { installedVersion },
                scope = managerScope
            )

            // Auto-check is OFF by default -> triggerForegroundAutoCheckIfDue makes ZERO network calls
            manager.triggerForegroundAutoCheckIfDue()
            delay(150)
            assertEquals(0, apiCallCount.get())

            // Manual check discovers v1.3.0
            manager.checkForUpdatesManually()
            waitUntil { manager.uiState.value.status is UpdateStatus.UpdateAvailable }
            assertEquals(1, apiCallCount.get())

            // Enabling auto-check within 24h still makes ZERO extra calls
            manager.setAutoCheckEnabled(true)
            waitUntil { settingsRepo.settingsFlow.first().autoCheckUpdatesEnabled }
            manager.triggerForegroundAutoCheckIfDue()
            delay(150)
            assertEquals(1, apiCallCount.get())

            // Advancing clock by 25 hours allows one foreground check (and never auto-downloads)
            currentClockMs += 25L * 60L * 60L * 1000L
            manager.triggerForegroundAutoCheckIfDue()
            waitUntil { apiCallCount.get() == 2 }
            assertTrue(manager.uiState.value.status is UpdateStatus.UpdateAvailable)

            // Download & verify with install permission DENIED -> transitions to PermissionRequired
            manager.downloadAndInstallUpdate()
            waitUntil { manager.uiState.value.status is UpdateStatus.PermissionRequired }
            assertFalse(installLaunched.get())

            // User grants "Install unknown apps" permission and returns -> auto-recheck advances to ReadyToInstall
            canInstall.set(true)
            manager.recheckInstallPermissionOnResume()
            assertTrue(manager.uiState.value.status is UpdateStatus.ReadyToInstall)

            // Tapping install invokes native installer
            manager.installVerifiedApkNow()
            waitUntil { installLaunched.get() && manager.uiState.value.status is UpdateStatus.Installing }
            assertTrue(installLaunched.get())

            // Simulate app restart after upgrade to versionCode 4 -> obsolete cached APK is deleted automatically
            val upgradedManager = AppUpdateManager(
                context = context,
                settingsRepository = settingsRepo,
                releaseClient = releaseClient,
                downloader = downloader,
                verifier = verifier,
                installer = installer,
                installedVersionProvider = { InstalledAppVersion("1.3.0", 4L, UpdateConstants.EXPECTED_APPLICATION_ID) },
                scope = managerScope
            )
            upgradedManager.hydrateIfNeeded()
            assertTrue(
                "Verified upgrade banner should display after restart",
                upgradedManager.uiState.value.verifiedJustUpdatedBanner?.contains("1.3.0") == true
            )
            assertTrue(
                "Obsolete cached APKs should be deleted after verified upgrade",
                downloader.updatesDirectory.listFiles().orEmpty().isEmpty()
            )
            assertEquals(4L, settingsRepo.settingsFlow.first().lastObservedVersionCode)
        } finally {
            managerScope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // 6. Compose UI Tests (Existing Settings Design, All Update States)
    // -------------------------------------------------------------------------

    @Test
    fun updatesSettingsCard_displaysUpdateAvailableProgressAndPermissionStatesCleanly() {
        val sampleRelease = GitHubReleaseInfo(
            tagName = "v1.3.0",
            versionName = "1.3.0",
            versionCode = 4L,
            releaseTitle = "RetroGrade v1.3.0",
            releaseNotes = "### Highlights\n- Poster frame collection\n- Faster shutter",
            publishedAtIso = "2026-12-28T10:15:00Z",
            htmlUrl = UpdateConstants.RELEASES_URL,
            isDraft = false,
            isPrerelease = false,
            apkAsset = ReleaseAsset(
                name = "RetroGrade.apk",
                downloadUrl = "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.0/RetroGrade.apk",
                sizeBytes = 18_500_000L
            ),
            metadata = null,
            resolvedSha256 = "a".repeat(64),
            minSdk = 26
        )

        var downloadTapped = false
        var autoCheckToggled = false
        var releasesTapped = false

        val uiState = UpdateUiState(
            installedVersion = InstalledAppVersion("1.2.0", 3L, UpdateConstants.EXPECTED_APPLICATION_ID),
            status = UpdateStatus.UpdateAvailable(sampleRelease),
            latestRelease = sampleRelease,
            lastCheckedAtMs = 1_750_000_000_000L,
            autoCheckEnabled = false
        )

        composeRule.setContent {
            SnaporaTheme {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    UpdatesSettingsCardContent(
                        uiState = uiState,
                        onCheckForUpdates = {},
                        onDownloadAndInstall = { downloadTapped = true },
                        onCancelDownload = {},
                        onOpenInstallPermissionSettings = {},
                        onInstallVerifiedNow = {},
                        onToggleAutoCheck = { autoCheckToggled = true },
                        onViewGitHubReleases = { releasesTapped = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_updates_section").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_installed_version").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_latest_version").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_last_checked").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_release_date").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_apk_size").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_whats_new_card").assertIsDisplayed()
        composeRule.onNodeWithText("New update available: v1.3.0").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_update_download_button")
            .performScrollTo()
            .performClick()
        assertTrue(downloadTapped)

        composeRule.onNodeWithTag("setting_auto_check_updates_toggle")
            .performScrollTo()
            .performClick()
        assertTrue(autoCheckToggled)

        composeRule.onNodeWithTag("settings_view_github_releases_button")
            .performScrollTo()
            .performClick()
        assertTrue(releasesTapped)
    }

    @Test
    fun v134ReleaseMetadataAndApplicationIdPreserveUpgradeCompatibility() {
        assertEquals("1.3.5", BuildConfig.VERSION_NAME)
        assertEquals(9, BuildConfig.VERSION_CODE)
        assertEquals(UpdateConstants.EXPECTED_APPLICATION_ID, BuildConfig.APPLICATION_ID)
        assertEquals("com.aistudio.snapora.vxkrmp", BuildConfig.APPLICATION_ID)

        // v1.3.4 (code 8) -> v1.3.5 (code 9) is a valid in-place upgrade
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.4",
                installedVersionCode = 8L,
                remoteVersionName = "v1.3.5",
                remoteVersionCode = 9L,
                isDraft = false,
                isPrerelease = false
            )
        )
        // v1.3.5 (code 9) -> v1.3.5 (code 9) is already up to date
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = BuildConfig.VERSION_NAME,
                installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
                remoteVersionName = "v1.3.5",
                remoteVersionCode = 9L,
                isDraft = false,
                isPrerelease = false
            )
        )
        // v1.3.5 (code 9) -> v1.3.4 (code 8) downgrade is strictly blocked
        assertFalse(
            VersionComparator.isUpdateAvailable(
                installedVersionName = BuildConfig.VERSION_NAME,
                installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
                remoteVersionName = "v1.3.4",
                remoteVersionCode = 8L,
                isDraft = false,
                isPrerelease = false
            )
        )
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(25)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", predicate())
    }

    private fun createFakeZipBytes(sizeBytes: Int): ByteArray {
        val bytes = ByteArray(sizeBytes) { (it % 251).toByte() }
        bytes[0] = 0x50 // 'P'
        bytes[1] = 0x4B // 'K'
        bytes[2] = 0x03
        bytes[3] = 0x04
        return bytes
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
