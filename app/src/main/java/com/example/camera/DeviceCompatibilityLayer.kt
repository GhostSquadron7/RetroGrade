package com.example.camera

import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.util.Range
import android.util.Size
import com.example.performance.EffectivePerformanceProfile
import java.util.Locale
import kotlin.math.abs

/**
 * Manufacturer-independent hardware compatibility layer adapting automatically to
 * Qualcomm Snapdragon, MediaTek Dimensity/Helio, Samsung Exynos, Google Tensor, UNISOC,
 * and other Android SoCs across API levels, HAL implementations, and performance tiers.
 *
 * Uses strictly public Android Camera2 APIs — never requires root, hidden APIs, or
 * hardcoded device models.
 */
object DeviceCompatibilityLayer {

    fun detectSocName(): String {
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.orEmpty().trim()
        } else {
            ""
        }
        val socMfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.orEmpty().trim()
        } else {
            ""
        }
        return when {
            socModel.isNotBlank() && socMfg.isNotBlank() &&
                !socModel.equals("unknown", ignoreCase = true) -> "$socMfg $socModel"
            socModel.isNotBlank() && !socModel.equals("unknown", ignoreCase = true) -> socModel
            Build.HARDWARE.isNotBlank() -> Build.HARDWARE
            else -> Build.BOARD.ifBlank { "Unknown SoC" }
        }
    }

    fun detectChipsetFamily(
        socName: String = detectSocName(),
        hardware: String = Build.HARDWARE,
        board: String = Build.BOARD,
        manufacturer: String = Build.MANUFACTURER
    ): ChipsetFamily {
        val combined = "$socName $hardware $board".lowercase(Locale.US)
        return when {
            combined.contains("qcom") ||
                combined.contains("qualcomm") ||
                combined.contains("snapdragon") ||
                combined.contains("sm8") ||
                combined.contains("sm7") ||
                combined.contains("sm6") ||
                combined.contains("sdm") ||
                combined.contains("msm") ||
                combined.contains("kalama") ||
                combined.contains("pineapple") ||
                combined.contains("sun") ||
                combined.contains("taro") -> ChipsetFamily.QUALCOMM_SNAPDRAGON

            combined.contains("tensor") ||
                combined.contains("gs101") ||
                combined.contains("gs201") ||
                combined.contains("zuma") ||
                combined.contains("komodo") ||
                combined.contains("laguna") ||
                (manufacturer.equals("Google", ignoreCase = true) &&
                    (combined.contains("slider") || combined.contains("whitechapel"))) -> ChipsetFamily.GOOGLE_TENSOR

            combined.contains("exynos") ||
                combined.contains("s5e") ||
                combined.contains("universal") ||
                combined.contains("erd") -> ChipsetFamily.SAMSUNG_EXYNOS

            combined.contains("mediatek") ||
                combined.contains("dimensity") ||
                combined.contains("helio") ||
                combined.contains("mt6") ||
                combined.contains("mt8") -> ChipsetFamily.MEDIATEK_DIMENSITY_HELIO

            combined.contains("unisoc") ||
                combined.contains("sprd") ||
                combined.contains("ums") ||
                combined.contains("sc98") ||
                combined.contains("t6") -> ChipsetFamily.UNISOC

            else -> ChipsetFamily.OTHER
        }
    }

    /**
     * Returns true when `OutputConfiguration.setPhysicalCameraId()` + `SessionConfiguration`
     * can be safely attempted on this Android API level and Camera2 hardware tier.
     */
    fun supportsPhysicalStreamRouting(sdkInt: Int = Build.VERSION.SDK_INT, hardwareLevel: Int): Boolean {
        if (sdkInt < Build.VERSION_CODES.P) return false
        return hardwareLevel != CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
    }

    /**
     * Returns true when `CaptureRequest.CONTROL_ZOOM_RATIO` (API 30+) and
     * `CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID` (API 29+) are available for
     * verified logical-camera optical switching when direct physical streams are restricted.
     */
    fun supportsVerifiedLogicalZoomSwitching(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        return sdkInt >= Build.VERSION_CODES.R
    }

    /**
     * Selects an optimal preview resolution dynamically tailored to device performance & thermals,
     * while remaining completely independent of full-resolution still capture quality.
     */
    fun selectOptimalPreviewSize(
        availableSizes: List<Size>,
        profile: EffectivePerformanceProfile,
        targetAspectRatio: Float = 4f / 3f
    ): Size {
        if (availableSizes.isEmpty()) return Size(1280, 960)

        val maxLongEdge = when (profile) {
            EffectivePerformanceProfile.LOW_MEMORY -> 1080
            EffectivePerformanceProfile.BALANCED -> 1440
            EffectivePerformanceProfile.PERFORMANCE -> 1920
        }
        val preferredLongEdge = when (profile) {
            EffectivePerformanceProfile.LOW_MEMORY -> 960
            EffectivePerformanceProfile.BALANCED -> 1280
            EffectivePerformanceProfile.PERFORMANCE -> 1440
        }

        val capped = availableSizes.filter { maxOf(it.width, it.height) <= maxLongEdge }
            .ifEmpty { availableSizes }

        return capped.minWithOrNull(
            compareBy<Size>(
                { size ->
                    val long = maxOf(size.width, size.height).toFloat()
                    val short = minOf(size.width, size.height).coerceAtLeast(1).toFloat()
                    val aspectDiff = abs((long / short) - targetAspectRatio)
                    // Quantize aspect difference so closely matching 4:3/3:2 sizes win first
                    (aspectDiff * 10f).toInt()
                },
                { size ->
                    abs(maxOf(size.width, size.height) - preferredLongEdge)
                }
            )
        ) ?: availableSizes.first()
    }

    /**
     * Always selects the highest native sensor resolution available for still capture,
     * completely independent of preview resolution.
     */
    fun selectMaxStillCaptureSize(availableSizes: List<Size>): Size? {
        return availableSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
    }

    /**
     * Picks a smooth, thermally responsible preview FPS range (targeting 30 FPS or 60 FPS on
     * capable high-performance devices while avoiding fixed-60 FPS low-light underexposure).
     */
    fun selectOptimalFpsRange(
        availableRanges: List<Range<Int>>,
        profile: EffectivePerformanceProfile
    ): Range<Int>? {
        if (availableRanges.isEmpty()) return null

        val targetUpper = when (profile) {
            EffectivePerformanceProfile.PERFORMANCE -> 60
            EffectivePerformanceProfile.BALANCED -> 30
            EffectivePerformanceProfile.LOW_MEMORY -> 30
        }

        // Prefer adaptive ranges (e.g. 15..30 or 24..60) over rigid high-floor ranges so low light stays bright
        val matchingUpper = availableRanges.filter { it.upper == targetUpper }
        if (matchingUpper.isNotEmpty()) {
            return matchingUpper.minByOrNull { it.lower }
        }

        // Fallback to 30 FPS if 60 FPS isn't exposed
        val thirtyRanges = availableRanges.filter { it.upper == 30 }
        if (thirtyRanges.isNotEmpty()) {
            return thirtyRanges.minByOrNull { it.lower }
        }

        return availableRanges.maxByOrNull { it.upper }
    }

    /**
     * Generates transparent compatibility notes explaining actual runtime hardware capabilities
     * and any OEM/HAL restrictions discovered on this device.
     */
    fun buildCompatibilityNotes(
        sdkInt: Int,
        chipsetFamily: ChipsetFamily,
        allLenses: List<PhysicalCameraLens>,
        logicalMappings: List<LogicalCameraMapping>,
        isEmulator: Boolean
    ): List<String> = buildList {
        add("Strict Hardware-Only Optical Mode active: digital zoom simulation is disabled.")
        add("SoC architecture detected: ${chipsetFamily.displayName} (Android API $sdkInt).")

        if (isEmulator) {
            add("Emulator environment detected: exposing configured virtual or laptop webcam sensors.")
        }

        val hasLogicalMulti = logicalMappings.any { it.isLogicalMultiCamera }
        if (hasLogicalMulti && sdkInt >= Build.VERSION_CODES.P) {
            add("Camera2 Multi-Camera API active: physical stream routing and active-ID telemetry enabled.")
        } else if (sdkInt < Build.VERSION_CODES.P) {
            add("Android < 9 detected: using direct independently exposed Camera2 IDs.")
        }

        val restricted = allLenses.filter { it.verificationStatus == LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED }
        if (restricted.isNotEmpty()) {
            add("${restricted.size} auxiliary sensor(s) restricted or non-photographic on this HAL and excluded from optical selection.")
        }

        val unverified = allLenses.filter { it.verificationStatus == LensVerificationStatus.UNVERIFIED_LENS }
        if (unverified.isNotEmpty()) {
            add("${unverified.size} lens(es) lacked verifiable physical-ID telemetry and were hidden to guarantee true optical output.")
        }

        val logicalVerified = allLenses.filter { it.verificationStatus == LensVerificationStatus.LOGICAL_VERIFIED_OPTICAL_SWITCHING }
        if (logicalVerified.isNotEmpty()) {
            add("${logicalVerified.size} lens(es) use verified logical optical switching; active sensor ID is validated per frame.")
        }
    }

    fun mapHardwareLevel(level: Int?): String = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3 (Full + RAW/YUV Reprocessing)"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
        else -> "Standard"
    }

    fun shortHardwareLevel(level: Int?): String = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
        else -> "Standard"
    }

    fun hardwareLevelRank(level: Int?): Int = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> 5
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> 4
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> 3
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> 2
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> 1
        else -> 0
    }
}
