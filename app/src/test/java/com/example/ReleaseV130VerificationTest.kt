package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.util.Range
import android.util.Size
import android.view.KeyEvent
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import com.example.camera.CameraFacingKind
import com.example.camera.CameraHardwareKeyTarget
import com.example.camera.CameraZoomMode
import com.example.camera.DeviceHardwareProfile
import com.example.camera.HybridZoomEngine
import com.example.camera.LensCapabilities
import com.example.camera.RawCameraCharacteristicsSnapshot
import com.example.camera.UniversalCameraDiscoveryEngine
import com.example.camera.VolumeButtonAction
import com.example.camera.VolumeButtonShutterController
import com.example.data.local.SettingsRepository
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.frame.FrameCustomizationState
import com.example.frame.PrintFrameRegistry
import com.example.frame.PrintFrameRenderer
import com.example.frame.SignatureWatermarkConfig
import com.example.imaging.PolaroidImageProcessor
import com.example.preset.PresetRegistry
import com.example.update.ApkDownloadStream
import com.example.update.ApkDownloader
import com.example.update.ApkPackageInspector
import com.example.update.ApkPackageInstaller
import com.example.update.ApkSecurityVerifier
import com.example.update.AppUpdateManager
import com.example.update.GitHubReleaseClient
import com.example.update.HttpResponsePayload
import com.example.update.InspectedApkInfo
import com.example.update.InstalledAppVersion
import com.example.update.ReleaseFetchResult
import com.example.update.ReleaseHttpTransport
import com.example.update.UpdateConstants
import com.example.update.UpdateStatus
import com.example.update.VersionComparator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseV130VerificationTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun solidBitmap(w: Int, h: Int, color: Int = Color.rgb(112, 134, 152)): Bitmap =
        createBitmap(w, h).apply { eraseColor(color) }

    private fun countPixelDiffs(a: Bitmap, b: Bitmap): Int {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var diffs = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a[x, y] != b[x, y]) diffs++
            }
        }
        return diffs
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun cameraSnapshot(
        id: String,
        facing: CameraFacingKind,
        focalMm: Float,
        sensorW: Float,
        sensorH: Float,
        isLogical: Boolean = false,
        physicalIds: List<String> = emptyList(),
        isTopLevel: Boolean = true,
        zoomRange: Range<Float>? = null,
        maxDigitalZoom: Float = 8f
    ): RawCameraCharacteristicsSnapshot = RawCameraCharacteristicsSnapshot(
        cameraId = id,
        isInTopLevelIdList = isTopLevel,
        facing = facing,
        isLogicalMultiCamera = isLogical,
        physicalCameraIds = physicalIds,
        focalLengthsMm = listOf(focalMm),
        sensorWidthMm = sensorW,
        sensorHeightMm = sensorH,
        hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL,
        sensorOrientation = if (facing == CameraFacingKind.BACK) 90 else 270,
        hasPhotographicStreams = true,
        isDepthOnly = false,
        isMonochrome = false,
        supportsActivePhysicalIdResultKey = true,
        capabilities = LensCapabilities(
            maxJpegSize = Size(4000, 3000),
            activeArrayWidth = 4000,
            activeArrayHeight = 3000,
            maxAperture = 1.8f,
            supportsOis = true,
            supportsVideoStabilization = true,
            supportsAutofocus = true,
            minFocusDistanceDiopters = 10f,
            hasFlashUnit = facing == CameraFacingKind.BACK,
            supportsRawDng = true,
            supportsManualSensor = true,
            supportsLogicalZoomRatio = zoomRange != null,
            logicalZoomRatioRange = zoomRange,
            maxDigitalZoom = maxDigitalZoom
        )
    )

    @Test
    fun versionIdentityMatchesV134ReleaseMetadata() {
        assertEquals("1.3.5", BuildConfig.VERSION_NAME)
        assertEquals(9, BuildConfig.VERSION_CODE)
        assertEquals("com.aistudio.snapora.vxkrmp", BuildConfig.APPLICATION_ID)
        assertEquals("https://github.com/GhostSquadron7/RetroGrade/releases", UpdateConstants.RELEASES_URL)
        assertTrue(
            "Remote v1.3.5 (code 9) must be detected as newer than installed v1.3.4 (code 8)",
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.4",
                installedVersionCode = 8L,
                remoteVersionName = BuildConfig.VERSION_NAME,
                remoteVersionCode = BuildConfig.VERSION_CODE.toLong()
            )
        )
        assertFalse(
            "Installed v1.3.5 (code 9) must be UpToDate against remote v1.3.5 (code 9)",
            VersionComparator.isUpdateAvailable(
                installedVersionName = BuildConfig.VERSION_NAME,
                installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
                remoteVersionName = "1.3.5",
                remoteVersionCode = 9L
            )
        )
        assertTrue(
            "Remote v1.3.6 (code 10) must be detected as newer than v1.3.5 (code 9)",
            VersionComparator.isUpdateAvailable(
                installedVersionName = BuildConfig.VERSION_NAME,
                installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
                remoteVersionName = "1.3.6",
                remoteVersionCode = 10L
            )
        )
    }

    @Test
    fun brandedPosterTemplatesSuppressDuplicateSignatureWhileUnbrandedPostersKeepSignature() {
        val renderer = PrintFrameRenderer(app)
        val photo = solidBitmap(300, 340)
        try {
            val brandedPosterIds = listOf(
                PrintFrameRegistry.POSTER_MAGAZINE_COVER_ID,
                PrintFrameRegistry.POSTER_FILM_STRIP_ID,
                PrintFrameRegistry.POSTER_ART_PRINT_ID,
                PrintFrameRegistry.POSTER_VINTAGE_CINEMA_ID
            )
            val unbrandedPosterIds = listOf(
                PrintFrameRegistry.POSTER_POLAROID_STACK_ID,
                PrintFrameRegistry.POSTER_POSTCARD_ID,
                PrintFrameRegistry.POSTER_FILM_POSTER_ID,
                PrintFrameRegistry.POSTER_SCRAPBOOK_ID
            )

            // 1. Branded poster templates already carry RetroGrade typography -> zero duplicate watermark
            for (frameId in brandedPosterIds) {
                val def = PrintFrameRegistry.findById(frameId)
                assertTrue("Branded poster $frameId must declare hasBuiltInBrandMark=true", def.hasBuiltInBrandMark)

                val withAutoSig = PhotoEditState(
                    format = PhotoFormat.CLASSIC_POLAROID,
                    frameCustomization = FrameCustomizationState(frameId = frameId),
                    signatureWatermark = SignatureWatermarkConfig.DEFAULT
                )
                val withoutSig = withAutoSig.copy(signatureWatermark = SignatureWatermarkConfig.DISABLED)

                val bmpOn = renderer.composeSinglePrint(photo, withAutoSig)
                val bmpOff = renderer.composeSinglePrint(photo, withoutSig)
                try {
                    val diffs = countPixelDiffs(bmpOn, bmpOff)
                    assertEquals(
                        "Branded poster $frameId must NOT draw a duplicate RetroGrade watermark (diffs=$diffs)",
                        0,
                        diffs
                    )
                } finally {
                    bmpOn.recycle()
                    bmpOff.recycle()
                }
            }

            // 2. Unbranded poster templates have no built-in RetroGrade wordmark -> automatic signature renders cleanly
            for (frameId in unbrandedPosterIds) {
                val def = PrintFrameRegistry.findById(frameId)
                assertFalse("Unbranded poster $frameId must declare hasBuiltInBrandMark=false", def.hasBuiltInBrandMark)

                val withAutoSig = PhotoEditState(
                    format = PhotoFormat.CLASSIC_POLAROID,
                    frameCustomization = FrameCustomizationState(frameId = frameId),
                    signatureWatermark = SignatureWatermarkConfig.DEFAULT
                )
                val withoutSig = withAutoSig.copy(signatureWatermark = SignatureWatermarkConfig.DISABLED)

                val bmpOn = renderer.composeSinglePrint(photo, withAutoSig)
                val bmpOff = renderer.composeSinglePrint(photo, withoutSig)
                try {
                    val diffs = countPixelDiffs(bmpOn, bmpOff)
                    assertTrue(
                        "Unbranded poster $frameId should render automatic RetroGrade signature cleanly (diffs=$diffs)",
                        diffs > 40
                    )
                } finally {
                    bmpOn.recycle()
                    bmpOff.recycle()
                }
            }
        } finally {
            renderer.trimCaches()
            photo.recycle()
        }
    }

    @Test
    fun updateClientResolvesSidecarSha256AssetWhenUpdateJsonAndDigestAreAbsent() = runBlocking {
        val expectedHash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val releaseJson = """
            {
              "tag_name": "v1.4.0",
              "name": "RetroGrade v1.4.0",
              "body": "Stability release without inline sha",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-05-01T12:00:00Z",
              "html_url": "https://github.com/GhostSquadron7/RetroGrade/releases/tag/v1.4.0",
              "assets": [
                {
                  "name": "RetroGrade.apk",
                  "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.4.0/RetroGrade.apk",
                  "size": 18000000,
                  "content_type": "application/vnd.android.package-archive"
                },
                {
                  "name": "RetroGrade.apk.sha256",
                  "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.4.0/RetroGrade.apk.sha256",
                  "size": 82,
                  "content_type": "text/plain"
                }
              ]
            }
        """.trimIndent()

        val fakeTransport = object : ReleaseHttpTransport {
            override fun get(url: String, headers: Map<String, String>, maxBytes: Long): HttpResponsePayload {
                return when {
                    url == UpdateConstants.LATEST_RELEASE_API_URL -> HttpResponsePayload(
                        statusCode = 200,
                        body = releaseJson,
                        etag = "\"etag-sidecar\""
                    )
                    url.endsWith("RetroGrade.apk.sha256") -> HttpResponsePayload(
                        statusCode = 200,
                        body = "$expectedHash  RetroGrade.apk\n",
                        etag = null
                    )
                    else -> HttpResponsePayload(statusCode = 404, body = "", etag = null)
                }
            }
        }

        val client = GitHubReleaseClient(userAgentVersion = "1.3.0", transport = fakeTransport)
        val result = client.fetchLatestStableRelease()
        assertTrue(result is ReleaseFetchResult.Success)
        val success = result as ReleaseFetchResult.Success
        assertEquals(expectedHash, success.release.resolvedSha256)
        assertEquals("RetroGrade.apk", success.release.apkAsset?.name)
    }

    @Test
    fun updateManagerBlocksMismatchedApplicationIdPreDownloadAndRecoversFromInstallingOnResume() = runBlocking {
        val fakeApkBytes = ByteArray(4096) { (it % 251).toByte() }.apply {
            this[0] = 0x50 // 'P'
            this[1] = 0x4B // 'K'
            this[2] = 0x03
            this[3] = 0x04
        }
        val fakeApkSha = sha256Hex(fakeApkBytes)
        val releaseJson = """
            {
              "tag_name": "v1.4.0",
              "name": "RetroGrade v1.4.0",
              "body": "Test release",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-05-01T12:00:00Z",
              "html_url": "https://github.com/GhostSquadron7/RetroGrade/releases/tag/v1.4.0",
              "assets": [
                {
                  "name": "RetroGrade.apk",
                  "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.4.0/RetroGrade.apk",
                  "size": ${fakeApkBytes.size},
                  "content_type": "application/vnd.android.package-archive"
                },
                {
                  "name": "update.json",
                  "browser_download_url": "https://github.com/GhostSquadron7/RetroGrade/releases/download/v1.4.0/update.json",
                  "size": 256,
                  "content_type": "application/json"
                }
              ]
            }
        """.trimIndent()

        val wrongPackageMetadataJson = """
            {
              "versionName": "1.4.0",
              "versionCode": 5,
              "applicationId": "com.malicious.otherapp",
              "apkFileName": "RetroGrade.apk",
              "sha256": "$fakeApkSha",
              "minSdk": 26
            }
        """.trimIndent()

        val mismatchedTransport = object : ReleaseHttpTransport {
            override fun get(url: String, headers: Map<String, String>, maxBytes: Long): HttpResponsePayload {
                return when {
                    url == UpdateConstants.LATEST_RELEASE_API_URL -> HttpResponsePayload(200, releaseJson, null)
                    url.endsWith("update.json") -> HttpResponsePayload(200, wrongPackageMetadataJson, null)
                    else -> HttpResponsePayload(404, "", null)
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            // 1. Pre-download applicationId mismatch must fail immediately without offering Download
            val manager = AppUpdateManager(
                context = app,
                settingsRepository = SettingsRepository(app),
                releaseClient = GitHubReleaseClient(userAgentVersion = "1.3.0", transport = mismatchedTransport),
                downloader = ApkDownloader(context = app, userAgentVersion = "1.3.0"),
                verifier = ApkSecurityVerifier(app),
                installer = ApkPackageInstaller(
                    context = app,
                    canInstallProvider = { true },
                    customInstallLauncher = { Result.success(Unit) }
                ),
                installedVersionProvider = {
                    InstalledAppVersion(
                        versionName = "1.3.0",
                        versionCode = 4L,
                        applicationId = "com.aistudio.snapora.vxkrmp"
                    )
                },
                networkAvailabilityChecker = { true },
                scope = scope
            )

            manager.checkForUpdatesInternal(manual = true)
            val statusAfterCheck = manager.uiState.value.status
            assertTrue("Expected Error on mismatched applicationId, got $statusAfterCheck", statusAfterCheck is UpdateStatus.Error)
            assertTrue((statusAfterCheck as UpdateStatus.Error).message.contains("com.malicious.otherapp"))

            // 2. Verify Installing -> Resume recovery when fallback installer was dismissed by user
            val matchingMeta = wrongPackageMetadataJson.replace("com.malicious.otherapp", "com.aistudio.snapora.vxkrmp")
            val matchingTransport = object : ReleaseHttpTransport {
                override fun get(url: String, headers: Map<String, String>, maxBytes: Long): HttpResponsePayload {
                    return when {
                        url == UpdateConstants.LATEST_RELEASE_API_URL -> HttpResponsePayload(200, releaseJson, null)
                        url.endsWith("update.json") -> HttpResponsePayload(200, matchingMeta, null)
                        else -> HttpResponsePayload(404, "", null)
                    }
                }
            }
            val fakeInspector = object : ApkPackageInspector {
                override fun inspectArchive(apkFile: File): InspectedApkInfo = InspectedApkInfo(
                    packageName = "com.aistudio.snapora.vxkrmp",
                    versionName = "1.4.0",
                    versionCode = 5L,
                    minSdkVersion = 26,
                    signingCertSha256Set = setOf("aabbcc"),
                    nativeAbis = emptySet()
                )

                override fun getInstalledSigningCertSha256Set(): Set<String> = setOf("aabbcc")
            }
            val manager2 = AppUpdateManager(
                context = app,
                settingsRepository = SettingsRepository(app),
                releaseClient = GitHubReleaseClient(userAgentVersion = "1.3.0", transport = matchingTransport),
                downloader = ApkDownloader(
                    context = app,
                    userAgentVersion = "1.3.0",
                    streamOpener = { _, _ ->
                        ApkDownloadStream(
                            inputStream = ByteArrayInputStream(fakeApkBytes),
                            contentLengthBytes = fakeApkBytes.size.toLong()
                        )
                    },
                    freeSpaceProvider = { 256L * 1024L * 1024L }
                ),
                verifier = ApkSecurityVerifier(context = app, inspector = fakeInspector),
                installer = ApkPackageInstaller(
                    context = app,
                    canInstallProvider = { true },
                    customInstallLauncher = { Result.success(Unit) }
                ),
                installedVersionProvider = {
                    InstalledAppVersion("1.3.0", 4L, "com.aistudio.snapora.vxkrmp")
                },
                networkAvailabilityChecker = { true },
                scope = scope
            )
            manager2.checkForUpdatesInternal(manual = true)
            assertTrue(manager2.uiState.value.status is UpdateStatus.UpdateAvailable)

            manager2.downloadAndInstallUpdate()
            kotlinx.coroutines.withTimeout(5_000L) {
                while (
                    manager2.uiState.value.status is UpdateStatus.UpdateAvailable ||
                    manager2.uiState.value.status is UpdateStatus.Downloading ||
                    manager2.uiState.value.status is UpdateStatus.Verifying ||
                    manager2.uiState.value.status is UpdateStatus.ReadyToInstall
                ) {
                    kotlinx.coroutines.delay(15L)
                }
            }
            assertTrue(
                "Expected Installing status after verified download + install launch, got ${manager2.uiState.value.status}",
                manager2.uiState.value.status is UpdateStatus.Installing
            )

            // User cancels Android's fallback installer dialog and returns to RetroGrade -> must recover cleanly
            manager2.recheckInstallPermissionOnResume()
            assertTrue(
                "Expected ReadyToInstall after resume without upgrade, got ${manager2.uiState.value.status}",
                manager2.uiState.value.status is UpdateStatus.ReadyToInstall
            )
            manager2.cleanupObsoleteApks()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun hybridZoomEngineEnforces10xHardCapUnderStressAcrossHighAndLowCapabilityDevices() {
        // Device A: Flagship 100x hardware capability -> MUST be strictly capped at 10.0x
        val flagshipSnaps = mapOf(
            "0" to cameraSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = 6.8f,
                sensorW = 9.8f,
                sensorH = 7.35f,
                isLogical = true,
                physicalIds = listOf("2", "3", "4", "5"),
                zoomRange = Range(0.5f, 100f),
                maxDigitalZoom = 100f
            ),
            "2" to cameraSnapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 2.2f,
                sensorW = 6.4f,
                sensorH = 4.8f,
                zoomRange = Range(1f, 8f),
                maxDigitalZoom = 8f
            ),
            "3" to cameraSnapshot(
                id = "3",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 6.8f,
                sensorW = 9.8f,
                sensorH = 7.35f,
                zoomRange = Range(1f, 30f),
                maxDigitalZoom = 30f
            ),
            "4" to cameraSnapshot(
                id = "4",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 14.5f,
                sensorW = 6.4f,
                sensorH = 4.8f,
                zoomRange = Range(1f, 30f),
                maxDigitalZoom = 30f
            ),
            "5" to cameraSnapshot(
                id = "5",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 22.0f,
                sensorW = 5.6f,
                sensorH = 4.2f,
                zoomRange = Range(1f, 20f),
                maxDigitalZoom = 20f
            ),
            "1" to cameraSnapshot(
                id = "1",
                facing = CameraFacingKind.FRONT,
                focalMm = 3.2f,
                sensorW = 4.8f,
                sensorH = 3.6f,
                zoomRange = Range(1f, 16f),
                maxDigitalZoom = 16f
            )
        )
        val flagshipProfile: DeviceHardwareProfile = UniversalCameraDiscoveryEngine.analyzeSnapshots(
            snapshots = flagshipSnaps,
            topLevelCameraIds = listOf("0", "1"),
            manufacturer = "TestOEM",
            brand = "TestOEM",
            model = "Flagship100x",
            deviceName = "flagship",
            androidVersionRelease = "16",
            sdkInt = 36,
            socName = "Snapdragon",
            chipsetFamily = com.example.camera.ChipsetFamily.QUALCOMM_SNAPDRAGON,
            isEmulator = false
        )

        val rearRange = HybridZoomEngine.computeZoomRange(flagshipProfile, CameraFacingKind.BACK, CameraZoomMode.SMART_HYBRID)
        val frontRange = HybridZoomEngine.computeZoomRange(flagshipProfile, CameraFacingKind.FRONT, CameraZoomMode.SMART_HYBRID)
        assertTrue("Rear min zoom should preserve ultrawide (< 0.8x)", rearRange.minZoom < 0.8f)
        assertEquals(10.0f, rearRange.maxZoom, 0.001f)
        assertEquals(10.0f, frontRange.maxZoom, 0.001f)

        // Stress test 120 continuous/extreme zoom requests
        val testMagnifications = listOf(
            0.1f, 0.5f, 0.9f, 1f, 1.5f, 2f, 2.9f, 3f, 4.9f, 5f, 7.5f, 9.9f, 10f,
            10.5f, 12f, 15f, 20f, 30f, 50f, 100f, 999f
        )
        var currentLens = flagshipProfile.primaryRearLens
        var currentZoom = 1f
        repeat(6) {
            for (req in testMagnifications) {
                val decision = HybridZoomEngine.selectSensorAndZoom(
                    requestedZoom = req,
                    profile = flagshipProfile,
                    facing = CameraFacingKind.BACK,
                    zoomMode = CameraZoomMode.SMART_HYBRID,
                    currentLens = currentLens,
                    currentZoom = currentZoom
                )
                assertNotNull(decision)
                assertTrue(
                    "Effective zoom ${decision!!.effectiveOverallZoom} must NEVER exceed 10x",
                    decision.effectiveOverallZoom <= HybridZoomEngine.MAX_OVERALL_ZOOM + 0.001f
                )
                assertTrue(
                    "Overall zoom via sensor magnification must NEVER exceed 10x",
                    decision.selectedLens.opticalMagnification * decision.sensorRelativeZoom <= HybridZoomEngine.MAX_OVERALL_ZOOM + 0.05f
                )
                currentLens = decision.selectedLens
                currentZoom = decision.effectiveOverallZoom
            }
        }

        // Device B: Lower-capability 6x rear / 4x front phone -> MUST respect true hardware max instead of faking 10x
        val midRangeSnaps = mapOf(
            "0" to cameraSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = 4.7f,
                sensorW = 6.4f,
                sensorH = 4.8f,
                zoomRange = Range(1f, 6f),
                maxDigitalZoom = 6f
            ),
            "1" to cameraSnapshot(
                id = "1",
                facing = CameraFacingKind.FRONT,
                focalMm = 3.1f,
                sensorW = 4.6f,
                sensorH = 3.45f,
                zoomRange = Range(1f, 4f),
                maxDigitalZoom = 4f
            )
        )
        val midRangeProfile = UniversalCameraDiscoveryEngine.analyzeSnapshots(
            snapshots = midRangeSnaps,
            topLevelCameraIds = listOf("0", "1"),
            manufacturer = "TestOEM",
            brand = "TestOEM",
            model = "MidRange6x",
            deviceName = "midrange",
            androidVersionRelease = "16",
            sdkInt = 36,
            socName = "Dimensity",
            chipsetFamily = com.example.camera.ChipsetFamily.MEDIATEK_DIMENSITY_HELIO,
            isEmulator = false
        )
        assertEquals(6.0f, HybridZoomEngine.computeZoomRange(midRangeProfile, CameraFacingKind.BACK, CameraZoomMode.SMART_HYBRID).maxZoom, 0.01f)
        assertEquals(4.0f, HybridZoomEngine.computeZoomRange(midRangeProfile, CameraFacingKind.FRONT, CameraZoomMode.SMART_HYBRID).maxZoom, 0.01f)
    }

    @Test
    fun volumeButtonStressTestPreventsAutoRepeatSimultaneousDoubleFireAndRestoresSystemVolumeOutsideCamera() {
        var nowMs = 1_000L
        val controller = VolumeButtonShutterController(clockMs = { nowMs })
        var isCameraReady = true
        var shutters = 0
        var zoomIns = 0
        var zoomOuts = 0

        controller.setAction(VolumeButtonAction.SHUTTER_BOTH)
        controller.onActivityResumed(true)
        controller.onWindowFocusChanged(true)
        controller.setSplashVisible(false)
        controller.setCameraRouteActive(true)
        controller.registerCameraTarget(
            CameraHardwareKeyTarget(
                isCameraInteractiveAndReady = { isCameraReady },
                onTriggerShutter = { shutters++ },
                onStepZoom = { zoomIn -> if (zoomIn) zoomIns++ else zoomOuts++ }
            )
        )

        // 1. Rapid long-press repeat events (repeatCount > 0) must fire shutter strictly ONCE
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0)))
        for (r in 1..20) {
            nowMs += 35L
            assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, r)))
        }
        assertEquals(1, shutters)

        // 2. Pressing Volume Down while Volume Up is still held must be absorbed without double-firing
        nowMs += 500L
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
        assertEquals(1, shutters)

        // Release both keys
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0)))
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))

        // 3. Zoom mode steps cleanly in both directions across 30 presses
        controller.setAction(VolumeButtonAction.ZOOM_CONTROL)
        for (i in 0 until 15) {
            nowMs += 200L
            assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0)))
            assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0)))
            nowMs += 200L
            assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
            assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
        }
        assertEquals(15, zoomIns)
        assertEquals(15, zoomOuts)

        // 4. Device locked, backgrounded, or outside camera restores normal Android system volume
        controller.setAction(VolumeButtonAction.SHUTTER_BOTH)
        nowMs += 500L
        assertFalse(controller.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP), isDeviceLocked = true))
        isCameraReady = false
        assertFalse(controller.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN), isDeviceLocked = false))
        isCameraReady = true
        controller.onActivityResumed(false)
        assertFalse(controller.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP), isDeviceLocked = false))
    }

    @Test
    fun all26PresetsAndAll5FormatsRenderCleanlyUnderRapidSwitching() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val source = solidBitmap(240, 300, Color.rgb(138, 122, 108))
        try {
            val allPresets = PresetRegistry.allPresets
            assertEquals("RetroGrade must preserve all 30 built-in film presets", 30, allPresets.size)
            for (preset in allPresets) {
                val graded = processor.renderEditedPhotoWindow(
                    source = source,
                    editState = PhotoEditState(
                        filter = preset.legacyFilter,
                        presetId = preset.id,
                        format = PhotoFormat.CLASSIC_POLAROID,
                        showDateStamp = false
                    ),
                    includeOverlays = false
                )
                assertTrue(graded.width > 0 && graded.height > 0)
                graded.recycle()
            }

            assertEquals("RetroGrade must preserve all 5 photographic modes", 5, PhotoFormat.entries.size)
            for (format in PhotoFormat.entries) {
                val print = processor.renderFinalPrint(
                    source = source,
                    editState = PhotoEditState(
                        format = format,
                        presetId = PresetRegistry.defaultCameraPreset.id,
                        signatureWatermark = SignatureWatermarkConfig.DEFAULT
                    )
                )
                assertTrue("Mode $format must produce a valid bitmap", print.width > 0 && print.height > 0)
                print.recycle()
            }
        } finally {
            processor.trimCaches()
            source.recycle()
        }
    }

    @Test
    fun simultaneousHardwareAndOnScreenShutter_areMutuallyExclusiveBothWays_andSupportTripleShot() {
        var nowMs = 5_000L
        val controller = VolumeButtonShutterController(clockMs = { nowMs })
        var totalCaptures = 0

        controller.setAction(VolumeButtonAction.SHUTTER_BOTH)
        controller.onActivityResumed(true)
        controller.onWindowFocusChanged(true)
        controller.setSplashVisible(false)
        controller.setCameraRouteActive(true)
        controller.registerCameraTarget(
            CameraHardwareKeyTarget(
                isCameraInteractiveAndReady = { true },
                onTriggerShutter = { totalCaptures++ },
                onStepZoom = {}
            )
        )

        // 1. Hardware press first -> simultaneous on-screen tap (20ms later) MUST be rejected
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
        assertEquals(1, totalCaptures)
        nowMs += 20L
        assertFalse(
            "On-screen shutter tap while volume key is held must be rejected",
            controller.tryAcquireExternalShutter()
        )
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
        nowMs += 40L
        assertFalse(
            "On-screen shutter tap within 220ms debounce window after volume shutter must be rejected",
            controller.tryAcquireExternalShutter()
        )

        // 2. On-screen shutter tap first -> simultaneous hardware press (30ms later) MUST be rejected
        nowMs += 400L
        assertTrue(controller.tryAcquireExternalShutter())
        totalCaptures++
        assertEquals(2, totalCaptures)
        nowMs += 30L
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0)))
        assertEquals("Hardware press within 220ms of on-screen tap must not duplicate capture", 2, totalCaptures)
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0)))

        // 3. Interchangeable Triple Shot sequence (Shot 1: Volume Up, Shot 2: On-Screen, Shot 3: Volume Down)
        var tripleShots = 0
        nowMs += 500L
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0)))
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0)))
        tripleShots++

        nowMs += 500L
        assertTrue(controller.tryAcquireExternalShutter())
        totalCaptures++
        tripleShots++

        nowMs += 500L
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
        assertTrue(controller.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
        tripleShots++

        assertEquals(3, tripleShots)
        assertEquals(5, totalCaptures)
    }

    @Test
    fun stress100ConsecutivePrints_andLongPosterTextEditing_remainStable() = runBlocking {
        val processor = PolaroidImageProcessor(app)
        val source = solidBitmap(180, 220, Color.rgb(120, 140, 155))
        val formats = PhotoFormat.entries
        val posters = PrintFrameRegistry.allFrames.filter { it.isPosterTemplate }
        val presets = PresetRegistry.allPresets
        try {
            // Stress test 100 consecutive renders cycling all modes, 26 presets, 8 posters, long custom texts, and signature toggles
            for (i in 0 until 100) {
                val format = formats[i % formats.size]
                val preset = presets[i % presets.size]
                val poster = posters[i % posters.size]
                val usePoster = i % 2 == 0
                val longText = "SUPERLONGDESTINATION_${i}_VERIFICATION_STRESS_TEST_TEXT"
                val frameCustomization = if (usePoster) {
                    FrameCustomizationState(
                        frameId = poster.id,
                        addFrameToStandard = format == PhotoFormat.STANDARD_PHOTO && (i % 4 == 0),
                        customTextValues = mapOf(
                            PrintFrameRegistry.POSTCARD_GREETING_PLACE_KEY to longText,
                            PrintFrameRegistry.POSTCARD_STAMP_COUNTRY_KEY to longText,
                            PrintFrameRegistry.ART_PRINT_TITLE_KEY to longText
                        )
                    )
                } else {
                    FrameCustomizationState(frameId = PrintFrameRegistry.ORIGINAL_WHITE_ID)
                }

                val signature = SignatureWatermarkConfig.DEFAULT.copy(
                    enabled = i % 3 != 0,
                    position = com.example.frame.SignaturePosition.entries[i % com.example.frame.SignaturePosition.entries.size],
                    size = com.example.frame.SignatureSize.entries[i % com.example.frame.SignatureSize.entries.size]
                )

                val rendered = processor.renderFinalPrint(
                    source = source,
                    editState = PhotoEditState(
                        format = format,
                        presetId = preset.id,
                        filter = preset.legacyFilter,
                        frameCustomization = frameCustomization,
                        signatureWatermark = signature,
                        showDateStamp = i % 5 == 0
                    )
                )
                assertTrue("Render #$i must produce valid dimensions", rendered.width > 0 && rendered.height > 0)
                rendered.recycle()
            }
        } finally {
            processor.trimCaches()
            source.recycle()
        }
    }
}
