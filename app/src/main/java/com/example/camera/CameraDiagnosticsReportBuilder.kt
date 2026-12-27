package com.example.camera

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Generates transparent, shareable Camera2 Hardware Diagnostics reports for troubleshooting
 * and cross-manufacturer compatibility analysis.
 */
object CameraDiagnosticsReportBuilder {

    fun buildTextReport(
        profile: DeviceHardwareProfile,
        selectedLens: PhysicalCameraLens? = null,
        verificationState: LensVerificationState? = null,
        sessionErrors: List<CameraSessionErrorRecord> = emptyList()
    ): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date(profile.discoveredAtEpochMs))
        val errTimeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return buildString {
            appendLine("====================================================")
            appendLine("RETROGRADE — CAMERA HARDWARE DIAGNOSTIC REPORT")
            appendLine("====================================================")
            appendLine("Generated: $ts")
            appendLine(
                "Device Environment: ${
                    if (profile.isEmulator) "Android Emulator (Virtual Camera HAL)"
                    else "Physical Android Smartphone"
                }"
            )
            appendLine("Manufacturer: ${profile.manufacturer}")
            appendLine("Brand / Model: ${profile.brand} ${profile.model} (${profile.deviceName})")
            appendLine("Android Version: Android ${profile.androidVersionRelease} (API ${profile.sdkInt})")
            appendLine("SoC / Chipset: ${profile.socName} [${profile.chipsetFamily.displayName}]")
            appendLine("Camera2 Hardware Level: ${profile.highestHardwareLevelLabel}")
            appendLine("Accessible Top-Level Camera IDs: ${profile.accessibleCameraIds.joinToString(", ").ifEmpty { "None" }}")
            appendLine("Detected Logical Camera IDs: ${profile.logicalCameraIds.joinToString(", ").ifEmpty { "None" }}")
            appendLine("Detected Physical Camera IDs: ${profile.detectedPhysicalCameraIds.joinToString(", ").ifEmpty { "None" }}")
            appendLine(
                "Verified Rear Optical Zoom Ratios: ${
                    profile.verifiedRearLenses.joinToString(", ") { it.magnificationLabel }.ifEmpty { "None" }
                }"
            )
            appendLine(
                "Verified Front Optical Zoom Ratios: ${
                    profile.verifiedFrontLenses.joinToString(", ") { it.magnificationLabel }.ifEmpty { "None" }
                }"
            )
            appendLine(
                "Restricted / Inaccessible Lenses: ${
                    profile.restrictedOrInaccessibleLenses.joinToString(", ") {
                        "ID ${it.physicalCameraId} (${it.lensType.displayName})"
                    }.ifEmpty { "None" }
                }"
            )
            appendLine()

            appendLine("--- ACTIVE CAMERA SESSION ---")
            if (selectedLens != null) {
                appendLine("Selected Lens: ${selectedLens.summaryTitle} (Physical ID ${selectedLens.physicalCameraId}, Open ID ${selectedLens.openCameraId})")
                appendLine("Active Physical Camera ID: ${verificationState?.activePhysicalId ?: "Not reported by HAL"}")
                appendLine("Routing Mode: ${selectedLens.routingMode.label}")
                appendLine("Verification Status: ${(verificationState?.status ?: selectedLens.verificationStatus).label}")
                if (verificationState != null) {
                    appendLine("Live Telemetry: ${verificationState.detailMessage}")
                }
            } else {
                appendLine("Selected Lens: Not currently active")
            }
            appendLine()

            appendLine("--- LOGICAL TO PHYSICAL CAMERA MAPPINGS ---")
            if (profile.logicalMappings.isEmpty()) {
                appendLine("None detected.")
            } else {
                profile.logicalMappings.forEach { map ->
                    val kind = if (map.isLogicalMultiCamera) "Logical Multi-Camera" else "Standalone Camera"
                    val phys = if (map.physicalCameraIds.isEmpty()) "none exposed" else map.physicalCameraIds.joinToString(", ")
                    appendLine("• Camera ID ${map.logicalCameraId} [${map.facing.label}] — $kind (${map.hardwareLevelLabel})")
                    appendLine("    Physical IDs: $phys")
                    map.zoomRatioRangeLabel?.let { zr ->
                        appendLine("    Logical Zoom Ratio Range: $zr")
                    }
                }
            }
            appendLine()

            appendLine("--- DETECTED PHYSICAL LENSES (${profile.allLenses.size}) ---")
            if (profile.allLenses.isEmpty()) {
                appendLine("No cameras detected (check CAMERA permission).")
            } else {
                profile.allLenses.forEachIndexed { idx, lens ->
                    val focalText = if (lens.focalLengthsMm.isEmpty()) {
                        "Not reported by HAL"
                    } else {
                        lens.focalLengthsMm.joinToString(", ") { String.format(Locale.US, "%.2fmm", it) }
                    }
                    appendLine("${idx + 1}. ${lens.summaryTitle}")
                    appendLine("    Physical ID: ${lens.physicalCameraId} | Open ID: ${lens.openCameraId}${lens.logicalParentId?.let { " | Logical Parent: $it" } ?: ""}")
                    appendLine("    Facing: ${lens.facing.label} | Lens Type: ${lens.lensType.displayName} | Orientation: ${lens.sensorOrientation}°")
                    appendLine("    Verification Status: ${lens.verificationStatus.label}")
                    appendLine("    Routing Mode: ${lens.routingMode.label}")
                    appendLine("    Available Focal Length(s): $focalText")
                    appendLine("    35mm Equivalent Focal Length: ${lens.equivalentFocalLengthMm?.let { "${it.roundToInt()}mm" } ?: "Not calculable"}")
                    appendLine("    Native Optical Magnification: ${lens.magnificationLabel}")
                    appendLine(
                        "    Sensor Dimensions: ${
                            String.format(
                                Locale.US,
                                "%.2f × %.2f mm (diag %.2f mm)",
                                lens.sensorWidthMm,
                                lens.sensorHeightMm,
                                lens.sensorDiagonalMm
                            )
                        }"
                    )
                    lens.horizontalFovDeg?.let { fov ->
                        appendLine("    Horizontal FoV: ${String.format(Locale.US, "%.1f°", fov)}")
                    }
                    appendLine("    Max Still Resolution: ${lens.capabilities.maxJpegResolutionLabel}")
                    appendLine("    RAW (DNG) Support: ${if (lens.capabilities.supportsRawDng) "Yes (${lens.capabilities.maxRawSize})" else "No"}")
                    appendLine("    HEIF Support: ${if (lens.capabilities.supportsHeif) "Yes" else "No"}")
                    appendLine("    Optical Stabilization (OIS): ${if (lens.capabilities.supportsOis) "Yes" else "No"}")
                    appendLine("    Manual Sensor (ISO/Shutter): ${if (lens.capabilities.supportsManualSensor) "Yes" else "No"} | Manual Focus: ${if (lens.capabilities.supportsManualFocus) "Yes" else "No"}")
                    appendLine("    Flash Unit: ${if (lens.capabilities.hasFlashUnit) "Yes" else "No"} | Hardware Level: ${lens.hardwareLevelLabel}")
                    lens.restrictionReason?.let { reason ->
                        appendLine("    Restriction / Note: $reason")
                    }
                }
            }
            appendLine()

            appendLine("--- EXCLUDED / IGNORED CAMERAS (${profile.excludedCameras.size}) ---")
            if (profile.excludedCameras.isEmpty()) {
                appendLine("None — all detected cameras were included.")
            } else {
                profile.excludedCameras.forEach { excl ->
                    val parentPart = excl.logicalParentId?.let { " (Parent ID $it)" } ?: ""
                    appendLine("• Camera ID ${excl.cameraId} [${excl.facing.label}]$parentPart: ${excl.reason}")
                }
            }
            appendLine()

            appendLine("--- CAMERA SESSION CONFIGURATION ERRORS (${sessionErrors.size}) ---")
            if (sessionErrors.isEmpty()) {
                appendLine("No camera session configuration errors recorded.")
            } else {
                sessionErrors.forEach { err ->
                    val formattedTime = errTimeFmt.format(Date(err.timestampMs))
                    appendLine("• [$formattedTime] Camera ID ${err.cameraId} (${err.lensSummary}): ${err.message}")
                }
            }
            appendLine()

            appendLine("--- COMPATIBILITY NOTES ---")
            profile.compatibilityNotes.forEach { note ->
                appendLine("• $note")
            }
        }
    }

    /**
     * Writes the diagnostic report to `cache/exports/` and returns a FileProvider-backed share Intent.
     */
    fun createExportShareIntent(
        context: Context,
        profile: DeviceHardwareProfile,
        selectedLens: PhysicalCameraLens? = null,
        verificationState: LensVerificationState? = null,
        sessionErrors: List<CameraSessionErrorRecord> = emptyList()
    ): Intent? {
        return runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeModel = profile.model.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val reportFile = File(exportDir, "retrograde_camera_diagnostics_${safeModel}_$stamp.txt")
            reportFile.writeText(buildTextReport(profile, selectedLens, verificationState, sessionErrors))

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                reportFile
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "RetroGrade Camera Hardware Diagnostics (${profile.manufacturer} ${profile.model})")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrNull()
    }
}
