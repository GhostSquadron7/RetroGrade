package com.example.camera

import android.graphics.Rect
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dedicated Physical Camera Verification Engine.
 *
 * Inspects real-time Camera2 [CaptureResult] and still-capture [TotalCaptureResult] metadata
 * to guarantee that the requested physical sensor is genuinely active, detect silent low-light
 * or close-focus fallbacks to the primary wide camera, verify that no hidden digital cropping is
 * imitating optical magnification, and stamp accurate optical EXIF metadata onto captured files.
 */
object PhysicalCameraVerifier {

    private const val FOCAL_LENGTH_TOLERANCE_RATIO = 0.06f
    private const val MAX_ALLOWED_HARDWARE_CROP_RATIO = 1.08f

    /**
     * Evaluates a live Camera2 [CaptureResult] against the requested [PhysicalCameraLens].
     */
    fun verifyCaptureResult(
        requestedLens: PhysicalCameraLens,
        result: CaptureResult,
        activeArraySize: Rect?
    ): LensVerificationState {
        val activePhysicalId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
            }.getOrNull()
        } else {
            null
        }
        val reportedFocal = runCatching { result.get(CaptureResult.LENS_FOCAL_LENGTH) }.getOrNull()
        val cropRegion = runCatching { result.get(CaptureResult.SCALER_CROP_REGION) }.getOrNull()
        val zoomRatio = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { result.get(CaptureResult.CONTROL_ZOOM_RATIO) }.getOrNull()
        } else {
            null
        }

        return evaluateTelemetry(
            requestedLens = requestedLens,
            activePhysicalId = activePhysicalId,
            reportedFocalLengthMm = reportedFocal,
            cropRegion = cropRegion,
            activeArraySize = activeArraySize,
            reportedZoomRatio = zoomRatio
        )
    }

    /**
     * Pure deterministic verification evaluator — also used directly by unit tests to validate
     * genuine physical locking, silent low-light fallbacks, and unauthorized digital cropping.
     */
    fun evaluateTelemetry(
        requestedLens: PhysicalCameraLens,
        activePhysicalId: String?,
        reportedFocalLengthMm: Float?,
        cropRegion: Rect?,
        activeArraySize: Rect?,
        reportedZoomRatio: Float?
    ): LensVerificationState {
        val cropRatio = computeCropRatio(cropRegion, activeArraySize)

        // 1. Check active physical ID mismatch (classic OEM silent low-light/macro fallback)
        val hasActiveIdTelemetry = !activePhysicalId.isNullOrBlank()
        val physicalIdMatches = if (hasActiveIdTelemetry) {
            activePhysicalId == requestedLens.physicalCameraId
        } else {
            requestedLens.routingMode == CameraRoutingMode.DIRECT_PHYSICAL ||
                requestedLens.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM
        }

        // 2. Check reported physical focal length matches one of the requested lens's native focal lengths
        val focalMatches = if (reportedFocalLengthMm != null && reportedFocalLengthMm > 0.1f) {
            requestedLens.focalLengthsMm.any { expected ->
                abs(reportedFocalLengthMm - expected) <= (expected * FOCAL_LENGTH_TOLERANCE_RATIO).coerceAtLeast(0.15f)
            }
        } else {
            true
        }

        // 3. Check for unauthorized digital crop simulating optical zoom
        val digitalCropDetected = when (requestedLens.routingMode) {
            CameraRoutingMode.DIRECT_PHYSICAL,
            CameraRoutingMode.LOGICAL_PHYSICAL_STREAM -> {
                cropRatio > MAX_ALLOWED_HARDWARE_CROP_RATIO ||
                    (reportedZoomRatio != null && reportedZoomRatio > MAX_ALLOWED_HARDWARE_CROP_RATIO)
            }
            CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED -> {
                // In logical zoom switching, if physicalId mismatched, the HAL is digitally cropping the wide sensor!
                !physicalIdMatches
            }
            CameraRoutingMode.UNAVAILABLE -> true
        }

        val silentFallbackDetected = (hasActiveIdTelemetry && !physicalIdMatches) || !focalMatches

        val isVerifiedActive = physicalIdMatches && focalMatches && !digitalCropDetected &&
            requestedLens.verificationStatus.isAllowedInStrictHardwareMode

        val effectiveStatus = when {
            !isVerifiedActive && silentFallbackDetected -> LensVerificationStatus.UNVERIFIED_LENS
            !isVerifiedActive && digitalCropDetected -> LensVerificationStatus.UNVERIFIED_LENS
            else -> requestedLens.verificationStatus
        }

        val detail = when {
            silentFallbackDetected && hasActiveIdTelemetry ->
                "Sensor switched to ID $activePhysicalId (expected ${requestedLens.physicalCameraId}) — optical telephoto fallback detected"
            silentFallbackDetected && reportedFocalLengthMm != null ->
                String.format(
                    Locale.US,
                    "Focal mismatch: active %.2fmm vs expected %.2fmm",
                    reportedFocalLengthMm,
                    requestedLens.primaryFocalLengthMm
                )
            digitalCropDetected ->
                String.format(Locale.US, "Digital crop detected (%.2f×) — blocked in strict optical mode", cropRatio)
            isVerifiedActive ->
                buildString {
                    append("Physical ID ${activePhysicalId ?: requestedLens.physicalCameraId} verified")
                    if (reportedFocalLengthMm != null) {
                        append(String.format(Locale.US, " • %.2fmm", reportedFocalLengthMm))
                    }
                    requestedLens.equivalentFocalLengthMm?.let { eq ->
                        append(" (${eq.roundToInt()}mm eq)")
                    }
                }
            else -> "Awaiting physical sensor verification"
        }

        return LensVerificationState(
            requestedLensId = requestedLens.id,
            requestedPhysicalId = requestedLens.physicalCameraId,
            activePhysicalId = activePhysicalId ?: if (requestedLens.routingMode == CameraRoutingMode.DIRECT_PHYSICAL) {
                requestedLens.physicalCameraId
            } else {
                null
            },
            reportedFocalLengthMm = reportedFocalLengthMm,
            reportedCropRatio = cropRatio,
            isVerifiedActive = isVerifiedActive,
            silentFallbackDetected = silentFallbackDetected,
            status = effectiveStatus,
            detailMessage = detail
        )
    }

    fun computeCropRatio(cropRegion: Rect?, activeArraySize: Rect?): Float {
        if (cropRegion == null || activeArraySize == null) return 1f
        val cw = cropRegion.width()
        val ch = cropRegion.height()
        val aw = activeArraySize.width()
        val ah = activeArraySize.height()
        if (cw <= 0 || ch <= 0 || aw <= 0 || ah <= 0) return 1f
        val rw = aw.toFloat() / cw.toFloat()
        val rh = ah.toFloat() / ch.toFloat()
        // Minor aspect-ratio framing crops only one dimension; optical/digital zoom crops BOTH dimensions
        return minOf(rw, rh).coerceAtLeast(1f)
    }

    /**
     * Stamps verified Camera2 optical and exposure EXIF metadata onto the captured JPEG file.
     *
     * Preserves the HAL's existing EXIF orientation whenever present (since modern OEM HALs
     * physically rotate JPEG pixels according to [CaptureRequest.JPEG_ORIENTATION] and write
     * ORIENTATION_NORMAL) so photographs are never double-rotated on decode.
     */
    fun stampVerifiedExif(
        file: File,
        lens: PhysicalCameraLens,
        captureResult: TotalCaptureResult?,
        jpegRotationDegrees: Int,
        mirrorHorizontal: Boolean,
        verificationState: LensVerificationState
    ) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)

            val existingOrientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
            val resolvedOrientation = resolveExifOrientation(
                existingHalOrientation = existingOrientation,
                jpegRotationDegrees = jpegRotationDegrees,
                mirrorHorizontal = mirrorHorizontal
            )
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, resolvedOrientation.toString())

            if (Build.MANUFACTURER.isNotBlank()) {
                exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            }
            if (Build.MODEL.isNotBlank()) {
                exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            }
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "RetroGrade Native Camera2")

            val focalMm = captureResult?.get(CaptureResult.LENS_FOCAL_LENGTH) ?: lens.primaryFocalLengthMm
            if (focalMm > 0.1f) {
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(focalMm * 1000f).roundToInt()}/1000")
            }
            lens.equivalentFocalLengthMm?.let { eq ->
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, eq.roundToInt().toString())
            }

            val aperture = captureResult?.get(CaptureResult.LENS_APERTURE) ?: lens.capabilities.maxAperture
            if (aperture != null && aperture > 0.5f) {
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", aperture))
            }

            val exposureNs = captureResult?.get(CaptureResult.SENSOR_EXPOSURE_TIME)
            if (exposureNs != null && exposureNs > 0L) {
                val seconds = exposureNs.toDouble() / 1_000_000_000.0
                exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.6f", seconds))
            }

            val iso = captureResult?.get(CaptureResult.SENSOR_SENSITIVITY)
            if (iso != null && iso > 0) {
                exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, iso.toString())
            }

            val comment = buildString {
                append("RetroGrade Physical Lens=${lens.physicalCameraId}")
                append(" (${lens.lensType.displayName}, ${lens.magnificationLabel})")
                append(" | Status=${verificationState.status.label}")
                if (verificationState.silentFallbackDetected) {
                    append(" | Notice=SensorFallbackDetected")
                }
            }
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, comment)
            exif.saveAttributes()
        }
    }

    /**
     * Resolves the final EXIF orientation without double-rotating HAL-rotated JPEGs.
     * - When the HAL wrote a valid orientation (e.g., ORIENTATION_NORMAL after physically rotating
     *   pixels, or ORIENTATION_ROTATE_90 when storing unrotated sensor pixels), preserve it and
     *   only compose [mirrorHorizontal] when requested.
     * - Only fall back to [jpegRotationDegrees] when the HAL omitted EXIF orientation entirely.
     */
    fun resolveExifOrientation(
        existingHalOrientation: Int,
        jpegRotationDegrees: Int,
        mirrorHorizontal: Boolean
    ): Int {
        val base = if (existingHalOrientation != ExifInterface.ORIENTATION_UNDEFINED) {
            existingHalOrientation
        } else {
            when (((jpegRotationDegrees % 360) + 360) % 360) {
                90 -> ExifInterface.ORIENTATION_ROTATE_90
                180 -> ExifInterface.ORIENTATION_ROTATE_180
                270 -> ExifInterface.ORIENTATION_ROTATE_270
                else -> ExifInterface.ORIENTATION_NORMAL
            }
        }
        if (!mirrorHorizontal) return base
        return when (base) {
            ExifInterface.ORIENTATION_NORMAL -> ExifInterface.ORIENTATION_FLIP_HORIZONTAL
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifInterface.ORIENTATION_NORMAL
            ExifInterface.ORIENTATION_ROTATE_180 -> ExifInterface.ORIENTATION_FLIP_VERTICAL
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifInterface.ORIENTATION_ROTATE_180
            ExifInterface.ORIENTATION_ROTATE_90 -> ExifInterface.ORIENTATION_TRANSPOSE
            ExifInterface.ORIENTATION_TRANSPOSE -> ExifInterface.ORIENTATION_ROTATE_90
            ExifInterface.ORIENTATION_ROTATE_270 -> ExifInterface.ORIENTATION_TRANSVERSE
            ExifInterface.ORIENTATION_TRANSVERSE -> ExifInterface.ORIENTATION_ROTATE_270
            else -> ExifInterface.ORIENTATION_FLIP_HORIZONTAL
        }
    }

    /**
     * Copies camera/optical EXIF metadata from [sourceFile] onto an upright rendered JPEG [destFile],
     * always writing [ExifInterface.ORIENTATION_NORMAL] because rendered bitmaps are already upright.
     */
    fun copyCameraExifMetadata(sourceFile: File, destFile: File) {
        if (!sourceFile.exists() || !destFile.exists()) return
        runCatching {
            val src = ExifInterface(sourceFile.absolutePath)
            val dst = ExifInterface(destFile.absolutePath)
            val tagsToCopy = listOf(
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_USER_COMMENT
            )
            for (tag in tagsToCopy) {
                val value = src.getAttribute(tag)
                if (!value.isNullOrBlank()) {
                    dst.setAttribute(tag, value)
                }
            }
            dst.setAttribute(ExifInterface.TAG_SOFTWARE, "RetroGrade Instant Camera")
            dst.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            dst.saveAttributes()
        }
    }
}
