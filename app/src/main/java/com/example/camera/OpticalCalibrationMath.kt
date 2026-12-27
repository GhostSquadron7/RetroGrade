package com.example.camera

import android.view.Surface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * Pure optical geometry and calibration math for universal Android multi-camera devices.
 *
 * Guarantees that optical magnification is ALWAYS calculated from 35mm full-frame equivalent
 * focal lengths or calibrated field-of-view (accounting for differing physical sensor sizes),
 * NEVER from raw focal-length ratios alone.
 */
object OpticalCalibrationMath {

    /** Full-frame 35mm film diagonal: sqrt(36^2 + 24^2) = 43.266615 mm. */
    const val FULL_FRAME_DIAGONAL_MM = 43.266615f

    /**
     * Physical sensor diagonal in millimetres. Returns 0f if dimensions are invalid.
     */
    fun computeSensorDiagonalMm(sensorWidthMm: Float, sensorHeightMm: Float): Float {
        if (!sensorWidthMm.isFinite() || !sensorHeightMm.isFinite()) return 0f
        if (sensorWidthMm <= 0.1f || sensorHeightMm <= 0.1f) return 0f
        return hypot(sensorWidthMm.toDouble(), sensorHeightMm.toDouble()).toFloat()
    }

    /**
     * 35mm full-frame equivalent focal length accounting for the sensor's actual physical dimensions.
     */
    fun compute35mmEquivalentFocalLength(
        focalLengthMm: Float,
        sensorWidthMm: Float,
        sensorHeightMm: Float
    ): Float? {
        if (!focalLengthMm.isFinite() || focalLengthMm <= 0.1f) return null
        val diagonal = computeSensorDiagonalMm(sensorWidthMm, sensorHeightMm)
        if (diagonal <= 0.1f) return null
        return focalLengthMm * (FULL_FRAME_DIAGONAL_MM / diagonal)
    }

    /**
     * Horizontal angular Field of View (FoV) in degrees: 2 * atan(sensorWidth / (2 * focalLength)).
     */
    fun computeHorizontalFovDegrees(
        focalLengthMm: Float,
        sensorWidthMm: Float
    ): Float? {
        if (!focalLengthMm.isFinite() || focalLengthMm <= 0.1f) return null
        if (!sensorWidthMm.isFinite() || sensorWidthMm <= 0.1f) return null
        val rad = 2.0 * atan((sensorWidthMm / (2.0 * focalLengthMm)))
        return Math.toDegrees(rad).toFloat()
    }

    /**
     * Computes true optical magnification relative to the primary camera using 35mm equivalent
     * focal lengths (primary method) or calibrated angular FoV ratio `tan(primaryFov/2) / tan(lensFov/2)`.
     * Never uses raw focal length ratios when sensor dimensions differ.
     */
    fun computeOpticalMagnification(
        lensEquivalentFocalMm: Float?,
        primaryEquivalentFocalMm: Float?,
        lensHorizontalFovDeg: Float? = null,
        primaryHorizontalFovDeg: Float? = null
    ): Float? {
        if (lensEquivalentFocalMm != null && primaryEquivalentFocalMm != null &&
            lensEquivalentFocalMm > 1f && primaryEquivalentFocalMm > 1f
        ) {
            return (lensEquivalentFocalMm / primaryEquivalentFocalMm).coerceIn(0.2f, 25f)
        }
        if (lensHorizontalFovDeg != null && primaryHorizontalFovDeg != null &&
            lensHorizontalFovDeg in 2f..170f && primaryHorizontalFovDeg in 2f..170f
        ) {
            val pTan = tan(Math.toRadians(primaryHorizontalFovDeg / 2.0))
            val lTan = tan(Math.toRadians(lensHorizontalFovDeg / 2.0))
            if (lTan > 1e-4) {
                return (pTan / lTan).toFloat().coerceIn(0.2f, 25f)
            }
        }
        return null
    }

    /**
     * Snaps tiny optical manufacturing tolerances (e.g. 0.51x -> 0.5x, 0.59x -> 0.6x, 1.02x -> 1.0x,
     * 2.94x -> 3.0x, 4.88x -> 5.0x) to clean photographic markings while preserving genuinely distinct
     * focal ratios such as 0.7x, 2.5x, 3.2x, 3.5x, 3.7x, 4.3x, 6x, 10x.
     */
    fun snapDisplayMagnification(rawMag: Float): Float {
        if (!rawMag.isFinite() || rawMag <= 0f) return 1f
        val canonicalAnchors = floatArrayOf(
            0.5f, 0.6f, 0.7f, 1.0f, 2.0f, 2.5f, 3.0f, 3.2f, 3.5f, 3.7f, 4.0f, 4.3f, 5.0f, 6.0f, 10.0f
        )
        for (anchor in canonicalAnchors) {
            val tolerance = when {
                anchor < 1f -> 0.045f
                anchor == 1f -> 0.09f
                anchor <= 4.5f -> 0.08f
                else -> 0.16f
            }
            if (abs(rawMag - anchor) <= tolerance) {
                return anchor
            }
        }
        return (rawMag * 10f).roundToInt() / 10f
    }

    /**
     * Formats magnification cleanly using the true multiplication sign (`×`), e.g. `0.5×`, `1×`, `3.2×`, `5×`.
     */
    fun formatMagnification(magnification: Float): String {
        val snapped = snapDisplayMagnification(magnification)
        val roundedInt = snapped.roundToInt()
        return if (abs(snapped - roundedInt.toFloat()) < 0.04f && snapped >= 1f) {
            "${roundedInt}×"
        } else {
            String.format(Locale.US, "%.1f×", snapped)
        }
    }

    /**
     * Classifies a physical camera strictly from verifiable Camera2 metadata.
     * Periscope and Macro classifications are only assigned when reliable hardware indicators match.
     */
    fun classifyLensType(
        facing: CameraFacingKind,
        opticalMagnification: Float,
        equivalentFocalLengthMm: Float?,
        focalLengthsMm: List<Float>,
        isMonochromeCapability: Boolean,
        minFocusDistanceDiopters: Float,
        maxJpegMegapixels: Float,
        sensorDiagonalMm: Float,
        isPrimaryCandidate: Boolean
    ): LensType {
        if (facing == CameraFacingKind.FRONT) return LensType.FRONT
        if (facing == CameraFacingKind.EXTERNAL) return LensType.EXTERNAL
        if (isMonochromeCapability) return LensType.MONOCHROME
        if (focalLengthsMm.size > 1 && (focalLengthsMm.max() - focalLengthsMm.min()) > 0.25f) {
            return LensType.VARIABLE_OPTICAL_ZOOM
        }
        if (isPrimaryCandidate) return LensType.PRIMARY_WIDE

        // Reliable dedicated Macro classification:
        // Requires close-focus optical design (<= 6.5 cm, i.e., >= 15.4 diopters), non-primary sensor,
        // and typical compact macro sensor footprint (<= 5.2 mm diagonal or <= 6 MP).
        val hasCloseFocusMacroOptics = minFocusDistanceDiopters >= 15.4f &&
            (sensorDiagonalMm in 0.5f..5.4f || (maxJpegMegapixels > 0f && maxJpegMegapixels <= 6.0f)) &&
            opticalMagnification in 0.75f..1.65f
        if (hasCloseFocusMacroOptics) return LensType.MACRO

        if (opticalMagnification < 0.85f) return LensType.ULTRAWIDE
        if (opticalMagnification <= 1.35f) return LensType.PRIMARY_WIDE

        // Reliable Periscope Telephoto classification:
        // Folded periscope optics are characterized by long 35mm-equivalent focal length (>= 105mm)
        // or high optical magnification (>= 4.2x) paired with physical focal length >= 10mm.
        val physicalFocal = focalLengthsMm.firstOrNull() ?: 0f
        val isPeriscopeSignature = (opticalMagnification >= 4.2f && physicalFocal >= 9.5f) ||
            ((equivalentFocalLengthMm ?: 0f) >= 105f && physicalFocal >= 9.5f)
        if (isPeriscopeSignature) return LensType.PERISCOPE_TELEPHOTO

        return when {
            opticalMagnification < 2.75f -> LensType.TELEPHOTO_SHORT
            opticalMagnification < 4.2f -> LensType.TELEPHOTO_MEDIUM
            else -> LensType.TELEPHOTO_LONG
        }
    }

    /**
     * Computes JPEG EXIF orientation degrees for Camera2 still captures across portrait,
     * landscape, reverse-landscape, and foldable display rotations.
     */
    fun computeJpegRotationDegrees(
        sensorOrientation: Int,
        displayRotation: Int,
        isFrontFacing: Boolean
    ): Int {
        val deviceDegrees = when (displayRotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (isFrontFacing) {
            (sensorOrientation + deviceDegrees) % 360
        } else {
            (sensorOrientation - deviceDegrees + 360) % 360
        }
    }

    /**
     * Computes preview texture rotation degrees required to align Camera2 sensor frames
     * with the current display rotation (including foldable unfold/rotate transitions).
     */
    fun computePreviewRotationDegrees(
        sensorOrientation: Int,
        displayRotation: Int,
        isFrontFacing: Boolean
    ): Int {
        val deviceDegrees = when (displayRotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (isFrontFacing) {
            (360 - ((sensorOrientation + deviceDegrees) % 360)) % 360
        } else {
            (sensorOrientation - deviceDegrees + 360) % 360
        }
    }
}
