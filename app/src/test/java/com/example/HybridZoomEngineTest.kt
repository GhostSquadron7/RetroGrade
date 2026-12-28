package com.example

import android.app.Application
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.test.core.app.ApplicationProvider
import com.example.camera.ActiveZoomKind
import com.example.camera.CameraDiagnosticsReportBuilder
import com.example.camera.CameraFacingKind
import com.example.camera.CameraZoomMode
import com.example.camera.ChipsetFamily
import com.example.camera.DeviceHardwareProfile
import com.example.camera.HybridZoomEngine
import com.example.camera.LensCapabilities
import com.example.camera.LensVerificationStatus
import com.example.camera.PhysicalCameraVerifier
import com.example.camera.RawCameraCharacteristicsSnapshot
import com.example.camera.SceneTelemetrySnapshot
import com.example.camera.UniversalCameraDiscoveryEngine
import com.example.camera.ZoomControlPlan
import com.example.data.model.PhotoFormat
import com.example.data.model.StripCaptureMode
import com.example.ui.camera.CameraViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HybridZoomEngineTest {

    private fun snapshot(
        id: String,
        facing: CameraFacingKind,
        focalMm: Float,
        sensorW: Float,
        sensorH: Float,
        maxJpeg: Size = Size(4000, 3000),
        activeArray: Rect = Rect(0, 0, maxJpeg.width, maxJpeg.height),
        isLogical: Boolean = false,
        physicalIds: List<String> = emptyList(),
        isTopLevel: Boolean = true,
        zoomRange: Range<Float>? = null,
        maxDigitalZoom: Float = 8f,
        aperture: Float = 1.8f,
        ois: Boolean = false,
        eis: Boolean = true,
        minFocusDiopters: Float = 10f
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
            maxJpegSize = maxJpeg,
            activeArrayWidth = activeArray.width(),
            activeArrayHeight = activeArray.height(),
            maxAperture = aperture,
            supportsOis = ois,
            supportsVideoStabilization = eis,
            supportsAutofocus = true,
            minFocusDistanceDiopters = minFocusDiopters,
            hasFlashUnit = facing == CameraFacingKind.BACK,
            supportsRawDng = true,
            supportsManualSensor = true,
            supportsLogicalZoomRatio = zoomRange != null,
            logicalZoomRatioRange = zoomRange,
            maxDigitalZoom = maxDigitalZoom
        )
    )

    private fun buildQuadRearDualFrontProfile(): DeviceHardwareProfile {
        val snaps = mapOf(
            "0" to snapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = 6.8f,
                sensorW = 9.8f,
                sensorH = 7.35f,
                isLogical = true,
                physicalIds = listOf("2", "3", "4", "5"),
                zoomRange = Range(0.6f, 50f),
                maxDigitalZoom = 10f,
                ois = true
            ),
            // 0.6x Ultrawide (~14mm eq)
            "2" to snapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 2.6f,
                sensorW = 6.4f,
                sensorH = 4.8f,
                zoomRange = Range(1f, 4f),
                maxDigitalZoom = 4f,
                aperture = 2.2f,
                ois = false,
                minFocusDiopters = 20f
            ),
            // 1x Primary Wide (~24mm eq), large sensor + OIS
            "3" to snapshot(
                id = "3",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 6.8f,
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4080, 3072),
                zoomRange = Range(1f, 10f),
                maxDigitalZoom = 10f,
                aperture = 1.6f,
                ois = true,
                minFocusDiopters = 10f
            ),
            // 3x Telephoto (~72mm eq), OIS, min focus ~0.4m (2.5D)
            "4" to snapshot(
                id = "4",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 11.4f,
                sensorW = 5.4f,
                sensorH = 4.05f,
                zoomRange = Range(1f, 10f),
                maxDigitalZoom = 10f,
                aperture = 2.4f,
                ois = true,
                minFocusDiopters = 2.5f
            ),
            // 5x Periscope (~120mm eq), OIS, min focus ~0.8m (1.25D)
            "5" to snapshot(
                id = "5",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = 18.8f,
                sensorW = 5.4f,
                sensorH = 4.05f,
                zoomRange = Range(1f, 10f),
                maxDigitalZoom = 10f,
                aperture = 3.0f,
                ois = true,
                minFocusDiopters = 1.25f
            ),
            // Front logical camera with 0.8x wide selfie + 1x standard selfie
            "1" to snapshot(
                id = "1",
                facing = CameraFacingKind.FRONT,
                focalMm = 4.2f,
                sensorW = 5.6f,
                sensorH = 4.2f,
                isLogical = true,
                physicalIds = listOf("6", "7"),
                zoomRange = Range(0.8f, 4f),
                maxDigitalZoom = 4f,
                aperture = 2.0f
            ),
            "6" to snapshot(
                id = "6",
                isTopLevel = false,
                facing = CameraFacingKind.FRONT,
                focalMm = 3.3f,
                sensorW = 5.6f,
                sensorH = 4.2f,
                zoomRange = Range(1f, 4f),
                maxDigitalZoom = 4f,
                aperture = 2.2f
            ),
            "7" to snapshot(
                id = "7",
                isTopLevel = false,
                facing = CameraFacingKind.FRONT,
                focalMm = 4.2f,
                sensorW = 5.6f,
                sensorH = 4.2f,
                zoomRange = Range(1f, 4f),
                maxDigitalZoom = 4f,
                aperture = 2.0f
            )
        )
        return UniversalCameraDiscoveryEngine.analyzeSnapshots(
            snapshots = snaps,
            topLevelCameraIds = listOf("0", "1"),
            manufacturer = "TestOEM",
            brand = "TestBrand",
            model = "Flagship Pro",
            deviceName = "flagship",
            androidVersionRelease = "15",
            sdkInt = 35,
            socName = "Qualcomm SM8650",
            chipsetFamily = ChipsetFamily.QUALCOMM_SNAPDRAGON,
            isEmulator = false
        )
    }

    @Test
    fun hybridZoomEngine_selectsOptimalOpticalSensorFirst_andComputesExactSensorRelativeDigitalZoom() {
        val profile = buildQuadRearDualFrontProfile()

        val range = HybridZoomEngine.computeZoomRange(
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID
        )
        assertTrue("Min zoom should include ultrawide (~0.6x)", range.minZoom < 0.7f)
        assertTrue("Max zoom should support hybrid telephoto reach (>= 30x)", range.maxZoom >= 30f)
        assertTrue(range.supportsContinuousZoom)

        // 1x -> Primary wide, pure OPTICAL
        val at1x = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 1.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = null,
            currentZoom = 1f
        )!!
        assertEquals("3", at1x.selectedLens.physicalCameraId)
        assertEquals(ActiveZoomKind.OPTICAL, at1x.activeZoomKind)
        assertEquals(1.0f, at1x.sensorRelativeZoom, 0.05f)

        // 2x -> Primary wide cropped 2.0x (DIGITAL on primary wide, since 3x tele hasn't been reached)
        val at2x = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 2.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = at1x.selectedLens,
            currentZoom = 1f
        )!!
        assertEquals("3", at2x.selectedLens.physicalCameraId)
        assertEquals(2.0f, at2x.sensorRelativeZoom, 0.12f)

        // 3x -> Switches optically to 3x telephoto
        val at3x = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 3.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = at2x.selectedLens,
            currentZoom = 2f
        )!!
        assertEquals("4", at3x.selectedLens.physicalCameraId)
        assertEquals(ActiveZoomKind.OPTICAL, at3x.activeZoomKind)

        // 4x -> Uses 3x telephoto + ~1.33x digital crop (HYBRID)
        val at4x = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 4.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = at3x.selectedLens,
            currentZoom = 3f
        )!!
        assertEquals("4", at4x.selectedLens.physicalCameraId)
        assertEquals(ActiveZoomKind.HYBRID, at4x.activeZoomKind)
        assertTrue("4x on 3x tele should need < 1.5x sensor crop", at4x.sensorRelativeZoom in 1.2f..1.5f)

        // 10x -> Uses 5x periscope + ~2.0x digital crop (HYBRID)
        val at10x = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 10.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = at4x.selectedLens,
            currentZoom = 4f
        )!!
        assertEquals("5", at10x.selectedLens.physicalCameraId)
        assertEquals(ActiveZoomKind.HYBRID, at10x.activeZoomKind)
        assertTrue("10x on 5x periscope should be ~2x sensor zoom", at10x.sensorRelativeZoom in 1.8f..2.3f)
    }

    @Test
    fun hybridZoomEngine_enforcesHysteresis_lowLightFallback_andCloseFocusFallback() {
        val profile = buildQuadRearDualFrontProfile()
        val rearLenses = profile.verifiedLensesForFacing(CameraFacingKind.BACK)
        val tele3x = rearLenses.first { it.physicalCameraId == "4" }

        // Hysteresis: currently on 3x tele and user nudges slightly below 3x -> stay on tele without thrashing
        val hysteresisDecision = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = tele3x.opticalMagnification * 0.95f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = tele3x,
            currentZoom = tele3x.opticalMagnification
        )!!
        assertEquals("Hysteresis band should prevent oscillation near lens boundary", "4", hysteresisDecision.selectedLens.physicalCameraId)

        // Low-light fallback: ISO 3200 at 3.2x -> falls back to brighter primary 1x sensor instead of dim f/2.4 tele
        val lowLightDecision = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 3.2f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = null,
            currentZoom = 1f,
            sceneTelemetry = SceneTelemetrySnapshot(iso = 3200, exposureTimeNs = 40_000_000L)
        )!!
        assertEquals("Low-light scene should fall back to brighter 1x primary wide", "3", lowLightDecision.selectedLens.physicalCameraId)
        assertTrue(lowLightDecision.selectionReason.contains("low-light", ignoreCase = true))

        // Close-focus fallback: subject at 6.0 diopters (~16cm) when 5x periscope only focuses to 1.25D (~80cm)
        val closeFocusDecision = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 5.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = null,
            currentZoom = 1f,
            sceneTelemetry = SceneTelemetrySnapshot(iso = 200, focusDistanceDiopters = 6.0f)
        )!!
        assertEquals("Close subject should fall back to closer-focusing 1x sensor", "3", closeFocusDecision.selectedLens.physicalCameraId)
        assertTrue(closeFocusDecision.selectionReason.contains("close-focus", ignoreCase = true))
    }

    @Test
    fun hybridZoomEngine_handlesFrontCameraIndependentlyWithoutLeakingRearStops() {
        val profile = buildQuadRearDualFrontProfile()

        val frontRange = HybridZoomEngine.computeZoomRange(
            profile = profile,
            facing = CameraFacingKind.FRONT,
            zoomMode = CameraZoomMode.SMART_HYBRID
        )
        assertTrue("Front range should start at wide front lens (<= 0.85x)", frontRange.minZoom <= 0.85f)
        assertTrue("Front range should allow front digital zoom (<= 4.5x)", frontRange.maxZoom in 3.5f..4.5f)

        val frontStops = HybridZoomEngine.buildZoomStops(
            profile = profile,
            facing = CameraFacingKind.FRONT,
            zoomMode = CameraZoomMode.SMART_HYBRID
        )
        assertTrue("Front stops must not include rear 5x/10x tele stops", frontStops.none { it.magnification >= 5f })
        assertTrue("Front stops should include 1x optical and 2x digital/hybrid", frontStops.any { it.magnification in 0.95f..1.05f } && frontStops.any { it.magnification in 1.9f..2.1f })

        // Single-lens front camera with 4x digital zoom still supports smooth digital zoom
        val singleFrontProfile = UniversalCameraDiscoveryEngine.analyzeSnapshots(
            snapshots = mapOf(
                "0" to snapshot("0", CameraFacingKind.BACK, 6.8f, 9.8f, 7.35f, maxDigitalZoom = 8f),
                "1" to snapshot("1", CameraFacingKind.FRONT, 3.8f, 5.1f, 3.8f, maxDigitalZoom = 4f)
            ),
            topLevelCameraIds = listOf("0", "1"),
            manufacturer = "TestOEM",
            brand = "TestBrand",
            model = "Midrange Phone",
            deviceName = "midrange",
            androidVersionRelease = "15",
            sdkInt = 35,
            socName = "MediaTek Dimensity",
            chipsetFamily = ChipsetFamily.MEDIATEK_DIMENSITY_HELIO,
            isEmulator = false
        )
        val singleFrontDecision = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 2.0f,
            profile = singleFrontProfile,
            facing = CameraFacingKind.FRONT,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = null,
            currentZoom = 1f
        )!!
        assertEquals("1", singleFrontDecision.selectedLens.physicalCameraId)
        assertEquals(ActiveZoomKind.DIGITAL, singleFrontDecision.activeZoomKind)
        assertEquals(2.0f, singleFrontDecision.effectiveOverallZoom, 0.05f)
    }

    @Test
    fun zoomControlPlan_strictlyPreventsDoubleZooming_andCropRegionRespectsSensorBounds() {
        val profile = buildQuadRearDualFrontProfile()
        val wideLens = profile.verifiedLensesForFacing(CameraFacingKind.BACK).first { it.physicalCameraId == "3" }
        val activeArray = Rect(0, 0, 4080, 3072)

        // API 30+ with zoom range -> CONTROL_ZOOM_RATIO only (never stacked with SCALER_CROP_REGION)
        val planApi30 = HybridZoomEngine.buildZoomControlPlan(
            lens = wideLens,
            requestedOverallZoom = 2.5f,
            sensorRelativeZoom = 2.5f,
            useLogicalMultiCameraZoom = false,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            activeArraySize = activeArray,
            sdkInt = Build.VERSION_CODES.R
        )
        assertTrue(planApi30 is ZoomControlPlan.ControlZoomRatio)
        assertEquals(2.5f, (planApi30 as ZoomControlPlan.ControlZoomRatio).ratio, 0.01f)

        // API 28 (pre-R) -> SCALER_CROP_REGION only
        val planApi28 = HybridZoomEngine.buildZoomControlPlan(
            lens = wideLens,
            requestedOverallZoom = 2.0f,
            sensorRelativeZoom = 2.0f,
            useLogicalMultiCameraZoom = false,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            activeArraySize = activeArray,
            sdkInt = Build.VERSION_CODES.P
        )
        assertTrue(planApi28 is ZoomControlPlan.ScalerCropRegion)
        val crop = (planApi28 as ZoomControlPlan.ScalerCropRegion).cropRect
        assertEquals(activeArray.width() / 2, crop.width())
        assertEquals(activeArray.height() / 2, crop.height())
        assertTrue("Crop width must be even", crop.width() % 2 == 0)
        assertTrue("Crop height must be even", crop.height() % 2 == 0)
        assertTrue("Crop rect must stay strictly inside activeArray", activeArray.contains(crop))

        // Optical Only mode on direct physical lens -> 1.0x unzoomed / 1.0x ControlZoomRatio (never digitally magnified)
        val planOpticalOnly = HybridZoomEngine.buildZoomControlPlan(
            lens = wideLens,
            requestedOverallZoom = 2.5f,
            sensorRelativeZoom = 2.5f,
            useLogicalMultiCameraZoom = false,
            zoomMode = CameraZoomMode.OPTICAL_ONLY,
            activeArraySize = activeArray,
            sdkInt = Build.VERSION_CODES.P
        )
        assertTrue(planOpticalOnly is ZoomControlPlan.NativeUnzoomed)
    }

    @Test
    fun physicalCameraVerifier_andDiagnosticsReport_reportTransparentZoomState() {
        val profile = buildQuadRearDualFrontProfile()
        val teleLens = profile.verifiedLensesForFacing(CameraFacingKind.BACK).first { it.physicalCameraId == "4" }
        val activeArray = Rect(0, 0, 4000, 3000)

        // Smart Hybrid 2.0x sensor zoom on 3x tele (= 6x total) -> verified HYBRID, never labeled pure optical
        val hybridTelemetry = PhysicalCameraVerifier.evaluateTelemetry(
            requestedLens = teleLens,
            activePhysicalId = "4",
            reportedFocalLengthMm = 11.4f,
            cropRegion = Rect(1000, 750, 3000, 2250),
            activeArraySize = activeArray,
            reportedZoomRatio = 2.0f,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            requestedOverallZoom = 6.0f,
            sensorRelativeZoom = 2.0f,
            useLogicalZoom = false
        )
        assertTrue(hybridTelemetry.isVerifiedActive)
        assertEquals(ActiveZoomKind.HYBRID, hybridTelemetry.activeZoomKind)
        assertEquals(LensVerificationStatus.VERIFIED_HARDWARE_LENS, hybridTelemetry.status)

        val decision = HybridZoomEngine.selectSensorAndZoom(
            requestedZoom = 6.0f,
            profile = profile,
            facing = CameraFacingKind.BACK,
            zoomMode = CameraZoomMode.SMART_HYBRID,
            currentLens = null,
            currentZoom = 1f
        )
        assertNotNull(decision)
        val report = CameraDiagnosticsReportBuilder.buildTextReport(
            profile = profile,
            selectedLens = decision!!.selectedLens,
            verificationState = hybridTelemetry,
            zoomMode = CameraZoomMode.SMART_HYBRID
        )
        assertTrue(report.contains("Active Zoom Mode Setting: Smart Hybrid Zoom"))
        assertTrue(report.contains("Rear Supported Hybrid Zoom Range (Public Camera2):"))
        assertTrue(report.contains("Front Supported Hybrid Zoom Range (Public Camera2):"))
        assertTrue(report.contains("Zoom Status: Optical + Digital Hybrid [HYBRID]"))
        assertTrue(report.contains("Sensor Digital Zoom Limit (Hardware):"))
    }

    @Test
    fun cameraViewModel_supportsHybridPinchZoom_facingReset_modePersistence_andTripleShotIndependentZoom() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(app, com.example.data.local.SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val processor = com.example.imaging.PolaroidImageProcessor(app)
        val photoRepository = com.example.data.local.PhotoRepository(app, db.photoDao(), processor)
        val settingsRepository = com.example.data.local.SettingsRepository(app)
        val soundAndHaptics = com.example.audio.SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
        val hardwareStateStore = com.example.camera.CameraHardwareStateStore()
        val vm = CameraViewModel(
            photoRepository = photoRepository,
            settingsRepository = settingsRepository,
            imageProcessor = processor,
            soundAndHaptics = soundAndHaptics,
            hardwareStateStore = hardwareStateStore
        )

        val profile = buildQuadRearDualFrontProfile()
        vm.onHardwareProfileDiscovered(profile)

        try {
            // Default Smart Hybrid Zoom enables smooth pinch zoom
            assertEquals(CameraZoomMode.SMART_HYBRID, vm.uiState.value.zoomMode)
            assertTrue(vm.uiState.value.supportsZoom)

            vm.setZoomRatio(4.0f)
            assertEquals(4.0f, vm.uiState.value.zoomRatio, 0.15f)
            assertEquals("4", vm.uiState.value.activePhysicalLens?.physicalCameraId)
            assertEquals(ActiveZoomKind.HYBRID, vm.uiState.value.activeZoomKind)

            // Switching to Optical-Only snaps back to optical stop and disables digital pinch
            vm.setZoomMode(CameraZoomMode.OPTICAL_ONLY)
            kotlinx.coroutines.withTimeout(3_000L) {
                while (settingsRepository.settingsFlow.first().zoomMode != CameraZoomMode.OPTICAL_ONLY) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(20L)
                }
            }
            assertEquals(CameraZoomMode.OPTICAL_ONLY, settingsRepository.settingsFlow.first().zoomMode)
            assertFalse(vm.uiState.value.supportsZoom)
            assertEquals(ActiveZoomKind.OPTICAL, vm.uiState.value.activeZoomKind)

            // Back to Smart Hybrid Zoom and verify Triple Shot keeps zoom independent per shot
            vm.setZoomMode(CameraZoomMode.SMART_HYBRID)
            vm.selectFormat(PhotoFormat.VERTICAL_STRIP)
            vm.selectStripCaptureMode(StripCaptureMode.TRIPLE_SHOT)

            vm.setZoomRatio(1.0f)
            assertEquals(1.0f, vm.uiState.value.zoomRatio, 0.05f)
            val lensShot1 = vm.uiState.value.activePhysicalLens?.physicalCameraId
            vm.setZoomRatio(6.0f)
            val lensShot2 = vm.uiState.value.activePhysicalLens?.physicalCameraId
            assertNotEquals("Triple Shot should allow independent lens/zoom between shots", lensShot1, lensShot2)

            // Flipping to front camera resets zoom independently to front primary 1x
            vm.flipCamera()
            assertTrue(vm.uiState.value.isFrontCamera)
            assertEquals(1.0f, vm.uiState.value.zoomRatio, 0.15f)
            assertTrue("Front zoom range must not inherit rear 50x ceiling", vm.uiState.value.maxZoomRatio <= 5f)
        } finally {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            settingsRepository.setZoomMode(CameraZoomMode.SMART_HYBRID)
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
            settingsRepository.setStripCaptureMode(StripCaptureMode.SINGLE_SHOT)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            db.close()
        }
    }
}
