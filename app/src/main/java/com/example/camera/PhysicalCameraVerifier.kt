package com.example.camera

import android.graphics.Rect
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.example.imaging.ImageOrientationNormalizer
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

    private const val LOW_LIGHT_ISO_THRESHOLD = 1600
    private const val LOW_LIGHT_EXPOSURE_NS_THRESHOLD = 33_000_000L // ~1/30s
    private const val CLOSE_FOCUS_DIOPTERS_THRESHOLD = 2.0f // <= 50cm

    /**
     * Evaluates a live Camera2 [CaptureResult] against the requested [PhysicalCameraLens]
     * and active [CameraZoomMode].
     */
    fun verifyCaptureResult(
        requestedLens: PhysicalCameraLens,
        result: CaptureResult,
        activeArraySize: Rect?,
        zoomMode: CameraZoomMode = CameraZoomMode.OPTICAL_ONLY,
        requestedOverallZoom: Float = requestedLens.opticalMagnification,
        sensorRelativeZoom: Float = 1f,
        useLogicalZoom: Boolean = requestedLens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
        selectionReason: String = ""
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
        val iso = runCatching { result.get(CaptureResult.SENSOR_SENSITIVITY) }.getOrNull()
        val exposureTimeNs = runCatching { result.get(CaptureResult.SENSOR_EXPOSURE_TIME) }.getOrNull()
        val focusDiopters = runCatching { result.get(CaptureResult.LENS_FOCUS_DISTANCE) }.getOrNull()

        val sceneTelemetry = SceneTelemetrySnapshot(
            iso = iso,
            exposureTimeNs = exposureTimeNs,
            focusDistanceDiopters = focusDiopters,
            isLowLight = (iso != null && iso >= LOW_LIGHT_ISO_THRESHOLD) ||
                (exposureTimeNs != null && exposureTimeNs >= LOW_LIGHT_EXPOSURE_NS_THRESHOLD),
            isCloseFocus = focusDiopters != null && focusDiopters >= CLOSE_FOCUS_DIOPTERS_THRESHOLD
        )

        return evaluateTelemetry(
            requestedLens = requestedLens,
            activePhysicalId = activePhysicalId,
            reportedFocalLengthMm = reportedFocal,
            cropRegion = cropRegion,
            activeArraySize = activeArraySize,
            reportedZoomRatio = zoomRatio,
            zoomMode = zoomMode,
            requestedOverallZoom = requestedOverallZoom,
            sensorRelativeZoom = sensorRelativeZoom,
            useLogicalZoom = useLogicalZoom,
            sceneTelemetry = sceneTelemetry,
            selectionReason = selectionReason
        )
    }

    /**
     * Pure deterministic verification evaluator — also used directly by unit tests to validate
     * genuine physical locking, silent low-light fallbacks, unauthorized digital cropping in
     * Optical Only mode, and transparent optical/hybrid/digital/hardware-managed classification
     * in Smart Hybrid Zoom mode.
     */
    fun evaluateTelemetry(
        requestedLens: PhysicalCameraLens,
        activePhysicalId: String?,
        reportedFocalLengthMm: Float?,
        cropRegion: Rect?,
        activeArraySize: Rect?,
        reportedZoomRatio: Float?,
        zoomMode: CameraZoomMode = CameraZoomMode.OPTICAL_ONLY,
        requestedOverallZoom: Float = requestedLens.opticalMagnification,
        sensorRelativeZoom: Float = 1f,
        useLogicalZoom: Boolean = requestedLens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
        sceneTelemetry: SceneTelemetrySnapshot = SceneTelemetrySnapshot(),
        selectionReason: String = ""
    ): LensVerificationState {
        val cropRatio = computeCropRatio(cropRegion, activeArraySize)
        val hasActiveIdTelemetry = !activePhysicalId.isNullOrBlank()
        val physicalIdMatches = if (hasActiveIdTelemetry) {
            activePhysicalId == requestedLens.physicalCameraId
        } else {
            requestedLens.routingMode == CameraRoutingMode.DIRECT_PHYSICAL ||
                requestedLens.routingMode == CameraRoutingMode.LOGICAL_PHYSICAL_STREAM
        }

        val focalMatches = if (reportedFocalLengthMm != null && reportedFocalLengthMm > 0.1f) {
            requestedLens.focalLengthsMm.any { expected ->
                abs(reportedFocalLengthMm - expected) <= (expected * FOCAL_LENGTH_TOLERANCE_RATIO).coerceAtLeast(0.15f)
            }
        } else {
            true
        }

        val observedSensorZoom = when {
            reportedZoomRatio != null && reportedZoomRatio.isFinite() && reportedZoomRatio > 0.1f -> {
                if (useLogicalZoom) {
                    (reportedZoomRatio / requestedLens.opticalMagnification.coerceAtLeast(0.25f)).coerceAtLeast(1f)
                } else {
                    maxOf(reportedZoomRatio, cropRatio)
                }
            }
            else -> cropRatio
        }

        val effectiveOverallZoom = when {
            useLogicalZoom && reportedZoomRatio != null && reportedZoomRatio.isFinite() && reportedZoomRatio > 0.1f ->
                reportedZoomRatio
            zoomMode == CameraZoomMode.OPTICAL_ONLY ->
                requestedLens.opticalMagnification
            else ->
                requestedLens.opticalMagnification * maxOf(observedSensorZoom, sensorRelativeZoom).coerceAtLeast(1f)
        }

        val effectiveEqFocalMm = requestedLens.equivalentFocalLengthMm?.let { nativeEq ->
            val relFactor = if (useLogicalZoom && requestedLens.opticalMagnification > 0.1f) {
                (effectiveOverallZoom / requestedLens.opticalMagnification).coerceAtLeast(0.5f)
            } else {
                maxOf(observedSensorZoom, sensorRelativeZoom, 1f)
            }
            nativeEq * relFactor
        }

        val silentFallbackDetected = (hasActiveIdTelemetry && !physicalIdMatches) ||
            (!useLogicalZoom && !focalMatches)

        if (zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            val digitalCropDetected = when (requestedLens.routingMode) {
                CameraRoutingMode.DIRECT_PHYSICAL,
                CameraRoutingMode.LOGICAL_PHYSICAL_STREAM -> {
                    cropRatio > MAX_ALLOWED_HARDWARE_CROP_RATIO ||
                        (reportedZoomRatio != null && reportedZoomRatio > MAX_ALLOWED_HARDWARE_CROP_RATIO)
                }
                CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED -> !physicalIdMatches
                CameraRoutingMode.UNAVAILABLE -> true
            }

            val isVerifiedActive = physicalIdMatches && focalMatches && !digitalCropDetected &&
                requestedLens.verificationStatus.isAllowedInStrictHardwareMode

            val effectiveStatus = when {
                !isVerifiedActive && silentFallbackDetected -> LensVerificationStatus.UNVERIFIED_LENS
                !isVerifiedActive && digitalCropDetected -> LensVerificationStatus.UNVERIFIED_LENS
                else -> requestedLens.verificationStatus
            }

            val activeKind = when {
                isVerifiedActive -> ActiveZoomKind.OPTICAL
                digitalCropDetected -> ActiveZoomKind.DIGITAL
                else -> ActiveZoomKind.UNVERIFIED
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
                detailMessage = detail,
                requestedZoomRatio = requestedLens.opticalMagnification,
                effectiveZoomRatio = effectiveOverallZoom,
                activeZoomKind = activeKind,
                effectiveEquivalentFocalMm = requestedLens.equivalentFocalLengthMm,
                sceneTelemetry = sceneTelemetry,
                selectionReason = selectionReason
            )
        }

        // SMART_HYBRID verification: transparently classify Optical vs Hybrid vs Digital vs Hardware-Managed
        val isNativeOpticalRange = observedSensorZoom <= MAX_ALLOWED_HARDWARE_CROP_RATIO &&
            sensorRelativeZoom <= MAX_ALLOWED_HARDWARE_CROP_RATIO

        val activeZoomKind = when {
            useLogicalZoom && !hasActiveIdTelemetry -> ActiveZoomKind.HARDWARE_MANAGED
            silentFallbackDetected && !useLogicalZoom -> ActiveZoomKind.UNVERIFIED
            isNativeOpticalRange && physicalIdMatches && focalMatches -> ActiveZoomKind.OPTICAL
            requestedLens.opticalMagnification > 1.15f || requestedLens.opticalMagnification < 0.90f || useLogicalZoom ->
                ActiveZoomKind.HYBRID
            else -> ActiveZoomKind.DIGITAL
        }

        val isVerifiedActive = when (activeZoomKind) {
            ActiveZoomKind.OPTICAL,
            ActiveZoomKind.HYBRID,
            ActiveZoomKind.DIGITAL -> requestedLens.verificationStatus.isAllowedInStrictHardwareMode && !silentFallbackDetected
            ActiveZoomKind.HARDWARE_MANAGED -> requestedLens.verificationStatus.isAllowedInStrictHardwareMode
            ActiveZoomKind.UNVERIFIED -> false
        }

        val detail = buildString {
            append(activeZoomKind.displayLabel)
            append(" • ")
            append(HybridZoomEngine.formatLiveMagnification(effectiveOverallZoom))
            val physLabel = activePhysicalId ?: if (requestedLens.routingMode == CameraRoutingMode.DIRECT_PHYSICAL) {
                requestedLens.physicalCameraId
            } else {
                null
            }
            if (physLabel != null) {
                append(" (ID $physLabel)")
            } else if (activeZoomKind == ActiveZoomKind.HARDWARE_MANAGED) {
                append(" (HAL-managed)")
            }
            if (effectiveEqFocalMm != null) {
                append(" • ")
                append(
                    HybridZoomEngine.formatFocalLengthLabel(
                        effectiveEqMm = effectiveEqFocalMm,
                        isNativeOptical = activeZoomKind == ActiveZoomKind.OPTICAL
                    )
                )
            }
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
            reportedCropRatio = observedSensorZoom,
            isVerifiedActive = isVerifiedActive,
            silentFallbackDetected = silentFallbackDetected && !useLogicalZoom,
            status = if (isVerifiedActive) requestedLens.verificationStatus else LensVerificationStatus.UNVERIFIED_LENS,
            detailMessage = detail,
            requestedZoomRatio = requestedOverallZoom,
            effectiveZoomRatio = effectiveOverallZoom,
            activeZoomKind = activeZoomKind,
            effectiveEquivalentFocalMm = effectiveEqFocalMm,
            sceneTelemetry = sceneTelemetry,
            selectionReason = selectionReason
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
     * Reconciles raw JPEG pixel dimensions against the configured sensor buffer size, HAL EXIF
     * tag, and [CaptureResult.JPEG_ORIENTATION] via [ImageOrientationNormalizer] so HALs that
     * physically rotate pixels (Emulator, Pixel, Samsung, etc.) are NEVER double-rotated, while
     * HALs that emit unrotated sensor pixels always receive the accurate rotation tag.
     */
    fun stampVerifiedExif(
        file: File,
        lens: PhysicalCameraLens,
        captureResult: TotalCaptureResult?,
        jpegRotationDegrees: Int,
        mirrorHorizontal: Boolean,
        verificationState: LensVerificationState,
        sensorBufferSize: Size? = null,
        rawPixelDimensions: Pair<Int, Int>? = null
    ) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)

            val existingOrientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
            val resolvedRawDims = rawPixelDimensions ?: ImageOrientationNormalizer.readRawImageDimensions(file)
            val reportedJpegOrientation = captureResult?.get(CaptureResult.JPEG_ORIENTATION)
            val resolvedOrientation = resolveExifOrientation(
                existingHalOrientation = existingOrientation,
                jpegRotationDegrees = jpegRotationDegrees,
                mirrorHorizontal = mirrorHorizontal,
                rawPixelWidth = resolvedRawDims?.first ?: 0,
                rawPixelHeight = resolvedRawDims?.second ?: 0,
                sensorBufferWidth = sensorBufferSize?.width ?: 0,
                sensorBufferHeight = sensorBufferSize?.height ?: 0,
                reportedJpegOrientation = reportedJpegOrientation
            )
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, resolvedOrientation.toString())
            runCatching {
                android.util.Log.i(
                    "RetroGradeCamera2",
                    "EXIF orientation resolved | lens=${lens.physicalCameraId} reqRot=$jpegRotationDegrees " +
                        "repRot=$reportedJpegOrientation sensorBuf=${sensorBufferSize?.width}x${sensorBufferSize?.height} " +
                        "rawPx=${resolvedRawDims?.first}x${resolvedRawDims?.second} halExif=$existingOrientation " +
                        "mirror=$mirrorHorizontal -> finalExif=$resolvedOrientation"
                )
            }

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
            if (verificationState.reportedCropRatio > 1.02f &&
                verificationState.activeZoomKind != ActiveZoomKind.OPTICAL
            ) {
                exif.setAttribute(
                    ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
                    String.format(Locale.US, "%.2f", verificationState.reportedCropRatio)
                )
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
                append(" | Zoom=${HybridZoomEngine.formatLiveMagnification(verificationState.effectiveZoomRatio)}")
                append(" [${verificationState.activeZoomKind.displayLabel}]")
                append(" | Status=${verificationState.status.label}")
                if (verificationState.silentFallbackDetected) {
                    append(" | Notice=SensorFallbackDetected")
                }
            }
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, comment)
            exif.saveAttributes()
        }.onFailure { err ->
            runCatching {
                android.util.Log.w("RetroGradeCamera2", "stampVerifiedExif failed: ${err.message}")
            }
        }
    }

    /**
     * Resolves the final EXIF orientation without double-rotating HAL-rotated JPEGs.
     * Delegates to [ImageOrientationNormalizer.resolveCapturedJpegExifOrientation] using raw JPEG
     * pixel dimensions and sensor buffer size when available.
     */
    fun resolveExifOrientation(
        existingHalOrientation: Int,
        jpegRotationDegrees: Int,
        mirrorHorizontal: Boolean,
        rawPixelWidth: Int = 0,
        rawPixelHeight: Int = 0,
        sensorBufferWidth: Int = 0,
        sensorBufferHeight: Int = 0,
        reportedJpegOrientation: Int? = null
    ): Int = ImageOrientationNormalizer.resolveCapturedJpegExifOrientation(
        rawPixelWidth = rawPixelWidth,
        rawPixelHeight = rawPixelHeight,
        sensorBufferWidth = sensorBufferWidth,
        sensorBufferHeight = sensorBufferHeight,
        existingHalOrientation = existingHalOrientation,
        requestedJpegRotationDegrees = jpegRotationDegrees,
        reportedJpegOrientation = reportedJpegOrientation,
        mirrorHorizontal = mirrorHorizontal
    )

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
                ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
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
