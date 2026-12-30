package com.example

import android.app.Application
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraEngineState
import com.example.camera.CameraFacingKind
import com.example.camera.CameraFocusCoordinateMapper
import com.example.camera.CameraRoutingMode
import com.example.camera.CameraSwitchPlanner
import com.example.camera.CameraZoomMode
import com.example.camera.ChipsetFamily
import com.example.camera.DeviceHardwareProfile
import com.example.camera.HybridZoomEngine
import com.example.camera.LensCapabilities
import com.example.camera.LensSwitchStrategy
import com.example.camera.LensType
import com.example.camera.LiveFilterCameraView
import com.example.camera.ManualCameraControls
import com.example.camera.RawCameraCharacteristicsSnapshot
import com.example.camera.SceneTelemetrySnapshot
import com.example.camera.ShutterAfReadinessDecision
import com.example.camera.ShutterFocusPolicy
import com.example.camera.TapFocusStatus
import com.example.camera.TapFocusTelemetry
import com.example.camera.UniversalCameraDiscoveryEngine
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.imaging.PolaroidImageProcessor
import com.example.ui.camera.CameraViewModel
import com.example.update.UpdateConstants
import com.example.update.UpdateMetadata
import com.example.update.VersionComparator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CameraV131OptimizationTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun snapshot(
        id: String,
        facing: CameraFacingKind = CameraFacingKind.BACK,
        focalMm: Float,
        sensorW: Float,
        sensorH: Float,
        isLogical: Boolean = false,
        physicalIds: List<String> = emptyList(),
        isTopLevel: Boolean = true,
        zoomRange: Range<Float>? = null,
        maxDigitalZoom: Float = 10f,
        supportsAutofocus: Boolean = true,
        minFocusDiopters: Float = 10f,
        ois: Boolean = true,
        hasPhotographicStreams: Boolean = true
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
        hasPhotographicStreams = hasPhotographicStreams,
        hasAnyImageStream = true,
        isDepthOnly = false,
        isMonochrome = false,
        supportsActivePhysicalIdResultKey = true,
        capabilities = LensCapabilities(
            maxJpegSize = Size(4000, 3000),
            activeArrayWidth = 4000,
            activeArrayHeight = 3000,
            maxAperture = 1.8f,
            supportsOis = ois,
            supportsVideoStabilization = true,
            supportsAutofocus = supportsAutofocus,
            minFocusDistanceDiopters = minFocusDiopters,
            hasFlashUnit = facing == CameraFacingKind.BACK,
            supportsRawDng = true,
            supportsManualSensor = true,
            supportsLogicalZoomRatio = zoomRange != null,
            logicalZoomRatioRange = zoomRange,
            maxDigitalZoom = maxDigitalZoom
        )
    )

    private fun buildTripleLogicalProfile(
        subCamerasExposeOwnJpegStreams: Boolean = false
    ): DeviceHardwareProfile {
        val snaps = mapOf(
            "0" to snapshot(
                id = "0",
                focalMm = 6.8f,
                sensorW = 9.8f,
                sensorH = 7.35f,
                isLogical = true,
                physicalIds = listOf("2", "3", "4"),
                zoomRange = Range(0.5f, 10f),
                maxDigitalZoom = 10f
            ),
            // 0.5x Ultrawide with close-focus AF macro capability (25D = 4 cm)
            "2" to snapshot(
                id = "2",
                isTopLevel = false,
                focalMm = 2.2f,
                sensorW = 6.4f,
                sensorH = 4.8f,
                zoomRange = Range(1f, 4f),
                maxDigitalZoom = 4f,
                supportsAutofocus = true,
                minFocusDiopters = 25f,
                ois = false,
                hasPhotographicStreams = subCamerasExposeOwnJpegStreams
            ),
            // 1x Primary Wide (10D = 10 cm)
            "3" to snapshot(
                id = "3",
                isTopLevel = false,
                focalMm = 6.8f,
                sensorW = 9.8f,
                sensorH = 7.35f,
                zoomRange = Range(1f, 10f),
                maxDigitalZoom = 10f,
                supportsAutofocus = true,
                minFocusDiopters = 10f,
                ois = true,
                hasPhotographicStreams = subCamerasExposeOwnJpegStreams
            ),
            // 3x Telephoto (4D = 25 cm)
            "4" to snapshot(
                id = "4",
                isTopLevel = false,
                focalMm = 12.2f,
                sensorW = 5.8f,
                sensorH = 4.35f,
                zoomRange = Range(1f, 10f),
                maxDigitalZoom = 10f,
                supportsAutofocus = true,
                minFocusDiopters = 4f,
                ois = true,
                hasPhotographicStreams = subCamerasExposeOwnJpegStreams
            ),
            // Front camera
            "1" to snapshot(
                id = "1",
                facing = CameraFacingKind.FRONT,
                focalMm = 3.8f,
                sensorW = 5.1f,
                sensorH = 3.8f,
                zoomRange = Range(1f, 8f),
                maxDigitalZoom = 8f,
                ois = false
            )
        )
        return UniversalCameraDiscoveryEngine.analyzeSnapshots(
            snapshots = snaps,
            topLevelCameraIds = listOf("0", "1"),
            manufacturer = "TestOEM",
            brand = "TestBrand",
            model = "FlagshipTriple",
            deviceName = "flagship",
            androidVersionRelease = "16",
            sdkInt = 36,
            socName = "Snapdragon",
            chipsetFamily = ChipsetFamily.QUALCOMM_SNAPDRAGON,
            isEmulator = false
        )
    }

    @Test
    fun switchPlannerChoosesZeroTeardownForLogicalZoomRatioUpdates() {
        val profile = buildTripleLogicalProfile()
        val rear = profile.verifiedLensesForFacing(CameraFacingKind.BACK)
        val wide = rear.first { it.lensType == LensType.PRIMARY_WIDE }
        val tele = rear.first { it.physicalCameraId == "4" }

        assertEquals(CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED, wide.routingMode)
        assertEquals(CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED, tele.routingMode)

        val strategy = CameraSwitchPlanner.planLensSwitch(
            previousLens = wide,
            targetLens = tele,
            hasOpenDevice = true,
            hasActiveSession = true,
            hasMatchingPreviewSurface = true,
            streamConfigChanged = false
        )
        assertEquals(LensSwitchStrategy.LIVE_LOGICAL_ZOOM_UPDATE, strategy)
    }

    @Test
    fun switchPlannerReusesCameraDeviceForPhysicalStreamAndStreamConfigChanges() {
        val streamProfile = buildTripleLogicalProfile(subCamerasExposeOwnJpegStreams = true)
        val streamRear = streamProfile.verifiedLensesForFacing(CameraFacingKind.BACK)
        val wideStream = streamRear.first { it.lensType == LensType.PRIMARY_WIDE }
        val teleStream = streamRear.first { it.physicalCameraId == "4" }
        assertEquals(CameraRoutingMode.LOGICAL_PHYSICAL_STREAM, wideStream.routingMode)
        assertEquals(CameraRoutingMode.LOGICAL_PHYSICAL_STREAM, teleStream.routingMode)

        val logicalProfile = buildTripleLogicalProfile(subCamerasExposeOwnJpegStreams = false)
        val wideLogical = logicalProfile.verifiedLensesForFacing(CameraFacingKind.BACK)
            .first { it.lensType == LensType.PRIMARY_WIDE }

        // Switching physical stream on the same open logical device reuses CameraDevice
        assertEquals(
            LensSwitchStrategy.REUSE_CAMERA_DEVICE_NEW_SESSION,
            CameraSwitchPlanner.planLensSwitch(
                previousLens = wideStream,
                targetLens = teleStream,
                hasOpenDevice = true,
                hasActiveSession = true,
                hasMatchingPreviewSurface = true,
                streamConfigChanged = false
            )
        )

        // Same logical zoom lens with RAW/HEIF/rotation stream config change also reuses CameraDevice
        assertEquals(
            LensSwitchStrategy.REUSE_CAMERA_DEVICE_NEW_SESSION,
            CameraSwitchPlanner.planLensSwitch(
                previousLens = wideLogical,
                targetLens = wideLogical,
                hasOpenDevice = true,
                hasActiveSession = true,
                hasMatchingPreviewSurface = true,
                streamConfigChanged = true
            )
        )
    }

    @Test
    fun switchPlannerUsesFullDeviceReopenWhenCameraIdDiffersOrClosed() {
        val profile = buildTripleLogicalProfile()
        val wide = profile.verifiedLensesForFacing(CameraFacingKind.BACK)
            .first { it.lensType == LensType.PRIMARY_WIDE }
        val front = profile.verifiedLensesForFacing(CameraFacingKind.FRONT).first()

        assertEquals(
            LensSwitchStrategy.FULL_DEVICE_REOPEN,
            CameraSwitchPlanner.planLensSwitch(
                previousLens = wide,
                targetLens = front,
                hasOpenDevice = true,
                hasActiveSession = true,
                hasMatchingPreviewSurface = true,
                streamConfigChanged = false
            )
        )
        assertEquals(
            LensSwitchStrategy.FULL_DEVICE_REOPEN,
            CameraSwitchPlanner.planLensSwitch(
                previousLens = wide,
                targetLens = wide,
                hasOpenDevice = false,
                hasActiveSession = false,
                hasMatchingPreviewSurface = true,
                streamConfigChanged = false
            )
        )
    }

    @Test
    fun adaptiveHysteresisScalesWithFocalLengthGap() {
        val tightBand = HybridZoomEngine.computeAdaptiveHysteresisBand(1f, 1.5f)
        val standardBand = HybridZoomEngine.computeAdaptiveHysteresisBand(1f, 2f)
        val wideBand = HybridZoomEngine.computeAdaptiveHysteresisBand(1f, 3f)
        val hugeBand = HybridZoomEngine.computeAdaptiveHysteresisBand(1f, 5f)

        assertTrue("Tight gap band should be >= 6.5%", tightBand >= 0.065f)
        assertTrue("Standard gap band should be >= tight band", standardBand >= tightBand)
        assertTrue("Wide gap band should be >= standard band", wideBand >= standardBand)
        assertTrue("Huge gap band should be >= wide band and <= 12.5%", hugeBand in wideBand..0.125f)
    }

    @Test
    fun antiOscillationCooldownHoldsLensDuringMicroAdjustmentsButAllowsDeliberateJumps() {
        val profile = buildTripleLogicalProfile()
        val rear = profile.verifiedLensesForFacing(CameraFacingKind.BACK)
        val wide = rear.first { it.lensType == LensType.PRIMARY_WIDE }
        val tele = rear.first { it.physicalCameraId == "4" }

        // Just switched to tele 80ms ago (< 320ms cooldown), user jitters slightly below 3x to 2.65x
        val heldDuringCooldown = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 2.65f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = tele,
            currentZoom = 2.95f,
            msSinceLastLensSwitch = 80L
        )
        assertNotNull(heldDuringCooldown)
        assertEquals(
            "Small jitter across threshold during cooldown should hold active lens",
            tele.id,
            heldDuringCooldown!!.selectedLens.id
        )

        // Deliberate quick-stop jump from tele (3x) down to 1.0x bypasses cooldown immediately
        val deliberateJump = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 1.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = tele,
            currentZoom = 3.0f,
            msSinceLastLensSwitch = 80L
        )
        assertNotNull(deliberateJump)
        assertEquals(
            "Deliberate jump to 1.0x must switch immediately despite recent cooldown",
            wide.id,
            deliberateJump!!.selectedLens.id
        )
    }

    @Test
    fun closeUpMacroOptimizationActivatesOnlyInSmartHybridNeverInOpticalOnly() {
        val profile = buildTripleLogicalProfile()
        val rear = profile.verifiedLensesForFacing(CameraFacingKind.BACK)
        val uwMacro = rear.first { it.lensType == LensType.ULTRAWIDE }
        val wide = rear.first { it.lensType == LensType.PRIMARY_WIDE }

        val closeUpTelemetry = SceneTelemetrySnapshot(
            focusDistanceDiopters = 14.5f,
            isCloseFocus = true
        )

        // Subject at ~7 cm (14.5 diopters) exceeds wide lens 10D close-focus limit; UW supports 25D AF
        val macroSelection = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 1.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = wide,
            currentZoom = 1.0f,
            sceneTelemetry = closeUpTelemetry
        )
        assertNotNull(macroSelection)
        assertEquals(
            "Smart Hybrid should automatically select AF ultrawide macro lens for close-up subjects",
            uwMacro.id,
            macroSelection!!.selectedLens.id
        )

        // In OPTICAL_ONLY mode, user explicitly locked the optical lens — never switch automatically
        val opticalOnlySelection = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 1.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.OPTICAL_ONLY,
            currentLens = wide,
            currentZoom = 1.0f,
            sceneTelemetry = closeUpTelemetry
        )
        assertNotNull(opticalOnlySelection)
        assertEquals(
            "Optical Only mode must stay locked to wide lens even at close focus distance",
            wide.id,
            opticalOnlySelection!!.selectedLens.id
        )
    }

    @Test
    fun focusCoordinateMapperHandlesRotationMirroringAspectCropAndZoomBounds() {
        val fullSensor = Rect(0, 0, 4000, 3000)

        // 1. Center tap in portrait rear 90° camera maps directly to center of sensor
        val centerRect = CameraFocusCoordinateMapper.mapViewTapToSensorRect(
            tapX = 500f,
            tapY = 500f,
            viewWidth = 1000,
            viewHeight = 1000,
            bufferWidth = 1440,
            bufferHeight = 1080,
            sensorOrientation = 90,
            displayRotation = Surface.ROTATION_0,
            isFrontFacing = false,
            isPreviewHorizontallyFlipped = false,
            activeSensorBounds = fullSensor
        )
        assertEquals(2000, centerRect.centerX())
        assertEquals(1500, centerRect.centerY())

        // 2. Top-of-view tap in portrait rear 90° sensor (sensor X runs top->bottom) maps near sensor left
        val topTap = CameraFocusCoordinateMapper.mapViewTapToSensorRect(
            tapX = 500f,
            tapY = 100f,
            viewWidth = 1000,
            viewHeight = 1000,
            bufferWidth = 1440,
            bufferHeight = 1080,
            sensorOrientation = 90,
            displayRotation = Surface.ROTATION_0,
            isFrontFacing = false,
            isPreviewHorizontallyFlipped = false,
            activeSensorBounds = fullSensor
        )
        assertTrue("Top tap in 90° rear sensor must map to lower sensor X (${topTap.centerX()})", topTap.centerX() < 1500)

        // 3. Front camera mirroring flips horizontal tap coordinate cleanly
        val frontLeftMirrored = CameraFocusCoordinateMapper.mapViewTapToSensorRect(
            tapX = 150f,
            tapY = 500f,
            viewWidth = 1000,
            viewHeight = 1000,
            bufferWidth = 1440,
            bufferHeight = 1080,
            sensorOrientation = 270,
            displayRotation = Surface.ROTATION_0,
            isFrontFacing = true,
            isPreviewHorizontallyFlipped = false,
            activeSensorBounds = fullSensor
        )
        val frontLeftUnmirrored = CameraFocusCoordinateMapper.mapViewTapToSensorRect(
            tapX = 150f,
            tapY = 500f,
            viewWidth = 1000,
            viewHeight = 1000,
            bufferWidth = 1440,
            bufferHeight = 1080,
            sensorOrientation = 270,
            displayRotation = Surface.ROTATION_0,
            isFrontFacing = true,
            isPreviewHorizontallyFlipped = true,
            activeSensorBounds = fullSensor
        )
        assertTrue(
            "Mirrored vs unmirrored front tap should map to opposite sides of sensor Y (${frontLeftMirrored.centerY()} vs ${frontLeftUnmirrored.centerY()})",
            (frontLeftMirrored.centerY() > 1500) != (frontLeftUnmirrored.centerY() > 1500)
        )

        // 4. Zoomed SCALER_CROP_REGION strictly bounds returned metering rect
        val zoomedCrop = Rect(1500, 1125, 2500, 1875)
        val cornerTap = CameraFocusCoordinateMapper.mapViewTapToSensorRect(
            tapX = 0f,
            tapY = 0f,
            viewWidth = 1000,
            viewHeight = 1800,
            bufferWidth = 1440,
            bufferHeight = 1080,
            sensorOrientation = 90,
            displayRotation = Surface.ROTATION_0,
            isFrontFacing = false,
            isPreviewHorizontallyFlipped = false,
            activeSensorBounds = zoomedCrop
        )
        assertTrue("Metering rect must stay inside zoomed crop bounds: $cornerTap vs $zoomedCrop", zoomedCrop.contains(cornerTap))
        assertTrue("Metering rect must have non-trivial width/height", cornerTap.width() >= 64 && cornerTap.height() >= 64)
    }

    @Test
    fun shutterFocusPolicyBalancesSharpnessWithLowShutterLag() {
        val afCaps = LensCapabilities(supportsAutofocus = true)
        val fixedFocusCaps = LensCapabilities(supportsAutofocus = false)
        val autoManual = ManualCameraControls()
        val manualFocus = ManualCameraControls(manualFocusNormalized = 0.5f)

        // Already converged AF fires immediately
        assertEquals(
            ShutterAfReadinessDecision.ReadyImmediately,
            ShutterFocusPolicy.evaluateReadiness(afCaps, autoManual, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, 0L)
        )
        assertEquals(
            ShutterAfReadinessDecision.ReadyImmediately,
            ShutterFocusPolicy.evaluateReadiness(afCaps, autoManual, CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED, 0L)
        )
        // Fixed-focus and manual-focus bypass AF wait immediately
        assertEquals(
            ShutterAfReadinessDecision.ReadyImmediately,
            ShutterFocusPolicy.evaluateReadiness(fixedFocusCaps, autoManual, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, 0L)
        )
        assertEquals(
            ShutterAfReadinessDecision.ReadyImmediately,
            ShutterFocusPolicy.evaluateReadiness(afCaps, manualFocus, CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN, 0L)
        )

        // Actively scanning AF waits up to MAX_SHUTTER_AF_WAIT_MS
        val waiting = ShutterFocusPolicy.evaluateReadiness(afCaps, autoManual, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, 120L)
        assertTrue(waiting is ShutterAfReadinessDecision.WaitForConvergence)
        assertEquals(ShutterFocusPolicy.MAX_SHUTTER_AF_WAIT_MS - 120L, (waiting as ShutterAfReadinessDecision.WaitForConvergence).remainingMs)

        // Reaching timeout proceeds immediately so shutter never stalls
        assertEquals(
            ShutterAfReadinessDecision.TimedOutProceed,
            ShutterFocusPolicy.evaluateReadiness(afCaps, autoManual, CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN, ShutterFocusPolicy.MAX_SHUTTER_AF_WAIT_MS)
        )

        // Honest tap-to-focus classification
        assertEquals(TapFocusStatus.LOCKED_SUCCESS, ShutterFocusPolicy.classifyTapFocusResult(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED))
        assertEquals(TapFocusStatus.LOCKED_FAILED, ShutterFocusPolicy.classifyTapFocusResult(CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED))
        assertNull(ShutterFocusPolicy.classifyTapFocusResult(CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN))
    }

    @Test
    fun cameraViewModelTracksEngineStateFiltersStaleFocusTelemetryAndAvoidsLogicalSwitchLock() {
        var nowMs = 1_000L
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = PolaroidImageProcessor(app)
        val photoRepository = PhotoRepository(app, db.photoDao(), processor)
        val settingsRepository = SettingsRepository(app)
        val soundAndHaptics = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
        val vm = CameraViewModel(
            photoRepository = photoRepository,
            settingsRepository = settingsRepository,
            imageProcessor = processor,
            soundAndHaptics = soundAndHaptics,
            clockMs = { nowMs }
        )
        try {
            val profile = buildTripleLogicalProfile()
            vm.onHardwareProfileDiscovered(profile)

            // Logical switch from 1x wide -> 3x tele on same openCameraId should NOT stall isSwitchingLens
            val stop3x = vm.uiState.value.zoomStops.first { it.magnificationLabel.startsWith("3") }
            nowMs += 500L
            vm.selectZoomStop(stop3x)
            assertFalse(
                "Same-logical-device zoom stop switch must not lock UI with isSwitchingLens=true",
                vm.uiState.value.isSwitchingLens
            )
            assertEquals("4", vm.uiState.value.activePhysicalLens?.physicalCameraId)

            // Centralized engine state updates propagate cleanly
            vm.onEngineStateChanged(CameraEngineState.PREVIEW_READY)
            assertEquals(CameraEngineState.PREVIEW_READY, vm.uiState.value.cameraEngineState)

            // Tap-to-focus telemetry accepts newer requestId and ignores stale older requestId
            vm.onTapFocusStatusChanged(TapFocusTelemetry(requestId = 5L, status = TapFocusStatus.FOCUSING))
            assertEquals(TapFocusStatus.FOCUSING, vm.uiState.value.tapFocusTelemetry.status)

            vm.onTapFocusStatusChanged(TapFocusTelemetry(requestId = 4L, status = TapFocusStatus.LOCKED_FAILED))
            assertEquals(
                "Stale telemetry packet with lower requestId must be ignored",
                5L,
                vm.uiState.value.tapFocusTelemetry.requestId
            )

            vm.onTapFocusStatusChanged(TapFocusTelemetry(requestId = 5L, status = TapFocusStatus.LOCKED_SUCCESS))
            assertEquals(TapFocusStatus.LOCKED_SUCCESS, vm.uiState.value.tapFocusTelemetry.status)
        } finally {
            db.close()
        }
    }

    @Test
    fun liveFilterCameraViewStagesTransitionSafelyAndCleansUpOnPauseAndRelease() {
        val view = LiveFilterCameraView(app)
        // Must safely stage transition and color norm even before GL surface creation
        view.beginLensTransition()
        view.updateSensorColorNorm(1.04f, 1.0f, 0.96f)
        view.onPause()
        view.releaseResources()
        assertTrue(true)
    }

    @Test
    fun v133ReleaseVersionAndUpdateMetadataAreCompatibleWithInAppUpdater() {
        assertEquals("1.3.3", BuildConfig.VERSION_NAME)
        assertEquals(7, BuildConfig.VERSION_CODE)
        assertEquals("com.aistudio.snapora.vxkrmp", BuildConfig.APPLICATION_ID)
        assertEquals(UpdateConstants.EXPECTED_APPLICATION_ID, BuildConfig.APPLICATION_ID)

        // Simulated v1.3.3 update.json published on GitHub Releases
        val remoteJson = """
            {
              "versionName": "1.3.3",
              "versionCode": 7,
              "applicationId": "com.aistudio.snapora.vxkrmp",
              "minSdk": 26,
              "apkFileName": "RetroGrade.apk",
              "apkSizeBytes": 18500000,
              "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "signingCertSha256": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
              "publishedAt": "2026-12-30T00:00:00Z"
            }
        """.trimIndent()
        val parsed = UpdateMetadata.fromJsonObject(JSONObject(remoteJson))
        assertNotNull(parsed)
        assertEquals("1.3.3", parsed!!.versionName)
        assertEquals(7L, parsed.versionCode)
        assertEquals("com.aistudio.snapora.vxkrmp", parsed.applicationId)
        assertEquals("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", parsed.signingCertSha256)

        // Existing v1.3.2 (versionCode 6) users detect v1.3.3 (versionCode 7) as newer
        assertTrue(
            VersionComparator.isUpdateAvailable(
                installedVersionName = "1.3.2",
                installedVersionCode = 6L,
                remoteVersionName = parsed.versionName,
                remoteVersionCode = parsed.versionCode,
                isDraft = false,
                isPrerelease = false
            )
        )
    }
}
