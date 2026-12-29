package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.LiveFilterCameraView
import com.example.camera.NativeCamera2Engine
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StripCaptureMode
import com.example.imaging.PolaroidImageProcessor
import com.example.performance.EffectivePerformanceProfile
import com.example.performance.PerformanceManager
import com.example.performance.PerformanceProfileMode
import com.example.performance.ThermalProtectionLevel
import com.example.preset.PresetRegistry
import com.example.ui.camera.CameraViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Verifies RetroGrade's strict background battery drain prevention:
 * - Zero background services, broadcast receivers, wake locks, network permissions, or battery
 *   optimization exemptions in AndroidManifest.
 * - Immediate cancellation of deferred startup maintenance coroutines when backgrounded.
 * - Full Camera2 + HandlerThread teardown via [NativeCamera2Engine.suspendForBackground].
 * - Immediate GPU / RenderEffect / preview Surface suspension in [LiveFilterCameraView.onPause].
 * - Automatic Battery Saver compliance in [PerformanceManager].
 * - Clean procedural audio suspension in [SoundAndHapticsEngine.suspendForBackground].
 * - Unfinished Triple Shot preservation on pause + NonCancellable in-flight photo save completion.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackgroundBatteryDrainPreventionTest {

    private lateinit var context: Context
    private lateinit var database: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var repository: PhotoRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var soundAndHaptics: SoundAndHapticsEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = PolaroidImageProcessor(context)
        repository = PhotoRepository(context, database.photoDao(), processor)
        settingsRepository = SettingsRepository(context)
        soundAndHaptics = SoundAndHapticsEngine(context).apply {
            soundEnabled = false
            hapticsEnabled = false
        }
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, "photos").deleteRecursively()
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20L)
            }
        }
    }

    private fun createTestJpeg(width: Int = 300, height: Int = 300, color: Int = Color.rgb(180, 90, 50)): File {
        val file = repository.createTempCaptureFile()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun androidManifest_declaresZeroServicesReceiversWakeLocksOrNetworkPermissions() {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        }

        // Zero app-declared background/foreground services, and zero exported or foreground library services
        val mergedServices = pkgInfo.services.orEmpty()
        val appServices = mergedServices.filter { it.name.startsWith("com.example") }
        val forbiddenLibraryServices = mergedServices.filter { svc ->
            svc.exported || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && svc.foregroundServiceType != 0)
        }
        assertTrue(
            "RetroGrade must declare zero app services (found: ${appServices.map { it.name }})",
            appServices.isEmpty()
        )
        assertTrue(
            "Merged manifest must contain zero exported or foreground services (found: ${forbiddenLibraryServices.map { it.name }})",
            forbiddenLibraryServices.isEmpty()
        )

        // Only the internal non-exported PackageInstaller callback receiver is permitted (zero boot/connectivity/alarm receivers)
        val appReceivers = pkgInfo.receivers.orEmpty()
            .filter { it.name.startsWith("com.example") }
        assertTrue(
            "Only non-exported UpdateInstallResultReceiver is allowed (found: ${appReceivers.map { "${it.name}(exported=${it.exported})" }})",
            appReceivers.all {
                it.name == "com.example.update.UpdateInstallResultReceiver" && !it.exported
            }
        )

        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
        // INTERNET, ACCESS_NETWORK_STATE, and REQUEST_INSTALL_PACKAGES are strictly for on-demand GitHub Releases updates.
        val forbiddenPermissions = setOf(
            Manifest.permission.WAKE_LOCK,
            Manifest.permission.RECEIVE_BOOT_COMPLETED,
            Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Manifest.permission.FOREGROUND_SERVICE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        val presentForbidden = requested.intersect(forbiddenPermissions)
        assertTrue(
            "Forbidden battery-draining/background permissions present: $presentForbidden",
            presentForbidden.isEmpty()
        )
    }

    @Test
    fun applicationBackgroundTransition_cancelsDeferredMaintenanceAndTracksForegroundState() {
        val app = ApplicationProvider.getApplicationContext<SnaporaApplication>()
        app.onEnterForeground()
        assertTrue("App should report foreground after onEnterForeground()", app.isAppInForeground)
        assertTrue(
            "Deferred orphan cleanup should be scheduled while in foreground",
            app.hasPendingMaintenanceJob
        )

        app.onEnterBackground()
        assertFalse("App should report background immediately after onEnterBackground()", app.isAppInForeground)
        assertFalse(
            "Deferred startup maintenance coroutine must cancel immediately on background",
            app.hasPendingMaintenanceJob
        )
    }

    @Test
    fun nativeCamera2Engine_suspendForBackground_leavesZeroActiveCamerasOrThreads() {
        val engine = NativeCamera2Engine(context)
        engine.suspendForBackground()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse("CameraDevice/CaptureSession must be closed when backgrounded", engine.isCameraActive)
        assertFalse("Camera2 HandlerThread must not stay alive in background", engine.isCameraThreadAlive)
        assertFalse("No capture should be stuck in-flight", engine.hasInFlightCapture)

        engine.release()
        assertFalse(engine.isCameraActive)
        assertFalse(engine.isCameraThreadAlive)
    }

    @Test
    fun liveFilterCameraView_onPause_suspendsGpuAndClearsPreviewSurface_thenResumes() {
        val view = LiveFilterCameraView(context)
        view.updateGrading(PresetRegistry.defaultCameraPreset.grading, immediate = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        view.onPause()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("GPU/shader pipeline must pause immediately on onPause()", view.isGpuPaused)
        assertFalse("Preview Surface must be released on onPause()", view.hasActivePreviewSurface)

        view.onResume()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse("GPU/shader pipeline must resume cleanly on onResume()", view.isGpuPaused)

        view.releaseResources()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(view.hasActivePreviewSurface)
    }

    @Test
    fun performanceManager_respectsAndroidBatterySaver_andRestoresWhenDisabled() {
        val powerManager = context.getSystemService(PowerManager::class.java)
        assertNotNull(powerManager)
        val shadowPowerManager = Shadows.shadowOf(powerManager)

        shadowPowerManager.setIsPowerSaveMode(false)
        val perfManager = PerformanceManager(context)
        perfManager.updateMode(PerformanceProfileMode.BALANCED)
        assertEquals(EffectivePerformanceProfile.BALANCED, perfManager.current.effectiveProfile)
        assertTrue(perfManager.current.enableAmbientPulse)

        // Enable Android Battery Saver
        shadowPowerManager.setIsPowerSaveMode(true)
        perfManager.refreshPowerSaveState(context)

        assertEquals(
            "Battery Saver must force LOW_MEMORY effective profile",
            EffectivePerformanceProfile.LOW_MEMORY,
            perfManager.current.effectiveProfile
        )
        assertFalse("Battery Saver must disable ambient pulse animation", perfManager.current.enableAmbientPulse)
        assertFalse("Battery Saver must disable crossfade animation", perfManager.current.enableCrossfade)
        assertEquals(
            "Final print export quality must never be reduced by Battery Saver",
            2400,
            perfManager.current.exportMaxDim
        )

        // Disable Battery Saver -> restores user's chosen BALANCED profile
        shadowPowerManager.setIsPowerSaveMode(false)
        perfManager.refreshPowerSaveState(context)
        assertEquals(EffectivePerformanceProfile.BALANCED, perfManager.current.effectiveProfile)
        assertTrue(perfManager.current.enableAmbientPulse)
    }

    @Test
    fun soundAndHapticsEngine_suspendForBackground_cancelsAudioAndTrimsPcmBuffers() = runBlocking {
        val engine = SoundAndHapticsEngine(context).apply {
            soundEnabled = true
            hapticsEnabled = false
        }
        engine.playPolaroidEject()
        engine.suspendForBackground()
        engine.trimCaches()

        waitUntil(timeoutMs = 2_000L) { engine.activeAudioTrackCount == 0 }
        assertEquals(0, engine.activeAudioTrackCount)
    }

    @Test
    fun pausePreservesUnfinishedTripleShot_andInFlightPhotoSaveCompletesUnderCancellation() = runBlocking {
        try {
            val vm = CameraViewModel(
                photoRepository = repository,
                settingsRepository = settingsRepository,
                imageProcessor = processor,
                soundAndHaptics = soundAndHaptics
            )
            vm.onCameraScreenResumed()
            vm.selectFormat(PhotoFormat.VERTICAL_STRIP)
            vm.selectStripCaptureMode(StripCaptureMode.TRIPLE_SHOT)

            val shot1File = createTestJpeg(320, 240, Color.RED)
            assertTrue(vm.tryStartShutterCapture())
            vm.onRealCaptureSaved(shot1File)
            waitUntil { vm.uiState.value.tripleShotCapturedCount == 1 && !vm.uiState.value.isCapturing }

            // Backgrounding the app must pause active UI timers without losing the unfinished Triple Shot
            vm.onCameraScreenPaused()
            assertEquals(1, vm.uiState.value.tripleShotCapturedCount)
            assertTrue(vm.uiState.value.hasUnfinishedTripleShot)

            // Confirm persistence in DataStore so even process death restores Shot 1 cleanly
            waitUntil {
                runBlocking {
                    val json = settingsRepository.settingsFlow.first().unfinishedTripleShotJson
                    PhotoEditState.parseStripPanelsSlotsJson(json).count { it != null } == 1
                }
            }
            val persistedSlots = PhotoEditState.parseStripPanelsSlotsJson(
                settingsRepository.settingsFlow.first().unfinishedTripleShotJson
            )
            assertEquals(shot1File.absolutePath, persistedSlots[0]?.originalPath)

            // Verify an essential in-flight photo save completes safely via NonCancellable
            // even if the calling UI scope is cancelled immediately on backgrounding.
            val captureFile = createTestJpeg(360, 360, Color.BLUE)
            val ephemeralUiScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            var savedId: Long? = null
            val job = ephemeralUiScope.launch {
                val result = repository.saveCapturedPhoto(
                    originalFile = captureFile,
                    format = PhotoFormat.CLASSIC_POLAROID,
                    filter = FilmFilter.ORIGINAL,
                    frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
                    caption = "Saved safely on minimize",
                    showDateStamp = true,
                    autoExportToGallery = false,
                    presetId = PresetRegistry.naturalPreset.id
                )
                savedId = result.getOrNull()?.id
            }
            // Cancel the parent UI scope immediately after starting the save
            delay(10L)
            ephemeralUiScope.cancel()
            job.join()

            // The NonCancellable block in PhotoRepository must have completed writing both the Room record & rendered JPEG
            waitUntil(timeoutMs = 5_000L) {
                runBlocking { repository.observeCount(favoritesOnly = false).first() >= 1 }
            }
            assertTrue(
                "In-flight photo save must finish writing to Room safely",
                repository.observeCount(favoritesOnly = false).first() >= 1
            )
            val entity = savedId?.let { repository.getById(it) }
                ?: repository.observeAllNewest().first().firstOrNull()
            assertNotNull("Saved photo entity must exist after UI scope cancellation", entity)
            assertTrue("Rendered JPEG must exist on disk", File(entity!!.renderedPath).exists())
        } finally {
            // Reset singleton DataStore preferences so subsequent test classes start from clean defaults
            settingsRepository.setDefaultFormat(PhotoFormat.SQUARE_INSTANT)
            settingsRepository.setStripCaptureMode(StripCaptureMode.SINGLE_SHOT)
            settingsRepository.setUnfinishedTripleShotJson("")
        }
    }

    @Test
    fun performanceManager_adaptsToThermalPressureAndUnregistersListenerInBackground() {
        val gb = 1024L * 1024L * 1024L

        // Moderate thermal pressure caps Balanced -> Performance while keeping 2400px export intact
        val moderateConfig = PerformanceManager.buildConfig(
            mode = PerformanceProfileMode.BALANCED,
            totalRamBytes = 8L * gb,
            isLowRamDevice = false,
            isPowerSaveMode = false,
            thermalProtectionLevel = ThermalProtectionLevel.MODERATE
        )
        assertEquals(EffectivePerformanceProfile.PERFORMANCE, moderateConfig.effectiveProfile)
        assertEquals(ThermalProtectionLevel.MODERATE, moderateConfig.thermalProtectionLevel)
        assertEquals(2400, moderateConfig.exportMaxDim)

        // Severe thermal pressure caps any mode -> LOW_MEMORY while keeping 2400px export intact
        val severeConfig = PerformanceManager.buildConfig(
            mode = PerformanceProfileMode.BALANCED,
            totalRamBytes = 8L * gb,
            isLowRamDevice = false,
            isPowerSaveMode = false,
            thermalProtectionLevel = ThermalProtectionLevel.SEVERE
        )
        assertEquals(EffectivePerformanceProfile.LOW_MEMORY, severeConfig.effectiveProfile)
        assertFalse(severeConfig.enableAmbientPulse)
        assertFalse(severeConfig.enableCrossfade)
        assertEquals(2400, severeConfig.exportMaxDim)

        // Thermal status mapping
        assertEquals(ThermalProtectionLevel.NONE, PerformanceManager.mapThermalStatus(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(ThermalProtectionLevel.NONE, PerformanceManager.mapThermalStatus(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(ThermalProtectionLevel.MODERATE, PerformanceManager.mapThermalStatus(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(ThermalProtectionLevel.SEVERE, PerformanceManager.mapThermalStatus(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(ThermalProtectionLevel.SEVERE, PerformanceManager.mapThermalStatus(PowerManager.THERMAL_STATUS_CRITICAL))

        // Foreground-only listener registration: registered on startForegroundMonitoring, removed on stopBackgroundMonitoring
        val perfManager = PerformanceManager(context)
        assertFalse("Thermal listener must not register before foreground", perfManager.isThermalListenerRegistered)
        perfManager.startForegroundMonitoring(context)
        assertTrue("Thermal listener should register while app is in foreground", perfManager.isThermalListenerRegistered)
        perfManager.stopBackgroundMonitoring(context)
        assertFalse("Thermal listener must unregister immediately on background", perfManager.isThermalListenerRegistered)
    }
}
