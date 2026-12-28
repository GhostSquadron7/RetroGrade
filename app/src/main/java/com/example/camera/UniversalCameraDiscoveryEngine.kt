package com.example.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Log
import android.util.Range
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Intermediate immutable snapshot of a single Camera2 ID's characteristics.
 * Decouples Android HAL I/O from optical classification & verification logic.
 */
data class RawCameraCharacteristicsSnapshot(
    val cameraId: String,
    val isInTopLevelIdList: Boolean,
    val facing: CameraFacingKind,
    val isLogicalMultiCamera: Boolean,
    val physicalCameraIds: List<String>,
    val focalLengthsMm: List<Float>,
    val sensorWidthMm: Float,
    val sensorHeightMm: Float,
    val hardwareLevel: Int,
    val sensorOrientation: Int,
    val hasPhotographicStreams: Boolean,
    val isDepthOnly: Boolean,
    val isMonochrome: Boolean,
    val supportsActivePhysicalIdResultKey: Boolean,
    val capabilities: LensCapabilities,
    val hasAnyImageStream: Boolean = hasPhotographicStreams,
    val accessError: String? = null
)

/**
 * Universal, manufacturer-independent Camera2 hardware discovery engine.
 *
 * Automatically enumerates all top-level and physical sub-cameras across every Android OEM
 * without hardcoding device models, camera IDs, or fixed zoom levels. Strictly enforces
 * hardware-only optical lens classification and marks restricted/unverifiable sensors honestly.
 */
object UniversalCameraDiscoveryEngine {

    private const val TAG = "RetroGradeCamera2"

    /**
     * Permission-safe Camera2 discovery entry point.
     * Returns null if CAMERA permission has not been granted.
     */
    fun discoverHardwareProfile(
        context: Context,
        isEmulator: Boolean = CameraHardwareInspector.isRunningOnEmulator()
    ): DeviceHardwareProfile? {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return null

        val manager = context.getSystemService(CameraManager::class.java) ?: return null
        val topLevelIds = runCatching { manager.cameraIdList.toList() }.getOrDefault(emptyList())

        val snapshots = linkedMapOf<String, RawCameraCharacteristicsSnapshot>()

        // 1. Inspect every top-level camera ID
        topLevelIds.forEach { id ->
            snapshots[id] = readCharacteristicsSnapshot(manager, id, isTopLevel = true)
        }

        // 2. Inspect every physical sub-camera referenced by logical multi-camera devices
        val physicalIdsToInspect = snapshots.values
            .flatMap { it.physicalCameraIds }
            .distinct()
            .filter { it !in snapshots }

        physicalIdsToInspect.forEach { physId ->
            snapshots[physId] = readCharacteristicsSnapshot(manager, physId, isTopLevel = false)
        }

        val socName = DeviceCompatibilityLayer.detectSocName()
        val profile = analyzeSnapshots(
            snapshots = snapshots,
            topLevelCameraIds = topLevelIds,
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" },
            brand = Build.BRAND.orEmpty().ifBlank { "Android" },
            model = Build.MODEL.orEmpty().ifBlank { "Device" },
            deviceName = Build.DEVICE.orEmpty(),
            androidVersionRelease = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" },
            sdkInt = Build.VERSION.SDK_INT,
            socName = socName,
            chipsetFamily = DeviceCompatibilityLayer.detectChipsetFamily(socName = socName),
            isEmulator = isEmulator
        )
        logDiscoveryProfile(profile)
        return profile
    }

    private fun logDiscoveryProfile(profile: DeviceHardwareProfile) {
        runCatching {
            Log.i(
                TAG,
                "Discovery complete | device=${profile.manufacturer} ${profile.model} (API ${profile.sdkInt}, emulator=${profile.isEmulator}) | " +
                    "topLevelIds=${profile.accessibleCameraIds} | logicalIds=${profile.logicalCameraIds} | " +
                    "physicalIds=${profile.detectedPhysicalCameraIds} | verifiedRear=${profile.verifiedRearLenses.map { "${it.physicalCameraId}:${it.magnificationLabel}(${it.focalLengthLabel})" }} | " +
                    "verifiedFront=${profile.verifiedFrontLenses.map { "${it.physicalCameraId}:${it.magnificationLabel}" }}"
            )
            profile.allLenses.forEach { lens ->
                Log.d(
                    TAG,
                    "Lens physId=${lens.physicalCameraId} openId=${lens.openCameraId} parent=${lens.logicalParentId} " +
                        "facing=${lens.facing} type=${lens.lensType} focal=${lens.focalLengthsMm} " +
                        "sensor=${String.format(Locale.US, "%.2fx%.2fmm", lens.sensorWidthMm, lens.sensorHeightMm)} " +
                        "eq=${lens.equivalentFocalLengthMm?.roundToInt() ?: "N/A"}mm mag=${lens.magnificationLabel} " +
                        "orient=${lens.sensorOrientation} routing=${lens.routingMode} status=${lens.verificationStatus}" +
                        (lens.restrictionReason?.let { " reason=$it" } ?: "")
                )
            }
            profile.excludedCameras.forEach { ex ->
                Log.w(TAG, "Excluded cameraId=${ex.cameraId} facing=${ex.facing} parent=${ex.logicalParentId}: ${ex.reason}")
            }
        }
    }

    private fun readCharacteristicsSnapshot(
        manager: CameraManager,
        cameraId: String,
        isTopLevel: Boolean
    ): RawCameraCharacteristicsSnapshot {
        return try {
            val chars = manager.getCameraCharacteristics(cameraId)
            val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> CameraFacingKind.BACK
                CameraCharacteristics.LENS_FACING_FRONT -> CameraFacingKind.FRONT
                CameraCharacteristics.LENS_FACING_EXTERNAL -> CameraFacingKind.EXTERNAL
                else -> CameraFacingKind.UNKNOWN
            }

            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val hasLogicalCapability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            } else {
                false
            }
            // Always inspect physicalCameraIds on API 28+ even if an OEM omits the logical capability bit
            val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { chars.physicalCameraIds.toList().filter { it.isNotBlank() && it != cameraId }.sorted() }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val isLogical = hasLogicalCapability || physicalIds.isNotEmpty()

            val isMonochrome = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME)
            } else {
                false
            }
            val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
            val supportsManualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            val supportsDepth = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT)
            val supportsUltraHighRes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR)
            } else {
                false
            }

            val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.filter { it.isFinite() && it > 0.1f }
                ?.distinct()
                ?.sorted()
                ?: emptyList()

            val physicalSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val sensorW = physicalSize?.width ?: 0f
            val sensorH = physicalSize?.height ?: 0f
            val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                ?: CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED
            val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

            val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegSizes = streamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
            val previewSizes = streamMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val yuvSizes = streamMap?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val privateSizes = streamMap?.getOutputSizes(ImageFormat.PRIVATE)?.toList().orEmpty()
            val rawSizes = if (supportsRaw) {
                streamMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
            } else {
                emptyList()
            }
            val heifSizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { streamMap?.getOutputSizes(ImageFormat.HEIC)?.toList().orEmpty() }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val maxJpegSize = DeviceCompatibilityLayer.selectMaxStillCaptureSize(jpegSizes)
                ?: DeviceCompatibilityLayer.selectMaxStillCaptureSize(yuvSizes)
            val maxRawSize = DeviceCompatibilityLayer.selectMaxStillCaptureSize(rawSizes)
            val maxHeifSize = DeviceCompatibilityLayer.selectMaxStillCaptureSize(heifSizes)
            val hasPhotoStreams = jpegSizes.isNotEmpty() && previewSizes.isNotEmpty()
            val hasAnyImageStream = hasPhotoStreams ||
                (previewSizes.isNotEmpty() && (yuvSizes.isNotEmpty() || privateSizes.isNotEmpty())) ||
                (jpegSizes.isNotEmpty() || yuvSizes.isNotEmpty())
            val isDepthOnly = supportsDepth && !hasAnyImageStream

            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
            val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
            val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
            val supportsEis = eisModes.any { it != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF }

            val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
            val supportsAf = afModes.any {
                it == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE ||
                    it == CameraMetadata.CONTROL_AF_MODE_AUTO
            }
            val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val supportsManualFocus = afModes.contains(CameraMetadata.CONTROL_AF_MODE_OFF) && minFocusDist > 0f

            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val expTimeRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0)
            val aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.5f
            val supportsEv = aeCompRange.upper > aeCompRange.lower

            val awbModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toList()
                ?.ifEmpty { listOf(CaptureRequest.CONTROL_AWB_MODE_AUTO) }
                ?: listOf(CaptureRequest.CONTROL_AWB_MODE_AUTO)

            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val aeModes = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)?.toList()
                ?.ifEmpty { listOf(CameraMetadata.CONTROL_AE_MODE_ON) }
                ?: listOf(CameraMetadata.CONTROL_AE_MODE_ON)
            val supportsAeLock = chars.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true
            val supportsAwbLock = chars.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true
            val supportsAlwaysFlash = aeModes.contains(CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
            val supportsAutoFlash = aeModes.contains(CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH)
            val supportsExternalFlash = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                aeModes.contains(CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH)
            val flashMaxStrength = if (hasFlash && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
                }.getOrDefault(1).coerceAtLeast(1)
            } else {
                1
            }
            val flashDefaultStrength = if (hasFlash && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) ?: 1
                }.getOrDefault(1).coerceIn(1, flashMaxStrength)
            } else {
                1
            }
            val supportsCaptureFlashStrength = if (
                hasFlash &&
                flashMaxStrength > 1 &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
            ) {
                runCatching {
                    chars.availableCaptureRequestKeys.any {
                        it.name == CaptureRequest.FLASH_STRENGTH_LEVEL.name
                    }
                }.getOrDefault(false)
            } else {
                false
            }
            val sceneModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES) ?: IntArray(0)
            val supportsHdr = sceneModes.contains(CameraMetadata.CONTROL_SCENE_MODE_HDR)

            val maxAfRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
            val maxAeRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
            val maxAperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.minOrNull()
            val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()

            val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } else {
                null
            }
            val maxDigitalZoom = (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
                .takeIf { it.isFinite() && it >= 1f } ?: 1f
            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val supportsActivePhysKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    chars.availableCaptureResultKeys.any {
                        it.name == "android.logicalMultiCamera.activePhysicalId"
                    }
                }.getOrDefault(isLogical)
            } else {
                false
            }

            val lensCaps = LensCapabilities(
                maxJpegSize = maxJpegSize,
                supportsRawDng = supportsRaw && maxRawSize != null,
                maxRawSize = maxRawSize,
                supportsHeif = heifSizes.isNotEmpty(),
                maxHeifSize = maxHeifSize,
                supportsOis = supportsOis,
                supportsAutofocus = supportsAf,
                supportsManualFocus = supportsManualFocus,
                minFocusDistanceDiopters = minFocusDist,
                supportsManualSensor = supportsManualSensor && isoRange != null && expTimeRange != null,
                isoRange = isoRange,
                exposureTimeRangeNs = expTimeRange,
                supportsExposureCompensation = supportsEv,
                aeCompensationRange = aeCompRange,
                aeCompensationStepEv = aeCompStep.takeIf { it > 0f } ?: 0.5f,
                supportedAwbModes = awbModes,
                hasFlashUnit = hasFlash,
                supportedAeModes = aeModes,
                supportsAeLock = supportsAeLock,
                supportsAwbLock = supportsAwbLock,
                supportsAlwaysFlashAeMode = supportsAlwaysFlash,
                supportsAutoFlashAeMode = supportsAutoFlash,
                supportsExternalFlashAeMode = supportsExternalFlash,
                flashMaxStrengthLevel = flashMaxStrength,
                flashDefaultStrengthLevel = flashDefaultStrength,
                supportsCaptureFlashStrengthControl = supportsCaptureFlashStrength,
                supportsHdrSceneMode = supportsHdr,
                supportsUltraHighResolution = supportsUltraHighRes,
                supportsTapToFocus = maxAfRegions > 0 || maxAeRegions > 0,
                maxAperture = maxAperture,
                supportedFpsRanges = fpsRanges,
                supportsLogicalZoomRatio = zoomRange != null && zoomRange.upper > zoomRange.lower,
                logicalZoomRatioRange = zoomRange,
                maxDigitalZoom = maxDigitalZoom,
                activeArrayWidth = activeArray?.width() ?: 0,
                activeArrayHeight = activeArray?.height() ?: 0,
                supportsVideoStabilization = supportsEis
            )

            RawCameraCharacteristicsSnapshot(
                cameraId = cameraId,
                isInTopLevelIdList = isTopLevel,
                facing = facing,
                isLogicalMultiCamera = isLogical,
                physicalCameraIds = physicalIds,
                focalLengthsMm = focalLengths,
                sensorWidthMm = sensorW,
                sensorHeightMm = sensorH,
                hardwareLevel = hwLevel,
                sensorOrientation = sensorOrientation,
                hasPhotographicStreams = hasPhotoStreams,
                isDepthOnly = isDepthOnly,
                isMonochrome = isMonochrome,
                supportsActivePhysicalIdResultKey = supportsActivePhysKey,
                capabilities = lensCaps,
                hasAnyImageStream = hasAnyImageStream
            )
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Failed to read characteristics for cameraId=$cameraId: ${e.message}") }
            RawCameraCharacteristicsSnapshot(
                cameraId = cameraId,
                isInTopLevelIdList = isTopLevel,
                facing = CameraFacingKind.UNKNOWN,
                isLogicalMultiCamera = false,
                physicalCameraIds = emptyList(),
                focalLengthsMm = emptyList(),
                sensorWidthMm = 0f,
                sensorHeightMm = 0f,
                hardwareLevel = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY,
                sensorOrientation = 90,
                hasPhotographicStreams = false,
                isDepthOnly = false,
                isMonochrome = false,
                supportsActivePhysicalIdResultKey = false,
                capabilities = LensCapabilities(),
                hasAnyImageStream = false,
                accessError = e.localizedMessage ?: e.javaClass.simpleName
            )
        }
    }

    /**
     * Pure, deterministic multi-camera hardware analyzer.
     * Calibrates 35mm equivalent focal lengths & FoV magnification relative to the true primary wide sensor,
     * resolves optimal physical stream routing, and excludes unverified/restricted sensors from strict mode.
     */
    fun analyzeSnapshots(
        snapshots: Map<String, RawCameraCharacteristicsSnapshot>,
        topLevelCameraIds: List<String>,
        manufacturer: String,
        brand: String,
        model: String,
        deviceName: String,
        androidVersionRelease: String,
        sdkInt: Int,
        socName: String,
        chipsetFamily: ChipsetFamily,
        isEmulator: Boolean
    ): DeviceHardwareProfile {
        val logicalMappings = topLevelCameraIds.mapNotNull { id ->
            val snap = snapshots[id] ?: return@mapNotNull null
            val zr = snap.capabilities.logicalZoomRatioRange
            LogicalCameraMapping(
                logicalCameraId = id,
                facing = snap.facing,
                isLogicalMultiCamera = snap.isLogicalMultiCamera,
                physicalCameraIds = snap.physicalCameraIds,
                hardwareLevelLabel = DeviceCompatibilityLayer.shortHardwareLevel(snap.hardwareLevel),
                supportsZoomRatioControl = snap.capabilities.supportsLogicalZoomRatio,
                zoomRatioRangeLabel = zr?.let {
                    String.format(java.util.Locale.US, "%.2f×–%.1f×", it.lower, it.upper)
                },
                maxDigitalZoom = snap.capabilities.maxDigitalZoom,
                minZoomRatio = zr?.lower,
                maxZoomRatio = zr?.upper
            )
        }

        // Map each physical ID to its owning logical parent (if any)
        val physicalToLogicalParent = mutableMapOf<String, RawCameraCharacteristicsSnapshot>()
        topLevelCameraIds.forEach { topId ->
            val parent = snapshots[topId] ?: return@forEach
            if (parent.isLogicalMultiCamera) {
                parent.physicalCameraIds.forEach { physId ->
                    physicalToLogicalParent.putIfAbsent(physId, parent)
                }
            }
        }

        // Determine candidate raw entries:
        // - Every physical sub-camera of a logical multi-camera
        // - Every top-level camera that is NOT merely a logical wrapper with valid accessible physical sub-cameras
        data class CandidateSensor(
            val snap: RawCameraCharacteristicsSnapshot,
            val openCameraId: String,
            val logicalParent: RawCameraCharacteristicsSnapshot?,
            val routingMode: CameraRoutingMode,
            val verificationStatus: LensVerificationStatus,
            val restrictionReason: String?
        )

        val candidatesByPhysicalId = linkedMapOf<String, CandidateSensor>()

        fun routingPriority(mode: CameraRoutingMode): Int = when (mode) {
            CameraRoutingMode.DIRECT_PHYSICAL -> 3
            CameraRoutingMode.LOGICAL_PHYSICAL_STREAM -> 2
            CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED -> 1
            CameraRoutingMode.UNAVAILABLE -> 0
        }

        fun registerCandidate(candidate: CandidateSensor) {
            val existing = candidatesByPhysicalId[candidate.snap.cameraId]
            if (existing == null || routingPriority(candidate.routingMode) > routingPriority(existing.routingMode)) {
                candidatesByPhysicalId[candidate.snap.cameraId] = candidate
            }
        }

        // Evaluate physical sub-cameras inside logical multi-cameras first
        val logicalIdsWithUsableChildren = mutableSetOf<String>()
        topLevelCameraIds.forEach { topId ->
            val parent = snapshots[topId] ?: return@forEach
            if (!parent.isLogicalMultiCamera || parent.physicalCameraIds.isEmpty()) return@forEach

            var usableChildCount = 0
            parent.physicalCameraIds.forEach { physId ->
                val physSnap = snapshots[physId]
                if (physSnap == null || physSnap.accessError != null) {
                    val restrictedSnap = physSnap ?: RawCameraCharacteristicsSnapshot(
                        cameraId = physId,
                        isInTopLevelIdList = false,
                        facing = parent.facing,
                        isLogicalMultiCamera = false,
                        physicalCameraIds = emptyList(),
                        focalLengthsMm = emptyList(),
                        sensorWidthMm = 0f,
                        sensorHeightMm = 0f,
                        hardwareLevel = parent.hardwareLevel,
                        sensorOrientation = parent.sensorOrientation,
                        hasPhotographicStreams = false,
                        isDepthOnly = false,
                        isMonochrome = false,
                        supportsActivePhysicalIdResultKey = false,
                        capabilities = LensCapabilities(),
                        accessError = "Restricted by manufacturer HAL"
                    )
                    registerCandidate(
                        CandidateSensor(
                            snap = restrictedSnap,
                            openCameraId = parent.cameraId,
                            logicalParent = parent,
                            routingMode = CameraRoutingMode.UNAVAILABLE,
                            verificationStatus = LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED,
                            restrictionReason = restrictedSnap.accessError ?: "Restricted physical camera"
                        )
                    )
                    return@forEach
                }

                if (physSnap.isDepthOnly) {
                    registerCandidate(
                        CandidateSensor(
                            snap = physSnap,
                            openCameraId = parent.cameraId,
                            logicalParent = parent,
                            routingMode = CameraRoutingMode.UNAVAILABLE,
                            verificationStatus = LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED,
                            restrictionReason = "Depth-only / non-photographic sensor"
                        )
                    )
                    return@forEach
                }

                val isDirectlyOpenable = physSnap.isInTopLevelIdList && physSnap.hasPhotographicStreams
                // Many OEMs host JPEG encoding on the logical parent while physical sub-cameras expose
                // SurfaceTexture/YUV/PRIVATE streams (or inherit parent streams). Do not exclude sub-cameras
                // just because they are absent from cameraIdList or delegate JPEG streams to the logical parent.
                val subCameraSupportsStreams = physSnap.hasPhotographicStreams ||
                    (parent.hasPhotographicStreams && (physSnap.hasAnyImageStream || physSnap.focalLengthsMm.isNotEmpty()))
                val canPhysicalStreamRoute = DeviceCompatibilityLayer.supportsPhysicalStreamRouting(
                    sdkInt = sdkInt,
                    hardwareLevel = parent.hardwareLevel
                ) && physSnap.hasPhotographicStreams
                val canVerifiedLogicalSwitch = DeviceCompatibilityLayer.supportsVerifiedLogicalZoomSwitching(sdkInt) &&
                    parent.capabilities.supportsLogicalZoomRatio &&
                    subCameraSupportsStreams &&
                    physSnap.focalLengthsMm.isNotEmpty()
                val canFallbackPhysicalStream = DeviceCompatibilityLayer.supportsPhysicalStreamRouting(
                    sdkInt = sdkInt,
                    hardwareLevel = parent.hardwareLevel
                ) && parent.hasPhotographicStreams && physSnap.hasAnyImageStream

                val (routing, status, reason) = when {
                    isDirectlyOpenable -> Triple(
                        CameraRoutingMode.DIRECT_PHYSICAL,
                        LensVerificationStatus.VERIFIED_HARDWARE_LENS,
                        null
                    )
                    canPhysicalStreamRoute -> Triple(
                        CameraRoutingMode.LOGICAL_PHYSICAL_STREAM,
                        LensVerificationStatus.VERIFIED_HARDWARE_LENS,
                        null
                    )
                    canVerifiedLogicalSwitch -> Triple(
                        CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
                        LensVerificationStatus.LOGICAL_VERIFIED_OPTICAL_SWITCHING,
                        null
                    )
                    canFallbackPhysicalStream -> Triple(
                        CameraRoutingMode.LOGICAL_PHYSICAL_STREAM,
                        LensVerificationStatus.VERIFIED_HARDWARE_LENS,
                        null
                    )
                    physSnap.focalLengthsMm.isNotEmpty() -> Triple(
                        CameraRoutingMode.UNAVAILABLE,
                        LensVerificationStatus.UNVERIFIED_LENS,
                        "Direct physical routing and logical optical zoom switching unavailable on this HAL"
                    )
                    else -> Triple(
                        CameraRoutingMode.UNAVAILABLE,
                        LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED,
                        "No valid photographic output stream or focal length metadata exposed"
                    )
                }

                if (status.isAllowedInStrictHardwareMode) {
                    usableChildCount++
                }
                registerCandidate(
                    CandidateSensor(
                        snap = physSnap,
                        openCameraId = if (routing == CameraRoutingMode.DIRECT_PHYSICAL) physSnap.cameraId else parent.cameraId,
                        logicalParent = parent,
                        routingMode = routing,
                        verificationStatus = status,
                        restrictionReason = reason
                    )
                )
            }
            if (usableChildCount > 0) {
                logicalIdsWithUsableChildren.add(parent.cameraId)
            }
        }

        // Evaluate standalone top-level cameras (single-camera phones, front cameras, external webcams,
        // independently exposed auxiliary cameras, and logical cameras whose children were hidden by OEM)
        topLevelCameraIds.forEach { topId ->
            if (topId in logicalIdsWithUsableChildren) return@forEach
            val snap = snapshots[topId] ?: return@forEach

            if (snap.accessError != null) {
                registerCandidate(
                    CandidateSensor(
                        snap = snap,
                        openCameraId = topId,
                        logicalParent = null,
                        routingMode = CameraRoutingMode.UNAVAILABLE,
                        verificationStatus = LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED,
                        restrictionReason = snap.accessError
                    )
                )
                return@forEach
            }

            if (snap.isDepthOnly || !snap.hasPhotographicStreams) {
                registerCandidate(
                    CandidateSensor(
                        snap = snap,
                        openCameraId = topId,
                        logicalParent = null,
                        routingMode = CameraRoutingMode.UNAVAILABLE,
                        verificationStatus = LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED,
                        restrictionReason = if (snap.isDepthOnly) "Depth-only sensor" else "No JPEG/Preview stream"
                    )
                )
                return@forEach
            }

            registerCandidate(
                CandidateSensor(
                    snap = snap,
                    openCameraId = topId,
                    logicalParent = null,
                    routingMode = CameraRoutingMode.DIRECT_PHYSICAL,
                    verificationStatus = LensVerificationStatus.VERIFIED_HARDWARE_LENS,
                    restrictionReason = null
                )
            )
        }

        // Identify the true Primary Wide Rear camera to serve as the 1.0x reference baseline.
        // Priority: verified rear camera with equivalent focal length closest to 24–26mm (classic smartphone primary wide)
        // and largest physical sensor / highest megapixel count (never hardcoded to camera ID "0").
        val verifiedRearCandidates = candidatesByPhysicalId.values.filter {
            it.snap.facing == CameraFacingKind.BACK &&
                it.verificationStatus.isAllowedInStrictHardwareMode &&
                !it.snap.isMonochrome
        }

        val primaryRearCandidate = verifiedRearCandidates.minByOrNull { cand ->
            val focal = cand.snap.focalLengthsMm.firstOrNull() ?: 4.5f
            val eq = OpticalCalibrationMath.compute35mmEquivalentFocalLength(
                focalLengthMm = focal,
                sensorWidthMm = cand.snap.sensorWidthMm,
                sensorHeightMm = cand.snap.sensorHeightMm
            )
            val eqDistanceFromStandardWide = if (eq != null) abs(eq - 25f) else 15f
            val diag = OpticalCalibrationMath.computeSensorDiagonalMm(cand.snap.sensorWidthMm, cand.snap.sensorHeightMm)
            // Prefer lenses in standard wide range (20..32mm) with larger sensors; penalize tiny macro or ultrawide/tele
            val rangePenalty = if (eq != null && eq in 20f..32f) 0f else 40f
            val sizeBonus = -(diag * 1.8f)
            rangePenalty + eqDistanceFromStandardWide + sizeBonus
        }

        val primaryFocal = primaryRearCandidate?.snap?.focalLengthsMm?.firstOrNull()
        val primaryEqFocal = if (primaryRearCandidate != null && primaryFocal != null) {
            OpticalCalibrationMath.compute35mmEquivalentFocalLength(
                focalLengthMm = primaryFocal,
                sensorWidthMm = primaryRearCandidate.snap.sensorWidthMm,
                sensorHeightMm = primaryRearCandidate.snap.sensorHeightMm
            )
        } else {
            null
        }
        val primaryHovDeg = if (primaryRearCandidate != null && primaryFocal != null) {
            OpticalCalibrationMath.computeHorizontalFovDegrees(
                focalLengthMm = primaryFocal,
                sensorWidthMm = primaryRearCandidate.snap.sensorWidthMm
            )
        } else {
            null
        }

        // Also identify primary Front camera baseline for dual/multi front camera phones
        val verifiedFrontCandidates = candidatesByPhysicalId.values.filter {
            it.snap.facing == CameraFacingKind.FRONT &&
                it.verificationStatus.isAllowedInStrictHardwareMode &&
                !it.snap.isMonochrome
        }
        val primaryFrontCandidate = verifiedFrontCandidates.maxByOrNull { cand ->
            val focal = cand.snap.focalLengthsMm.firstOrNull() ?: 0f
            val eq = OpticalCalibrationMath.compute35mmEquivalentFocalLength(
                focalLengthMm = focal,
                sensorWidthMm = cand.snap.sensorWidthMm,
                sensorHeightMm = cand.snap.sensorHeightMm
            ) ?: 0f
            // Standard front lens has longer eq focal length (~24-28mm) vs ultrawide front (~18-20mm)
            eq
        }
        val primaryFrontFocal = primaryFrontCandidate?.snap?.focalLengthsMm?.firstOrNull()
        val primaryFrontEqFocal = if (primaryFrontCandidate != null && primaryFrontFocal != null) {
            OpticalCalibrationMath.compute35mmEquivalentFocalLength(
                focalLengthMm = primaryFrontFocal,
                sensorWidthMm = primaryFrontCandidate.snap.sensorWidthMm,
                sensorHeightMm = primaryFrontCandidate.snap.sensorHeightMm
            )
        } else {
            null
        }
        val primaryFrontHovDeg = if (primaryFrontCandidate != null && primaryFrontFocal != null) {
            OpticalCalibrationMath.computeHorizontalFovDegrees(
                focalLengthMm = primaryFrontFocal,
                sensorWidthMm = primaryFrontCandidate.snap.sensorWidthMm
            )
        } else {
            null
        }

        // Convert every candidate into a calibrated PhysicalCameraLens
        val rawLenses = candidatesByPhysicalId.values.map { cand ->
            val snap = cand.snap
            // Never fabricate a fallback focal length when HAL omits LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            val focalList = snap.focalLengthsMm
            val primaryLensFocal = focalList.firstOrNull() ?: 0f
            val eqFocal = if (primaryLensFocal > 0.1f) {
                OpticalCalibrationMath.compute35mmEquivalentFocalLength(
                    focalLengthMm = primaryLensFocal,
                    sensorWidthMm = snap.sensorWidthMm,
                    sensorHeightMm = snap.sensorHeightMm
                )
            } else {
                null
            }
            val fovDeg = if (primaryLensFocal > 0.1f) {
                OpticalCalibrationMath.computeHorizontalFovDegrees(
                    focalLengthMm = primaryLensFocal,
                    sensorWidthMm = snap.sensorWidthMm
                )
            } else {
                null
            }
            val isPrimaryRear = primaryRearCandidate != null && cand.snap.cameraId == primaryRearCandidate.snap.cameraId
            val isPrimaryFront = primaryFrontCandidate != null && cand.snap.cameraId == primaryFrontCandidate.snap.cameraId

            val rawMag = when {
                snap.facing == CameraFacingKind.BACK && isPrimaryRear -> 1f
                snap.facing == CameraFacingKind.BACK -> OpticalCalibrationMath.computeOpticalMagnification(
                    lensEquivalentFocalMm = eqFocal,
                    primaryEquivalentFocalMm = primaryEqFocal,
                    lensHorizontalFovDeg = fovDeg,
                    primaryHorizontalFovDeg = primaryHovDeg
                ) ?: 1f
                snap.facing == CameraFacingKind.FRONT && isPrimaryFront -> 1f
                snap.facing == CameraFacingKind.FRONT && verifiedFrontCandidates.size > 1 ->
                    OpticalCalibrationMath.computeOpticalMagnification(
                        lensEquivalentFocalMm = eqFocal,
                        primaryEquivalentFocalMm = primaryFrontEqFocal,
                        lensHorizontalFovDeg = fovDeg,
                        primaryHorizontalFovDeg = primaryFrontHovDeg
                    ) ?: 1f
                else -> 1f
            }
            val snappedMag = if (isPrimaryRear || isPrimaryFront) 1f else OpticalCalibrationMath.snapDisplayMagnification(rawMag)

            // Inherit parent flash & still capabilities ONLY when sub-camera routes through logical parent;
            // standalone DIRECT_PHYSICAL sensors report their own honest flash availability.
            val subJpeg = snap.capabilities.maxJpegSize?.takeIf { it.width > 0 && it.height > 0 }
            val effectiveCapabilities = if (cand.logicalParent != null) {
                val parentCaps = cand.logicalParent.capabilities
                val routedViaParent = cand.routingMode != CameraRoutingMode.DIRECT_PHYSICAL
                val inheritFlash = routedViaParent && !snap.capabilities.hasFlashUnit && parentCaps.hasFlashUnit
                snap.capabilities.copy(
                    hasFlashUnit = snap.capabilities.hasFlashUnit || inheritFlash,
                    supportedAeModes = if (inheritFlash) parentCaps.supportedAeModes else snap.capabilities.supportedAeModes,
                    supportsAeLock = snap.capabilities.supportsAeLock || (routedViaParent && parentCaps.supportsAeLock),
                    supportsAwbLock = snap.capabilities.supportsAwbLock || (routedViaParent && parentCaps.supportsAwbLock),
                    supportsAlwaysFlashAeMode = snap.capabilities.supportsAlwaysFlashAeMode || (inheritFlash && parentCaps.supportsAlwaysFlashAeMode),
                    supportsAutoFlashAeMode = snap.capabilities.supportsAutoFlashAeMode || (inheritFlash && parentCaps.supportsAutoFlashAeMode),
                    supportsExternalFlashAeMode = snap.capabilities.supportsExternalFlashAeMode || (routedViaParent && parentCaps.supportsExternalFlashAeMode),
                    flashMaxStrengthLevel = if (inheritFlash) parentCaps.flashMaxStrengthLevel else snap.capabilities.flashMaxStrengthLevel,
                    flashDefaultStrengthLevel = if (inheritFlash) parentCaps.flashDefaultStrengthLevel else snap.capabilities.flashDefaultStrengthLevel,
                    supportsCaptureFlashStrengthControl = if (inheritFlash) parentCaps.supportsCaptureFlashStrengthControl else snap.capabilities.supportsCaptureFlashStrengthControl,
                    maxJpegSize = subJpeg ?: parentCaps.maxJpegSize
                )
            } else {
                snap.capabilities
            }

            val diagMm = OpticalCalibrationMath.computeSensorDiagonalMm(snap.sensorWidthMm, snap.sensorHeightMm)
            val lensType = OpticalCalibrationMath.classifyLensType(
                facing = snap.facing,
                opticalMagnification = snappedMag,
                equivalentFocalLengthMm = eqFocal,
                focalLengthsMm = focalList,
                isMonochromeCapability = snap.isMonochrome,
                minFocusDistanceDiopters = effectiveCapabilities.minFocusDistanceDiopters,
                maxJpegMegapixels = effectiveCapabilities.maxJpegMegapixels,
                sensorDiagonalMm = diagMm,
                isPrimaryCandidate = isPrimaryRear
            )

            // For LOGICAL_ZOOM_RATIO_VERIFIED lenses, validate that the logical parent's zoom range actually covers this optical magnification
            var finalRouting = cand.routingMode
            var finalStatus = cand.verificationStatus
            var finalReason = cand.restrictionReason
            var logicalZoomTarget: Float? = null

            if (finalRouting == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED) {
                val zRange = cand.logicalParent?.capabilities?.logicalZoomRatioRange
                if (zRange != null && rawMag in (zRange.lower - 0.05f)..(zRange.upper + 0.05f)) {
                    logicalZoomTarget = rawMag.coerceIn(zRange.lower, zRange.upper)
                } else {
                    finalRouting = CameraRoutingMode.UNAVAILABLE
                    finalStatus = LensVerificationStatus.UNVERIFIED_LENS
                    finalReason = "Logical zoom range does not cover optical magnification (${OpticalCalibrationMath.formatMagnification(rawMag)})"
                }
            }

            // Subtle optical color normalization per lens class so RetroGrade film presets stay cohesive
            // while preserving each lens's natural rendering character
            val (gainR, gainG, gainB) = when (lensType) {
                LensType.ULTRAWIDE -> Triple(1.01f, 1.00f, 0.99f)
                LensType.PERISCOPE_TELEPHOTO,
                LensType.TELEPHOTO_LONG -> Triple(0.99f, 1.00f, 1.015f)
                else -> Triple(1f, 1f, 1f)
            }

            PhysicalCameraLens(
                id = "${cand.openCameraId}:${snap.cameraId}",
                openCameraId = cand.openCameraId,
                physicalCameraId = snap.cameraId,
                isLogicalSubCamera = cand.logicalParent != null && cand.openCameraId != snap.cameraId,
                logicalParentId = cand.logicalParent?.cameraId,
                facing = snap.facing,
                lensType = lensType,
                routingMode = finalRouting,
                verificationStatus = finalStatus,
                focalLengthsMm = focalList,
                primaryFocalLengthMm = primaryLensFocal,
                sensorWidthMm = snap.sensorWidthMm,
                sensorHeightMm = snap.sensorHeightMm,
                equivalentFocalLengthMm = eqFocal,
                horizontalFovDeg = fovDeg,
                opticalMagnification = snappedMag,
                logicalZoomRatioTarget = logicalZoomTarget,
                hardwareLevel = snap.hardwareLevel,
                hardwareLevelLabel = DeviceCompatibilityLayer.shortHardwareLevel(snap.hardwareLevel),
                sensorOrientation = snap.sensorOrientation,
                capabilities = effectiveCapabilities,
                restrictionReason = finalReason,
                colorNormGainR = gainR,
                colorNormGainG = gainG,
                colorNormGainB = gainB
            )
        }

        // Deduplicate near-identical verified optical aliases and record explicit exclusion reasons
        val excludedRecords = mutableListOf<ExcludedCameraRecord>()
        val deduplicated = deduplicateVerifiedAliases(rawLenses, excludedRecords)

        // Also record every non-verified/restricted camera in excludedRecords for Diagnostics clarity
        deduplicated.filter { !it.isVerifiedForSelector }.forEach { lens ->
            excludedRecords.add(
                ExcludedCameraRecord(
                    cameraId = lens.physicalCameraId,
                    facing = lens.facing,
                    reason = lens.restrictionReason ?: lens.verificationStatus.label,
                    logicalParentId = lens.logicalParentId
                )
            )
        }

        val highestHwRank = snapshots.values
            .filter { it.accessError == null }
            .maxByOrNull { DeviceCompatibilityLayer.hardwareLevelRank(it.hardwareLevel) }
            ?.hardwareLevel

        val notes = DeviceCompatibilityLayer.buildCompatibilityNotes(
            sdkInt = sdkInt,
            chipsetFamily = chipsetFamily,
            allLenses = deduplicated,
            logicalMappings = logicalMappings,
            isEmulator = isEmulator
        )

        return DeviceHardwareProfile(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            deviceName = deviceName,
            androidVersionRelease = androidVersionRelease,
            sdkInt = sdkInt,
            socName = socName,
            chipsetFamily = chipsetFamily,
            highestHardwareLevelLabel = DeviceCompatibilityLayer.mapHardwareLevel(highestHwRank),
            accessibleCameraIds = topLevelCameraIds,
            logicalMappings = logicalMappings,
            allLenses = deduplicated,
            excludedCameras = excludedRecords.distinctBy { "${it.cameraId}:${it.reason}" },
            compatibilityNotes = notes,
            isEmulator = isEmulator
        )
    }

    private fun deduplicateVerifiedAliases(
        lenses: List<PhysicalCameraLens>,
        excludedOut: MutableList<ExcludedCameraRecord>
    ): List<PhysicalCameraLens> {
        val result = mutableListOf<PhysicalCameraLens>()
        val keptVerified = mutableListOf<PhysicalCameraLens>()

        // Always keep restricted/unverified lenses for transparent Diagnostics reporting
        val (verified, nonVerified) = lenses.partition { it.isVerifiedForSelector }

        // Sort so DIRECT_PHYSICAL and higher-MP sensors win alias collisions
        val sortedVerified = verified.sortedWith(
            compareByDescending<PhysicalCameraLens> { it.routingMode == CameraRoutingMode.DIRECT_PHYSICAL }
                .thenByDescending { it.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM }
                .thenByDescending { it.capabilities.maxJpegMegapixels }
        )

        for (lens in sortedVerified) {
            val duplicateOf = keptVerified.firstOrNull { existing ->
                existing.facing == lens.facing &&
                    existing.lensType == lens.lensType &&
                    existing.lensType != LensType.MACRO &&
                    existing.lensType != LensType.MONOCHROME &&
                    abs(existing.opticalMagnification - lens.opticalMagnification) < 0.08f &&
                    abs(existing.primaryFocalLengthMm - lens.primaryFocalLengthMm) < 0.15f
            }
            if (duplicateOf == null) {
                keptVerified.add(lens)
                result.add(lens)
            } else {
                excludedOut.add(
                    ExcludedCameraRecord(
                        cameraId = lens.physicalCameraId,
                        facing = lens.facing,
                        reason = "Duplicate optical alias of camera ID ${duplicateOf.physicalCameraId} (${duplicateOf.magnificationLabel})",
                        logicalParentId = lens.logicalParentId
                    )
                )
            }
        }
        result.addAll(nonVerified)
        return result
    }
}
