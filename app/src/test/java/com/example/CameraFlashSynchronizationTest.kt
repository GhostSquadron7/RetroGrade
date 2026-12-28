package com.example

import android.app.Application
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureResult
import android.util.Range
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.camera.CameraFacingKind
import com.example.camera.CameraFlashMode
import com.example.camera.CameraFlashSyncController
import com.example.camera.CameraHardwareStateStore
import com.example.camera.CameraRoutingMode
import com.example.camera.Flash3ATelemetry
import com.example.camera.FlashCaptureState
import com.example.camera.FlashExecutionStrategy
import com.example.camera.FlashRequestOverrides
import com.example.camera.FlashSyncDirective
import com.example.camera.LensCapabilities
import com.example.camera.LensType
import com.example.camera.LensVerificationStatus
import com.example.camera.ManualCameraControls
import com.example.camera.PhysicalCameraLens
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.imaging.PolaroidImageProcessor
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CameraFlashSynchronizationTest {

    private fun rearLedCapabilities(
        supportsAeLock: Boolean = true,
        supportsAwbLock: Boolean = true,
        supportsStrength: Boolean = true,
        maxStrength: Int = 10,
        defaultStrength: Int = 10
    ) = LensCapabilities(
        hasFlashUnit = true,
        supportedAeModes = listOf(
            CameraMetadata.CONTROL_AE_MODE_ON,
            CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH,
            CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
        ),
        supportsAutofocus = true,
        supportsAeLock = supportsAeLock,
        supportsAwbLock = supportsAwbLock,
        supportsAlwaysFlashAeMode = true,
        supportsAutoFlashAeMode = true,
        supportsManualSensor = true,
        isoRange = Range(50, 6400),
        exposureTimeRangeNs = Range(100_000L, 1_000_000_000L),
        flashMaxStrengthLevel = maxStrength,
        flashDefaultStrengthLevel = defaultStrength,
        supportsCaptureFlashStrengthControl = supportsStrength
    )

    private fun frontScreenFlashCapabilities(supportsExternalFlashAe: Boolean = true) = LensCapabilities(
        hasFlashUnit = false,
        supportedAeModes = buildList {
            add(CameraMetadata.CONTROL_AE_MODE_ON)
            if (supportsExternalFlashAe) add(CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH)
        },
        supportsAutofocus = false,
        supportsAeLock = true,
        supportsAwbLock = true,
        supportsExternalFlashAeMode = supportsExternalFlashAe
    )

    @Test
    fun flashOff_capturesImmediatelyWithoutActivatingIllumination() {
        var nowMs = 1_000L
        val controller = CameraFlashSyncController(clockMs = { nowMs })

        val directive = controller.beginCapture(
            flashMode = CameraFlashMode.OFF,
            capabilities = rearLedCapabilities(),
            manualControls = ManualCameraControls(),
            latestPreviewTelemetry = Flash3ATelemetry(iso = 3200, exposureTimeNs = 66_000_000L)
        )

        assertTrue(directive is FlashSyncDirective.SubmitStillCapture)
        val still = directive as FlashSyncDirective.SubmitStillCapture
        assertEquals(CameraMetadata.CONTROL_AE_MODE_ON, still.overrides.aeMode)
        assertEquals(CameraMetadata.FLASH_MODE_OFF, still.overrides.flashMode)
        assertFalse(controller.isContinuousIlluminationActive)
        assertEquals(FlashCaptureState.CAPTURING, controller.state)

        nowMs += 40L
        val release = controller.onSensorCaptureCompleted(
            token = still.token,
            resultTelemetry = Flash3ATelemetry(iso = 3200, exposureTimeNs = 66_000_000L)
        )
        assertTrue(release is FlashSyncDirective.None)
        controller.onImageProcessingFinished(still.token)
        assertEquals(FlashCaptureState.IDLE, controller.state)
        assertNull(controller.latestDiagnostics.flashActivatedElapsedMs)
    }

    @Test
    fun flashOn_darkRoom_waitsForTorchIgnitionAndReal3AConvergenceThenReleasesImmediatelyOnCaptureComplete() {
        var nowMs = 5_000L
        val controller = CameraFlashSyncController(clockMs = { nowMs })
        val caps = rearLedCapabilities(maxStrength = 10, defaultStrength = 10)

        // Start from pitch-dark room where AE was previously converged at ISO 3200 & 1/15s
        val darkPreview = Flash3ATelemetry(
            aeState = CaptureResult.CONTROL_AE_STATE_CONVERGED,
            awbState = CaptureResult.CONTROL_AWB_STATE_CONVERGED,
            afState = CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
            flashState = CaptureResult.FLASH_STATE_READY,
            iso = 3200,
            exposureTimeNs = 66_000_000L,
            activePhysicalCameraId = "0"
        )

        val d1 = controller.beginCapture(
            flashMode = CameraFlashMode.ON,
            capabilities = caps,
            manualControls = ManualCameraControls(),
            latestPreviewTelemetry = darkPreview
        )
        assertTrue(d1 is FlashSyncDirective.ApplyIlluminationPreview)
        val initDir = d1 as FlashSyncDirective.ApplyIlluminationPreview
        assertEquals(FlashCaptureState.FLASH_INITIALIZING, controller.state)
        assertEquals(CameraMetadata.CONTROL_AE_MODE_ON, initDir.overrides.aeMode)
        assertEquals(CameraMetadata.FLASH_MODE_TORCH, initDir.overrides.flashMode)
        assertEquals(7, initDir.overrides.flashStrengthLevel) // Calibrated ~70% of max=10
        assertFalse(initDir.enableScreenFlash)
        assertTrue(controller.isContinuousIlluminationActive)

        // Duplicate shutter press during metering must be rejected
        assertNull(
            controller.beginCapture(
                flashMode = CameraFlashMode.ON,
                capabilities = caps,
                manualControls = ManualCameraControls(),
                latestPreviewTelemetry = darkPreview
            )
        )

        // Frame 1: stale dark frame before torch fires
        nowMs += 33L
        assertEquals(
            FlashSyncDirective.None,
            controller.onPreviewFrameTelemetry(initDir.token, darkPreview)
        )

        // Frame 2: torch confirms FLASH_STATE_FIRED -> must trigger AE precapture + AF
        nowMs += 33L
        val d2 = controller.onPreviewFrameTelemetry(
            initDir.token,
            darkPreview.copy(flashState = CaptureResult.FLASH_STATE_FIRED)
        )
        assertTrue(d2 is FlashSyncDirective.TriggerPrecaptureMetering)
        val precaptureDir = d2 as FlashSyncDirective.TriggerPrecaptureMetering
        assertTrue(precaptureDir.triggerAf)
        assertEquals(FlashCaptureState.FLASH_METERING, controller.state)
        controller.onPrecaptureTriggerSubmitted(initDir.token)
        assertEquals(FlashCaptureState.WAITING_FOR_CAMERA_READY, controller.state)

        // Frames 3..5: ISP re-meters under torch light — ISO drops 3200 -> 1600 -> 600 -> 250, AE/AWB searching
        nowMs += 40L
        assertEquals(
            FlashSyncDirective.None,
            controller.onPreviewFrameTelemetry(
                initDir.token,
                Flash3ATelemetry(
                    aeState = CaptureResult.CONTROL_AE_STATE_SEARCHING,
                    awbState = CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    afState = CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN,
                    flashState = CaptureResult.FLASH_STATE_FIRED,
                    iso = 1600,
                    exposureTimeNs = 33_000_000L
                )
            )
        )
        nowMs += 40L
        assertEquals(
            FlashSyncDirective.None,
            controller.onPreviewFrameTelemetry(
                initDir.token,
                Flash3ATelemetry(
                    aeState = CaptureResult.CONTROL_AE_STATE_PRECAPTURE,
                    awbState = CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    afState = CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN,
                    flashState = CaptureResult.FLASH_STATE_FIRED,
                    iso = 600,
                    exposureTimeNs = 20_000_000L
                )
            )
        )
        nowMs += 40L
        // Even if AE converges on frame 3, minimum flush frames (4) and settle window (180ms) must pass
        assertEquals(
            FlashSyncDirective.None,
            controller.onPreviewFrameTelemetry(
                initDir.token,
                Flash3ATelemetry(
                    aeState = CaptureResult.CONTROL_AE_STATE_CONVERGED,
                    awbState = CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                    afState = CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                    flashState = CaptureResult.FLASH_STATE_FIRED,
                    iso = 250,
                    exposureTimeNs = 16_000_000L
                )
            )
        )

        // Frame 6 (4th metering frame, >= 180ms since torch lit): 3A converged -> SubmitStillCapture!
        nowMs += 60L
        val d3 = controller.onPreviewFrameTelemetry(
            initDir.token,
            Flash3ATelemetry(
                aeState = CaptureResult.CONTROL_AE_STATE_CONVERGED,
                awbState = CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                afState = CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                flashState = CaptureResult.FLASH_STATE_FIRED,
                iso = 250,
                exposureTimeNs = 16_000_000L,
                activePhysicalCameraId = "0"
            )
        )
        assertTrue("Expected SubmitStillCapture once 3A converged, got $d3", d3 is FlashSyncDirective.SubmitStillCapture)
        val captureDir = d3 as FlashSyncDirective.SubmitStillCapture
        assertEquals(FlashCaptureState.CAPTURING, controller.state)
        assertEquals(CameraMetadata.CONTROL_AE_MODE_ON, captureDir.overrides.aeMode)
        assertEquals(CameraMetadata.FLASH_MODE_TORCH, captureDir.overrides.flashMode)
        assertTrue(captureDir.overrides.aeLock)
        assertTrue(captureDir.overrides.awbLock)
        assertTrue(captureDir.lock3ABeforeStill)
        assertTrue("Torch must still be illuminated during sensor capture", controller.isContinuousIlluminationActive)

        // Sensor completes capture -> MUST immediately release flash BEFORE slow disk I/O
        nowMs += 45L
        val releaseDir = controller.onSensorCaptureCompleted(
            token = initDir.token,
            resultTelemetry = Flash3ATelemetry(
                aeState = CaptureResult.CONTROL_AE_STATE_LOCKED,
                awbState = CaptureResult.CONTROL_AWB_STATE_LOCKED,
                flashState = CaptureResult.FLASH_STATE_FIRED,
                iso = 250,
                exposureTimeNs = 16_000_000L,
                activePhysicalCameraId = "0",
                sensorTimestampNs = 987_654_321L
            )
        )
        assertTrue(releaseDir is FlashSyncDirective.ReleaseFlashAndRestorePreview)
        assertFalse("Flash must be OFF immediately on sensor completion", controller.isContinuousIlluminationActive)
        assertEquals(FlashCaptureState.IMAGE_PROCESSING, controller.state)

        // Simulate slow post-processing (350ms) — flash duration must NOT include post-processing time!
        nowMs += 350L
        controller.onImageProcessingFinished(initDir.token)
        assertEquals(FlashCaptureState.IDLE, controller.state)

        val diag = controller.latestDiagnostics
        assertEquals(3200, diag.initialIso)
        assertEquals(250, diag.meteredIso)
        assertEquals(250, diag.capturedIso)
        assertEquals(350L, diag.imageProcessingDurationMs)
        assertNotNull(diag.totalFlashIlluminationMs)
        assertTrue("Flash stayed on during metering+exposure (~291ms) and shut off immediately", diag.totalFlashIlluminationMs!! in 200L..450L)
        assertTrue(diag.stateHistory.any { it.startsWith("FLASH_RELEASED@") })
    }

    @Test
    fun autoFlash_skipsFlashInBrightSceneAndEngagesSynchronizedFlashInLowLight() {
        val caps = rearLedCapabilities()

        // Bright daylight scene
        val brightStrategy = CameraFlashSyncController.selectStrategy(
            flashMode = CameraFlashMode.AUTO,
            capabilities = caps,
            manualControls = ManualCameraControls(),
            latestPreviewTelemetry = Flash3ATelemetry(
                aeState = CaptureResult.CONTROL_AE_STATE_CONVERGED,
                iso = 100,
                exposureTimeNs = 2_000_000L
            )
        )
        assertEquals(FlashExecutionStrategy.NO_FLASH, brightStrategy)

        // Dark indoor scene where HAL reports FLASH_REQUIRED
        val darkStrategy = CameraFlashSyncController.selectStrategy(
            flashMode = CameraFlashMode.AUTO,
            capabilities = caps,
            manualControls = ManualCameraControls(),
            latestPreviewTelemetry = Flash3ATelemetry(
                aeState = CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED,
                iso = 2400,
                exposureTimeNs = 50_000_000L
            )
        )
        assertEquals(FlashExecutionStrategy.CONTINUOUS_TORCH_METERING, darkStrategy)
    }

    @Test
    fun frontCameraWithoutLed_usesExternalFlashAeAndReleasesScreenFlashOnSensorCompletion() {
        var nowMs = 2_000L
        val controller = CameraFlashSyncController(clockMs = { nowMs })
        val frontCaps = frontScreenFlashCapabilities(supportsExternalFlashAe = true)

        val d1 = controller.beginCapture(
            flashMode = CameraFlashMode.ON,
            capabilities = frontCaps,
            manualControls = ManualCameraControls(),
            latestPreviewTelemetry = Flash3ATelemetry(iso = 1800, exposureTimeNs = 40_000_000L)
        )
        assertTrue(d1 is FlashSyncDirective.ApplyIlluminationPreview)
        val init = d1 as FlashSyncDirective.ApplyIlluminationPreview
        assertTrue(init.enableScreenFlash)
        assertTrue(controller.isScreenFlashActive)
        assertEquals(CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH, init.overrides.aeMode)
        assertEquals(CameraMetadata.FLASH_MODE_OFF, init.overrides.flashMode)

        // Allow screen brightness ramp (>= 160ms & >= 2 frames)
        nowMs += 90L
        assertEquals(FlashSyncDirective.None, controller.onPreviewFrameTelemetry(init.token, Flash3ATelemetry()))
        nowMs += 90L
        val d2 = controller.onPreviewFrameTelemetry(init.token, Flash3ATelemetry())
        assertTrue(d2 is FlashSyncDirective.TriggerPrecaptureMetering)
        controller.onPrecaptureTriggerSubmitted(init.token)

        // Converge AE + AWB under screen light
        repeat(3) {
            nowMs += 50L
            controller.onPreviewFrameTelemetry(
                init.token,
                Flash3ATelemetry(
                    aeState = CaptureResult.CONTROL_AE_STATE_SEARCHING,
                    awbState = CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    iso = 500
                )
            )
        }
        nowMs += 50L
        val d3 = controller.onPreviewFrameTelemetry(
            init.token,
            Flash3ATelemetry(
                aeState = CaptureResult.CONTROL_AE_STATE_CONVERGED,
                awbState = CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                iso = 320
            )
        )
        assertTrue(d3 is FlashSyncDirective.SubmitStillCapture)
        val release = controller.onSensorCaptureCompleted(init.token, Flash3ATelemetry(iso = 320))
        assertTrue(release is FlashSyncDirective.ReleaseFlashAndRestorePreview)
        assertTrue((release as FlashSyncDirective.ReleaseFlashAndRestorePreview).disableScreenFlash)
        assertFalse(controller.isScreenFlashActive)
    }

    @Test
    fun proManualExposure_neverSilentlyOverridesManualSettingsAndFlagsHighOverexposureRisk() {
        val caps = rearLedCapabilities()
        val highRiskManual = ManualCameraControls(
            manualIso = 1600,
            manualExposureTimeNs = 50_000_000L // 1/20s
        )
        val safeManual = ManualCameraControls(
            manualIso = 200,
            manualExposureTimeNs = 8_000_000L // 1/125s
        )

        val risk = CameraFlashSyncController.assessManualFlashRisk(CameraFlashMode.ON, highRiskManual, caps)
        assertTrue(risk.isHighOverexposureRisk)
        assertNotNull(risk.advisoryMessage)

        val noRisk = CameraFlashSyncController.assessManualFlashRisk(CameraFlashMode.ON, safeManual, caps)
        assertFalse(noRisk.isHighOverexposureRisk)
        assertNull(noRisk.advisoryMessage)

        var nowMs = 1_000L
        val controller = CameraFlashSyncController(clockMs = { nowMs })
        val d1 = controller.beginCapture(
            flashMode = CameraFlashMode.ON,
            capabilities = caps,
            manualControls = safeManual,
            latestPreviewTelemetry = Flash3ATelemetry()
        ) as FlashSyncDirective.ApplyIlluminationPreview
        assertEquals(FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST, controller.activeStrategy)
        assertEquals(CameraMetadata.CONTROL_AE_MODE_OFF, d1.overrides.aeMode)
        assertEquals(CameraMetadata.FLASH_MODE_TORCH, d1.overrides.flashMode)
        assertTrue(d1.overrides.isManualExposure)

        nowMs += 180L
        val d2 = controller.onPreviewFrameTelemetry(
            d1.token,
            Flash3ATelemetry(flashState = CaptureResult.FLASH_STATE_FIRED)
        )
        assertTrue(d2 is FlashSyncDirective.SubmitStillCapture)
        assertEquals(CameraMetadata.CONTROL_AE_MODE_OFF, (d2 as FlashSyncDirective.SubmitStillCapture).overrides.aeMode)
    }

    @Test
    fun incompatibleAeAndTorchCombination_isStrictlyRejectedByInvariant() {
        var threw = false
        try {
            FlashRequestOverrides(
                aeMode = CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                flashMode = CameraMetadata.FLASH_MODE_TORCH
            )
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("FLASH_MODE_TORCH must never combine with CONTROL_AE_MODE_ON_ALWAYS_FLASH", threw)
    }

    @Test
    fun legacyNull3ADevice_andEmergencyWatchdog_neverHangOrLeaveFlashStuckOn() {
        var nowMs = 10_000L
        val controller = CameraFlashSyncController(clockMs = { nowMs })
        val legacyCaps = LensCapabilities(hasFlashUnit = true, supportsAutofocus = false)

        val d1 = controller.beginCapture(
            flashMode = CameraFlashMode.ON,
            capabilities = legacyCaps,
            manualControls = ManualCameraControls(),
            latestPreviewTelemetry = Flash3ATelemetry()
        ) as FlashSyncDirective.ApplyIlluminationPreview

        // Advance past ignition timeout without FLASH_STATE metadata
        nowMs += 250L
        val d2 = controller.evaluateTimeout(d1.token)
        assertTrue(d2 is FlashSyncDirective.TriggerPrecaptureMetering)
        controller.onPrecaptureTriggerSubmitted(d1.token)

        // Feed 6 null-3A frames over 450ms -> must converge safely without hanging
        var submitted: FlashSyncDirective? = null
        repeat(6) {
            nowMs += 80L
            val res = controller.onPreviewFrameTelemetry(d1.token, Flash3ATelemetry())
            if (res is FlashSyncDirective.SubmitStillCapture) submitted = res
        }
        assertTrue("LEGACY null-3A device must converge gracefully", submitted is FlashSyncDirective.SubmitStillCapture)

        // Simulate hung HAL that never delivers onCaptureCompleted -> emergency watchdog fires
        nowMs += CameraFlashSyncController.EMERGENCY_FLASH_MAX_DURATION_MS + 100L
        val abort = controller.evaluateTimeout(d1.token)
        assertTrue("Watchdog must abort stuck flash capture", abort is FlashSyncDirective.AbortCapture)
        assertFalse(controller.isContinuousIlluminationActive)
        assertEquals(FlashCaptureState.IDLE, controller.state)
    }

    @Test
    fun tripleShotIndependentCaptures_turnFlashOffBetweenShotsAndRecalculateExposureEachTime() {
        var nowMs = 1_000L
        val controller = CameraFlashSyncController(clockMs = { nowMs })
        val caps = rearLedCapabilities()

        repeat(3) { shotIndex ->
            assertEquals(FlashCaptureState.IDLE, controller.state)
            assertFalse(controller.isContinuousIlluminationActive)

            val init = controller.beginCapture(
                flashMode = CameraFlashMode.ON,
                capabilities = caps,
                manualControls = ManualCameraControls(),
                latestPreviewTelemetry = Flash3ATelemetry(iso = 2000 + shotIndex * 200)
            ) as FlashSyncDirective.ApplyIlluminationPreview

            nowMs += 50L
            controller.onPreviewFrameTelemetry(init.token, Flash3ATelemetry(flashState = CaptureResult.FLASH_STATE_FIRED))
            controller.onPrecaptureTriggerSubmitted(init.token)

            nowMs += 1_250L
            val still = controller.evaluateTimeout(init.token) as FlashSyncDirective.SubmitStillCapture
            assertEquals(FlashCaptureState.CAPTURING, controller.state)

            nowMs += 30L
            val rel = controller.onSensorCaptureCompleted(still.token, Flash3ATelemetry(iso = 300))
            assertTrue(rel is FlashSyncDirective.ReleaseFlashAndRestorePreview)
            assertFalse("Flash must turn OFF immediately after shot #${shotIndex + 1}", controller.isContinuousIlluminationActive)

            nowMs += 100L
            controller.onImageProcessingFinished(still.token)
            assertEquals(FlashCaptureState.IDLE, controller.state)
        }
    }

    @Test
    fun cameraViewModel_cyclesFlashModesAndPreservesFlashEnabledCompatibility() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val processor = PolaroidImageProcessor(app)
            val soundAndHaptics = SoundAndHapticsEngine(app).apply {
                soundEnabled = false
                hapticsEnabled = false
            }
            val stateStore = CameraHardwareStateStore()
            val vm = CameraViewModel(
                photoRepository = PhotoRepository(app, db.photoDao(), processor),
                settingsRepository = SettingsRepository(app),
                imageProcessor = processor,
                soundAndHaptics = soundAndHaptics,
                hardwareStateStore = stateStore
            )

            assertEquals(CameraFlashMode.OFF, vm.uiState.value.flashMode)
            assertFalse(vm.uiState.value.flashEnabled)

            vm.toggleFlash()
            assertEquals(CameraFlashMode.ON, vm.uiState.value.flashMode)
            assertTrue(vm.uiState.value.flashEnabled)

            vm.toggleFlash()
            assertEquals(CameraFlashMode.AUTO, vm.uiState.value.flashMode)
            assertTrue(vm.uiState.value.flashEnabled)

            vm.toggleFlash()
            assertEquals(CameraFlashMode.OFF, vm.uiState.value.flashMode)
            assertFalse(vm.uiState.value.flashEnabled)

            // Verify diagnostics forwarding
            val controller = CameraFlashSyncController()
            val d = controller.beginCapture(
                flashMode = CameraFlashMode.OFF,
                capabilities = rearLedCapabilities(),
                manualControls = ManualCameraControls(),
                latestPreviewTelemetry = Flash3ATelemetry()
            ) as FlashSyncDirective.SubmitStillCapture
            controller.onSensorCaptureCompleted(d.token, Flash3ATelemetry(iso = 120))
            controller.onImageProcessingFinished(d.token)
            vm.onFlashDiagnosticsUpdated(controller.latestDiagnostics)
            assertEquals(120, stateStore.lastFlashDiagnostics.value?.capturedIso)
        } finally {
            db.close()
        }
    }
}
