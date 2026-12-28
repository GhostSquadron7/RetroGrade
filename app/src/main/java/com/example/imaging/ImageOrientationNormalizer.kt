package com.example.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.view.OrientationEventListener
import android.view.Surface
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.abs

/**
 * Centralized, universal image orientation engine for RetroGrade.
 *
 * Responsibilities:
 * 1. Computes Camera2 `CaptureRequest.JPEG_ORIENTATION` strictly from physical
 *    `CameraCharacteristics.SENSOR_ORIENTATION`, `CameraCharacteristics.LENS_FACING`,
 *    and true physical device orientation (or display rotation fallback). Never hardcodes 90°/270°.
 * 2. Reconciles HAL JPEG pixel dimensions against requested sensor buffer dimensions and HAL EXIF
 *    metadata so physically-rotated HAL outputs (e.g., Pixel, Samsung, Emulator) are NEVER
 *    double-rotated, while metadata-rotated or unrotated HAL outputs are accurately tagged.
 * 3. Normalizes decoded bitmaps across all 8 standard EXIF orientation values (including
 *    front-camera mirrors) exactly once into upright pixel orientation.
 * 4. Guarantees every exported or imported upright JPEG carries `ExifInterface.ORIENTATION_NORMAL`.
 */
object ImageOrientationNormalizer {

    /**
     * Quantizes raw clockwise accelerometer degrees (`0..359` from [OrientationEventListener])
     * into cardinal angles (`0, 90, 180, 270`) with hysteresis to prevent flapping near 45° boundaries.
     *
     * Conventions:
     * - `0`   = Upright portrait (top of device pointing up)
     * - `90`  = Landscape Right (device rotated 90° CW; top pointing right)
     * - `180` = Reverse Portrait (upside-down)
     * - `270` = Landscape Left (device rotated 90° CCW / 270° CW; top pointing left)
     */
    fun quantizeDeviceOrientationDegrees(
        rawDegrees: Int,
        previousQuantized: Int = 0,
        hysteresisDegrees: Int = 15
    ): Int {
        val prev = normalizeCardinalDegrees(previousQuantized)
        if (rawDegrees == OrientationEventListener.ORIENTATION_UNKNOWN || rawDegrees < 0) {
            return prev
        }
        val normalizedRaw = ((rawDegrees % 360) + 360) % 360
        val distFromPrev = angularDistanceDegrees(normalizedRaw, prev)
        val threshold = (45 + hysteresisDegrees.coerceIn(0, 30))
        if (distFromPrev < threshold) {
            return prev
        }
        return (((normalizedRaw + 45) / 90) * 90) % 360
    }

    /**
     * Converts Android `Display.getRotation()` ([Surface.ROTATION_0], etc., measured counter-clockwise)
     * into physical clockwise device orientation degrees (`0, 90, 180, 270`, matching [OrientationEventListener]).
     */
    fun surfaceRotationToDeviceCwDegrees(surfaceRotation: Int): Int = when (surfaceRotation) {
        Surface.ROTATION_0 -> 0
        Surface.ROTATION_90 -> 270
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 90
        else -> 0
    }

    /**
     * Converts physical clockwise device orientation degrees (`0, 90, 180, 270`)
     * into the corresponding [Surface] rotation constant (`ROTATION_0..ROTATION_270`).
     */
    fun deviceCwDegreesToSurfaceRotation(deviceCwDegrees: Int): Int =
        when (normalizeCardinalDegrees(deviceCwDegrees)) {
            0 -> Surface.ROTATION_0
            90 -> Surface.ROTATION_270
            180 -> Surface.ROTATION_180
            270 -> Surface.ROTATION_90
            else -> Surface.ROTATION_0
        }

    /**
     * Computes official Camera2 `CaptureRequest.JPEG_ORIENTATION` in clockwise degrees (`0, 90, 180, 270`)
     * from physical sensor orientation, physical clockwise device orientation (`OrientationEventListener`),
     * and camera facing direction.
     *
     * Per Android Camera2 specification:
     * - Rear camera (`LENS_FACING_BACK`): `(sensorOrientation + deviceCwDegrees) % 360`
     * - Front camera (`LENS_FACING_FRONT`): `(sensorOrientation - deviceCwDegrees + 360) % 360`
     */
    fun computeJpegOrientationFromDeviceDegrees(
        sensorOrientation: Int,
        deviceCwDegrees: Int,
        isFrontFacing: Boolean
    ): Int {
        val sensor = normalizeCardinalDegrees(sensorOrientation)
        val device = normalizeCardinalDegrees(deviceCwDegrees)
        return if (isFrontFacing) {
            (sensor - device + 360) % 360
        } else {
            (sensor + device) % 360
        }
    }

    /**
     * Computes Camera2 `CaptureRequest.JPEG_ORIENTATION` from a [Surface] display rotation constant.
     */
    fun computeJpegOrientationFromSurfaceRotation(
        sensorOrientation: Int,
        surfaceRotation: Int,
        isFrontFacing: Boolean
    ): Int {
        val deviceCw = surfaceRotationToDeviceCwDegrees(surfaceRotation)
        return computeJpegOrientationFromDeviceDegrees(
            sensorOrientation = sensorOrientation,
            deviceCwDegrees = deviceCw,
            isFrontFacing = isFrontFacing
        )
    }

    /**
     * Reconciles raw JPEG pixel dimensions, configured sensor buffer dimensions, HAL-written EXIF
     * orientation, `CaptureRequest.JPEG_ORIENTATION`, and `CaptureResult.JPEG_ORIENTATION` to
     * produce the exact EXIF orientation tag required so downstream decoders render an upright image
     * with ZERO double-rotation and ZERO missed rotation.
     *
     * Why this is mandatory on Android Camera2:
     * - Some HALs (including Android Emulators, Google Pixel, and many Samsung/Qualcomm pipelines)
     *   **physically rotate** the JPEG pixel buffer in response to `JPEG_ORIENTATION` and write
     *   `ORIENTATION_UNDEFINED (0)` or `ORIENTATION_NORMAL (1)` (or occasionally still tag `ROTATE_90`).
     * - Other HALs leave pixels in raw landscape sensor order (`W > H`) and rely on EXIF metadata
     *   (or omit the EXIF tag completely).
     *
     * Comparing raw JPEG aspect (`rawPixelWidth > rawPixelHeight`) against the configured
     * `ImageReader` sensor buffer aspect (`sensorBufferWidth > sensorBufferHeight`) directly detects
     * whether the HAL physically rotated a 90°/270° capture.
     */
    fun resolveCapturedJpegExifOrientation(
        rawPixelWidth: Int,
        rawPixelHeight: Int,
        sensorBufferWidth: Int,
        sensorBufferHeight: Int,
        existingHalOrientation: Int,
        requestedJpegRotationDegrees: Int,
        reportedJpegOrientation: Int?,
        mirrorHorizontal: Boolean
    ): Int {
        val requested = normalizeCardinalDegrees(requestedJpegRotationDegrees)
        val reported = reportedJpegOrientation?.let { normalizeCardinalDegrees(it) }
        val hasValidHalTag = isKnownExifOrientation(existingHalOrientation)

        val baseOrientation: Int = when (requested) {
            90, 270 -> {
                val canCompareAspect = rawPixelWidth > 0 && rawPixelHeight > 0 &&
                    rawPixelWidth != rawPixelHeight &&
                    sensorBufferWidth > 0 && sensorBufferHeight > 0 &&
                    sensorBufferWidth != sensorBufferHeight

                if (canCompareAspect) {
                    val sensorIsLandscape = sensorBufferWidth > sensorBufferHeight
                    val rawIsLandscape = rawPixelWidth > rawPixelHeight
                    val halPhysicallyRotatedPixels = (rawIsLandscape != sensorIsLandscape)

                    if (halPhysicallyRotatedPixels) {
                        // HAL physically rotated the pixels into upright orientation.
                        // Even if HAL left EXIF UNDEFINED or erroneously stamped ROTATE_90/270,
                        // pixels are already upright -> base MUST be ORIENTATION_NORMAL.
                        if (existingHalOrientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL) {
                            ExifInterface.ORIENTATION_FLIP_HORIZONTAL
                        } else {
                            ExifInterface.ORIENTATION_NORMAL
                        }
                    } else {
                        // HAL kept the same landscape/portrait aspect as the configured ImageReader buffer.
                        // Per Android Camera2 CTS (CaptureRequest.JPEG_ORIENTATION):
                        // - Metadata-only HALs leave pixels unrotated and write ROTATE_90 / ROTATE_270.
                        // - Fixed-buffer / virtual-scene / webcam HALs that rotate or render pixels upright
                        //   inside W x H explicitly write ORIENTATION_NORMAL (1) and confirm
                        //   CaptureResult.JPEG_ORIENTATION == requested. Overwriting NORMAL -> ROTATE_90
                        //   there would double-rotate an already-upright photograph 90° clockwise.
                        // - Legacy/broken HALs that ignore JPEG_ORIENTATION either report JPEG_ORIENTATION != requested
                        //   or omit TAG_ORIENTATION (ORIENTATION_UNDEFINED).
                        when (existingHalOrientation) {
                            ExifInterface.ORIENTATION_ROTATE_90,
                            ExifInterface.ORIENTATION_ROTATE_270,
                            ExifInterface.ORIENTATION_TRANSPOSE,
                            ExifInterface.ORIENTATION_TRANSVERSE -> existingHalOrientation

                            ExifInterface.ORIENTATION_NORMAL,
                            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                                if (reported != null && reported != requested) {
                                    rotationDegreesToExifOrientation(requested)
                                } else {
                                    existingHalOrientation
                                }
                            }

                            else -> rotationDegreesToExifOrientation(requested)
                        }
                    }
                } else {
                    // Square sensor or unknown pixel bounds fallback:
                    // Per Camera2 spec, when HAL honors JPEG_ORIENTATION without an EXIF rotate tag,
                    // it physically rotated the pixels.
                    when {
                        hasValidHalTag -> {
                            if ((existingHalOrientation == ExifInterface.ORIENTATION_NORMAL ||
                                    existingHalOrientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL) &&
                                reported != null && reported != requested
                            ) {
                                rotationDegreesToExifOrientation(requested)
                            } else {
                                existingHalOrientation
                            }
                        }
                        reported == requested -> ExifInterface.ORIENTATION_NORMAL
                        else -> rotationDegreesToExifOrientation(requested)
                    }
                }
            }

            180 -> {
                when {
                    // Preserve HAL's explicit tag (ROTATE_180 if metadata-rotated, NORMAL if physically rotated)
                    hasValidHalTag -> existingHalOrientation
                    // HAL explicitly reported it ignored JPEG_ORIENTATION (reported == 0)
                    reported != null && reported == 0 -> ExifInterface.ORIENTATION_ROTATE_180
                    // Per Camera2 spec, HAL physically rotated pixels by 180° and left EXIF unset
                    else -> ExifInterface.ORIENTATION_NORMAL
                }
            }

            else -> {
                // requested == 0: natural sensor orientation already upright
                if (hasValidHalTag &&
                    existingHalOrientation != ExifInterface.ORIENTATION_ROTATE_90 &&
                    existingHalOrientation != ExifInterface.ORIENTATION_ROTATE_270
                ) {
                    existingHalOrientation
                } else {
                    ExifInterface.ORIENTATION_NORMAL
                }
            }
        }

        return if (mirrorHorizontal) {
            composeHorizontalMirror(baseOrientation)
        } else {
            baseOrientation
        }
    }

    /**
     * Composes a post-upright horizontal mirror (for front-camera selfie mirroring) onto an
     * existing EXIF orientation tag.
     *
     * Verified via 2x2 transformation algebra:
     * - `NORMAL` + MirrorX -> `FLIP_HORIZONTAL`
     * - `ROTATE_180` + MirrorX -> `FLIP_VERTICAL`
     * - `ROTATE_90` + MirrorX -> `TRANSPOSE`
     * - `ROTATE_270` + MirrorX -> `TRANSVERSE`
     */
    fun composeHorizontalMirror(baseExifOrientation: Int): Int = when (baseExifOrientation) {
        ExifInterface.ORIENTATION_NORMAL,
        ExifInterface.ORIENTATION_UNDEFINED -> ExifInterface.ORIENTATION_FLIP_HORIZONTAL
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifInterface.ORIENTATION_NORMAL
        ExifInterface.ORIENTATION_ROTATE_180 -> ExifInterface.ORIENTATION_FLIP_VERTICAL
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifInterface.ORIENTATION_ROTATE_180
        ExifInterface.ORIENTATION_ROTATE_90 -> ExifInterface.ORIENTATION_TRANSPOSE
        ExifInterface.ORIENTATION_TRANSPOSE -> ExifInterface.ORIENTATION_ROTATE_90
        ExifInterface.ORIENTATION_ROTATE_270 -> ExifInterface.ORIENTATION_TRANSVERSE
        ExifInterface.ORIENTATION_TRANSVERSE -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_FLIP_HORIZONTAL
    }

    fun rotationDegreesToExifOrientation(degrees: Int): Int =
        when (normalizeCardinalDegrees(degrees)) {
            90 -> ExifInterface.ORIENTATION_ROTATE_90
            180 -> ExifInterface.ORIENTATION_ROTATE_180
            270 -> ExifInterface.ORIENTATION_ROTATE_270
            else -> ExifInterface.ORIENTATION_NORMAL
        }

    fun isKnownExifOrientation(exifOrientation: Int): Boolean = when (exifOrientation) {
        ExifInterface.ORIENTATION_NORMAL,
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
        ExifInterface.ORIENTATION_ROTATE_180,
        ExifInterface.ORIENTATION_FLIP_VERTICAL,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_TRANSVERSE,
        ExifInterface.ORIENTATION_ROTATE_270 -> true
        else -> false
    }

    fun isExifIdentity(exifOrientation: Int): Boolean =
        exifOrientation == ExifInterface.ORIENTATION_NORMAL ||
            exifOrientation == ExifInterface.ORIENTATION_UNDEFINED

    /**
     * Reads raw encoded JPEG/image pixel width and height without allocating a bitmap.
     */
    fun readRawImageDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.isEmpty()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.outWidth to opts.outHeight
        } else {
            null
        }
    }

    fun readRawImageDimensions(file: File): Pair<Int, Int>? {
        if (!file.exists() || file.length() <= 0L) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.outWidth to opts.outHeight
        } else {
            null
        }
    }

    fun readExifOrientation(path: String): Int {
        return try {
            readExifOrientation(ExifInterface(path))
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    fun readExifOrientation(exif: ExifInterface): Int {
        return exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }

    /**
     * Stamps `TAG_ORIENTATION = ORIENTATION_NORMAL` onto a JPEG file whose pixels are already
     * normalized upright, ensuring external gallery viewers, editors, and re-imports never apply
     * an extra rotation.
     */
    fun ensureNormalExifOrientation(file: File) {
        runCatching {
            if (!file.exists() || file.length() <= 0L) return
            val exif = ExifInterface(file.absolutePath)
            val current = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
            if (current != ExifInterface.ORIENTATION_NORMAL) {
                exif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString()
                )
                exif.saveAttributes()
            }
        }
    }

    data class ExifTransform(
        val matrix: Matrix,
        val outputWidth: Int,
        val outputHeight: Int
    )

    /**
     * Computes the exact affine [Matrix] and output pixel bounds required to transform an image
     * of size [width] x [height] tagged with [exifOrientation] into upright pixel coordinates.
     */
    fun buildExifTransform(
        width: Int,
        height: Int,
        exifOrientation: Int
    ): ExifTransform {
        val matrix = Matrix()
        val outW: Int
        val outH: Int

        when (exifOrientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                outW = width
                outH = height
                matrix.setScale(-1f, 1f)
                matrix.postTranslate(width.toFloat(), 0f)
            }
            ExifInterface.ORIENTATION_ROTATE_180 -> {
                outW = width
                outH = height
                matrix.setRotate(180f)
                matrix.postTranslate(width.toFloat(), height.toFloat())
            }
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                outW = width
                outH = height
                matrix.setScale(1f, -1f)
                matrix.postTranslate(0f, height.toFloat())
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                outW = height
                outH = width
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> {
                outW = height
                outH = width
                matrix.setRotate(90f)
                matrix.postTranslate(height.toFloat(), 0f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                outW = height
                outH = width
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
                matrix.postTranslate(height.toFloat(), width.toFloat())
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> {
                outW = height
                outH = width
                matrix.setRotate(270f)
                matrix.postTranslate(0f, width.toFloat())
            }
            else -> {
                outW = width
                outH = height
            }
        }
        return ExifTransform(matrix = matrix, outputWidth = outW, outputHeight = outH)
    }

    /**
     * Normalizes a decoded [Bitmap] into upright pixel orientation according to any of the
     * 8 standard EXIF 2.3 orientation values.
     *
     * Returns [source] unchanged (zero allocation) when [exifOrientation] is `NORMAL` or `UNDEFINED`.
     */
    fun applyExifOrientation(
        source: Bitmap,
        exifOrientation: Int,
        recycleSource: Boolean = true
    ): Bitmap {
        if (isExifIdentity(exifOrientation)) return source

        val transform = buildExifTransform(source.width, source.height, exifOrientation)
        val config = source.config ?: Bitmap.Config.ARGB_8888
        val transformed = createBitmap(transform.outputWidth, transform.outputHeight, config)
        val canvas = Canvas(transformed)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, transform.matrix, paint)
        if (recycleSource && transformed !== source && !source.isRecycled) {
            source.recycle()
        }
        return transformed
    }

    private fun normalizeCardinalDegrees(degrees: Int): Int {
        val mod = ((degrees % 360) + 360) % 360
        return (((mod + 45) / 90) * 90) % 360
    }

    private fun angularDistanceDegrees(a: Int, b: Int): Int {
        val diff = abs(a - b) % 360
        return if (diff > 180) 360 - diff else diff
    }
}
