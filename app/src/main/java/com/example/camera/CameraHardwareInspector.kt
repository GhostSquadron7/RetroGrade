package com.example.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat

enum class CameraFacingKind(val label: String) {
    BACK("Back"),
    FRONT("Front"),
    EXTERNAL("External Webcam"),
    UNKNOWN("Camera")
}

@Immutable
data class CameraDeviceDescriptor(
    val cameraId: String,
    val facing: CameraFacingKind,
    val isExternal: Boolean,
    val isEmulatorEnvironment: Boolean,
    val hasFlashUnit: Boolean,
    val supportsZoom: Boolean,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 1f,
    val supportsExposure: Boolean,
    val supportsTapToFocus: Boolean,
    val hardwareLevelLabel: String = "Standard"
) {
    val isEmulatorWebcam: Boolean
        get() = isExternal || isEmulatorEnvironment

    val supportsSelfieMirror: Boolean
        get() = facing == CameraFacingKind.FRONT || isExternal || isEmulatorEnvironment

    val displayLabel: String
        get() {
            val base = when {
                isExternal -> "External Webcam"
                isEmulatorEnvironment -> "${facing.label} (Emulator Webcam)"
                else -> "${facing.label} Camera"
            }
            return "$base • ID $cameraId"
        }

    val capabilitiesSummary: String
        get() {
            val caps = buildList {
                if (supportsZoom) add("Zoom")
                if (supportsExposure) add("EV")
                if (supportsTapToFocus) add("AF/AE")
                if (hasFlashUnit) add("LED Flash") else add("Screen Flash")
            }
            return caps.joinToString(" • ")
        }
}

/**
 * Dynamic CameraX + Camera2 discovery utility supporting physical Android cameras,
 * Android Emulator virtual/laptop-webcam passthrough cameras, and external USB webcams.
 * Never hardcodes camera IDs and never accesses camera hardware before CAMERA permission is granted.
 */
object CameraHardwareInspector {

    fun isRunningOnEmulator(): Boolean = isEmulatorBuild(
        fingerprint = Build.FINGERPRINT,
        model = Build.MODEL,
        manufacturer = Build.MANUFACTURER,
        brand = Build.BRAND,
        device = Build.DEVICE,
        product = Build.PRODUCT,
        hardware = Build.HARDWARE,
        board = Build.BOARD
    )

    internal fun isEmulatorBuild(
        fingerprint: String,
        model: String,
        manufacturer: String,
        brand: String,
        device: String,
        product: String,
        hardware: String,
        board: String = ""
    ): Boolean {
        val fp = fingerprint.lowercase()
        val mdl = model.lowercase()
        val mfg = manufacturer.lowercase()
        val br = brand.lowercase()
        val dev = device.lowercase()
        val prod = product.lowercase()
        val hw = hardware.lowercase()
        val brd = board.lowercase()

        return fp.startsWith("generic") ||
            fp.startsWith("unknown") ||
            fp.contains("emulator") ||
            fp.contains("aosp_cf") ||
            fp.contains("cuttlefish") ||
            mdl.contains("google_sdk") ||
            mdl.contains("emulator") ||
            mdl.contains("android sdk built for") ||
            mdl.contains("cuttlefish") ||
            mdl.contains("sdk_gphone") ||
            mfg.contains("genymotion") ||
            (br.startsWith("generic") && dev.startsWith("generic")) ||
            dev.startsWith("vsoc_") ||
            dev.startsWith("emu64") ||
            dev.contains("emulator") ||
            prod.contains("sdk_gphone") ||
            prod.contains("sdk_phone") ||
            prod.contains("google_atd") ||
            prod.contains("aosp_atd") ||
            prod.contains("aosp_cf_") ||
            prod.startsWith("cf_") ||
            prod.contains("emulator") ||
            prod.contains("vbox86p") ||
            hw.contains("goldfish") ||
            hw.contains("ranchu") ||
            hw.contains("cutf") ||
            hw.contains("qemu") ||
            brd.contains("goldfish") ||
            brd.contains("ranchu") ||
            brd.contains("cutf")
    }

    /**
     * Inspects all cameras exposed by CameraX using Camera2Interop without assuming
     * fixed IDs or that both front and rear cameras exist.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    fun inspectCameraXDevices(
        cameraProvider: ProcessCameraProvider,
        isEmulator: Boolean = isRunningOnEmulator()
    ): List<CameraDeviceDescriptor> {
        return cameraProvider.availableCameraInfos.mapNotNull { info ->
            runCatching { describeCameraInfo(info, isEmulator) }.getOrNull()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun describeCameraInfo(
        info: CameraInfo,
        isEmulator: Boolean
    ): CameraDeviceDescriptor {
        val c2Info = Camera2CameraInfo.from(info)
        val cameraId = c2Info.cameraId
        val lensFacing = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_FACING)
        val facingKind = mapLensFacing(lensFacing)
        val maxAfRegions = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAeRegions = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
        val hwLevel = c2Info.getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)

        val zoomState = info.zoomState.value
        val minZoom = (zoomState?.minZoomRatio ?: 1f).coerceAtLeast(0.5f)
        val maxZoom = (zoomState?.maxZoomRatio ?: 1f)
            .coerceAtLeast(minZoom)
            .coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
        val supportsZoom = (maxZoom - minZoom) > 0.05f

        val supportsExposure = info.exposureState.isExposureCompensationSupported

        return CameraDeviceDescriptor(
            cameraId = cameraId,
            facing = facingKind,
            isExternal = facingKind == CameraFacingKind.EXTERNAL,
            isEmulatorEnvironment = isEmulator,
            hasFlashUnit = info.hasFlashUnit(),
            supportsZoom = supportsZoom,
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            supportsExposure = supportsExposure,
            supportsTapToFocus = (maxAfRegions > 0 || maxAeRegions > 0),
            hardwareLevelLabel = mapHardwareLevel(hwLevel)
        )
    }

    /**
     * Permission-safe Camera2 enumeration used by the debug-only Camera Testing Mode settings panel.
     * Strictly returns an empty list if CAMERA permission has not been granted.
     */
    fun inspectCamera2DevicesIfPermitted(
        context: Context,
        isEmulator: Boolean = isRunningOnEmulator()
    ): List<CameraDeviceDescriptor> {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()

        val manager = context.getSystemService(CameraManager::class.java) ?: return emptyList()
        return runCatching {
            manager.cameraIdList.mapNotNull { id ->
                runCatching {
                    val chars = manager.getCameraCharacteristics(id)
                    val facing = mapLensFacing(chars.get(CameraCharacteristics.LENS_FACING))
                    val flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    val maxDigitalZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
                    val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                    val supportsEv = evRange != null && evRange.upper > evRange.lower
                    val maxAf = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
                    val maxAe = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
                    val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)

                    CameraDeviceDescriptor(
                        cameraId = id,
                        facing = facing,
                        isExternal = facing == CameraFacingKind.EXTERNAL,
                        isEmulatorEnvironment = isEmulator,
                        hasFlashUnit = flashAvailable,
                        supportsZoom = maxDigitalZoom > 1.05f,
                        minZoomRatio = 1f,
                        maxZoomRatio = maxDigitalZoom.coerceIn(1f, HybridZoomEngine.MAX_OVERALL_ZOOM),
                        supportsExposure = supportsEv,
                        supportsTapToFocus = (maxAf > 0 || maxAe > 0),
                        hardwareLevelLabel = mapHardwareLevel(hwLevel)
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Dynamically resolves which discovered camera should be bound to CameraX.
     * Handles single-camera emulators, external webcams, and normal multi-camera phones safely.
     */
    fun resolveTargetCamera(
        available: List<CameraDeviceDescriptor>,
        preferredCameraId: String?,
        preferredLensFacing: Int,
        testingModeEnabled: Boolean
    ): CameraDeviceDescriptor? {
        if (available.isEmpty()) return null

        // 1. Honor explicit dynamic camera ID when still connected
        if (!preferredCameraId.isNullOrBlank()) {
            available.firstOrNull { it.cameraId == preferredCameraId }?.let { return it }
        }

        // 2. In debug Camera Testing Mode with no manual ID yet, prefer external/webcam input first
        if (testingModeEnabled) {
            available.firstOrNull { it.isExternal }?.let { return it }
        }

        // 3. Match requested lens facing (BACK or FRONT) if available on this device/emulator
        val targetFacing = when (preferredLensFacing) {
            CameraSelector.LENS_FACING_FRONT -> CameraFacingKind.FRONT
            CameraSelector.LENS_FACING_BACK -> CameraFacingKind.BACK
            else -> CameraFacingKind.EXTERNAL
        }
        available.firstOrNull { it.facing == targetFacing }?.let { return it }

        // 4. Graceful fallback when device/emulator exposes only one camera or only an external webcam
        return available.firstOrNull { it.isExternal } ?: available.first()
    }

    /**
     * Cycles through all detected camera inputs (back, front, external/emulator webcams).
     * Returns null if fewer than 2 cameras are available.
     */
    fun nextCameraInCycle(
        available: List<CameraDeviceDescriptor>,
        currentCameraId: String?
    ): CameraDeviceDescriptor? {
        if (available.size <= 1) return null
        val currentIdx = available.indexOfFirst { it.cameraId == currentCameraId }
        val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % available.size
        return available[nextIdx]
    }

    /**
     * Builds a CameraSelector that dynamically binds a specific Camera2 camera ID via CameraX filter.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    fun buildCameraSelectorForId(cameraId: String): CameraSelector {
        return CameraSelector.Builder()
            .addCameraFilter { cameraInfos ->
                val matched = cameraInfos.filter { info ->
                    runCatching { Camera2CameraInfo.from(info).cameraId == cameraId }
                        .getOrDefault(false)
                }
                matched
            }
            .build()
    }

    fun buildNoCameraErrorMessage(isEmulator: Boolean, isDebug: Boolean): String {
        return if (isEmulator && isDebug) {
            "No camera detected in Android Emulator. Open AVD settings and set Front or Back Camera to Webcam0, then tap Retry Camera."
        } else {
            "No compatible camera was detected on this device. Check if another app is using the camera and tap Retry."
        }
    }

    private fun mapLensFacing(lensFacing: Int?): CameraFacingKind = when (lensFacing) {
        CameraCharacteristics.LENS_FACING_BACK -> CameraFacingKind.BACK
        CameraCharacteristics.LENS_FACING_FRONT -> CameraFacingKind.FRONT
        CameraCharacteristics.LENS_FACING_EXTERNAL -> CameraFacingKind.EXTERNAL
        else -> CameraFacingKind.UNKNOWN
    }

    private fun mapHardwareLevel(level: Int?): String = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
        else -> "Standard"
    }
}
