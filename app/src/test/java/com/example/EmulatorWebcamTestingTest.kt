package com.example

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraDeviceDescriptor
import com.example.camera.CameraFacingKind
import com.example.camera.CameraHardwareInspector
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.imaging.PolaroidImageProcessor
import com.example.ui.camera.CameraTimerDuration
import com.example.ui.camera.CameraViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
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

/**
 * Verifies native CameraX/Camera2 emulator webcam discovery, dynamic camera ID selection,
 * graceful fallbacks for unsupported webcam capabilities, permission gating, self-timer,
 * and local debug-only Camera Testing Mode settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EmulatorWebcamTestingTest {

    private lateinit var context: Context
    private lateinit var db: SnaporaDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun emulatorDetection_distinguishesEmulatorFromRealAndroidDevice() {
        val isEmulator = CameraHardwareInspector.isEmulatorBuild(
            fingerprint = "google/sdk_gphone64_x86_64/emu64xa:15/AP31/12345:userdebug/dev-keys",
            model = "sdk_gphone64_x86_64",
            manufacturer = "Google",
            brand = "google",
            device = "emu64xa",
            product = "sdk_gphone64_x86_64",
            hardware = "ranchu"
        )
        val isRealPhone = CameraHardwareInspector.isEmulatorBuild(
            fingerprint = "google/husky/husky:15/AP2A.240905.003/12231197:user/release-keys",
            model = "Pixel 8 Pro",
            manufacturer = "Google",
            brand = "google",
            device = "husky",
            product = "husky",
            hardware = "husky"
        )

        assertTrue(isEmulator)
        assertFalse(isRealPhone)
    }

    @Test
    fun dynamicCameraResolution_handlesExternalAndSingleCameraEmulatorsSafely() {
        val externalWebcam = CameraDeviceDescriptor(
            cameraId = "ext_webcam_42",
            facing = CameraFacingKind.EXTERNAL,
            isExternal = true,
            isEmulatorEnvironment = true,
            hasFlashUnit = false,
            supportsZoom = false,
            supportsExposure = false,
            supportsTapToFocus = false
        )
        val backVirtual = CameraDeviceDescriptor(
            cameraId = "0",
            facing = CameraFacingKind.BACK,
            isExternal = false,
            isEmulatorEnvironment = true,
            hasFlashUnit = false,
            supportsZoom = true,
            minZoomRatio = 1f,
            maxZoomRatio = 4f,
            supportsExposure = true,
            supportsTapToFocus = true
        )
        val frontVirtual = CameraDeviceDescriptor(
            cameraId = "1",
            facing = CameraFacingKind.FRONT,
            isExternal = false,
            isEmulatorEnvironment = true,
            hasFlashUnit = false,
            supportsZoom = false,
            supportsExposure = false,
            supportsTapToFocus = false
        )

        // 1. Single external webcam only: must resolve cleanly even when default requested facing is BACK
        val singleExternal = CameraHardwareInspector.resolveTargetCamera(
            available = listOf(externalWebcam),
            preferredCameraId = null,
            preferredLensFacing = CameraSelector.LENS_FACING_BACK,
            testingModeEnabled = false
        )
        assertEquals("ext_webcam_42", singleExternal?.cameraId)
        assertNull(CameraHardwareInspector.nextCameraInCycle(listOf(externalWebcam), "ext_webcam_42"))

        // 2. Single front-only camera: must resolve cleanly without crashing
        val singleFront = CameraHardwareInspector.resolveTargetCamera(
            available = listOf(frontVirtual),
            preferredCameraId = null,
            preferredLensFacing = CameraSelector.LENS_FACING_BACK,
            testingModeEnabled = false
        )
        assertEquals("1", singleFront?.cameraId)

        // 3. Testing mode with no explicit ID prefers external webcam when available
        val testingDefault = CameraHardwareInspector.resolveTargetCamera(
            available = listOf(backVirtual, frontVirtual, externalWebcam),
            preferredCameraId = null,
            preferredLensFacing = CameraSelector.LENS_FACING_BACK,
            testingModeEnabled = true
        )
        assertEquals("ext_webcam_42", testingDefault?.cameraId)

        // 4. Explicit camera ID selection works and recovers gracefully if disconnected
        val explicitPick = CameraHardwareInspector.resolveTargetCamera(
            available = listOf(backVirtual, frontVirtual),
            preferredCameraId = "1",
            preferredLensFacing = CameraSelector.LENS_FACING_BACK,
            testingModeEnabled = true
        )
        assertEquals("1", explicitPick?.cameraId)

        val disconnectedFallback = CameraHardwareInspector.resolveTargetCamera(
            available = listOf(backVirtual),
            preferredCameraId = "ext_webcam_42",
            preferredLensFacing = CameraSelector.LENS_FACING_BACK,
            testingModeEnabled = true
        )
        assertEquals("0", disconnectedFallback?.cameraId)

        // 5. Cycling across 3 inputs wraps cleanly
        val list3 = listOf(backVirtual, frontVirtual, externalWebcam)
        assertEquals("1", CameraHardwareInspector.nextCameraInCycle(list3, "0")?.cameraId)
        assertEquals("ext_webcam_42", CameraHardwareInspector.nextCameraInCycle(list3, "1")?.cameraId)
        assertEquals("0", CameraHardwareInspector.nextCameraInCycle(list3, "ext_webcam_42")?.cameraId)

        // 6. Empty list returns null and useful error message mentions Webcam0 on debug emulator
        assertNull(CameraHardwareInspector.resolveTargetCamera(emptyList(), null, CameraSelector.LENS_FACING_BACK, true))
        val emuErr = CameraHardwareInspector.buildNoCameraErrorMessage(isEmulator = true, isDebug = true)
        assertTrue(emuErr.contains("Webcam0"))
        val prodErr = CameraHardwareInspector.buildNoCameraErrorMessage(isEmulator = false, isDebug = false)
        assertFalse(prodErr.contains("Webcam0"))
    }

    @Test
    fun permissionGuard_neverEnumeratesCamera2WithoutCameraPermission() {
        // In Robolectric default state CAMERA permission is not granted
        val devices = CameraHardwareInspector.inspectCamera2DevicesIfPermitted(context, isEmulator = true)
        assertTrue("Must not inspect camera hardware before CAMERA permission is granted", devices.isEmpty())
    }

    @Test
    fun cameraViewModel_gracefullyHandlesLimitedWebcamCapabilitiesAndTimer(): Unit = runBlocking {
        val processor = PolaroidImageProcessor(context)
        val repo = PhotoRepository(context, db.photoDao(), processor)
        val settingsRepo = SettingsRepository(context)
        val audio = SoundAndHapticsEngine(context)
        val vm = CameraViewModel(repo, settingsRepo, processor, audio)

        val limitedWebcam = CameraDeviceDescriptor(
            cameraId = "webcam_0",
            facing = CameraFacingKind.EXTERNAL,
            isExternal = true,
            isEmulatorEnvironment = true,
            hasFlashUnit = false,
            supportsZoom = false,
            minZoomRatio = 1f,
            maxZoomRatio = 1f,
            supportsExposure = false,
            supportsTapToFocus = false
        )

        vm.updateDiscoveredCameras(listOf(limitedWebcam), limitedWebcam)
        val state = vm.uiState.value
        assertTrue(state.isUsingEmulatorWebcam)
        assertTrue(state.supportsSelfieMirror)
        assertFalse(state.hasHardwareFlash)
        assertFalse(state.supportsZoom)
        assertFalse(state.supportsTapToFocus)
        assertFalse(state.supportsExposureCompensation)
        assertFalse(state.canSwitchCameras)

        // Flipping with a single webcam must not crash and surfaces an informative banner
        vm.flipCamera()
        assertNotNull(vm.uiState.value.statusBanner)

        // Self-timer cycles cleanly OFF -> 3s -> 10s -> OFF
        assertEquals(CameraTimerDuration.OFF, vm.uiState.value.timerDuration)
        vm.cycleTimerDuration()
        assertEquals(CameraTimerDuration.THREE_SECONDS, vm.uiState.value.timerDuration)
        vm.cycleTimerDuration()
        assertEquals(CameraTimerDuration.TEN_SECONDS, vm.uiState.value.timerDuration)
        vm.cycleTimerDuration()
        assertEquals(CameraTimerDuration.OFF, vm.uiState.value.timerDuration)

        // Settings persistence for testing mode & reset
        settingsRepo.setCameraTestingModeEnabled(true)
        settingsRepo.setSelectedTestCameraId("webcam_0")
        val enabledSettings = settingsRepo.settingsFlow.first()
        assertTrue(enabledSettings.cameraTestingModeEnabled)
        assertEquals("webcam_0", enabledSettings.selectedTestCameraId)

        settingsRepo.setCameraTestingModeEnabled(false)
        val resetSettings = settingsRepo.settingsFlow.first()
        assertFalse(resetSettings.cameraTestingModeEnabled)
        assertNull(resetSettings.selectedTestCameraId)

        processor.trimCaches()
    }
}
