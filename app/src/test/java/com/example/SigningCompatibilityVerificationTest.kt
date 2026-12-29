package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SettingsRepository
import com.example.ui.settings.UpdatesSettingsCardContent
import com.example.ui.theme.SnaporaTheme
import com.example.update.ApkDownloader
import com.example.update.ApkPackageInspector
import com.example.update.ApkSecurityVerifier
import com.example.update.ApkVerificationFailureKind
import com.example.update.ApkVerificationResult
import com.example.update.AppUpdateManager
import com.example.update.GitHubReleaseClient
import com.example.update.GitHubReleaseInfo
import com.example.update.HttpResponsePayload
import com.example.update.InspectedApkInfo
import com.example.update.InstalledAppVersion
import com.example.update.ReleaseAsset
import com.example.update.ReleaseHttpTransport
import com.example.update.UpdateConstants
import com.example.update.UpdateMetadata
import com.example.update.UpdateStatus
import com.example.update.UpdateUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SigningCompatibilityVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    private val permanentCertSha256 = "1111111111111111111111111111111111111111111111111111111111111111"
    private val mismatchedCertSha256 = "2222222222222222222222222222222222222222222222222222222222222222"

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun createDummyApkInUpdatesDir(name: String, extraByte: Byte): Pair<File, String> {
        val dir = File(app.cacheDir, ApkDownloader.UPDATES_DIR_NAME).apply { mkdirs() }
        val file = File(dir, name)
        val bytes = ByteArray(128).apply {
            this[0] = 0x50
            this[1] = 0x4B
            this[2] = 0x03
            this[3] = 0x04
            this[64] = extraByte
        }
        file.writeBytes(bytes)
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return file to sha
    }

    @Test
    fun updateMetadataParsesAndPreservesSigningCertSeparatelyFromApkFileSha256() {
        val apkFileSha = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val colonCertSha = "11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11"

        val parsed = UpdateMetadata.fromJsonObject(
            JSONObject(
                """
                {
                  "versionName": "1.3.2",
                  "versionCode": 6,
                  "applicationId": "com.aistudio.snapora.vxkrmp",
                  "minSdk": 26,
                  "apkFileName": "RetroGrade.apk",
                  "apkSizeBytes": 20000000,
                  "sha256": "$apkFileSha",
                  "signingCertSha256": "$colonCertSha"
                }
                """.trimIndent()
            )
        )
        assertNotNull(parsed)
        assertEquals(apkFileSha, parsed!!.sha256)
        assertEquals(permanentCertSha256, parsed.signingCertSha256)
        assertFalse("APK file checksum and signing cert fingerprint must stay distinct", parsed.sha256 == parsed.signingCertSha256)

        // Round-trip through JSON serialization used by DataStore release cache
        val roundTripped = UpdateMetadata.fromJsonObject(parsed.toJsonObject())
        assertEquals(permanentCertSha256, roundTripped?.signingCertSha256)
        assertEquals(apkFileSha, roundTripped?.sha256)
    }

    @Test
    fun verifierAcceptsMatchingPermanentCertAcrossDifferentApkFileHashesAndRejectsMismatchedCert() = runBlocking {
        val (apkFile, apkFileSha) = createDummyApkInUpdatesDir("v133_matching.apk", extraByte = 0x42)
        val installed = InstalledAppVersion("1.3.2", 6L, UpdateConstants.EXPECTED_APPLICATION_ID)

        // 1. Consecutive APK signed with the SAME permanent certificate (different file hash!) -> VALID
        val matchingVerifier = ApkSecurityVerifier(
            context = app,
            inspector = object : ApkPackageInspector {
                override fun getInstalledSigningCertSha256Set() = setOf(permanentCertSha256)
                override fun inspectArchive(apkFile: File) = InspectedApkInfo(
                    packageName = UpdateConstants.EXPECTED_APPLICATION_ID,
                    versionName = "1.3.3",
                    versionCode = 7L,
                    minSdkVersion = 26,
                    signingCertSha256Set = setOf(permanentCertSha256),
                    nativeAbis = setOf("arm64-v8a")
                )
            },
            deviceSdkInt = 35,
            deviceAbis = arrayOf("arm64-v8a")
        )
        val valid = matchingVerifier.verifyDownloadedApk(
            apkFile = apkFile,
            installedVersion = installed,
            expectedFileSizeBytes = apkFile.length(),
            expectedSha256Hex = apkFileSha,
            expectedSigningCertSha256 = permanentCertSha256
        )
        assertTrue("Matching permanent cert must pass verification: $valid", valid is ApkVerificationResult.Valid)

        // 2. APK signed with a DIFFERENT certificate -> REJECTED with SIGNING_MISMATCH
        val mismatchedVerifier = ApkSecurityVerifier(
            context = app,
            inspector = object : ApkPackageInspector {
                override fun getInstalledSigningCertSha256Set() = setOf(permanentCertSha256)
                override fun inspectArchive(apkFile: File) = InspectedApkInfo(
                    packageName = UpdateConstants.EXPECTED_APPLICATION_ID,
                    versionName = "1.3.3",
                    versionCode = 7L,
                    minSdkVersion = 26,
                    signingCertSha256Set = setOf(mismatchedCertSha256),
                    nativeAbis = setOf("arm64-v8a")
                )
            },
            deviceSdkInt = 35,
            deviceAbis = arrayOf("arm64-v8a")
        )
        val rejected = mismatchedVerifier.verifyDownloadedApk(
            apkFile = apkFile,
            installedVersion = installed,
            expectedFileSizeBytes = apkFile.length(),
            expectedSha256Hex = apkFileSha
        )
        assertTrue(rejected is ApkVerificationResult.Invalid)
        assertEquals(
            ApkVerificationFailureKind.SIGNING_MISMATCH,
            (rejected as ApkVerificationResult.Invalid).failureKind
        )

        // 3. APK matching installed cert but differing from update.json expectedSigningCertSha256 -> REJECTED
        val metadataPinMismatch = matchingVerifier.verifyDownloadedApk(
            apkFile = apkFile,
            installedVersion = installed,
            expectedFileSizeBytes = apkFile.length(),
            expectedSha256Hex = apkFileSha,
            expectedSigningCertSha256 = mismatchedCertSha256
        )
        assertTrue(metadataPinMismatch is ApkVerificationResult.Invalid)
        assertEquals(
            ApkVerificationFailureKind.SIGNING_MISMATCH,
            (metadataPinMismatch as ApkVerificationResult.Invalid).failureKind
        )
    }

    @Test
    fun updateManagerPreDetectsSigningMismatchAndDoesNotRepeatedlyOfferIncompatibleDownload() = runBlocking {
        val settingsRepo = SettingsRepository(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val remoteApkSha = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"

        val transport = ReleaseHttpTransport { url, _, _ ->
            when {
                url.endsWith("/releases/latest") -> HttpResponsePayload(
                    statusCode = 200,
                    etag = "\"v132-cert-test\"",
                    body = """
                        {
                          "tag_name": "v1.3.2",
                          "name": "RetroGrade v1.3.2",
                          "body": "Permanent release signing.",
                          "published_at": "2026-12-29T05:00:00Z",
                          "html_url": "https://github.com/GhostSquadron7/RetroGrade/releases/tag/v1.3.2",
                          "draft": false,
                          "prerelease": false,
                          "assets": [
                            {
                              "name": "RetroGrade.apk",
                              "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.2/RetroGrade.apk",
                              "size": 19500000,
                              "content_type": "application/vnd.android.package-archive"
                            },
                            {
                              "name": "update.json",
                              "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.2/update.json",
                              "size": 320,
                              "content_type": "application/json"
                            }
                          ]
                        }
                    """.trimIndent()
                )
                url.endsWith("update.json") -> HttpResponsePayload(
                    statusCode = 200,
                    body = """
                        {
                          "versionName": "1.3.2",
                          "versionCode": 6,
                          "applicationId": "com.aistudio.snapora.vxkrmp",
                          "minSdk": 26,
                          "apkFileName": "RetroGrade.apk",
                          "apkSizeBytes": 19500000,
                          "sha256": "$remoteApkSha",
                          "signingCertSha256": "$permanentCertSha256"
                        }
                    """.trimIndent()
                )
                else -> HttpResponsePayload(404, "")
            }
        }

        // Simulate an older v1.3.0 debug-signed build installed with mismatchedCertSha256
        val mismatchedInspector = object : ApkPackageInspector {
            override fun getInstalledSigningCertSha256Set() = setOf(mismatchedCertSha256)
            override fun inspectArchive(apkFile: File) = null
        }

        val manager = AppUpdateManager(
            context = app,
            settingsRepository = settingsRepo,
            releaseClient = GitHubReleaseClient("1.3.0", transport = transport),
            downloader = ApkDownloader(app, "1.3.0"),
            verifier = ApkSecurityVerifier(app, inspector = mismatchedInspector),
            networkAvailabilityChecker = { true },
            installedVersionProvider = {
                InstalledAppVersion("1.3.0", 4L, UpdateConstants.EXPECTED_APPLICATION_ID)
            },
            scope = scope
        )

        try {
            manager.checkForUpdatesManually()
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline && manager.uiState.value.status !is UpdateStatus.Error) {
                delay(25)
            }

            val err = manager.uiState.value.status as? UpdateStatus.Error
            assertNotNull("Pre-download check must report signing mismatch error", err)
            assertTrue("Error must be tagged as signing mismatch", err!!.isSigningMismatch)
            assertFalse("Signing mismatch must NOT offer Retry Download", err.canRetryDownload)

            // Re-hydrating on next Settings visit must STILL keep it blocked, not revert to UpdateAvailable!
            val managerAfterRestart = AppUpdateManager(
                context = app,
                settingsRepository = settingsRepo,
                releaseClient = GitHubReleaseClient("1.3.0", transport = transport),
                downloader = ApkDownloader(app, "1.3.0"),
                verifier = ApkSecurityVerifier(app, inspector = mismatchedInspector),
                networkAvailabilityChecker = { true },
                installedVersionProvider = {
                    InstalledAppVersion("1.3.0", 4L, UpdateConstants.EXPECTED_APPLICATION_ID)
                },
                scope = scope
            )
            managerAfterRestart.hydrateIfNeeded()
            val rehydrated = managerAfterRestart.uiState.value.status as? UpdateStatus.Error
            assertNotNull("Restart must not repeatedly offer incompatible APK download", rehydrated)
            assertTrue(rehydrated!!.isSigningMismatch)
            assertFalse(rehydrated.canRetryDownload)
        } finally {
            settingsRepo.setIncompatibleReleaseKey(null)
            scope.cancel()
        }
    }

    @Test
    fun signingMismatchUiShowsMigrationGuidanceAndNeverShowsRetryDownloadButton() {
        val release = GitHubReleaseInfo(
            tagName = "v1.3.2",
            versionName = "1.3.2",
            versionCode = 6L,
            releaseTitle = "RetroGrade v1.3.2",
            releaseNotes = "Permanent signing release.",
            publishedAtIso = "2026-12-29T05:00:00Z",
            htmlUrl = "https://github.com/GhostSquadron7/RetroGrade/releases/tag/v1.3.2",
            isDraft = false,
            isPrerelease = false,
            apkAsset = ReleaseAsset(
                name = "RetroGrade.apk",
                downloadUrl = "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.3.2/RetroGrade.apk",
                sizeBytes = 19_500_000L
            ),
            metadata = null,
            resolvedSha256 = null,
            minSdk = 26
        )

        val state = UpdateUiState(
            installedVersion = InstalledAppVersion("1.3.0", 4L, UpdateConstants.EXPECTED_APPLICATION_ID),
            status = UpdateStatus.Error(
                message = "Update rejected: RetroGrade v1.3.2 uses a different signing certificate than this installed build and cannot be installed in place.",
                canRetryDownload = false,
                isSigningMismatch = true,
                release = release
            ),
            latestRelease = release,
            lastCheckedAtMs = 1_767_000_000_000L
        )

        composeRule.setContent {
            SnaporaTheme {
                UpdatesSettingsCardContent(
                    uiState = state,
                    onCheckForUpdates = {},
                    onDownloadAndInstall = {},
                    onCancelDownload = {},
                    onOpenInstallPermissionSettings = {},
                    onInstallVerifiedNow = {},
                    onToggleAutoCheck = {},
                    onViewGitHubReleases = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_update_signing_mismatch_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_open_release_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_retry_download_button").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_update_download_button").assertDoesNotExist()
    }
}
