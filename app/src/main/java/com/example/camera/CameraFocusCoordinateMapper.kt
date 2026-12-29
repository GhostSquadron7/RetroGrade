package com.example.camera

import android.graphics.Rect
import android.view.Surface
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Maps user tap coordinates in the Compose viewfinder into accurate Camera2 sensor-space
 * metering rectangles (`CONTROL_AF_REGIONS` / `CONTROL_AE_REGIONS`).
 *
 * Accounts for:
 * 1. `FILL_CENTER` aspect-ratio cropping between the camera buffer and the displayed viewfinder
 *    (e.g., 4:3 sensor rendered inside 1:1 Square, 9:16 Standard, or Strip viewfinders).
 * 2. Front-camera preview mirroring / horizontal flip.
 * 3. Current display rotation (`ROTATION_0`..`ROTATION_270`) relative to the physical sensor
 *    orientation (`SENSOR_ORIENTATION`, typically 90° rear / 270° front).
 * 4. Active zoom crop rectangle (`SCALER_CROP_REGION` or `SENSOR_INFO_ACTIVE_ARRAY_SIZE`).
 */
object CameraFocusCoordinateMapper {

    private const val METERING_BOX_FRACTION = 0.14f
    private const val MIN_METERING_HALF_SIZE_PX = 32

    fun mapViewTapToSensorRect(
        tapX: Float,
        tapY: Float,
        viewWidth: Int,
        viewHeight: Int,
        bufferWidth: Int,
        bufferHeight: Int,
        sensorOrientation: Int,
        displayRotation: Int,
        isFrontFacing: Boolean,
        isPreviewHorizontallyFlipped: Boolean,
        activeSensorBounds: Rect
    ): Rect {
        val safeViewW = viewWidth.coerceAtLeast(1).toFloat()
        val safeViewH = viewHeight.coerceAtLeast(1).toFloat()
        val safeBufW = bufferWidth.coerceAtLeast(1).toFloat()
        val safeBufH = bufferHeight.coerceAtLeast(1).toFloat()

        // 1. Normalize view touch into [0, 1]
        var vx = (tapX / safeViewW).coerceIn(0f, 1f)
        val vy = (tapY / safeViewH).coerceIn(0f, 1f)

        // 2. Undo any horizontal mirror applied to the displayed preview
        //    Front cameras are naturally mirrored by SurfaceTexture unless unmirrored via horizontalFlip.
        val visuallyMirrored = isFrontFacing xor isPreviewHorizontallyFlipped
        if (visuallyMirrored) {
            vx = 1f - vx
        }

        // 3. Undo FILL_CENTER center-crop to recover normalized coordinates inside the upright preview buffer
        val displayDegrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val normalizedSensorOrient = ((sensorOrientation % 360) + 360) % 360
        val relativeRotation = if (isFrontFacing) {
            (normalizedSensorOrient + displayDegrees) % 360
        } else {
            (normalizedSensorOrient - displayDegrees + 360) % 360
        }

        val uprightW = if (relativeRotation == 90 || relativeRotation == 270) safeBufH else safeBufW
        val uprightH = if (relativeRotation == 90 || relativeRotation == 270) safeBufW else safeBufH

        val coverScale = max(safeViewW / uprightW, safeViewH / uprightH)
        val renderedW = uprightW * coverScale
        val renderedH = uprightH * coverScale
        val cropOffsetX = (renderedW - safeViewW) / 2f
        val cropOffsetY = (renderedH - safeViewH) / 2f

        val uprightNx = ((vx * safeViewW + cropOffsetX) / renderedW).coerceIn(0.02f, 0.98f)
        val uprightNy = ((vy * safeViewH + cropOffsetY) / renderedH).coerceIn(0.02f, 0.98f)

        // 4. Rotate upright preview coordinates back into raw Camera2 sensor array coordinates
        val (sensorNx, sensorNy) = when (relativeRotation) {
            90 -> uprightNy to (1f - uprightNx)
            180 -> (1f - uprightNx) to (1f - uprightNy)
            270 -> (1f - uprightNy) to uprightNx
            else -> uprightNx to uprightNy
        }

        // 5. Project onto active sensor crop bounds with HAL-safe clamping
        val boundsW = activeSensorBounds.width().coerceAtLeast(2)
        val boundsH = activeSensorBounds.height().coerceAtLeast(2)
        val centerX = activeSensorBounds.left + (sensorNx.coerceIn(0.02f, 0.98f) * boundsW).roundToInt()
        val centerY = activeSensorBounds.top + (sensorNy.coerceIn(0.02f, 0.98f) * boundsH).roundToInt()

        val halfW = ((boundsW * METERING_BOX_FRACTION) * 0.5f)
            .roundToInt()
            .coerceIn(MIN_METERING_HALF_SIZE_PX.coerceAtMost(boundsW / 2), (boundsW / 2).coerceAtLeast(1))
        val halfH = ((boundsH * METERING_BOX_FRACTION) * 0.5f)
            .roundToInt()
            .coerceIn(MIN_METERING_HALF_SIZE_PX.coerceAtMost(boundsH / 2), (boundsH / 2).coerceAtLeast(1))

        val left = (centerX - halfW).coerceIn(activeSensorBounds.left, (activeSensorBounds.right - 2).coerceAtLeast(activeSensorBounds.left))
        val top = (centerY - halfH).coerceIn(activeSensorBounds.top, (activeSensorBounds.bottom - 2).coerceAtLeast(activeSensorBounds.top))
        val right = (left + halfW * 2).coerceIn(left + 1, activeSensorBounds.right)
        val bottom = (top + halfH * 2).coerceIn(top + 1, activeSensorBounds.bottom)

        return Rect(left, top, right, bottom)
    }
}
