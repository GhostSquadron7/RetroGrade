package com.example.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size
import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Physical lens role classified strictly from Camera2 optical, sensor, and capability metadata.
 */
enum class LensType(val displayName: String, val shortBadge: String) {
    ULTRAWIDE("Ultrawide", "UW"),
    PRIMARY_WIDE("Primary Wide", "WIDE"),
    TELEPHOTO_SHORT("Short Telephoto", "TELE"),
    TELEPHOTO_MEDIUM("Medium Telephoto", "TELE"),
    TELEPHOTO_LONG("Long Telephoto", "TELE"),
    PERISCOPE_TELEPHOTO("Periscope Telephoto", "PERI"),
    VARIABLE_OPTICAL_ZOOM("Variable Optical Zoom", "VAR"),
    MACRO("Dedicated Macro", "MACRO"),
    MONOCHROME("Monochrome Sensor", "MONO"),
    FRONT("Front Camera", "FRONT"),
    EXTERNAL("External Camera", "EXT"),
    UNKNOWN("Photographic Sensor", "CAM")
}

/**
 * Strict hardware verification classification displayed in Diagnostics and enforced by the selector.
 */
enum class LensVerificationStatus(val label: String) {
    VERIFIED_HARDWARE_LENS("Verified Hardware Lens"),
    LOGICAL_VERIFIED_OPTICAL_SWITCHING("Logical Camera – Verified Optical Switching"),
    UNVERIFIED_LENS("Unverified Lens"),
    UNSUPPORTED_OR_RESTRICTED("Unsupported or Restricted");

    val isAllowedInStrictHardwareMode: Boolean
        get() = this == VERIFIED_HARDWARE_LENS || this == LOGICAL_VERIFIED_OPTICAL_SWITCHING
}

/**
 * How Camera2 opens and routes Preview + Still Capture streams for a discovered physical lens.
 */
enum class CameraRoutingMode(val label: String) {
    /** Independently exposed camera ID opened directly via CameraManager.openCamera(physicalId). */
    DIRECT_PHYSICAL("Direct Physical Camera2 ID"),

    /** Physical sub-camera bound via OutputConfiguration.setPhysicalCameraId() on API 28+. */
    LOGICAL_PHYSICAL_STREAM("Physical Stream Routing (API 28+)"),

    /**
     * Compatibility routing via CONTROL_ZOOM_RATIO on API 30+ ONLY when the logical camera
     * exposes active physical ID telemetry to verify genuine optical sensor engagement.
     */
    LOGICAL_ZOOM_RATIO_VERIFIED("Logical Camera – Verified Optical Switch"),

    /** Camera cannot be reliably bound or verified as an independent optical sensor. */
    UNAVAILABLE("Unavailable / Restricted")
}

enum class ChipsetFamily(val displayName: String) {
    QUALCOMM_SNAPDRAGON("Qualcomm Snapdragon"),
    MEDIATEK_DIMENSITY_HELIO("MediaTek Dimensity / Helio"),
    SAMSUNG_EXYNOS("Samsung Exynos"),
    GOOGLE_TENSOR("Google Tensor"),
    UNISOC("UNISOC"),
    OTHER("Android Compatible SoC")
}

enum class LensDisplayMode {
    MAGNIFICATION,
    FOCAL_LENGTH_MM
}

/**
 * User-configurable zoom mode persisted in Settings:
 * - [SMART_HYBRID] (default): intelligently combines native optical lenses with hardware-supported digital zoom.
 * - [OPTICAL_ONLY]: strictly restricts zooming to verified native optical lenses with zero digital zoom.
 */
enum class CameraZoomMode(
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    SMART_HYBRID(
        displayName = "Smart Hybrid Zoom",
        shortLabel = "Smart Hybrid",
        description = "Prioritizes native optical lenses and smoothly extends with supported hardware digital zoom"
    ),
    OPTICAL_ONLY(
        displayName = "Optical Only",
        shortLabel = "Optical Only",
        description = "Uses only verified native optical lenses with zero digital cropping"
    );

    companion object {
        fun fromName(name: String?): CameraZoomMode =
            entries.firstOrNull { it.name == name } ?: SMART_HYBRID
    }
}

/**
 * Transparent runtime classification of the currently active zoom mechanism.
 * RetroGrade never misrepresents digital zoom as genuine optical zoom or lossless magnification.
 */
enum class ActiveZoomKind(val badge: String, val displayLabel: String) {
    OPTICAL("OPTICAL", "Native Optical"),
    HYBRID("HYBRID", "Optical + Digital Hybrid"),
    DIGITAL("DIGITAL", "Digital Zoom"),
    HARDWARE_MANAGED("HW-MANAGED", "Hardware-Managed Zoom"),
    UNVERIFIED("UNVERIFIED", "Unverified Zoom")
}

@Immutable
data class ZoomRangeSummary(
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val maxHardwareDigitalZoom: Float = 1f,
    val supportsContinuousZoom: Boolean = false,
    val hasMultipleOpticalLenses: Boolean = false
)

@Immutable
data class ZoomStopOption(
    val id: String,
    val magnification: Float,
    val magnificationLabel: String,
    val focalLengthLabel: String,
    val kind: ActiveZoomKind,
    val nativeLensId: String? = null,
    val isOpticalNative: Boolean = false
) {
    fun selectorLabel(mode: LensDisplayMode): String = when (mode) {
        LensDisplayMode.MAGNIFICATION -> magnificationLabel
        LensDisplayMode.FOCAL_LENGTH_MM -> focalLengthLabel
    }
}

@Immutable
data class SceneTelemetrySnapshot(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focusDistanceDiopters: Float? = null,
    val isLowLight: Boolean = (iso != null && iso >= 1600) || (exposureTimeNs != null && exposureTimeNs >= 33_000_000L),
    val isCloseFocus: Boolean = focusDistanceDiopters != null && focusDistanceDiopters >= 3.0f
)

@Immutable
data class HybridZoomDecision(
    val requestedOverallZoom: Float,
    val effectiveOverallZoom: Float,
    val sensorRelativeZoom: Float,
    val selectedLens: PhysicalCameraLens,
    val useLogicalMultiCameraZoom: Boolean,
    val activeZoomKind: ActiveZoomKind,
    val nativeOpticalFocalMm: Float?,
    val effectiveEquivalentFocalMm: Float?,
    val selectionReason: String
)

@Immutable
data class LensCapabilities(
    val maxJpegSize: Size? = null,
    val supportsRawDng: Boolean = false,
    val maxRawSize: Size? = null,
    val supportsHeif: Boolean = false,
    val maxHeifSize: Size? = null,
    val supportsOis: Boolean = false,
    val supportsAutofocus: Boolean = false,
    val supportsManualFocus: Boolean = false,
    val minFocusDistanceDiopters: Float = 0f,
    val supportsManualSensor: Boolean = false,
    val isoRange: Range<Int>? = null,
    val exposureTimeRangeNs: Range<Long>? = null,
    val supportsExposureCompensation: Boolean = false,
    val aeCompensationRange: Range<Int> = Range(0, 0),
    val aeCompensationStepEv: Float = 0.5f,
    val supportedAwbModes: List<Int> = listOf(CaptureRequest.CONTROL_AWB_MODE_AUTO),
    val hasFlashUnit: Boolean = false,
    val supportedAeModes: List<Int> = listOf(android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON),
    val supportsAeLock: Boolean = false,
    val supportsAwbLock: Boolean = false,
    val supportsAlwaysFlashAeMode: Boolean = false,
    val supportsAutoFlashAeMode: Boolean = false,
    val supportsExternalFlashAeMode: Boolean = false,
    val flashMaxStrengthLevel: Int = 1,
    val flashDefaultStrengthLevel: Int = 1,
    val supportsCaptureFlashStrengthControl: Boolean = false,
    val supportsHdrSceneMode: Boolean = false,
    val supportsUltraHighResolution: Boolean = false,
    val supportsTapToFocus: Boolean = false,
    val maxAperture: Float? = null,
    val supportedFpsRanges: List<Range<Int>> = emptyList(),
    val supportsLogicalZoomRatio: Boolean = false,
    val logicalZoomRatioRange: Range<Float>? = null,
    val maxDigitalZoom: Float = 1f,
    val activeArrayWidth: Int = 0,
    val activeArrayHeight: Int = 0,
    val supportsVideoStabilization: Boolean = false
) {
    /**
     * Highest public digital/zoom ratio supported by this sensor via Camera2
     * (`CONTROL_ZOOM_RATIO_RANGE` upper bound or `SCALER_AVAILABLE_MAX_DIGITAL_ZOOM`).
     */
    val effectiveMaxSensorZoom: Float
        get() {
            val fromRange = logicalZoomRatioRange?.upper?.takeIf { it.isFinite() && it >= 1f } ?: 1f
            val fromScaler = maxDigitalZoom.takeIf { it.isFinite() && it >= 1f } ?: 1f
            return maxOf(fromRange, fromScaler, 1f)
        }
    val maxJpegMegapixels: Float
        get() {
            val s = maxJpegSize ?: return 0f
            return (s.width.toLong() * s.height.toLong()) / 1_000_000f
        }

    val maxJpegResolutionLabel: String
        get() {
            val s = maxJpegSize ?: return "Unknown"
            val mp = maxJpegMegapixels
            return String.format(Locale.US, "%dx%d (%.1f MP)", s.width, s.height, mp)
        }
}

/**
 * Complete physical lens descriptor synthesized purely at runtime from Camera2 metadata.
 */
@Immutable
data class PhysicalCameraLens(
    val id: String,
    val openCameraId: String,
    val physicalCameraId: String,
    val isLogicalSubCamera: Boolean,
    val logicalParentId: String?,
    val facing: CameraFacingKind,
    val lensType: LensType,
    val routingMode: CameraRoutingMode,
    val verificationStatus: LensVerificationStatus,
    val focalLengthsMm: List<Float>,
    val primaryFocalLengthMm: Float,
    val sensorWidthMm: Float,
    val sensorHeightMm: Float,
    val equivalentFocalLengthMm: Float?,
    val horizontalFovDeg: Float?,
    val opticalMagnification: Float,
    val logicalZoomRatioTarget: Float? = null,
    val hardwareLevel: Int = CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
    val hardwareLevelLabel: String = "Standard",
    val sensorOrientation: Int = 90,
    val capabilities: LensCapabilities = LensCapabilities(),
    val restrictionReason: String? = null,
    val colorNormGainR: Float = 1f,
    val colorNormGainG: Float = 1f,
    val colorNormGainB: Float = 1f
) {
    val isVariableOpticalZoom: Boolean
        get() = focalLengthsMm.size > 1 && (focalLengthsMm.max() - focalLengthsMm.min()) > 0.25f

    val minOpticalFocalLengthMm: Float
        get() = focalLengthsMm.minOrNull() ?: primaryFocalLengthMm

    val maxOpticalFocalLengthMm: Float
        get() = focalLengthsMm.maxOrNull() ?: primaryFocalLengthMm

    val sensorDiagonalMm: Float
        get() = kotlin.math.hypot(sensorWidthMm.toDouble(), sensorHeightMm.toDouble()).toFloat()

    val isVerifiedForSelector: Boolean
        get() = verificationStatus.isAllowedInStrictHardwareMode

    val magnificationLabel: String
        get() = when (lensType) {
            LensType.MACRO -> "Macro"
            LensType.MONOCHROME -> "Mono"
            LensType.VARIABLE_OPTICAL_ZOOM -> {
                val minM = OpticalCalibrationMath.snapDisplayMagnification(
                    opticalMagnification * (minOpticalFocalLengthMm / primaryFocalLengthMm.coerceAtLeast(0.1f))
                )
                val maxM = OpticalCalibrationMath.snapDisplayMagnification(
                    opticalMagnification * (maxOpticalFocalLengthMm / primaryFocalLengthMm.coerceAtLeast(0.1f))
                )
                "${OpticalCalibrationMath.formatMagnification(minM)}–${OpticalCalibrationMath.formatMagnification(maxM)}"
            }
            else -> OpticalCalibrationMath.formatMagnification(opticalMagnification)
        }

    val focalLengthLabel: String
        get() {
            val eq = equivalentFocalLengthMm
            return when {
                lensType == LensType.MACRO -> "Macro"
                lensType == LensType.MONOCHROME -> eq?.let { "${it.roundToInt()}mm B&W" } ?: "Mono"
                isVariableOpticalZoom && eq != null -> {
                    val scale = eq / primaryFocalLengthMm.coerceAtLeast(0.1f)
                    val lo = (minOpticalFocalLengthMm * scale).roundToInt()
                    val hi = (maxOpticalFocalLengthMm * scale).roundToInt()
                    "${lo}–${hi}mm"
                }
                eq != null -> "${eq.roundToInt()}mm"
                primaryFocalLengthMm > 0f -> String.format(Locale.US, "%.1fmm", primaryFocalLengthMm)
                else -> "—"
            }
        }

    fun selectorLabel(mode: LensDisplayMode): String = when (mode) {
        LensDisplayMode.MAGNIFICATION -> magnificationLabel
        LensDisplayMode.FOCAL_LENGTH_MM -> focalLengthLabel
    }

    val summaryTitle: String
        get() = when (lensType) {
            LensType.ULTRAWIDE -> "Ultrawide ($magnificationLabel)"
            LensType.PRIMARY_WIDE -> "Primary Wide ($magnificationLabel)"
            LensType.PERISCOPE_TELEPHOTO -> "Periscope Telephoto ($magnificationLabel)"
            LensType.TELEPHOTO_SHORT,
            LensType.TELEPHOTO_MEDIUM,
            LensType.TELEPHOTO_LONG -> "${lensType.displayName} ($magnificationLabel)"
            LensType.VARIABLE_OPTICAL_ZOOM -> "Variable Optical ($magnificationLabel)"
            LensType.MACRO -> "Dedicated Macro"
            LensType.MONOCHROME -> "Monochrome Sensor"
            LensType.FRONT -> "Front Camera"
            LensType.EXTERNAL -> "External Camera"
            LensType.UNKNOWN -> "Camera $physicalCameraId"
        }

    fun toLegacyDescriptor(isEmulator: Boolean): CameraDeviceDescriptor {
        val variableMax = if (isVariableOpticalZoom) {
            (maxOpticalFocalLengthMm / minOpticalFocalLengthMm.coerceAtLeast(0.1f)).coerceAtLeast(1f)
        } else {
            1f
        }
        val hardwareMax = maxOf(variableMax, capabilities.effectiveMaxSensorZoom)
            .coerceAtMost(HybridZoomEngine.MAX_OVERALL_ZOOM)
        val hardwareMin = capabilities.logicalZoomRatioRange?.lower?.takeIf { it.isFinite() && it > 0.1f } ?: 1f
        return CameraDeviceDescriptor(
            cameraId = openCameraId,
            facing = facing,
            isExternal = facing == CameraFacingKind.EXTERNAL,
            isEmulatorEnvironment = isEmulator,
            hasFlashUnit = capabilities.hasFlashUnit,
            supportsZoom = hardwareMax > hardwareMin + 0.05f,
            minZoomRatio = hardwareMin,
            maxZoomRatio = hardwareMax,
            supportsExposure = capabilities.supportsExposureCompensation,
            supportsTapToFocus = capabilities.supportsTapToFocus,
            hardwareLevelLabel = hardwareLevelLabel
        )
    }
}

@Immutable
data class LogicalCameraMapping(
    val logicalCameraId: String,
    val facing: CameraFacingKind,
    val isLogicalMultiCamera: Boolean,
    val physicalCameraIds: List<String>,
    val hardwareLevelLabel: String,
    val supportsZoomRatioControl: Boolean,
    val zoomRatioRangeLabel: String?,
    val maxDigitalZoom: Float = 1f,
    val minZoomRatio: Float? = null,
    val maxZoomRatio: Float? = null
)

@Immutable
data class ExcludedCameraRecord(
    val cameraId: String,
    val facing: CameraFacingKind,
    val reason: String,
    val logicalParentId: String? = null
)

@Immutable
data class CameraSessionErrorRecord(
    val timestampMs: Long = System.currentTimeMillis(),
    val cameraId: String,
    val lensSummary: String,
    val message: String
)

/**
 * Developer-only UI demonstration item shown strictly inside Android Emulators in debug builds.
 * Intentionally separate from [PhysicalCameraLens] so simulated demo stops can NEVER be treated
 * as real hardware cameras or written into EXIF metadata.
 */
@Immutable
data class EmulatorDemoLens(
    val id: String,
    val magnificationLabel: String,
    val focalLengthLabel: String,
    val displayTitle: String
) {
    fun selectorLabel(mode: LensDisplayMode): String = when (mode) {
        LensDisplayMode.MAGNIFICATION -> magnificationLabel
        LensDisplayMode.FOCAL_LENGTH_MM -> focalLengthLabel
    }
}

object EmulatorDemoLensRegistry {
    val demoLenses: List<EmulatorDemoLens> = listOf(
        EmulatorDemoLens("emu_demo_0_5x", "0.5×", "13mm", "Simulated Ultrawide (0.5×)"),
        EmulatorDemoLens("emu_demo_1x", "1×", "24mm", "Simulated Primary Wide (1×)"),
        EmulatorDemoLens("emu_demo_2x", "2×", "48mm", "Simulated 2× Telephoto"),
        EmulatorDemoLens("emu_demo_3x", "3×", "70mm", "Simulated 3× Telephoto"),
        EmulatorDemoLens("emu_demo_6x", "6×", "144mm", "Simulated 6× Hybrid Telephoto"),
        EmulatorDemoLens("emu_demo_8x", "8×", "192mm", "Simulated 8× Hybrid Telephoto")
    )

    val defaultLens: EmulatorDemoLens = demoLenses[1]

    fun findById(id: String): EmulatorDemoLens =
        demoLenses.firstOrNull { it.id == id } ?: defaultLens

    fun isDemoModeAllowed(isDebugBuild: Boolean, isEmulator: Boolean, settingEnabled: Boolean): Boolean =
        isDebugBuild && isEmulator && settingEnabled
}

/**
 * Full runtime-discovered camera hardware profile for the current Android device.
 */
@Immutable
data class DeviceHardwareProfile(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val deviceName: String,
    val androidVersionRelease: String,
    val sdkInt: Int,
    val socName: String,
    val chipsetFamily: ChipsetFamily,
    val highestHardwareLevelLabel: String,
    val accessibleCameraIds: List<String>,
    val logicalMappings: List<LogicalCameraMapping>,
    val allLenses: List<PhysicalCameraLens>,
    val excludedCameras: List<ExcludedCameraRecord> = emptyList(),
    val compatibilityNotes: List<String>,
    val isEmulator: Boolean,
    val discoveredAtEpochMs: Long = System.currentTimeMillis()
) {
    /** All top-level logical multi-camera IDs discovered on this device. */
    val logicalCameraIds: List<String>
        get() = logicalMappings.filter { it.isLogicalMultiCamera }.map { it.logicalCameraId }

    /** All unique physical camera IDs discovered (standalone + physical sub-cameras). */
    val detectedPhysicalCameraIds: List<String>
        get() = (
            logicalMappings.flatMap { it.physicalCameraIds } +
                allLenses.map { it.physicalCameraId }
            ).distinct()

    /** Restricted, unverified, or inaccessible lenses retained for transparent Diagnostics. */
    val restrictedOrInaccessibleLenses: List<PhysicalCameraLens>
        get() = allLenses.filter { !it.isVerifiedForSelector }

    /** Verified rear optical lenses strictly permitted in Hardware-Only Optical Mode. */
    val verifiedRearLenses: List<PhysicalCameraLens>
        get() = allLenses.filter {
            it.facing == CameraFacingKind.BACK && it.isVerifiedForSelector
        }.sortedWith(
            compareBy<PhysicalCameraLens>(
                { it.lensType == LensType.MACRO || it.lensType == LensType.MONOCHROME },
                { it.opticalMagnification },
                { it.equivalentFocalLengthMm ?: it.primaryFocalLengthMm }
            )
        )

    /** Verified front lenses. */
    val verifiedFrontLenses: List<PhysicalCameraLens>
        get() = allLenses.filter {
            it.facing == CameraFacingKind.FRONT && it.isVerifiedForSelector
        }.sortedBy { it.opticalMagnification }

    /** Verified external/webcam lenses. */
    val verifiedExternalLenses: List<PhysicalCameraLens>
        get() = allLenses.filter {
            it.facing == CameraFacingKind.EXTERNAL && it.isVerifiedForSelector
        }

    val primaryRearLens: PhysicalCameraLens?
        get() = verifiedRearLenses.firstOrNull { it.lensType == LensType.PRIMARY_WIDE }
            ?: verifiedRearLenses.minByOrNull { abs(it.opticalMagnification - 1f) }
            ?: verifiedRearLenses.firstOrNull()

    fun verifiedLensesForFacing(facing: CameraFacingKind): List<PhysicalCameraLens> = when (facing) {
        CameraFacingKind.BACK -> verifiedRearLenses
        CameraFacingKind.FRONT -> verifiedFrontLenses
        CameraFacingKind.EXTERNAL -> verifiedExternalLenses
        CameraFacingKind.UNKNOWN -> allLenses.filter { it.isVerifiedForSelector }
    }

    fun logicalMappingForFacing(facing: CameraFacingKind): LogicalCameraMapping? =
        logicalMappings.firstOrNull { it.facing == facing && it.isLogicalMultiCamera }
            ?: logicalMappings.firstOrNull { it.facing == facing }

    fun zoomRangeForFacing(
        facing: CameraFacingKind,
        zoomMode: CameraZoomMode = CameraZoomMode.SMART_HYBRID,
        restrictedLensIds: Set<String> = emptySet()
    ): ZoomRangeSummary = HybridZoomEngine.computeZoomRange(
        profile = this,
        facing = facing,
        zoomMode = zoomMode,
        restrictedLensIds = restrictedLensIds
    )
}

/**
 * Real-time per-frame physical camera & hybrid zoom verification state from CaptureResult telemetry.
 */
@Immutable
data class LensVerificationState(
    val requestedLensId: String = "",
    val requestedPhysicalId: String = "",
    val activePhysicalId: String? = null,
    val reportedFocalLengthMm: Float? = null,
    val reportedCropRatio: Float = 1f,
    val isVerifiedActive: Boolean = false,
    val silentFallbackDetected: Boolean = false,
    val status: LensVerificationStatus = LensVerificationStatus.UNVERIFIED_LENS,
    val detailMessage: String = "Awaiting sensor telemetry",
    val requestedZoomRatio: Float = 1f,
    val effectiveZoomRatio: Float = 1f,
    val activeZoomKind: ActiveZoomKind = ActiveZoomKind.OPTICAL,
    val effectiveEquivalentFocalMm: Float? = null,
    val sceneTelemetry: SceneTelemetrySnapshot = SceneTelemetrySnapshot(),
    val selectionReason: String = ""
)

/**
 * Hardware-backed manual & quality controls applied strictly when supported by the selected lens.
 */
@Immutable
data class ManualCameraControls(
    val exposureIndex: Int = 0,
    val manualFocusNormalized: Float? = null, // null = Continuous AF; 0f = infinity, 1f = closest focus
    val manualIso: Int? = null,               // null = Auto AE
    val manualExposureTimeNs: Long? = null,   // null = Auto AE
    val awbMode: Int = CaptureRequest.CONTROL_AWB_MODE_AUTO,
    val oisEnabled: Boolean = true,
    val captureRawDng: Boolean = false,
    val preferHeif: Boolean = false,
    val useMaxResolutionMode: Boolean = false,
    val selectedOpticalFocalLengthMm: Float? = null // Only for true VARIABLE_OPTICAL_ZOOM lenses
) {
    val isManualExposureActive: Boolean
        get() = manualIso != null || manualExposureTimeNs != null

    val hasCustomProSettings: Boolean
        get() = exposureIndex != 0 ||
            manualFocusNormalized != null ||
            manualIso != null ||
            manualExposureTimeNs != null ||
            awbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO ||
            captureRawDng ||
            preferHeif
}

/**
 * Lightweight in-memory bridge sharing the latest discovered [DeviceHardwareProfile],
 * active [PhysicalCameraLens], live [LensVerificationState], and runtime session errors
 * between the active camera session and the Settings Camera Hardware Diagnostics screen.
 */
class CameraHardwareStateStore {
    private val _hardwareProfile = kotlinx.coroutines.flow.MutableStateFlow<DeviceHardwareProfile?>(null)
    val hardwareProfile: kotlinx.coroutines.flow.StateFlow<DeviceHardwareProfile?> = _hardwareProfile

    private val _activeLens = kotlinx.coroutines.flow.MutableStateFlow<PhysicalCameraLens?>(null)
    val activeLens: kotlinx.coroutines.flow.StateFlow<PhysicalCameraLens?> = _activeLens

    private val _verificationState = kotlinx.coroutines.flow.MutableStateFlow<LensVerificationState?>(null)
    val verificationState: kotlinx.coroutines.flow.StateFlow<LensVerificationState?> = _verificationState

    private val _sessionErrors = kotlinx.coroutines.flow.MutableStateFlow<List<CameraSessionErrorRecord>>(emptyList())
    val sessionErrors: kotlinx.coroutines.flow.StateFlow<List<CameraSessionErrorRecord>> = _sessionErrors

    private val _zoomMode = kotlinx.coroutines.flow.MutableStateFlow(CameraZoomMode.SMART_HYBRID)
    val zoomMode: kotlinx.coroutines.flow.StateFlow<CameraZoomMode> = _zoomMode

    private val _zoomDecision = kotlinx.coroutines.flow.MutableStateFlow<HybridZoomDecision?>(null)
    val zoomDecision: kotlinx.coroutines.flow.StateFlow<HybridZoomDecision?> = _zoomDecision

    private val _lastFlashDiagnostics = kotlinx.coroutines.flow.MutableStateFlow<FlashCaptureDiagnostics?>(null)
    val lastFlashDiagnostics: kotlinx.coroutines.flow.StateFlow<FlashCaptureDiagnostics?> = _lastFlashDiagnostics

    fun updateProfile(profile: DeviceHardwareProfile) {
        _hardwareProfile.value = profile
    }

    fun updateActiveLens(lens: PhysicalCameraLens?) {
        _activeLens.value = lens
    }

    fun updateVerification(state: LensVerificationState?) {
        _verificationState.value = state
    }

    fun updateZoomMode(mode: CameraZoomMode) {
        _zoomMode.value = mode
    }

    fun updateZoomDecision(decision: HybridZoomDecision?) {
        _zoomDecision.value = decision
    }

    fun updateFlashDiagnostics(diagnostics: FlashCaptureDiagnostics?) {
        _lastFlashDiagnostics.value = diagnostics
    }

    fun recordSessionError(cameraId: String, lensSummary: String, message: String) {
        val entry = CameraSessionErrorRecord(
            cameraId = cameraId,
            lensSummary = lensSummary,
            message = message
        )
        _sessionErrors.value = (listOf(entry) + _sessionErrors.value).take(20)
    }

    fun clearSessionErrors() {
        _sessionErrors.value = emptyList()
    }
}

