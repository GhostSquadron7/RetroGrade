package com.example

import android.app.Application
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.util.Range
import android.util.Size
import androidx.test.core.app.ApplicationProvider
import com.example.camera.CameraDiagnosticsReportBuilder
import com.example.camera.CameraFacingKind
import com.example.camera.CameraHardwareInspector
import com.example.camera.CameraRoutingMode
import com.example.camera.CameraSessionErrorRecord
import com.example.camera.CameraZoomMode
import com.example.camera.ChipsetFamily
import com.example.camera.DeviceCompatibilityLayer
import com.example.camera.EmulatorDemoLensRegistry
import com.example.camera.LensCapabilities
import com.example.camera.LensDisplayMode
import com.example.camera.LensType
import com.example.camera.LensVerificationStatus
import com.example.camera.OpticalCalibrationMath
import com.example.camera.PhysicalCameraVerifier
import com.example.camera.RawCameraCharacteristicsSnapshot
import com.example.camera.UniversalCameraDiscoveryEngine
import com.example.performance.EffectivePerformanceProfile
import com.example.ui.camera.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Comprehensive JVM & Robolectric verification suite for RetroGrade's Universal Native Hardware
 * Camera & Optical Lens Switching Engine.
 *
 * Tests optical geometry across differing sensor sizes, single/dual/triple/quad/dual-telephoto/
 * variable-optical-zoom/restricted-OEM topologies, real-time physical verification & silent fallback
 * detection, strict hardware-only optical zoom enforcement, and diagnostics report generation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalCameraEngineTest {

    // -------------------------------------------------------------------------
    // 1. Optical Geometry & 35mm Equivalent Calibration (Sensor Size Accuracy)
    // -------------------------------------------------------------------------

    @Test
    fun opticalMagnification_accountsForDifferentSensorSizes_neverRawFocalRatio() {
        // Primary wide: 1/1.3" sensor (~9.8 × 7.3 mm, diag ~12.22mm), focal 6.7mm -> ~23.7mm eq
        val primaryW = 9.8f
        val primaryH = 7.3f
        val primaryF = 6.7f

        // Periscope 5x telephoto: smaller 1/2.5" sensor (~5.7 × 4.28 mm, diag ~7.13mm), focal 19.6mm -> ~119mm eq
        // Note: raw focal ratio is 19.6 / 6.7 = 2.93x (WRONG!), whereas true optical magnification is ~5.0x!
        val teleW = 5.7f
        val teleH = 4.28f
        val teleF = 19.6f

        val primaryEq = OpticalCalibrationMath.compute35mmEquivalentFocalLength(primaryF, primaryW, primaryH)!!
        val teleEq = OpticalCalibrationMath.compute35mmEquivalentFocalLength(teleF, teleW, teleH)!!
        val trueMag = OpticalCalibrationMath.computeOpticalMagnification(
            lensEquivalentFocalMm = teleEq,
            primaryEquivalentFocalMm = primaryEq
        )!!

        assertTrue("Primary eq focal should be ~24mm, got $primaryEq", primaryEq in 22f..26f)
        assertTrue("Telephoto eq focal should be ~119mm, got $teleEq", teleEq in 114f..125f)
        assertEquals(5.0f, OpticalCalibrationMath.snapDisplayMagnification(trueMag), 0.05f)
        assertEquals("5×", OpticalCalibrationMath.formatMagnification(trueMag))
    }

    // -------------------------------------------------------------------------
    // 2. Multi-Brand Hardware Topologies (No Hardcoded Models or Camera IDs)
    // -------------------------------------------------------------------------

    @Test
    fun singleCameraDevice_displaysOnlyOneXNativeLens() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(4.7f),
                sensorW = 6.4f,
                sensorH = 4.8f,
                maxJpeg = Size(4000, 3000)
            ),
            "1" to makeSnapshot(
                id = "1",
                facing = CameraFacingKind.FRONT,
                focalMm = listOf(3.2f),
                sensorW = 4.6f,
                sensorH = 3.45f,
                maxJpeg = Size(3264, 2448)
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0", "1"))
        assertEquals(listOf("1×"), profile.verifiedRearLenses.map { it.magnificationLabel })
        assertEquals(LensType.PRIMARY_WIDE, profile.verifiedRearLenses.first().lensType)
        assertEquals(1, profile.verifiedFrontLenses.size)
    }

    @Test
    fun tripleCameraLogicalFlagship_discoversUltrawidePrimaryAnd3xTelephoto() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                isLogical = true,
                physicalIds = listOf("2", "3", "4"),
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4080, 3072),
                zoomRange = Range(0.5f, 30f)
            ),
            "2" to makeSnapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(2.2f),
                sensorW = 6.4f,
                sensorH = 4.8f,
                maxJpeg = Size(4000, 3000)
            ),
            "3" to makeSnapshot(
                id = "3",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4080, 3072),
                supportsOis = true,
                supportsRaw = true
            ),
            "4" to makeSnapshot(
                id = "4",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(11.4f),
                sensorW = 5.4f,
                sensorH = 4.05f,
                maxJpeg = Size(4000, 3000),
                supportsOis = true
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0"))
        val rear = profile.verifiedRearLenses
        assertEquals(3, rear.size)
        assertEquals(listOf("0.5×", "1×", "3×"), rear.map { it.magnificationLabel })
        assertEquals(LensType.ULTRAWIDE, rear[0].lensType)
        assertEquals(LensType.PRIMARY_WIDE, rear[1].lensType)
        assertEquals(LensType.TELEPHOTO_MEDIUM, rear[2].lensType)
        assertTrue(rear.all { it.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM })
        assertTrue(rear.all { it.verificationStatus == LensVerificationStatus.VERIFIED_HARDWARE_LENS })
    }

    @Test
    fun quadCameraDualTelephotoPeriscope_discoversAllFourOpticalLenses() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                isLogical = true,
                physicalIds = listOf("2", "3", "4", "5"),
                focalMm = listOf(6.7f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000),
                zoomRange = Range(0.6f, 100f)
            ),
            // 0.6x Ultrawide (~14mm eq)
            "2" to makeSnapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(2.4f),
                sensorW = 6.0f,
                sensorH = 4.5f,
                maxJpeg = Size(4000, 3000)
            ),
            // 1x Primary Wide (~24mm eq)
            "3" to makeSnapshot(
                id = "3",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.7f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000),
                supportsOis = true
            ),
            // 3x Short/Medium Telephoto (~71mm eq)
            "4" to makeSnapshot(
                id = "4",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(9.8f),
                sensorW = 4.8f,
                sensorH = 3.6f,
                maxJpeg = Size(4000, 3000),
                supportsOis = true
            ),
            // 5x Periscope Telephoto (~120mm eq + OIS)
            "5" to makeSnapshot(
                id = "5",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(19.7f),
                sensorW = 5.7f,
                sensorH = 4.28f,
                maxJpeg = Size(4000, 3000),
                supportsOis = true
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0"))
        val rear = profile.verifiedRearLenses
        assertEquals(4, rear.size)
        assertEquals(listOf("0.6×", "1×", "3×", "5×"), rear.map { it.magnificationLabel })
        assertEquals(LensType.PERISCOPE_TELEPHOTO, rear[3].lensType)
    }

    @Test
    fun variableOpticalZoomLens_detectedAndEnabledForContinuousOpticalFocalControl() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.7f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000)
            ),
            // Continuous variable optical telephoto (e.g., 85mm–170mm equivalent)
            "2" to makeSnapshot(
                id = "2",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(12.2f, 18.0f, 24.4f),
                sensorW = 4.9f,
                sensorH = 3.68f,
                maxJpeg = Size(4000, 3000),
                supportsOis = true
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0", "2"))
        val varLens = profile.verifiedRearLenses.firstOrNull { it.lensType == LensType.VARIABLE_OPTICAL_ZOOM }
        assertNotNull("Expected variable optical zoom lens to be discovered", varLens)
        assertTrue(varLens!!.isVariableOpticalZoom)
        assertEquals(12.2f, varLens.minOpticalFocalLengthMm, 0.01f)
        assertEquals(24.4f, varLens.maxOpticalFocalLengthMm, 0.01f)
    }

    @Test
    fun restrictedOemSubCamera_excludedFromStrictSelectorButVisibleInDiagnostics() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                isLogical = true,
                physicalIds = listOf("2", "3"),
                focalMm = listOf(5.5f),
                sensorW = 8.0f,
                sensorH = 6.0f,
                maxJpeg = Size(4000, 3000),
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL
            ),
            "2" to makeSnapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(5.5f),
                sensorW = 8.0f,
                sensorH = 6.0f,
                maxJpeg = Size(4000, 3000)
            ),
            // Sub-camera "3" blocked by OEM HAL (no photographic stream + accessError)
            "3" to RawCameraCharacteristicsSnapshot(
                cameraId = "3",
                isInTopLevelIdList = false,
                facing = CameraFacingKind.BACK,
                isLogicalMultiCamera = false,
                physicalCameraIds = emptyList(),
                focalLengthsMm = listOf(16.0f),
                sensorWidthMm = 4.8f,
                sensorHeightMm = 3.6f,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
                sensorOrientation = 90,
                hasPhotographicStreams = false,
                isDepthOnly = false,
                isMonochrome = false,
                supportsActivePhysicalIdResultKey = false,
                capabilities = LensCapabilities(),
                accessError = "OEM HAL restricted third-party access"
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0"))
        // Strict selector must ONLY expose the verified 1x sensor — never simulate the restricted 3x lens!
        assertEquals(1, profile.verifiedRearLenses.size)
        assertEquals("2", profile.verifiedRearLenses.first().physicalCameraId)

        // Diagnostics retains the restricted lens honestly marked as UNSUPPORTED_OR_RESTRICTED
        val restrictedEntry = profile.allLenses.firstOrNull { it.physicalCameraId == "3" }
        assertNotNull(restrictedEntry)
        assertEquals(LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED, restrictedEntry!!.verificationStatus)
        assertFalse(restrictedEntry.isVerifiedForSelector)
    }

    @Test
    fun monochromeAndDedicatedMacroMetadata_classifiedStrictlyFromCapabilities() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(5.4f),
                sensorW = 7.8f,
                sensorH = 5.85f,
                maxJpeg = Size(4000, 3000)
            ),
            // Dedicated 2MP fixed-close-focus macro sensor (25 diopters = 4cm focus distance)
            "2" to makeSnapshot(
                id = "2",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(1.9f),
                sensorW = 2.8f,
                sensorH = 2.1f,
                maxJpeg = Size(1600, 1200),
                minFocusDistanceDiopters = 25f
            ),
            // Dedicated monochrome sensor
            "3" to makeSnapshot(
                id = "3",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(5.4f),
                sensorW = 7.8f,
                sensorH = 5.85f,
                maxJpeg = Size(4000, 3000),
                isMonochrome = true
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0", "2", "3"))
        assertTrue(profile.verifiedRearLenses.any { it.lensType == LensType.MACRO })
        assertTrue(profile.verifiedRearLenses.any { it.lensType == LensType.MONOCHROME })
        // Primary wide must NOT be misclassified as macro
        assertEquals(LensType.PRIMARY_WIDE, profile.primaryRearLens?.lensType)
    }

    // -------------------------------------------------------------------------
    // 3. Real-Time Physical Camera Verification & Silent Fallback Detection
    // -------------------------------------------------------------------------

    @Test
    fun physicalVerifier_confirmsGenuineTelephoto_andDetectsSilentFallbackAndDigitalCrop() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                isLogical = true,
                physicalIds = listOf("2", "4"),
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000)
            ),
            "2" to makeSnapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000)
            ),
            "4" to makeSnapshot(
                id = "4",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(11.4f),
                sensorW = 5.4f,
                sensorH = 4.05f,
                maxJpeg = Size(4000, 3000)
            )
        )
        val teleLens = analyze(snaps, topLevel = listOf("0"))
            .verifiedRearLenses.first { it.physicalCameraId == "4" }
        val fullArray = Rect(0, 0, 4000, 3000)

        // Case A: Genuine telephoto locked with matching physical ID, focal length, and 1.0x crop
        val verified = PhysicalCameraVerifier.evaluateTelemetry(
            requestedLens = teleLens,
            activePhysicalId = "4",
            reportedFocalLengthMm = 11.4f,
            cropRegion = fullArray,
            activeArraySize = fullArray,
            reportedZoomRatio = 1.0f
        )
        assertTrue(verified.isVerifiedActive)
        assertFalse(verified.silentFallbackDetected)
        assertEquals(LensVerificationStatus.VERIFIED_HARDWARE_LENS, verified.status)

        // Case B: Silent low-light fallback — HAL switched active physical sensor back to wide ID "2"
        val fallback = PhysicalCameraVerifier.evaluateTelemetry(
            requestedLens = teleLens,
            activePhysicalId = "2",
            reportedFocalLengthMm = 6.8f,
            cropRegion = fullArray,
            activeArraySize = fullArray,
            reportedZoomRatio = 1.0f
        )
        assertFalse(fallback.isVerifiedActive)
        assertTrue(fallback.silentFallbackDetected)
        assertEquals(LensVerificationStatus.UNVERIFIED_LENS, fallback.status)

        // Case C: Unauthorized 2.0x digital crop on a direct/physical stream
        val cropped = PhysicalCameraVerifier.evaluateTelemetry(
            requestedLens = teleLens,
            activePhysicalId = "4",
            reportedFocalLengthMm = 11.4f,
            cropRegion = Rect(1000, 750, 3000, 2250),
            activeArraySize = fullArray,
            reportedZoomRatio = 2.0f
        )
        assertFalse(cropped.isVerifiedActive)
        assertTrue(cropped.reportedCropRatio > 1.9f)
    }

    // -------------------------------------------------------------------------
    // 4. Strict Hardware-Only ViewModel Enforcement & Shutter Transition Guard
    // -------------------------------------------------------------------------

    @Test
    fun cameraViewModel_strictlyBlocksDigitalPinchZoom_blocksShutterDuringSwitch_andDropsRestrictedLens() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val container = AppContainer(app)
        val vm = CameraViewModel(
            photoRepository = container.photoRepository,
            settingsRepository = container.settingsRepository,
            imageProcessor = container.imageProcessor,
            soundAndHaptics = container.soundAndHaptics,
            performanceManager = container.performanceManager,
            hardwareStateStore = container.cameraHardwareStateStore
        )

        val snaps = mapOf(
            "0" to makeSnapshot("0", facing = CameraFacingKind.BACK, isLogical = true, physicalIds = listOf("2", "3", "4"), focalMm = listOf(6.8f), sensorW = 9.8f, sensorH = 7.35f, maxJpeg = Size(4000, 3000)),
            "2" to makeSnapshot("2", isTopLevel = false, facing = CameraFacingKind.BACK, focalMm = listOf(2.2f), sensorW = 6.4f, sensorH = 4.8f, maxJpeg = Size(4000, 3000)),
            "3" to makeSnapshot("3", isTopLevel = false, facing = CameraFacingKind.BACK, focalMm = listOf(6.8f), sensorW = 9.8f, sensorH = 7.35f, maxJpeg = Size(4000, 3000)),
            "4" to makeSnapshot("4", isTopLevel = false, facing = CameraFacingKind.BACK, focalMm = listOf(11.4f), sensorW = 5.4f, sensorH = 4.05f, maxJpeg = Size(4000, 3000))
        )
        val profile = analyze(snaps, topLevel = listOf("0"))
        vm.onHardwareProfileDiscovered(profile)

        try {
            // Primary 1x lens selected initially
            assertEquals("3", vm.uiState.value.activePhysicalLens?.physicalCameraId)

            // In Optical-Only mode, continuous digital pinch zoom MUST be disabled
            vm.setZoomMode(CameraZoomMode.OPTICAL_ONLY)
            assertFalse(vm.uiState.value.supportsZoom)
            vm.scaleZoomBy(2.5f)
            assertEquals(1f, vm.uiState.value.zoomRatio, 0.001f)

            // Selecting 3x telephoto locks shutter while transitioning
            val tele = vm.uiState.value.visibleOpticalLenses.first { it.physicalCameraId == "4" }
            vm.selectPhysicalLens(tele)
            assertTrue(vm.uiState.value.isSwitchingLens)
            assertFalse("Shutter must be blocked during physical lens transition", vm.tryStartShutterCapture())

            // Once stream is ready, shutter is allowed again
            vm.onLensStreamReady(tele)
            assertFalse(vm.uiState.value.isSwitchingLens)

            // If HAL rejects telephoto physical stream, it is removed from visibleOpticalLenses and falls back to 1x
            vm.onLensFallbackRestricted(tele, "Rejected by HAL")
            assertEquals("3", vm.uiState.value.activePhysicalLens?.physicalCameraId)
            assertFalse(vm.uiState.value.visibleOpticalLenses.any { it.physicalCameraId == "4" })

            // Toggle display mode between magnification (×) and equivalent focal length (mm)
            assertEquals(LensDisplayMode.MAGNIFICATION, vm.uiState.value.lensDisplayMode)
            vm.toggleLensDisplayMode()
            assertEquals(LensDisplayMode.FOCAL_LENGTH_MM, vm.uiState.value.lensDisplayMode)
        } finally {
            vm.setZoomMode(CameraZoomMode.SMART_HYBRID)
            if (vm.uiState.value.lensDisplayMode != LensDisplayMode.MAGNIFICATION) {
                vm.toggleLensDisplayMode()
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. Device Compatibility Layer & Diagnostic Report Builder
    // -------------------------------------------------------------------------

    @Test
    fun compatibilityLayer_detectsAllMajorChipsetFamilies_andSeparatesPreviewFromStillQuality() {
        assertEquals(ChipsetFamily.QUALCOMM_SNAPDRAGON, DeviceCompatibilityLayer.detectChipsetFamily("Qualcomm SM8650"))
        assertEquals(ChipsetFamily.MEDIATEK_DIMENSITY_HELIO, DeviceCompatibilityLayer.detectChipsetFamily("MediaTek Dimensity 9300"))
        assertEquals(ChipsetFamily.SAMSUNG_EXYNOS, DeviceCompatibilityLayer.detectChipsetFamily("Exynos 2400"))
        assertEquals(ChipsetFamily.GOOGLE_TENSOR, DeviceCompatibilityLayer.detectChipsetFamily("Google Tensor G4"))
        assertEquals(ChipsetFamily.UNISOC, DeviceCompatibilityLayer.detectChipsetFamily("UNISOC T616"))

        val sizes = listOf(Size(640, 480), Size(1280, 960), Size(1920, 1440), Size(4080, 3072))
        val lowMemPreview = DeviceCompatibilityLayer.selectOptimalPreviewSize(sizes, EffectivePerformanceProfile.LOW_MEMORY)
        val maxStill = DeviceCompatibilityLayer.selectMaxStillCaptureSize(sizes)

        assertTrue("Low-memory preview should be capped for smooth FPS", lowMemPreview.width <= 1280)
        assertEquals(Size(4080, 3072), maxStill)
    }

    @Test
    fun diagnosticsReportBuilder_includesAllRequiredFieldsAndVerificationStatuses() {
        val snaps = mapOf(
            "0" to makeSnapshot("0", facing = CameraFacingKind.BACK, focalMm = listOf(6.8f), sensorW = 9.8f, sensorH = 7.35f, maxJpeg = Size(4080, 3072), supportsOis = true, supportsRaw = true)
        )
        val profile = analyze(snaps, topLevel = listOf("0"))
        val report = CameraDiagnosticsReportBuilder.buildTextReport(
            profile = profile,
            selectedLens = profile.primaryRearLens,
            sessionErrors = listOf(
                CameraSessionErrorRecord(
                    timestampMs = 1_700_000_000_000L,
                    cameraId = "4",
                    lensSummary = "3× Telephoto",
                    message = "CaptureSession.onConfigureFailed for physical ID 4"
                )
            )
        )

        assertTrue(report.contains("RETROGRADE — CAMERA HARDWARE DIAGNOSTIC REPORT"))
        assertTrue(report.contains("Device Environment: Physical Android Smartphone"))
        assertTrue(report.contains("Camera2 Hardware Level:"))
        assertTrue(report.contains("Accessible Top-Level Camera IDs: 0"))
        assertTrue(report.contains("Detected Physical Camera IDs: 0"))
        assertTrue(report.contains("Verified Rear Optical Zoom Ratios: 1×"))
        assertTrue(report.contains("Verification Status: Verified Hardware Lens"))
        assertTrue(report.contains("RAW (DNG) Support: Yes"))
        assertTrue(report.contains("Optical Stabilization (OIS): Yes"))
        assertTrue(report.contains("--- EXCLUDED / IGNORED CAMERAS"))
        assertTrue(report.contains("--- CAMERA SESSION CONFIGURATION ERRORS (1) ---"))
        assertTrue(report.contains("CaptureSession.onConfigureFailed for physical ID 4"))
    }

    // -------------------------------------------------------------------------
    // 6. Physical Camera Discovery Fixes & Emulator Preview Mode Safety
    // -------------------------------------------------------------------------

    @Test
    fun emulatorDetection_recognizesCuttlefishCloudAndAvdEmulators_withoutFalsePositivesOnPhones() {
        // Google AI Studio / Cuttlefish cloud emulator signatures
        assertTrue(
            CameraHardwareInspector.isEmulatorBuild(
                fingerprint = "google/aosp_cf_x86_64_phone/vsoc_x86_64:15/AP3A/12345:userdebug/test-keys",
                model = "Cuttlefish x86_64 phone",
                manufacturer = "Google",
                brand = "google",
                device = "vsoc_x86_64",
                product = "aosp_cf_x86_64_phone",
                hardware = "cutf_cvm",
                board = "cutf"
            )
        )
        // Standard Android Studio AVD (Ranchu)
        assertTrue(
            CameraHardwareInspector.isEmulatorBuild(
                fingerprint = "google/sdk_gphone64_arm64/emu64a:15/AE3A/123:userdebug/dev-keys",
                model = "sdk_gphone64_arm64",
                manufacturer = "Google",
                brand = "google",
                device = "emu64a",
                product = "sdk_gphone64_arm64",
                hardware = "ranchu",
                board = "goldfish_arm64"
            )
        )
        // Physical Android flagship smartphones must NEVER be classified as emulators
        assertFalse(
            CameraHardwareInspector.isEmulatorBuild(
                fingerprint = "samsung/e3qxxx/e3q:15/UP1A/S928B:user/release-keys",
                model = "SM-S928B",
                manufacturer = "samsung",
                brand = "samsung",
                device = "e3q",
                product = "e3qxxx",
                hardware = "qcom",
                board = "pineapple"
            )
        )
        assertFalse(
            CameraHardwareInspector.isEmulatorBuild(
                fingerprint = "google/komodo/komodo:15/AP3A/123:user/release-keys",
                model = "Pixel 9 Pro XL",
                manufacturer = "Google",
                brand = "google",
                device = "komodo",
                product = "komodo",
                hardware = "komodo",
                board = "komodo"
            )
        )
        assertFalse(
            CameraHardwareInspector.isEmulatorBuild(
                fingerprint = "Xiaomi/aurora_global/aurora:15/UKQ1/123:user/release-keys",
                model = "24030PN60G",
                manufacturer = "Xiaomi",
                brand = "Xiaomi",
                device = "aurora",
                product = "aurora_global",
                hardware = "qcom",
                board = "pineapple"
            )
        )
    }

    @Test
    fun nonZeroPrimaryCameraId_discoveredWithoutAssumingIdZeroIsPrimary() {
        // Camera "0" is Ultrawide, Camera "2" is Primary Wide, Camera "5" is 3x Telephoto
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(2.2f),
                sensorW = 6.4f,
                sensorH = 4.8f,
                maxJpeg = Size(4000, 3000)
            ),
            "2" to makeSnapshot(
                id = "2",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4080, 3072),
                supportsOis = true
            ),
            "5" to makeSnapshot(
                id = "5",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(11.4f),
                sensorW = 5.4f,
                sensorH = 4.05f,
                maxJpeg = Size(4000, 3000),
                supportsOis = true
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0", "2", "5"))
        assertEquals("2", profile.primaryRearLens?.physicalCameraId)
        assertEquals(listOf("0.5×", "1×", "3×"), profile.verifiedRearLenses.map { it.magnificationLabel })
    }

    @Test
    fun auxiliarySubCameras_withParentHostedJpegAndNoStaticActivePhysicalKey_areNotExcluded() {
        // Common OEM behavior (Samsung/Pixel/OnePlus/Xiaomi): physical sub-cameras are absent
        // from top-level getCameraIdList(), expose PRIVATE/YUV preview streams while delegating
        // JPEG to the logical parent, and omit activePhysicalId from static availableCaptureResultKeys.
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                isLogical = true,
                physicalIds = listOf("2", "3", "4"),
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000),
                zoomRange = Range(0.5f, 30f),
                supportsActivePhysicalIdKey = false
            ),
            "2" to makeSnapshot(
                id = "2",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(2.2f),
                sensorW = 6.4f,
                sensorH = 4.8f,
                maxJpeg = Size(0, 0),
                hasPhotographicStreams = false,
                hasAnyImageStream = true,
                supportsActivePhysicalIdKey = false
            ),
            "3" to makeSnapshot(
                id = "3",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.8f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(0, 0),
                hasPhotographicStreams = false,
                hasAnyImageStream = true,
                supportsActivePhysicalIdKey = false
            ),
            "4" to makeSnapshot(
                id = "4",
                isTopLevel = false,
                facing = CameraFacingKind.BACK,
                focalMm = listOf(11.4f),
                sensorW = 5.4f,
                sensorH = 4.05f,
                maxJpeg = Size(0, 0),
                hasPhotographicStreams = false,
                hasAnyImageStream = true,
                supportsActivePhysicalIdKey = false
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0"))
        assertEquals(3, profile.verifiedRearLenses.size)
        assertEquals(listOf("0.5×", "1×", "3×"), profile.verifiedRearLenses.map { it.magnificationLabel })
        assertEquals(listOf("0"), profile.logicalCameraIds)
        assertEquals(listOf("2", "3", "4"), profile.detectedPhysicalCameraIds)
    }

    @Test
    fun missingFocalLength_neverHardcodes36mmOrSyntheticFallback() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = emptyList(),
                sensorW = 6.4f,
                sensorH = 4.8f,
                maxJpeg = Size(4000, 3000)
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0"))
        val primary = profile.verifiedRearLenses.first()
        assertEquals(0f, primary.primaryFocalLengthMm, 0.001f)
        assertNull("Missing HAL focal length must never invent 36mm or any fake equivalent", primary.equivalentFocalLengthMm)
    }

    @Test
    fun dualFrontCameras_calibratedRelativeToPrimaryFrontSensor() {
        val snaps = mapOf(
            "0" to makeSnapshot(
                id = "0",
                facing = CameraFacingKind.BACK,
                focalMm = listOf(6.7f),
                sensorW = 9.8f,
                sensorH = 7.35f,
                maxJpeg = Size(4000, 3000)
            ),
            // Primary front camera (~26mm eq)
            "1" to makeSnapshot(
                id = "1",
                facing = CameraFacingKind.FRONT,
                focalMm = listOf(3.8f),
                sensorW = 5.0f,
                sensorH = 3.75f,
                maxJpeg = Size(3264, 2448)
            ),
            // Ultrawide front group selfie camera (~18mm eq -> ~0.7x relative to primary front)
            "6" to makeSnapshot(
                id = "6",
                facing = CameraFacingKind.FRONT,
                focalMm = listOf(2.6f),
                sensorW = 5.0f,
                sensorH = 3.75f,
                maxJpeg = Size(3264, 2448)
            )
        )

        val profile = analyze(snaps, topLevel = listOf("0", "1", "6"))
        assertEquals(2, profile.verifiedFrontLenses.size)
        assertEquals(listOf("0.7×", "1×"), profile.verifiedFrontLenses.map { it.magnificationLabel })
        assertEquals(LensType.FRONT, profile.verifiedFrontLenses[0].lensType)
        assertEquals("6", profile.verifiedFrontLenses[0].physicalCameraId)
        assertEquals("1", profile.verifiedFrontLenses[1].physicalCameraId)
    }

    @Test
    fun emulatorPreviewDemoMode_enabledOnlyInDebugEmulator_neverContaminatesRealHardware() {
        // Policy gate checks
        assertTrue(EmulatorDemoLensRegistry.isDemoModeAllowed(isDebugBuild = true, isEmulator = true, settingEnabled = true))
        assertFalse(EmulatorDemoLensRegistry.isDemoModeAllowed(isDebugBuild = true, isEmulator = true, settingEnabled = false))
        assertFalse("Physical smartphones must NEVER enable simulated lenses", EmulatorDemoLensRegistry.isDemoModeAllowed(isDebugBuild = true, isEmulator = false, settingEnabled = true))
        assertFalse("Release builds must NEVER enable simulated lenses", EmulatorDemoLensRegistry.isDemoModeAllowed(isDebugBuild = false, isEmulator = true, settingEnabled = true))

        // Verify all 6 requested demo presets are defined (0.5x, 1x, 2x, 3x, 6x, 8x)
        assertEquals(
            listOf("0.5×", "1×", "2×", "3×", "6×", "8×"),
            EmulatorDemoLensRegistry.demoLenses.map { it.magnificationLabel }
        )

        val app = ApplicationProvider.getApplicationContext<Application>()
        val container = AppContainer(app)
        val vm = CameraViewModel(
            photoRepository = container.photoRepository,
            settingsRepository = container.settingsRepository,
            imageProcessor = container.imageProcessor,
            soundAndHaptics = container.soundAndHaptics,
            performanceManager = container.performanceManager,
            hardwareStateStore = container.cameraHardwareStateStore
        )

        // 1. Physical smartphone profile: demo mode must remain OFF
        val phoneProfile = analyze(
            mapOf("0" to makeSnapshot("0", facing = CameraFacingKind.BACK, focalMm = listOf(6.8f), sensorW = 9.8f, sensorH = 7.35f, maxJpeg = Size(4000, 3000))),
            topLevel = listOf("0"),
            isEmulator = false
        )
        vm.onHardwareProfileDiscovered(phoneProfile)
        assertFalse(vm.uiState.value.isEmulatorLensDemoActive)

        // 2. Emulator profile in debug build: demo mode is active, and selecting simulated 6x / 8x
        //    ONLY updates UI demo selection without ever altering activePhysicalLens!
        val emuProfile = analyze(
            mapOf("0" to makeSnapshot("0", facing = CameraFacingKind.BACK, focalMm = listOf(5.0f), sensorW = 4.8f, sensorH = 3.6f, maxJpeg = Size(1280, 720))),
            topLevel = listOf("0"),
            isEmulator = true
        )
        vm.onHardwareProfileDiscovered(emuProfile)
        assertTrue(vm.uiState.value.isEmulatorLensDemoActive)

        val realActiveBefore = vm.uiState.value.activePhysicalLens
        val demo6x = EmulatorDemoLensRegistry.demoLenses.first { it.magnificationLabel == "6×" }
        vm.selectEmulatorDemoLens(demo6x)
        assertEquals(demo6x.id, vm.uiState.value.selectedEmulatorDemoLens.id)

        val demo8x = EmulatorDemoLensRegistry.demoLenses.first { it.magnificationLabel == "8×" }
        vm.selectEmulatorDemoLens(demo8x)
        assertEquals(demo8x.id, vm.uiState.value.selectedEmulatorDemoLens.id)
        assertEquals(
            "Simulated emulator lens selection must NEVER modify real activePhysicalLens or EXIF lens source",
            realActiveBefore,
            vm.uiState.value.activePhysicalLens
        )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun analyze(
        snaps: Map<String, RawCameraCharacteristicsSnapshot>,
        topLevel: List<String>,
        isEmulator: Boolean = false
    ) = UniversalCameraDiscoveryEngine.analyzeSnapshots(
        snapshots = snaps,
        topLevelCameraIds = topLevel,
        manufacturer = "TestOEM",
        brand = "TestBrand",
        model = "Flagship",
        deviceName = "test_device",
        androidVersionRelease = "15",
        sdkInt = 35,
        socName = "Qualcomm SM8650",
        chipsetFamily = ChipsetFamily.QUALCOMM_SNAPDRAGON,
        isEmulator = isEmulator
    )

    private fun makeSnapshot(
        id: String,
        isTopLevel: Boolean = true,
        facing: CameraFacingKind,
        isLogical: Boolean = false,
        physicalIds: List<String> = emptyList(),
        focalMm: List<Float>,
        sensorW: Float,
        sensorH: Float,
        maxJpeg: Size,
        hardwareLevel: Int = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3,
        supportsOis: Boolean = false,
        supportsRaw: Boolean = false,
        isMonochrome: Boolean = false,
        minFocusDistanceDiopters: Float = 10f,
        zoomRange: Range<Float>? = null,
        hasPhotographicStreams: Boolean = true,
        hasAnyImageStream: Boolean = hasPhotographicStreams,
        supportsActivePhysicalIdKey: Boolean = true
    ): RawCameraCharacteristicsSnapshot {
        return RawCameraCharacteristicsSnapshot(
            cameraId = id,
            isInTopLevelIdList = isTopLevel,
            facing = facing,
            isLogicalMultiCamera = isLogical,
            physicalCameraIds = physicalIds,
            focalLengthsMm = focalMm,
            sensorWidthMm = sensorW,
            sensorHeightMm = sensorH,
            hardwareLevel = hardwareLevel,
            sensorOrientation = 90,
            hasPhotographicStreams = hasPhotographicStreams,
            isDepthOnly = false,
            isMonochrome = isMonochrome,
            supportsActivePhysicalIdResultKey = supportsActivePhysicalIdKey,
            capabilities = LensCapabilities(
                maxJpegSize = maxJpeg,
                supportsRawDng = supportsRaw,
                maxRawSize = if (supportsRaw) maxJpeg else null,
                supportsOis = supportsOis,
                supportsAutofocus = true,
                supportsManualFocus = minFocusDistanceDiopters > 0f,
                minFocusDistanceDiopters = minFocusDistanceDiopters,
                supportsExposureCompensation = true,
                aeCompensationRange = Range(-12, 12),
                aeCompensationStepEv = 0.25f,
                hasFlashUnit = facing == CameraFacingKind.BACK,
                supportsTapToFocus = true,
                supportsLogicalZoomRatio = zoomRange != null,
                logicalZoomRatioRange = zoomRange
            ),
            hasAnyImageStream = hasAnyImageStream
        )
    }
}
